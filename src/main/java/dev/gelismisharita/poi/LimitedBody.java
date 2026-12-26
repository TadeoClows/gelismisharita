package dev.gelismisharita.poi;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/** Bounded body reader. Lives in "poi" because existing imports expect it there. */
public final class LimitedBody {

    public static final long MAX_TILE_BYTES = 8L * 1024L * 1024L;

    public static final class TooLargeException extends IOException {
        private static final long serialVersionUID = 1L;

        TooLargeException(long limit) {
            super("body exceeds " + limit + " bytes");
        }
    }

    private LimitedBody() {}

    public static byte[] readLimited(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[16 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(chunk)) != -1) {
            total += n;
            if (total > maxBytes) throw new TooLargeException(maxBytes);
            out.write(chunk, 0, n);
        }
        return out.toByteArray();
    }

    /** The limit applies to the decompressed size, which also stops gzip bombs. */
    public static byte[] readGzipAware(InputStream in, String contentEncoding, long maxBytes)
            throws IOException {
        String enc = contentEncoding == null ? "" : contentEncoding.trim().toLowerCase(Locale.ROOT);
        if (enc.isEmpty() || enc.equals("identity")) {
            return readLimited(in, maxBytes);
        }
        if (enc.equals("gzip") || enc.equals("x-gzip")) {
            try (InputStream gz = new GZIPInputStream(in)) {
                return readLimited(gz, maxBytes);
            }
        }
        throw new IOException("Unsupported Content-Encoding: " + enc);
    }
}
