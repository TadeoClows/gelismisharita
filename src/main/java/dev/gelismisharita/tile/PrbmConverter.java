package dev.gelismisharita.tile;

import dev.gelismisharita.poi.LimitedBody;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

public final class PrbmConverter {

    public enum Kind {
        PNG_READY,
        RASTERIZED,
        UNSUPPORTED_MESH,
        INVALID_HEADER,
        SIZE_EXCEEDED
    }

    public static final class ConversionResult {
        private final Kind kind;
        private final byte[] pngBytes;
        private final String reason;

        private ConversionResult(Kind kind, byte[] pngBytes, String reason) {
            this.kind = kind;
            this.pngBytes = pngBytes;
            this.reason = reason;
        }

        public Kind kind() { return kind; }
        public byte[] pngBytes() { return pngBytes; }
        public String reason() { return reason; }

        public boolean isPngReady() {
            return kind == Kind.PNG_READY && pngBytes != null;
        }

        public boolean isRasterized() {
            return kind == Kind.RASTERIZED && pngBytes != null;
        }

        @Override
        public String toString() {
            return "ConversionResult{" + kind + (reason == null ? "" : ", " + reason) + "}";
        }
    }

    private PrbmConverter() {}

    public static ConversionResult convert(byte[] raw) {
        return convert(raw, LimitedBody.MAX_TILE_BYTES);
    }

    public static ConversionResult convert(byte[] raw, long maxBytes) {
        if (raw == null || raw.length == 0) {
            return invalidHeader("empty payload");
        }
        if (raw.length > maxBytes) {
            return sizeExceeded("compressed payload " + raw.length + " > limit " + maxBytes);
        }

        byte[] data;
        if (isGzip(raw)) {
            try (InputStream gz = new GZIPInputStream(new ByteArrayInputStream(raw))) {
                data = LimitedBody.readLimited(gz, maxBytes);
            } catch (LimitedBody.TooLargeException e) {
                return sizeExceeded("decompressed " + e.getMessage());
            } catch (IOException e) {
                return invalidHeader("gzip decompression failed: " + e.getMessage());
            }
        } else {
            data = raw;
        }

        if (data.length > maxBytes) {
            return sizeExceeded("decompressed payload " + data.length + " > limit " + maxBytes);
        }

        if (looksLikePng(data)) {
            return pngReady(data);
        }
        if (looksLikePrbm(data)) {
            return unsupportedMesh("BlueMap .prbm is a 3D PRWM-style mesh; "
                    + "no 2D PNG rasterizer is available. (Header check is a heuristic "
                    + "match: version 1 and a non-zero attribute count, not a full schema "
                    + "validation.) Use the BlueMap low-res PNG provider (\"bluemap\") or flat PNG "
                    + "tiles.");
        }
        return invalidHeader("unrecognized header (neither PNG nor PRBM v1)");
    }

    public static boolean looksLikePng(byte[] data) {
        return data != null && data.length >= 8
                && (data[0] & 0xFF) == 0x89
                && data[1] == 0x50
                && data[2] == 0x4E
                && data[3] == 0x47
                && data[4] == 0x0D
                && data[5] == 0x0A
                && data[6] == 0x1A
                && data[7] == 0x0A;
    }

    public static boolean looksLikePrbm(byte[] data) {
        if (data == null || data.length < 2) {
            return false;
        }
        // PRWM header: byte 0 = version (1), byte 1 = flags, low 5 bits = attribute count.
        // BlueMap's PRBMWriter emits 0x01 0x07.
        int version = data[0] & 0xFF;
        int attributeCount = data[1] & 0x1F;
        return version == 1 && attributeCount >= 1;
    }

    private static boolean isGzip(byte[] data) {
        return data.length >= 2
                && (data[0] & 0xFF) == 0x1F
                && (data[1] & 0xFF) == 0x8B;
    }

    public static ConversionResult pngReady(byte[] pngBytes) {
        return new ConversionResult(Kind.PNG_READY, pngBytes, null);
    }

    public static ConversionResult unsupportedMesh(String reason) {
        return new ConversionResult(Kind.UNSUPPORTED_MESH, null, reason);
    }

    public static ConversionResult invalidHeader(String reason) {
        return new ConversionResult(Kind.INVALID_HEADER, null, reason);
    }

    public static ConversionResult sizeExceeded(String reason) {
        return new ConversionResult(Kind.SIZE_EXCEEDED, null, reason);
    }
}
