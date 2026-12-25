package dev.gelismisharita.tile;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.poi.LimitedBody;
import dev.gelismisharita.poi.WebMapProvider;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.texture.TextureManager;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

/**
 * Asynchronously fetches, disk-caches, decodes and GPU-uploads WebMap tiles.
 * All public methods and map accesses run on the Minecraft render thread.
 */
public final class TileService implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita");
    private static final int MAX_TILE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_CONFIG_BYTES = 2 * 1024 * 1024;
    private static final int MAX_IN_FLIGHT = 6;
    private static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(30);
    private static final long LOG_COOLDOWN_NANOS = TimeUnit.SECONDS.toNanos(15);
    /** Web maps are re-rendered while people play, so cached tiles expire. */
    private static final Duration TILE_TTL = Duration.ofMinutes(5);

    public record TileTexture(Identifier id, int width, int height) {
    }

    private record Loaded(TileTexture texture, long loadedAt) {
    }

    private final Path cacheDir;
    private final Executor mainThread;
    private final Duration timeout;
    private final IntSupplier maxTextures;
    private final Map<String, Loaded> loaded = new LinkedHashMap<>(256, 0.75f, true);
    private final Set<String> inFlight = new HashSet<>();
    private final Map<String, Long> retryAfter = new HashMap<>();
    private final Map<String, TileScheme> schemes = new HashMap<>();
    private final Set<String> schemesLoading = new HashSet<>();
    private final AtomicInteger seq = new AtomicInteger();
    private final ExecutorService worker = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "gelismisharita-tiles");
        thread.setDaemon(true);
        return thread;
    });
    private final HttpClient http;
    private volatile boolean closed;
    private volatile boolean notFoundLogged;
    private volatile long lastErrorLog = System.nanoTime() - LOG_COOLDOWN_NANOS;

    public TileService(Path cacheDir, Executor mainThread, Duration timeout, IntSupplier maxTextures) {
        this.cacheDir = cacheDir;
        this.mainThread = mainThread;
        this.timeout = timeout;
        this.maxTextures = maxTextures;
        this.http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /** The tile grid of a profile, or null while it is still being discovered (Dynmap only). */
    public TileScheme scheme(WebMapProfile profile) {
        if (closed) {
            return null;
        }
        String key = profile.type() + "|" + WebMapProvider.baseOf(profile) + "|" + WebMapProvider.worldName(profile);
        TileScheme known = schemes.get(key);
        if (known != null) {
            return known;
        }
        switch (profile.type()) {
            case BLUEMAP -> schemes.put(key, TileScheme.blueMap(profile));
            case SQUAREMAP -> schemes.put(key, TileScheme.squaremap(profile));
            case DYNMAP -> loadDynmapScheme(key, profile);
        }
        return schemes.get(key);
    }

    /** The GPU texture for a tile URI, or null while it downloads. Never blocks. */
    public TileTexture texture(URI uri) {
        if (closed) {
            return null;
        }
        String key = uri.toString();
        Loaded existing = loaded.get(key);
        long now = System.nanoTime();
        boolean fresh = existing != null && now - existing.loadedAt() < TILE_TTL.toNanos();
        if (!fresh && !inFlight.contains(key) && inFlight.size() < MAX_IN_FLIGHT) {
            Long backoff = retryAfter.get(key);
            if (backoff == null || now - backoff >= 0) {
                retryAfter.remove(key);
                inFlight.add(key);
                worker.execute(() -> fetchAndDecode(key, uri));
            }
        }
        // An expired tile stays on screen until its replacement arrives.
        return existing == null ? null : existing.texture();
    }

    private void loadDynmapScheme(String key, WebMapProfile profile) {
        Long backoff = retryAfter.get(key);
        if (schemesLoading.contains(key) || (backoff != null && System.nanoTime() - backoff < 0)) {
            return;
        }
        schemesLoading.add(key);
        worker.execute(() -> {
            TileScheme scheme = null;
            try {
                String base = WebMapProvider.baseOf(profile);
                byte[] config;
                try {
                    config = download(URI.create(base + "/up/configuration"), MAX_CONFIG_BYTES);
                } catch (IOException e) {
                    config = null;
                }
                if (config == null) {
                    // Servers with an external web server publish the file instead.
                    config = download(URI.create(base + "/standalone/dynmap_config.json"), MAX_CONFIG_BYTES);
                }
                if (config == null) {
                    throw new IOException("Dynmap configuration not found");
                }
                scheme = TileScheme.dynmap(profile, DynmapMapConfig.parse(
                        new String(config, StandardCharsets.UTF_8), WebMapProvider.worldName(profile)));
            } catch (Exception e) {
                logThrottled("Dynmap tile setup failed for '{}': {}", profile.displayName(), e.toString());
            }
            TileScheme result = scheme;
            mainThread.execute(() -> {
                schemesLoading.remove(key);
                if (result != null) {
                    schemes.put(key, result);
                } else {
                    retryAfter.put(key, System.nanoTime() + RETRY_NANOS);
                }
            });
        });
    }

    private void fetchAndDecode(String key, URI uri) {
        if (closed) {
            return;
        }
        try {
            Path diskFile = diskPath(key);
            byte[] bytes = readDiskCache(diskFile, TILE_TTL);
            boolean downloaded = false;
            if (bytes == null) {
                try {
                    bytes = download(uri, MAX_TILE_BYTES);
                    downloaded = bytes != null;
                } catch (IOException e) {
                    // Offline: an old tile is better than none.
                    bytes = readDiskCache(diskFile, null);
                    if (bytes == null) {
                        throw e;
                    }
                }
            }
            if (bytes == null) {
                completeFailure(key);
                // Normal for unexplored areas, so it is reported only once.
                if (!notFoundLogged) {
                    notFoundLogged = true;
                    LOGGER.warn("Tile not found (404), check the map id if no tiles appear: {}", uri);
                }
                return;
            }
            NativeImage image = NativeImage.read(new ByteArrayInputStream(toPng(bytes)));
            if (downloaded) {
                writeDiskCache(diskFile, bytes); // Only bytes that decoded are cached.
            }
            mainThread.execute(() -> upload(key, image));
        } catch (Exception e) {
            completeFailure(key);
            logThrottled("Tile fetch failed ({}): {}", uri, e.toString());
        }
    }

    private void upload(String key, NativeImage image) {
        inFlight.remove(key);
        if (closed) {
            image.close();
            return;
        }
        try {
            Identifier id = Identifier.of("gelismisharita", "tile/" + seq.incrementAndGet());
            MinecraftClient.getInstance().getTextureManager()
                    .registerTexture(id, new NativeImageBackedTexture(image));
            Loaded previous = loaded.put(key,
                    new Loaded(new TileTexture(id, image.getWidth(), image.getHeight()), System.nanoTime()));
            if (previous != null) {
                destroy(previous.texture());
            }
            evictIfNeeded();
        } catch (RuntimeException e) {
            image.close();
            retryAfter.put(key, System.nanoTime() + RETRY_NANOS);
            logThrottled("Failed to upload tile texture: {}", e.toString());
        }
    }

    /** NativeImage only reads PNG, and Dynmap often serves JPEG. */
    private static byte[] toPng(byte[] bytes) throws IOException {
        if (bytes.length > 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P') {
            return bytes;
        }
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        if (image == null || (long) image.getWidth() * image.getHeight() > 4_000_000L) {
            throw new IOException("Unsupported tile image (set Dynmap image-format to png or jpg)");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** Null for 404 or 204. */
    private byte[] download(URI uri, int limit) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("User-Agent", "gelismisharita")
                .header("Accept-Encoding", "gzip")
                .GET()
                .build();
        CompletableFuture<HttpResponse<byte[]>> exchange = http.sendAsync(request, LimitedBody.handler(limit));
        try {
            HttpResponse<byte[]> response = exchange.get(timeout.toMillis() * 2, TimeUnit.MILLISECONDS);
            if (response.statusCode() == 404 || response.statusCode() == 204) {
                return null;
            }
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            byte[] body = response.body();
            if (response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip")) {
                try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
                    body = in.readNBytes(limit + 1);
                }
                if (body.length > limit) {
                    throw new IOException("Response too large after gzip decode");
                }
            }
            return body;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            exchange.cancel(true);
            throw new IOException(String.valueOf(e.getCause() != null ? e.getCause() : e), e);
        }
    }

    /** Null when missing, unreadable or older than {@code maxAge}; a null age accepts any. */
    private static byte[] readDiskCache(Path file, Duration maxAge) {
        try {
            if (Files.isRegularFile(file) && (maxAge == null || System.currentTimeMillis()
                    - Files.getLastModifiedTime(file).toMillis() < maxAge.toMillis())) {
                return Files.readAllBytes(file);
            }
        } catch (IOException ignored) {
            // Re-fetch from network.
        }
        return null;
    }

    private static void writeDiskCache(Path file, byte[] bytes) {
        try {
            Path parent = file.getParent();
            Files.createDirectories(parent);
            Path tmp = Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
            try {
                Files.write(tmp, bytes);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException ignored) {
            // Disk cache is best-effort.
        }
    }

    private void completeFailure(String key) {
        mainThread.execute(() -> {
            inFlight.remove(key);
            if (!closed) {
                retryAfter.put(key, System.nanoTime() + RETRY_NANOS);
            }
        });
    }

    private void evictIfNeeded() {
        int limit = Math.clamp(maxTextures.getAsInt(), 128, 512);
        Iterator<Map.Entry<String, Loaded>> it = loaded.entrySet().iterator();
        while (loaded.size() > limit && it.hasNext()) {
            TileTexture oldest = it.next().getValue().texture();
            it.remove();
            destroy(oldest);
        }
    }

    private static void destroy(TileTexture tile) {
        MinecraftClient.getInstance().getTextureManager().destroyTexture(tile.id());
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        worker.shutdownNow();
        Runnable destroyAll = () -> {
            TextureManager textures = MinecraftClient.getInstance().getTextureManager();
            List<Loaded> toDestroy = new ArrayList<>(loaded.values());
            loaded.clear();
            inFlight.clear();
            retryAfter.clear();
            for (Loaded tile : toDestroy) {
                textures.destroyTexture(tile.texture().id());
            }
        };
        if (RenderSystem.isOnRenderThread()) {
            destroyAll.run();
        } else {
            mainThread.execute(destroyAll);
        }
    }

    private void logThrottled(String pattern, Object... args) {
        long now = System.nanoTime();
        if (now - lastErrorLog >= LOG_COOLDOWN_NANOS) {
            lastErrorLog = now;
            LOGGER.warn(pattern, args);
        }
    }

    private Path diskPath(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            String hex = HexFormat.of().formatHex(hash);
            return cacheDir.resolve(hex.substring(0, 2)).resolve(hex + ".img");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}