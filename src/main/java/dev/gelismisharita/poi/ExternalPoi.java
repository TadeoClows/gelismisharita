package dev.gelismisharita.poi;

/**
 * Read-only marker fetched from a web map.
 *
 * @param y     null when the source has no height (Squaremap)
 * @param color ARGB
 */
public record ExternalPoi(
        String id,
        String label,
        double x,
        Integer y,
        double z,
        String dimensionId,
        String category,
        int color,
        String sourceProfileId) {
}

