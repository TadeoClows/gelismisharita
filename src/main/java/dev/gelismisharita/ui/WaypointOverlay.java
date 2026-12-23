package dev.gelismisharita.ui;

import dev.gelismisharita.xaero.XaeroWaypoint;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * Re-renders Xaero waypoints at full brightness above the WebMap tile overlay
 * so they never appear faded behind semi-transparent map tiles.
 */
final class WaypointOverlay {
    private static final int HOVER_RADIUS = 8;

    private record Entry(int x, int y, int halfW, int halfH, XaeroWaypoint waypoint) {
    }

    private WaypointOverlay() {
    }

    static boolean render(DrawContext context, Screen screen, List<XaeroWaypoint> waypoints,
                          int mouseX, int mouseY, PoiOverlay.Blocked blocked) {
        if (waypoints == null || waypoints.isEmpty()) {
            return false;
        }
        MapProjection projection = MapProjection.of(screen);
        if (projection == null) {
            return false;
        }

        TextRenderer font = MinecraftClient.getInstance().textRenderer;
        List<Entry> visible = new ArrayList<>();
        Entry hovered = null;
        double best = HOVER_RADIUS * HOVER_RADIUS;

        for (XaeroWaypoint wp : waypoints) {
            double sx = projection.screenX(wp.x() + 0.5);
            double sy = projection.screenY(wp.z() + 0.5);
            if (sx < 0 || sy < 0 || sx > screen.width || sy > screen.height || blocked.test(sx, sy)) {
                continue;
            }
            int halfW = Math.max(6, font.getWidth(wp.symbol()) / 2 + 2);
            int halfH = 6;
            Entry entry = new Entry((int) Math.round(sx), (int) Math.round(sy), halfW, halfH, wp);
            visible.add(entry);

            double dist = (sx - mouseX) * (sx - mouseX) + (sy - mouseY) * (sy - mouseY);
            if (dist <= best) {
                best = dist;
                hovered = entry;
            }
        }

        if (visible.isEmpty()) {
            return false;
        }

        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, 350.0F);

        for (Entry entry : visible) {
            XaeroWaypoint wp = entry.waypoint();
            int x = entry.x();
            int y = entry.y();
            int hw = entry.halfW();
            int hh = entry.halfH();
            int bg = 0xFF000000 | (wp.color() & 0x00FFFFFF);
            boolean isHovered = entry == hovered;

            // Outer border (bright white when hovered, crisp black normally)
            int border = isHovered ? 0xFFFFFFFF : 0xFF000000;
            context.fill(x - hw - 1, y - hh - 1, x + hw + 1, y + hh + 1, border);
            // Colored badge fill
            context.fill(x - hw, y - hh, x + hw, y + hh, bg);

            // Contrast-aware symbol text inside badge
            int symbolColor = isLightColor(bg) ? 0xFF101010 : 0xFFFFFFFF;
            int symbolX = x - font.getWidth(wp.symbol()) / 2;
            context.drawText(font, wp.symbol(), symbolX, y - 4, symbolColor, !isLightColor(bg));

            // High-contrast label pill beneath the badge
            String name = wp.name();
            int labelW = font.getWidth(name);
            int labelY = y + hh + 3;
            context.fill(x - labelW / 2 - 2, labelY - 1, x + (labelW + 1) / 2 + 2,
                    labelY + font.fontHeight, 0xC0101010);
            context.drawCenteredTextWithShadow(font, name, x, labelY, 0xFFFFFFFF);
        }

        if (hovered != null) {
            XaeroWaypoint wp = hovered.waypoint();
            int titleColor = ensureReadableTooltipColor(wp.color());
            String coords = wp.y() != null
                    ? "X: " + wp.x() + ", Y: " + wp.y() + ", Z: " + wp.z()
                    : "X: " + wp.x() + ", Z: " + wp.z();
            context.drawTooltip(font, List.of(
                    Text.literal(wp.name()).setStyle(Style.EMPTY.withColor(titleColor)),
                    Text.literal(wp.temporary() ? "Temporary Waypoint" : "Waypoint"),
                    Text.literal(coords)), mouseX, mouseY);
        }

        context.getMatrices().pop();
        return hovered != null;
    }

    private static boolean isLightColor(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return (0.299 * r + 0.587 * g + 0.114 * b) > 175.0;
    }

    private static int ensureReadableTooltipColor(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        if ((0.299 * r + 0.587 * g + 0.114 * b) < 70.0) {
            return 0xFFCCCCCC;
        }
        return 0xFF000000 | (argb & 0x00FFFFFF);
    }
}

