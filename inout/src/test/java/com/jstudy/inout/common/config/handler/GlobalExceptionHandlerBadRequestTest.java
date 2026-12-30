package com.jstudy.inout.common.config.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.util.List;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;

/**
 * 화면이 아닌 곳에서 주소를 잘못 부르면 500 "서버 오류"가 아니라 400(방식이 틀리면 405)으로 답하고,
 * 로그도 서버 오류가 아니라 INFO 한 줄로 남긴다. 사용자가 넣은 값은 로그에 남기지 않는다.
 * (배포 서버에서 /api/admin/inbound 를 stage 없이 부르면 500이 나던 문제)
 */
class GlobalExceptionHandlerBadRequestTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Sample())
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
    @DisplayName("꼭 필요한 값이 빠지면 400 BAD_REQUEST_FORMAT, 로그에는 칸 이름만")
    void missingParameter() throws Exception {
        mvc.perform(get("/list")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.header.resultCode").value("BAD_REQUEST_FORMAT"));
        assertInfo("잘못된 요청: BAD_REQUEST_FORMAT (stage)");
    }

    @Test
    @DisplayName("값의 형식이 틀리면(없는 단계 이름) 400이고, 넣은 값은 로그에 남기지 않는다")
    void typeMismatch() throws Exception {
        mvc.perform(get("/list").param("stage", "비밀값123")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.header.resultCode").value("BAD_REQUEST_FORMAT"));
        assertInfo("잘못된 요청: BAD_REQUEST_FORMAT (stage)");
        assertThat(appender.list.get(0).getFormattedMessage()).doesNotContain("비밀값123");
    }

    @Test
    @DisplayName("본문 JSON이 깨지면 400")
    void unreadableBody() throws Exception {
        mvc.perform(post("/save").contentType(MediaType.APPLICATION_JSON).content("{\"name\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.header.resultCode").value("BAD_REQUEST_FORMAT"));
        assertInfo("잘못된 요청: BAD_REQUEST_FORMAT (본문)");
    }

    @Test
    @DisplayName("파일 칸이 빠지면 400")
    void missingPart() throws Exception {
        mvc.perform(multipart("/upload")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.header.resultCode").value("BAD_REQUEST_FORMAT"));
        assertInfo("잘못된 요청: BAD_REQUEST_FORMAT (file)");
    }

    @Test
    @DisplayName("허용하지 않는 방식으로 부르면 405 METHOD_NOT_ALLOWED")
    void methodNotAllowed() throws Exception {
        mvc.perform(delete("/list")).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.header.resultCode").value("METHOD_NOT_ALLOWED"));
        assertInfo("잘못된 요청: METHOD_NOT_ALLOWED (DELETE)");
    }

    @Test
    @DisplayName("본문 종류가 다르거나 파일 요청이 깨지면 400")
    void unsupportedContentType() throws Exception {
        mvc.perform(post("/save").contentType(MediaType.TEXT_XML).content("<a/>")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.header.resultCode").value("BAD_REQUEST_FORMAT"));
        assertInfo("잘못된 요청: BAD_REQUEST_FORMAT (본문)");

        mvc.perform(get("/broken-upload")).andExpect(status().isBadRequest());
        assertThat(appender.list).extracting(ILoggingEvent::getLevel).containsOnly(Level.INFO);
    }

    @Test
    @DisplayName("우리가 줄 수 없는 형식의 답을 요구해도 서버 오류로 남기지 않는다")
    void notAcceptable() throws Exception {
        mvc.perform(get("/json").accept(MediaType.TEXT_XML)).andExpect(status().is4xxClientError());
        assertThat(appender.list).extracting(ILoggingEvent::getLevel).doesNotContain(Level.ERROR);
    }

    @Test
    @DisplayName("답을 받는 도중에 창을 닫은 것은 서버 오류로 남기지 않는다")
    void clientDisconnected() throws Exception {
        mvc.perform(get("/disconnected"));
        assertThat(appender.list).isEmpty();
    }

    private void assertInfo(String message) {
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getLevel()).isEqualTo(Level.INFO);
        assertThat(appender.list.get(0).getFormattedMessage()).isEqualTo(message);
    }

    enum Stage { REQUESTED, DONE }

    record Body(String name) {}

    @RestController
    static class Sample {
        @GetMapping("/list")
        String list(@RequestParam(name = "stage") List<Stage> stages) {
            return "ok";
        }

        @GetMapping("/json")
        Body json() {
            return new Body("a");
        }

        @GetMapping("/broken-upload")
        String brokenUpload() {
            throw new MultipartException("Failed to parse multipart servlet request");
        }

        @GetMapping("/disconnected")
        String disconnected() throws IOException {
            throw new ClientAbortException("Broken pipe");
        }

        @PostMapping("/save")
        String save(@RequestBody Body body) {
            return "ok";
        }

        @PostMapping("/upload")
        String upload(@RequestPart(name = "file") MultipartFile file) {
            return "ok";
        }
    }
}
