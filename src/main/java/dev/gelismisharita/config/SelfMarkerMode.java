package dev.gelismisharita.config;

/** Whether and where this mod draws its own player arrow on the minimap. */
public enum SelfMarkerMode {
    OFF,
    /** Default: draw nothing while Xaero's minimap (and its own indicator) is present. */
    AUTO_HIDE_WITH_XAERO,
    /** Exactly on the minimap centre, deliberately covering Xaero's indicator. */
    ALIGN_OVER_XAERO,
    /** At the player's position on the web tiles, including calibration offsets. */
    ALWAYS;

    public enum Placement { NONE, XAERO_CENTER, MAP_POSITION }

    public Placement placement(boolean xaeroMinimapPresent) {
        return switch (this) {
            case OFF -> Placement.NONE;
            case AUTO_HIDE_WITH_XAERO -> xaeroMinimapPresent ? Placement.NONE : Placement.MAP_POSITION;
            case ALIGN_OVER_XAERO -> Placement.XAERO_CENTER;
            case ALWAYS -> Placement.MAP_POSITION;
        };
    }

    /** Tiles leave a hole at the centre unless the point is to cover Xaero's indicator. */
    public boolean keepsXaeroIndicatorClear() {
        return this != ALIGN_OVER_XAERO;
    }
}
