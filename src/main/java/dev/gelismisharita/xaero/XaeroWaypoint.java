package dev.gelismisharita.xaero;

/** Read-only snapshot of a waypoint from Xaero's Minimap / World Map. */
public record XaeroWaypoint(
        String name,
        String symbol,
        int x,
        Integer y,
        int z,
        int color,
        boolean temporary) {
}

