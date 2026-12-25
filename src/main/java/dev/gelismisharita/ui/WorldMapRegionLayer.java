package dev.gelismisharita.ui;

import dev.gelismisharita.minimap.MinimapProjection;
import dev.gelismisharita.poi.ExternalPoi;
import dev.gelismisharita.poi.ExternalRegion;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.List;

/** Territories on Xaero's world map, following its camera and zoom. */
final class WorldMapRegionLayer {
    private WorldMapRegionLayer() {
    }

    static void render(DrawContext context, Screen screen, List<ExternalRegion> all,
                       List<ExternalPoi> pois, int mouseX, int mouseY) {
        MapProjection map = MapProjection.of(screen);
        if (map == null || map.pixelsPerBlock() <= 0 || all.isEmpty()) {
            return;
        }
        // A square frame large enough to hold the whole screen, north up.
        MinimapProjection frame = new MinimapProjection(map.centerX(), map.centerY(),
                Math.max(screen.width, screen.height), map.pixelsPerBlock(), false,
                map.cameraX(), map.cameraZ(), 0.0);
        List<ExternalRegion> visible = MinimapRegionLayer.visible(all, frame);

        context.draw();
        context.getMatrices().push();
        try {
            context.getMatrices().translate(0.0F, 0.0F, 210.0F);
            MinimapRegionLayer.render(context, frame, visible);
        } finally {
            context.getMatrices().pop();
            context.draw();
        }

        // A marker under the cursor shows its own tooltip.
        for (ExternalPoi poi : pois) {
            if (Math.hypot(map.screenX(poi.x()) - mouseX, map.screenY(poi.z()) - mouseY) <= 5) {
                return;
            }
        }
        ExternalRegion region = MinimapRegionLayer.at(visible, frame.worldX(mouseX, mouseY),
                frame.worldZ(mouseX, mouseY), 3.0 / map.pixelsPerBlock());
        if (region != null) {
            context.drawTooltip(MinecraftClient.getInstance().textRenderer, List.of(
                    Text.literal(region.label()),
                    Text.literal(region.type() + " - " + region.group()),
                    Text.literal("Area: " + Math.round(region.area()) + " blocks")), mouseX, mouseY);
        }
    }
}
