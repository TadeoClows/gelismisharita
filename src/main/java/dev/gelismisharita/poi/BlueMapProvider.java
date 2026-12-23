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

/** {setId: {label, markers: {id: {type, label, position: {x,y,z}}}}} */
final class BlueMapProvider implements WebMapProvider {
    private static final Set<String> TYPES = Set.of("poi", "html", "shape", "extrude");

    @Override
    public URI markersUri(WebMapProfile profile) {
        String map = profile.remoteMapId();
        if (map == null || map.isBlank()) {
            map = switch (profile.dimensionId()) {
                case "minecraft:the_nether" -> "world_nether";
                case "minecraft:the_end" -> "world_the_end";
                default -> "world";
            };
        }
        return URI.create(WebMapProvider.baseOf(profile) + "/maps/"
                + WebMapProvider.segment(map) + "/live/markers.json");
    }

    @Override
    public List<ExternalPoi> parse(String body, WebMapProfile profile) {
        List<ExternalPoi> out = new ArrayList<>();
        JsonObject sets = JsonParser.parseString(body).getAsJsonObject();
        for (Map.Entry<String, JsonElement> set : sets.entrySet()) {
            JsonObject group = set.getValue().getAsJsonObject();
            String category = ProviderSupport.string(group, "label", set.getKey());
            for (Map.Entry<String, JsonElement> entry : group.getAsJsonObject("markers").entrySet()) {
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
