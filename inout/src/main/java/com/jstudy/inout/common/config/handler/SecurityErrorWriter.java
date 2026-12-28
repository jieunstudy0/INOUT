package com.jstudy.inout.common.config.handler;

import java.io.IOException;

import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.common.dto.ResponseMessage;
import com.jstudy.inout.common.exception.ErrorCode;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Security 필터 단계의 실패 응답을 쓴다. 이 단계에서는 ResponseEntity를 쓸 수 없어 응답에 직접 적는다.
 * 상태 줄과 본문이 같은 ErrorCode에서 나오도록 한 곳에 모았다.
 */
final class SecurityErrorWriter {

    private SecurityErrorWriter() {
    }

    static void write(HttpServletResponse response, ObjectMapper objectMapper, ErrorCode code) throws IOException {
        response.setStatus(code.getStatus());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(ResponseMessage.fail(code)));
    }
}
