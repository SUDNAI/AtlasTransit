package com.sunday.ais.analytics;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.cursor.Cursor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface AnalyticsMapper {
    Map<String, Object> selectLoadedRange();
    Map<String, Object> selectPositionRange(@Param("portCode") String portCode);
    List<Map<String, Object>> selectVesselProfiles();

    @Options(fetchSize = 5000, resultSetType = org.apache.ibatis.mapping.ResultSetType.FORWARD_ONLY)
    Cursor<Map<String, Object>> scanPositions(@Param("portCode") String portCode,
                                               @Param("start") OffsetDateTime start,
                                               @Param("end") OffsetDateTime end);

    void upsertPortCall(@Param("portCode") String portCode, @Param("mmsi") long mmsi,
                        @Param("category") String category,
                        @Param("call") com.sunday.ais.analytics.engine.PortCallStateMachine.PortCall call,
                        @Param("draft") Float draft);
    void deleteOverlappingPortCalls(@Param("portCode") String portCode,
                                    @Param("start") OffsetDateTime start,
                                    @Param("end") OffsetDateTime end);
    Map<String, Object> selectCallDailyStats(@Param("portCode") String portCode,
                                              @Param("start") OffsetDateTime start,
                                              @Param("end") OffsetDateTime end);
    double selectBaselineWait(@Param("portCode") String portCode);
    void upsertDailyMetrics(@Param("portCode") String portCode, @Param("date") LocalDate date,
                            @Param("active") int active, @Param("anchored") int anchored,
                            @Param("berthed") int berthed, @Param("arrivals") int arrivals,
                            @Param("departures") int departures, @Param("avgWait") double avgWait,
                            @Param("index") double index, @Param("typeBreakdown") String typeBreakdown);
    List<Map<String, Object>> selectOverview(@Param("start") LocalDate start,
                                              @Param("end") LocalDate end);
    List<Map<String, Object>> selectDaily(@Param("portCode") String portCode,
                                           @Param("start") LocalDate start,
                                           @Param("end") LocalDate end);
    long countPortCalls(@Param("portCode") String portCode,
                        @Param("start") OffsetDateTime start, @Param("end") OffsetDateTime end,
                        @Param("stayType") String stayType, @Param("category") String category);
    List<Map<String, Object>> selectPortCalls(@Param("portCode") String portCode,
                                               @Param("start") OffsetDateTime start,
                                               @Param("end") OffsetDateTime end,
                                               @Param("stayType") String stayType,
                                               @Param("category") String category,
                                               @Param("sortBy") String sortBy,
                                               @Param("sortDir") String sortDir,
                                               @Param("limit") int limit,
                                               @Param("offset") long offset);
}
