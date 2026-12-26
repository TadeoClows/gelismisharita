package dev.gelismisharita.poi;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.gelismisharita.config.AtomicFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class PoiPersistence {

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/poi");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;

    public PoiPersistence(Path file) {
        this.file = file;
    }

    public record LoadResult(List<PoiStore.Poi> pois, boolean recovered, Path backupPath) {
        public LoadResult {
            pois = Collections.unmodifiableList(pois);
        }
    }

    public LoadResult load() {
        if (!Files.exists(file)) {
            return new LoadResult(List.of(), false, null);
        }
        String content;
        try {
            content = AtomicFiles.readString(file);
        } catch (IOException e) {
            // A read error is not corruption: leave the file where it is.
            LOGGER.error("Failed to read POI file {}", file, e);
            return new LoadResult(List.of(), true, null);
        }
        if (content == null || content.isBlank()) {
            return new LoadResult(List.of(), false, null);
        }
        try {
            PoiDto[] raw = GSON.fromJson(content, PoiDto[].class);
            List<PoiStore.Poi> out = new ArrayList<>();
            if (raw != null) {
                for (PoiDto dto : raw) {
                    PoiStore.Poi p = dto == null ? null : dto.toPoi();
                    if (p != null) {
                        out.add(p);
                    }
                }
            }
            return new LoadResult(out, false, null);
        } catch (RuntimeException e) {
            Path backup = backupCorruptFile();
            LOGGER.error("Failed to parse POI file {}; backed up to {}", file, backup, e);
            return new LoadResult(List.of(), true, backup);
        }
    }

    public void save(Collection<PoiStore.Poi> pois) throws IOException {
        List<PoiDto> dtos = new ArrayList<>();
        if (pois != null) {
            for (PoiStore.Poi p : pois) {
                if (p != null && p.kind() == PoiStore.Poi.Kind.CUSTOM) {
                    dtos.add(PoiDto.from(p));
                }
            }
        }
        String json = GSON.toJson(dtos);
        AtomicFiles.writeString(file, json);
    }

    private Path backupCorruptFile() {
        Path parent = file.toAbsolutePath().getParent();
        String name = file.getFileName().toString()
                + ".corrupt-" + System.currentTimeMillis() + ".bak";
        Path backup = parent == null ? Path.of(name) : parent.resolve(name);
        try {
            Files.move(file, backup, StandardCopyOption.REPLACE_EXISTING);
            return backup;
        } catch (IOException e) {
            LOGGER.error("Could not back up corrupt POI file {}", file, e);
            return null;
        }
    }

    static final class PoiDto {
        String id;
        String name;
        double x;
        double z;
        int color;
        String kind;

        static PoiDto from(PoiStore.Poi p) {
            PoiDto dto = new PoiDto();
            dto.id = p.id().toString();
            dto.name = p.name();
            dto.x = p.x();
            dto.z = p.z();
            dto.color = p.color();
            dto.kind = p.kind().name();
            return dto;
        }

        PoiStore.Poi toPoi() {
            try {
                UUID uuid = id == null ? UUID.randomUUID() : UUID.fromString(id);
                String n = name == null ? "POI" : name;
                PoiStore.Poi.Kind k = kind == null
                        ? PoiStore.Poi.Kind.CUSTOM
                        : PoiStore.Poi.Kind.valueOf(kind);
                if (!Double.isFinite(x) || !Double.isFinite(z)) {
                    throw new IllegalArgumentException("non-finite coordinates");
                }
                return new PoiStore.Poi(uuid, n, x, z, color, k);
            } catch (Exception e) {
                LOGGER.warn("Skipping malformed POI entry id={} name={}: {}", id, name, e.toString());
                return null;
            }
        }
    }
}
