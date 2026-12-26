package dev.gelismisharita.ui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

public final class TileOverlay {

    private TileOverlay() {}

    public static void draw(DrawContext context, TileQuad quad) {
        if (quad == null || quad.textureId == null || !(quad.width > 0) || !(quad.height > 0)
                || quad.regionWidth <= 0 || quad.regionHeight <= 0) return;

        MatrixStack matrices = context.getMatrices();
        matrices.push();
        try {
            matrices.translate(quad.centerX, quad.centerY, 0.0);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotation(quad.rotationRadians));
            // Draw at source size and scale with floats, so neighbours share exact edges.
            matrices.scale((float) (quad.width / quad.regionWidth),
                    (float) (quad.height / quad.regionHeight), 1f);
            matrices.translate(-quad.regionWidth / 2.0, -quad.regionHeight / 2.0, 0.0);

            // Opacity goes in the vertex colour. RenderSystem.setShaderColor does not work
            // here: DrawContext batches, and the colour is reset before the batch is flushed.
            int alpha = Math.round(Math.max(0f, Math.min(1f, quad.opacity)) * 255f);
            context.drawTexture(
                    RenderLayer::getGuiTextured,
                    quad.textureId,
                    0, 0,
                    0f, 0f,
                    quad.regionWidth, quad.regionHeight,
                    quad.textureWidth, quad.textureHeight,
                    (alpha << 24) | 0x00FFFFFF
            );
        } finally {
            matrices.pop();
        }
    }
}
