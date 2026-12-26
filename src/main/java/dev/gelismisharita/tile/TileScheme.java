package dev.gelismisharita.tile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Tile (x, z) at abstract zoom n covers [x*B, (x+1)*B) x [z*B, (z+1)*B) blocks, shifted in Z by
 * originZ(), B = blocksPerTile(n).
 * Abstract zoom 0 is always the most detailed; buildTileUrl converts to each server's naming.
 */
public enum TileScheme {
    /** Dynmap HD layout for a top-down (iso_S_90_*) map with PNG output. mapId = map prefix. */
    DYNMAP_FLAT("dynmap_flat", 5, 2.0),
    /** Generic {base}/tiles/{world}/{map}/{zoom}/{x}_{z}.png, 128 blocks per tile at zoom 0. */
    DYNMAP_HIERARCHICAL("dynmap_hier", 5, 2.0),
    /** squaremap with the default zoom.maximum = 3 and 512 px region tiles. */
    SQUAREMAP("squaremap", 3, 2.0),
    /** BlueMap low-res PNG layer (501x1002 images, colour in the top half). */
    BLUEMAP_2X("bluemap", 2, 5.0),
    /** BlueMap high-res PRBM meshes. Inspected and rejected, never rasterized. */
    BLUEMAP_3X("bluemap_3x", 0, 1.0);

    private static final int SQUAREMAP_MAX_ZOOM = 3;

    private final String providerId;
    private final int maxZoom;
    private final double zoomFactor;

    TileScheme(String providerId, int maxZoom, double zoomFactor) {
        this.providerId = providerId;
        this.maxZoom = maxZoom;
        this.zoomFactor = zoomFactor;
    }

    public String providerId() { return providerId; }
    public String imageExtension() { return "png"; }
    public int minZoom() { return 0; }
    public int maxZoom() { return maxZoom; }

    public double blocksPerTile(int zoom, int dynmapPixelsPerBlock) {
        double base = switch (this) {
            case DYNMAP_FLAT -> 128.0 / Math.max(1, dynmapPixelsPerBlock);
            case DYNMAP_HIERARCHICAL -> 128.0;
            case SQUAREMAP -> 512.0;
            case BLUEMAP_2X -> 500.0;
            case BLUEMAP_3X -> 32.0;
        };
        return base * Math.pow(zoomFactor, zoom);
    }

    /**
     * World Z shift of the tile grid. Dynmap's web client (hdmap.js) offsets rows by one
     * base tile: the tile named (x, -z) covers the blocks just north of the abstract cell.
     */
    public double originZ(String baseUrl, int dynmapPixelsPerBlock) {
        if (this != DYNMAP_FLAT || baseUrl.contains("{x}")) return 0.0;
        return -128.0 / Math.max(1, dynmapPixelsPerBlock);
    }

    /** Zoom whose native resolution is closest to the on-screen pixels per block. */
    public int zoomFor(double pixelsPerBlock, int dynmapPixelsPerBlock) {
        if (!(pixelsPerBlock > 0) || maxZoom == 0) return 0;
        double nativePpb = this == DYNMAP_FLAT ? Math.max(1, dynmapPixelsPerBlock) : 1.0;
        int zoom = (int) Math.round(Math.log(nativePpb / pixelsPerBlock) / Math.log(zoomFactor));
        return Math.max(0, Math.min(maxZoom, zoom));
    }

    /** Size in pixels of the part of the image that is map colour: {width, height}. */
    public int[] sourceRegion(int imageWidth, int imageHeight) {
        if (this == BLUEMAP_2X) {
            // 501x1002: drop the 1 px shared edge and the metadata half.
            return new int[] {Math.max(1, imageWidth - 1), Math.max(1, imageHeight / 2 - 1)};
        }
        return new int[] {imageWidth, imageHeight};
    }

    public String buildTileUrl(String baseUrl, String world, String mapId, int zoom, int x, int z) {
        String base = baseUrl.strip();
        if (base.contains("{x}")) {
            return base.replace("{world}", encode(world))
                    .replace("{map}", encode(mapId))
                    .replace("{zoom}", Integer.toString(zoom))
                    .replace("{x}", Integer.toString(x))
                    .replace("{z}", Integer.toString(z));
        }
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return switch (this) {
            case DYNMAP_FLAT -> {
                int k = 1 << zoom;
                int tx = x * k;
                int ty = -z * k;   // Dynmap's tile Y points north
                String prefix = zoom == 0 ? "" : "z".repeat(zoom) + "_";
                yield base + "/tiles/" + encode(world) + "/" + encode(mapId) + "/"
                        + (tx >> 5) + "_" + (ty >> 5) + "/" + prefix + tx + "_" + ty + ".png";
            }
            case DYNMAP_HIERARCHICAL -> base + "/tiles/" + encode(world) + "/" + encode(mapId)
                    + "/" + zoom + "/" + x + "_" + z + ".png";
            case SQUAREMAP -> base + "/tiles/" + encode(world) + "/"
                    + (SQUAREMAP_MAX_ZOOM - zoom) + "/" + x + "_" + z + ".png";
            case BLUEMAP_2X -> base + "/maps/" + encode(mapId) + "/tiles/" + (zoom + 1) + "/"
                    + blueMapPath(x, z) + ".png";
            case BLUEMAP_3X -> base + "/maps/" + encode(mapId) + "/tiles/0/"
                    + blueMapPath(x, z) + ".prbm";
        };
    }

    /** x=12, z=-3 -> "x1/2/z-3" */
    static String blueMapPath(int x, int z) {
        String path = "x" + splitDigits(x) + "z" + splitDigits(z);
        return path.substring(0, path.length() - 1);
    }

    private static String splitDigits(int n) {
        StringBuilder out = new StringBuilder();
        if (n < 0) out.append('-');
        for (char c : Long.toString(Math.abs((long) n)).toCharArray()) {
            out.append(c).append('/');
        }
        return out.toString();
    }

    private static String encode(String segment) {
        String s = segment == null ? "" : segment;
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
