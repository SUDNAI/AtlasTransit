package com.sunday.ais.auth;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Map;

@Mapper
public interface UserMapper {
    Map<String, Object> findByAccount(@Param("account") String account);
    Map<String, Object> findById(@Param("id") long id);
    boolean existsUsernameOrEmail(@Param("username") String username, @Param("email") String email);
    long insertUser(@Param("username") String username, @Param("email") String email,
                    @Param("passwordHash") String passwordHash);
}
