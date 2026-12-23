package dev.gelismisharita.poi;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.gelismisharita.config.WebMapProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Shared parsing helpers. A single broken marker is skipped, not fatal. */
final class ProviderSupport {
    static final int MAX_POIS = 5000;
    static final int MAX_REGIONS = 2500;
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
        int color = paletteColor(group);
        out.add(new ExternalPoi(id, label, x, y, z, profile.dimensionId(), group, color, profile.id()));
    }

    static void addRegion(List<ExternalRegion> out, WebMapProfile profile, String id, String rawLabel,
                          String category, List<double[]> rings, int strokeColor, int fillColor,
                          float lineWidth) {
        if (out.size() >= MAX_REGIONS || rings == null || rings.isEmpty()) {
            return;
        }
        double[] outer = rings.get(0);
        if (outer == null || outer.length < 6) {
            return;
        }
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        for (int i = 0; i + 1 < outer.length; i += 2) {
            double x = outer[i];
            double z = outer[i + 1];
            if (!Double.isFinite(x) || !Double.isFinite(z)) {
                return;
            }
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (z < minZ) minZ = z;
            if (z > maxZ) maxZ = z;
        }
        if (!Double.isFinite(minX) || !Double.isFinite(maxX)) {
            return;
        }

        String group = plainText(category);
        String label = plainText(rawLabel);
        if (label.isEmpty()) {
            label = group;
        }

        int fallbackRgb = paletteColor(label.isEmpty() ? group : label) & 0x00FFFFFF;
        int resolvedStroke = strokeColor != 0 ? strokeColor : (0xE6000000 | fallbackRgb);
        int resolvedFill = fillColor != 0 ? fillColor : (0x34000000 | (resolvedStroke & 0x00FFFFFF));
        float width = Float.isFinite(lineWidth) ? Math.clamp(lineWidth, 1.0f, 5.0f) : 2.0f;

        double[] centroid = polygonCentroid(outer, (minX + maxX) * 0.5, (minZ + maxZ) * 0.5);
        List<double[]> validRings = new ArrayList<>(rings.size());
        for (double[] ring : rings) {
            if (ring != null && ring.length >= 6) {
                validRings.add(ring);
            }
        }
        if (validRings.isEmpty()) {
            return;
        }

        out.add(new ExternalRegion(
                id,
                label,
                group,
                profile.dimensionId(),
                List.copyOf(validRings),
                minX,
                maxX,
                minZ,
                maxZ,
                centroid[0],
                centroid[1],
                resolvedStroke,
                resolvedFill,
                width,
                profile.id()
        ));
    }

    private static double[] polygonCentroid(double[] ring, double fallbackX, double fallbackZ) {
        int count = ring.length / 2;
        double area2 = 0.0;
        double cx = 0.0;
        double cz = 0.0;
        for (int i = 0; i < count; i++) {
            int j = (i + 1) % count;
            double x0 = ring[i * 2];
            double z0 = ring[i * 2 + 1];
            double x1 = ring[j * 2];
            double z1 = ring[j * 2 + 1];
            double cross = x0 * z1 - x1 * z0;
            area2 += cross;
            cx += (x0 + x1) * cross;
            cz += (z0 + z1) * cross;
        }
        if (Math.abs(area2) < 1e-6) {
            return new double[]{fallbackX, fallbackZ};
        }
        return new double[]{cx / (3.0 * area2), cz / (3.0 * area2)};
    }

    static double[] ringFromPointArray(JsonArray points) {
        if (points == null || points.size() < 3) {
            return null;
        }
        double[] coords = new double[points.size() * 2];
        int outIdx = 0;
        for (JsonElement el : points) {
            if (el == null) {
                continue;
            }
            if (el.isJsonObject()) {
                JsonObject pt = el.getAsJsonObject();
                if (!pt.has("x") || !pt.has("z")) {
                    continue;
                }
                coords[outIdx++] = pt.get("x").getAsDouble();
                coords[outIdx++] = pt.get("z").getAsDouble();
            } else if (el.isJsonArray()) {
                JsonArray pair = el.getAsJsonArray();
                if (pair.size() < 2) {
                    continue;
                }
                coords[outIdx++] = pair.get(0).getAsDouble();
                coords[outIdx++] = pair.get(1).getAsDouble();
            }
        }
        if (outIdx < 6) {
            return null;
        }
        if (outIdx == coords.length) {
            return coords;
        }
        double[] trimmed = new double[outIdx];
        System.arraycopy(coords, 0, trimmed, 0, outIdx);
        return trimmed;
    }

    static double[] ringFromCircle(double centerX, double centerZ, double radiusX, double radiusZ, int segments) {
        if (!Double.isFinite(centerX) || !Double.isFinite(centerZ)
                || !Double.isFinite(radiusX) || !Double.isFinite(radiusZ)
                || radiusX <= 0 || radiusZ <= 0) {
            return null;
        }
        int n = Math.clamp(segments, 12, 64);
        double[] ring = new double[n * 2];
        for (int i = 0; i < n; i++) {
            double angle = (2.0 * Math.PI * i) / n;
            ring[i * 2] = centerX + Math.cos(angle) * radiusX;
            ring[i * 2 + 1] = centerZ + Math.sin(angle) * radiusZ;
        }
        return ring;
    }

    static int paletteColor(String key) {
        String safe = key == null ? "" : key;
        return PALETTE[Math.floorMod(safe.hashCode(), PALETTE.length)];
    }

    /** Parses BlueMap {"r":255,"g":0,"b":0,"a":0.5} or CSS color strings into ARGB. */
    static int parseColorElement(JsonElement element, double defaultAlpha) {
        if (element == null || element.isJsonNull()) {
            return 0;
        }
        if (element.isJsonPrimitive()) {
            return parseCssColor(element.getAsString(), defaultAlpha);
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            int r = obj.has("r") ? Math.clamp(obj.get("r").getAsInt(), 0, 255) : 255;
            int g = obj.has("g") ? Math.clamp(obj.get("g").getAsInt(), 0, 255) : 255;
            int b = obj.has("b") ? Math.clamp(obj.get("b").getAsInt(), 0, 255) : 255;
            double a = obj.has("a") ? obj.get("a").getAsDouble() : defaultAlpha;
            int alpha = Math.clamp((int) Math.round(a * 255.0), 0, 255);
            return (alpha << 24) | (r << 16) | (g << 8) | b;
        }
        return 0;
    }

    /** Parses #RGB, #RRGGBB, #RRGGBBAA, 0xRRGGBB or rgba(r,g,b,a) into ARGB. */
    static int parseCssColor(String raw, double opacity) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        String s = raw.strip().toLowerCase(Locale.ROOT);
        int alphaOverride = Double.isFinite(opacity)
                ? Math.clamp((int) Math.round(opacity * 255.0), 0, 255)
                : -1;
        try {
            if (s.startsWith("#")) {
                s = s.substring(1);
            } else if (s.startsWith("0x")) {
                s = s.substring(2);
            } else if (s.startsWith("rgba(") && s.endsWith(")")) {
                String[] parts = s.substring(5, s.length() - 1).split(",");
                if (parts.length >= 4) {
                    int r = Math.clamp(Integer.parseInt(parts[0].strip()), 0, 255);
                    int g = Math.clamp(Integer.parseInt(parts[1].strip()), 0, 255);
                    int b = Math.clamp(Integer.parseInt(parts[2].strip()), 0, 255);
                    double a = Double.parseDouble(parts[3].strip());
                    int alpha = alphaOverride >= 0 ? alphaOverride : Math.clamp((int) Math.round(a * 255.0), 0, 255);
                    return (alpha << 24) | (r << 16) | (g << 8) | b;
                }
                return 0;
            } else if (s.startsWith("rgb(") && s.endsWith(")")) {
                String[] parts = s.substring(4, s.length() - 1).split(",");
                if (parts.length >= 3) {
                    int r = Math.clamp(Integer.parseInt(parts[0].strip()), 0, 255);
                    int g = Math.clamp(Integer.parseInt(parts[1].strip()), 0, 255);
                    int b = Math.clamp(Integer.parseInt(parts[2].strip()), 0, 255);
                    int alpha = alphaOverride >= 0 ? alphaOverride : 220;
                    return (alpha << 24) | (r << 16) | (g << 8) | b;
                }
                return 0;
            }

            if (s.length() == 3) {
                int r = Integer.parseInt(s.substring(0, 1), 16) * 17;
                int g = Integer.parseInt(s.substring(1, 2), 16) * 17;
                int b = Integer.parseInt(s.substring(2, 3), 16) * 17;
                int alpha = alphaOverride >= 0 ? alphaOverride : 220;
                return (alpha << 24) | (r << 16) | (g << 8) | b;
            }
            if (s.length() == 6) {
                int rgb = Integer.parseInt(s, 16) & 0x00FFFFFF;
                int alpha = alphaOverride >= 0 ? alphaOverride : 220;
                return (alpha << 24) | rgb;
            }
            if (s.length() == 8) {
                long rgba = Long.parseLong(s, 16);
                int rgb = (int) ((rgba >> 8) & 0x00FFFFFFL);
                int embeddedAlpha = (int) (rgba & 0xFFL);
                int alpha = alphaOverride >= 0 ? alphaOverride : embeddedAlpha;
                return (alpha << 24) | rgb;
            }
        } catch (NumberFormatException ignored) {
        }
        return 0;
    }

    /** Web map labels are often HTML; keep the first non-empty line as plain text. */
    static String plainText(String html) {
        if (html == null) {
            return "";
        }
        String text = html.replaceAll("(?i)<(br|/div|/p|/h[1-6]|/li)\b[^>]*>", "
")
                .replaceAll("<[^>]*>", "")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", """).replace("&#39;", "'").replace("&amp;", "&")
                .replaceAll("§[0-9a-fk-orxA-FK-ORX]", "")
                .replace("§", "");
        String line = text.lines().map(String::strip).filter(s -> !s.isEmpty()).findFirst().orElse("");
        return line.length() > MAX_LABEL ? line.substring(0, MAX_LABEL - 1) + "…" : line;
    }

    static String string(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    static double number(JsonObject object, String key, double fallback) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                ? value.getAsDouble()
                : fallback;
    }
}
