package dev.gelismisharita.ui;

import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.poi.WebMapProvider;
import dev.gelismisharita.tile.TileService;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.RenderLayer;

/** Renders fetched WebMap PNG tiles aligned to world block coordinates on WorldMap or Minimap. */
final class TileOverlay {
    private static final int MAX_VISIBLE_TILES_PER_AXIS = 12;

    private TileOverlay() {
    }

    static void render(DrawContext context, Screen screen, WebMapProfile profile,
                       TileService tileService, float opacity) {
        MapProjection projection = MapProjection.of(screen);
        if (projection != null) {
            render(context, projection, 0, 0, screen.width, screen.height, profile, tileService, opacity);
        }
    }

    static void render(DrawContext context, RegionOverlay.Viewport viewport,
                       int clipMinX, int clipMinY, int clipMaxX, int clipMaxY,
                       WebMapProfile profile, TileService tileService, float opacity) {
        if (profile == null || tileService == null || viewport == null || viewport.pixelsPerBlock() <= 0) {
            return;
        }

        WebMapProvider provider = WebMapProvider.of(profile.type());
        int zoom = chooseZoom(provider, viewport.pixelsPerBlock());
        int blocksPerTile = provider.blocksPerTile(zoom);

        double minWorldX = viewport.minWorldX();
        double maxWorldX = viewport.maxWorldX();
        double minWorldZ = viewport.minWorldZ();
        double maxWorldZ = viewport.maxWorldZ();

        int minTileX = Math.floorDiv((int) Math.floor(minWorldX), blocksPerTile);
        int maxTileX = Math.floorDiv((int) Math.floor(maxWorldX), blocksPerTile);
        int minTileZ = Math.floorDiv((int) Math.floor(minWorldZ), blocksPerTile);
        int maxTileZ = Math.floorDiv((int) Math.floor(maxWorldZ), blocksPerTile);

        if ((maxTileX - minTileX + 1) > MAX_VISIBLE_TILES_PER_AXIS
                || (maxTileZ - minTileZ + 1) > MAX_VISIBLE_TILES_PER_AXIS) {
            double centerWorldX = (minWorldX + maxWorldX) * 0.5;
            double centerWorldZ = (minWorldZ + maxWorldZ) * 0.5;
            int centerTileX = Math.floorDiv((int) Math.floor(centerWorldX), blocksPerTile);
            int centerTileZ = Math.floorDiv((int) Math.floor(centerWorldZ), blocksPerTile);
            int halfSpan = MAX_VISIBLE_TILES_PER_AXIS / 2;
            minTileX = centerTileX - halfSpan;
            maxTileX = centerTileX + halfSpan;
            minTileZ = centerTileZ - halfSpan;
            maxTileZ = centerTileZ + halfSpan;
        }

        int alpha = Math.clamp(Math.round(opacity * 255.0f), 16, 255);
        int argb = (alpha << 24) | 0x00FFFFFF;

        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, 200.0F);

        for (int tx = minTileX; tx <= maxTileX; tx++) {
            double worldX0 = (double) tx * blocksPerTile;
            double worldX1 = (double) (tx + 1) * blocksPerTile;
            int x0 = (int) Math.floor(viewport.screenX(worldX0));
            int x1 = (int) Math.floor(viewport.screenX(worldX1));
            int drawW = x1 - x0;
            if (drawW <= 0 || x1 < clipMinX || x0 > clipMaxX) {
                continue;
            }

            for (int tz = minTileZ; tz <= maxTileZ; tz++) {
                double worldZ0 = (double) tz * blocksPerTile;
                double worldZ1 = (double) (tz + 1) * blocksPerTile;
                int y0 = (int) Math.floor(viewport.screenY(worldZ0));
                int y1 = (int) Math.floor(viewport.screenY(worldZ1));
                int drawH = y1 - y0;
                if (drawH <= 0 || y1 < clipMinY || y0 > clipMaxY) {
                    continue;
                }

                TileService.TileTexture tile = tileService.texture(profile, zoom, tx, tz);
                if (tile != null) {
                    // BlueMap lowres PNGs pack color in the top half and normal/height metadata in the bottom half.
                    int regionHeight = (profile.type() == WebMapProfile.Type.BLUEMAP && tile.height() == tile.width() * 2)
                            ? tile.height() / 2
                            : tile.height();
                    context.drawTexture(
                            RenderLayer::getGuiTextured,
                            tile.id(),
                            x0, y0,
                            0.0F, 0.0F,
                            drawW, drawH,
                            tile.width(), regionHeight,
                            tile.width(), tile.height(),
                            argb
                    );
                }
            }
        }

        context.getMatrices().pop();
    }

    private static int chooseZoom(WebMapProvider provider, double pixelsPerBlock) {
        int max = provider.maxZoom();
        for (int z = max; z >= 0; z--) {
            double nativePpb = 256.0 / provider.blocksPerTile(z);
            if (nativePpb >= pixelsPerBlock * 0.75) {
                return z;
            }
        }
        return 0;
    }
}
