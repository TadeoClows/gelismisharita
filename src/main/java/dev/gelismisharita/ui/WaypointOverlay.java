package dev.gelismisharita.ui;

import dev.gelismisharita.minimap.MinimapProjection;
import dev.gelismisharita.xaero.XaeroBridge;
import dev.gelismisharita.xaero.XaeroWaypoint;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

public final class WaypointOverlay {

    public static volatile boolean renderWaypoints = false;

    private static final int DEFAULT_COLOR = 0xFFFFFF00;

    public void render(DrawContext context, MinimapProjection proj,
                       double playerX, double playerZ) {
        if (!proj.visible) return;
        if (!renderWaypoints) return;

        List<XaeroWaypoint> waypoints = XaeroBridge.readWaypoints();
        if (waypoints.isEmpty()) return;

        for (XaeroWaypoint wp : waypoints) {
            if (wp == null) continue;
            MinimapProjection.ScreenPos pos = proj.worldToScreen(
                    wp.x + 0.5, wp.z + 0.5, playerX, playerZ);
            if (!proj.isScreenInsideMask(pos.x(), pos.y())) continue;

            int rgb = wp.color & 0x00FFFFFF;
            // fill() takes ARGB: an RGB value without alpha would be invisible.
            int color = rgb == 0 ? DEFAULT_COLOR : 0xFF000000 | rgb;
            int cx = (int) Math.round(pos.x());
            int cy = (int) Math.round(pos.y());

            context.fill(cx - 2, cy - 2, cx + 2, cy + 2, color);
            context.fill(cx - 2, cy - 2, cx - 1, cy + 2, 0x80000000);
        }
    }
}
