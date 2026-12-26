package dev.gelismisharita.config;

import java.util.Locale;

public final class DimensionMatch {
    private DimensionMatch() {}

    public static boolean matches(String profileDim, String worldDim) {
        if (profileDim == null || profileDim.isEmpty()) return true;
        return normalize(profileDim).equals(normalize(worldDim));
    }

    private static String normalize(String s) {
        if (s == null) return "";
        int c = s.indexOf(':');
        return (c >= 0 ? s.substring(c + 1) : s).toLowerCase(Locale.ROOT);
    }
}
