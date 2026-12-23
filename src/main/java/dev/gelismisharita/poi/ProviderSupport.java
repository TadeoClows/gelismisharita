package dev.gelismisharita.poi;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.gelismisharita.config.WebMapProfile;

import java.util.List;

/** Shared parsing helpers. A single broken marker is skipped, not fatal. */
final class ProviderSupport {
    static final int MAX_POIS = 5000;
    private static final int MAX_LABEL = 80;
    private static final int[] PALETTE = {
            0xFFFF6B6B, 0xFFFFB84D, 0xFFFFE66D, 0xFF7DDC74,
            0xFF4DD2D2, 0xFF6BA8FF, 0xFFB58CFF, 0xFFFF85C8};

    private ProviderSupport() {
    }

    static void add(List<ExternalPoi> out, WebMapProfile profile, String id, String rawLabel,
                    double x, Integer y, double z, String category) {
        String label = plainText(rawLabel);
        if (out.size() >= MAX_POIS || label.isEmpty() || !Double.isFinite(x) || !Double.isFinite(z)) {
            return;
        }
        String group = plainText(category);
        int color = PALETTE[Math.floorMod(group.hashCode(), PALETTE.length)];
        out.add(new ExternalPoi(id, label, x, y, z, profile.dimensionId(), group, color, profile.id()));
    }

    /** Web map labels are often HTML; keep the first non-empty line as plain text. */
    static String plainText(String html) {
        if (html == null) {
            return "";
        }
        String text = html.replaceAll("(?i)<(br|/div|/p|/h[1-6]|/li)\\b[^>]*>", "\n")
                .replaceAll("<[^>]*>", "")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
                .replace("Â§", "");
        String line = text.lines().map(String::strip).filter(s -> !s.isEmpty()).findFirst().orElse("");
        return line.length() > MAX_LABEL ? line.substring(0, MAX_LABEL - 1) + "â€¦" : line;
    }

    static String string(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }
}

