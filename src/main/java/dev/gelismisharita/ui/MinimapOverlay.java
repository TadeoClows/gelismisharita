package dev.gelismisharita.ui;

import dev.gelismisharita.GelismisHaritaClient;
import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.SelfMarkerMode;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.minimap.MinimapProjection;
import dev.gelismisharita.minimap.ShapeClipper;
import dev.gelismisharita.tile.ProviderRegistry;
import dev.gelismisharita.tile.TileScheme;
import dev.gelismisharita.xaero.XaeroBridge;
import dev.gelismisharita.xaero.XaeroMinimapInfo;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;

public final class MinimapOverlay {

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/ui");
    private static final int CIRCLE_BAND_HEIGHT = 4;
    private static final int SELF_COLOR = 0xFFFFFFFF;

    /** Mirrors of the active profile, refreshed every frame. */
    public static volatile String activeBaseUrl = "";
    public static volatile TileScheme activeScheme = TileScheme.DYNMAP_FLAT;
    public static volatile String activeSourceId = "default";
    public static volatile String activeWorld = "world";
    public static volatile String activeMapId = "flat";

    private final MinimapTileLayer tileLayer = new MinimapTileLayer();
    private final MinimapRegionLayer regionLayer = new MinimapRegionLayer();
    private final LivePlayerOverlay livePlayerOverlay = new LivePlayerOverlay();
    private final PoiOverlay poiOverlay = new PoiOverlay();
    private final WaypointOverlay waypointOverlay = new WaypointOverlay();
    private final TopBar topBar = new TopBar();

    private String resolvedProvider;
    private String rawUrl;
    private String usableUrl = "";

    public void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null) return;

        if (client.currentScreen != null) return;
        if (XaeroBridge.isGuiMapOpen()) return;

        ModConfig config = GelismisHaritaClient.getConfig();
        if (config == null || !config.minimapOverlayVisible) return;

        XaeroMinimapInfo info = XaeroBridge.getMinimapInfo();
        if (info == null || !info.available) return;

        WebMapProfile profile = config.activeProfile();
        if (profile == null) return;
        syncSource(config, profile);
        WaypointOverlay.renderWaypoints = config.showXaeroWaypoints;

        float playerYaw = client.player.getYaw(tickDelta);
        MinimapProjection proj = MinimapProjection.compute(info, profile, playerYaw, false);
        if (!proj.visible) return;

        Vec3d position = client.player.getLerpedPos(tickDelta);
        double playerX = position.x;
        double playerZ = position.z;

        ShapeClipper.Shape shape = proj.shape == XaeroBridge.Shape.CIRCLE
                ? ShapeClipper.Shape.CIRCLE : ShapeClipper.Shape.SQUARE;

        List<TileQuad> quads = List.of();
        String dimension = client.world.getRegistryKey().getValue().toString();
        if (!activeBaseUrl.isEmpty()
                && (profile.dimension.isEmpty() || profile.dimension.equals(dimension))) {
            float opacity = Math.max(0.05f, Math.min(1f, profile.opacity));
            quads = tileLayer.collect(proj, GelismisHaritaClient.getTileService(), activeScheme,
                    activeSourceId, activeBaseUrl, activeWorld, activeMapId,
                    profile.dynmapPixelsPerBlock, playerX, playerZ, opacity);
        }

        // Tiles and grid need a real mask; a circle is several rectangular bands.
        List<ShapeClipper.ClipRect> clips = ShapeClipper.clipRects(shape, proj.centerX, proj.centerY,
                proj.innerSize, CIRCLE_BAND_HEIGHT);
        boolean xaero = GelismisHaritaClient.isXaeroMiniMapPresent();
        SelfMarkerMode markerMode = config.selfMarkerMode;
        if (xaero && markerMode.keepsXaeroIndicatorClear() && config.xaeroIndicatorCutout > 0) {
            // Leave Xaero's own indicator uncovered, whichever mod happens to draw first.
            int x = (int) Math.round(proj.centerX - config.xaeroIndicatorCutout / 2.0);
            int y = (int) Math.round(proj.centerY - config.xaeroIndicatorCutout / 2.0);
            clips = ShapeClipper.subtract(clips, new ShapeClipper.ClipRect(
                    x, y, x + config.xaeroIndicatorCutout, y + config.xaeroIndicatorCutout));
        }
        for (ShapeClipper.ClipRect clip : clips) {
            context.enableScissor(clip.x1(), clip.y1(), clip.x2(), clip.y2());
            try {
                tileLayer.draw(context, quads, clip);
                regionLayer.render(context, proj, playerX, playerZ);
            } finally {
                context.disableScissor();
            }
        }

        // Markers are already culled with isScreenInsideMask, so one bounding box is enough.
        double half = proj.innerSize / 2.0;
        context.enableScissor((int) Math.floor(proj.centerX - half), (int) Math.floor(proj.centerY - half),
                (int) Math.ceil(proj.centerX + half), (int) Math.ceil(proj.centerY + half));
        try {
            poiOverlay.render(context, proj, playerX, playerZ, profile);
            waypointOverlay.render(context, proj, playerX, playerZ);
            if (config.showPlayers && !GelismisHaritaClient.isXaeroFairPlay()) {
                livePlayerOverlay.render(context, proj, client, playerX, playerZ, tickDelta);
            }
            drawSelfMarker(context, proj, markerMode.placement(xaero), playerX, playerZ, playerYaw);
        } finally {
            context.disableScissor();
        }

        try {
            topBar.render(context, proj, config);
        } catch (RuntimeException e) {
            LOGGER.debug("TopBar render failed: {}", e.toString());
        }
    }

    private static void drawSelfMarker(DrawContext context, MinimapProjection proj,
                                       SelfMarkerMode.Placement placement,
                                       double playerX, double playerZ, float playerYaw) {
        double x = proj.centerX;
        double y = proj.centerY;
        if (placement == SelfMarkerMode.Placement.NONE) return;
        if (placement == SelfMarkerMode.Placement.MAP_POSITION) {
            MinimapProjection.ScreenPos self = proj.worldToScreen(playerX, playerZ, playerX, playerZ);
            x = self.x();
            y = self.y();
        }
        PlayerMarker.draw(context, x, y, proj.rotationRadians,
                (float) Math.toRadians(playerYaw), SELF_COLOR);
    }

    private void syncSource(ModConfig config, WebMapProfile profile) {
        if (!Objects.equals(rawUrl, profile.baseUrl)) {
            rawUrl = profile.baseUrl;
            String url = WebMapProfile.normalizeUrl(rawUrl);
            usableUrl = WebMapProfile.isValidUrl(url) ? url : "";
        }
        activeBaseUrl = usableUrl;
        // resolve() warns on unknown slugs, so only call it when the value changes.
        if (!Objects.equals(resolvedProvider, profile.provider)) {
            resolvedProvider = profile.provider;
            activeScheme = ProviderRegistry.resolve(profile.provider);
        }
        activeSourceId = config.activeProfileName;
        activeWorld = profile.world;
        activeMapId = profile.mapId;
    }
}
