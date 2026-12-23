package dev.gelismisharita.poi;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.gelismisharita.config.WebMapProfile;

import java.net.URI;
import java.util.ArrayList;
import java.util.DoubleSummaryStatistics;
import java.util.List;

final class SquaremapProvider implements WebMapProvider {
    static String resolveWorld(WebMapProfile profile) {
        String world = profile.remoteMapId();
        if (world == null || world.isBlank()) {
            return profile.dimensionId().replace(':', '_');
        }
        return world.strip();
    }

    @Override
    public URI markersUri(WebMapProfile profile) {
        String world = resolveWorld(profile);
        return URI.create(WebMapProvider.baseOf(profile) + "/tiles/"
                + WebMapProvider.segment(world) + "/markers.json");
    }

    @Override
    public URI playersUri(WebMapProfile profile) {
        return URI.create(WebMapProvider.baseOf(profile) + "/tiles/players.json");
    }

    @Override
    public int maxZoom() {
        return 3;
    }

    @Override
    public int blocksPerTile(int zoom) {
        return 512 << Math.clamp(zoom, 0, 3);
    }

    @Override
    public URI tileUri(WebMapProfile profile, int zoom, int tileX, int tileZ) {
        String world = resolveWorld(profile);
        int sqZoom = 3 - Math.clamp(zoom, 0, 3);
        return URI.create(WebMapProvider.baseOf(profile) + "/tiles/"
                + WebMapProvider.segment(world) + "/" + sqZoom + "/"
                + tileX + "_" + tileZ + ".png");
    }

    @Override
    public List<ExternalPoi> parse(String body, WebMapProfile profile) {
        List<ExternalPoi> out = new ArrayList<>();
        for (JsonElement layerElement : JsonParser.parseString(body).getAsJsonArray()) {
            if (!layerElement.isJsonObject()) {
                continue;
            }
            JsonObject layer = layerElement.getAsJsonObject();
            String layerId = ProviderSupport.string(layer, "id", "layer");
            String category = ProviderSupport.string(layer, "name", layerId);
            JsonArray markers = layer.getAsJsonArray("markers");
            if (markers == null) {
                continue;
            }
            int index = 0;
            for (JsonElement element : markers) {
                String id = layerId + "/" + index++;
                try {
                    parseMarker(out, profile, element.getAsJsonObject(), id, category);
                } catch (RuntimeException ignored) {
                }
            }
        }
        return out;
    }

    @Override
    public List<ExternalPlayer> parsePlayers(String body, WebMapProfile profile) {
        List<ExternalPlayer> out = new ArrayList<>();
        String targetWorld = resolveWorld(profile);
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
                String world = ProviderSupport.string(p, "world", "");
                if (!world.isEmpty() && !world.equalsIgnoreCase(targetWorld)) {
                    continue;
                }
                String uuid = ProviderSupport.string(p, "uuid", "");
                String name = ProviderSupport.plainText(ProviderSupport.string(p, "name", ""));
                if (name.isEmpty()) {
                    continue;
                }
                double x = p.get("x").getAsDouble();
                double y = p.has("y") ? p.get("y").getAsDouble() : 64.0;
                double z = p.get("z").getAsDouble();
                float yaw = p.has("yaw") ? p.get("yaw").getAsFloat() : 0.0f;
                if (Double.isFinite(x) && Double.isFinite(z)) {
                    out.add(new ExternalPlayer(uuid, name, x, y, z, yaw));
                }
            } catch (RuntimeException ignored) {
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
            default -> null;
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

