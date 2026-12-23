package dev.gelismisharita.poi;

import java.util.List;

/**
 * Polygon/area territory fetched from a web map (Towny, Factions, WorldGuard, Claim plugins).
 *
 * @param rings       Outer ring at index 0, optional interior hole rings at index 1..N.
 *                    Each ring is a flat array [x0, z0, x1, z1, ...] in world block coordinates.
 * @param strokeColor ARGB outline color
 * @param fillColor   ARGB interior fill color
 * @param lineWidth   Outline thickness in pixels
 */
public record ExternalRegion(
        String id,
        String label,
        String category,
        String dimensionId,
        List<double[]> rings,
        double minX,
        double maxX,
        double minZ,
        double maxZ,
        double centerX,
        double centerZ,
        int strokeColor,
        int fillColor,
        float lineWidth,
        String sourceProfileId) {
}
