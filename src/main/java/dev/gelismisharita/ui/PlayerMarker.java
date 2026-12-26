package dev.gelismisharita.ui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

public final class PlayerMarker {

    private PlayerMarker() {}

    public static void draw(DrawContext context, double screenX, double screenY,
                            float mapRotationRadians, float playerYawRadians, int color) {
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        try {
            matrices.translate(screenX, screenY, 0);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotation(mapRotationRadians));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotation((float) (Math.PI + playerYawRadians)));

            context.fill(-1, -6, 1, -4, color);
            context.fill(-2, -4, 2, -2, color);
            context.fill(-3, -2, 3, 4, color);
        } finally {
            matrices.pop();
        }
    }
}
