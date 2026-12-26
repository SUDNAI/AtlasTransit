package com.sunday.ais.ais;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AisSnapshotServiceTests {

    @TempDir
    Path dataRoot;

    @Test
    void readsAndValidatesGeoJsonSnapshot() throws Exception {
        Path dataset = Files.createDirectories(dataRoot.resolve("dataset"));
        Files.writeString(dataset.resolve("snapshot.geojson"),
                "{\"type\":\"FeatureCollection\",\"features\":[]}");
        Files.writeString(dataset.resolve("manifest.json"), "{\"vesselCount\":0}");

        AisSnapshotService service = new AisSnapshotService(
                new ObjectMapper(), dataRoot.toString(), "dataset/snapshot.geojson", "dataset/manifest.json");

        assertThat(service.readSnapshot().path("type").asText()).isEqualTo("FeatureCollection");
        assertThat(service.readManifest().path("vesselCount").asInt()).isZero();
    }

    @Test
    void rejectsPathOutsideDataRoot() throws Exception {
        AisSnapshotService service = new AisSnapshotService(
                new ObjectMapper(), dataRoot.toString(), "../outside.json", "manifest.json");

        assertThatThrownBy(service::readSnapshot)
                .isInstanceOf(java.io.IOException.class)
                .hasMessageContaining("escapes configured data root");
    }
}
