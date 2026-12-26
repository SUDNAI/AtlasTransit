package com.sunday.ais.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.common.UtcTime;
import org.apache.ibatis.cursor.Cursor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class JobExportService {
    private static final String[] CSV_COLUMNS = {"port_code", "mmsi", "event_time", "lon", "lat",
            "sog", "cog", "heading", "nav_status", "vessel_name", "vessel_category",
            "stay_type", "anchorage_wait_min", "berth_stay_min"};
    private static final String[] LAND_CORRIDOR_COLUMNS = {"port_code", "corridor_code", "corridor_name",
            "mode", "event_time", "avg_speed_kph", "volume_veh_per_hr",
            "truck_share_pct", "congestion_index", "status", "source_type"};
    private static final String[] LAND_HUB_COLUMNS = {"port_code", "hub_code", "hub_name",
            "hub_type", "event_time", "queue_wait_min", "throughput_teu_per_hr",
            "utilization_pct", "congestion_index", "status", "source_type"};
    private final AsyncJobMapper mapper;
    private final JobFiles files;
    private final ObjectMapper json;

    public JobExportService(AsyncJobMapper mapper, JobFiles files, ObjectMapper json) {
        this.mapper = mapper;
        this.files = files;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public Result write(UUID id, JobService.ExportSpec spec) throws IOException {
        String extension = "CSV".equals(spec.format()) ? "csv" : "geojson";
        Path file = files.path(id, extension);
        long count = 0;
        String[] columns = switch (spec.dataset()) {
            case "LAND_CORRIDOR_METRICS" -> LAND_CORRIDOR_COLUMNS;
            case "LAND_HUB_METRICS" -> LAND_HUB_COLUMNS;
            default -> CSV_COLUMNS;
        };
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
             Cursor<Map<String, Object>> rows = mapper.exportRows(spec.portCode(),
                     UtcTime.databaseValue(spec.start()), UtcTime.databaseValue(spec.end()),
                     spec.dataset(), spec.categories(), spec.mmsi())) {
            boolean csv = "CSV".equals(spec.format());
            if (csv) writer.write(String.join(",", columns) + "\n");
            else writer.write("{\"type\":\"FeatureCollection\",\"features\":[");
            for (Map<String, Object> row : rows) {
                count++;
                if (count > 200_000) throw new IOException("Export exceeds 200000 rows");
                row.put("event_time", UtcTime.fromDatabase(row.get("event_time")));
                if (csv) {
                    for (int i = 0; i < columns.length; i++) {
                        if (i > 0) writer.write(',');
                        writer.write(csvField(row.get(columns[i])));
                    }
                    writer.write('\n');
                } else {
                    if (count > 1) writer.write(',');
                    Object geometry = null;
                    Object rawGeom = row.remove("geometry_json");
                    if (rawGeom instanceof String geomText && !geomText.isBlank()) {
                        geometry = json.readTree(geomText);
                    } else if (row.get("lon") != null && row.get("lat") != null) {
                        geometry = Map.of("type", "Point", "coordinates",
                                List.of(row.get("lon"), row.get("lat")));
                    }
                    Map<String, Object> feature = new LinkedHashMap<>();
                    feature.put("type", "Feature");
                    feature.put("geometry", geometry);
                    feature.put("properties", row);
                    writer.write(json.writeValueAsString(feature));
                }
            }
            if (!csv) writer.write("]}");
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(file);
            throw ex;
        }
        return new Result(file, count);
    }

    private static String csvField(Object value) {
        if (value == null) return "";
        String text = value instanceof Instant instant ? instant.toString() : value.toString();
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    public record Result(Path file, long count) {}
}
