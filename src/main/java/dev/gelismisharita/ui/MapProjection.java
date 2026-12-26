package dev.gelismisharita.ui;

import dev.gelismisharita.xaero.XaeroBridge;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.Window;

/** World <-> GUI mapping for Xaero's full screen world map (north-up). */
public final class MapProjection {

    public final int screenWidth;
    public final int screenHeight;
    private final double cameraX;
    private final double cameraZ;
    private final double pixelsPerBlock;
    private final double originX;
    private final double originY;

    MapProjection(int screenWidth, int screenHeight, double originX, double originY,
                  double cameraX, double cameraZ, double pixelsPerBlock) {
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.originX = originX;
        this.originY = originY;
        this.cameraX = cameraX;
        this.cameraZ = cameraZ;
        this.pixelsPerBlock = pixelsPerBlock;
    }

    /** Null when the world map is not open or cannot be read. */
    public static MapProjection probe() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return null;
        XaeroBridge.MapCamera camera = XaeroBridge.readGuiMapCamera(client.currentScreen);
        if (camera == null) return null;
        Window w = client.getWindow();
        double guiScale = w.getScaleFactor();
        // Xaero's scale is in framebuffer pixels; DrawContext works in GUI pixels.
        double ppb = camera.scale() / guiScale;
        if (!(ppb > 0) || !Double.isFinite(ppb)) return null;
        return new MapProjection(w.getScaledWidth(), w.getScaledHeight(),
                w.getFramebufferWidth() / guiScale / 2.0,
                w.getFramebufferHeight() / guiScale / 2.0,
                camera.x(), camera.z(), ppb);
    }

    public double pixelsPerBlock() { return pixelsPerBlock; }

    public double worldToScreenX(double worldX) {
        return originX + (worldX - cameraX) * pixelsPerBlock;
    }

    public double worldToScreenY(double worldZ) {
        return originY + (worldZ - cameraZ) * pixelsPerBlock;
    }

    public double screenToWorldX(double screenX) {
        return cameraX + (screenX - originX) / pixelsPerBlock;
    }

    /** Returns world Z for a screen Y. */
    public double screenToWorldY(double screenY) {
        return cameraZ + (screenY - originY) / pixelsPerBlock;
    }
}
