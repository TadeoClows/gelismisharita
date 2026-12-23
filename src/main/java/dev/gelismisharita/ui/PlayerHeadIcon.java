package dev.gelismisharita.ui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.util.Identifier;

/**
 * Draws the built-in 8x8 Steve face (base + hat layer) from Minecraft's default skin texture.
 * Requires zero network requests and zero extra GPU textures.
 */
final class PlayerHeadIcon {
    private static final Identifier STEVE_SKIN = DefaultSkinHelper.getSteve().texture();

    private PlayerHeadIcon() {
    }

    static void draw(DrawContext context, int centerX, int centerY, int size, int borderColor) {
        int half = size / 2;
        int x = centerX - half;
        int y = centerY - half;

        // 1px outer frame for high contrast over any map terrain
        context.fill(x - 1, y - 1, x + size + 1, y + size + 1, borderColor);

        // Base head face (8x8 region at u=8, v=8 on 64x64 skin)
        context.drawTexture(
                RenderLayer::getGuiTextured,
                STEVE_SKIN,
                x, y,
                8.0F, 8.0F,
                size, size,
                8, 8,
                64, 64,
                0xFFFFFFFF
        );

        // Hat / hair overlay layer (8x8 region at u=40, v=8 on 64x64 skin)
        context.drawTexture(
                RenderLayer::getGuiTextured,
                STEVE_SKIN,
                x, y,
                40.0F, 8.0F,
                size, size,
                8, 8,
                64, 64,
                0xFFFFFFFF
        );
    }
}

