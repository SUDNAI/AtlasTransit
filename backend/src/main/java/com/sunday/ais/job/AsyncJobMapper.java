package com.sunday.ais.job;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.cursor.Cursor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Mapper
public interface AsyncJobMapper {
    Map<String, Object> find(@Param("jobId") UUID jobId);
    Map<String, Object> findByIdempotency(@Param("userId") long userId,
                                           @Param("key") String key);
    long count(@Param("userId") long userId);
    List<Map<String, Object>> list(@Param("userId") long userId,
                                    @Param("limit") int limit, @Param("offset") long offset);
    List<Map<String, Object>> unfinished();
    void insert(@Param("jobId") UUID jobId, @Param("userId") long userId,
                @Param("jobType") String jobType, @Param("key") String key,
                @Param("paramsJson") String paramsJson);
    void update(@Param("jobId") UUID jobId, @Param("status") String status,
                @Param("progressPct") int progressPct,
                @Param("resultSummary") String resultSummary,
                @Param("artifactPath") String artifactPath,
                @Param("errorMessage") String errorMessage,
                @Param("terminal") boolean terminal);
    Map<String, Object> scanCounts(@Param("portCode") String portCode,
                                    @Param("start") OffsetDateTime start,
                                    @Param("end") OffsetDateTime end,
                                    @Param("geometry") String geometry,
                                    @Param("categories") List<String> categories);
    List<Map<String, Object>> scanTop(@Param("portCode") String portCode,
                                       @Param("start") OffsetDateTime start,
                                       @Param("end") OffsetDateTime end,
                                       @Param("geometry") String geometry,
                                       @Param("categories") List<String> categories);
    List<Map<String, Object>> scanLandCorridors(@Param("portCode") String portCode,
                                                @Param("start") OffsetDateTime start,
                                                @Param("end") OffsetDateTime end,
                                                @Param("geometry") String geometry);
    List<Map<String, Object>> scanLandHubs(@Param("portCode") String portCode,
                                           @Param("start") OffsetDateTime start,
                                           @Param("end") OffsetDateTime end,
                                           @Param("geometry") String geometry);
    @Options(fetchSize = 5000, resultSetType = org.apache.ibatis.mapping.ResultSetType.FORWARD_ONLY)
    Cursor<Map<String, Object>> exportRows(@Param("portCode") String portCode,
                                            @Param("start") OffsetDateTime start,
                                            @Param("end") OffsetDateTime end,
                                            @Param("dataset") String dataset,
                                            @Param("categories") List<String> categories,
                                            @Param("mmsi") Long mmsi);
}
