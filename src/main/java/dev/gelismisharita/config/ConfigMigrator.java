package dev.gelismisharita.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;

public final class ConfigMigrator {

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/config");
    private static final Gson GSON = new GsonBuilder().create();

    private ConfigMigrator() {}

    public static void migrateOnDisk(Path configDir) {
        Path path = ModConfig.configPath(configDir);

        String content;
        try {
            content = AtomicFiles.readString(path);
        } catch (IOException e) {
            LOGGER.warn("ConfigMigrator could not read {}: {}", path, e.toString());
            return;
        }
        if (content == null || content.isBlank()) {
            return;
        }

        ModConfig cfg;
        try {
            cfg = GSON.fromJson(content, ModConfig.class);
        } catch (RuntimeException e) {
            LOGGER.warn("ConfigMigrator refused malformed JSON at {}: {}", path, e.toString());
            return;
        }
        if (cfg == null) {
            return;
        }

        int before = cfg.configVersion;
        migrate(cfg);

        if (cfg.configVersion != before) {
            try {
                ModConfig.save(configDir, cfg);
                LOGGER.info("Migrated gelismisharita config v{} -> v{}",
                        before, cfg.configVersion);
            } catch (IOException e) {
                LOGGER.error("Failed to persist migrated gelismisharita config", e);
            }
        }
    }

    public static void migrate(ModConfig cfg) {
        if (cfg == null) {
            return;
        }
        if (cfg.configVersion <= 0) {
            migrateV0ToV1(cfg);
        }
        cfg.ensureDefaults();
    }

    private static void migrateV0ToV1(ModConfig cfg) {
        cfg.ensureDefaults();

        WebMapProfile def = cfg.profiles.get(WebMapProfile.DEFAULT_NAME);
        if (def != null) {
            def.resetCalibration();
        }

        if (cfg.activeProfileName == null || cfg.activeProfileName.isBlank()
                || !cfg.profiles.containsKey(cfg.activeProfileName)) {
            cfg.activeProfileName = WebMapProfile.DEFAULT_NAME;
        }

        cfg.configVersion = 1;
    }
}
