package com.sunday.ais.geofence;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

@Mapper
public interface GeofenceMapper {
    List<Map<String, Object>> list(@Param("userId") long userId,
                                   @Param("portCode") String portCode);
    Map<String, Object> find(@Param("id") long id);
    Map<String, Object> validateGeometry(@Param("geometry") String geometry);
    long insert(@Param("userId") long userId, @Param("portCode") String portCode,
                @Param("name") String name, @Param("description") String description,
                @Param("geometry") String geometry, @Param("areaSqKm") double areaSqKm);
    Long owner(@Param("id") long id);
    int delete(@Param("id") long id, @Param("userId") long userId);
}
