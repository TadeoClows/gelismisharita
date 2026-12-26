package dev.gelismisharita.ui;

import dev.gelismisharita.minimap.MinimapProjection;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.UUID;

public final class LivePlayerOverlay {

    private static final int HEAD_SIZE = 8;
    private static final int FALLBACK_COLOR = 0xFF00FFFF;
    private static final double SELF_SKIP_EPS = 0.01;

    public void render(net.minecraft.client.gui.DrawContext context,
                       MinimapProjection proj, MinecraftClient client,
                       double playerX, double playerZ, float tickDelta) {
        if (!proj.visible || client == null || client.player == null || client.world == null) return;

        List<AbstractClientPlayerEntity> players = client.world.getPlayers();
        for (AbstractClientPlayerEntity player : players) {
            if (player == null) continue;
            if (player == client.player) continue;
            // Vanilla hides sneaking name tags; do not turn the minimap into a way around it.
            if (player.isInvisible() || player.isSpectator() || player.isSneaking()) continue;
            if (Math.abs(player.getX() - playerX) < SELF_SKIP_EPS
                    && Math.abs(player.getZ() - playerZ) < SELF_SKIP_EPS) continue;

            Vec3d lerped = player.getLerpedPos(tickDelta);
            MinimapProjection.ScreenPos pos =
                    proj.worldToScreen(lerped.x, lerped.z, playerX, playerZ);
            if (!proj.isScreenInsideMask(pos.x(), pos.y())) continue;

            float yaw = player.getYaw(tickDelta);
            float yawRad = (float) Math.toRadians(yaw);
            float headRotation = proj.headingRotation(yaw);

            Identifier skin = getSkinTexture(client, player.getUuid());
            if (skin != null) {
                PlayerHeadIcon.draw(context, skin, pos.x(), pos.y(), HEAD_SIZE, headRotation);
            } else {
                PlayerMarker.draw(context, pos.x(), pos.y(), proj.rotationRadians, yawRad, FALLBACK_COLOR);
            }
        }
    }

    private static Identifier getSkinTexture(MinecraftClient client, UUID uuid) {
        try {
            if (client.getNetworkHandler() == null) return null;
            PlayerListEntry entry = client.getNetworkHandler().getPlayerListEntry(uuid);
            if (entry == null) return null;
            return entry.getSkinTextures() != null ? entry.getSkinTextures().texture() : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
