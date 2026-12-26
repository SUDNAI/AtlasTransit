package com.sunday.ais.land;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface LandMapper {
    List<Map<String, Object>> selectCorridors(@Param("portCode") String portCode);

    List<Map<String, Object>> selectHubs(@Param("portCode") String portCode);

    Map<String, Object> selectCorridorByCode(@Param("corridorCode") String corridorCode);

    Map<String, Object> selectHubByCode(@Param("hubCode") String hubCode);

    Map<String, Object> selectHinterlandBounds(@Param("portCode") String portCode);

    List<Map<String, Object>> selectCorridorPlaybackFrames(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end,
            @Param("bucketSeconds") int bucketSeconds,
            @Param("modes") List<String> modes);

    List<Map<String, Object>> selectHubPlaybackFrames(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end,
            @Param("bucketSeconds") int bucketSeconds);

    List<Map<String, Object>> selectCorridorProfileSeries(
            @Param("corridorCode") String corridorCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);

    List<Map<String, Object>> selectHubProfileSeries(
            @Param("hubCode") String hubCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);

    Map<String, Object> selectLinkedMaritimeSummary(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end);

    List<Map<String, Object>> selectSeaLandOverview(
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    List<Map<String, Object>> selectPortSeaLandDaily(
            @Param("portCode") String portCode,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    List<Map<String, Object>> selectTopBottleneckCorridors(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end,
            @Param("limit") int limit);

    List<Map<String, Object>> selectTopBottleneckHubs(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end,
            @Param("limit") int limit);

    int upsertLandDailyForDate(
            @Param("portCode") String portCode,
            @Param("metricDate") LocalDate metricDate);

    long countCorridorRowsForDate(
            @Param("portCode") String portCode,
            @Param("metricDate") LocalDate metricDate);

    long countHubRowsForDate(
            @Param("portCode") String portCode,
            @Param("metricDate") LocalDate metricDate);
}
