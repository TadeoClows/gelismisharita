package dev.gelismisharita.ui;

import dev.gelismisharita.minimap.MinimapProjection;
import dev.gelismisharita.minimap.ShapeClipper;
import dev.gelismisharita.poi.ExternalRegion;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.RotationAxis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Territory fills and borders inside a map frame (minimap or world map). */
final class MinimapRegionLayer {
    private static final int MAX_DRAWN = 400;

    private MinimapRegionLayer() {
    }

    /** Regions whose bounds reach the visible area, largest first so small ones stay on top. */
    static List<ExternalRegion> visible(List<ExternalRegion> regions, MinimapProjection frame) {
        double reach = frame.worldReach();
        List<ExternalRegion> out = new ArrayList<>();
        for (ExternalRegion region : regions) {
            if (region.maxX() >= frame.anchorX() - reach && region.minX() <= frame.anchorX() + reach
                    && region.maxZ() >= frame.anchorZ() - reach && region.minZ() <= frame.anchorZ() + reach) {
                out.add(region);
            }
        }
        if (out.size() > MAX_DRAWN) {
            // Keep the ones nearest to the player.
            out.sort(Comparator.comparingDouble(r -> Math.hypot(
                    Math.max(0, Math.max(r.minX() - frame.anchorX(), frame.anchorX() - r.maxX())),
                    Math.max(0, Math.max(r.minZ() - frame.anchorZ(), frame.anchorZ() - r.maxZ())))));
            out = new ArrayList<>(out.subList(0, MAX_DRAWN));
        }
        out.sort(Comparator.comparingDouble(ExternalRegion::area).reversed());
        return out;
    }

    static void render(DrawContext context, MinimapProjection frame, List<ExternalRegion> regions) {
        for (ExternalRegion region : regions) {
            List<double[]> rings = new ArrayList<>(region.rings().size());
            for (double[] world : region.rings()) {
                double[] screen = new double[world.length];
                for (int i = 0; i + 1 < world.length; i += 2) {
                    screen[i] = frame.screenX(world[i], world[i + 1]);
                    screen[i + 1] = frame.screenY(world[i], world[i + 1]);
                }
                rings.add(screen);
            }
            if (region.fillColor() >>> 24 != 0) {
                ShapeClipper.fill(rings, frame,
                        (x0, x1, y) -> context.fill(x0, y, x1, y + 1, region.fillColor()));
            }
            for (double[] ring : rings) {
                for (int i = 0; i + 1 < ring.length; i += 2) {
                    int j = (i + 2) % ring.length;
                    double[] edge = ShapeClipper.clipSegment(frame, ring[i], ring[i + 1], ring[j], ring[j + 1]);
                    if (edge != null) {
                        line(context, edge, region.lineColor());
                    }
                }
            }
        }
    }

    /** The smallest region containing the world point, or with a border within {@code slack} blocks. */
    static ExternalRegion at(List<ExternalRegion> regions, double worldX, double worldZ, double slack) {
        ExternalRegion best = null;
        for (ExternalRegion region : regions) {
            boolean hit = ShapeClipper.inside(region.rings(), worldX, worldZ)
                    || ShapeClipper.distanceToEdge(region.rings(), worldX, worldZ) <= slack;
            if (hit && (best == null || region.area() < best.area())) {
                best = region;
            }
        }
        return best;
    }

    private static void line(DrawContext context, double[] edge, int color) {
        double dx = edge[2] - edge[0];
        double dy = edge[3] - edge[1];
        context.getMatrices().push();
        context.getMatrices().translate((float) edge[0], (float) edge[1], 0.0F);
        context.getMatrices().multiply(RotationAxis.POSITIVE_Z.rotationDegrees(
                (float) Math.toDegrees(Math.atan2(dy, dx))));
        context.getMatrices().translate(0.0F, -0.5F, 0.0F);
        context.getMatrices().scale((float) Math.hypot(dx, dy), 1.0F, 1.0F);
        context.fill(0, 0, 1, 1, color);
        context.getMatrices().pop();
    }
}
