package dev.gelismisharita.ui;

import dev.gelismisharita.tile.TileScheme;
import dev.gelismisharita.tile.TileService;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.math.RotationAxis;

/** Draws one tile image as a rotated, scaled rectangle. */
final class TileQuad {
    private TileQuad() {
    }

    /**
     * @param x0 screen position of the image's top-left corner
     * @param x1 screen position of its top-right corner
     * @param x2 screen position of its bottom-left corner
     */
    static void draw(DrawContext context, TileScheme scheme, TileService.TileTexture texture,
                     double x0, double y0, double x1, double y1, double x2, double y2,
                     float z, int argb) {
        int width = scheme.sourceWidth(texture.width(), texture.height());
        int height = scheme.sourceHeight(texture.width(), texture.height());
        double angle = Math.atan2(y1 - y0, x1 - x0);

        context.getMatrices().push();
        context.getMatrices().translate((float) x0, (float) y0, z);
        context.getMatrices().multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) Math.toDegrees(angle)));
        context.getMatrices().scale(
                (float) (Math.hypot(x1 - x0, y1 - y0) / width),
                (float) (Math.hypot(x2 - x0, y2 - y0) / height), 1.0F);
        context.drawTexture(RenderLayer::getGuiTextured, texture.id(), 0, 0, 0.0F, 0.0F,
                width, height, width, height, texture.width(), texture.height(), argb);
        context.getMatrices().pop();
    }

    static int argb(float opacity) {
        return Math.clamp(Math.round(opacity * 255.0F), 16, 255) << 24 | 0x00FFFFFF;
    }
}
