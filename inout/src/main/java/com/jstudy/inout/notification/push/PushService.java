package com.jstudy.inout.notification.push;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.net.URI;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 휴대폰 알림을 받을 기기 등록·해제 */
@Service
@RequiredArgsConstructor
public class PushService {

    /**
     * 알림을 전달해 주는 브라우저 회사의 주소 (크롬·삼성 인터넷, 파이어폭스, 사파리, 엣지).
     * 이 주소는 사용자가 보내온 값이고 서버가 직접 접속하므로, 아무 주소나 받으면 서버를 시켜 내부망에 접속하게 만들 수 있다.
     */
    private static final List<String> ALLOWED_HOSTS = List.of(
            "fcm.googleapis.com", ".push.services.mozilla.com", ".push.apple.com", ".notify.windows.com");

    private final PushSubscriptionRepository repository;
    private final PushKeys keys;

    public String publicKey() {
        return keys.publicKey();
    }

    public void subscribe(Long userId, PushRequest.Subscribe request) {
        if (!isAllowed(request.endpoint())) {
            throw new InoutException(ErrorCode.INVALID_PUSH_SUBSCRIPTION);
        }
        repository.register(userId, request.endpoint(), request.p256dh(), request.auth());
    }

    public void unsubscribe(Long userId, String endpoint) {
        repository.deleteMine(userId, endpoint);
    }

    static boolean isAllowed(String endpoint) {
        try {
            URI uri = URI.create(endpoint);
            String host = uri.getHost();
            return "https".equals(uri.getScheme()) && host != null && uri.getUserInfo() == null && uri.getPort() == -1
                    && ALLOWED_HOSTS.stream().anyMatch(h -> h.startsWith(".") ? host.endsWith(h) : host.equals(h));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
