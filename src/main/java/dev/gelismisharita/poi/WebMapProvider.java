package dev.gelismisharita.poi;

import dev.gelismisharita.config.WebMapProfile;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

public interface WebMapProvider {
    URI markersUri(WebMapProfile profile);

    /** Throws RuntimeException if the body is not this provider's marker document. */
    List<ExternalPoi> parse(String body, WebMapProfile profile);

    static WebMapProvider of(WebMapProfile.Type type) {
        return switch (type) {
            case BLUEMAP -> new BlueMapProvider();
            case DYNMAP -> new DynmapProvider();
            case SQUAREMAP -> new SquaremapProvider();
        };
    }

    /** Accepts URLs pasted from the browser, including "#..." fragments and "index.html". */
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
