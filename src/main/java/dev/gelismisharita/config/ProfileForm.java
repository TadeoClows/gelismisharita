package dev.gelismisharita.config;

import java.util.UUID;
import java.util.regex.Pattern;

/** Turns raw text input into a valid profile. */
public final class ProfileForm {
    private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private ProfileForm() {
    }

    /**
     * @param id null for a new profile
     * @throws IllegalArgumentException with a message that can be shown to the user
     */
    public static WebMapProfile build(String id, String name, WebMapProfile.Type type, String url,
                                      String server, String dimension, String remoteMapId,
                                      boolean disabled) {
        String displayName = name.strip();
        require(!displayName.isEmpty(), "Name is required");

        String baseUrl = url.strip();
        if (!baseUrl.isEmpty() && !baseUrl.contains("://")) {
            baseUrl = "https://" + baseUrl;
        }

        // World folder names are case-sensitive, so only addresses are normalized.
        String serverKey = server.strip();
        if (!serverKey.startsWith("singleplayer:")) {
            serverKey = ScopeKey.normalizeServerAddress(serverKey);
        }
        require(!serverKey.isEmpty(), "Server is required");

        String dimensionId = dimension.strip();
        if (!dimensionId.contains(":")) {
            dimensionId = "minecraft:" + dimensionId;
        }
        require(DIMENSION.matcher(dimensionId).matches(), "Invalid dimension id");

        WebMapProfile profile = new WebMapProfile(id == null ? UUID.randomUUID().toString() : id,
                displayName, type, baseUrl, serverKey, dimensionId, remoteMapId.strip(), disabled);
        require(profile.isValid(), "URL must be a valid http(s) address");
        return profile;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}

