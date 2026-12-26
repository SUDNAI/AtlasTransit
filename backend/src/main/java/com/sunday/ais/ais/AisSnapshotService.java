package com.sunday.ais.ais;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Service
public class AisSnapshotService {

    private final ObjectMapper objectMapper;
    private final Path dataRoot;
    private final String snapshotPath;
    private final String manifestPath;

    public AisSnapshotService(
            ObjectMapper objectMapper,
            @Value("${aeromarine.data-root}") String dataRoot,
            @Value("${aeromarine.ais.snapshot}") String snapshotPath,
            @Value("${aeromarine.ais.manifest}") String manifestPath) {
        this.objectMapper = objectMapper;
        this.dataRoot = Path.of(dataRoot).toAbsolutePath().normalize();
        this.snapshotPath = snapshotPath;
        this.manifestPath = manifestPath;
    }

    public JsonNode readSnapshot() throws IOException {
        JsonNode snapshot = readJson(snapshotPath);
        if (!"FeatureCollection".equals(snapshot.path("type").asText()) || !snapshot.path("features").isArray()) {
            throw new IOException("AIS snapshot must be a GeoJSON FeatureCollection");
        }
        return snapshot;
    }

    public JsonNode readManifest() throws IOException {
        return readJson(manifestPath);
    }

    private JsonNode readJson(String relativePath) throws IOException {
        Path resolved = dataRoot.resolve(relativePath).normalize();
        if (!resolved.startsWith(dataRoot)) {
            throw new IOException("AIS data path escapes configured data root");
        }
        if (!Files.isRegularFile(resolved)) {
            throw new IOException("AIS data file does not exist: " + resolved);
        }
        return objectMapper.readTree(Files.readString(resolved));
    }
}
