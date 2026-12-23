package dev.gelismisharita.ui;

import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.poi.ExternalPlayer;
import dev.gelismisharita.poi.ExternalPoi;
import dev.gelismisharita.poi.ExternalRegion;
import dev.gelismisharita.poi.PlayerService;
import dev.gelismisharita.state.MapSourceState;
import dev.gelismisharita.tile.TileService;
import dev.gelismisharita.xaero.XaeroBridge;
import dev.gelismisharita.xaero.XaeroWaypoint;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.util.Window;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/**
 * Self-contained, independent HUD minimap rendered directly by Gelismis Harita.
 * Does not rely on Xaero's Minimap internals. Supports live WebMap tiles,
 * Towny/Factions/WorldGuard territory outlines, online players, POIs, compass,
 * coordinates and active territory banner.
 */
final class MinimapOverlay {
    private static final int BORDER = 2;
    private static final int MARGIN = 8;
    private static final int PLAYER_COLOR = 0xFF4CFF72;
    private static final int MAX_MINIMAP_LABELS = 8;

    private record MinimapViewport(
            double playerX,
            double playerZ,
            double centerX,
            double centerY,
            double pixelsPerBlock,
            double worldHalfSpan) implements RegionOverlay.Viewport {

        @Override
        public double screenX(double worldX) {
            return centerX + (worldX - playerX) * pixelsPerBlock;
        }

        @Override
        public double screenY(double worldZ) {
            return centerY + (worldZ - playerZ) * pixelsPerBlock;
        }

        @Override
        public double minWorldX() {
            return playerX - worldHalfSpan;
        }

        @Override
        public double maxWorldX() {
            return playerX + worldHalfSpan;
        }

        @Override
        public double minWorldZ() {
            return playerZ - worldHalfSpan;
        }

        @Override
        public double maxWorldZ() {
            return playerZ + worldHalfSpan;
        }
    }

    private MinimapOverlay() {
    }

    static void register(MapSourceState state, TileService tileService,
                         PlayerService playerService, ModConfig config) {
        HudRenderCallback.EVENT.register((context, tickCounter) ->
                render(context, tickCounter.getTickDelta(true), state, tileService, playerService, config));
    }

    private static void render(DrawContext context, float tickDelta, MapSourceState state,
                               TileService tileService, PlayerService playerService, ModConfig config) {
        if (!config.minimapOverlayEnabled()) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null || client.currentScreen != null || client.options.hudHidden) {
            return;
        }

        ScopeKey scope = state.playerScope();
        if (scope == null) {
            return;
        }

        WebMapProfile activeProfile = state.active(scope).orElse(null);
        if (activeProfile != null) {
            state.refresh(scope, false);
            if (config.livePlayersEnabled()) {
                playerService.poll(scope, activeProfile);
            }
        }

        Window window = client.getWindow();
        double guiScale = Math.max(1.0, window.getScaleFactor());
        int screenW = (int) Math.floor(window.getFramebufferWidth() / guiScale);
        int screenH = (int) Math.floor(window.getFramebufferHeight() / guiScale);

        int innerSize = Math.min(config.minimapSize(), Math.min(screenW - 24, screenH - 44));
        if (innerSize < 48) {
            return;
        }
        int outerSize = innerSize + BORDER * 2;
        int infoHeight = config.minimapCoordsEnabled() ? 24 : 0;

        int outerX;
        int outerY;
        switch (config.minimapCorner()) {
            case TOP_RIGHT -> {
                outerX = screenW - outerSize - MARGIN;
                outerY = MARGIN;
            }
            case BOTTOM_LEFT -> {
                outerX = MARGIN;
                outerY = screenH - outerSize - MARGIN - infoHeight;
            }
            case BOTTOM_RIGHT -> {
                outerX = screenW - outerSize - MARGIN;
                outerY = screenH - outerSize - MARGIN - infoHeight;
            }
            default -> {
                outerX = MARGIN;
                outerY = MARGIN;
            }
        }

