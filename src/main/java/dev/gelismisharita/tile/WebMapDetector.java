package dev.gelismisharita.tile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.gelismisharita.config.WebMapProfile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Identifies the web map behind a URL from the config files its own web page loads, and
 * fetches one tile to prove the settings work. Blocking: run via TileService.probe.
 */
public final class WebMapDetector {

    /** found = usable settings were filled into the profile. */
    public record Result(boolean found, WebMapProfile profile, String message) {}

    public record TileTest(boolean ok, String message) {}

    private WebMapDetector() {}

    public static Result detect(WebMapProfile draft, TileService.Fetcher fetch) {
        WebMapProfile p = draft.copy();
        String base = WebMapProfile.normalizeUrl(p.baseUrl);
        if (!WebMapProfile.isValidUrl(base)) return new Result(false, p, "Invalid URL");
        if (base.contains("{x}")) return new Result(false, p, "Tile template: nothing to detect");

        List<String> bases = new ArrayList<>(List.of(base));
        // Only guess plain http if the user did not say which scheme to use.
        if (!draft.baseUrl.contains("://")) bases.add("http://" + base.substring("https://".length()));

        String lastError = "nothing recognised";
        for (String candidate : bases) {
            p.baseUrl = candidate;
            try {
                for (String path : List.of("/up/configuration", "/standalone/dynmap_config.json")) {
                    JsonObject json = json(fetch, candidate + path);
                    if (json != null && array(json, "worlds") != null) return dynmap(p, json);
                }
                JsonObject square = json(fetch, candidate + "/tiles/settings.json");
                if (square != null) {
                    if (square.has("worldSettings")) {
                        return new Result(false, p, "Pl3xMap found: enter a {x}/{z} tile template");
                    }
                    if (array(square, "worlds") != null) return squaremap(p, square, fetch);
                }
                JsonObject blue = json(fetch, candidate + "/settings.json");
                if (blue != null && array(blue, "maps") != null) return blueMap(p, blue, fetch);
            } catch (IOException | RuntimeException e) {
                lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            }
        }
        p.baseUrl = base;
        return new Result(false, p, "No Dynmap, squaremap or BlueMap config (" + lastError + ")");
    }

    private static Result dynmap(WebMapProfile p, JsonObject config) {
        List<JsonObject> worlds = objects(array(config, "worlds"));
        worlds.sort((a, b) -> Boolean.compare(!matches(p.dimension, string(a, "name")),
                !matches(p.dimension, string(b, "name"))));
        String reason = "Dynmap found, but it has no top-down (iso_S_90) map";
        for (JsonObject world : worlds) {
            String worldName = string(world, "name");
            if (worldName == null || !matches(p.dimension, worldName) || array(world, "maps") == null) {
                continue;
            }
            JsonObject best = null;
            for (JsonObject map : objects(array(world, "maps"))) {
                if (!isTopDownNorthUp(array(map, "worldtomap"))) continue;
                String format = string(map, "image-format");
                if (format != null && !format.equalsIgnoreCase("png")) {
                    reason = "Dynmap top-down map serves " + format + "; set image-format: png";
                    continue;
                }
                if (best == null || "flat".equals(string(map, "prefix"))) best = map;
            }
            if (best != null) {
                double pixelsPerBlock = array(best, "worldtomap").get(0).getAsDouble();
                int tileScale = best.has("tilescale") ? best.get("tilescale").getAsInt() : 0;
                p.provider = "dynmap";
                p.world = worldName;
                p.mapId = string(best, "prefix") != null ? string(best, "prefix") : string(best, "name");
                p.dynmapPixelsPerBlock = (int) Math.max(1, Math.round(pixelsPerBlock / (1 << tileScale)));
                return new Result(true, p, "Dynmap: " + worldName + "/" + p.mapId);
            }
        }
        return new Result(false, p, reason);
    }

    /** worldtomap must send +x to the right and +z down, ignoring height. */
    static boolean isTopDownNorthUp(JsonArray m) {
        if (m == null || m.size() < 6) return false;
        double s = m.get(0).getAsDouble();
        if (!(s > 0)) return false;
        double eps = 0.01 * s;
        return Math.abs(m.get(1).getAsDouble()) < eps && Math.abs(m.get(2).getAsDouble()) < eps
                && Math.abs(m.get(3).getAsDouble()) < eps && Math.abs(m.get(4).getAsDouble()) < eps
                && Math.abs(m.get(5).getAsDouble() + s) < eps;
    }

