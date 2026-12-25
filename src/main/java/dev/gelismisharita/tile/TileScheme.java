package dev.gelismisharita.tile;

import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.poi.WebMapProvider;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Tile grid of one web map: which images cover a world area, and where each one lies. */
public interface TileScheme {
    /**
     * @param originX world position of the image's top-left corner
     * @param uX      world vector along the image's full top edge
     * @param vX      world vector along the image's full left edge
     */
    record Tile(URI uri, double originX, double originZ, double uX, double uZ, double vX, double vZ) {
    }

    /** Highest zoom level; 0 is the most detailed. */
    int maxZoom();

    /** Image pixels per world block at a zoom level. */
    double pixelsPerBlock(int zoom);

    /** Tiles covering the area at one zoom level, or null if more than {@code limit} are needed. */
    List<Tile> tiles(int zoom, double minX, double minZ, double maxX, double maxZ, int limit);

    /** The part of the image (from its top-left) that holds map colors. */
    default int sourceWidth(int imageWidth, int imageHeight) {
        return imageWidth;
    }

    default int sourceHeight(int imageWidth, int imageHeight) {
        return imageHeight;
    }

    default int chooseZoom(double screenPixelsPerBlock) {
        for (int zoom = maxZoom(); zoom > 0; zoom--) {
            if (pixelsPerBlock(zoom) >= screenPixelsPerBlock * 0.75) {
                return zoom;
            }
        }
        return 0;
    }

    /** Best zoom level that fits within {@code limit} tiles, nearest to the area center first. */
    default List<Tile> visible(double minX, double minZ, double maxX, double maxZ,
                               double screenPixelsPerBlock, int limit) {
        int zoom = chooseZoom(screenPixelsPerBlock);
        double cx = (minX + maxX) / 2;
        double cz = (minZ + maxZ) / 2;
        List<Tile> found = tiles(zoom, minX, minZ, maxX, maxZ, limit);
        while (found == null && zoom < maxZoom()) {
            found = tiles(++zoom, minX, minZ, maxX, maxZ, limit);
        }
        // Zoomed out past the coarsest level: cover the middle only.
        for (double shrink = 0.75; found == null && shrink > 0.001; shrink *= 0.75) {
            found = tiles(zoom, cx - (cx - minX) * shrink, cz - (cz - minZ) * shrink,
                    cx + (maxX - cx) * shrink, cz + (maxZ - cz) * shrink, limit);
        }
        if (found == null) {
            return List.of();
        }
        List<Tile> sorted = new ArrayList<>(found);
        sorted.sort(Comparator.comparingDouble(t -> Math.hypot(
                t.originX() + (t.uX() + t.vX()) / 2 - cx, t.originZ() + (t.uZ() + t.vZ()) / 2 - cz)));
        return sorted;
    }

    static TileScheme blueMap(WebMapProfile profile) {
        String root = WebMapProvider.baseOf(profile) + "/maps/"
                + WebMapProvider.segment(WebMapProvider.worldName(profile)) + "/tiles/";
        return new TileScheme() {
            @Override
            public int maxZoom() {
                return 2;
            }

            @Override
            public double pixelsPerBlock(int zoom) {
                return 1.0 / Math.pow(5, zoom);
            }

            @Override
            public List<Tile> tiles(int zoom, double minX, double minZ, double maxX, double maxZ, int limit) {
                double size = 500 * Math.pow(5, zoom);
                return Grid.tiles(size, minX, minZ, maxX, maxZ, limit, (x, z) ->
                        URI.create(root + (zoom + 1) + "/" + blueMapPath(x, z) + ".png"));
            }

            // Lowres images are 501x1002: colors on top, height data below, one shared border pixel.
            @Override
            public int sourceWidth(int imageWidth, int imageHeight) {
                return imageHeight == imageWidth * 2 ? imageWidth - 1 : imageWidth;
            }

            @Override
            public int sourceHeight(int imageWidth, int imageHeight) {
                return imageHeight == imageWidth * 2 ? imageWidth - 1 : imageHeight;
            }
        };
    }

