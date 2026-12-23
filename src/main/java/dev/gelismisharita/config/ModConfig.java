package dev.gelismisharita.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class ModConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int SCHEMA_VERSION = 1;

    private int schemaVersion = SCHEMA_VERSION;
    // Budgets for this add-on only; they do not change Xaero's own settings.
    private int regionCacheLimit = 256;
    private int maxChunksPerTick = 6;
    private boolean externalPoiEnabled = true;
    private boolean showPlayerMarker = true;
    private boolean followPlayerOnMinimap = false;
    // Empty means "use the player's username".
    private String playerMarkerLabel = "";
    private List<WebMapProfile> profiles = new ArrayList<>();
    // serverKey -> dimensionId -> profileId. No entry means "Local Archive".
    private Map<String, Map<String, String>> activeProfiles = new LinkedHashMap<>();

    private transient Path file;
    private transient boolean readOnly;

    public static ModConfig load(Path file) {
        ModConfig config = null;
        boolean readOnly = false;
        try {
            config = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), ModConfig.class);
            if (config == null) {
                readOnly = !backUp(file);
            }
        } catch (NoSuchFileException ignored) {
            // First launch.
        } catch (IOException e) {
            LOGGER.warn("Config unreadable, using defaults without overwriting it", e);
            readOnly = true;
        } catch (RuntimeException e) {
            LOGGER.warn("Config is corrupt, backing it up and using defaults", e);
            readOnly = !backUp(file);
        }
        if (config == null) {
            config = new ModConfig();
        }
        config.file = file;
        // Never downgrade a file written by a newer version of the mod.
        config.readOnly = readOnly || config.schemaVersion > SCHEMA_VERSION;
        config.normalize();
        return config;
    }

    private static boolean backUp(Path file) {
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"),
                    StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOGGER.warn("Could not back up config", e);
            return false;
        }
    }

    /** Returns false if nothing was written. Never throws on I/O failure. */
    public synchronized boolean save() {
        if (readOnly) {
            return false;
        }
        try {
            AtomicFiles.writeString(file, GSON.toJson(this));
            return true;
        } catch (IOException e) {
            LOGGER.warn("Could not save config", e);
            return false;
        }
    }

    private void normalize() {
        regionCacheLimit = Math.clamp(regionCacheLimit, 16, 1024);
        maxChunksPerTick = Math.clamp(maxChunksPerTick, 1, 32);
        playerMarkerLabel = playerMarkerLabel == null ? "" : playerMarkerLabel.strip();
        if (playerMarkerLabel.length() > 32) {
            playerMarkerLabel = playerMarkerLabel.substring(0, 32);
        }
        if (profiles == null) {
            profiles = new ArrayList<>();
        }
        // Invalid entries are skipped by the getters, not deleted from disk.
        profiles.removeIf(Objects::isNull);
        // Hand-written entries may lack an id, which editing and removal rely on.
        profiles.replaceAll(p -> p.id() == null || p.id().isBlank()
                ? p.withId(UUID.randomUUID().toString()) : p);
        if (activeProfiles == null) {
            activeProfiles = new LinkedHashMap<>();
        }
        activeProfiles.values().removeIf(Objects::isNull);
    }

    public synchronized List<WebMapProfile> profilesFor(ScopeKey scope) {
        return profiles.stream()
                .filter(p -> !p.disabled() && p.isValid() && p.belongsTo(scope))
                .toList();
    }

    /** Every stored profile, including disabled and invalid ones, for the config screen. */
    public synchronized List<WebMapProfile> allProfiles() {
        return List.copyOf(profiles);
    }

    public synchronized void putProfile(WebMapProfile profile) {
        if (!profile.isValid()) {
            throw new IllegalArgumentException("Invalid web map profile");
        }
        for (int i = 0; i < profiles.size(); i++) {
            if (profile.id().equals(profiles.get(i).id())) {
                profiles.set(i, profile); // Keep the list order when editing.
                return;
            }
        }
        profiles.add(profile);
    }

    public synchronized void setProfileDisabled(String profileId, boolean disabled) {
        profiles.replaceAll(p -> profileId.equals(p.id()) ? p.withDisabled(disabled) : p);
    }

    public boolean followPlayerOnMinimap() {
        return followPlayerOnMinimap;
    }

    public synchronized void setFollowPlayerOnMinimap(boolean follow) {
        followPlayerOnMinimap = follow;
    }

    public synchronized void setShowPlayerMarker(boolean show) {
        showPlayerMarker = show;
    }

    public synchronized void setPlayerMarkerLabel(String label) {
        String value = label == null ? "" : label.strip();
        playerMarkerLabel = value.length() > 32 ? value.substring(0, 32) : value;
    }

    public synchronized void removeProfile(String profileId) {
        profiles.removeIf(p -> profileId.equals(p.id()));
        activeProfiles.values().forEach(m -> m.values().removeIf(profileId::equals));
    }

    public synchronized Optional<WebMapProfile> activeProfile(ScopeKey scope) {
        String id = activeProfiles.getOrDefault(scope.serverKey(), Map.of()).get(scope.dimensionId());
        return profilesFor(scope).stream().filter(p -> p.id().equals(id)).findFirst();
    }

    /** Pass null to return to the Local Archive. */
    public synchronized void setActiveProfile(ScopeKey scope, String profileId) {
        if (profileId == null) {
            Map<String, String> byDimension = activeProfiles.get(scope.serverKey());
            if (byDimension != null) {
                byDimension.remove(scope.dimensionId());
            }
            return;
        }
        if (profilesFor(scope).stream().noneMatch(p -> p.id().equals(profileId))) {
            throw new IllegalArgumentException("Profile does not belong to this scope");
        }
        activeProfiles.computeIfAbsent(scope.serverKey(), k -> new LinkedHashMap<>())
                .put(scope.dimensionId(), profileId);
    }

    public int regionCacheLimit() {
        return regionCacheLimit;
    }

    public int maxChunksPerTick() {
        return maxChunksPerTick;
    }

    public boolean externalPoiEnabled() {
        return externalPoiEnabled;
    }

    public boolean showPlayerMarker() {
        return showPlayerMarker;
    }

    public String playerMarkerLabel() {
        return playerMarkerLabel;
    }

    public synchronized void setExternalPoiEnabled(boolean enabled) {
        externalPoiEnabled = enabled;
    }
}
