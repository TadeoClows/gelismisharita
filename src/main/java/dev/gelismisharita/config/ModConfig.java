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
    private static final int SCHEMA_VERSION = 4;

    private int schemaVersion = SCHEMA_VERSION;
    private int regionCacheLimit = 256;
    private int maxChunksPerTick = 6;
    private boolean externalPoiEnabled = true;
    private boolean waypointOverlayEnabled = true;
    private boolean livePlayersEnabled = true;
    private boolean minimapOverlayEnabled = true;
    private boolean tileOverlayEnabled = true;
    private boolean minimapTilesEnabled = true;
    private boolean regionOverlayEnabled = true;
    // Multiplies Xaero's minimap zoom, in case tiles and terrain do not line up.
    private double minimapZoomCorrection = 1.0;
    // Fine-tunes the overlay box to Xaero's frame.
    private double minimapSizeCorrection = 0.91;
    private float tileOpacity = 0.85f;
    private boolean showPlayerMarker = true;
    private boolean followPlayerOnMinimap = false;
    private String playerMarkerLabel = "";
    private List<WebMapProfile> profiles = new ArrayList<>();
    private Map<String, Map<String, String>> activeProfiles = new LinkedHashMap<>();

    private transient Path file;
    private transient boolean readOnly;
    private transient boolean dirty;

    public static ModConfig load(Path file) {
        ModConfig config = null;
        boolean readOnly = false;
        boolean fileExists = Files.exists(file);
        try {
            config = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), ModConfig.class);
            if (config == null) {
                readOnly = !backUp(file);
            }
        } catch (NoSuchFileException ignored) {
        } catch (IOException e) {
            LOGGER.warn("Config unreadable, using defaults without overwriting it: {}", e.getMessage());
            readOnly = true;
        } catch (RuntimeException e) {
            LOGGER.warn("Config is corrupt, backing it up and using defaults: {}", e.getMessage());
            readOnly = !backUp(file);
        }
        if (config == null) {
            config = new ModConfig();
        }
        config.file = file;
        config.readOnly = readOnly || config.schemaVersion > SCHEMA_VERSION;
        config.migrate();
        config.normalize();
        if (!fileExists || config.dirty) {
            config.save();
        }
        return config;
    }

    private void migrate() {
        if (readOnly || schemaVersion >= SCHEMA_VERSION) {
            return;
        }
        if (schemaVersion <= 1) {
            tileOverlayEnabled = true;
            livePlayersEnabled = true;
            if (tileOpacity <= 0.0f || tileOpacity > 1.0f) {
                tileOpacity = 0.85f;
            }
            if (playerMarkerLabel != null) {
                String trimmed = playerMarkerLabel.strip();
                if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                    try {
                        String host = java.net.URI.create(trimmed).getHost();
                        if (host != null && !host.isBlank()) {
                            String serverKey = ScopeKey.normalizeServerAddress(host);
                            WebMapProfile migrated = ProfileForm.build(
                                    null,
                                    "WebMap (" + serverKey + ")",
                                    WebMapProfile.Type.BLUEMAP,
                                    trimmed,
                                    serverKey,
                                    "minecraft:overworld",
                                    "",
                                    false
                            );
                            if (profiles == null) {
                                profiles = new ArrayList<>();
                            }
                            profiles.add(migrated);
                            if (activeProfiles == null) {
                                activeProfiles = new LinkedHashMap<>();
                            }
                            activeProfiles.computeIfAbsent(serverKey, k -> new LinkedHashMap<>())
                                    .putIfAbsent("minecraft:overworld", migrated.id());
                            playerMarkerLabel = "";
                            LOGGER.info("Migrated URL from playerMarkerLabel into WebMap profile for {}", serverKey);
                        }
                    } catch (RuntimeException e) {
                        LOGGER.warn("Skipped migrating URL from playerMarkerLabel: {}", e.getMessage());
                    }
                }
            }
        }
        if (schemaVersion <= 2) {
            waypointOverlayEnabled = true;
        }
        if (schemaVersion <= 3) {
            minimapOverlayEnabled = true;
        }
        schemaVersion = SCHEMA_VERSION;
        dirty = true;
    }

    private static boolean backUp(Path file) {
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"),
                    StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOGGER.warn("Could not back up config: {}", e.getMessage());
            return false;
        }
    }

    public synchronized boolean save() {
        if (readOnly) {
            return false;
        }
        try {
            AtomicFiles.writeString(file, GSON.toJson(this));
            dirty = false;
            return true;
        } catch (IOException e) {
            LOGGER.warn("Could not save config: {}", e.getMessage());
            return false;
        }
    }

    private void normalize() {
        regionCacheLimit = Math.clamp(regionCacheLimit, 16, 1024);
        maxChunksPerTick = Math.clamp(maxChunksPerTick, 1, 32);
        tileOpacity = Math.clamp(tileOpacity, 0.1f, 1.0f);
        if (!Double.isFinite(minimapZoomCorrection) || minimapZoomCorrection <= 0) {
            minimapZoomCorrection = 1.0;
        }
        minimapZoomCorrection = Math.clamp(minimapZoomCorrection, 0.25, 4.0);
        if (!Double.isFinite(minimapSizeCorrection) || minimapSizeCorrection <= 0) {
            minimapSizeCorrection = 0.91;
        }
        minimapSizeCorrection = Math.clamp(minimapSizeCorrection, 0.5, 1.5);
        playerMarkerLabel = playerMarkerLabel == null ? "" : playerMarkerLabel.strip();
        if (playerMarkerLabel.length() > 32) {
            playerMarkerLabel = playerMarkerLabel.substring(0, 32);
        }
        if (profiles == null) {
            profiles = new ArrayList<>();
        }
        profiles.removeIf(Objects::isNull);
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

    public synchronized List<WebMapProfile> allProfiles() {
        return List.copyOf(profiles);
    }

    public synchronized void putProfile(WebMapProfile profile) {
        if (!profile.isValid()) {
            throw new IllegalArgumentException("Invalid web map profile");
        }
        for (int i = 0; i < profiles.size(); i++) {
            if (profile.id().equals(profiles.get(i).id())) {
                profiles.set(i, profile);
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

    public synchronized void setExternalPoiEnabled(boolean enabled) {
        externalPoiEnabled = enabled;
    }

    public boolean waypointOverlayEnabled() {
        return waypointOverlayEnabled;
    }

    public synchronized void setWaypointOverlayEnabled(boolean enabled) {
        waypointOverlayEnabled = enabled;
    }

    public boolean livePlayersEnabled() {
        return livePlayersEnabled;
    }

    public synchronized void setLivePlayersEnabled(boolean enabled) {
        livePlayersEnabled = enabled;
    }

    public boolean minimapOverlayEnabled() {
        return minimapOverlayEnabled;
    }

    public synchronized void setMinimapOverlayEnabled(boolean enabled) {
        minimapOverlayEnabled = enabled;
    }

    public boolean tileOverlayEnabled() {
        return tileOverlayEnabled;
    }

    public synchronized void setTileOverlayEnabled(boolean enabled) {
        tileOverlayEnabled = enabled;
    }

    public boolean minimapTilesEnabled() {
        return minimapTilesEnabled;
    }

    public synchronized void setMinimapTilesEnabled(boolean enabled) {
        minimapTilesEnabled = enabled;
    }

    public boolean regionOverlayEnabled() {
        return regionOverlayEnabled;
    }

    public synchronized void setRegionOverlayEnabled(boolean enabled) {
        regionOverlayEnabled = enabled;
    }

    public double minimapZoomCorrection() {
        return minimapZoomCorrection;
    }

    public synchronized void setMinimapZoomCorrection(double factor) {
        minimapZoomCorrection = Math.clamp(factor, 0.25, 4.0);
    }

    public double minimapSizeCorrection() {
        return minimapSizeCorrection;
    }

    public synchronized void setMinimapSizeCorrection(double factor) {
        minimapSizeCorrection = Math.clamp(factor, 0.5, 1.5);
    }

    public float tileOpacity() {
        return tileOpacity;
    }

    public synchronized void setTileOpacity(float opacity) {
        tileOpacity = Math.clamp(opacity, 0.1f, 1.0f);
    }

    public boolean showPlayerMarker() {
        return showPlayerMarker;
    }

    public String playerMarkerLabel() {
        return playerMarkerLabel;
    }
}
