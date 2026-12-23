package dev.gelismisharita.state;

public enum SyncStatus {
    SYNCED(0xFF55DD55, "Synced"),
    REFRESHING(0xFFFFD040, "Refreshing"),
    OFFLINE_CACHED(0xFF999999, "Offline / cached"),
    ERROR(0xFFDD5555, "Error");

    private final int color;
    private final String label;

    SyncStatus(int color, String label) {
        this.color = color;
        this.label = label;
    }

    public int color() {
        return color;
    }

    public String label() {
        return label;
    }
}

