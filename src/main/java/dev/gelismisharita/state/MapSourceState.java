package dev.gelismisharita.state;

import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.poi.ExternalPoi;
import dev.gelismisharita.poi.ExternalRegion;
import dev.gelismisharita.poi.PoiService;
import dev.gelismisharita.xaero.XaeroBridge;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.util.WorldSavePath;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Active map source (Local or a web profile) per server and dimension. */
public final class MapSourceState {
    private final ModConfig config;
    private final PoiService poiService;

    public MapSourceState(ModConfig config, PoiService poiService) {
        this.config = config;
        this.poiService = poiService;
    }

    /** Scope of what the map currently shows, or null outside a world. */
    public ScopeKey currentScope() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            return null;
        }
        String dimension = XaeroBridge.viewedDimension();
        if (dimension == null) {
            dimension = client.world.getRegistryKey().getValue().toString();
        }
        return new ScopeKey(serverKey(client), dimension);
    }

    /** Scope of the player's actual current world/dimension (used by the HUD minimap). */
    public ScopeKey playerScope() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            return null;
        }
        String dimension = client.world.getRegistryKey().getValue().toString();
        return new ScopeKey(serverKey(client), dimension);
    }

    private static String serverKey(MinecraftClient client) {
        if (client.isInSingleplayer() && client.getServer() != null) {
            Path root = client.getServer().getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize();
            return "singleplayer:" + root.getFileName();
        }
        ServerInfo server = client.getCurrentServerEntry();
        if (server == null || server.address == null || server.address.isBlank()) {
            return "unknown";
        }
        String key = ScopeKey.normalizeServerAddress(server.address);
        return key.isBlank() ? "unknown" : key;
    }

    public List<WebMapProfile> profiles(ScopeKey scope) {
        return config.profilesFor(scope);
    }

    /** Empty means Local Archive. */
    public Optional<WebMapProfile> active(ScopeKey scope) {
        return config.activeProfile(scope);
    }

    /** Pass null for Local Archive. Selecting a web profile (again) forces a refresh. */
    public void select(ScopeKey scope, String profileId) {
        // A button can be stale if the profile or dimension changed since it was laid out.
        if (profileId != null && profiles(scope).stream().noneMatch(p -> p.id().equals(profileId))) {
            return;
        }
        config.setActiveProfile(scope, profileId);
        config.save();
        refresh(scope, true);
    }

    public void refresh(ScopeKey scope, boolean force) {
        if (config.externalPoiEnabled() || config.regionsEnabled()) {
            active(scope).ifPresent(p -> poiService.refresh(scope, p, force));
        }
    }

    public boolean poiEnabled() {
        return config.externalPoiEnabled();
    }

    public void togglePoi(ScopeKey scope) {
        config.setExternalPoiEnabled(!config.externalPoiEnabled());
        config.save();
        refresh(scope, false);
    }

    public boolean regionsEnabled() {
        return config.regionsEnabled();
    }

    public void toggleRegions(ScopeKey scope) {
        config.setRegionsEnabled(!config.regionsEnabled());
        config.save();
        refresh(scope, false);
    }

    /** POIs of the active profile; empty in Local Archive or when the overlay is off. */
    public List<ExternalPoi> visiblePois(ScopeKey scope) {
        if (!config.externalPoiEnabled()) {
            return List.of();
        }
        return active(scope).map(p -> poiService.pois(scope, p)).orElse(List.of());
    }

    /** Territory borders of the active profile; empty in Local Archive or when disabled. */
    public List<ExternalRegion> visibleRegions(ScopeKey scope) {
        if (!config.regionsEnabled()) {
            return List.of();
        }
        return active(scope).map(p -> poiService.regions(scope, p)).orElse(List.of());
    }

    public SyncStatus status(ScopeKey scope) {
        return active(scope)
                .map(p -> poiService.status(scope, p))
                .orElse(SyncStatus.SYNCED);
    }
}
