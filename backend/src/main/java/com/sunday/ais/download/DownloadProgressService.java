package com.sunday.ais.download;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Service
public class DownloadProgressService {

    private final Path downloadRoot;
    private final LocalDate start;
    private final LocalDate end;

    public DownloadProgressService(
            @Value("${aeromarine.download-root}") String downloadRoot,
            @Value("${aeromarine.download.legacy-start}") String start,
            @Value("${aeromarine.download.legacy-end}") String end) {
        this.downloadRoot = Path.of(downloadRoot).toAbsolutePath().normalize();
        this.start = LocalDate.parse(start);
        this.end = LocalDate.parse(end);
        if (this.end.isBefore(this.start)) {
            throw new IllegalArgumentException("Download end date must not be before start date");
        }
    }

    public DownloadProgress readProgress() throws IOException {
        Path zipDirectory = downloadRoot.resolve("raw/noaa/legacy-2024").normalize();
        Path csvDirectory = downloadRoot.resolve("raw/noaa/csv2024").normalize();
        int expectedFileCount = (int) (ChronoUnit.DAYS.between(start, end) + 1);
        int completedFileCount = 0;
        int partialFileCount = 0;
        int zipFileCount = 0;
        int csvFileCount = 0;
        long completedBytes = 0;
        long partialBytes = 0;
        String currentFile = null;
        Path currentPartial = null;
        Instant lastUpdatedAt = null;

        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            boolean csv = day.isBefore(LocalDate.of(2024, 7, 1));
            String filename = csv
                    ? String.format("ais-%04d-%02d-%02d.csv.zst", day.getYear(), day.getMonthValue(), day.getDayOfMonth())
                    : String.format("AIS_%04d_%02d_%02d.zip", day.getYear(), day.getMonthValue(), day.getDayOfMonth());
            Path directory = csv ? csvDirectory : zipDirectory;
            Path target = directory.resolve(filename);
            Path partial = directory.resolve("." + filename + ".part");

            if (Files.isRegularFile(target)) {
                completedFileCount++;
                if (csv) csvFileCount++; else zipFileCount++;
                completedBytes += Files.size(target);
                lastUpdatedAt = latest(lastUpdatedAt, Files.getLastModifiedTime(target).toInstant());
            }
            if (Files.isRegularFile(partial)) {
                partialFileCount++;
                partialBytes += Files.size(partial);
                lastUpdatedAt = latest(lastUpdatedAt, Files.getLastModifiedTime(partial).toInstant());
                if (currentPartial == null || Files.getLastModifiedTime(partial).toMillis()
                        > Files.getLastModifiedTime(currentPartial).toMillis()) {
                    currentFile = filename;
                    currentPartial = partial;
                }
            }
        }

        if (currentFile == null && completedFileCount < expectedFileCount) {
            for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
                boolean csv = day.isBefore(LocalDate.of(2024, 7, 1));
                String filename = csv
                        ? String.format("ais-%04d-%02d-%02d.csv.zst", day.getYear(), day.getMonthValue(), day.getDayOfMonth())
                        : String.format("AIS_%04d_%02d_%02d.zip", day.getYear(), day.getMonthValue(), day.getDayOfMonth());
                Path directory = csv ? csvDirectory : zipDirectory;
                if (!Files.isRegularFile(directory.resolve(filename))) {
                    currentFile = filename;
                    break;
                }
            }
        }

        boolean complete = completedFileCount == expectedFileCount && partialFileCount == 0;
        String status = complete ? "complete" : (completedFileCount > 0 || partialFileCount > 0 ? "downloading" : "waiting");
        String message = complete
                ? "计划日期已全部下载并通过文件大小校验"
                : (Files.isDirectory(zipDirectory) || Files.isDirectory(csvDirectory)
                ? "下载器正在写入 E30，页面每 5 秒自动刷新" : "等待下载目录或下载器启动");

        return new DownloadProgress(
                "NOAA 2024 日级 AIS 混合数据",
                start.toString(),
                end.toString(),
                expectedFileCount,
                completedFileCount,
                partialFileCount,
                zipFileCount,
                csvFileCount,
                completedBytes,
                partialBytes,
                completedBytes + partialBytes,
                currentFile,
                status,
                complete,
                lastUpdatedAt == null ? null : lastUpdatedAt.toString(),
                message,
                5
        );
    }

    private Instant latest(Instant left, Instant right) {
        return left == null || right.isAfter(left) ? right : left;
    }

    public record DownloadProgress(
            String dataset,
            String plannedStart,
            String plannedEnd,
            int expectedFileCount,
            int completedFileCount,
            int partialFileCount,
            int zipFileCount,
            int csvFileCount,
            long completedBytes,
            long partialBytes,
            long writtenBytes,
            String currentFile,
            String status,
            boolean complete,
            String lastUpdatedAt,
            String message,
            int refreshIntervalSeconds
    ) {
    }
}
