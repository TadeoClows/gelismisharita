package dev.gelismisharita.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.poi.ExternalPlayer;
import dev.gelismisharita.poi.ExternalPoi;
import dev.gelismisharita.poi.PlayerService;
import dev.gelismisharita.poi.WebMapProvider;
import dev.gelismisharita.state.MapSourceState;
import dev.gelismisharita.tile.TileService;
import dev.gelismisharita.xaero.XaeroBridge;
import dev.gelismisharita.xaero.XaeroMinimapInfo;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Renders WebMap tiles (when north-locked), live WebMap players (with Steve head icons),
 * and external POIs strictly clipped inside Xaero's Minimap HUD.
 */
final class MinimapOverlay {
    private static final int HEAD_SIZE = 6;
    private static final int MAX_MINIMAP_POI_LABELS = 8;
    private static final int MAX_MINIMAP_PLAYERS = 12;
    private static final int MAX_VISIBLE_TILES_PER_AXIS = 6;
    private static final int NAME_COLOR = 0xFF4CFF72;

    private record ProjectedPoint(int x, int y, boolean clamped) {
    }

    private record PoiMarker(int x, int y, ExternalPoi poi) {
    }

    private record PlayerPin(int x, int y, boolean clamped, ExternalPlayer player) {
    }

    private MinimapOverlay() {
    }

    static void register(ModConfig config, MapSourceState state, PlayerService playerService) {
        register(config, state, playerService, null);
    }

