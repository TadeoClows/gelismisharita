package dev.gelismisharita.poi;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.minimap.ShapeClipper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Extracts area markers from the same documents the POI parsers read. */
public final class RegionParser {
    private static final int MAX_REGIONS = 4000;
    private static final int MAX_VERTICES = 200_000;
    private static final int CIRCLE_SEGMENTS = 40;
    private static final int[] PALETTE = {
            0xFF6B6B, 0xFFB84D, 0xFFE66D, 0xFF7DDC74, 0x4DD2D2, 0x6BA8FF, 0xB58CFF, 0xFF85C8};

    /** Provider color and opacity; null color means "use the group's palette color". */
    private record Style(Integer line, double lineOpacity, Integer fill, double fillOpacity) {
    }

    private static final class Collector {
        final List<ExternalRegion> out = new ArrayList<>();
        final WebMapProfile profile;
        int vertices;

        Collector(WebMapProfile profile) {
            this.profile = profile;
        }

        void add(String id, String rawLabel, String setId, String setLabel, List<double[]> rings, Style style) {
            rings.removeIf(ring -> ring.length < 6);
            int count = rings.stream().mapToInt(ring -> ring.length / 2).sum();
            String group = ProviderSupport.plainText(setLabel);
            if (rings.isEmpty() || out.size() >= MAX_REGIONS || vertices + count > MAX_VERTICES
                    || isWorldBorder(setId + " " + group)) {
                return;
            }
            double minX = Double.POSITIVE_INFINITY;
            double minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxZ = Double.NEGATIVE_INFINITY;
            for (double[] ring : rings) {
                for (int i = 0; i < ring.length; i += 2) {
                    if (!Double.isFinite(ring[i]) || !Double.isFinite(ring[i + 1])) {
                        return;
                    }
                    minX = Math.min(minX, ring[i]);
                    maxX = Math.max(maxX, ring[i]);
                    minZ = Math.min(minZ, ring[i + 1]);
                    maxZ = Math.max(maxZ, ring[i + 1]);
                }
            }
            vertices += count;

            String label = ProviderSupport.plainText(rawLabel);
            int fallback = PALETTE[Math.floorMod(group.hashCode(), PALETTE.length)];
            int lineRgb = style.line() != null ? style.line() : fallback;
            int fillRgb = style.fill() != null ? style.fill() : lineRgb;
            // Keep fills see-through and outlines readable whatever the web map uses.
            double fillAlpha = style.fillOpacity() <= 0 ? 0 : Math.clamp(style.fillOpacity(), 0.12, 0.45);
            double lineAlpha = Math.clamp(style.lineOpacity(), 0.7, 1.0);

            out.add(new ExternalRegion(id, label.isEmpty() ? group : label, group,
                    classify(setId + " " + group), List.copyOf(rings),
                    argb(fillAlpha, fillRgb), argb(lineAlpha, lineRgb),
                    minX, minZ, maxX, maxZ, area(rings), profile.dimensionId(), profile.id()));
        }
    }

    private RegionParser() {
    }

    /** Throws RuntimeException if the body is not this provider's marker document. */
    public static List<ExternalRegion> parse(String body, WebMapProfile profile) {
        Collector collector = new Collector(profile);
        JsonElement root = JsonParser.parseString(body);
        switch (profile.type()) {
            case BLUEMAP -> blueMap(root.getAsJsonObject(), collector);
            case DYNMAP -> dynmap(root.getAsJsonObject(), collector);
            case SQUAREMAP -> squaremap(root.getAsJsonArray(), collector);
        }
        return List.copyOf(collector.out);
    }

    static String classify(String setName) {
        String name = setName.toLowerCase(Locale.ROOT);
        if (name.contains("towny") || name.contains("town") || name.contains("nation")) {
            return "Towny";
        }
        if (name.contains("faction") || name.contains("clan") || name.contains("guild")) {
            return "Factions";
        }
        if (name.contains("worldguard") || name.contains("region")) {
            return "WorldGuard";
        }
        return "Region";
    }

    private static boolean isWorldBorder(String setName) {
        String name = setName.toLowerCase(Locale.ROOT);
        return name.contains("worldborder") || name.contains("world border")
                || name.contains("world_border") || name.contains("chunky");
    }

