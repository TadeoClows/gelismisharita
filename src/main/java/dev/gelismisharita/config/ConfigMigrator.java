package dev.gelismisharita.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Migrates on raw JSON, so keys the current classes do not know are never dropped
 * silently: the original file is copied before anything is rewritten.
 * The alias lists are best-effort; no sample of the v0 format was available.
 */
public final class ConfigMigrator {

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/config");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final List<String> URL_KEYS = List.of("baseUrl", "url", "mapUrl", "webMapUrl",
            "webmapUrl", "tileUrl", "tileBaseUrl", "serverUrl", "sourceUrl");
    private static final List<String> PROVIDER_KEYS = List.of("provider", "providerType",
            "providerId", "tileScheme", "scheme", "mapType", "type");
    private static final List<String> WORLD_KEYS = List.of("world", "worldName");
    private static final List<String> MAP_KEYS = List.of("mapId", "map", "mapName", "mapPrefix");
    private static final List<String> OPACITY_KEYS = List.of("opacity", "overlayOpacity", "mapOpacity");
    private static final List<List<String>> PROFILE_KEYS =
            List.of(URL_KEYS, PROVIDER_KEYS, WORLD_KEYS, MAP_KEYS, OPACITY_KEYS);

    private ConfigMigrator() {}

    public static void migrateOnDisk(Path configDir) {
        Path current = ModConfig.configPath(configDir);
        List<Path> legacy = List.of(configDir.resolve("gelismisharita.json"),
                current.resolveSibling("gelismisharita.json"));
        try {
            if (Files.exists(current)) {
                JsonObject root = read(current);
                if (root == null) return;      // ModConfig.load backs up malformed files
                boolean changed = normalize(root);
                // Covers a blank config written before the legacy file was noticed.
                Path imported = hasUrl(root) ? null : importFrom(legacy, root);
                if (changed || imported != null) {
                    Files.copy(current, current.resolveSibling(
                                    "config.json.pre-migrate-" + System.currentTimeMillis() + ".bak"),
                            StandardCopyOption.REPLACE_EXISTING);
                    write(current, root);
                    if (imported != null) retire(imported);
                }
                return;
            }
            for (Path old : legacy) {
                JsonObject root = Files.exists(old) ? read(old) : null;
                if (root == null) continue;
                normalize(root);
                write(current, root);
                retire(old);
                return;
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Config migration skipped: {}", e.toString());
        }
    }

    /** Rewrites legacy shapes into the current one. Returns true if anything changed. */
    static boolean normalize(JsonObject root) {
        boolean changed = alias(root, "activeProfileName",
                List.of("activeProfile", "currentProfile", "selectedProfile"));
        changed |= alias(root, "minimapOverlayVisible",
                List.of("overlayVisible", "minimapEnabled", "enabled"));
        changed |= alias(root, "profiles", List.of("sources", "servers"));

        if (root.has("profiles") && root.get("profiles").isJsonArray()) {
            JsonArray array = root.getAsJsonArray("profiles");
            JsonObject byName = new JsonObject();
            for (int i = 0; i < array.size(); i++) {
                if (!array.get(i).isJsonObject()) continue;
                JsonObject p = array.get(i).getAsJsonObject();
                String name = string(p, "name");
                if (name == null || byName.has(name)) name = "profile" + (i + 1);
                p.remove("name");
                byName.add(name, p);
            }
            root.add("profiles", byName);
            changed = true;
        }

        // Flat v0 layout: the source sat at the top level.
        if (firstString(root, URL_KEYS) != null && !hasUrl(root)) {
            JsonObject profiles = object(root, "profiles");
            String name = string(root, "activeProfileName");
            if (name == null) name = WebMapProfile.DEFAULT_NAME;
            JsonObject target = object(profiles, name);
            for (List<String> group : PROFILE_KEYS) {
                for (String key : group) {
                    if (root.has(key)) target.add(key, root.remove(key));
                }
            }
            changed = true;
        }

        if (root.has("profiles") && root.get("profiles").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("profiles").entrySet()) {
                if (!e.getValue().isJsonObject()) continue;
                JsonObject p = e.getValue().getAsJsonObject();
                for (List<String> group : PROFILE_KEYS) {
                    changed |= alias(p, group.get(0), group.subList(1, group.size()));
                }
            }
        }

        String mode = string(root, "selfMarkerMode");
        if (mode != null && !mode.equals(mode.toUpperCase(Locale.ROOT))) {
            root.addProperty("selfMarkerMode", mode.toUpperCase(Locale.ROOT));
            changed = true;
        }

        if (version(root) < 1) {
            // v0 calibration used different semantics: reset it on the default profile.
            if (root.has("profiles") && root.get("profiles").isJsonObject()) {
                JsonElement def = root.getAsJsonObject("profiles").get(WebMapProfile.DEFAULT_NAME);
                if (def != null && def.isJsonObject()) {
                    for (String key : List.of("scaleX", "scaleY", "offsetX", "offsetY")) {
                        def.getAsJsonObject().remove(key);
                    }
                }
            }
            root.addProperty("configVersion", ModConfig.CURRENT_VERSION);
            changed = true;
        }
        return changed;
    }

    private static Path importFrom(List<Path> legacy, JsonObject root) throws IOException {
        for (Path old : legacy) {
            JsonObject source = Files.exists(old) ? read(old) : null;
            if (source == null) continue;
            normalize(source);
            if (!hasUrl(source)) continue;
            JsonObject target = object(root, "profiles");
            source.getAsJsonObject("profiles").entrySet()
                    .forEach(e -> target.add(e.getKey(), e.getValue()));
            if (source.has("activeProfileName")) {
                root.add("activeProfileName", source.get("activeProfileName"));
            }
            return old;
        }
        return null;
    }

    private static boolean hasUrl(JsonObject root) {
        if (!root.has("profiles") || !root.get("profiles").isJsonObject()) return false;
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("profiles").entrySet()) {
            if (e.getValue().isJsonObject()
                    && firstString(e.getValue().getAsJsonObject(), URL_KEYS) != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean alias(JsonObject o, String canonical, List<String> aliases) {
        if (!blank(o.get(canonical))) return false;
        for (String a : aliases) {
            if (!blank(o.get(a))) {
                o.add(canonical, o.remove(a));
                return true;
            }
        }
        return false;
    }

    private static boolean blank(JsonElement e) {
        return e == null || e.isJsonNull()
                || (e.isJsonPrimitive() && e.getAsString().isBlank());
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return !blank(e) && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static String firstString(JsonObject o, List<String> keys) {
        for (String k : keys) {
            String v = string(o, k);
            if (v != null) return v;
        }
        return null;
    }

    private static JsonObject object(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonObject()) {
            parent.add(key, new JsonObject());
        }
        return parent.getAsJsonObject(key);
    }

    private static int version(JsonObject root) {
        try {
            return root.has("configVersion") ? root.get("configVersion").getAsInt() : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static JsonObject read(Path path) throws IOException {
        String content = AtomicFiles.readString(path);
        if (content == null || content.isBlank()) return null;
        try {
            JsonElement e = JsonParser.parseString(content);
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            LOGGER.warn("Malformed JSON at {}: {}", path, e.toString());
            return null;
        }
    }

    private static void write(Path path, JsonObject root) throws IOException {
        AtomicFiles.writeString(path, GSON.toJson(root));
        LOGGER.info("Migrated config written to {}", path);
    }

    private static void retire(Path old) throws IOException {
        Files.move(old, old.resolveSibling(old.getFileName() + ".imported"),
                StandardCopyOption.REPLACE_EXISTING);
    }
}
