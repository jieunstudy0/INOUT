package com.jstudy.inout.common.config.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 500번대 InoutException(AI·결제·파일·설정 문제)은 업무 거절과 섞이지 않게 서버 오류로 남기고,
 * 원래 예외(원인)를 스택 트레이스로 함께 남긴다. 응답(상태·resultCode)은 그대로다.
 */
class GlobalExceptionHandlerServerErrorLogTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Failing())
            .setControllerAdvice(new GlobalExceptionHandler()).build();
    private final Logger logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void setUp() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
    }

    @Test
    @DisplayName("500 오류는 ERROR로 남기고, 원래 예외까지 스택 트레이스로 남긴다")
    void serverError_logsErrorWithCause() throws Exception {
        mvc.perform(get("/upload")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.header.resultCode").value("FILE_UPLOAD_ERROR"));

        ILoggingEvent event = only();
        assertThat(event.getLevel()).isEqualTo(Level.ERROR);
        assertThat(event.getFormattedMessage()).isEqualTo("서버 오류: FILE_UPLOAD_ERROR");
        assertThat(event.getThrowableProxy()).isNotNull();
        assertThat(event.getThrowableProxy().getCause().getClassName()).isEqualTo(IOException.class.getName());
    }

    @Test
    @DisplayName("외부 서비스 문제(504)는 WARN으로 남기고, 원인이 있으면 함께 남긴다")
    void externalWithCause_logsWarnWithCause() throws Exception {
        mvc.perform(get("/timeout")).andExpect(status().isGatewayTimeout());

        ILoggingEvent event = only();
        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getFormattedMessage()).isEqualTo("외부 서비스·설정 문제: AI_TIMEOUT");
        assertThat(event.getThrowableProxy()).isNotNull();
    }

    @Test
    @DisplayName("설정이 빠진 경우(503, 원인 없음)는 WARN 한 줄만 남긴다")
    void notConfigured_logsOneLine() throws Exception {
        mvc.perform(get("/not-configured")).andExpect(status().isServiceUnavailable());

        ILoggingEvent event = only();
        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getFormattedMessage()).isEqualTo("외부 서비스·설정 문제: AI_NOT_CONFIGURED");
        assertThat(event.getThrowableProxy()).isNull();
    }

    @Test
    @DisplayName("400번대는 지금처럼 업무 거절로 코드 이름만 INFO로 남긴다")
    void businessRejection_staysInfo() throws Exception {
        mvc.perform(get("/rejected")).andExpect(status().isBadRequest());

        ILoggingEvent event = only();
        assertThat(event.getLevel()).isEqualTo(Level.INFO);
        assertThat(event.getFormattedMessage()).isEqualTo("업무 거절: INVALID_AMOUNT");
        assertThat(event.getThrowableProxy()).isNull();
    }

    private ILoggingEvent only() {
        assertThat(appender.list).hasSize(1);
        return appender.list.get(0);
    }

    @RestController
    static class Failing {
        @GetMapping("/upload")
        void upload() {
            throw new InoutException(ErrorCode.FILE_UPLOAD_ERROR, new IOException("디스크가 가득 찼습니다"));
        }

        @GetMapping("/timeout")
        void timeout() {
            throw new InoutException(ErrorCode.AI_TIMEOUT, new java.util.concurrent.TimeoutException());
        }

        @GetMapping("/not-configured")
        void notConfigured() {
            throw new InoutException(ErrorCode.AI_NOT_CONFIGURED);
        }

        @GetMapping("/rejected")
        void rejected() {
            throw new InoutException(ErrorCode.INVALID_AMOUNT);
        }
    }
}
