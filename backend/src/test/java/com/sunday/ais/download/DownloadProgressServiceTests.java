package com.sunday.ais.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DownloadProgressServiceTests {

    @TempDir
    Path root;

    @Test
    void reportsCompletedAndPartialFiles() throws Exception {
        Path directory = Files.createDirectories(root.resolve("raw/noaa/legacy-2024"));
        Files.write(directory.resolve("AIS_2024_07_01.zip"), new byte[100]);
        Files.write(directory.resolve(".AIS_2024_07_02.zip.part"), new byte[40]);

        DownloadProgressService service = new DownloadProgressService(root.toString(), "2024-07-01", "2024-07-03");
        DownloadProgressService.DownloadProgress progress = service.readProgress();

        assertThat(progress.expectedFileCount()).isEqualTo(3);
        assertThat(progress.completedFileCount()).isEqualTo(1);
        assertThat(progress.partialFileCount()).isEqualTo(1);
        assertThat(progress.writtenBytes()).isEqualTo(140);
        assertThat(progress.currentFile()).isEqualTo("AIS_2024_07_02.zip");
        assertThat(progress.complete()).isFalse();
    }

    @Test
    void reportsCompleteWhenEveryPlannedFileExists() throws Exception {
        Path directory = Files.createDirectories(root.resolve("raw/noaa/legacy-2024"));
        Files.write(directory.resolve("AIS_2024_07_01.zip"), new byte[100]);
        Files.write(directory.resolve("AIS_2024_07_02.zip"), new byte[120]);

        DownloadProgressService service = new DownloadProgressService(root.toString(), "2024-07-01", "2024-07-02");
        DownloadProgressService.DownloadProgress progress = service.readProgress();

        assertThat(progress.complete()).isTrue();
        assertThat(progress.status()).isEqualTo("complete");
        assertThat(progress.completedBytes()).isEqualTo(220);
    }
}
