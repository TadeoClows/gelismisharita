package dev.gelismisharita.minimap;

import java.util.ArrayList;
import java.util.List;

/** Mask geometry. innerSize is the side (square) or diameter (circle) inside the frame. */
public final class ShapeClipper {

    public enum Shape { CIRCLE, SQUARE }

    public record ClipRect(int x1, int y1, int x2, int y2) {}

    private static final double SQUARE_FRAME = 2.0;
    private static final double CIRCLE_FRAME = 3.0;

    private ShapeClipper() {}

    public static double innerSize(Shape shape, double fullSize) {
        if (!Double.isFinite(fullSize) || fullSize <= 0) return 0;
        double frame = shape == Shape.CIRCLE ? CIRCLE_FRAME : SQUARE_FRAME;
        return Math.max(0, fullSize - 2 * frame);
    }

    /** dx/dy are relative to the mask centre; half is innerSize / 2.0. */
    public static boolean isInside(Shape shape, double dx, double dy, double half) {
        if (half <= 0) return false;
        if (shape == Shape.CIRCLE) return dx * dx + dy * dy <= half * half;
        return Math.abs(dx) <= half && Math.abs(dy) <= half;
    }

    /** The area of rects minus hole, as non-overlapping rectangles. */
    public static List<ClipRect> subtract(List<ClipRect> rects, ClipRect hole) {
        List<ClipRect> out = new ArrayList<>();
        for (ClipRect r : rects) {
            if (hole.x2() <= r.x1() || hole.x1() >= r.x2() || hole.y2() <= r.y1() || hole.y1() >= r.y2()) {
                out.add(r);
                continue;
            }
            int top = Math.max(r.y1(), hole.y1());
            int bottom = Math.min(r.y2(), hole.y2());
            if (r.y1() < top) out.add(new ClipRect(r.x1(), r.y1(), r.x2(), top));
            if (bottom < r.y2()) out.add(new ClipRect(r.x1(), bottom, r.x2(), r.y2()));
            if (r.x1() < hole.x1()) out.add(new ClipRect(r.x1(), top, hole.x1(), bottom));
            if (hole.x2() < r.x2()) out.add(new ClipRect(hole.x2(), top, r.x2(), bottom));
        }
        return out;
    }

    /**
     * Scissor rectangles covering the mask. Vanilla scissor is rectangular only, so a
     * circle is approximated with horizontal bands.
     */
    public static List<ClipRect> clipRects(Shape shape, double cx, double cy,
                                           double innerSize, int bandHeight) {
        List<ClipRect> out = new ArrayList<>();
        double half = innerSize / 2.0;
        if (half <= 0) return out;
        int top = (int) Math.floor(cy - half);
        int bottom = (int) Math.ceil(cy + half);
        if (shape != Shape.CIRCLE) {
            out.add(new ClipRect((int) Math.floor(cx - half), top,
                    (int) Math.ceil(cx + half), bottom));
            return out;
        }
        int step = Math.max(1, bandHeight);
        for (int y = top; y < bottom; y += step) {
            int y2 = Math.min(bottom, y + step);
            double dy = (y + y2) / 2.0 - cy;
            if (Math.abs(dy) >= half) continue;
            double halfWidth = Math.sqrt(half * half - dy * dy);
            int x1 = (int) Math.round(cx - halfWidth);
            int x2 = (int) Math.round(cx + halfWidth);
            if (x2 > x1) out.add(new ClipRect(x1, y, x2, y2));
        }
        return out;
    }
}
