package com.jstudy.inout.common.alert;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 슬랙의 정해진 채널로 글을 보낸다. 주소(웹훅)를 아는 사람은 누구나 보낼 수 있으므로 주소를 기록에 남기지 않는다. */
@Slf4j
@Component
public class SlackClient {

    private static final String SLACK = "https://hooks.slack.com/";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER).build();
    private final ObjectMapper json = new ObjectMapper();
    private final URI webhook;

    @Autowired
    public SlackClient(@Value("${slack.webhook-url:}") String url) {
        this(read(url.trim()));
    }

    SlackClient(URI webhook) {
        this.webhook = webhook;
    }

    public boolean isReady() {
        return webhook != null;
    }

    /** 보내지 못해도 예외를 던지지 않는다. ERROR로 남기면 그 기록을 다시 보내려 하므로 WARN으로 남긴다. */
    public void send(String text) {
        try {
            HttpRequest request = HttpRequest.newBuilder(webhook).timeout(TIMEOUT)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("text", text))))
                    .build();
            int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status != 200) {
                log.warn("[슬랙 알림] 보내지 못함: 응답 {}", status);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("[슬랙 알림] 보내지 못함: {}", e.getClass().getSimpleName());
        }
    }

    private static URI read(String url) {
        if (url.isEmpty()) {
            log.info("[슬랙 알림] 주소가 없어 보내지 않습니다.");
            return null;
        }
        try {
            if (url.startsWith(SLACK)) {
                return URI.create(url);
            }
        } catch (IllegalArgumentException ignored) {
            // 아래에서 함께 알린다. 예외에는 주소가 들어 있어 남기지 않는다
        }
        log.warn("[슬랙 알림] SLACK_WEBHOOK_URL이 {}로 시작하는 주소가 아니라 보내지 않습니다.", SLACK);
        return null;
    }
}
