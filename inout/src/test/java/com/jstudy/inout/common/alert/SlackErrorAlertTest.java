package com.jstudy.inout.common.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jstudy.inout.common.config.filter.MdcLoggingFilter;
import com.jstudy.inout.common.config.handler.GlobalExceptionHandler;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

class SlackErrorAlertTest {

    private final List<String> sent = new CopyOnWriteArrayList<>();
    private Instant now = Instant.parse("2026-12-30T01:00:00Z");
    private final SlackErrorAlert alert = new SlackErrorAlert(true, sent::add, () -> now, null);

    @AfterEach
    void tearDown() throws InterruptedException {
        alert.stop();
    }

    @Test
    @DisplayName("예상하지 못한 오류는 위치와 요청 번호를 알리고, 정상 거절은 알리지 않는다")
    void onlyServerErrorsAreSent() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new BrokenController())
                .setControllerAdvice(new GlobalExceptionHandler()).addFilters(new MdcLoggingFilter()).build();

        mvc.perform(get("/orders/17/reject"));
        assertThat(sent).isEmpty();

        mvc.perform(get("/orders/hong@test.com/break").header("X-Trace-Id", "abc<!channel>123"));
        assertThat(sent).singleElement().satisfies(text -> assertThat(text)
                .contains("IllegalStateException", "BrokenController.fail:", "GET /orders/…/break", "abcchannel123")
                .doesNotContain("hong", "010-1234-5678", "<!"));
    }

    @Test
    @DisplayName("기록에 채워 넣은 값은 보내지 않는다")
    void argumentsAreNotSent() {
        error("메일 발송 실패: email={}", "hong@test.com");

        assertThat(sent).singleElement().satisfies(text -> assertThat(text).contains("메일 발송 실패: email=…").doesNotContain("hong"));
    }

    @Test
    @DisplayName("같은 오류는 한 번만 바로 보내고, 10분 뒤에 더 난 횟수를 보낸다")
    void sameErrorsAreGrouped() {
        for (int i = 0; i < 38; i++) {
            error("결제 취소 실패: orderId={}", i);
        }
        assertThat(sent).hasSize(1);

        after(Duration.ofMinutes(9));
        assertThat(sent).hasSize(1);
        after(Duration.ofMinutes(1));
        assertThat(sent).hasSize(2).last().asString().contains("37번 더", "결제 취소 실패");

        after(SlackErrorAlert.WINDOW);   // 그 뒤로 조용했으면 더 보내지 않고, 다시 나면 바로 알린다
        assertThat(sent).hasSize(2);
        error("결제 취소 실패: orderId={}", 99);
        assertThat(sent).hasSize(3);
    }

    @Test
    @DisplayName("서로 다른 오류가 쏟아져도 정해진 개수까지만 보내고 나머지는 묶는다")
    void manyKindsAreCapped() {
        for (int i = 0; i < 100; i++) {
            error("오류 " + i);
        }
        assertThat(sent).hasSize(SlackErrorAlert.MAX_KINDS + 1).last().asString().contains("그 밖의 오류");
    }

    @Test
    @DisplayName("WARN과, 우리가 처리하는 라이브러리의 ERROR는 알리지 않는다")
    void otherLogsAreIgnored() {
        LoggerFactory.getLogger("com.jstudy.inout.test").warn("업무 거절");
        LoggerFactory.getLogger("org.hibernate.engine.jdbc.spi.SqlExceptionHelper").error("Duplicate entry");
        assertThat(sent).isEmpty();
    }

    @Test
    @DisplayName("끄면 더 보내지 않는다")
    void stoppedAlertSendsNothing() throws InterruptedException {
        alert.stop();
        error("꺼진 뒤의 오류");
        assertThat(sent).isEmpty();
    }

    @Test
    @DisplayName("슬랙이 받는 모양으로 보내고, 슬랙이 거절하거나 멈춰 있어도 예외를 던지지 않는다")
    void clientPostsJson() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            received.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(received.size() == 1 ? 200 : 500, -1);
            exchange.close();
        });
        server.start();
        SlackClient client = new SlackClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
        client.send("오류 \"따옴표\"\n둘째 줄");
        client.send("거절");
        server.stop(0);
        client.send("연결 안 됨");

        assertThat(received).containsExactly("{\"text\":\"오류 \\\"따옴표\\\"\\n둘째 줄\"}", "{\"text\":\"거절\"}");
        assertThat(sent).isEmpty();   // 보내지 못한 기록이 다시 알림이 되지 않는다
    }

    @Test
    @DisplayName("주소가 없거나 슬랙 주소가 아니면 켜지 않는다")
    void onlySlackAddressIsAccepted() {
        assertThat(new SlackClient("").isReady()).isFalse();
        assertThat(new SlackClient("https://example.com/hook").isReady()).isFalse();
        assertThat(new SlackClient("https://hooks.slack.com/services/T/B/ x").isReady()).isFalse();
        assertThat(new SlackClient(" https://hooks.slack.com/services/T/B/x ").isReady()).isTrue();
    }

    private void after(Duration time) {
        now = now.plus(time);
        alert.sendRepeats();
    }

    private static void error(String message, Object... args) {
        LoggerFactory.getLogger("com.jstudy.inout.test").error(message, args);
    }

    @RestController
    static class BrokenController {
        @GetMapping("/orders/{id}/reject")
        String reject(@PathVariable String id) {
            throw new InoutException(ErrorCode.BAD_REQUEST_FORMAT);
        }

        @GetMapping("/orders/{id}/break")
        String fail(@PathVariable String id) {
            throw new IllegalStateException("전화번호 010-1234-5678");
        }
    }
}
