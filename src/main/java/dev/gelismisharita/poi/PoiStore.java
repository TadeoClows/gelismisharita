package dev.gelismisharita.poi;

import dev.gelismisharita.GelismisHaritaClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

public final class PoiStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/poi");
    private static final long RETRY_BACKOFF_MILLIS = 30_000L;

    public record Poi(UUID id, String name, double x, double z, int color, Kind kind) {
        public enum Kind { SPAWN, CUSTOM }
    }

    private final ConcurrentHashMap<UUID, Poi> customPois = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Poi> pendingAdds = new ConcurrentLinkedQueue<>();
    private final PoiPersistence persistence;
    private final AtomicBoolean dirty = new AtomicBoolean(false);
    private volatile long nextAttemptMillis;

    public PoiStore() {
        this(null);
    }

    public PoiStore(Path persistenceFile) {
        PoiPersistence p = persistenceFile == null ? null : new PoiPersistence(persistenceFile);
        if (p != null) {
            PoiPersistence.LoadResult result = p.load();
            if (result.recovered()) {
                if (result.backupPath() == null) {
                    // The original is still on disk and unread: never overwrite it.
                    LOGGER.error("POI file could not be read or backed up; saving is disabled");
                    p = null;
                } else {
                    LOGGER.warn("POI file was corrupt; backup at {}", result.backupPath());
                }
            }
            for (Poi poi : result.pois()) {
                if (poi != null && poi.kind() == Poi.Kind.CUSTOM) {
                    customPois.put(poi.id(), poi);
                }
            }
        }
        this.persistence = p;
    }

    public UUID addCustom(String name, double x, double z, int color) {
        if (!Double.isFinite(x) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("POI coordinates must be finite");
        }
        UUID id = UUID.randomUUID();
        Poi poi = new Poi(id, name == null ? "POI" : name, x, z, color, Poi.Kind.CUSTOM);
        pendingAdds.add(poi);   // queue first, then mark: flush drains after its CAS
        markDirty();
        return id;
    }

    public synchronized boolean removeCustom(UUID id) {
        if (id == null) return false;
        drainPending();
        if (customPois.remove(id) != null) {
            markDirty();
            return true;
        }
        return false;
    }

    public synchronized void clearCustom() {
        drainPending();
        if (!customPois.isEmpty()) {
            customPois.clear();
            markDirty();
        }
    }

    public List<Poi> snapshot() {
        drainPending();
        List<Poi> out = new ArrayList<>(customPois.size() + 1);

        try {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client != null && client.world != null) {
                BlockPos spawn = client.world.getSpawnPos();
                if (spawn != null) {
                    out.add(new Poi(
                            new UUID(0L, 0L),
                            "spawn",
                            spawn.getX() + 0.5,
                            spawn.getZ() + 0.5,
                            0xFFFFAA00,
                            Poi.Kind.SPAWN));
                }
            }
        } catch (RuntimeException ignored) {
            // no spawn marker this frame
        }

        out.addAll(customPois.values());
        return Collections.unmodifiableList(out);
    }

    public int customCount() {
        drainPending();
        return customPois.size();
    }

    /** Called every tick; backs off after a failed write. */
    public void flushIfDirty() {
        if (System.currentTimeMillis() < nextAttemptMillis) return;
        flush();
    }

    private synchronized void flush() {
        if (persistence == null) return;
        if (!dirty.compareAndSet(true, false)) return;
        try {
            drainPending();
            persistence.save(customPois.values());
            nextAttemptMillis = 0;
        } catch (IOException | RuntimeException e) {
            dirty.set(true);
            nextAttemptMillis = System.currentTimeMillis() + RETRY_BACKOFF_MILLIS;
            LOGGER.error("Failed to persist POI file", e);
        }
    }

    /** Drain, flush, and flush once more if the first attempt left the store dirty. */
    public void close() {
        if (drainPending()) {
            markDirty();
        }
        flush();
        if (dirty.get()) {
            flush();
        }
    }

    private void markDirty() {
        dirty.set(true);
    }

    private synchronized boolean drainPending() {
        Poi p;
        boolean moved = false;
        while ((p = pendingAdds.poll()) != null) {
            customPois.put(p.id(), p);
            moved = true;
        }
        return moved;
    }

    public static PoiStore shared() {
        return GelismisHaritaClient.getPoiStore();
    }
}
