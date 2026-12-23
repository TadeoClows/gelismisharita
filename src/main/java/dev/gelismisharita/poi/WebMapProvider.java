package dev.gelismisharita.poi;

import dev.gelismisharita.config.WebMapProfile;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

public interface WebMapProvider {
    URI markersUri(WebMapProfile profile);

    /** Builds the live players JSON URI for this provider. */
    URI playersUri(WebMapProfile profile);

    /** Builds the PNG tile URI for the given zoom level (0 = closest) and tile grid coordinates. */
    URI tileUri(WebMapProfile profile, int zoom, int tileX, int tileZ);

    default int maxZoom() {
        return 3;
    }

    default int blocksPerTile(int zoom) {
        return 512 << Math.clamp(zoom, 0, maxZoom());
    }

    /** Throws RuntimeException if the body is not this provider's marker document. */
    List<ExternalPoi> parse(String body, WebMapProfile profile);

    /** Parses territory/claim polygon outlines (Towny, Factions, WorldGuard, etc.). */
    default List<ExternalRegion> parseRegions(String body, WebMapProfile profile) {
        return List.of();
    }

    /** Parses live players currently in the profile's world/map. */
    List<ExternalPlayer> parsePlayers(String body, WebMapProfile profile);

    static WebMapProvider of(WebMapProfile.Type type) {
        return switch (type) {
            case BLUEMAP -> new BlueMapProvider();
            case DYNMAP -> new DynmapProvider();
            case SQUAREMAP -> new SquaremapProvider();
        };
    }

    static String baseOf(WebMapProfile profile) {
        return profile.baseUrl().trim()
                .replaceFirst("[?#].*$", "")
                .replaceFirst("/index\.html$", "")
                .replaceFirst("/+$", "");
    }

    static String segment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