        int x0 = outerX + BORDER;
        int y0 = outerY + BORDER;
        int x1 = x0 + innerSize;
        int y1 = y0 + innerSize;
        double centerX = x0 + innerSize * 0.5;
        double centerY = y0 + innerSize * 0.5;

        Vec3d pos = player.getLerpedPos(tickDelta);
        float yaw = player.getYaw(tickDelta);
        float mapRotationDeg = config.minimapRotate() ? (180.0F - yaw) : 0.0F;
        double ppb = config.minimapZoom();
        double halfDiag = Math.hypot(innerSize * 0.5, innerSize * 0.5);
        double worldHalfSpan = halfDiag / ppb;

        MinimapViewport viewport = new MinimapViewport(pos.x, pos.z, centerX, centerY, ppb, worldHalfSpan);
        List<ExternalRegion> regions = state.visibleRegions(scope);
        List<ExternalPoi> pois = state.visiblePois(scope);
        List<ExternalPlayer> players = (activeProfile != null && config.livePlayersEnabled())
                ? playerService.players(scope, activeProfile)
                : List.of();
        List<XaeroWaypoint> waypoints = config.waypointOverlayEnabled()
                ? XaeroBridge.waypoints(scope.dimensionId())
                : List.of();

        // 1. Clipped map interior
        context.enableScissor(x0, y0, x1, y1);
        try {
            // Solid dark slate backdrop so the minimap is always readable
            context.fill(x0, y0, x1, y1, 0xE60F141B);

            // Rotated world-space layers: chunk grid + WebMap tiles + Clan/Town borders
            context.getMatrices().push();
            if (Math.abs(mapRotationDeg) > 0.01f) {
                context.getMatrices().translate((float) centerX, (float) centerY, 0.0F);
                context.getMatrices().multiply(RotationAxis.POSITIVE_Z.rotationDegrees(mapRotationDeg));
                context.getMatrices().translate((float) -centerX, (float) -centerY, 0.0F);
            }

            renderChunkGrid(context, viewport, innerSize);

            if (activeProfile != null && config.tileOverlayEnabled()) {
                int clipMinX = (int) Math.floor(centerX - halfDiag);
                int clipMaxX = (int) Math.ceil(centerX + halfDiag);
                int clipMinY = (int) Math.floor(centerY - halfDiag);
                int clipMaxY = (int) Math.ceil(centerY + halfDiag);
                TileOverlay.render(context, viewport, clipMinX, clipMinY, clipMaxX, clipMaxY,
                        activeProfile, tileService, config.tileOpacity());
            }

            if (config.regionsEnabled() && !regions.isEmpty()) {
                RegionOverlay.renderMinimap(context, viewport, regions, config.regionFillEnabled());
            }
            context.getMatrices().pop();

            // Upright screen-space markers (rotated positions, upright icons & labels)
            double rad = Math.toRadians(mapRotationDeg);
            double cos = Math.cos(rad);
            double sin = Math.sin(rad);

            context.getMatrices().push();
            context.getMatrices().translate(0.0F, 0.0F, 320.0F);

            if (!waypoints.isEmpty()) {
                renderMinimapWaypoints(context, viewport, waypoints, x0, y0, x1, y1, cos, sin);
            }
            if (config.externalPoiEnabled() && !pois.isEmpty()) {
                renderMinimapPois(context, viewport, pois, x0, y0, x1, y1, cos, sin);
            }
            if (!players.isEmpty()) {
                renderMinimapPlayers(context, client.textRenderer, viewport, players,
                        player.getGameProfile().getName(), x0, y0, x1, y1, cos, sin,
                        config.minimapLabelsEnabled());
            }

            // Local player arrow at exact center
            float arrowRotation = config.minimapRotate() ? 0.0F : (yaw + 180.0F);
            renderCenterArrow(context, (float) centerX, (float) centerY, arrowRotation);

            context.getMatrices().pop();
        } finally {
            context.disableScissor();
        }

