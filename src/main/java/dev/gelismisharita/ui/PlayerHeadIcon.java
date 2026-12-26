package dev.gelismisharita.ui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;

public final class PlayerHeadIcon {

    private static final float FACE_U = 8f;
    private static final float HAT_U = 40f;
    private static final float FACE_V = 8f;
    private static final int FACE_PIXELS = 8;
    private static final int SKIN_TEXTURE_SIZE = 64;

    private PlayerHeadIcon() {}

    public static void draw(DrawContext context, Identifier skinTexture,
                            double screenX, double screenY,
                            int size, float rotationRadians) {
        if (skinTexture == null || size <= 0) return;

        MatrixStack matrices = context.getMatrices();
        matrices.push();
        try {
            matrices.translate(screenX, screenY, 0.0);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotation(rotationRadians));
            int half = size / 2;
            for (float u : new float[] {FACE_U, HAT_U}) {
                context.drawTexture(
                        RenderLayer::getGuiTextured,
                        skinTexture,
                        -half, -half,
                        u, FACE_V,
                        size, size,
                        FACE_PIXELS, FACE_PIXELS,
                        SKIN_TEXTURE_SIZE, SKIN_TEXTURE_SIZE
                );
            }
        } finally {
            matrices.pop();
        }
    }
}
