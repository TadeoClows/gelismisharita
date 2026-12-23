package dev.gelismisharita.ui;

import dev.gelismisharita.xaero.XaeroBridge;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.Window;

/** World block coordinates to GUI coordinates, shared by all world-map overlay layers. */
record MapProjection(
        double cameraX,
        double cameraZ,
        double centerX,
        double centerY,
        double pixelsPerBlock,
        int viewWidth,
        int viewHeight) implements RegionOverlay.Viewport {

    /** Null if Xaero's camera cannot be read. */
    static MapProjection of(Screen screen) {
        XaeroBridge.Camera camera = XaeroBridge.camera(screen);
        if (camera == null) {
            return null;
        }
        Window window = MinecraftClient.getInstance().getWindow();
        double guiScale = window.getScaleFactor();
        double ppb = camera.scale() / guiScale;
        return new MapProjection(
                camera.x(),
                camera.z(),
                window.getFramebufferWidth() / 2.0 / guiScale,
                window.getFramebufferHeight() / 2.0 / guiScale,
                ppb,
                screen.width,
                screen.height);
    }

    @Override
    public double screenX(double worldX) {
        return centerX + (worldX - cameraX) * pixelsPerBlock;
    }

    @Override
    public double screenY(double worldZ) {
        return centerY + (worldZ - cameraZ) * pixelsPerBlock;
    }

    @Override
    public double minWorldX() {
        return cameraX - (viewWidth / 2.0) / pixelsPerBlock;
    }

    @Override
    public double maxWorldX() {
        return cameraX + (viewWidth / 2.0) / pixelsPerBlock;
    }

    @Override
    public double minWorldZ() {
        return cameraZ - (viewHeight / 2.0) / pixelsPerBlock;
    }

    @Override
    public double maxWorldZ() {
        return cameraZ + (viewHeight / 2.0) / pixelsPerBlock;
    }
}
