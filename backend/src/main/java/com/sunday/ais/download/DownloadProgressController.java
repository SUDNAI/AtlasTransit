package com.sunday.ais.download;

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
@RequestMapping("/api/download")
@CrossOrigin(origins = "http://localhost:5173")
public class DownloadProgressController {

    private final DownloadProgressService service;

    public DownloadProgressController(DownloadProgressService service) {
        this.service = service;
    }

    @GetMapping(value = "/progress", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DownloadProgressService.DownloadProgress> progress() {
        try {
            return ResponseEntity.ok(service.readProgress());
        } catch (IOException exception) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "Download progress is unavailable", exception);
        }
    }
}