    static void register(ModConfig config, MapSourceState state, PlayerService playerService, TileService tileService) {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!config.minimapOverlayEnabled() || client.world == null || client.player == null) {
                return;
            }
            ScopeKey scope = state.currentScope();
            if (scope == null) {
                return;
            }
            state.refresh(scope, false);
            if (config.livePlayersEnabled()) {
                state.active(scope).ifPresent(active -> playerService.poll(scope, active));
            }
        });

        HudRenderCallback.EVENT.register((context, tickCounter) -> {
            if (!config.minimapOverlayEnabled()) {
                return;
            }
            MinecraftClient client = MinecraftClient.getInstance();
            ClientPlayerEntity player = client.player;
            if (player == null || client.world == null || client.options.hudHidden) {
                return;
            }
            if (XaeroBridge.isWorldMap(client.currentScreen)) {
                return;
            }

            ScopeKey scope = state.currentScope();
            if (scope == null) {
                return;
            }
            Optional<WebMapProfile> activeProfile = state.active(scope);
            if (activeProfile.isEmpty()) {
                return;
            }

            XaeroMinimapInfo minimap = XaeroBridge.minimapInfo();
            if (minimap == null || minimap.radius() <= 0 || minimap.pixelsPerBlock() <= 0) {
                return;
            }

            float tickDelta = tickCounter.getTickDelta(true);
            Vec3d selfPos = player.getLerpedPos(tickDelta);
            float yaw = player.getYaw(tickDelta);

            List<PoiMarker> poiMarkers = List.of();
            if (config.externalPoiEnabled()) {
                List<ExternalPoi> pois = state.visiblePois(scope);
                if (!pois.isEmpty()) {
                    poiMarkers = projectPois(pois, selfPos, yaw, minimap);
                }
            }

            List<PlayerPin> playerPins = List.of();
            if (config.livePlayersEnabled()) {
                List<ExternalPlayer> players = playerService.players(scope, activeProfile.get());
                if (!players.isEmpty()) {
                    playerPins = projectPlayers(players, player.getGameProfile().getName(), selfPos, yaw, minimap);
                }
            }

            boolean drawTiles = tileService != null && config.tileOverlayEnabled() && minimap.lockNorth();
            if (!drawTiles && poiMarkers.isEmpty() && playerPins.isEmpty()) {
                return;
            }

            renderOverlay(context, client.textRenderer, minimap,
                    drawTiles ? activeProfile.get() : null, tileService, selfPos, poiMarkers, playerPins);
        });
    }

    private static List<PoiMarker> projectPois(List<ExternalPoi> pois, Vec3d selfPos,
                                               float yaw, XaeroMinimapInfo minimap) {
        List<PoiMarker> out = new ArrayList<>();
        for (ExternalPoi poi : pois) {
            ProjectedPoint pt = project(poi.x(), poi.z(), selfPos, yaw, minimap, false);
            if (pt != null) {
                out.add(new PoiMarker(pt.x(), pt.y(), poi));
            }
        }
        return out;
    }

    private static List<PlayerPin> projectPlayers(List<ExternalPlayer> players, String selfName,
                                                  Vec3d selfPos, float yaw, XaeroMinimapInfo minimap) {
        List<PlayerPin> out = new ArrayList<>();
        for (ExternalPlayer p : players) {
            if (selfName != null && !selfName.isEmpty() && selfName.equalsIgnoreCase(p.name())) {
                continue;
            }
            ProjectedPoint pt = project(p.x(), p.z(), selfPos, yaw, minimap, false);
            if (pt != null) {
                out.add(new PlayerPin(pt.x(), pt.y(), pt.clamped(), p));
                if (out.size() >= MAX_MINIMAP_PLAYERS) {
                    break;
                }
            }
        }
        return out;
    }

    private static ProjectedPoint project(double targetX, double targetZ, Vec3d selfPos,
                                          float yawDegrees, XaeroMinimapInfo minimap, boolean clampToEdge) {
        double dx = targetX - selfPos.x;
        double dz = targetZ - selfPos.z;

        double offsetX;
        double offsetY;
        if (minimap.lockNorth()) {
            offsetX = dx * minimap.pixelsPerBlock();
            offsetY = dz * minimap.pixelsPerBlock();
        } else {
            double rad = Math.toRadians(yawDegrees);
            double sin = Math.sin(rad);
            double cos = Math.cos(rad);
            double right = -dx * cos - dz * sin;
            double down = dx * sin - dz * cos;
            offsetX = right * minimap.pixelsPerBlock();
            offsetY = down * minimap.pixelsPerBlock();
        }

        double radius = minimap.radius();
        boolean clamped = false;
        if (minimap.circle()) {
            double dist = Math.hypot(offsetX, offsetY);
            if (dist > radius) {
                if (!clampToEdge) {
                    return null;
                }
                double factor = radius / dist;
                offsetX *= factor;
                offsetY *= factor;
                clamped = true;
            }
        } else {
            double maxAbs = Math.max(Math.abs(offsetX), Math.abs(offsetY));
            if (maxAbs > radius) {
                if (!clampToEdge) {
                    return null;
                }
                double factor = radius / maxAbs;
                offsetX *= factor;
                offsetY *= factor;
                clamped = true;
            }
        }

        int sx = (int) Math.round(minimap.centerX() + offsetX);
        int sy = (int) Math.round(minimap.centerY() + offsetY);
        return new ProjectedPoint(sx, sy, clamped);
    }

    private static boolean insideMinimap(int x, int y, int cx, int cy, int r, boolean circle) {
        int dx = x - cx;
        int dy = y - cy;
        if (circle) {
            return (dx * dx + dy * dy) <= (r * r);
        }
        return Math.abs(dx) <= r && Math.abs(dy) <= r;
    }

    private static void renderOverlay(DrawContext context, TextRenderer font,
                                      XaeroMinimapInfo minimap, WebMapProfile profile,
                                      TileService tileService, Vec3d selfPos,
                                      List<PoiMarker> pois, List<PlayerPin> players) {
        int r = (int) Math.ceil(minimap.radius());
        int cx = (int) Math.round(minimap.centerX());
        int cy = (int) Math.round(minimap.centerY());

        int sx0 = cx - r;
        int sy0 = cy - r;
        int sx1 = cx + r;
        int sy1 = cy + r;

        context.enableScissor(sx0, sy0, sx1, sy1);
        context.getMatrices().push();
        try {
            if (profile != null && tileService != null && minimap.lockNorth()) {
                renderTiles(context, minimap, profile, tileService, selfPos);
            }

            context.getMatrices().translate(0.0F, 0.0F, 260.0F);

            boolean drawPoiLabels = pois.size() <= MAX_MINIMAP_POI_LABELS;
            for (PoiMarker marker : pois) {
                int x = marker.x();
                int y = marker.y();
                if (!insideMinimap(x, y, cx, cy, r, minimap.circle())) {
                    continue;
                }
                context.fill(x - 2, y - 2, x + 2, y + 2, 0xFF000000);
                context.fill(x - 1, y - 1, x + 1, y + 1, marker.poi().color());
                if (drawPoiLabels) {
                    drawTinyLabel(context, font, marker.poi().label(), x, y + 4, 0xFFFFFFFF);
                }
            }

            for (PlayerPin pin : players) {
                int x = pin.x();
                int y = pin.y();
                if (!insideMinimap(x, y, cx, cy, r, minimap.circle())) {
                    continue;
                }
                int border = pin.clamped() ? 0xFF4CFF72 : 0xFF000000;
                PlayerHeadIcon.draw(context, x, y, HEAD_SIZE, border);
                drawTinyLabel(context, font, pin.player().name(), x, y + 5, NAME_COLOR);
            }
        } finally {
            context.getMatrices().pop();
            context.disableScissor();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static void renderTiles(DrawContext context, XaeroMinimapInfo minimap,
                                    WebMapProfile profile, TileService tileService, Vec3d selfPos) {
        WebMapProvider provider = WebMapProvider.of(profile.type());
        double ppb = minimap.pixelsPerBlock();
        int zoom = chooseZoom(provider, ppb);
        int blocksPerTile = provider.blocksPerTile(zoom);
        if (blocksPerTile <= 0) {
            return;
        }

        double halfBlocks = (minimap.radius() / ppb) + blocksPerTile * 0.5;
        double minWorldX = selfPos.x - halfBlocks;
        double maxWorldX = selfPos.x + halfBlocks;
        double minWorldZ = selfPos.z - halfBlocks;
        double maxWorldZ = selfPos.z + halfBlocks;

        int minTileX = Math.floorDiv((int) Math.floor(minWorldX), blocksPerTile);
        int maxTileX = Math.floorDiv((int) Math.floor(maxWorldX), blocksPerTile);
        int minTileZ = Math.floorDiv((int) Math.floor(minWorldZ), blocksPerTile);
        int maxTileZ = Math.floorDiv((int) Math.floor(maxWorldZ), blocksPerTile);

        if ((maxTileX - minTileX + 1) > MAX_VISIBLE_TILES_PER_AXIS
                || (maxTileZ - minTileZ + 1) > MAX_VISIBLE_TILES_PER_AXIS) {
            int centerTileX = Math.floorDiv((int) Math.floor(selfPos.x), blocksPerTile);
            int centerTileZ = Math.floorDiv((int) Math.floor(selfPos.z), blocksPerTile);
            int halfSpan = MAX_VISIBLE_TILES_PER_AXIS / 2;
            minTileX = centerTileX - halfSpan;
            maxTileX = centerTileX + halfSpan;
            minTileZ = centerTileZ - halfSpan;
            maxTileZ = centerTileZ + halfSpan;
        }

        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, 240.0F);
        try {
            for (int tz = minTileZ; tz <= maxTileZ; tz++) {
                for (int tx = minTileX; tx <= maxTileX; tx++) {
                    TileService.TileTexture tex = tileService.texture(profile, zoom, tx, tz);
                    if (tex == null) {
                        continue;
                    }
                    double tileWorldX0 = (double) tx * blocksPerTile;
                    double tileWorldZ0 = (double) tz * blocksPerTile;
                    double tileWorldX1 = (double) (tx + 1) * blocksPerTile;
                    double tileWorldZ1 = (double) (tz + 1) * blocksPerTile;

                    int x0 = (int) Math.floor(minimap.centerX() + (tileWorldX0 - selfPos.x) * ppb);
                    int y0 = (int) Math.floor(minimap.centerY() + (tileWorldZ0 - selfPos.z) * ppb);
                    int x1 = (int) Math.ceil(minimap.centerX() + (tileWorldX1 - selfPos.x) * ppb);
                    int y1 = (int) Math.ceil(minimap.centerY() + (tileWorldZ1 - selfPos.z) * ppb);

                    int w = x1 - x0;
                    int h = y1 - y0;
                    if (w <= 0 || h <= 0) {
                        continue;
                    }

                    context.drawTexture(
                            RenderLayer::getGuiTextured,
                            tex.id(),
                            x0, y0,
                            0.0F, 0.0F,
                            w, h,
                            w, h
                    );
                }
            }
        } finally {
            context.getMatrices().pop();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static int chooseZoom(WebMapProvider provider, double pixelsPerBlock) {
        int maxZoom = provider.maxZoom();
        int bestZoom = 0;
        double bestDiff = Double.MAX_VALUE;
        for (int z = 0; z <= maxZoom; z++) {
            double bpt = provider.blocksPerTile(z);
            double tilePx = bpt * pixelsPerBlock;
            double diff = Math.abs(Math.log(Math.max(1.0, tilePx) / 256.0));
            if (diff < bestDiff) {
                bestDiff = diff;
                bestZoom = z;
            }
        }
        return bestZoom;
    }

    private static void drawTinyLabel(DrawContext context, TextRenderer font, String text,
                                      int centerX, int topY, int color) {
        if (text == null || text.isEmpty()) {
            return;
        }
        context.getMatrices().push();
        try {
            context.getMatrices().translate(centerX, topY, 0.0F);
            context.getMatrices().scale(0.65F, 0.65F, 1.0F);
            int width = font.getWidth(text);
            context.fill(-width / 2 - 2, -1, (width + 1) / 2 + 2, font.fontHeight, 0xA0101010);
            context.drawCenteredTextWithShadow(font, text, 0, 0, color);
        } finally {
            context.getMatrices().pop();
        }
    }
}
