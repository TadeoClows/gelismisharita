package dev.gelismisharita.ui;

import dev.gelismisharita.minimap.MinimapProjection;
import dev.gelismisharita.minimap.ShapeClipper;
import dev.gelismisharita.tile.TileScheme;
import dev.gelismisharita.tile.TileService;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class MinimapTileLayer {

    private static final int MAX_TILES_PER_AXIS = 6;

    /** Requests the visible tiles once per frame and returns the ones that are ready. */
    public List<TileQuad> collect(MinimapProjection proj, TileService svc,
                                  TileScheme scheme, String sourceId, String baseUrl,
                                  String world, String mapId, int dynmapPixelsPerBlock,
                                  double playerX, double playerZ, float opacity) {
        List<TileQuad> quads = new ArrayList<>();
        if (!proj.visible || svc == null || baseUrl == null || baseUrl.isEmpty()) return quads;

        int zoom = scheme.zoomFor(proj.pixelsPerBlock, dynmapPixelsPerBlock);
        double blocksPerTile = scheme.blocksPerTile(zoom, dynmapPixelsPerBlock);
        if (!(blocksPerTile > 0)) return quads;
        double originZ = scheme.originZ(baseUrl, dynmapPixelsPerBlock);

        MinimapProjection.WorldBounds bounds = proj.visibleWorldBounds(playerX, playerZ);
        int centerTX = (int) Math.floor(playerX / blocksPerTile);
        int centerTZ = (int) Math.floor((playerZ - originZ) / blocksPerTile);
        int minTX = Math.max(centerTX - MAX_TILES_PER_AXIS, (int) Math.floor(bounds.minX() / blocksPerTile));
        int maxTX = Math.min(centerTX + MAX_TILES_PER_AXIS, (int) Math.floor(bounds.maxX() / blocksPerTile));
        int minTZ = Math.max(centerTZ - MAX_TILES_PER_AXIS, (int) Math.floor((bounds.minZ() - originZ) / blocksPerTile));
        int maxTZ = Math.min(centerTZ + MAX_TILES_PER_AXIS, (int) Math.floor((bounds.maxZ() - originZ) / blocksPerTile));

        double width = blocksPerTile * proj.pixelsPerBlock * proj.calScaleX;
        double height = blocksPerTile * proj.pixelsPerBlock * proj.calScaleY;

        for (int tz = minTZ; tz <= maxTZ; tz++) {
            for (int tx = minTX; tx <= maxTX; tx++) {
                TileService.TileId id = new TileService.TileId(sourceId, zoom, tx, tz);
                Optional<TileService.LoadedTile> loaded =
                        svc.getOrRequest(id, scheme, baseUrl, world, mapId);
                if (loaded.isEmpty()) continue;

                TileService.LoadedTile tile = loaded.get();
                if (tile.isClosed() || tile.texture() == null) continue;

                MinimapProjection.ScreenPos center = proj.worldToScreen(
                        (tx + 0.5) * blocksPerTile, (tz + 0.5) * blocksPerTile + originZ, playerX, playerZ);
                int[] region = scheme.sourceRegion(tile.width(), tile.height());
                quads.add(new TileQuad(tile.textureId(), center.x(), center.y(), width, height,
                        proj.rotationRadians, opacity,
                        region[0], region[1], tile.width(), tile.height()));
            }
        }
        return quads;
    }

    /** Draws inside the current scissor, skipping quads that cannot touch it. */
    public void draw(DrawContext context, List<TileQuad> quads, ShapeClipper.ClipRect clip) {
        for (TileQuad q : quads) {
            double reach = Math.hypot(q.width, q.height) / 2.0;
            if (q.centerX + reach < clip.x1() || q.centerX - reach > clip.x2()
                    || q.centerY + reach < clip.y1() || q.centerY - reach > clip.y2()) continue;
            TileOverlay.draw(context, q);
        }
    }
}
