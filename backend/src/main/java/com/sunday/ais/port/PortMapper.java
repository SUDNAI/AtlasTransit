package com.sunday.ais.port;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

@Mapper
public interface PortMapper {
    List<Map<String, Object>> selectPortsWithRange();

    boolean existsPort(@Param("portCode") String portCode);

    List<Map<String, Object>> selectZones(@Param("portCode") String portCode);
}