    /** BlueMap puts every digit but the last in its own folder: (12, -3) is "x1/2/z-3". */
    static String blueMapPath(int x, int z) {
        String encoded = "x" + x + "z" + z;
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            path.append(c);
            if (c >= '0' && c <= '9' && i < encoded.length() - 1) {
                path.append('/');
            }
        }
        return path.toString();
    }

    static TileScheme squaremap(WebMapProfile profile) {
        String root = WebMapProvider.baseOf(profile) + "/tiles/"
                + WebMapProvider.segment(WebMapProvider.worldName(profile)) + "/";
        return new TileScheme() {
            @Override
            public int maxZoom() {
                return 3;
            }

            @Override
            public double pixelsPerBlock(int zoom) {
                return 1.0 / (1 << zoom);
            }

            @Override
            public List<Tile> tiles(int zoom, double minX, double minZ, double maxX, double maxZ, int limit) {
                return Grid.tiles(512 << zoom, minX, minZ, maxX, maxZ, limit, (x, z) ->
                        URI.create(root + (3 - zoom) + "/" + x + "_" + z + ".png"));
            }
        };
    }

    static TileScheme dynmap(WebMapProfile profile, DynmapMapConfig map) {
        String root = WebMapProvider.baseOf(profile) + "/tiles/"
                + WebMapProvider.segment(WebMapProvider.worldName(profile) + map.worldSuffix()) + "/"
                + WebMapProvider.segment(map.prefix()) + "/";
        double det = map.m11() * map.m23() - map.m13() * map.m21();
        return new TileScheme() {
            @Override
            public int maxZoom() {
                return map.zoomLevels();
            }

            @Override
            public double pixelsPerBlock(int zoom) {
                return Math.sqrt(Math.abs(det)) / (1 << zoom);
            }

            @Override
            public List<Tile> tiles(int zoom, double minX, double minZ, double maxX, double maxZ, int limit) {
                int size = map.tilePixels();
                double minU = Double.POSITIVE_INFINITY;
                double minV = Double.POSITIVE_INFINITY;
                double maxU = Double.NEGATIVE_INFINITY;
                double maxV = Double.NEGATIVE_INFINITY;
                for (double x : new double[] {minX, maxX}) {
                    for (double z : new double[] {minZ, maxZ}) {
                        double u = map.m11() * x + map.m13() * z;
                        double v = map.m21() * x + map.m23() * z;
                        minU = Math.min(minU, u);
                        maxU = Math.max(maxU, u);
                        minV = Math.min(minV, v);
                        maxV = Math.max(maxV, v);
                    }
                }
                // Zoomed-out tiles keep base tile numbers: x counts up from the name, y counts down.
                int step = 1 << zoom;
                int firstX = Math.floorDiv((int) Math.floor(minU / size), step) * step;
                int lastX = Math.floorDiv((int) Math.floor(maxU / size), step) * step;
                int firstY = -Math.floorDiv(-(int) Math.floor(minV / size), step) * step;
                int lastY = -Math.floorDiv(-(int) Math.floor(maxV / size), step) * step;
                long count = (long) ((lastX - firstX) / step + 1) * ((lastY - firstY) / step + 1);
                if (count > limit) {
                    return null;
                }
                List<Tile> out = new ArrayList<>();
                String zoomPrefix = zoom == 0 ? "" : "z".repeat(zoom) + "_";
                double span = (double) step * size;
                for (int x = firstX; x <= lastX; x += step) {
                    for (int y = firstY; y <= lastY; y += step) {
                        double u = (double) x * size;
                        double v = (y + 1.0) * size;
                        out.add(new Tile(
                                URI.create(root + (x >> 5) + "_" + (y >> 5) + "/" + zoomPrefix
                                        + x + "_" + y + "." + map.extension()),
                                (map.m23() * u - map.m13() * v) / det,
                                (map.m11() * v - map.m21() * u) / det,
                                map.m23() * span / det, -map.m21() * span / det,
                                map.m13() * span / det, -map.m11() * span / det));
                    }
                }
                return out;
            }
        };
    }

    /** Shared square grid for providers whose tile (0, 0) starts at block (0, 0). */
    final class Grid {
        @FunctionalInterface
        interface Address {
            URI uri(int x, int z);
        }

        private Grid() {
        }

        static List<Tile> tiles(double size, double minX, double minZ, double maxX, double maxZ,
                                int limit, Address address) {
            int x0 = (int) Math.floor(minX / size);
            int x1 = (int) Math.floor(maxX / size);
            int z0 = (int) Math.floor(minZ / size);
            int z1 = (int) Math.floor(maxZ / size);
            if ((long) (x1 - x0 + 1) * (z1 - z0 + 1) > limit) {
                return null;
            }
            List<Tile> out = new ArrayList<>();
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    out.add(new Tile(address.uri(x, z), x * size, z * size, size, 0, 0, size));
                }
            }
            return out;
        }
    }
}
