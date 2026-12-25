package dev.gelismisharita.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.minimap.MinimapProjection;
import dev.gelismisharita.minimap.ShapeClipper;
import dev.gelismisharita.poi.ExternalPlayer;
import dev.gelismisharita.poi.ExternalPoi;
import dev.gelismisharita.poi.ExternalRegion;
import dev.gelismisharita.poi.PlayerService;
import dev.gelismisharita.state.MapSourceState;
import dev.gelismisharita.tile.TileService;
import dev.gelismisharita.xaero.XaeroBridge;
import dev.gelismisharita.xaero.XaeroMinimapInfo;
import dev.gelismisharita.xaero.XaeroWaypoint;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.util.Window;
import net.minecraft.text.Text;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * WebMap layers on top of Xaero's Minimap HUD: tiles, territories, POIs, waypoints and
 * players. Hover details need a mouse cursor, so they appear while the chat is open.
 */
final class MinimapOverlay {
    private static final int HEAD_SIZE = 6;
    private static final int MAX_POI_LABELS = 8;
    private static final int MAX_PLAYERS = 12;
    private static final int HOVER_RADIUS = 5;
    private static final double HOVER_EDGE_PIXELS = 3.0;
    private static final int NAME_COLOR = 0xFF4CFF72;

    /** A marker on screen with the tooltip it shows when hovered. */
    private record Pin(int x, int y, String label, int color, List<Text> tooltip) {
    }

    private final ModConfig config;
    private final MapSourceState state;
    private final PlayerService playerService;
    private final TileService tileService;
    // Reading Xaero's waypoints uses reflection, so it happens once per second, not per frame.
    private List<XaeroWaypoint> waypoints = List.of();
    private int waypointTicks;

    private MinimapOverlay(ModConfig config, MapSourceState state, PlayerService playerService,
                           TileService tileService) {
        this.config = config;
        this.state = state;
        this.playerService = playerService;
        this.tileService = tileService;
    }

    static void register(ModConfig config, MapSourceState state, PlayerService playerService,
                         TileService tileService) {
        MinimapOverlay overlay = new MinimapOverlay(config, state, playerService, tileService);
        ClientTickEvents.END_CLIENT_TICK.register(client -> overlay.tick());
        HudRenderCallback.EVENT.register((context, tickCounter) ->
                overlay.render(context, tickCounter.getTickDelta(true)));
    }