    private static Result squaremap(WebMapProfile p, JsonObject settings, TileService.Fetcher fetch) {
        for (JsonObject world : objects(array(settings, "worlds"))) {
            String name = string(world, "name");
            String type = string(world, "type");
            if (name == null || !matches(p.dimension, type != null && type.equals("normal") ? "world" : name)) {
                continue;
            }
            p.provider = "squaremap";
            p.world = name;
            try {
                JsonObject ws = json(fetch, p.baseUrl + "/tiles/" + name + "/settings.json");
                if (ws != null && ws.has("zoom")) {
                    int max = ws.getAsJsonObject("zoom").get("max").getAsInt();
                    if (max != 3) {
                        return new Result(false, p, "squaremap zoom.max is " + max + "; only 3 works");
                    }
                }
            } catch (IOException ignored) {
                // optional file; the tile test decides
            }
            return new Result(true, p, "squaremap: " + name);
        }
        return new Result(false, p, "squaremap found, but no world for this dimension");
    }

    private static Result blueMap(WebMapProfile p, JsonObject settings, TileService.Fetcher fetch) {
        String root = string(settings, "mapDataRoot");
        if (root != null && !root.equals("maps")) {
            return new Result(false, p, "BlueMap mapDataRoot '" + root + "' is not supported");
        }
        for (JsonElement element : array(settings, "maps")) {
            String id = element.getAsString();
            if (!matches(p.dimension, id)) continue;
            p.provider = "bluemap";
            p.mapId = id;
            try {
                JsonObject map = json(fetch, p.baseUrl + "/maps/" + id + "/settings.json");
                if (map != null && map.has("lowres")) {
                    JsonObject low = map.getAsJsonObject("lowres");
                    int size = low.getAsJsonArray("tileSize").get(0).getAsInt();
                    int factor = low.get("lodFactor").getAsInt();
                    if (size != 500 || factor != 5) {
                        return new Result(false, p, "BlueMap lowres " + size + "/x" + factor
                                + " is not supported (needs 500/x5)");
                    }
                }
            } catch (IOException ignored) {
                // optional check; the tile test decides
            }
            return new Result(true, p, "BlueMap: " + id);
        }
        return new Result(false, p, "BlueMap found, but no map for this dimension");
    }

    /** World and map names are only a convention, so this is a heuristic. */
    static boolean matches(String dimension, String name) {
        if (name == null) return false;
        if (dimension == null || dimension.isEmpty()) return true;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        boolean nether = n.contains("nether") || n.equals("dim-1");
        boolean end = n.endsWith("_end") || n.equals("end") || n.equals("dim1");
        return switch (dimension) {
            case "minecraft:the_nether" -> nether;
            case "minecraft:the_end" -> end;
            default -> !nether && !end;
        };
    }

    /** Fetches the tile at the player, then at 0,0 (the player may not be on this server). */
    public static TileTest testTile(WebMapProfile profile, double playerX, double playerZ,
                                    TileService.Fetcher fetch) {
        String base = WebMapProfile.normalizeUrl(profile.baseUrl);
        if (!WebMapProfile.isValidUrl(base)) return new TileTest(false, "Invalid URL");
        TileScheme scheme = ProviderRegistry.resolve(profile.provider);
        double blocks = scheme.blocksPerTile(0, profile.dynmapPixelsPerBlock);
        double originZ = scheme.originZ(base, profile.dynmapPixelsPerBlock);
        String failure = "no tile";
        for (double[] at : new double[][] {{playerX, playerZ}, {0, 0}}) {
            String url = scheme.buildTileUrl(base, profile.world, profile.mapId, 0,
                    (int) Math.floor(at[0] / blocks), (int) Math.floor((at[1] - originZ) / blocks));
            try {
                byte[] data = fetch.fetch(url);
                if (PrbmConverter.looksLikePng(data) && data.length >= 24) {
                    ByteBuffer header = ByteBuffer.wrap(data);
                    return new TileTest(true, "Tile OK: " + header.getInt(16) + "x" + header.getInt(20) + " PNG");
                }
                failure = "tile is not a PNG";
            } catch (IOException | RuntimeException e) {
                String m = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                // "HTTP 404 for <url>": the URL is too long for the status line.
                failure = m.startsWith("HTTP ") ? m.split(" for ", 2)[0] : m;
            }
        }
        return new TileTest(false, "Tile failed: " + failure);
    }

    /** Null for a missing file or a non-JSON answer; other I/O failures propagate. */
    private static JsonObject json(TileService.Fetcher fetch, String url) throws IOException {
        byte[] data;
        try {
            data = fetch.fetch(url);
        } catch (IOException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("HTTP ")) return null;
            throw e;
        }
        try {
            JsonElement parsed = JsonParser.parseString(new String(data, StandardCharsets.UTF_8));
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static JsonArray array(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : null;
    }

    private static List<JsonObject> objects(JsonArray array) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : array) {
            if (e.isJsonObject()) out.add(e.getAsJsonObject());
        }
        return out;
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }
}
