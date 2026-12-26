package dev.gelismisharita.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every profile change goes through here: mutate, invalidate tiles at once, then save
 * atomically. Client thread only. Methods return false if the change could not be saved
 * (it still applies for this session).
 */
public final class ProfileManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/config");
    private static final int MAX_NAME_LENGTH = 32;

    private final ModConfig config;
    private final Path configDir;
    private final Runnable invalidateTiles;

    public ProfileManager(ModConfig config, Path configDir, Runnable invalidateTiles) {
        this.config = config;
        this.configDir = configDir;
        this.invalidateTiles = invalidateTiles;
    }

    public ModConfig config() {
        return config;
    }

    public List<String> names() {
        return new ArrayList<>(config.profiles.keySet());
    }

    /** Re-selecting the active profile is allowed and acts as "reload". */
    public boolean switchTo(String name) {
        if (!config.profiles.containsKey(name)) return false;
        config.activeProfileName = name;
        return commit();
    }

    /** Returns a translation key describing the problem, or null if the draft can be saved. */
    public String validate(String oldName, String newName, WebMapProfile draft) {
        if (newName == null || newName.isBlank() || newName.strip().length() > MAX_NAME_LENGTH) {
            return "screen.gelismisharita.error.name";
        }
        String name = newName.strip();
        if (!name.equals(oldName) && config.profiles.containsKey(name)) {
            return "screen.gelismisharita.error.duplicate";
        }
        if (!draft.isConfigured()) {
            return "screen.gelismisharita.error.url";
        }
        return null;
    }

    /** Adds (oldName null) or replaces a profile, keeping its position, and selects it. */
    public boolean put(String oldName, String newName, WebMapProfile draft) {
        String name = newName.strip();
        WebMapProfile stored = draft.copy();
        stored.baseUrl = WebMapProfile.normalizeUrl(stored.baseUrl);
        stored.ensureDefaults();

        Map<String, WebMapProfile> next = new LinkedHashMap<>();
        boolean replaced = false;
        for (Map.Entry<String, WebMapProfile> e : config.profiles.entrySet()) {
            if (e.getKey().equals(oldName)) {
                next.put(name, stored);
                replaced = true;
            } else {
                next.put(e.getKey(), e.getValue());
            }
        }
        if (!replaced) next.put(name, stored);
        config.profiles = next;
        config.activeProfileName = name;
        return commit();
    }

    public boolean delete(String name) {
        if (config.profiles.size() <= 1 || config.profiles.remove(name) == null) return false;
        config.ensureDefaults();
        return commit();
    }

    private boolean commit() {
        invalidateTiles.run();
        try {
            ModConfig.save(configDir, config);
            return true;
        } catch (IOException e) {
            LOGGER.error("Could not save profiles", e);
            return false;
        }
    }
}
