package dev.gelismisharita.ui;

import dev.gelismisharita.poi.ExternalRegion;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws Towny, Factions, WorldGuard and claim territories with colored outlines,
 * optional translucent polygon fill, center labels, and hover tooltips.
 */
final class RegionOverlay {
    private static final double HOVER_EDGE_PX = 5.5;
    private static final int MIN_LABEL_SPAN_PX = 34;

    interface Viewport {
        double screenX(double worldX);

        double screenY(double worldZ);

        double pixelsPerBlock();

        double minWorldX();

        double maxWorldX();

        double minWorldZ();

        double maxWorldZ();
    }

    private RegionOverlay() {
    }

    static void renderWorldMap(DrawContext context, Screen screen, List<ExternalRegion> regions,
                               boolean fillEnabled, int mouseX, int mouseY, PoiOverlay.Blocked blocked) {
        if (regions == null || regions.isEmpty()) {
            return;
        }
        MapProjection projection = MapProjection.of(screen);
        if (projection == null) {
            return;
        }

        ExternalRegion hovered = renderGeometry(context, projection, regions, fillEnabled,
                1.0f, 3.5f, 260.0f, mouseX, mouseY, true);

        TextRenderer font = MinecraftClient.getInstance().textRenderer;
        double minWX = projection.minWorldX();
        double maxWX = projection.maxWorldX();
        double minWZ = projection.minWorldZ();
        double maxWZ = projection.maxWorldZ();

        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, 265.0F);
        for (ExternalRegion region : regions) {
            if (region.maxX() < minWX || region.minX() > maxWX
                    || region.maxZ() < minWZ || region.minZ() > maxWZ) {
                continue;
            }
            double spanW = (region.maxX() - region.minX()) * projection.pixelsPerBlock();
            double spanH = (region.maxZ() - region.minZ()) * projection.pixelsPerBlock();
            if (spanW < MIN_LABEL_SPAN_PX && spanH < MIN_LABEL_SPAN_PX) {
                continue;
            }
            double sx = projection.screenX(region.centerX());
            double sy = projection.screenY(region.centerZ());
            if (sx < 8 || sy < 8 || sx > screen.width - 8 || sy > screen.height - 8 || blocked.test(sx, sy)) {
                continue;
            }
            String label = region.label();
            if (label == null || label.isEmpty()) {
                continue;
            }
            int cx = (int) Math.round(sx);
            int cy = (int) Math.round(sy) - font.fontHeight / 2;
            int textW = font.getWidth(label);
            int pillColor = 0x90101010;
            context.fill(cx - textW / 2 - 2, cy - 1, cx + (textW + 1) / 2 + 2, cy + font.fontHeight, pillColor);
            int textColor = ensureReadableColor(region.strokeColor());
            context.drawCenteredTextWithShadow(font, label, cx, cy, textColor);
        }

