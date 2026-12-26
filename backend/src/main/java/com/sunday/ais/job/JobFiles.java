package com.sunday.ais.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

@Component
public class JobFiles {
    private final Path directory;
    private final ObjectMapper json;

    public JobFiles(@Value("${atlastransit.export-dir:./exports}") String directory,
                    ObjectMapper json) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
        this.json = json;
    }

    public Path path(UUID id, String extension) throws IOException {
        Files.createDirectories(directory);
        if (!extension.matches("csv|geojson|json")) throw new IllegalArgumentException("Invalid file extension");
        return directory.resolve("atlastransit-" + id + "." + extension);
    }

    public Path writeJson(UUID id, Map<String, Object> content) throws IOException {
        Path target = path(id, "json");
        json.writeValue(target.toFile(), content);
        return target;
    }

    public Path checked(String artifactPath) {
        if (artifactPath == null) return null;
        Path file = Path.of(artifactPath).toAbsolutePath().normalize();
        return file.getParent().equals(directory) && Files.isRegularFile(file) ? file : null;
    }
}
