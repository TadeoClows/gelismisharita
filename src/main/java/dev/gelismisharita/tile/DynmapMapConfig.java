package dev.gelismisharita.tile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * The top-down map of one Dynmap world, read from the server's client configuration.
 * m11..m23 project world (x, z) to map pixels.
 */
public record DynmapMapConfig(String prefix, String worldSuffix, String extension, int tilePixels,
                              int zoomLevels, double m11, double m13, double m21, double m23) {

    /** @throws IllegalStateException with a message explaining what is missing */
    public static DynmapMapConfig parse(String json, String world) {
        JsonArray worlds = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("worlds");
        if (worlds == null) {
            throw new IllegalStateException("Dynmap configuration lists no worlds");
        }
        List<String> names = new ArrayList<>();
        for (JsonElement element : worlds) {
            JsonObject entry = element.getAsJsonObject();
            String name = text(entry, "name", "");
            names.add(name);
            if (name.equals(world)) {
                return topDown(entry.getAsJsonArray("maps"), world);
            }
        }
        throw new IllegalStateException("World '" + world + "' not found, set the map id to one of " + names);
    }

    private static DynmapMapConfig topDown(JsonArray maps, String world) {
        DynmapMapConfig best = null;
        double bestScore = 0;
        for (JsonElement element : maps) {
            JsonObject map = element.getAsJsonObject();
            JsonArray m = map.getAsJsonArray("worldtomap");
            // Top-down means height does not move a point on the map.
            if (m == null || m.size() < 9
                    || Math.abs(m.get(1).getAsDouble()) > 1e-6 || Math.abs(m.get(4).getAsDouble()) > 1e-6) {
                continue;
            }
            double m11 = m.get(0).getAsDouble();
            double m13 = m.get(2).getAsDouble();
            double m21 = m.get(3).getAsDouble();
            double m23 = m.get(5).getAsDouble();
            double det = Math.abs(m11 * m23 - m13 * m21);
            if (det < 1e-9) {
                continue;
            }
            String prefix = text(map, "prefix", text(map, "name", "flat"));
            double score = det + (prefix.equals("flat") ? 1_000_000 : 0);
            if (score > bestScore) {
                bestScore = score;
                boolean dayNight = map.has("nightandday") && map.get("nightandday").getAsBoolean();
                best = new DynmapMapConfig(dayNight ? prefix + "_day" : prefix,
                        text(map, "append_to_world", ""), text(map, "image-format", "png"),
                        128 << integer(map, "tilescale", 0), Math.clamp(integer(map, "mapzoomout", 0), 0, 16),
                        m11, m13, m21, m23);
            }
        }
        if (best == null) {
            throw new IllegalStateException("World '" + world + "' has no top-down (flat) Dynmap map");
        }
        return best;
    }

    private static String text(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    private static int integer(JsonObject object, String key, int fallback) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsInt() : fallback;
    }
}
