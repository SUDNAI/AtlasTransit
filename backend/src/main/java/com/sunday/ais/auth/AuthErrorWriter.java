package com.sunday.ais.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunday.ais.common.ApiResponse;
import com.sunday.ais.common.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class AuthErrorWriter {
    private final ObjectMapper mapper;

    public AuthErrorWriter(ObjectMapper mapper) { this.mapper = mapper; }

    public void write(HttpServletResponse response, ErrorCode code, String message) throws IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        mapper.writeValue(response.getWriter(), ApiResponse.error(code, message));
    }
}
