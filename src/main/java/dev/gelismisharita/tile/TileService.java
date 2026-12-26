package dev.gelismisharita.tile;

import dev.gelismisharita.config.AtomicFiles;
import dev.gelismisharita.poi.LimitedBody;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * Public methods must be called on the client (render) thread. Downloads run on a pool
 * and hand their result back through MinecraftClient.execute.
 */
public final class TileService implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/tile");

    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration HTTP_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final long BODY_TIMEOUT_SECONDS = 20L;
    private static final int DOWNLOAD_POOL_SIZE = 4;
    private static final int DOWNLOAD_QUEUE_SIZE = 256;
    private static final int MAX_IN_MEMORY_TILES = 256;
    private static final int MAX_IMAGE_DIMENSION = 4096;
    private static final long TILE_IDLE_EVICT_MILLIS = 2L * 60L * 1000L;
    private static final long CACHE_TTL_MILLIS = 5L * 60L * 1000L;
    private static final long STALE_RETRY_MILLIS = 60_000L;
    private static final long FAILURE_COOLDOWN_MILLIS = 5_000L;
    private static final long MISSING_COOLDOWN_MILLIS = 60_000L;
    private static final long UNSUPPORTED_TTL_MILLIS = 10L * 60L * 1000L;

    private final HttpClient httpClient;
    private final ThreadPoolExecutor downloadPool;
    private final ScheduledExecutorService watchdog;
    private final Path cacheDir;
    private final ConcurrentHashMap<TileId, TileState> tileStates = new ConcurrentHashMap<>();
    private final AtomicBoolean prbmDiagnosticLogged = new AtomicBoolean(false);
    private final AtomicLong textureSequence = new AtomicLong();
    private final ExecutorService probeExecutor;
    private volatile boolean closed;
    private volatile String lastProblem;
    private volatile boolean anyLoaded;
    private final AtomicBoolean problemLogged = new AtomicBoolean(false);
    private Source source;

    public TileService(Path cacheDir) {
        this.cacheDir = cacheDir;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(HTTP_CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.downloadPool = new ThreadPoolExecutor(DOWNLOAD_POOL_SIZE, DOWNLOAD_POOL_SIZE,
                0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(DOWNLOAD_QUEUE_SIZE),
                daemon("gelismisharita-tile-downloader"));
        ScheduledThreadPoolExecutor timer =
                new ScheduledThreadPoolExecutor(1, daemon("gelismisharita-tile-watchdog"));
        timer.setRemoveOnCancelPolicy(true);
        this.watchdog = timer;
        this.probeExecutor = Executors.newSingleThreadExecutor(daemon("gelismisharita-probe"));
    }

    /** Bounded download used by the switcher's test button. Never touches the tile cache. */
    @FunctionalInterface
    public interface Fetcher {
        byte[] fetch(String url) throws IOException;
    }

    /** Runs work off the client thread with this service's HTTP limits. */
    public <T> CompletableFuture<T> probe(Function<Fetcher, T> work) {
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("closed"));
        return CompletableFuture.supplyAsync(
                () -> work.apply(url -> downloadUrl(url, LimitedBody.MAX_TILE_BYTES)), probeExecutor);
    }

    /** Why nothing is showing, or null once any tile from the current source has loaded. */
    public String problem() {
        return anyLoaded ? null : lastProblem;
    }

    public record TileId(String sourceId, int zoom, int x, int z) {}

    /** Everything that changes what a TileId means. */
    private record Source(TileScheme scheme, String sourceId, String baseUrl,
                          String world, String mapId) {}

    public static final class LoadedTile {
        private final NativeImageBackedTexture texture;
        private final Identifier textureId;
        private final int width;
        private final int height;
        private final long freshUntilMillis;
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final AtomicLong lastUsedMillis = new AtomicLong();

        LoadedTile(NativeImageBackedTexture texture, Identifier textureId,
                   int width, int height, long freshUntilMillis) {
            this.texture = texture;
            this.textureId = textureId;
            this.width = width;
            this.height = height;
            this.freshUntilMillis = freshUntilMillis;
            this.lastUsedMillis.set(System.currentTimeMillis());
        }

        public NativeImageBackedTexture texture() {
            return closed.get() ? null : texture;
        }

        public Identifier textureId() { return textureId; }
        public int width() { return width; }
        public int height() { return height; }
        public boolean isClosed() { return closed.get(); }
        public void touch() { lastUsedMillis.set(System.currentTimeMillis()); }
        public long lastUsedMillis() { return lastUsedMillis.get(); }

        public boolean markClosed() {
            return closed.compareAndSet(false, true);
        }
    }

    private static final class TileState {
        final AtomicBoolean loading = new AtomicBoolean(false);
        volatile LoadedTile loaded;
        volatile long lastRequestedMillis;
        volatile long retryAfterMillis;
        volatile long unsupportedUntilMillis;
    }

    private record PreparedTile(byte[] pngBytes, PrbmConverter.ConversionResult conversion,
                                long freshForMillis) {
        boolean isPngReady() {
            return pngBytes != null;
        }
    }

    private static final class HttpStatusException extends IOException {
        private static final long serialVersionUID = 1L;
        final int status;

        HttpStatusException(int status, String url) {
            super("HTTP " + status + " for " + url);
            this.status = status;
        }
    }

    public Optional<LoadedTile> getTile(TileId id) {
        TileState state = tileStates.get(id);
        if (state == null) return Optional.empty();
        LoadedTile loaded = state.loaded;
        if (loaded != null && !loaded.isClosed()) {
            loaded.touch();
            return Optional.of(loaded);
        }
        return Optional.empty();
    }

    /** Requests first, so a source change drops old textures before they can be returned. */
    public Optional<LoadedTile> getOrRequest(TileId id, TileScheme scheme,
                                             String baseUrl, String world, String mapId) {
        requestTile(id, scheme, baseUrl, world, mapId);
        return getTile(id);
    }

    public void requestTile(TileId id, TileScheme scheme,
                            String baseUrl, String world, String mapId) {
        if (closed) return;
        Source wanted = new Source(scheme, id.sourceId(), baseUrl, world, mapId);
        if (!wanted.equals(source)) {
            reset();                 // also clears every cooldown and unsupported mark
            source = wanted;
        }
        TileState state = tileStates.computeIfAbsent(id, k -> new TileState());
        long now = System.currentTimeMillis();
        state.lastRequestedMillis = now;

        LoadedTile existing = state.loaded;
        if (existing != null && !existing.isClosed() && now < existing.freshUntilMillis) return;
        if (now < state.unsupportedUntilMillis || now < state.retryAfterMillis) return;
        if (!state.loading.compareAndSet(false, true)) return;

        Path cacheFile = cachePath(id, wanted);
        try {
            downloadPool.execute(() -> load(id, state, wanted, cacheFile));
        } catch (RejectedExecutionException e) {
            state.loading.set(false);
        }
    }

    public void tick() {
        evictIdleTiles();
        enforceCapacity();
    }

    /** Forget everything in memory (source change, disconnect). Disk cache is kept. */
    public void reset() {
        downloadPool.getQueue().clear();
        List<TileState> states = new ArrayList<>(tileStates.values());
        tileStates.clear();
        states.forEach(this::release);
        source = null;
        lastProblem = null;
        anyLoaded = false;
        problemLogged.set(false);
    }

    private void load(TileId id, TileState state, Source src, Path cacheFile) {
        boolean handedOff = false;
        try {
            PreparedTile prepared = fetchAndCache(id, src, cacheFile);
            if (prepared.isPngReady()) {
                // loading stays true until the texture exists, so we never load twice.
                MinecraftClient.getInstance().execute(() -> upload(id, state, prepared, cacheFile));
                handedOff = true;
            } else {
                state.unsupportedUntilMillis = System.currentTimeMillis() + UNSUPPORTED_TTL_MILLIS;
                report(id, state, "not a usable PNG");
                if (src.scheme() == TileScheme.BLUEMAP_3X) {
                    logPrbmOnce(prepared.conversion());
                } else {
                    LOGGER.warn("Tile {} rejected: {}", id, prepared.conversion().reason());
                }
            }
        } catch (HttpStatusException e) {
            state.retryAfterMillis = System.currentTimeMillis()
                    + (e.status == 404 ? MISSING_COOLDOWN_MILLIS : FAILURE_COOLDOWN_MILLIS);
            report(id, state, "HTTP " + e.status);
            LOGGER.debug("Tile {}: {}", id, e.getMessage());
        } catch (Exception e) {
            state.retryAfterMillis = System.currentTimeMillis() + FAILURE_COOLDOWN_MILLIS;
            report(id, state, e.getClass().getSimpleName());
            LOGGER.debug("Tile fetch failed for {} ({}): {}", id, src.scheme().providerId(), e.toString());
        } finally {
            if (!handedOff) state.loading.set(false);
        }
    }

    private void report(TileId id, TileState state, String problem) {
        if (tileStates.get(id) != state) return;      // from a source we already left
        lastProblem = problem;
        if (problemLogged.compareAndSet(false, true)) {
            LOGGER.warn("First tile problem for this source: {} ({})", problem, id);
        }
    }

    private PreparedTile fetchAndCache(TileId id, Source src, Path cacheFile) throws IOException {
        PreparedTile stale = null;
        if (Files.isRegularFile(cacheFile)) {
            try {
                long age = System.currentTimeMillis() - Files.getLastModifiedTime(cacheFile).toMillis();
                PreparedTile cached = Files.size(cacheFile) <= LimitedBody.MAX_TILE_BYTES
                        ? prepareTile(src.scheme(), Files.readAllBytes(cacheFile),
                                Math.max(0, CACHE_TTL_MILLIS - age))
                        : null;
                if (cached == null || !cached.isPngReady()) {
                    deleteQuietly(cacheFile);
                } else if (age < CACHE_TTL_MILLIS) {
                    return cached;
                } else {
                    stale = new PreparedTile(cached.pngBytes(), cached.conversion(), STALE_RETRY_MILLIS);
                }
            } catch (IOException e) {
                LOGGER.warn("Failed to read cached tile {}: {}", cacheFile, e.toString());
            }
        }

        String url = src.scheme().buildTileUrl(src.baseUrl(), src.world(), src.mapId(),
                id.zoom(), id.x(), id.z());
        byte[] downloaded;
        try {
            downloaded = downloadUrl(url, LimitedBody.MAX_TILE_BYTES);
        } catch (IOException e) {
            if (stale != null) return stale;      // server down: keep showing old data
            throw e;
        }
        PreparedTile prepared = prepareTile(src.scheme(), downloaded, CACHE_TTL_MILLIS);
        if (prepared.isPngReady()) {
            try {
                // pngBytes, not downloaded: only real PNG data may reach the disk cache.
                AtomicFiles.writeBytes(cacheFile, prepared.pngBytes());
            } catch (IOException e) {
                LOGGER.warn("Could not cache tile {}: {}", cacheFile, e.toString());
            }
        } else {
            deleteQuietly(cacheFile);
        }
        return prepared;
    }

    private PreparedTile prepareTile(TileScheme scheme, byte[] data, long freshFor) {
        PrbmConverter.ConversionResult result;
        if (scheme == TileScheme.BLUEMAP_3X) {
            result = PrbmConverter.convert(data);
        } else if (PrbmConverter.looksLikePng(data)) {
            result = PrbmConverter.pngReady(data);
        } else {
            result = PrbmConverter.invalidHeader("Non-PNG payload from " + scheme.providerId());
        }
        if (result.isPngReady() && !hasSaneDimensions(result.pngBytes())) {
            result = PrbmConverter.sizeExceeded("PNG dimensions missing or above " + MAX_IMAGE_DIMENSION);
        }
        return new PreparedTile(result.isPngReady() ? result.pngBytes() : null, result, freshFor);
    }

    /** Reads IHDR so a tiny "PNG bomb" cannot make NativeImage allocate gigabytes. */
    private static boolean hasSaneDimensions(byte[] png) {
        if (png.length < 24) return false;
        ByteBuffer header = ByteBuffer.wrap(png);
        int width = header.getInt(16);
        int height = header.getInt(20);
        return width > 0 && height > 0 && width <= MAX_IMAGE_DIMENSION && height <= MAX_IMAGE_DIMENSION;
    }

    /** Render thread only. */
    private void upload(TileId id, TileState state, PreparedTile prepared, Path cacheFile) {
        try {
            // Evicted, reset or closed while downloading: creating a texture would leak it.
            if (closed || tileStates.get(id) != state) return;
            NativeImage image = NativeImage.read(prepared.pngBytes());
            int width = image.getWidth();
            int height = image.getHeight();
            NativeImageBackedTexture texture;
            try {
                texture = new NativeImageBackedTexture(image);
            } catch (RuntimeException e) {
                image.close();
                throw e;
            }
            // A counter, not id.hashCode(): neighbouring tiles collide on record hashes.
            Identifier texId = Identifier.of("gelismisharita",
                    "tile/" + textureSequence.incrementAndGet());
            MinecraftClient.getInstance().getTextureManager().registerTexture(texId, texture);
            LoadedTile previous = state.loaded;
            state.loaded = new LoadedTile(texture, texId, width, height,
                    System.currentTimeMillis() + prepared.freshForMillis());
            if (previous != null && previous.markClosed()) destroyTexture(previous);
            anyLoaded = true;
        } catch (Exception e) {
            deleteQuietly(cacheFile);
            state.retryAfterMillis = System.currentTimeMillis() + FAILURE_COOLDOWN_MILLIS;
            LOGGER.warn("Failed to create texture for {}: {}", id, e.toString());
        } finally {
            state.loading.set(false);
        }
    }

    private void logPrbmOnce(PrbmConverter.ConversionResult result) {
        if (prbmDiagnosticLogged.compareAndSet(false, true)) {
            LOGGER.warn("BlueMap PRBM handling: kind={} reason={}.", result.kind(), result.reason());
        } else {
            LOGGER.debug("BlueMap PRBM tile skipped: {}", result);
        }
    }

    @SuppressWarnings("try") // the watchdog closes the body early to unblock a stalled read
    private byte[] downloadUrl(String url, long maxBytes) throws IOException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(HTTP_TIMEOUT)
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", "gelismisharita/0.2 (+fabric)")
                .GET()
                .build();
        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while downloading " + url, e);
        }
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                throw new HttpStatusException(response.statusCode(), url);
            }
            // HttpRequest.timeout stops at the headers; this bounds a stalled body.
            AtomicBoolean timedOut = new AtomicBoolean();
            ScheduledFuture<?> guard = watchdog.schedule(() -> {
                timedOut.set(true);
                try {
                    body.close();
                } catch (IOException ignored) {
                    // the reader reports the failure
                }
            }, BODY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            try {
                String encoding = response.headers().firstValue("Content-Encoding").orElse(null);
                byte[] bytes = LimitedBody.readGzipAware(body, encoding, maxBytes);
                if (timedOut.get()) throw new IOException("Body timeout for " + url);
                return bytes;
            } finally {
                guard.cancel(false);
            }
        }
    }

    private Path cachePath(TileId id, Source src) {
        String key = String.join("\n", src.scheme().name(), src.sourceId(), src.baseUrl(),
                src.world(), src.mapId());
        String dir = src.sourceId().replaceAll("[^a-zA-Z0-9_-]", "_") + "-" + shortHash(key);
        return cacheDir.resolve("tiles")
                .resolve(dir)
                .resolve(String.valueOf(id.zoom()))
                .resolve(String.valueOf(id.x()))
                .resolve(id.z() + "." + src.scheme().imageExtension());
    }

    private static String shortHash(String s) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOGGER.warn("Failed to delete stale cache {}: {}", file, e.toString());
        }
    }

    private void release(TileState state) {
        LoadedTile tile = state.loaded;
        if (tile != null && tile.markClosed()) destroyTexture(tile);
    }

    private void destroyTexture(LoadedTile tile) {
        // Runs inline on the client thread, or is queued if a client task is already running.
        MinecraftClient.getInstance().execute(() ->
                MinecraftClient.getInstance().getTextureManager().destroyTexture(tile.textureId()));
    }

    private void evictIdleTiles() {
        long cutoff = System.currentTimeMillis() - TILE_IDLE_EVICT_MILLIS;
        for (Map.Entry<TileId, TileState> entry : tileStates.entrySet()) {
            TileState state = entry.getValue();
            LoadedTile tile = state.loaded;
            boolean idle = state.lastRequestedMillis < cutoff
                    && (tile == null || tile.lastUsedMillis() < cutoff);
            // Includes states that never produced a texture (404s), which used to pile up.
            if (idle && !state.loading.get() && tileStates.remove(entry.getKey(), state)) {
                release(state);
            }
        }
    }

    private void enforceCapacity() {
        int excess = tileStates.size() - MAX_IN_MEMORY_TILES;
        if (excess <= 0) return;
        List<Map.Entry<TileId, TileState>> entries = new ArrayList<>(tileStates.entrySet());
        entries.sort(Comparator.comparingLong(e -> e.getValue().lastRequestedMillis));
        for (Map.Entry<TileId, TileState> entry : entries) {
            if (excess <= 0) break;
            TileState state = entry.getValue();
            if (!state.loading.get() && tileStates.remove(entry.getKey(), state)) {
                release(state);
                excess--;
            }
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        reset();
        downloadPool.shutdownNow();
        probeExecutor.shutdownNow();
        watchdog.shutdownNow();
        httpClient.shutdownNow();
    }

    private static ThreadFactory daemon(String name) {
        return r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        };
    }
}
