package dev.gelismisharita.ui;

import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.minimap.MinimapProjection;
import dev.gelismisharita.poi.PoiStore;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

public final class PoiOverlay {

    private static final int POI_SIZE = 4;

    public void render(DrawContext context, MinimapProjection proj,
                       double playerX, double playerZ, WebMapProfile profile) {
        if (!proj.visible) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.world == null) return;

        // Spawn plus the custom POIs from pois.json.
        for (PoiStore.Poi poi : PoiStore.shared().snapshot()) {
            MinimapProjection.ScreenPos pos = proj.worldToScreen(poi.x(), poi.z(), playerX, playerZ);
            if (!proj.isScreenInsideMask(pos.x(), pos.y())) continue;

            int cx = (int) Math.round(pos.x());
            int cy = (int) Math.round(pos.y());
            int half = POI_SIZE / 2;
            int color = 0xFF000000 | (poi.color() & 0x00FFFFFF);

            context.fill(cx - half - 1, cy, cx + half + 1, cy + 1, 0xFF000000);
            context.fill(cx, cy - half - 1, cx + 1, cy + half + 1, 0xFF000000);
            context.fill(cx - half, cy, cx + half, cy + 1, color);
            context.fill(cx, cy - half, cx + 1, cy + half, color);
        }
    }
}