        // 2. Unclipped outer frame, compass markers, and coordinates/territory info bar
        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, 380.0F);

        renderFrame(context, outerX, outerY, outerSize);
        renderCompass(context, client.textRenderer, centerX, centerY, innerSize * 0.5, mapRotationDeg);

        if (config.minimapCoordsEnabled()) {
            ExternalRegion currentRegion = config.regionsEnabled()
                    ? findEnclosingRegion(regions, pos.x, pos.z)
                    : null;
            renderInfoStrip(context, client.textRenderer, outerX, outerY + outerSize + 2, outerSize,
                    pos, currentRegion);
        }

        context.getMatrices().pop();
    }

    private static void renderChunkGrid(DrawContext context, MinimapViewport viewport, int innerSize) {
        if (viewport.pixelsPerBlock() < 0.45) {
            return;
        }
        int stepBlocks = 16;
        int minChunkX = Math.floorDiv((int) Math.floor(viewport.minWorldX()), stepBlocks);
        int maxChunkX = Math.floorDiv((int) Math.ceil(viewport.maxWorldX()), stepBlocks);
        int minChunkZ = Math.floorDiv((int) Math.floor(viewport.minWorldZ()), stepBlocks);
        int maxChunkZ = Math.floorDiv((int) Math.ceil(viewport.maxWorldZ()), stepBlocks);

        int topY = (int) Math.floor(viewport.centerY() - innerSize);
        int botY = (int) Math.ceil(viewport.centerY() + innerSize);
        int leftX = (int) Math.floor(viewport.centerX() - innerSize);
        int rightX = (int) Math.ceil(viewport.centerX() + innerSize);

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            int sx = (int) Math.round(viewport.screenX(cx * (double) stepBlocks));
            int color = (cx == 0) ? 0x306BA8FF : 0x14FFFFFF;
            context.fill(sx, topY, sx + 1, botY, color);
        }
        for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
            int sy = (int) Math.round(viewport.screenY(cz * (double) stepBlocks));
            int color = (cz == 0) ? 0x306BA8FF : 0x14FFFFFF;
            context.fill(leftX, sy, rightX, sy + 1, color);
        }
    }

    private static void renderMinimapWaypoints(DrawContext context, MinimapViewport viewport,
                                               List<XaeroWaypoint> waypoints,
                                               int x0, int y0, int x1, int y1, double cos, double sin) {
        for (XaeroWaypoint wp : waypoints) {
            double dx = (wp.x() + 0.5 - viewport.playerX()) * viewport.pixelsPerBlock();
            double dy = (wp.z() + 0.5 - viewport.playerZ()) * viewport.pixelsPerBlock();
            int sx = (int) Math.round(viewport.centerX() + (dx * cos - dy * sin));
            int sy = (int) Math.round(viewport.centerY() + (dx * sin + dy * cos));
            if (sx < x0 + 2 || sx > x1 - 2 || sy < y0 + 2 || sy > y1 - 2) {
                continue;
            }
            int color = 0xFF000000 | (wp.color() & 0x00FFFFFF);
            context.fill(sx - 3, sy - 3, sx + 3, sy + 3, 0xFF000000);
            context.fill(sx - 2, sy - 2, sx + 2, sy + 2, color);
            context.fill(sx - 1, sy - 1, sx + 1, sy + 1, 0xFFFFFFFF);
        }
    }

    private static void renderMinimapPois(DrawContext context, MinimapViewport viewport, List<ExternalPoi> pois,
                                          int x0, int y0, int x1, int y1, double cos, double sin) {
        for (ExternalPoi poi : pois) {
            double dx = (poi.x() - viewport.playerX()) * viewport.pixelsPerBlock();
            double dy = (poi.z() - viewport.playerZ()) * viewport.pixelsPerBlock();
            int sx = (int) Math.round(viewport.centerX() + (dx * cos - dy * sin));
            int sy = (int) Math.round(viewport.centerY() + (dx * sin + dy * cos));
            if (sx < x0 + 2 || sx > x1 - 2 || sy < y0 + 2 || sy > y1 - 2) {
                continue;
            }
            context.fill(sx - 2, sy - 2, sx + 2, sy + 2, 0xFF000000);
            context.fill(sx - 1, sy - 1, sx + 1, sy + 1, poi.color());
        }
    }

    private static void renderMinimapPlayers(DrawContext context, TextRenderer font, MinimapViewport viewport,
                                             List<ExternalPlayer> players, String selfName,
                                             int x0, int y0, int x1, int y1,
                                             double cos, double sin, boolean showLabels) {
        int drawnLabels = 0;
        for (ExternalPlayer p : players) {
            if (!selfName.isEmpty() && selfName.equalsIgnoreCase(p.name())) {
                continue;
            }
            double dx = (p.x() - viewport.playerX()) * viewport.pixelsPerBlock();
            double dy = (p.z() - viewport.playerZ()) * viewport.pixelsPerBlock();
            int sx = (int) Math.round(viewport.centerX() + (dx * cos - dy * sin));
            int sy = (int) Math.round(viewport.centerY() + (dx * sin + dy * cos));
            if (sx < x0 + 3 || sx > x1 - 3 || sy < y0 + 3 || sy > y1 - 3) {
                continue;
            }

            context.fill(sx - 3, sy - 3, sx + 3, sy + 3, 0xFF000000);
            context.fill(sx - 2, sy - 2, sx + 2, sy + 2, PLAYER_COLOR);
            context.fill(sx - 1, sy - 1, sx + 1, sy + 1, 0xFFFFFFFF);

            if (showLabels && drawnLabels < MAX_MINIMAP_LABELS) {
                drawnLabels++;
                context.drawCenteredTextWithShadow(font, p.name(), sx, sy + 4, PLAYER_COLOR);
            }
        }
    }

    private static void renderCenterArrow(DrawContext context, float cx, float cy, float rotationDeg) {
        context.getMatrices().push();
        context.getMatrices().translate(cx, cy, 40.0F);
        if (Math.abs(rotationDeg) > 0.01f) {
            context.getMatrices().multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rotationDeg));
        }
        // Black outline
        for (int row = 0; row < 11; row++) {
            int half = row / 2 + 1;
            context.fill(-half, row - 6, half, row - 5, 0xFF000000);
        }
        // Bright cyan core
        for (int row = 0; row < 8; row++) {
            int half = row / 2;
            context.fill(-half - (row == 0 ? 1 : 0), row - 5, half + (row == 0 ? 1 : 0), row - 4, 0xFF00F0FF);
        }
        context.getMatrices().pop();
    }

    private static void renderFrame(DrawContext context, int x, int y, int size) {
        int outerBorder = 0xFF0A0E14;
        int innerBevel = 0xFF344254;
        // Outer 1px dark rim
        context.fill(x, y, x + size, y + 1, outerBorder);
        context.fill(x, y + size - 1, x + size, y + size, outerBorder);
        context.fill(x, y, x + 1, y + size, outerBorder);
        context.fill(x + size - 1, y, x + size, y + size, outerBorder);
        // Inner 1px steel accent rim
        context.fill(x + 1, y + 1, x + size - 1, y + 2, innerBevel);
        context.fill(x + 1, y + size - 2, x + size - 1, y + size - 1, innerBevel);
        context.fill(x + 1, y + 1, x + 2, y + size - 1, innerBevel);
        context.fill(x + size - 2, y + 1, x + size - 1, y + size - 1, innerBevel);
    }

    private static void renderCompass(DrawContext context, TextRenderer font,
                                      double cx, double cy, double halfInner, float rotationDeg) {
        double rad = Math.toRadians(rotationDeg);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);

        drawCardinal(context, font, "N", 0.0, -1.0, cx, cy, halfInner, cos, sin, 0xFFFF5555);
        drawCardinal(context, font, "E", 1.0, 0.0, cx, cy, halfInner, cos, sin, 0xFFD0D8E0);
        drawCardinal(context, font, "S", 0.0, 1.0, cx, cy, halfInner, cos, sin, 0xFFD0D8E0);
        drawCardinal(context, font, "W", -1.0, 0.0, cx, cy, halfInner, cos, sin, 0xFFD0D8E0);
    }

    private static void drawCardinal(DrawContext context, TextRenderer font, String letter,
                                     double dirX, double dirZ, double cx, double cy, double halfInner,
                                     double cos, double sin, int color) {
        double rx = dirX * cos - dirZ * sin;
        double rz = dirX * sin + dirZ * cos;
        double maxComp = Math.max(Math.abs(rx), Math.abs(rz));
        if (maxComp < 1e-6) {
            return;
        }
        double scale = (halfInner + 1.0) / maxComp;
        int sx = (int) Math.round(cx + rx * scale);
        int sy = (int) Math.round(cy + rz * scale) - font.fontHeight / 2;
        int w = font.getWidth(letter);
        context.fill(sx - w / 2 - 1, sy - 1, sx + (w + 1) / 2 + 1, sy + font.fontHeight, 0xD00B0F15);
        context.drawCenteredTextWithShadow(font, letter, sx, sy, color);
    }

    private static void renderInfoStrip(DrawContext context, TextRenderer font,
                                        int x, int y, int width, Vec3d pos, ExternalRegion currentRegion) {
        String coords = (int) Math.floor(pos.x) + ", " + (int) Math.floor(pos.y) + ", " + (int) Math.floor(pos.z);
        int stripH = currentRegion != null ? 21 : 11;
        context.fill(x, y, x + width, y + stripH, 0xB80B0F15);
        context.drawCenteredTextWithShadow(font, coords, x + width / 2, y + 2, 0xFFE6EDF3);

        if (currentRegion != null && currentRegion.label() != null && !currentRegion.label().isEmpty()) {
            int color = ensureReadableColor(currentRegion.strokeColor());
            String label = font.trimToWidth(currentRegion.label(), width - 6);
            context.drawCenteredTextWithShadow(font, label, x + width / 2, y + 12, color);
        }
    }

    private static ExternalRegion findEnclosingRegion(List<ExternalRegion> regions, double wx, double wz) {
        if (regions == null || regions.isEmpty()) {
            return null;
        }
        ExternalRegion best = null;
        double smallestArea = Double.POSITIVE_INFINITY;
        for (ExternalRegion region : regions) {
            if (wx < region.minX() || wx > region.maxX() || wz < region.minZ() || wz > region.maxZ()) {
                continue;
            }
            if (containsWorldPoint(region, wx, wz)) {
                double area = (region.maxX() - region.minX()) * (region.maxZ() - region.minZ());
                if (area < smallestArea) {
                    smallestArea = area;
                    best = region;
                }
            }
        }
        return best;
    }

    private static boolean containsWorldPoint(ExternalRegion region, double wx, double wz) {
        List<double[]> rings = region.rings();
        if (rings == null || rings.isEmpty() || !pointInWorldRing(rings.get(0), wx, wz)) {
            return false;
        }
        for (int i = 1; i < rings.size(); i++) {
            if (pointInWorldRing(rings.get(i), wx, wz)) {
                return false;
            }
        }
        return true;
    }

    private static boolean pointInWorldRing(double[] ring, double wx, double wz) {
        int count = ring.length / 2;
        if (count < 3) {
            return false;
        }
        boolean inside = false;
        double x0 = ring[(count - 1) * 2];
        double z0 = ring[(count - 1) * 2 + 1];
        for (int i = 0; i < count; i++) {
            double x1 = ring[i * 2];
            double z1 = ring[i * 2 + 1];
            if (((z1 > wz) != (z0 > wz)) && (wx < (x0 - x1) * (wz - z1) / (z0 - z1 + 1e-9) + x1)) {
                inside = !inside;
            }
            x0 = x1;
            z0 = z1;
        }
        return inside;
    }

    private static int ensureReadableColor(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        if ((0.299 * r + 0.587 * g + 0.114 * b) < 75.0) {
            return 0xFFE0E0E0;
        }
        return 0xFF000000 | (argb & 0x00FFFFFF);
    }
}
