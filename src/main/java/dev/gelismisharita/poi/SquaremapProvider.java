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
                    parsePointMarker(out, profile, element.getAsJsonObject(), id, category);
                } catch (RuntimeException ignored) {
                }
            }
        }
        return out;
    }

    @Override
    public List<ExternalRegion> parseRegions(String body, WebMapProfile profile) {
        List<ExternalRegion> out = new ArrayList<>();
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
                    parseRegionMarker(out, profile, element.getAsJsonObject(), id, category);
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

    private static void parsePointMarker(List<ExternalPoi> out, WebMapProfile profile, JsonObject marker,
                                         String id, String category) {
        String type = ProviderSupport.string(marker, "type", "");
        // Polygons, rectangles and circles are rendered as colored borders by parseRegions.
        if (!"icon".equals(type)) {
            return;
        }
        JsonElement geometry = marker.get("point");
        if (geometry == null) {
            return;
        }
        String label = ProviderSupport.string(marker, "tooltip",
                ProviderSupport.string(marker, "popup", category));
        DoubleSummaryStatistics x = new DoubleSummaryStatistics();
        DoubleSummaryStatistics z = new DoubleSummaryStatistics();
        collect(geometry, x, z);
        if (x.getCount() > 0) {
            ProviderSupport.add(out, profile, id, label, (x.getMin() + x.getMax()) / 2, null,
                    (z.getMin() + z.getMax()) / 2, category);
        }
    }

    private static void parseRegionMarker(List<ExternalRegion> out, WebMapProfile profile, JsonObject marker,
                                          String id, String category) {
        String type = ProviderSupport.string(marker, "type", "");
        List<double[]> rings = switch (type) {
            case "polygon" -> extractPolygonRings(marker.get("points"));
            case "rectangle" -> extractRectangleRings(marker.get("points"));
            case "circle", "ellipse" -> extractCircleRings(marker);
            default -> List.of();
        };
        if (rings.isEmpty()) {
            return;
        }

        String rawStroke = ProviderSupport.string(marker, "strokeColor",
                ProviderSupport.string(marker, "color", ""));
        double strokeOpacity = ProviderSupport.number(marker, "strokeOpacity",
                ProviderSupport.number(marker, "opacity", 0.88));
        String rawFill = ProviderSupport.string(marker, "fillColor", rawStroke);
        double fillOpacity = ProviderSupport.number(marker, "fillOpacity", 0.24);
        float weight = (float) ProviderSupport.number(marker, "strokeWeight",
                ProviderSupport.number(marker, "weight", 2.0));

        int strokeColor = ProviderSupport.parseCssColor(rawStroke, strokeOpacity);
        int fillColor = ProviderSupport.parseCssColor(rawFill, fillOpacity);
        String label = ProviderSupport.string(marker, "tooltip",
                ProviderSupport.string(marker, "popup", ""));

        ProviderSupport.addRegion(out, profile, id, label, category, rings, strokeColor, fillColor, weight);
    }

    private static List<double[]> extractPolygonRings(JsonElement pointsEl) {
        if (pointsEl == null || !pointsEl.isJsonArray()) {
            return List.of();
        }
        JsonArray arr = pointsEl.getAsJsonArray();
        if (arr.isEmpty()) {
            return List.of();
        }
        List<double[]> rings = new ArrayList<>();
        JsonElement first = arr.get(0);
        if (first != null && first.isJsonArray()) {
            // Multi-ring polygon: [outerRing, hole1, hole2, ...]
            for (JsonElement sub : arr) {
                if (sub != null && sub.isJsonArray()) {
                    JsonArray subArr = sub.getAsJsonArray();
                    // Handle triple-nested MultiPolygon arrays gracefully
                    if (!subArr.isEmpty() && subArr.get(0).isJsonArray()
                            && subArr.get(0).getAsJsonArray().size() > 0
                            && subArr.get(0).getAsJsonArray().get(0).isJsonObject()) {
                        for (JsonElement polyRing : subArr) {
                            if (polyRing.isJsonArray()) {
                                double[] ring = ProviderSupport.ringFromPointArray(polyRing.getAsJsonArray());
                                if (ring != null) {
                                    rings.add(ring);
                                }
                            }
                        }
                    } else {
                        double[] ring = ProviderSupport.ringFromPointArray(subArr);
                        if (ring != null) {
                            rings.add(ring);
                        }
                    }
                }
            }
        } else {
            double[] ring = ProviderSupport.ringFromPointArray(arr);
            if (ring != null) {
                rings.add(ring);
            }
        }
        return rings;
    }

    private static List<double[]> extractRectangleRings(JsonElement pointsEl) {
        if (pointsEl == null || !pointsEl.isJsonArray()) {
            return List.of();
        }
        JsonArray arr = pointsEl.getAsJsonArray();
        if (arr.size() < 2 || !arr.get(0).isJsonObject() || !arr.get(1).isJsonObject()) {
            return List.of();
        }
        JsonObject p0 = arr.get(0).getAsJsonObject();
        JsonObject p1 = arr.get(1).getAsJsonObject();
        double x0 = p0.get("x").getAsDouble();
        double z0 = p0.get("z").getAsDouble();
        double x1 = p1.get("x").getAsDouble();
        double z1 = p1.get("z").getAsDouble();
        double[] ring = new double[]{
                x0, z0,
                x1, z0,
                x1, z1,
                x0, z1
        };
        return List.of(ring);
    }

    private static List<double[]> extractCircleRings(JsonObject marker) {
        JsonObject center = marker.getAsJsonObject("center");
        if (center == null) {
            return List.of();
        }
        double cx = center.get("x").getAsDouble();
        double cz = center.get("z").getAsDouble();
        double rx = ProviderSupport.number(marker, "radiusX", ProviderSupport.number(marker, "radius", 0.0));
        double rz = ProviderSupport.number(marker, "radiusZ", rx);
        double[] ring = ProviderSupport.ringFromCircle(cx, cz, rx, rz, 32);
        return ring == null ? List.of() : List.of(ring);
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
