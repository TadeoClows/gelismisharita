package dev.gelismisharita.ui;

import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.minimap.MinimapProjection;
import dev.gelismisharita.minimap.ShapeClipper;
import dev.gelismisharita.tile.TileScheme;
import dev.gelismisharita.tile.TileService;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;

/** WebMap tiles inside the minimap frame. */
final class MinimapTileLayer {
    private static final int MAX_TILES = 25;

    /** A loaded tile with its screen corners and bounding box. */
    private record Placed(TileService.TileTexture texture, double x0, double y0, double x1, double y1,
                          double x2, double y2) {
        boolean touches(ShapeClipper.Rect rect) {
            double x3 = x1 + x2 - x0;
            double y3 = y1 + y2 - y0;
            return Math.max(Math.max(x0, x1), Math.max(x2, x3)) > rect.x0()
                    && Math.min(Math.min(x0, x1), Math.min(x2, x3)) < rect.x1()
                    && Math.max(Math.max(y0, y1), Math.max(y2, y3)) > rect.y0()
                    && Math.min(Math.min(y0, y1), Math.min(y2, y3)) < rect.y1();
        }
    }

    private MinimapTileLayer() {
    }

    /** True if at least one tile was drawn, which means Xaero's terrain is now covered. */
    static boolean render(DrawContext context, MinimapProjection frame, WebMapProfile profile,
                          TileService tileService, float opacity) {
        TileScheme scheme = tileService.scheme(profile);
        if (scheme == null) {
            return false;
        }
        double reach = frame.worldReach();
        List<Placed> placed = new ArrayList<>();
        for (TileScheme.Tile tile : scheme.visible(frame.anchorX() - reach, frame.anchorZ() - reach,
                frame.anchorX() + reach, frame.anchorZ() + reach, frame.pixelsPerBlock(), MAX_TILES)) {
            TileService.TileTexture texture = tileService.texture(tile.uri());
            if (texture == null) {
                continue;
            }
            double ax = tile.originX();
            double az = tile.originZ();
            double bx = ax + tile.uX();
            double bz = az + tile.uZ();
            double cx = ax + tile.vX();
            double cz = az + tile.vZ();
            placed.add(new Placed(texture,
                    frame.screenX(ax, az), frame.screenY(ax, az),
                    frame.screenX(bx, bz), frame.screenY(bx, bz),
                    frame.screenX(cx, cz), frame.screenY(cx, cz)));
        }
        if (placed.isEmpty()) {
            return false;
        }

        int argb = TileQuad.argb(opacity);
        // A round minimap is several scissor bands; each disableScissor flushes its draws.
        for (ShapeClipper.Rect rect : ShapeClipper.scissorRects(frame)) {
            context.enableScissor(rect.x0(), rect.y0(), rect.x1(), rect.y1());
            try {
                for (Placed tile : placed) {
                    if (tile.touches(rect)) {
                        TileQuad.draw(context, scheme, tile.texture(), tile.x0(), tile.y0(),
                                tile.x1(), tile.y1(), tile.x2(), tile.y2(), 250.0F, argb);
                    }
                }
                context.draw();
            } finally {
                context.disableScissor();
            }
        }
        return true;
    }
}
