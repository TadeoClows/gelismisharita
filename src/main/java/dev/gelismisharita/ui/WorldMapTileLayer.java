package dev.gelismisharita.ui;

import dev.gelismisharita.tile.TileScheme;
import dev.gelismisharita.tile.TileService;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class WorldMapTileLayer {

    private static final int MAX_TILES_PER_AXIS = 12;

    public List<TileQuad> collect(MapProjection proj, TileService svc,
                                  TileScheme scheme, String sourceId, String baseUrl,
                                  String world, String mapId, int dynmapPixelsPerBlock,
                                  double centerX, double centerZ, float opacity) {
        List<TileQuad> quads = new ArrayList<>();
        if (proj == null || svc == null || baseUrl == null || baseUrl.isEmpty()) return quads;

        int zoom = scheme.zoomFor(proj.pixelsPerBlock(), dynmapPixelsPerBlock);
        double blocksPerTile = scheme.blocksPerTile(zoom, dynmapPixelsPerBlock);
        if (!(blocksPerTile > 0)) return quads;
        double originZ = scheme.originZ(baseUrl, dynmapPixelsPerBlock);

        double minWorldX = proj.screenToWorldX(0);
        double maxWorldX = proj.screenToWorldX(proj.screenWidth);
        double minWorldZ = proj.screenToWorldY(0);
        double maxWorldZ = proj.screenToWorldY(proj.screenHeight);

        int centerTX = (int) Math.floor(centerX / blocksPerTile);
        int centerTZ = (int) Math.floor((centerZ - originZ) / blocksPerTile);
        int minTX = Math.max(centerTX - MAX_TILES_PER_AXIS, (int) Math.floor(minWorldX / blocksPerTile));
        int maxTX = Math.min(centerTX + MAX_TILES_PER_AXIS, (int) Math.floor(maxWorldX / blocksPerTile));
        int minTZ = Math.max(centerTZ - MAX_TILES_PER_AXIS, (int) Math.floor((minWorldZ - originZ) / blocksPerTile));
        int maxTZ = Math.min(centerTZ + MAX_TILES_PER_AXIS, (int) Math.floor((maxWorldZ - originZ) / blocksPerTile));

        double width = blocksPerTile * proj.pixelsPerBlock();
        double height = width;

        for (int tz = minTZ; tz <= maxTZ; tz++) {
            for (int tx = minTX; tx <= maxTX; tx++) {
                TileService.TileId id = new TileService.TileId(sourceId, zoom, tx, tz);
                Optional<TileService.LoadedTile> loaded =
                        svc.getOrRequest(id, scheme, baseUrl, world, mapId);
                if (loaded.isEmpty()) continue;
                TileService.LoadedTile tile = loaded.get();
                if (tile.isClosed() || tile.texture() == null) continue;

                double cx = (tx + 0.5) * blocksPerTile;
                double cz = (tz + 0.5) * blocksPerTile + originZ;
                double sx = proj.worldToScreenX(cx);
                double sy = proj.worldToScreenY(cz);
                int[] region = scheme.sourceRegion(tile.width(), tile.height());
                quads.add(new TileQuad(tile.textureId(), sx, sy, width, height,
                        0f, opacity, region[0], region[1], tile.width(), tile.height()));
            }
        }
        return quads;
    }

    public void draw(DrawContext ctx, List<TileQuad> quads) {
        for (TileQuad q : quads) TileOverlay.draw(ctx, q);
    }
}
