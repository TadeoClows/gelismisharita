package dev.gelismisharita.ui;

import dev.gelismisharita.GelismisHaritaClient;
import dev.gelismisharita.config.ModConfig;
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
        for (ShapeClipper.ClipRect clip : ShapeClipper.clipRects(shape, proj.centerX, proj.centerY,
                proj.innerSize, CIRCLE_BAND_HEIGHT)) {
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
            // The tiles can cover Xaero's own arrow, so draw ours last.
            MinimapProjection.ScreenPos self = proj.worldToScreen(playerX, playerZ, playerX, playerZ);
            PlayerMarker.draw(context, self.x(), self.y(), proj.rotationRadians,
                    (float) Math.toRadians(playerYaw), SELF_COLOR);
        } finally {
            context.disableScissor();
        }

        try {
            topBar.render(context, proj, config);
        } catch (RuntimeException e) {
            LOGGER.debug("TopBar render failed: {}", e.toString());
        }
    }

    private void syncSource(ModConfig config, WebMapProfile profile) {
        activeBaseUrl = profile.baseUrl.strip();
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
