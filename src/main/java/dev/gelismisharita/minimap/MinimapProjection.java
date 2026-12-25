package dev.gelismisharita.minimap;

/**
 * World blocks to minimap GUI pixels. Pure math, so it works from any geometry source:
 * Xaero's HUD transform or hand-picked center, size and zoom.
 *
 * @param radius   half side of a square minimap, or radius of a round one, in GUI pixels
 * @param anchorX  world X shown at the minimap center
 * @param rotation clockwise screen rotation in radians; 0 keeps north up
 */
public record MinimapProjection(double centerX, double centerY, double radius, double pixelsPerBlock,
                                boolean circle, double anchorX, double anchorZ, double rotation) {

    /** Player-centered projection, either north-locked or turning with the player's yaw. */
    public static MinimapProjection playerCentered(double centerX, double centerY, double radius,
                                                   double pixelsPerBlock, boolean circle, boolean lockNorth,
                                                   double playerX, double playerZ, float yawDegrees) {
        double rotation = lockNorth ? 0.0 : Math.toRadians(180.0 - yawDegrees);
        return new MinimapProjection(centerX, centerY, radius, pixelsPerBlock, circle,
                playerX, playerZ, rotation);
    }

    public double screenX(double worldX, double worldZ) {
        return centerX + ((worldX - anchorX) * Math.cos(rotation)
                - (worldZ - anchorZ) * Math.sin(rotation)) * pixelsPerBlock;
    }

    public double screenY(double worldX, double worldZ) {
        return centerY + ((worldX - anchorX) * Math.sin(rotation)
                + (worldZ - anchorZ) * Math.cos(rotation)) * pixelsPerBlock;
    }

    public double worldX(double screenX, double screenY) {
        return anchorX + ((screenX - centerX) * Math.cos(rotation)
                + (screenY - centerY) * Math.sin(rotation)) / pixelsPerBlock;
    }

    public double worldZ(double screenX, double screenY) {
        return anchorZ + (-(screenX - centerX) * Math.sin(rotation)
                + (screenY - centerY) * Math.cos(rotation)) / pixelsPerBlock;
    }

    /** True if the point is inside the frame, at least {@code margin} pixels from its edge. */
    public boolean contains(double screenX, double screenY, double margin) {
        double limit = radius - margin;
        double dx = screenX - centerX;
        double dy = screenY - centerY;
        return circle ? dx * dx + dy * dy <= limit * limit
                : Math.abs(dx) <= limit && Math.abs(dy) <= limit;
    }

    /** Largest world distance along either axis that can be visible, at any rotation. */
    public double worldReach() {
        return (circle ? radius : radius * Math.sqrt(2.0)) / pixelsPerBlock;
    }
}
