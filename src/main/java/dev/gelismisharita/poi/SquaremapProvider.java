package dev.gelismisharita.poi;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.gelismisharita.config.WebMapProfile;

import java.net.URI;
import java.util.ArrayList;
import java.util.DoubleSummaryStatistics;
import java.util.List;

/** [{id, name, markers: [{type, point | center | points, tooltip, popup}]}] */
final class SquaremapProvider implements WebMapProvider {
    @Override
    public URI markersUri(WebMapProfile profile) {
        String world = profile.remoteMapId();
        if (world == null || world.isBlank()) {
            world = profile.dimensionId().replace(':', '_');
        }
        return URI.create(WebMapProvider.baseOf(profile) + "/tiles/"
                + WebMapProvider.segment(world) + "/markers.json");
    }

    @Override
    public List<ExternalPoi> parse(String body, WebMapProfile profile) {
        List<ExternalPoi> out = new ArrayList<>();
        for (JsonElement layerElement : JsonParser.parseString(body).getAsJsonArray()) {
            JsonObject layer = layerElement.getAsJsonObject();
            String layerId = ProviderSupport.string(layer, "id", "layer");
            String category = ProviderSupport.string(layer, "name", layerId);
            int index = 0;
            for (JsonElement element : layer.getAsJsonArray("markers")) {
                String id = layerId + "/" + index++;
                try {
                    parseMarker(out, profile, element.getAsJsonObject(), id, category);
                } catch (RuntimeException ignored) {
                    // Malformed marker.
                }
            }
        }
        return out;
    }

    private static void parseMarker(List<ExternalPoi> out, WebMapProfile profile, JsonObject marker,
                                    String id, String category) {
        String type = ProviderSupport.string(marker, "type", "");
        JsonElement geometry = switch (type) {
            case "icon" -> marker.get("point");
            case "circle", "ellipse" -> marker.get("center");
            case "rectangle", "polygon" -> marker.get("points");
            default -> null; // Lines and borders are not points of interest.
        };
        if (geometry == null) {
            return;
        }
        String label = ProviderSupport.string(marker, "tooltip",
                ProviderSupport.string(marker, "popup", type.equals("icon") ? category : ""));
        DoubleSummaryStatistics x = new DoubleSummaryStatistics();
        DoubleSummaryStatistics z = new DoubleSummaryStatistics();
        collect(geometry, x, z);
        if (x.getCount() > 0) {
            ProviderSupport.add(out, profile, id, label, (x.getMin() + x.getMax()) / 2, null,
                    (z.getMin() + z.getMax()) / 2, category);
        }
    }

    /** Polygon points are nested arrays, so walk them recursively. */
    private static void collect(JsonElement element, DoubleSummaryStatistics x, DoubleSummaryStatistics z) {
        if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(child -> collect(child, x, z));
        } else {
            JsonObject point = element.getAsJsonObject();
            x.accept(point.get("x").getAsDouble());
            z.accept(point.get("z").getAsDouble());
        }
    }
}
