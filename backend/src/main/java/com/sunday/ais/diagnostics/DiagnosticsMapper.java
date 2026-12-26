package com.sunday.ais.diagnostics;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface DiagnosticsMapper {
    List<Map<String, Object>> selectCausalDailySeries(
            @Param("portCode") String portCode,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    List<Map<String, Object>> selectWeeklyHourlyHeatmap(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);

    List<Map<String, Object>> selectCorridorSaturation(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);

    List<Map<String, Object>> selectHubSaturation(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);

    List<Map<String, Object>> selectLongStayPortCalls(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end,
            @Param("limit") int limit);

    List<Map<String, Object>> selectCorridorHourlySeries(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);

    List<Map<String, Object>> selectHubHourlySeries(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);

    List<Map<String, Object>> selectPortBaselineCorridors(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);

    List<Map<String, Object>> selectPortBaselineHubs(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);
}
