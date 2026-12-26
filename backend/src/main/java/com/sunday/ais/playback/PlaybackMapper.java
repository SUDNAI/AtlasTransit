package com.sunday.ais.playback;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface PlaybackMapper {
    List<Map<String, Object>> selectFramePoints(
            @Param("portCode") String portCode,
            @Param("start") OffsetDateTime start,
            @Param("end") OffsetDateTime end,
            @Param("bucketSeconds") int bucketSeconds,
            @Param("categories") List<String> categories,
            @Param("minSog") Double minSog,
            @Param("maxSog") Double maxSog);
}
