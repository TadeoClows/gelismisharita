package dev.gelismisharita.poi;

import java.util.List;

/**
 * Read-only territory (town, faction claim, protected region) from a web map.
 *
 * @param id        matches the id of the {@link ExternalPoi} built from the same marker
 * @param type      "Towny", "Factions", "WorldGuard" or "Region"
 * @param rings     closed polygons as {x0, z0, x1, z1, ...}; filled with the even-odd rule
 * @param fillColor ARGB, alpha 0 when the web map draws no fill
 * @param area      approximate area in square blocks
 */
public record ExternalRegion(
        String id,
        String label,
        String group,
        String type,
        List<double[]> rings,
        int fillColor,
        int lineColor,
        double minX,
        double minZ,
        double maxX,
        double maxZ,
        double area,
        String dimensionId,
        String sourceProfileId) {
}