    private static void blueMap(JsonObject sets, Collector collector) {
        for (Map.Entry<String, JsonElement> set : sets.entrySet()) {
            if (!set.getValue().isJsonObject()) {
                continue;
            }
            JsonObject group = set.getValue().getAsJsonObject();
            String setLabel = ProviderSupport.string(group, "label", set.getKey());
            JsonElement markers = group.get("markers");
            if (markers == null || !markers.isJsonObject()) {
                continue;
            }
            for (Map.Entry<String, JsonElement> entry : markers.getAsJsonObject().entrySet()) {
                try {
                    JsonObject marker = entry.getValue().getAsJsonObject();
                    String type = ProviderSupport.string(marker, "type", "");
                    if (!type.equals("shape") && !type.equals("extrude")) {
                        continue;
                    }
                    List<double[]> rings = new ArrayList<>();
                    addRings(marker.get("shape"), rings);
                    if (marker.has("holes")) {
                        addRings(marker.get("holes"), rings);
                    }
                    JsonObject line = object(marker, "lineColor");
                    JsonObject fill = object(marker, "fillColor");
                    collector.add(set.getKey() + "/" + entry.getKey(),
                            ProviderSupport.string(marker, "label", ""), set.getKey(), setLabel, rings,
                            new Style(rgb(line), alpha(line, 1.0), rgb(fill), alpha(fill, 0.3)));
                } catch (RuntimeException ignored) {
                    // Malformed marker.
                }
            }
        }
    }

    private static void dynmap(JsonObject root, Collector collector) {
        JsonObject sets = root.getAsJsonObject("sets");
        if (sets == null) {
            return;
        }
        for (Map.Entry<String, JsonElement> set : sets.entrySet()) {
            if (!set.getValue().isJsonObject()) {
                continue;
            }
            JsonObject group = set.getValue().getAsJsonObject();
            String setLabel = ProviderSupport.string(group, "label", set.getKey());
            for (String kind : List.of("areas", "circles")) {
                JsonElement entries = group.get(kind);
                if (entries == null || !entries.isJsonObject()) {
                    continue;
                }
                for (Map.Entry<String, JsonElement> entry : entries.getAsJsonObject().entrySet()) {
                    try {
                        JsonObject marker = entry.getValue().getAsJsonObject();
                        List<double[]> rings = new ArrayList<>();
                        if (kind.equals("areas")) {
                            rings.add(dynmapArea(marker.getAsJsonArray("x"), marker.getAsJsonArray("z")));
                        } else {
                            rings.add(ellipse(marker.get("x").getAsDouble(), marker.get("z").getAsDouble(),
                                    marker.get("xr").getAsDouble(), marker.get("zr").getAsDouble()));
                        }
                        collector.add(set.getKey() + "/" + kind + "/" + entry.getKey(),
                                ProviderSupport.string(marker, "label", ""), set.getKey(), setLabel, rings,
                                new Style(hex(marker, "color"), number(marker, "opacity", 0.8),
                                        hex(marker, "fillcolor"), number(marker, "fillopacity", 0.35)));
                    } catch (RuntimeException ignored) {
                        // Malformed marker.
                    }
                }
            }
        }
    }

    /** Dynmap stores a rectangle as two opposite corners. */
    private static double[] dynmapArea(JsonArray x, JsonArray z) {
        int count = Math.min(x.size(), z.size());
        if (count == 2) {
            return rectangle(x.get(0).getAsDouble(), z.get(0).getAsDouble(),
                    x.get(1).getAsDouble(), z.get(1).getAsDouble());
        }
        double[] ring = new double[count * 2];
        for (int i = 0; i < count; i++) {
            ring[i * 2] = x.get(i).getAsDouble();
            ring[i * 2 + 1] = z.get(i).getAsDouble();
        }
        return ring;
    }

    private static void squaremap(JsonArray layers, Collector collector) {
        for (JsonElement layerElement : layers) {
            if (!layerElement.isJsonObject()) {
                continue;
            }
            JsonObject layer = layerElement.getAsJsonObject();
            String layerId = ProviderSupport.string(layer, "id", "layer");
            String setLabel = ProviderSupport.string(layer, "name", layerId);
            JsonElement markers = layer.get("markers");
            if (markers == null || !markers.isJsonArray()) {
                continue;
            }
            int index = 0;
            for (JsonElement element : markers.getAsJsonArray()) {
                String id = layerId + "/" + index++;
                try {
                    squaremapMarker(element.getAsJsonObject(), id, layerId, setLabel, collector);
                } catch (RuntimeException ignored) {
                    // Malformed marker.
                }
            }
        }
    }

