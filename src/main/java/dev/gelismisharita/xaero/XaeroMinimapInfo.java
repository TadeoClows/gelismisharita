package dev.gelismisharita.xaero;

public final class XaeroMinimapInfo {

    public final boolean available;
    public final boolean hudHidden;
    public final XaeroBridge.Shape shape;
    public final double centerX;
    public final double centerY;
    public final double fullSize;
    public final double pixelsPerBlock;
    public final boolean lockNorth;
    public final int guiScale;

    public XaeroMinimapInfo(boolean available, boolean hudHidden, XaeroBridge.Shape shape,
                            double centerX, double centerY, double fullSize,
                            double pixelsPerBlock, boolean lockNorth, int guiScale) {
        this.available = available;
        this.hudHidden = hudHidden;
        this.shape = shape;
        this.centerX = centerX;
        this.centerY = centerY;
        this.fullSize = fullSize;
        this.pixelsPerBlock = pixelsPerBlock;
        this.lockNorth = lockNorth;
        this.guiScale = guiScale;
    }

    public static XaeroMinimapInfo unavailable() {
        return new XaeroMinimapInfo(false, false, XaeroBridge.Shape.SQUARE, 0, 0, 0, 0, false, 1);
    }
}
