package dev.gelismisharita.ui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/** Live arrow for the local player. Independent of web map state. */
record PlayerMarker(float x, float y, float yaw, Vec3d position, String label) {
    private static final int HOVER_RADIUS = 7;

    /** Null when there is nothing to draw, e.g. the map shows another dimension. */
    static PlayerMarker locate(Screen screen, String viewedDimension, String configuredLabel,
                               PoiOverlay.Blocked blocked) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null
                || !client.world.getRegistryKey().getValue().toString().equals(viewedDimension)) {
            return null;
        }
        MapProjection projection = MapProjection.of(screen);
        if (projection == null) {
            return null;
        }
        float tickDelta = client.getRenderTickCounter().getTickDelta(true);
        Vec3d position = player.getLerpedPos(tickDelta);
        double x = projection.screenX(position.x);
        double y = projection.screenY(position.z);
        if (x < 0 || y < 0 || x > screen.width || y > screen.height || blocked.test(x, y)) {
            return null;
        }
        String label = configuredLabel.isEmpty() ? player.getGameProfile().getName() : configuredLabel;
        return new PlayerMarker((float) x, (float) y, player.getYaw(tickDelta), position, label);
    }

    boolean isHovered(int mouseX, int mouseY) {
        float dx = mouseX - x;
        float dy = mouseY - y;
        return dx * dx + dy * dy <= HOVER_RADIUS * HOVER_RADIUS;
    }

    void render(DrawContext context, int mouseX, int mouseY) {
        TextRenderer font = MinecraftClient.getInstance().textRenderer;
        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, 420.0F);

        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0.0F);
        // The arrow is drawn pointing up; yaw 0 faces south, which is down on the map.
        context.getMatrices().multiply(RotationAxis.POSITIVE_Z.rotationDegrees(yaw + 180.0F));
        for (int row = 0; row < 14; row++) {
            int half = row / 2 + 1;
            context.fill(-half, row - 8, half, row - 7, 0xFF000000);
        }
        for (int row = 0; row < 10; row++) {
            int half = row / 2;
            context.fill(-half - (row == 0 ? 1 : 0), row - 6, half + (row == 0 ? 1 : 0), row - 5, 0xFF00F0FF);
        }
        context.getMatrices().pop();

        context.drawCenteredTextWithShadow(font, label, Math.round(x), Math.round(y) + 9, 0xFF00F0FF);
        if (isHovered(mouseX, mouseY)) {
            context.drawTooltip(font, List.of(
                    Text.literal(label),
                    Text.literal("X: " + (int) Math.floor(position.x)
                            + ", Y: " + (int) Math.floor(position.y)
                            + ", Z: " + (int) Math.floor(position.z))), mouseX, mouseY);
        }
        context.getMatrices().pop();
    }
}

