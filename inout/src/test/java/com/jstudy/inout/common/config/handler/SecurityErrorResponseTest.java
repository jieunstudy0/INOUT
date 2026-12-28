package com.jstudy.inout.common.config.handler;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.common.exception.ErrorCode;

/** 필터 단계의 401·403도 컨트롤러의 실패와 같은 모양이고, 상태 줄과 본문의 상태가 같다. */
class SecurityErrorResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @Test
    @DisplayName("로그인하지 않은 요청은 401 AUTH_401")
    void unauthenticated() throws Exception {
        new CustomAuthenticationEntryPoint(objectMapper)
                .commence(request, response, new InsufficientAuthenticationException("no login"));
        assertSameShape(ErrorCode.AUTH_401);
    }

    @Test
    @DisplayName("권한이 없는 요청은 403 AUTH_403")
    void accessDenied() throws Exception {
        new CustomAccessDeniedHandler(objectMapper).handle(request, response, new AccessDeniedException("denied"));
        assertSameShape(ErrorCode.AUTH_403);
    }

    private void assertSameShape(ErrorCode code) throws Exception {
        JsonNode header = objectMapper.readTree(response.getContentAsString()).get("header");
        assertThat(response.getStatus()).isEqualTo(code.getStatus());
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(header.get("status").asInt()).isEqualTo(code.getStatus());
        assertThat(header.get("resultCode").asText()).isEqualTo(code.name());
        assertThat(header.get("message").asText()).isEqualTo(code.getMessage());
    }
}
