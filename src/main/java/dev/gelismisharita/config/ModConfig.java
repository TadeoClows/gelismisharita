package dev.gelismisharita.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** Stored in config/gelismisharita/config.json. There is no GUI yet: edit with the game closed. */
public final class ModConfig {

    public static final int CURRENT_VERSION = 1;

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/config");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // No initializer on purpose: Gson keeps initializers for absent keys, so "= 1"
    // would make a v0 file look current and silently skip its migration.
    public int configVersion;

    public boolean minimapOverlayVisible = true;
    public boolean worldMapGridVisible = true;
    public boolean showPlayers = true;
    public boolean showXaeroWaypoints = false;
    public boolean showTopBar = true;
    public String activeProfileName = WebMapProfile.DEFAULT_NAME;
    public Map<String, WebMapProfile> profiles = new LinkedHashMap<>();
    public MinimapGeometry minimap = new MinimapGeometry();

    /**
     * Where the Xaero minimap is on screen, in GUI pixels. These are not read from
     * Xaero (no verified API for it), so they must be matched by hand.
     */
    public static final class MinimapGeometry {
        public String shape = "SQUARE";      // SQUARE or CIRCLE
        public String corner = "TOP_LEFT";   // TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
        public double size = 130;
        public double marginX = 4;
        public double marginY = 4;
        public double pixelsPerBlock = 1.0;
        /** Used only if Xaero's own "north locked" option cannot be read. */
        public boolean lockNorth = false;
    }

    public static Path configPath(Path configDir) {
        return configDir.resolve("gelismisharita").resolve("config.json");
    }

    public static ModConfig load(Path configDir) {
        Path path = configPath(configDir);
        try {
            String content = AtomicFiles.readString(path);
            if (content != null && !content.isBlank()) {
                ModConfig cfg = GSON.fromJson(content, ModConfig.class);
                if (cfg != null) {
                    cfg.ensureDefaults();
                    return cfg;
                }
            }
        } catch (IOException e) {
            LOGGER.error("Cannot read {}; using defaults and leaving the file untouched", path, e);
            return createDefault();
        } catch (RuntimeException e) {
            Path backup = path.resolveSibling("config.json.corrupt-" + System.currentTimeMillis() + ".bak");
            try {
                Files.move(path, backup, StandardCopyOption.REPLACE_EXISTING);
                LOGGER.error("Malformed config moved to {}", backup, e);
            } catch (IOException moveFailed) {
                LOGGER.error("Malformed config at {} could not be backed up", path, moveFailed);
                return createDefault();
            }
        }
        ModConfig cfg = createDefault();
        try {
            save(configDir, cfg);
        } catch (IOException e) {
            LOGGER.warn("Could not write default config: {}", e.toString());
        }
        return cfg;
    }

    public static ModConfig createDefault() {
        ModConfig cfg = new ModConfig();
        cfg.configVersion = CURRENT_VERSION;
        cfg.ensureDefaults();
        return cfg;
    }

    public static void save(Path configDir, ModConfig cfg) throws IOException {
        AtomicFiles.writeString(configPath(configDir), GSON.toJson(cfg));
    }

    /** Fills missing values. Never touches configVersion (that is ConfigMigrator's job). */
    public void ensureDefaults() {
        if (profiles == null) profiles = new LinkedHashMap<>();
        profiles.values().removeIf(p -> p == null);
        profiles.computeIfAbsent(WebMapProfile.DEFAULT_NAME, k -> new WebMapProfile());
        profiles.values().forEach(WebMapProfile::ensureDefaults);
        if (activeProfileName == null || !profiles.containsKey(activeProfileName)) {
            activeProfileName = WebMapProfile.DEFAULT_NAME;
        }
        if (minimap == null) minimap = new MinimapGeometry();
    }

    public WebMapProfile activeProfile() {
        WebMapProfile p = profiles.get(activeProfileName);
        return p != null ? p : profiles.get(WebMapProfile.DEFAULT_NAME);
    }
}
