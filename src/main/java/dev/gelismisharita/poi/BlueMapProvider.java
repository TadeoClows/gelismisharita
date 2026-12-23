package dev.gelismisharita.poi;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.gelismisharita.config.WebMapProfile;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * BlueMap endpoint & parser support.
 * Markers: /maps/{mapId}/live/markers.json
 * Players: /maps/{mapId}/live/players.json
 * Lowres 2D PNG tiles: /maps/{mapId}/tiles/{lod}/x{x}/z{z}.png
 */
final class BlueMapProvider implements WebMapProvider {
    private static final Set<String> TYPES = Set.of("poi", "html", "shape", "extrude");
    private static final Set<String> REGION_TYPES = Set.of("shape", "extrude");

    static String resolveMapId(WebMapProfile profile) {
        String map = profile.remoteMapId();
        if (map == null || map.isBlank()) {
            return switch (profile.dimensionId()) {
                case "minecraft:the_nether" -> "world_nether";
                case "minecraft:the_end" -> "world_the_end";
                default -> "world";
            };
        }
        return map.strip();
    }

    @Override
    public URI markersUri(WebMapProfile profile) {
        String map = resolveMapId(profile);
        return URI.create(WebMapProvider.baseOf(profile) + "/maps/"
                + WebMapProvider.segment(map) + "/live/markers.json");
    }

    @Override
    public URI playersUri(WebMapProfile profile) {
        String map = resolveMapId(profile);
        return URI.create(WebMapProvider.baseOf(profile) + "/maps/"
                + WebMapProvider.segment(map) + "/live/players.json");
    }

    @Override
    public int maxZoom() {
        return 2;
    }

    @Override
    public int blocksPerTile(int zoom) {
        return switch (Math.clamp(zoom, 0, 2)) {
            case 0 -> 500;
            case 1 -> 2500;
            default -> 12500;
        };
    }

    @Override
    public URI tileUri(WebMapProfile profile, int zoom, int tileX, int tileZ) {
        String map = resolveMapId(profile);
        int lod = Math.clamp(zoom, 0, 2) + 1;
        return URI.create(WebMapProvider.baseOf(profile) + "/maps/"
                + WebMapProvider.segment(map) + "/tiles/" + lod
                + "/x" + tileX + "/z" + tileZ + ".png");
    }

    @Override
    public List<ExternalPoi> parse(String body, WebMapProfile profile) {
        List<ExternalPoi> out = new ArrayList<>();
        JsonObject sets = JsonParser.parseString(body).getAsJsonObject();
        for (Map.Entry<String, JsonElement> set : sets.entrySet()) {
            if (!set.getValue().isJsonObject()) {
                continue;
            }
            JsonObject group = set.getValue().getAsJsonObject();
            String category = ProviderSupport.string(group, "label", set.getKey());
            JsonObject markers = group.getAsJsonObject("markers");
            if (markers == null) {
                continue;
            }
            for (Map.Entry<String, JsonElement> entry : markers.entrySet()) {
                try {
                    JsonObject marker = entry.getValue().getAsJsonObject();
                    String type = ProviderSupport.string(marker, "type", "");
                    if (!TYPES.contains(type)) {
                        continue;
                    }
                    // Valid polygon shapes are drawn as territory outlines instead of single dots.
                    if (REGION_TYPES.contains(type) && hasValidShape(marker)) {
                        continue;
                    }
                    JsonObject position = marker.getAsJsonObject("position");
                    ProviderSupport.add(out, profile, set.getKey() + "/" + entry.getKey(),
                            ProviderSupport.string(marker, "label", ""),
                            position.get("x").getAsDouble(),
                            (int) Math.floor(position.get("y").getAsDouble()),
                            position.get("z").getAsDouble(), category);
                } catch (RuntimeException ignored) {
                }
            }
        }
        return out;
    }

