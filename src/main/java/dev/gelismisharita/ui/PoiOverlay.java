package dev.gelismisharita.ui;

import dev.gelismisharita.poi.ExternalPoi;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Draws POIs over the world map, following Xaero's camera. */
final class PoiOverlay {
    private static final int MAX_LABELS = 60;
    private static final int HOVER_RADIUS = 5;

    @FunctionalInterface
    interface Blocked {
        boolean test(double x, double y);
    }

    private record Dot(int x, int y, ExternalPoi poi) {
    }

    private PoiOverlay() {
    }

    static void render(DrawContext context, Screen screen, List<ExternalPoi> pois,
                       int mouseX, int mouseY, Blocked blocked) {
        MapProjection projection = MapProjection.of(screen);
        if (projection == null || pois.isEmpty()) {
            return;
        }

        List<Dot> visible = new ArrayList<>();
        Dot hovered = null;
        double best = HOVER_RADIUS * HOVER_RADIUS;
        for (ExternalPoi poi : pois) {
            double x = projection.screenX(poi.x());
            double y = projection.screenY(poi.z());
            if (x < 0 || y < 0 || x > screen.width || y > screen.height || blocked.test(x, y)) {
                continue;
            }
            Dot dot = new Dot((int) Math.round(x), (int) Math.round(y), poi);
            visible.add(dot);
            double distance = (x - mouseX) * (x - mouseX) + (y - mouseY) * (y - mouseY);
            if (distance <= best) {
                best = distance;
                hovered = dot;
            }
        }

        TextRenderer font = MinecraftClient.getInstance().textRenderer;
        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, 400.0F);
        boolean labels = visible.size() <= MAX_LABELS;
        for (Dot dot : visible) {
            context.fill(dot.x() - 3, dot.y() - 3, dot.x() + 3, dot.y() + 3, 0xFF000000);
            context.fill(dot.x() - 2, dot.y() - 2, dot.x() + 2, dot.y() + 2, dot.poi().color());
            if (labels) {
                context.drawCenteredTextWithShadow(font, dot.poi().label(), dot.x(), dot.y() + 5, 0xFFFFFFFF);
            }
        }
        if (hovered != null) {
            ExternalPoi poi = hovered.poi();
            String height = poi.y() == null ? "" : ", Y: " + poi.y();
            context.drawTooltip(font, List.of(
                    Text.literal(poi.label()),
                    Text.literal(poi.category()),
                    Text.literal("X: " + (int) Math.floor(poi.x()) + height
                            + ", Z: " + (int) Math.floor(poi.z()))), mouseX, mouseY);
        }
        context.getMatrices().pop();
    }
}

