package dev.gelismisharita.config;

import java.net.URI;

/** One web map source plus its calibration against the minimap. Plain Gson DTO. */
public final class WebMapProfile {

    public static final String DEFAULT_NAME = "default";
    public static final double DEFAULT_SCALE = 1.0;
    public static final double DEFAULT_OFFSET = 0.0;

    /** dynmap, dynmap_hier, squaremap, bluemap (PNG low-res) or bluemap_3x (PRBM, rejected). */
    public String provider = "dynmap";
    /** Web root, or a template containing {world} {map} {zoom} {x} {z}. Empty disables tiles. */
    public String baseUrl = "";
    public String world = "world";
    public String mapId = "flat";
    /** Tiles are drawn only in this dimension. Empty means any dimension. */
    public String dimension = "minecraft:overworld";
    /** Dynmap perspective "scale": iso_S_90_lowres = 4, medres = 8, hires = 16. */
    public int dynmapPixelsPerBlock = 4;

    public float opacity = 0.8f;
    public double scaleX = DEFAULT_SCALE;
    public double scaleY = DEFAULT_SCALE;
    public double offsetX = DEFAULT_OFFSET;
    public double offsetY = DEFAULT_OFFSET;

    /** Adds https://, and drops the query, fragment and index.html of a pasted browser URL. */
    public static String normalizeUrl(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String s = raw.strip();
        if (!s.contains("://")) s = "https://" + s;
        if (s.contains("{x}")) return s;          // tile template: keep as written
        int cut = s.indexOf('#');
        if (cut >= 0) s = s.substring(0, cut);
        cut = s.indexOf('?');
        if (cut >= 0) s = s.substring(0, cut);
        if (s.endsWith("/index.html")) s = s.substring(0, s.length() - "/index.html".length());
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    public static boolean isValidUrl(String normalized) {
        try {
            URI uri = URI.create(normalized.replace("{", "").replace("}", ""));
            String scheme = uri.getScheme();
            return uri.getHost() != null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public boolean isConfigured() {
        return isValidUrl(normalizeUrl(baseUrl));
    }

    public WebMapProfile copy() {
        WebMapProfile c = new WebMapProfile();
        c.provider = provider;
        c.baseUrl = baseUrl;
        c.world = world;
        c.mapId = mapId;
        c.dimension = dimension;
        c.dynmapPixelsPerBlock = dynmapPixelsPerBlock;
        c.opacity = opacity;
        c.scaleX = scaleX;
        c.scaleY = scaleY;
        c.offsetX = offsetX;
        c.offsetY = offsetY;
        return c;
    }

    public double effectiveScaleX() { return saneScale(scaleX); }
    public double effectiveScaleY() { return saneScale(scaleY); }
    public double effectiveOffsetX() { return saneOffset(offsetX); }
    public double effectiveOffsetY() { return saneOffset(offsetY); }

    public void resetCalibration() {
        scaleX = DEFAULT_SCALE;
        scaleY = DEFAULT_SCALE;
        offsetX = DEFAULT_OFFSET;
        offsetY = DEFAULT_OFFSET;
    }

    public void ensureDefaults() {
        if (provider == null) provider = "dynmap";
        if (baseUrl == null) baseUrl = "";
        if (world == null) world = "world";
        if (mapId == null) mapId = "flat";
        if (dimension == null) dimension = "minecraft:overworld";
        if (dynmapPixelsPerBlock <= 0) dynmapPixelsPerBlock = 4;
        if (!Float.isFinite(opacity)) opacity = 0.8f;
    }

    private static double saneScale(double v) {
        return Double.isFinite(v) && v > 0 ? Math.max(0.05, Math.min(20.0, v)) : DEFAULT_SCALE;
    }

    private static double saneOffset(double v) {
        return Double.isFinite(v) ? v : DEFAULT_OFFSET;
    }
}
