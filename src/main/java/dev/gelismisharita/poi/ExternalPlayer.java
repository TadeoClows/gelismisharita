package dev.gelismisharita.poi;

/** Live player fetched from a WebMap endpoint. */
public record ExternalPlayer(
        String uuid,
        String name,
        double x,
        double y,
        double z,
        float yaw) {
}

