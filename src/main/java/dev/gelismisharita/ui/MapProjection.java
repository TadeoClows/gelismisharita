package dev.gelismisharita.ui;

import dev.gelismisharita.xaero.XaeroBridge;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.Window;

/** World block coordinates to GUI coordinates, shared by all overlay markers. */
record MapProjection(double cameraX, double cameraZ, double centerX, double centerY, double pixelsPerBlock) {
    /** Null if Xaero's camera cannot be read. */
    static MapProjection of(Screen screen) {
        XaeroBridge.Camera camera = XaeroBridge.camera(screen);
        if (camera == null) {
            return null;
        }
        Window window = MinecraftClient.getInstance().getWindow();
        double guiScale = window.getScaleFactor();
        return new MapProjection(camera.x(), camera.z(),
                window.getFramebufferWidth() / 2.0 / guiScale,
                window.getFramebufferHeight() / 2.0 / guiScale,
                camera.scale() / guiScale);
    }

    double screenX(double worldX) {
        return centerX + (worldX - cameraX) * pixelsPerBlock;
    }

    double screenY(double worldZ) {
        return centerY + (worldZ - cameraZ) * pixelsPerBlock;
    }
}

