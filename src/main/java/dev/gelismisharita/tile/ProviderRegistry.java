package dev.gelismisharita.tile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;

public final class ProviderRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/provider");

    private ProviderRegistry() {}

    public static TileScheme resolve(String providerSlug) {
        if (providerSlug == null || providerSlug.isBlank()) {
            return TileScheme.DYNMAP_FLAT;
        }
        String s = providerSlug.toLowerCase(Locale.ROOT).trim();
        return switch (s) {
            case "bluemap", "bluemap_2x", "bluemap2", "bluemap_2" -> TileScheme.BLUEMAP_2X;
            case "bluemap_3x", "bluemap3", "bluemap_3" -> TileScheme.BLUEMAP_3X;
            case "dynmap", "dynmap_flat", "dynmap-flat" -> TileScheme.DYNMAP_FLAT;
            case "dynmap_hier", "dynmap_hierarchical", "dynmap-hierarchical" ->
                    TileScheme.DYNMAP_HIERARCHICAL;
            case "squaremap" -> TileScheme.SQUAREMAP;
            default -> {
                LOGGER.warn("Unknown provider slug '{}'; defaulting to DYNMAP_FLAT", s);
                yield TileScheme.DYNMAP_FLAT;
            }
        };
    }

    public static boolean isPngDecodable(TileScheme scheme) {
        return scheme != TileScheme.BLUEMAP_3X;
    }

    public static String describe(TileScheme scheme) {
        return switch (scheme) {
            case BLUEMAP_2X -> "BlueMap low-res PNG layer (LOD 1-3); zoom 0 = most detailed.";
            case BLUEMAP_3X -> "BlueMap high-res PRBM meshes (NOT PNG); rejected.";
            case DYNMAP_FLAT -> "Dynmap top-down HD map, PNG output required.";
            case DYNMAP_HIERARCHICAL -> "Generic zoom/x_z PNG layout; zoom 0 = most detailed.";
            case SQUAREMAP -> "squaremap PNG tiles (zoom.maximum = 3).";
        };
    }

    public static void logRegisteredSummary() {
        LOGGER.info("ProviderRegistry initialized with {} schemes:", TileScheme.values().length);
        for (TileScheme scheme : TileScheme.values()) {
            LOGGER.info("  - {}: {} (pngDecodable={})",
                    scheme.providerId(), describe(scheme), isPngDecodable(scheme));
        }
    }
}
