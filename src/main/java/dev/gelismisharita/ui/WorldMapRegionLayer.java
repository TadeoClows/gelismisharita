package dev.gelismisharita.ui;

import net.minecraft.client.gui.DrawContext;

public final class WorldMapRegionLayer {

    private static final int REGION_SIZE = 512;
    private static final int BORDER_COLOR = 0x60FFFFFF;
    private static final int BORDER_THICKNESS = 1;
    private static final double MIN_LINE_SPACING = 4.0;

    public void render(DrawContext context, MapProjection proj) {
        if (proj == null) return;
        // Zoomed far out the grid would be a solid wash, so draw nothing.
        if (REGION_SIZE * proj.pixelsPerBlock() < MIN_LINE_SPACING) return;

        int minWorldX = (int) Math.floor(proj.screenToWorldX(0));
        int maxWorldX = (int) Math.ceil(proj.screenToWorldX(proj.screenWidth));
        int minWorldZ = (int) Math.floor(proj.screenToWorldY(0));
        int maxWorldZ = (int) Math.ceil(proj.screenToWorldY(proj.screenHeight));

        int minRX = Math.floorDiv(minWorldX, REGION_SIZE);
        int maxRX = Math.ceilDiv(maxWorldX, REGION_SIZE);
        int minRZ = Math.floorDiv(minWorldZ, REGION_SIZE);
        int maxRZ = Math.ceilDiv(maxWorldZ, REGION_SIZE);

        for (int rx = minRX; rx <= maxRX; rx++) {
            int sx = (int) Math.round(proj.worldToScreenX(rx * (double) REGION_SIZE));
            if (sx < 0 || sx > proj.screenWidth) continue;
            context.fill(sx - BORDER_THICKNESS / 2, 0,
                    sx + BORDER_THICKNESS / 2 + 1, proj.screenHeight, BORDER_COLOR);
        }
        for (int rz = minRZ; rz <= maxRZ; rz++) {
            int sy = (int) Math.round(proj.worldToScreenY(rz * (double) REGION_SIZE));
            if (sy < 0 || sy > proj.screenHeight) continue;
            context.fill(0, sy - BORDER_THICKNESS / 2,
                    proj.screenWidth, sy + BORDER_THICKNESS / 2 + 1, BORDER_COLOR);
        }
    }
}
