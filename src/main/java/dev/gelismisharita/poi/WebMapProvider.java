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

    /** Throws RuntimeException if the body is not this provider's marker document. */
    List<ExternalPoi> parse(String body, WebMapProfile profile);

    /** Parses live players currently in the profile's world/map. */
    List<ExternalPlayer> parsePlayers(String body, WebMapProfile profile);

    static WebMapProvider of(WebMapProfile.Type type) {
        return switch (type) {
            case BLUEMAP -> new BlueMapProvider();
            case DYNMAP -> new DynmapProvider();
            case SQUAREMAP -> new SquaremapProvider();
        };
    }

    /** World or map name the web map uses for this profile's dimension. */
    static String worldName(WebMapProfile profile) {
        return switch (profile.type()) {
            case BLUEMAP -> BlueMapProvider.resolveMapId(profile);
            case DYNMAP -> DynmapProvider.resolveWorld(profile);
            case SQUAREMAP -> SquaremapProvider.resolveWorld(profile);
        };
    }

    static String baseOf(WebMapProfile profile) {
        return profile.baseUrl().trim()
                .replaceFirst("[?#].*$", "")
                .replaceFirst("/index\\.html$", "")
                .replaceFirst("/+$", "");
    }

    static String segment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
