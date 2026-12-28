package com.jstudy.inout.common.config.handler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Slf4j
@Component
@RequiredArgsConstructor
public class CustomAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        // 로그인하지 않았거나 토큰이 끝난 요청. 화면이 토큰을 새로 받으면서 자주 생기니 INFO로 남긴다
        log.info("인증 거절: {}", ErrorCode.AUTH_401.name());
        SecurityErrorWriter.write(response, objectMapper, ErrorCode.AUTH_401);
    }
}