    @Override
    public List<ExternalRegion> parseRegions(String body, WebMapProfile profile) {
        List<ExternalRegion> out = new ArrayList<>();
        JsonObject sets = JsonParser.parseString(body).getAsJsonObject();
        for (Map.Entry<String, JsonElement> set : sets.entrySet()) {
            if (!set.getValue().isJsonObject()) {
                continue;
            }
            JsonObject group = set.getValue().getAsJsonObject();
            String category = ProviderSupport.string(group, "label", set.getKey());
            JsonObject markers = group.getAsJsonObject("markers");
            if (markers == null) {
                continue;
            }
            for (Map.Entry<String, JsonElement> entry : markers.entrySet()) {
                try {
                    JsonObject marker = entry.getValue().getAsJsonObject();
                    String type = ProviderSupport.string(marker, "type", "");
                    if (!REGION_TYPES.contains(type)) {
                        continue;
                    }
                    JsonArray shape = marker.getAsJsonArray("shape");
                    double[] outer = ProviderSupport.ringFromPointArray(shape);
                    if (outer == null) {
                        continue;
                    }
                    List<double[]> rings = new ArrayList<>();
                    rings.add(outer);

                    if (marker.has("holes") && marker.get("holes").isJsonArray()) {
                        for (JsonElement holeEl : marker.getAsJsonArray("holes")) {
                            if (holeEl != null && holeEl.isJsonArray()) {
                                double[] hole = ProviderSupport.ringFromPointArray(holeEl.getAsJsonArray());
                                if (hole != null) {
                                    rings.add(hole);
                                }
                            }
                        }
                    }

                    int strokeColor = ProviderSupport.parseColorElement(marker.get("lineColor"), 0.90);
                    int fillColor = ProviderSupport.parseColorElement(marker.get("fillColor"), 0.24);
                    float lineWidth = (float) ProviderSupport.number(marker, "lineWidth", 2.0);
                    String label = ProviderSupport.string(marker, "label",
                            ProviderSupport.string(marker, "detail", ""));

                    ProviderSupport.addRegion(out, profile, set.getKey() + "/" + entry.getKey(),
                            label, category, rings, strokeColor, fillColor, lineWidth);
                } catch (RuntimeException ignored) {
                }
            }
        }
        return out;
    }

    private static boolean hasValidShape(JsonObject marker) {
        return marker.has("shape") && marker.get("shape").isJsonArray()
                && marker.getAsJsonArray("shape").size() >= 3;
    }

    @Override
    public List<ExternalPlayer> parsePlayers(String body, WebMapProfile profile) {
        List<ExternalPlayer> out = new ArrayList<>();
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray players = root.getAsJsonArray("players");
        if (players == null) {
            return out;
        }
        for (JsonElement element : players) {
            if (!element.isJsonObject()) {
                continue;
            }
            try {
                JsonObject p = element.getAsJsonObject();
                if (p.has("foreign") && p.get("foreign").getAsBoolean()) {
                    continue;
                }
                String uuid = ProviderSupport.string(p, "uuid", "");
                String name = ProviderSupport.plainText(ProviderSupport.string(p, "name", ""));
                if (name.isEmpty()) {
                    continue;
                }
                JsonObject pos = p.getAsJsonObject("position");
                double x = pos.get("x").getAsDouble();
                double y = pos.has("y") ? pos.get("y").getAsDouble() : 64.0;
                double z = pos.get("z").getAsDouble();
                float yaw = 0.0f;
                if (p.has("rotation") && p.get("rotation").isJsonObject()) {
                    JsonObject rot = p.getAsJsonObject("rotation");
                    if (rot.has("yaw")) {
                        yaw = rot.get("yaw").getAsFloat();
                    }
                }
                if (Double.isFinite(x) && Double.isFinite(z)) {
                    out.add(new ExternalPlayer(uuid, name, x, y, z, yaw));
                }
            } catch (RuntimeException ignored) {
            }
        }
        return out;
    }
}
