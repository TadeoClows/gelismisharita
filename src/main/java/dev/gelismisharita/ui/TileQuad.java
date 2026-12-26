package dev.gelismisharita.ui;

import net.minecraft.util.Identifier;

/** One tile to draw: on-screen size in GUI pixels, plus the source region inside the texture. */
public final class TileQuad {

    public final Identifier textureId;
    public final double centerX;
    public final double centerY;
    public final double width;
    public final double height;
    public final float rotationRadians;
    public final float opacity;
    public final int regionWidth;
    public final int regionHeight;
    public final int textureWidth;
    public final int textureHeight;

    public TileQuad(Identifier textureId, double centerX, double centerY,
                    double width, double height, float rotationRadians, float opacity,
                    int regionWidth, int regionHeight, int textureWidth, int textureHeight) {
        this.textureId = textureId;
        this.centerX = centerX;
        this.centerY = centerY;
        this.width = width;
        this.height = height;
        this.rotationRadians = rotationRadians;
        this.opacity = opacity;
        this.regionWidth = regionWidth;
        this.regionHeight = regionHeight;
        this.textureWidth = textureWidth;
        this.textureHeight = textureHeight;
    }
}
