package com.sunday.ais.ais;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;

@RestController
@RequestMapping("/api/ais")
@CrossOrigin(origins = "http://localhost:5173")
public class AisSnapshotController {

    private final AisSnapshotService service;

    public AisSnapshotController(AisSnapshotService service) {
        this.service = service;
    }

    @GetMapping(value = "/snapshot", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> snapshot() {
        try {
            return ResponseEntity.ok(service.readSnapshot());
        } catch (IOException exception) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "AIS snapshot is unavailable", exception);
        }
    }

    @GetMapping(value = "/manifest", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> manifest() {
        try {
            return ResponseEntity.ok(service.readManifest());
        } catch (IOException exception) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "AIS manifest is unavailable", exception);
        }
    }
}
