package dev.gelismisharita.poi;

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
 * Lowres 2D PNG tiles: /maps/{mapId}/tiles/{lod}/x{x}/z{z}.png (lod 1 = 500 blocks/tile)
 */
final class BlueMapProvider implements WebMapProvider {
    private static final Set<String> TYPES = Set.of("poi", "html", "shape", "extrude");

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
        // BlueMap lowres 2D PNG tiles start at lod=1 (lod=0 is 3D .prbm geometry).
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
                    if (!TYPES.contains(ProviderSupport.string(marker, "type", ""))) {
                        continue;
                    }
                    JsonObject position = marker.getAsJsonObject("position");
                    ProviderSupport.add(out, profile, set.getKey() + "/" + entry.getKey(),
                            ProviderSupport.string(marker, "label", ""),
                            position.get("x").getAsDouble(),
                            (int) Math.floor(position.get("y").getAsDouble()),
                            position.get("z").getAsDouble(), category);
                } catch (RuntimeException ignored) {
                    // Malformed marker.
                }
            }
        }
        return out;
    }
}
