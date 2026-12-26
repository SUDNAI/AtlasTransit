package com.sunday.ais.bookmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.sunday.ais.auth.JwtTokenProvider;
import com.sunday.ais.common.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/bookmarks")
public class BookmarkController {
    private final BookmarkService service;
    public BookmarkController(BookmarkService service) { this.service = service; }

    public record CreateRequest(String bookmarkType, String portCode, Long mmsi,
                                String title, JsonNode payload) {}

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> list(@AuthenticationPrincipal JwtTokenProvider.Principal user) {
        return ApiResponse.ok(service.list(user.userId()));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @AuthenticationPrincipal JwtTokenProvider.Principal user,
            @RequestBody CreateRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(
                service.create(user.userId(), body.bookmarkType(), body.portCode(),
                        body.mmsi(), body.title(), body.payload())));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal JwtTokenProvider.Principal user,
                                    @PathVariable long id) {
        service.delete(user.userId(), id);
        return new ApiResponse<>("OK", "deleted", null, Instant.now());
    }
}
