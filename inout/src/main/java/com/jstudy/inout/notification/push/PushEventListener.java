package com.jstudy.inout.notification.push;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 저장된 알림을 휴대폰으로도 보낸다.
 * 바깥 서버의 응답을 기다리는 일이라 트랜잭션을 열지 않는다 (기다리는 동안 DB 연결을 쥐고 있지 않게).
 * 한 기기가 실패해도 나머지는 보내고, 실패해도 화면 안 알림은 이미 저장돼 있다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PushEventListener {

    private final PushSubscriptionRepository repository;
    private final PushKeys keys;
    private final PushClient client;
    private final ObjectMapper objectMapper;

    @Async("applicationTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPush(PushEvent event) {
        if (!keys.isReady() || event.linkByUser().isEmpty()) {
            return;
        }
        try {
            for (PushSubscription device : repository.findAllOfActiveUsers(event.linkByUser().keySet())) {
                send(device, event);
            }
        } catch (Exception e) {
            log.error("[휴대폰 알림] 보낼 기기를 찾지 못함", e);
        }
    }

    private void send(PushSubscription device, PushEvent event) {
        try {
            int status = client.send(device, toJson(event, event.linkByUser().get(device.getUserId())));
            if (status == 404 || status == 410) {
                repository.deleteById(device.getId());   // 기기에서 알림을 껐거나 브라우저를 지웠다
            } else if (status >= 300) {
                log.warn("[휴대폰 알림] 전송 거절: userId={}, status={}", device.getUserId(), status);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // 기기 주소를 아는 사람은 알림을 보낼 수 있어, 주소가 섞일 수 있는 예외 문구는 남기지 않는다
            log.warn("[휴대폰 알림] 전송 실패: userId={}, {}", device.getUserId(), e.getClass().getSimpleName());
        }
    }

    private String toJson(PushEvent event, String link) throws JsonProcessingException {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("title", event.title());
        body.put("message", event.message());
        body.put("link", link);
        return objectMapper.writeValueAsString(body);
    }
}
