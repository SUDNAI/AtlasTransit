package com.sunday.ais.vessel;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface VesselMapper {
    long countVessels(@Param("q") String q,
                      @Param("namePattern") String namePattern,
                      @Param("mmsiPattern") String mmsiPattern,
                      @Param("portCode") String portCode,
                      @Param("category") String category);

    List<Map<String, Object>> searchVessels(
            @Param("q") String q,
            @Param("namePattern") String namePattern,
            @Param("mmsiPattern") String mmsiPattern,
            @Param("portCode") String portCode,
            @Param("category") String category,
            @Param("size") int size,
            @Param("offset") long offset);

    Map<String, Object> selectVessel(@Param("mmsi") long mmsi);

    Map<String, Object> selectTrack(@Param("mmsi") long mmsi,
                                    @Param("start") OffsetDateTime start,
                                    @Param("end") OffsetDateTime end,
                                    @Param("portCode") String portCode,
                                    @Param("tolerance") double tolerance);

    List<Map<String, Object>> selectTelemetry(@Param("mmsi") long mmsi,
                                               @Param("start") OffsetDateTime start,
                                               @Param("end") OffsetDateTime end,
                                               @Param("portCode") String portCode);

    List<Map<String, Object>> selectPortCalls(@Param("mmsi") long mmsi,
                                               @Param("start") OffsetDateTime start,
                                               @Param("end") OffsetDateTime end,
                                               @Param("portCode") String portCode);
}