        if (hovered != null && !blocked.test(mouseX, mouseY)) {
            int titleColor = ensureReadableColor(hovered.strokeColor());
            List<Text> tooltip = new ArrayList<>(3);
            tooltip.add(Text.literal(hovered.label()).setStyle(Style.EMPTY.withColor(titleColor)));
            if (hovered.category() != null && !hovered.category().isEmpty()
                    && !hovered.category().equalsIgnoreCase(hovered.label())) {
                tooltip.add(Text.literal(hovered.category()));
            }
            tooltip.add(Text.literal("Center X: " + (int) Math.floor(hovered.centerX())
                    + ", Z: " + (int) Math.floor(hovered.centerZ())));
            context.drawTooltip(font, tooltip, mouseX, mouseY);
        }
        context.getMatrices().pop();
    }

    static void renderMinimap(DrawContext context, Viewport viewport, List<ExternalRegion> regions,
                              boolean fillEnabled) {
        if (regions == null || regions.isEmpty() || viewport == null) {
            return;
        }
        renderGeometry(context, viewport, regions, fillEnabled,
                1.0f, 1.5f, 260.0f, -10000, -10000, false);
    }

    private static ExternalRegion renderGeometry(DrawContext context, Viewport viewport,
                                                 List<ExternalRegion> regions, boolean fillEnabled,
                                                 float minLinePx, float maxLinePx, float zLayer,
                                                 int mouseX, int mouseY, boolean detectHover) {
        double minWX = viewport.minWorldX();
        double maxWX = viewport.maxWorldX();
        double minWZ = viewport.minWorldZ();
        double maxWZ = viewport.maxWorldZ();

        List<ExternalRegion> visible = new ArrayList<>();
        for (ExternalRegion region : regions) {
            if (region.maxX() >= minWX && region.minX() <= maxWX
                    && region.maxZ() >= minWZ && region.minZ() <= maxWZ) {
                visible.add(region);
            }
        }
        if (visible.isEmpty()) {
            return null;
        }

        ExternalRegion hovered = null;
        double bestEdgeDistSq = HOVER_EDGE_PX * HOVER_EDGE_PX;

        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, zLayer);
        Matrix4f matrix = context.getMatrices().peek().getPositionMatrix();

        context.draw(vertexConsumers -> {
            VertexConsumer buffer = vertexConsumers.getBuffer(RenderLayer.getGui());
            for (ExternalRegion region : visible) {
                List<double[]> rings = region.rings();
                if (rings.isEmpty()) {
                    continue;
                }

                // 1. Translucent interior fill (outer ring triangulated via ear-clipping)
                if (fillEnabled) {
                    int fillArgb = clampFillAlpha(region.fillColor());
                    int fa = (fillArgb >>> 24) & 0xFF;
                    if (fa > 0) {
                        int fr = (fillArgb >>> 16) & 0xFF;
                        int fg = (fillArgb >>> 8) & 0xFF;
                        int fb = fillArgb & 0xFF;
                        drawFilledPolygon(buffer, matrix, viewport, rings.get(0), fr, fg, fb, fa);
                    }
                }

                // 2. Crisp colored outline along outer ring + interior enclave holes
                int strokeArgb = 0xFF000000 | (region.strokeColor() & 0x00FFFFFF);
                int sr = (strokeArgb >>> 16) & 0xFF;
                int sg = (strokeArgb >>> 8) & 0xFF;
                int sb = strokeArgb & 0xFF;
                int sa = Math.clamp((region.strokeColor() >>> 24) & 0xFF, 160, 255);
                float halfWidth = Math.clamp(region.lineWidth() * 0.65f, minLinePx, maxLinePx) * 0.5f;

                for (double[] ring : rings) {
                    drawRingOutline(buffer, matrix, viewport, ring, halfWidth, sr, sg, sb, sa);
                }
            }
        });

        context.getMatrices().pop();

        if (detectHover && mouseX >= 0 && mouseY >= 0) {
            // Prefer exact edge hover first, then smallest enclosing territory
            double smallestArea = Double.POSITIVE_INFINITY;
            for (ExternalRegion region : visible) {
                for (double[] ring : region.rings()) {
                    double dSq = minEdgeDistanceSq(viewport, ring, mouseX, mouseY);
                    if (dSq <= bestEdgeDistSq) {
                        bestEdgeDistSq = dSq;
                        hovered = region;
                    }
                }
            }
            if (hovered == null) {
                for (ExternalRegion region : visible) {
                    if (containsScreenPoint(viewport, region, mouseX, mouseY)) {
                        double area = (region.maxX() - region.minX()) * (region.maxZ() - region.minZ());
                        if (area < smallestArea) {
                            smallestArea = area;
                            hovered = region;
                        }
                    }
                }
            }
        }

        return hovered;
    }

    private static void drawRingOutline(VertexConsumer buffer, Matrix4f matrix, Viewport viewport,
                                        double[] ring, float halfWidth, int r, int g, int b, int a) {
        int count = ring.length / 2;
        if (count < 2) {
            return;
        }
        float prevX = (float) viewport.screenX(ring[0]);
        float prevY = (float) viewport.screenY(ring[1]);
        for (int i = 1; i <= count; i++) {
            int idx = (i % count) * 2;
            float nextX = (float) viewport.screenX(ring[idx]);
            float nextY = (float) viewport.screenY(ring[idx + 1]);
            emitLineQuad(buffer, matrix, prevX, prevY, nextX, nextY, halfWidth, r, g, b, a);
            prevX = nextX;
            prevY = nextY;
        }
    }

    private static void emitLineQuad(VertexConsumer buffer, Matrix4f matrix,
                                     float x0, float y0, float x1, float y1,
                                     float halfWidth, int r, int g, int b, int a) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float lenSq = dx * dx + dy * dy;
        if (lenSq < 0.04f) {
            return;
        }
        float invLen = (float) (1.0 / Math.sqrt(lenSq));
        float nx = -dy * invLen * halfWidth;
        float ny = dx * invLen * halfWidth;

        buffer.vertex(matrix, x0 - nx, y0 - ny, 0.0F).color(r, g, b, a);
        buffer.vertex(matrix, x0 + nx, y0 + ny, 0.0F).color(r, g, b, a);
        buffer.vertex(matrix, x1 + nx, y1 + ny, 0.0F).color(r, g, b, a);
        buffer.vertex(matrix, x1 - nx, y1 - ny, 0.0F).color(r, g, b, a);
    }

    /** Triangulates simple polygons (including concave Towny/Factions claims) via ear clipping. */
    private static void drawFilledPolygon(VertexConsumer buffer, Matrix4f matrix, Viewport viewport,
                                          double[] ring, int r, int g, int b, int a) {
        int n = ring.length / 2;
        if (n < 3 || n > 512) {
            return;
        }
        float[] sx = new float[n];
        float[] sy = new float[n];
        for (int i = 0; i < n; i++) {
            sx[i] = (float) viewport.screenX(ring[i * 2]);
            sy[i] = (float) viewport.screenY(ring[i * 2 + 1]);
        }

        // Compute signed area to determine winding order
        double area = 0.0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            area += (double) sx[i] * sy[j] - (double) sx[j] * sy[i];
        }
        if (Math.abs(area) < 4.0) {
            return;
        }
        boolean ccw = area > 0;

        int[] indices = new int[n];
        for (int i = 0; i < n; i++) {
            indices[i] = ccw ? i : (n - 1 - i);
        }

        int remaining = n;
        int guard = 0;
        int maxSteps = n * n;
        int v = remaining - 1;
        while (remaining > 2 && guard++ < maxSteps) {
            int u = v % remaining;
            v = (u + 1) % remaining;
            int w = (u + 2) % remaining;

            int i0 = indices[u];
            int i1 = indices[v];
            int i2 = indices[w];

            if (isEar(sx, sy, indices, remaining, u, v, w, i0, i1, i2)) {
                emitTriangleQuad(buffer, matrix, sx[i0], sy[i0], sx[i1], sy[i1], sx[i2], sy[i2], r, g, b, a);
                System.arraycopy(indices, v + 1, indices, v, remaining - v - 1);
                remaining--;
                guard = 0;
            }
        }
    }

    private static boolean isEar(float[] sx, float[] sy, int[] indices, int remaining,
                                 int u, int v, int w, int i0, int i1, int i2) {
        float ax = sx[i0], ay = sy[i0];
        float bx = sx[i1], by = sy[i1];
        float cx = sx[i2], cy = sy[i2];

        float cross = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
        if (cross <= 1e-4f) {
            return false;
        }
        for (int k = 0; k < remaining; k++) {
            if (k == u || k == v || k == w) {
                continue;
            }
            int idx = indices[k];
            if (pointInTriangle(sx[idx], sy[idx], ax, ay, bx, by, cx, cy)) {
                return false;
            }
        }
        return true;
    }

    private static boolean pointInTriangle(float px, float py,
                                           float ax, float ay, float bx, float by, float cx, float cy) {
        float c1 = (bx - ax) * (py - ay) - (by - ay) * (px - ax);
        float c2 = (cx - bx) * (py - by) - (cy - by) * (px - bx);
        float c3 = (ax - cx) * (py - cy) - (ay - cy) * (px - cx);
        return (c1 >= 0 && c2 >= 0 && c3 >= 0) || (c1 <= 0 && c2 <= 0 && c3 <= 0);
    }

    private static void emitTriangleQuad(VertexConsumer buffer, Matrix4f matrix,
                                         float x0, float y0, float x1, float y1, float x2, float y2,
                                         int r, int g, int b, int a) {
        buffer.vertex(matrix, x0, y0, 0.0F).color(r, g, b, a);
        buffer.vertex(matrix, x1, y1, 0.0F).color(r, g, b, a);
        buffer.vertex(matrix, x2, y2, 0.0F).color(r, g, b, a);
        buffer.vertex(matrix, x2, y2, 0.0F).color(r, g, b, a);
    }

    private static double minEdgeDistanceSq(Viewport viewport, double[] ring, int px, int py) {
        int count = ring.length / 2;
        if (count < 2) {
            return Double.POSITIVE_INFINITY;
        }
        double best = Double.POSITIVE_INFINITY;
        double ax = viewport.screenX(ring[0]);
        double ay = viewport.screenY(ring[1]);
        for (int i = 1; i <= count; i++) {
            int idx = (i % count) * 2;
            double bx = viewport.screenX(ring[idx]);
            double by = viewport.screenY(ring[idx + 1]);
            double dx = bx - ax;
            double dy = by - ay;
            double lenSq = dx * dx + dy * dy;
            double t = lenSq > 1e-6 ? Math.clamp(((px - ax) * dx + (py - ay) * dy) / lenSq, 0.0, 1.0) : 0.0;
            double cx = ax + t * dx;
            double cy = ay + t * dy;
            double distSq = (px - cx) * (px - cx) + (py - cy) * (py - cy);
            if (distSq < best) {
                best = distSq;
            }
            ax = bx;
            ay = by;
        }
        return best;
    }

    private static boolean containsScreenPoint(Viewport viewport, ExternalRegion region, int px, int py) {
        List<double[]> rings = region.rings();
        if (rings.isEmpty() || !pointInRing(viewport, rings.get(0), px, py)) {
            return false;
        }
        for (int i = 1; i < rings.size(); i++) {
            if (pointInRing(viewport, rings.get(i), px, py)) {
                return false;
            }
        }
        return true;
    }

    private static boolean pointInRing(Viewport viewport, double[] ring, int px, int py) {
        int count = ring.length / 2;
        if (count < 3) {
            return false;
        }
        boolean inside = false;
        double x0 = viewport.screenX(ring[(count - 1) * 2]);
        double y0 = viewport.screenY(ring[(count - 1) * 2 + 1]);
        for (int i = 0; i < count; i++) {
            double x1 = viewport.screenX(ring[i * 2]);
            double y1 = viewport.screenY(ring[i * 2 + 1]);
            if (((y1 > py) != (y0 > py)) && (px < (x0 - x1) * (py - y1) / (y0 - y1 + 1e-9) + x1)) {
                inside = !inside;
            }
            x0 = x1;
            y0 = y1;
        }
        return inside;
    }

    private static int clampFillAlpha(int argb) {
        int alpha = Math.clamp((argb >>> 24) & 0xFF, 24, 72);
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    private static int ensureReadableColor(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        if ((0.299 * r + 0.587 * g + 0.114 * b) < 75.0) {
            return 0xFFE0E0E0;
        }
        return 0xFF000000 | (argb & 0x00FFFFFF);
    }
}
