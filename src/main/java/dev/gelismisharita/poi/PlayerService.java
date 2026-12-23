package dev.gelismisharita.poi;

import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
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
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/**
 * Polls live player positions every 3 seconds while the world map is open,
 * automatically backing off to 6 seconds on HTTP 429 or transient errors.
 */
public final class PlayerService implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita");
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long NORMAL_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(3);
    private static final long BACKOFF_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(6);
    private static final long LOG_COOLDOWN_NANOS = TimeUnit.SECONDS.toNanos(30);

    private static final class Entry {
        List<ExternalPlayer> players = List.of();
        boolean inFlight;
        long nextAllowedAttempt;
    }

    private final Executor mainThread;
    private final Duration timeout;
    private final Map<String, Entry> entries = new HashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "gelismisharita-players");
        thread.setDaemon(true);
        return thread;
    });
    private final HttpClient http;
    private volatile boolean closed;
    private long lastErrorLog;

    public PlayerService(Executor mainThread, Duration timeout) {
        this.mainThread = mainThread;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public List<ExternalPlayer> players(ScopeKey scope, WebMapProfile profile) {
        if (closed || scope == null || profile == null) {
            return List.of();
        }
        return entry(scope, profile).players;
    }

    public void poll(ScopeKey scope, WebMapProfile profile) {
        if (closed || scope == null || profile == null || !profile.belongsTo(scope)) {
            return;
        }
        Entry entry = entry(scope, profile);
        long now = System.nanoTime();
        if (entry.inFlight || now < entry.nextAllowedAttempt) {
            return;
        }
        entry.inFlight = true;

        CompletableFuture<List<ExternalPlayer>> result;
        try {
            result = download(WebMapProvider.of(profile.type()), profile);
        } catch (RuntimeException e) {
            result = CompletableFuture.failedFuture(e);
        }

        result.whenComplete((list, error) -> mainThread.execute(() -> {
            entry.inFlight = false;
            long doneAt = System.nanoTime();
            if (error == null) {
                entry.players = list;
                entry.nextAllowedAttempt = doneAt + NORMAL_INTERVAL_NANOS;
            } else {
                entry.nextAllowedAttempt = doneAt + BACKOFF_INTERVAL_NANOS;
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                logThrottled("Live players fetch failed for '{}' ({}): {}",
                        profile.displayName(), profile.type(), cause.toString());
            }
        }));
    }

    private CompletableFuture<List<ExternalPlayer>> download(WebMapProvider provider, WebMapProfile profile) {
        HttpRequest request = HttpRequest.newBuilder(provider.playersUri(profile))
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
                .thenApplyAsync(response -> provider.parsePlayers(decode(response), profile), worker);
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
        String key = scope.serverKey() + "|" + scope.dimensionId() + "|" + profile.id() + "|" + profile.baseUrl();
        return entries.computeIfAbsent(key, k -> new Entry());
    }

    private void logThrottled(String pattern, Object... args) {
        long now = System.nanoTime();
        if (now - lastErrorLog >= LOG_COOLDOWN_NANOS) {
            lastErrorLog = now;
            LOGGER.warn(pattern, args);
        }
    }

    @Override
    public void close() {
        closed = true;
        worker.shutdownNow();
    }
}

