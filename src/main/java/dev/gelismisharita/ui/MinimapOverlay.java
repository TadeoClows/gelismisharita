package dev.gelismisharita.ui;

import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.poi.ExternalPlayer;
import dev.gelismisharita.poi.ExternalPoi;
import dev.gelismisharita.poi.PlayerService;
import dev.gelismisharita.state.MapSourceState;
import dev.gelismisharita.xaero.XaeroBridge;
import dev.gelismisharita.xaero.XaeroMinimapInfo;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders live WebMap players (with Steve head icons) and external POIs directly on
 * Xaero's Minimap HUD while exploring in-game.
 */
final class MinimapOverlay {
    private static final int HEAD_SIZE = 6;
    private static final int MAX_MINIMAP_POI_LABELS = 8;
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
            if (scope == null || state.active(scope).isEmpty()) {
                return;
            }

            XaeroMinimapInfo minimap = XaeroBridge.minimapInfo();
            if (minimap == null) {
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
                List<ExternalPlayer> players = state.active(scope)
                        .map(p -> playerService.players(scope, p))
                        .orElse(List.of());
                if (!players.isEmpty()) {
                    playerPins = projectPlayers(players, player.getGameProfile().getName(), selfPos, yaw, minimap);
                }
            }

            if (poiMarkers.isEmpty() && playerPins.isEmpty()) {
                return;
            }

            renderOverlay(context, client.textRenderer, poiMarkers, playerPins);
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
            ProjectedPoint pt = project(p.x(), p.z(), selfPos, yaw, minimap, true);
            if (pt != null) {
                out.add(new PlayerPin(pt.x(), pt.y(), pt.clamped(), p));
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

    private static void renderOverlay(DrawContext context, TextRenderer font,
                                      List<PoiMarker> pois, List<PlayerPin> players) {
        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, 260.0F);

        boolean drawPoiLabels = pois.size() <= MAX_MINIMAP_POI_LABELS;
        for (PoiMarker marker : pois) {
            int x = marker.x();
            int y = marker.y();
            context.fill(x - 2, y - 2, x + 2, y + 2, 0xFF000000);
            context.fill(x - 1, y - 1, x + 1, y + 1, marker.poi().color());
            if (drawPoiLabels) {
                drawTinyLabel(context, font, marker.poi().label(), x, y + 4, 0xFFFFFFFF);
            }
        }

        for (PlayerPin pin : players) {
            int x = pin.x();
            int y = pin.y();
            int border = pin.clamped() ? 0xFF4CFF72 : 0xFF000000;
            PlayerHeadIcon.draw(context, x, y, HEAD_SIZE, border);
            drawTinyLabel(context, font, pin.player().name(), x, y + 5, NAME_COLOR);
        }

        context.getMatrices().pop();
    }

    private static void drawTinyLabel(DrawContext context, TextRenderer font, String text,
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
