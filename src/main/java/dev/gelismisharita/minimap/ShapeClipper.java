package dev.gelismisharita.minimap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Clipping and hit testing against a square or round minimap frame.
 * A ring is a closed polygon stored as {x0, y0, x1, y1, ...}.
 */
public final class ShapeClipper {
    private static final int CIRCLE_BAND = 4;

    /** One pixel row to fill: x from x0 (inclusive) to x1 (exclusive). */
    @FunctionalInterface
    public interface SpanSink {
        void span(int x0, int x1, int y);
    }

    public record Rect(int x0, int y0, int x1, int y1) {
    }

    private ShapeClipper() {
    }

    /** Even-odd scanline fill, so holes and multipolygons need no special handling. */
    public static void fill(List<double[]> rings, MinimapProjection frame, SpanSink sink) {
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (double[] ring : rings) {
            for (int i = 1; i < ring.length; i += 2) {
                minY = Math.min(minY, ring[i]);
                maxY = Math.max(maxY, ring[i]);
            }
        }
        double cx = frame.centerX();
        double cy = frame.centerY();
        double r = frame.radius();
        int firstRow = (int) Math.max(Math.ceil(cy - r), Math.floor(minY));
        int endRow = (int) Math.min(Math.floor(cy + r), Math.ceil(maxY));
        int rows = endRow - firstRow;
        if (rows <= 0) {
            return;
        }

        double[][] crossings = new double[rows][4];
        int[] counts = new int[rows];
        for (double[] ring : rings) {
            for (int i = 0; i + 1 < ring.length; i += 2) {
                int j = (i + 2) % ring.length;
                double ax = ring[i];
                double ay = ring[i + 1];
                double bx = ring[j];
                double by = ring[j + 1];
                if (ay == by) {
                    continue;
                }
                // Rows whose center lies in [low, high) of this edge.
                int from = (int) Math.max(firstRow, Math.ceil(Math.min(ay, by) - 0.5));
                int to = (int) Math.min(endRow, Math.ceil(Math.max(ay, by) - 0.5));
                for (int y = from; y < to; y++) {
                    int row = y - firstRow;
                    if (counts[row] == crossings[row].length) {
                        crossings[row] = Arrays.copyOf(crossings[row], counts[row] * 2);
                    }
                    crossings[row][counts[row]++] = ax + (y + 0.5 - ay) * (bx - ax) / (by - ay);
                }
            }
        }

        for (int row = 0; row < rows; row++) {
            int y = firstRow + row;
            double half = r;
            if (frame.circle()) {
                double dy = Math.max(Math.abs(y - cy), Math.abs(y + 1 - cy));
                if (dy >= r) {
                    continue;
                }
                half = Math.sqrt(r * r - dy * dy);
            }
            int minX = (int) Math.ceil(cx - half);
            int maxX = (int) Math.floor(cx + half);
            Arrays.sort(crossings[row], 0, counts[row]);
            for (int i = 0; i + 1 < counts[row]; i += 2) {
                int x0 = (int) Math.max(minX, Math.round(crossings[row][i]));
                int x1 = (int) Math.min(maxX, Math.round(crossings[row][i + 1]));
                if (x1 > x0) {
                    sink.span(x0, x1, y);
                }
            }
        }
    }

    /** The visible part of a segment as {x0, y0, x1, y1}, or null if it misses the frame. */
    public static double[] clipSegment(MinimapProjection frame, double x0, double y0, double x1, double y1) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double r = frame.radius();
        double t0 = 0.0;
        double t1 = 1.0;
        if (frame.circle()) {
            double fx = x0 - frame.centerX();
            double fy = y0 - frame.centerY();
            double a = dx * dx + dy * dy;
            double b = 2.0 * (fx * dx + fy * dy);
            double disc = b * b - 4.0 * a * (fx * fx + fy * fy - r * r);
            if (a == 0.0 || disc <= 0.0) {
                return null;
            }
            t0 = Math.max(t0, (-b - Math.sqrt(disc)) / (2.0 * a));
            t1 = Math.min(t1, (-b + Math.sqrt(disc)) / (2.0 * a));
        } else {
            // Liang-Barsky against the four sides.
            double[] p = {-dx, dx, -dy, dy};
            double[] q = {x0 - (frame.centerX() - r), frame.centerX() + r - x0,
                    y0 - (frame.centerY() - r), frame.centerY() + r - y0};
            for (int i = 0; i < 4; i++) {
                if (p[i] == 0.0) {
                    if (q[i] < 0.0) {
                        return null;
                    }
                } else if (p[i] < 0.0) {
                    t0 = Math.max(t0, q[i] / p[i]);
                } else {
                    t1 = Math.min(t1, q[i] / p[i]);
                }
            }
        }
        if (t0 >= t1) {
            return null;
        }
        return new double[] {x0 + t0 * dx, y0 + t0 * dy, x0 + t1 * dx, y0 + t1 * dy};
    }

    /** Scissor rectangles covering the frame from the inside: one for a square, bands for a circle. */
    public static List<Rect> scissorRects(MinimapProjection frame) {
        double cx = frame.centerX();
        double cy = frame.centerY();
        double r = frame.radius();
        int top = (int) Math.ceil(cy - r);
        int bottom = (int) Math.floor(cy + r);
        List<Rect> out = new ArrayList<>();
        if (!frame.circle()) {
            out.add(new Rect((int) Math.ceil(cx - r), top, (int) Math.floor(cx + r), bottom));
            return out;
        }
        for (int y = top; y < bottom; y += CIRCLE_BAND) {
            int end = Math.min(bottom, y + CIRCLE_BAND);
            double dy = Math.max(Math.abs(y - cy), Math.abs(end - cy));
            if (dy < r) {
                double half = Math.sqrt(r * r - dy * dy);
                out.add(new Rect((int) Math.ceil(cx - half), y, (int) Math.floor(cx + half), end));
            }
        }
        return out;
    }

    public static boolean inside(List<double[]> rings, double x, double y) {
        boolean inside = false;
        for (double[] ring : rings) {
            for (int i = 0; i + 1 < ring.length; i += 2) {
                int j = (i + 2) % ring.length;
                if ((ring[i + 1] > y) != (ring[j + 1] > y)
                        && x < ring[i] + (y - ring[i + 1]) * (ring[j] - ring[i]) / (ring[j + 1] - ring[i + 1])) {
                    inside = !inside;
                }
            }
        }
        return inside;
    }

    public static double distanceToEdge(List<double[]> rings, double x, double y) {
        double best = Double.POSITIVE_INFINITY;
        for (double[] ring : rings) {
            for (int i = 0; i + 1 < ring.length; i += 2) {
                int j = (i + 2) % ring.length;
                double dx = ring[j] - ring[i];
                double dy = ring[j + 1] - ring[i + 1];
                double length = dx * dx + dy * dy;
                double t = length == 0.0 ? 0.0
                        : Math.clamp(((x - ring[i]) * dx + (y - ring[i + 1]) * dy) / length, 0.0, 1.0);
                best = Math.min(best, Math.hypot(x - ring[i] - t * dx, y - ring[i + 1] - t * dy));
            }
        }
        return best;
    }
}
