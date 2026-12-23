package dev.gelismisharita.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.UUID;

/**
 * A saved web map bound to one server and one dimension.
 *
 * @param remoteMapId world/map name used by the web map itself (may differ from dimensionId)
 */
public record WebMapProfile(
        String id,
        String displayName,
        Type type,
        String baseUrl,
        String serverKey,
        String dimensionId,
        String remoteMapId,
        boolean disabled) { // "disabled" so that older config files default to enabled

    public enum Type { BLUEMAP, DYNMAP, SQUAREMAP }

    public static WebMapProfile create(String displayName, Type type, String baseUrl,
                                       ScopeKey scope, String remoteMapId) {
        return new WebMapProfile(UUID.randomUUID().toString(), displayName, type, baseUrl,
                scope.serverKey(), scope.dimensionId(), remoteMapId, false);
    }

    public WebMapProfile withId(String newId) {
        return new WebMapProfile(newId, displayName, type, baseUrl, serverKey, dimensionId,
                remoteMapId, disabled);
    }

    public WebMapProfile withDisabled(boolean value) {
        return new WebMapProfile(id, displayName, type, baseUrl, serverKey, dimensionId,
                remoteMapId, value);
    }

    /** remoteMapId is optional; everything else is required. */
    public boolean isValid() {
        return notBlank(id) && notBlank(displayName) && type != null
                && notBlank(serverKey) && notBlank(dimensionId) && isHttpUrl(baseUrl);
    }

    public boolean belongsTo(ScopeKey scope) {
        return scope.serverKey().equals(serverKey) && scope.dimensionId().equals(dimensionId);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean isHttpUrl(String value) {
        if (!notBlank(value)) {
            return false;
        }
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            return uri.getHost() != null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (URISyntaxException e) {
            return false;
        }
    }
}

