package dev.gelismisharita.ui;

import dev.gelismisharita.minimap.MinimapProjection;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

public final class MinimapRegionLayer {

    private static final int REGION_SIZE = 512;
    private static final int BORDER_COLOR = 0x40FFFFFF;
    private static final int MAX_REGIONS_PER_AXIS = 8;

    public void render(DrawContext context, MinimapProjection proj,
                       double playerX, double playerZ) {
        if (!proj.visible) return;

        MinimapProjection.WorldBounds b = proj.visibleWorldBounds(playerX, playerZ);
        int centerRX = (int) Math.floor(playerX / REGION_SIZE);
        int centerRZ = (int) Math.floor(playerZ / REGION_SIZE);
        int minRX = Math.max(centerRX - MAX_REGIONS_PER_AXIS, (int) Math.ceil(b.minX() / REGION_SIZE));
        int maxRX = Math.min(centerRX + MAX_REGIONS_PER_AXIS, (int) Math.floor(b.maxX() / REGION_SIZE));
        int minRZ = Math.max(centerRZ - MAX_REGIONS_PER_AXIS, (int) Math.ceil(b.minZ() / REGION_SIZE));
        int maxRZ = Math.min(centerRZ + MAX_REGIONS_PER_AXIS, (int) Math.floor(b.maxZ() / REGION_SIZE));

        for (int rx = minRX; rx <= maxRX; rx++) {
            double wx = (double) rx * REGION_SIZE;
            drawWorldLine(context, proj, wx, b.minZ(), wx, b.maxZ(), playerX, playerZ);
        }
        for (int rz = minRZ; rz <= maxRZ; rz++) {
            double wz = (double) rz * REGION_SIZE;
            drawWorldLine(context, proj, b.minX(), wz, b.maxX(), wz, playerX, playerZ);
        }
    }

    private static void drawWorldLine(DrawContext context, MinimapProjection proj,
                                      double wx1, double wz1, double wx2, double wz2,
                                      double playerX, double playerZ) {
        MinimapProjection.ScreenPos a = proj.worldToScreen(wx1, wz1, playerX, playerZ);
        MinimapProjection.ScreenPos b = proj.worldToScreen(wx2, wz2, playerX, playerZ);

        double dx = b.x() - a.x();
        double dy = b.y() - a.y();
        double length = Math.hypot(dx, dy);
        if (length < 1.0) return;

        MatrixStack matrices = context.getMatrices();
        matrices.push();
        try {
            matrices.translate((a.x() + b.x()) / 2.0, (a.y() + b.y()) / 2.0, 0.0);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotation((float) Math.atan2(dy, dx)));
            int halfLen = (int) Math.ceil(length / 2.0);
            context.fill(-halfLen, 0, halfLen, 1, BORDER_COLOR);
        } finally {
            matrices.pop();
        }
    }
}
