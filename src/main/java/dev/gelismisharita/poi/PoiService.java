package dev.gelismisharita.poi;

import com.google.gson.Gson;
import dev.gelismisharita.config.AtomicFiles;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.state.SyncStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/**
 * Fetches and caches POIs and regions. Public methods and all entry state belong to the main thread;
 * parsing and disk access run on a background thread.
 */
public final class PoiService {
    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita");
    private static final Gson GSON = new Gson();
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final long RETRY_AFTER_NANOS = TimeUnit.SECONDS.toNanos(60);

    private record CacheFile(String serverKey, String dimensionId, String profileId,
                             List<ExternalPoi> pois, List<ExternalRegion> regions) {
    }

    /** Both come from the same marker document. */
    private record Markers(List<ExternalPoi> pois, List<ExternalRegion> regions) {
    }

    private static final class Entry {
        List<ExternalPoi> pois = List.of();
        List<ExternalRegion> regions = List.of();
        SyncStatus status = SyncStatus.OFFLINE_CACHED;
        boolean hasData;
        boolean inFlight;
        boolean attempted;
        long lastAttempt;
        CompletableFuture<Void> diskLoad;
    }

    private final Path cacheDir;
    private final Executor mainThread;
    private final Duration timeout;
    private final Map<String, Entry> entries = new HashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "gelismisharita-poi");
        thread.setDaemon(true);
        return thread;
    });
    private final HttpClient http;

    public PoiService(Path cacheDir, Executor mainThread, Duration timeout) {
        this.cacheDir = cacheDir;
        this.mainThread = mainThread;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public List<ExternalPoi> pois(ScopeKey scope, WebMapProfile profile) {
        return entry(scope, profile).pois;
    }

    public List<ExternalRegion> regions(ScopeKey scope, WebMapProfile profile) {
        return entry(scope, profile).regions;
    }

    public SyncStatus status(ScopeKey scope, WebMapProfile profile) {
        return entry(scope, profile).status;
    }

    /** Without force, at most one attempt per minute. Never blocks and never throws. */
    public void refresh(ScopeKey scope, WebMapProfile profile, boolean force) {
        if (!profile.belongsTo(scope)) {
            return;
        }
        Entry entry = entry(scope, profile);
        long now = System.nanoTime();
        if (entry.inFlight || (!force && entry.attempted && now - entry.lastAttempt < RETRY_AFTER_NANOS)) {
            return;
        }
        entry.inFlight = true;
        entry.attempted = true;
        entry.lastAttempt = now;
        entry.status = SyncStatus.REFRESHING;

        Path file = cacheFile(scope, profile);
        CompletableFuture<Markers> result;
        try {
            result = download(WebMapProvider.of(profile.type()), profile);
        } catch (RuntimeException e) {
            result = CompletableFuture.failedFuture(e);
        }
        result.whenComplete((markers, error) -> {
            if (error == null) {
                worker.execute(() -> write(file, scope, profile, markers));
                mainThread.execute(() -> {
                    entry.pois = markers.pois();
                    entry.regions = markers.regions();
                    entry.hasData = true;
                    entry.inFlight = false;
                    entry.status = SyncStatus.SYNCED;
                });
            } else {
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                LOGGER.warn("POI refresh failed for '{}' ({}): {}", profile.displayName(), profile.type(), cause.toString());
                entry.diskLoad.whenComplete((ignored, alsoIgnored) -> mainThread.execute(() -> {
                    entry.inFlight = false;
                    entry.status = entry.hasData ? SyncStatus.OFFLINE_CACHED : SyncStatus.ERROR;
                }));
            }
        });
    }

    private CompletableFuture<Markers> download(WebMapProvider provider, WebMapProfile profile) {
        HttpRequest request = HttpRequest.newBuilder(provider.markersUri(profile))
                .timeout(timeout)
                .header("Accept", "application/json")
                .header("Accept-Encoding", "gzip")
                .header("User-Agent", "gelismisharita")
                .GET()
                .build();
        CompletableFuture<HttpResponse<byte[]>> exchange =
                http.sendAsync(request, LimitedBody.handler(MAX_BYTES));
        return exchange.copy()
                .orTimeout(timeout.toMillis() * 2, TimeUnit.MILLISECONDS)
                .whenComplete((response, error) -> {
                    if (error != null) {
                        exchange.cancel(true);
                    }
                })
                .thenApplyAsync(response -> parse(provider, decode(response), profile), worker);
    }

    /** A region parsing problem must not take the POIs down with it. */
    private static Markers parse(WebMapProvider provider, String body, WebMapProfile profile) {
        List<ExternalPoi> pois = provider.parse(body, profile);
        List<ExternalRegion> regions = List.of();
        try {
            regions = RegionParser.parse(body, profile);
        } catch (RuntimeException e) {
            LOGGER.warn("Region parsing failed for '{}': {}", profile.displayName(), e.toString());
        }
        return new Markers(pois, regions);
    }

    private static String decode(HttpResponse<byte[]> response) {
        if (response.statusCode() != 200) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        byte[] body = response.body();
        if (response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip")) {
            try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
                body = in.readNBytes(MAX_BYTES + 1);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            if (body.length > MAX_BYTES) {
                throw new IllegalStateException("Response too large");
            }
        }
        return new String(body, StandardCharsets.UTF_8);
    }

    private Entry entry(ScopeKey scope, WebMapProfile profile) {
        Path file = cacheFile(scope, profile);
        return entries.computeIfAbsent(file.getFileName().toString(), key -> {
            Entry entry = new Entry();
            entry.diskLoad = CompletableFuture.supplyAsync(() -> read(file, scope, profile), worker)
                    .thenAcceptAsync(cached -> {
                        if (cached != null && !entry.hasData) {
                            entry.pois = cached.pois();
                            entry.regions = cached.regions();
                            entry.hasData = true;
                        }
                    }, mainThread);
            return entry;
        });
    }

    private static Markers read(Path file, ScopeKey scope, WebMapProfile profile) {
        try {
            CacheFile cache = GSON.fromJson(Files.readString(file), CacheFile.class);
            if (cache == null || cache.pois() == null
                    || !scope.serverKey().equals(cache.serverKey())
                    || !scope.dimensionId().equals(cache.dimensionId())
                    || !profile.id().equals(cache.profileId())) {
                return null;
            }
            List<ExternalPoi> pois = cache.pois().stream()
                    .filter(Objects::nonNull)
                    .filter(p -> p.label() != null && p.category() != null)
                    .toList();
            // Caches written by older versions have no regions.
            List<ExternalRegion> regions = cache.regions() == null ? List.of() : cache.regions().stream()
                    .filter(r -> r != null && r.id() != null && r.label() != null && r.rings() != null)
                    .toList();
            return new Markers(pois, regions);
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Ignoring unreadable POI cache {}: {}", file, e.getMessage());
            return null;
        }
    }

    private static void write(Path file, ScopeKey scope, WebMapProfile profile, Markers markers) {
        try {
            AtomicFiles.writeString(file, GSON.toJson(
                    new CacheFile(scope.serverKey(), scope.dimensionId(), profile.id(),
                            markers.pois(), markers.regions())));
        } catch (IOException e) {
            LOGGER.warn("Could not write POI cache: {}", e.getMessage());
        }
    }

    /** The source settings are hashed too, so editing a profile's URL drops its old cache. */
    private Path cacheFile(ScopeKey scope, WebMapProfile profile) {
        String key = String.join("\n", scope.serverKey(), scope.dimensionId(), profile.id(),
                String.valueOf(profile.type()), profile.baseUrl(), String.valueOf(profile.remoteMapId()));
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return cacheDir.resolve(HexFormat.of().formatHex(hash) + ".json");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
