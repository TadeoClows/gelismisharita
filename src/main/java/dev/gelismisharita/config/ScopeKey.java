package dev.gelismisharita.config;

import java.util.Locale;

/** Isolation key for every profile, marker and cache entry. */
public record ScopeKey(String serverKey, String dimensionId) {
    public ScopeKey {
        if (serverKey == null || serverKey.isBlank() || dimensionId == null || dimensionId.isBlank()) {
            throw new IllegalArgumentException("serverKey and dimensionId are required");
        }
    }

    /** Normalizes a multiplayer address: "Play.Example.com.:25565" -> "play.example.com". */
    public static String normalizeServerAddress(String address) {
        String key = address.trim().toLowerCase(Locale.ROOT);
        if (key.endsWith(":25565")) {
            key = key.substring(0, key.length() - ":25565".length());
        }
        // Drop the DNS root dot, both with and without an explicit port.
        return key.replaceFirst("\\.(?=$|:\\d+$)", "");
    }
}

