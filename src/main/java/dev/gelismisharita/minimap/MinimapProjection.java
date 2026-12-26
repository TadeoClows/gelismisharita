package dev.gelismisharita.minimap;

import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.xaero.XaeroBridge;
import dev.gelismisharita.xaero.XaeroMinimapInfo;

public final class MinimapProjection {

    public final boolean visible;
    public final boolean guiMapOpen;
    public final boolean hudHidden;
    public final double centerX;
    public final double centerY;
    public final double fullSize;
    public final double innerSize;
    public final XaeroBridge.Shape shape;
    public final double pixelsPerBlock;
    public final float rotationRadians;
    public final boolean lockNorth;
    public final double calScaleX, calScaleY;
    public final double calOffsetX, calOffsetY;
    public final int guiScale;

    private MinimapProjection(boolean visible, boolean guiMapOpen, boolean hudHidden,
                              double centerX, double centerY, double fullSize, double innerSize,
                              XaeroBridge.Shape shape, double pixelsPerBlock,
                              float rotationRadians, boolean lockNorth,
                              double calScaleX, double calScaleY,
                              double calOffsetX, double calOffsetY, int guiScale) {
        this.visible = visible;
        this.guiMapOpen = guiMapOpen;
        this.hudHidden = hudHidden;
        this.centerX = centerX;
        this.centerY = centerY;
        this.fullSize = fullSize;
        this.innerSize = innerSize;
        this.shape = shape;
        this.pixelsPerBlock = pixelsPerBlock;
        this.rotationRadians = rotationRadians;
        this.lockNorth = lockNorth;
        this.calScaleX = calScaleX;
        this.calScaleY = calScaleY;
        this.calOffsetX = calOffsetX;
        this.calOffsetY = calOffsetY;
        this.guiScale = guiScale;
    }

    public static MinimapProjection compute(XaeroMinimapInfo info,
                                            WebMapProfile profile,
                                            float playerYaw,
                                            boolean guiMapOpen) {
        boolean available = info != null && info.available;
        boolean hudHidden = info != null && info.hudHidden;
        XaeroBridge.Shape shape = info != null ? info.shape : XaeroBridge.Shape.SQUARE;
        double centerX = info != null ? info.centerX : 0.0;
        double centerY = info != null ? info.centerY : 0.0;
        double fullSize = info != null ? info.fullSize : 0.0;
        double pixelsPerBlock = info != null ? info.pixelsPerBlock : 0.0;
        boolean lockNorth = info != null && info.lockNorth;
        int guiScale = info != null ? info.guiScale : 1;

        double calScaleX = profile != null ? profile.effectiveScaleX() : WebMapProfile.DEFAULT_SCALE;
        double calScaleY = profile != null ? profile.effectiveScaleY() : WebMapProfile.DEFAULT_SCALE;
        double calOffsetX = profile != null ? profile.effectiveOffsetX() : WebMapProfile.DEFAULT_OFFSET;
        double calOffsetY = profile != null ? profile.effectiveOffsetY() : WebMapProfile.DEFAULT_OFFSET;

        float rotation = computeRotation(lockNorth, playerYaw);
        double inner = ShapeClipper.innerSize(
                shape == XaeroBridge.Shape.CIRCLE ? ShapeClipper.Shape.CIRCLE : ShapeClipper.Shape.SQUARE,
                fullSize);

        boolean validGeometry = fullSize > 0.0 && pixelsPerBlock > 0.0
                && Double.isFinite(fullSize) && Double.isFinite(pixelsPerBlock);
        boolean visible = available && !hudHidden && !guiMapOpen && validGeometry;

        return new MinimapProjection(visible, guiMapOpen, hudHidden,
                centerX, centerY, fullSize, inner, shape, pixelsPerBlock,
                rotation, lockNorth, calScaleX, calScaleY, calOffsetX, calOffsetY, guiScale);
    }

    private static float computeRotation(boolean lockNorth, float playerYaw) {
        if (lockNorth) return 0f;
        return (float) Math.toRadians(180.0 - playerYaw);
    }

    public ScreenPos worldToScreen(double worldX, double worldZ, double playerX, double playerZ) {
        double dx = (worldX - playerX) * pixelsPerBlock * calScaleX;
        double dz = (worldZ - playerZ) * pixelsPerBlock * calScaleY;
        double cos = Math.cos(rotationRadians);
        double sin = Math.sin(rotationRadians);
        double rotX = dx * cos - dz * sin;
        double rotZ = dx * sin + dz * cos;
        return new ScreenPos(centerX + rotX + calOffsetX, centerY + rotZ + calOffsetY);
    }

    public WorldPos screenToWorld(double screenX, double screenY, double playerX, double playerZ) {
        double sx = screenX - centerX - calOffsetX;
        double sy = screenY - centerY - calOffsetY;
        double cos = Math.cos(rotationRadians);
        double sin = Math.sin(rotationRadians);
        double worldDx = sx * cos + sy * sin;
        double worldDz = -sx * sin + sy * cos;
        return new WorldPos(
                playerX + worldDx / (pixelsPerBlock * calScaleX),
                playerZ + worldDz / (pixelsPerBlock * calScaleY));
    }

    /** Screen rotation for an up-pointing glyph of an entity with this yaw (degrees). */
    public float headingRotation(float yawDegrees) {
        return (float) (rotationRadians + Math.toRadians(yawDegrees) + Math.PI);
    }

    /** World-space box covering the whole mask, including its corners when rotated. */
    public WorldBounds visibleWorldBounds(double playerX, double playerZ) {
        double half = innerSize / 2.0;
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            double sx = centerX + ((i & 1) == 0 ? -half : half);
            double sy = centerY + ((i & 2) == 0 ? -half : half);
            WorldPos p = screenToWorld(sx, sy, playerX, playerZ);
            minX = Math.min(minX, p.x());
            maxX = Math.max(maxX, p.x());
            minZ = Math.min(minZ, p.z());
            maxZ = Math.max(maxZ, p.z());
        }
        return new WorldBounds(minX, maxX, minZ, maxZ);
    }

    public boolean isScreenInsideMask(double screenX, double screenY) {
        double half = innerSize / 2.0;
        ShapeClipper.Shape s = shape == XaeroBridge.Shape.CIRCLE
                ? ShapeClipper.Shape.CIRCLE : ShapeClipper.Shape.SQUARE;
        return ShapeClipper.isInside(s, screenX - centerX, screenY - centerY, half);
    }

    public double snapToPhysicalPixel(double guiCoord) {
        if (guiScale <= 1) return Math.round(guiCoord);
        double step = 1.0 / guiScale;
        return Math.round(guiCoord / step) * step;
    }

    public record ScreenPos(double x, double y) {}
    public record WorldPos(double x, double z) {}
    public record WorldBounds(double minX, double maxX, double minZ, double maxZ) {}
}
