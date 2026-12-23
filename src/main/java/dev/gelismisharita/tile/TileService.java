package dev.gelismisharita.tile;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.poi.WebMapProvider;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.texture.TextureManager;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import java.util.stream.Stream;

/**
 * Asynchronously fetches, disk-caches, decodes and GPU-uploads WebMap PNG tiles.
 * All public methods and texture map accesses run on the Minecraft render thread.
 */
public final class TileService implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita");
    private static final int MAX_TILE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_IN_FLIGHT = 6;
    private static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(30);
    private static final long LOG_COOLDOWN_NANOS = TimeUnit.SECONDS.toNanos(15);
    private static final long DISK_CACHE_TTL_MILLIS = TimeUnit.HOURS.toMillis(6);
    private static final long MAX_DISK_AGE_MILLIS = TimeUnit.DAYS.toMillis(7);
    private static final long MAX_DISK_CACHE_BYTES = 128L * 1024 * 1024;

    public record TileTexture(Identifier id, int width, int height) {
    }

    private record CachedFile(Path path, long lastModified, long size) {
    }

    private final Path cacheDir;
    private final Executor mainThread;
    private final Duration timeout;
    private final IntSupplier maxTextures;
    private final Map<String, TileTexture> loaded = new LinkedHashMap<>(256, 0.75f, true);
    private final Set<String> inFlight = new HashSet<>();
    private final Map<String, Long> retryAfter = new LinkedHashMap<>();
    private final AtomicInteger seq = new AtomicInteger();
    private final AtomicInteger writesSincePrune = new AtomicInteger();
    private final ExecutorService worker = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "gelismisharita-tiles");
        thread.setDaemon(true);
        return thread;
    });
    private final HttpClient http;
    private volatile boolean closed;
    private long lastErrorLog;

    public TileService(Path cacheDir, Executor mainThread, Duration timeout, IntSupplier maxTextures) {
        this.cacheDir = cacheDir;
        this.mainThread = mainThread;
        this.timeout = timeout;
        this.maxTextures = maxTextures;
        this.http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.worker.execute(this::pruneDiskCache);
    }

    /**
     * Returns the ready GPU texture for the requested tile, or null while downloading/decoding.
     * Never blocks the render thread.
     */
    public TileTexture texture(WebMapProfile profile, int zoom, int tileX, int tileZ) {
        if (closed) {
            return null;
        }
        String key = tileKey(profile, zoom, tileX, tileZ);
        TileTexture existing = loaded.get(key);
        if (existing != null) {
            return existing;
        }
        if (inFlight.contains(key) || inFlight.size() >= MAX_IN_FLIGHT) {
            return null;
        }
        long now = System.nanoTime();
        Long backoff = retryAfter.get(key);
        if (backoff != null && now < backoff) {
            return null;
        }
        retryAfter.remove(key);
        inFlight.add(key);

        URI uri;
        try {
            uri = WebMapProvider.of(profile.type()).tileUri(profile, zoom, tileX, tileZ);
        } catch (RuntimeException e) {
            inFlight.remove(key);
            retryAfter.put(key, now + RETRY_NANOS);
            logThrottled("Invalid tile URI for profile '{}': {}", profile.displayName(), e.getMessage());
            return null;
        }

        Path diskFile = diskPath(key);
        worker.execute(() -> fetchAndDecode(key, uri, diskFile, profile.displayName()));
        return null;
    }

    private void fetchAndDecode(String key, URI uri, Path diskFile, String profileName) {
        if (closed) {
            return;
        }
        try {
            byte[] png = readDiskCache(diskFile, false);
            if (png == null) {
                try {
                    png = downloadPng(uri);
                    if (png != null) {
                        writeDiskCache(diskFile, png);
                        if (writesSincePrune.incrementAndGet() >= 100) {
                            writesSincePrune.set(0);
                            pruneDiskCache();
                        }
                    }
                } catch (Exception downloadError) {
                    png = readDiskCache(diskFile, true);
                    if (png == null) {
                        throw downloadError;
                    }
                }
            }
            if (png == null || png.length == 0) {
                completeFailure(key);
                return;
            }
            NativeImage image = NativeImage.read(new ByteArrayInputStream(png));
            if (closed) {
                image.close();
                return;
            }
            mainThread.execute(() -> {
                inFlight.remove(key);
                if (closed) {
                    image.close();
                    return;
                }
                try {
                    Identifier id = Identifier.of("gelismisharita", "tile/" + seq.incrementAndGet());
                    NativeImageBackedTexture texture = new NativeImageBackedTexture(image);
                    MinecraftClient.getInstance().getTextureManager().registerTexture(id, texture);
                    loaded.put(key, new TileTexture(id, image.getWidth(), image.getHeight()));
                    evictIfNeeded();
                } catch (RuntimeException e) {
                    image.close();
                    retryAfter.put(key, System.nanoTime() + RETRY_NANOS);
                    logThrottled("Failed to upload tile texture for '{}': {}", profileName, e.toString());
                }
            });
        } catch (Exception e) {
            completeFailure(key);
            logThrottled("Tile fetch failed for '{}' ({}): {}", profileName, uri, e.toString());
        }
    }

    private byte[] downloadPng(URI uri) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Accept", "image/png,image/*;q=0.8")
                .header("User-Agent", "gelismisharita")
                .GET()
                .build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            if (response.statusCode() == 404 || response.statusCode() == 204) {
                return null;
            }
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            byte[] data = in.readNBytes(MAX_TILE_BYTES + 1);
            if (data.length > MAX_TILE_BYTES) {
                throw new IOException("Tile image exceeds " + MAX_TILE_BYTES + " bytes");
            }
            return data;
        }
    }

    private static byte[] readDiskCache(Path file, boolean allowExpired) {
        try {
            if (!Files.isRegularFile(file)) {
                return null;
            }
            if (!allowExpired) {
                long ageMillis = System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis();
                if (ageMillis > DISK_CACHE_TTL_MILLIS) {
                    return null;
                }
            }
            return Files.readAllBytes(file);
        } catch (IOException ignored) {
            return null;
        }
    }

    private static void writeDiskCache(Path file, byte[] bytes) {
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
            try {
                Files.write(tmp, bytes);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException ignored) {
        }
    }

    private void pruneDiskCache() {
        if (closed || !Files.isDirectory(cacheDir)) {
            return;
        }
        long now = System.currentTimeMillis();
        List<CachedFile> remaining = new ArrayList<>();
        long totalBytes = 0L;

        try (Stream<Path> stream = Files.walk(cacheDir)) {
            for (Path path : (Iterable<Path>) stream::iterator) {
                if (closed) {
                    return;
                }
                if (!Files.isRegularFile(path) || !path.getFileName().toString().endsWith(".png")) {
                    continue;
                }
                try {
                    BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
                    long modified = attrs.lastModifiedTime().toMillis();
                    long size = attrs.size();
                    if (now - modified > MAX_DISK_AGE_MILLIS) {
                        Files.deleteIfExists(path);
                    } else {
                        remaining.add(new CachedFile(path, modified, size));
                        totalBytes += size;
                    }
                } catch (IOException ignored) {
                }
            }
        } catch (IOException ignored) {
            return;
        }

        if (totalBytes <= MAX_DISK_CACHE_BYTES) {
            return;
        }
        remaining.sort(Comparator.comparingLong(CachedFile::lastModified));
        for (CachedFile file : remaining) {
            if (closed || totalBytes <= MAX_DISK_CACHE_BYTES) {
                break;
            }
            try {
                if (Files.deleteIfExists(file.path())) {
                    totalBytes -= file.size();
                }
            } catch (IOException ignored) {
            }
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
        int limit = Math.clamp(maxTextures.getAsInt(), 64, 512);
        Iterator<Map.Entry<String, TileTexture>> it = loaded.entrySet().iterator();
        while (loaded.size() > limit && it.hasNext()) {
            TileTexture oldest = it.next().getValue();
            it.remove();
            MinecraftClient.getInstance().getTextureManager().destroyTexture(oldest.id());
        }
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
            List<TileTexture> toDestroy = new ArrayList<>(loaded.values());
            loaded.clear();
            inFlight.clear();
            retryAfter.clear();
            for (TileTexture tile : toDestroy) {
                textures.destroyTexture(tile.id());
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

    private static String tileKey(WebMapProfile profile, int zoom, int tileX, int tileZ) {
        return String.join("|",
                profile.id(),
                String.valueOf(profile.type()),
                WebMapProvider.baseOf(profile),
                profile.dimensionId(),
                String.valueOf(profile.remoteMapId()),
                String.valueOf(zoom),
                String.valueOf(tileX),
                String.valueOf(tileZ));
    }

    private Path diskPath(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            String hex = HexFormat.of().formatHex(hash);
            return cacheDir.resolve(hex.substring(0, 2)).resolve(hex + ".png");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