    private static void squaremapMarker(JsonObject marker, String id, String layerId, String setLabel,
                                        Collector collector) {
        List<double[]> rings = new ArrayList<>();
        switch (ProviderSupport.string(marker, "type", "")) {
            case "rectangle" -> {
                JsonArray points = marker.getAsJsonArray("points");
                JsonObject a = points.get(0).getAsJsonObject();
                JsonObject b = points.get(1).getAsJsonObject();
                rings.add(rectangle(a.get("x").getAsDouble(), a.get("z").getAsDouble(),
                        b.get("x").getAsDouble(), b.get("z").getAsDouble()));
            }
            case "polygon" -> addRings(marker.get("points"), rings);
            case "circle" -> {
                JsonObject center = marker.getAsJsonObject("center");
                double radius = marker.get("radius").getAsDouble();
                rings.add(ellipse(center.get("x").getAsDouble(), center.get("z").getAsDouble(), radius, radius));
            }
            case "ellipse" -> {
                JsonObject center = marker.getAsJsonObject("center");
                rings.add(ellipse(center.get("x").getAsDouble(), center.get("z").getAsDouble(),
                        marker.get("radiusX").getAsDouble(), marker.get("radiusZ").getAsDouble()));
            }
            default -> {
                return;
            }
        }
        // Squaremap omits values that equal its defaults.
        boolean filled = !marker.has("fill") || marker.get("fill").getAsBoolean();
        String label = ProviderSupport.string(marker, "tooltip", ProviderSupport.string(marker, "popup", ""));
        collector.add(id, label, layerId, setLabel, rings,
                new Style(hex(marker, "color"), number(marker, "opacity", 1.0),
                        hex(marker, "fillColor"), filled ? number(marker, "fillOpacity", 0.2) : 0));
    }

    /** Accepts one ring [{x,z}...] or any nesting of rings (holes, multipolygons). */
    private static void addRings(JsonElement element, List<double[]> out) {
        JsonArray array = element.getAsJsonArray();
        if (array.isEmpty()) {
            return;
        }
        if (!array.get(0).isJsonObject()) {
            array.forEach(child -> addRings(child, out));
            return;
        }
        double[] ring = new double[array.size() * 2];
        for (int i = 0; i < array.size(); i++) {
            JsonObject point = array.get(i).getAsJsonObject();
            ring[i * 2] = point.get("x").getAsDouble();
            ring[i * 2 + 1] = point.get("z").getAsDouble();
        }
        out.add(ring);
    }

    private static double[] rectangle(double x0, double z0, double x1, double z1) {
        return new double[] {x0, z0, x1, z0, x1, z1, x0, z1};
    }

    private static double[] ellipse(double x, double z, double rx, double rz) {
        double[] ring = new double[CIRCLE_SEGMENTS * 2];
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double angle = 2.0 * Math.PI * i / CIRCLE_SEGMENTS;
            ring[i * 2] = x + Math.cos(angle) * rx;
            ring[i * 2 + 1] = z + Math.sin(angle) * rz;
        }
        return ring;
    }

    /** Shoelace area; a ring nested inside an odd number of others is a hole. */
    private static double area(List<double[]> rings) {
        double total = 0;
        for (double[] ring : rings) {
            double sum = 0;
            for (int i = 0; i < ring.length; i += 2) {
                int j = (i + 2) % ring.length;
                sum += ring[i] * ring[j + 1] - ring[j] * ring[i + 1];
            }
            int depth = 0;
            if (rings.size() <= 64) {
                for (double[] other : rings) {
                    if (other != ring && ShapeClipper.inside(List.of(other), ring[0], ring[1])) {
                        depth++;
                    }
                }
            }
            total += (depth % 2 == 0 ? 0.5 : -0.5) * Math.abs(sum);
        }
        return Math.abs(total);
    }

    private static JsonObject object(JsonObject parent, String key) {
        JsonElement value = parent.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    private static Integer rgb(JsonObject color) {
        if (color == null) {
            return null;
        }
        return (color.get("r").getAsInt() & 0xFF) << 16 | (color.get("g").getAsInt() & 0xFF) << 8
                | (color.get("b").getAsInt() & 0xFF);
    }

    private static double alpha(JsonObject color, double fallback) {
        return color == null ? fallback : number(color, "a", fallback);
    }

    private static Integer hex(JsonObject marker, String key) {
        String value = ProviderSupport.string(marker, key, "");
        if (!value.matches("#[0-9a-fA-F]{6}")) {
            return null;
        }
        return Integer.parseInt(value.substring(1), 16);
    }

    private static double number(JsonObject object, String key, double fallback) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsDouble() : fallback;
    }

    private static int argb(double alpha, int rgb) {
        return (int) Math.round(alpha * 255) << 24 | (rgb & 0xFFFFFF);
    }
}