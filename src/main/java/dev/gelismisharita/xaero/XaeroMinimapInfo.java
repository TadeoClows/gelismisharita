package dev.gelismisharita.xaero;

/**
 * Snapshot of Xaero's Minimap HUD geometry and orientation in GUI-scaled pixels.
 *
 * @param centerX        minimap center X in GUI pixels
 * @param centerY        minimap center Y in GUI pixels
 * @param radius         inner map radius in GUI pixels
 * @param pixelsPerBlock scale factor from world blocks to GUI pixels
 * @param circle         true if Xaero's minimap is set to circular mode
 * @param lockNorth      true if north is locked up, false if rotating with player yaw
 */
public record XaeroMinimapInfo(
        double centerX,
        double centerY,
        double radius,
        double pixelsPerBlock,
        boolean circle,
        boolean lockNorth) {
}

