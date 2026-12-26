package com.sunday.ais.job;

import com.sunday.ais.auth.JwtTokenProvider;
import com.sunday.ais.common.ApiResponse;
import com.sunday.ais.common.BusinessException;
import com.sunday.ais.common.ErrorCode;
import com.sunday.ais.ratelimit.RateLimit;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {
    private final JobService jobs;

    public JobController(JobService jobs) { this.jobs = jobs; }

    @RateLimit(scope = "user")
    @PostMapping("/geofence-scan")
    public ResponseEntity<ApiResponse<Map<String, Object>>> scan(
            @AuthenticationPrincipal JwtTokenProvider.Principal user,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JobRequests.Scan request) {
        return submitted(jobs.submitScan(user.userId(), key, request));
    }

    @RateLimit(scope = "user")
    @PostMapping("/export")
    public ResponseEntity<ApiResponse<Map<String, Object>>> export(
            @AuthenticationPrincipal JwtTokenProvider.Principal user,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JobRequests.Export request) {
        return submitted(jobs.submitExport(user.userId(), key, request));
    }

    @RateLimit(scope = "user")
    @PostMapping("/port-call-recompute")
    public ResponseEntity<ApiResponse<Map<String, Object>>> recompute(
            @AuthenticationPrincipal JwtTokenProvider.Principal user,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JobRequests.Recompute request) {
        return submitted(jobs.submitRecompute(user.userId(), key, request));
    }

    @RateLimit(scope = "user")
    @PostMapping("/land-recompute")
    public ResponseEntity<ApiResponse<Map<String, Object>>> landRecompute(
            @AuthenticationPrincipal JwtTokenProvider.Principal user,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody JobRequests.Recompute request) {
        return submitted(jobs.submitLandRecompute(user.userId(), key, request));
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> list(
            @AuthenticationPrincipal JwtTokenProvider.Principal user,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(jobs.list(user.userId(), page, size));
    }

    @GetMapping("/{jobId}")
    public ApiResponse<Map<String, Object>> detail(
            @AuthenticationPrincipal JwtTokenProvider.Principal user,
            @PathVariable String jobId) {
        return ApiResponse.ok(jobs.detail(user.userId(), jobId(jobId)));
    }

    @GetMapping(value = "/{jobId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@AuthenticationPrincipal JwtTokenProvider.Principal user,
                             @PathVariable String jobId) {
        return jobs.events(user.userId(), jobId(jobId));
    }

    @GetMapping("/{jobId}/download")
    public ResponseEntity<FileSystemResource> download(
            @AuthenticationPrincipal JwtTokenProvider.Principal user,
            @PathVariable String jobId) {
        JobService.Download artifact = jobs.download(user.userId(), jobId(jobId));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(artifact.mediaType()))
                .header("Content-Disposition", ContentDisposition.attachment()
                        .filename(artifact.filename()).build().toString())
                .body(new FileSystemResource(artifact.path()));
    }

    private static ResponseEntity<ApiResponse<Map<String, Object>>> submitted(JobService.Submission result) {
        return ResponseEntity.status(result.existing() ? HttpStatus.OK : HttpStatus.ACCEPTED)
                .body(new ApiResponse<>("OK", result.existing() ? "success" : "job accepted",
                        result.data(), Instant.now()));
    }

    private static UUID jobId(String value) {
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException ex) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Job not found");
        }
    }
}
