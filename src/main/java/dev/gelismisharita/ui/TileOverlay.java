package dev.gelismisharita.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.tile.TileScheme;
import dev.gelismisharita.tile.TileService;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;

/** Renders WebMap tiles over Xaero's world map, aligned to world block coordinates. */
final class TileOverlay {
    private static final int MAX_VISIBLE_TILES = 100;

    private TileOverlay() {
    }

    static void render(DrawContext context, Screen screen, WebMapProfile profile,
                       TileService tileService, float opacity) {
        MapProjection projection = MapProjection.of(screen);
        TileScheme scheme = tileService.scheme(profile);
        if (projection == null || scheme == null || projection.pixelsPerBlock() <= 0) {
            return;
        }
        double halfWidth = screen.width / 2.0 / projection.pixelsPerBlock();
        double halfHeight = screen.height / 2.0 / projection.pixelsPerBlock();

        context.draw(); // Do not mix earlier batched geometry with the tiles.
        context.getMatrices().push();
        try {
            int argb = TileQuad.argb(opacity);
            for (TileScheme.Tile tile : scheme.visible(
                    projection.cameraX() - halfWidth, projection.cameraZ() - halfHeight,
                    projection.cameraX() + halfWidth, projection.cameraZ() + halfHeight,
                    projection.pixelsPerBlock(), MAX_VISIBLE_TILES)) {
                TileService.TileTexture texture = tileService.texture(tile.uri());
                if (texture != null) {
                    TileQuad.draw(context, scheme, texture,
                            projection.screenX(tile.originX()), projection.screenY(tile.originZ()),
                            projection.screenX(tile.originX() + tile.uX()),
                            projection.screenY(tile.originZ() + tile.uZ()),
                            projection.screenX(tile.originX() + tile.vX()),
                            projection.screenY(tile.originZ() + tile.vZ()),
                            200.0F, argb);
                }
            }
        } finally {
            context.getMatrices().pop();
            context.draw();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }
}