    private void tick() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!config.minimapOverlayEnabled() || client.world == null || client.player == null) {
            waypoints = List.of();
            return;
        }
        ScopeKey scope = state.currentPlayerScope();
        state.refresh(scope, false);
        if (config.livePlayersEnabled()) {
            state.active(scope).ifPresent(active -> playerService.poll(scope, active));
        }
        if (--waypointTicks <= 0) {
            waypointTicks = 20;
            waypoints = config.waypointOverlayEnabled() && state.active(scope).isPresent()
                    ? XaeroBridge.waypoints(scope.dimensionId()) : List.of();
        }
    }

    private void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;
        if (!config.minimapOverlayEnabled() || player == null || client.world == null
                || client.options.hudHidden || XaeroBridge.isWorldMap(client.currentScreen)) {
            return;
        }
        ScopeKey scope = state.currentPlayerScope();
        WebMapProfile profile = state.active(scope).orElse(null);
        if (profile == null) {
            return;
        }
        XaeroMinimapInfo info = XaeroBridge.minimapInfo(config.minimapSizeCorrection());
        if (info == null) {
            return;
        }
        Vec3d position = player.getLerpedPos(tickDelta);
        float yaw = player.getYaw(tickDelta);
        MinimapProjection frame = MinimapProjection.playerCentered(info.centerX(), info.centerY(), info.radius(),
                info.pixelsPerBlock() * config.minimapZoomCorrection(), info.circle(), info.lockNorth(),
                position.x, position.z, yaw);

        List<ExternalRegion> regions = MinimapRegionLayer.visible(state.visibleRegions(scope), frame);
        List<Pin> pois = poiPins(scope, frame, position, regions);
        List<Pin> waypointPins = waypointPins(frame);
        List<Pin> players = playerPins(scope, profile, frame, position, player.getGameProfile().getName());

        context.draw();
        boolean tiles = false;
        try {
            if (config.tileOverlayEnabled() && config.minimapTilesEnabled()) {
                tiles = MinimapTileLayer.render(context, frame, profile, tileService, config.tileOpacity());
            }
            drawLayers(context, client.textRenderer, frame, regions, pois, waypointPins, players, tiles, yaw);
        } finally {
            context.draw();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
        drawHover(context, client, frame, regions, pois, waypointPins, players);
    }

    private void drawLayers(DrawContext context, TextRenderer font, MinimapProjection frame,
                            List<ExternalRegion> regions, List<Pin> pois, List<Pin> waypointPins,
                            List<Pin> players, boolean tiles, float yaw) {
        ShapeClipper.Rect box = new ShapeClipper.Rect(
                (int) Math.ceil(frame.centerX() - frame.radius()), (int) Math.ceil(frame.centerY() - frame.radius()),
                (int) Math.floor(frame.centerX() + frame.radius()), (int) Math.floor(frame.centerY() + frame.radius()));
        context.enableScissor(box.x0(), box.y0(), box.x1(), box.y1());
        context.getMatrices().push();
        try {
            context.getMatrices().translate(0.0F, 0.0F, 255.0F);
            MinimapRegionLayer.render(context, frame, regions);

            context.getMatrices().translate(0.0F, 0.0F, 5.0F);
            int labels = 0;
            for (Pin pin : pois) {
                context.fill(pin.x() - 2, pin.y() - 2, pin.x() + 2, pin.y() + 2, 0xFF000000);
                context.fill(pin.x() - 1, pin.y() - 1, pin.x() + 1, pin.y() + 1, pin.color());
                if (labels++ < MAX_POI_LABELS) {
                    tinyLabel(context, font, pin.label(), pin.x(), pin.y() + 4, 0xFFFFFFFF);
                }
            }
            // Without our tiles Xaero's own waypoints and arrow are visible, so none are added.
            if (tiles) {
                for (Pin pin : waypointPins) {
                    context.fill(pin.x() - 4, pin.y() - 4, pin.x() + 4, pin.y() + 4, 0xFF000000);
                    context.fill(pin.x() - 3, pin.y() - 3, pin.x() + 3, pin.y() + 3, pin.color());
                    tinyLabel(context, font, pin.label(), pin.x(), pin.y() - 2, 0xFFFFFFFF);
                }
            }
            for (Pin pin : players) {
                PlayerHeadIcon.draw(context, pin.x(), pin.y(), HEAD_SIZE, 0xFF000000);
                tinyLabel(context, font, pin.label(), pin.x(), pin.y() + 5, NAME_COLOR);
            }
            ExternalRegion here = MinimapRegionLayer.at(regions, frame.anchorX(), frame.anchorZ(), 0);
            if (here != null) {
                int bottom = (int) (frame.centerY() + frame.radius() * (frame.circle() ? 0.7 : 1.0)) - 8;
                tinyLabel(context, font, here.label(), (int) frame.centerX(), bottom, here.lineColor() | 0xFF000000);
            }
            if (tiles) {
                selfArrow(context, frame, yaw);
            }
        } finally {
            context.getMatrices().pop();
            context.draw(); // Flush while the scissor is still active.
            context.disableScissor();
        }
    }

    private List<Pin> poiPins(ScopeKey scope, MinimapProjection frame, Vec3d self, List<ExternalRegion> regions) {
        // Areas already drawn as territories do not get a second dot.
        Set<String> drawn = new HashSet<>();
        regions.forEach(region -> drawn.add(region.id()));
        List<ExternalPoi> sorted = new ArrayList<>(state.visiblePois(scope));
        sorted.removeIf(poi -> drawn.contains(poi.id())
                || !frame.contains(frame.screenX(poi.x(), poi.z()), frame.screenY(poi.x(), poi.z()), 1));
        sorted.sort(Comparator.comparingDouble(p -> Math.hypot(p.x() - self.x, p.z() - self.z)));
        List<Pin> out = new ArrayList<>();
        for (ExternalPoi poi : sorted) {
            String height = poi.y() == null ? "" : ", Y: " + poi.y();
            out.add(pin(frame, poi.x(), poi.z(), poi.label(), poi.color(), List.of(
                    Text.literal(poi.label()), Text.literal(poi.category()),
                    Text.literal("X: " + (int) Math.floor(poi.x()) + height + ", Z: " + (int) Math.floor(poi.z())))));
        }
        return out;
    }

    private List<Pin> waypointPins(MinimapProjection frame) {
        List<Pin> out = new ArrayList<>();
        if (!config.waypointOverlayEnabled()) {
            return out;
        }
        for (XaeroWaypoint wp : waypoints) {
            double x = wp.x() + 0.5;
            double z = wp.z() + 0.5;
            if (frame.contains(frame.screenX(x, z), frame.screenY(x, z), 3)) {
                String height = wp.y() == null ? "" : ", Y: " + wp.y();
                out.add(pin(frame, x, z, wp.symbol(), wp.color() | 0xFF000000, List.of(
                        Text.literal(wp.name()), Text.literal("Waypoint"),
                        Text.literal("X: " + wp.x() + height + ", Z: " + wp.z()))));
            }
        }
        return out;
    }

    private List<Pin> playerPins(ScopeKey scope, WebMapProfile profile, MinimapProjection frame,
                                 Vec3d self, String selfName) {
        List<Pin> out = new ArrayList<>();
        if (!config.livePlayersEnabled()) {
            return out;
        }
        List<ExternalPlayer> sorted = new ArrayList<>(playerService.players(scope, profile));
        sorted.removeIf(p -> p.name().equalsIgnoreCase(selfName)
                || !frame.contains(frame.screenX(p.x(), p.z()), frame.screenY(p.x(), p.z()), HEAD_SIZE / 2.0));
        sorted.sort(Comparator.comparingDouble(p -> Math.hypot(p.x() - self.x, p.z() - self.z)));
        for (ExternalPlayer p : sorted.subList(0, Math.min(MAX_PLAYERS, sorted.size()))) {
            out.add(pin(frame, p.x(), p.z(), p.name(), NAME_COLOR, List.of(
                    Text.literal(p.name()), Text.literal("Player"),
                    Text.literal("X: " + (int) Math.floor(p.x()) + ", Y: " + (int) Math.floor(p.y())
                            + ", Z: " + (int) Math.floor(p.z())))));
        }
        return out;
    }

    private static Pin pin(MinimapProjection frame, double x, double z, String label, int color, List<Text> tooltip) {
        return new Pin((int) Math.round(frame.screenX(x, z)), (int) Math.round(frame.screenY(x, z)),
                label, color, tooltip);
    }

    private void drawHover(DrawContext context, MinecraftClient client, MinimapProjection frame,
                           List<ExternalRegion> regions, List<Pin> pois, List<Pin> waypointPins, List<Pin> players) {
        if (!(client.currentScreen instanceof ChatScreen)) {
            return;
        }
        Window window = client.getWindow();
        double mouseX = client.mouse.getX() * window.getScaledWidth() / window.getWidth();
        double mouseY = client.mouse.getY() * window.getScaledHeight() / window.getHeight();
        if (!frame.contains(mouseX, mouseY, 0)) {
            return;
        }
        List<Text> tooltip = nearest(players, mouseX, mouseY);
        if (tooltip == null) {
            tooltip = nearest(waypointPins, mouseX, mouseY);
        }
        if (tooltip == null) {
            tooltip = nearest(pois, mouseX, mouseY);
        }
        if (tooltip == null) {
            ExternalRegion region = MinimapRegionLayer.at(regions, frame.worldX(mouseX, mouseY),
                    frame.worldZ(mouseX, mouseY), HOVER_EDGE_PIXELS / frame.pixelsPerBlock());
            if (region != null) {
                tooltip = List.of(
                        Text.literal(region.label()),
                        Text.literal(region.type() + " - " + region.group()),
                        Text.literal("Center X: " + (int) Math.floor((region.minX() + region.maxX()) / 2)
                                + ", Z: " + (int) Math.floor((region.minZ() + region.maxZ()) / 2)),
                        Text.literal("Area: " + Math.round(region.area()) + " blocks"));
            }
        }
        if (tooltip != null) {
            context.drawTooltip(client.textRenderer, tooltip, (int) mouseX, (int) mouseY);
            context.draw();
        }
    }

    private static List<Text> nearest(List<Pin> pins, double mouseX, double mouseY) {
        List<Text> tooltip = null;
        double best = HOVER_RADIUS;
        for (Pin pin : pins) {
            double distance = Math.hypot(pin.x() - mouseX, pin.y() - mouseY);
            if (distance <= best) {
                best = distance;
                tooltip = pin.tooltip();
            }
        }
        return tooltip;
    }

    private static void selfArrow(DrawContext context, MinimapProjection frame, float yaw) {
        context.getMatrices().push();
        context.getMatrices().translate((float) frame.centerX(), (float) frame.centerY(), 1.0F);
        // Drawn pointing up. Yaw 0 faces south; the frame may already be turned.
        context.getMatrices().multiply(RotationAxis.POSITIVE_Z.rotationDegrees(
                (float) (yaw + 180.0 + Math.toDegrees(frame.rotation()))));
        for (int row = 0; row < 9; row++) {
            int half = row / 2 + 1;
            context.fill(-half, row - 5, half, row - 4, 0xFF000000);
        }
        for (int row = 0; row < 5; row++) {
            int half = row / 2 + 1;
            context.fill(-half + 1, row - 3, half - 1, row - 2, 0xFF00F0FF);
        }
        context.getMatrices().pop();
    }

    private static void tinyLabel(DrawContext context, TextRenderer font, String text,
                                  int centerX, int topY, int color) {
        if (text == null || text.isEmpty()) {
            return;
        }
        context.getMatrices().push();
        context.getMatrices().translate(centerX, topY, 0.0F);
        context.getMatrices().scale(0.65F, 0.65F, 1.0F);
        int width = font.getWidth(text);
        context.fill(-width / 2 - 2, -1, (width + 1) / 2 + 2, font.fontHeight, 0xA0101010);
        context.drawCenteredTextWithShadow(font, text, 0, 0, color);
        context.getMatrices().pop();
    }
}
