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

final class DynmapProvider implements WebMapProvider {
    static String resolveWorld(WebMapProfile profile) {
        String world = profile.remoteMapId();
        if (world == null || world.isBlank()) {
            return switch (profile.dimensionId()) {
                case "minecraft:the_nether" -> "world_nether";
                case "minecraft:the_end" -> "world_the_end";
                default -> "world";
            };
        }
        return world.strip();
    }

    @Override
    public URI markersUri(WebMapProfile profile) {
        String world = resolveWorld(profile);
        return URI.create(WebMapProvider.baseOf(profile) + "/tiles/_markers_/marker_"
                + WebMapProvider.segment(world) + ".json");
    }

    @Override
    public URI playersUri(WebMapProfile profile) {
        String world = resolveWorld(profile);
        return URI.create(WebMapProvider.baseOf(profile) + "/up/world/"
                + WebMapProvider.segment(world) + "/0");
    }

    @Override
    public int maxZoom() {
        return 5;
    }

    @Override
    public int blocksPerTile(int zoom) {
        return 128 << Math.clamp(zoom, 0, 5);
    }

    @Override
    public URI tileUri(WebMapProfile profile, int zoom, int tileX, int tileZ) {
        String world = resolveWorld(profile);
        int clampedZoom = Math.clamp(zoom, 0, 5);
        int dynmapY = -tileZ - 1;
        int groupX = Math.floorDiv(tileX, 32);
        int groupY = Math.floorDiv(dynmapY, 32);
        String zoomPrefix = clampedZoom == 0 ? "" : "z".repeat(clampedZoom) + "_";
        return URI.create(WebMapProvider.baseOf(profile) + "/tiles/"
                + WebMapProvider.segment(world) + "/flat/"
                + groupX + "_" + groupY + "/"
                + zoomPrefix + tileX + "_" + dynmapY + ".png");
    }

    @Override
    public List<ExternalPoi> parse(String body, WebMapProfile profile) {
        List<ExternalPoi> out = new ArrayList<>();
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonObject sets = root.getAsJsonObject("sets");
        if (sets == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> set : sets.entrySet()) {
            if (!set.getValue().isJsonObject()) {
                continue;
            }
            JsonObject group = set.getValue().getAsJsonObject();
            String category = ProviderSupport.string(group, "label", set.getKey());
            parseEntries(out, profile, group, "markers", set.getKey(), category);
            parseEntries(out, profile, group, "areas", set.getKey(), category);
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
                String name = ProviderSupport.plainText(ProviderSupport.string(p, "name",
                        ProviderSupport.string(p, "account", "")));
                if (name.isEmpty()) {
                    continue;
                }
                double x = p.get("x").getAsDouble();
                double y = p.has("y") ? p.get("y").getAsDouble() : 64.0;
                double z = p.get("z").getAsDouble();
                if (Double.isFinite(x) && Double.isFinite(z)) {
                    out.add(new ExternalPlayer(name, name, x, y, z, 0.0f));
                }
            } catch (RuntimeException ignored) {
            }
        }
        return out;
    }

    private static void parseEntries(List<ExternalPoi> out, WebMapProfile profile, JsonObject group,
                                     String kind, String setId, String category) {
        if (!group.has(kind) || !group.get(kind).isJsonObject()) {
            return;
        }
        for (Map.Entry<String, JsonElement> entry : group.getAsJsonObject(kind).entrySet()) {
            try {
                JsonObject marker = entry.getValue().getAsJsonObject();
                boolean area = kind.equals("areas");
                double x = area ? center(marker.getAsJsonArray("x")) : marker.get("x").getAsDouble();
                double z = area ? center(marker.getAsJsonArray("z")) : marker.get("z").getAsDouble();
                Integer y = area ? null : (int) Math.floor(marker.get("y").getAsDouble());
                ProviderSupport.add(out, profile, setId + "/" + kind + "/" + entry.getKey(),
                        ProviderSupport.string(marker, "label", ""), x, y, z, category);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static double center(JsonArray values) {
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (JsonElement value : values) {
            min = Math.min(min, value.getAsDouble());
            max = Math.max(max, value.getAsDouble());
        }
        return (min + max) / 2;
    }
}

