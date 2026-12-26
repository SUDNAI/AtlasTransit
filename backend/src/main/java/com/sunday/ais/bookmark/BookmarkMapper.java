package com.sunday.ais.bookmark;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

@Mapper
public interface BookmarkMapper {
    List<Map<String, Object>> list(@Param("userId") long userId);
    Map<String, Object> find(@Param("id") long id);
    long insert(@Param("userId") long userId, @Param("bookmarkType") String bookmarkType,
                @Param("portCode") String portCode, @Param("mmsi") Long mmsi,
                @Param("title") String title, @Param("payload") String payload);
    Long owner(@Param("id") long id);
    int delete(@Param("id") long id, @Param("userId") long userId);
}
