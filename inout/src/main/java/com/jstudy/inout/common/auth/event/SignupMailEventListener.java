package com.jstudy.inout.common.auth.event;

import com.jstudy.inout.common.mail.config.MailComponent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 가입·비밀번호 재설정 메일을 커밋 뒤 별도 스레드에서 보낸다 (OrderNotificationEventListener와 같은 방식). */
@Slf4j
@Component
@RequiredArgsConstructor
public class SignupMailEventListener {

    private final MailComponent mailComponent;

    @Value("${app.mail.from-email:${spring.mail.username:noreply@inout.com}}")
    private String fromEmail;

    @Async("applicationTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void send(SignupMailEvent event) {
        try {
            // 실패하면 예외가 온다. 데모 주소라 보내지 않은 것은 MailComponent가 기록한다
            mailComponent.send(fromEmail, "INOUT", event.toEmail(), event.toName(), event.title(), event.contents());
        } catch (Exception e) {
            // 커밋 이후 경계: 메일 실패가 가입·승인·비밀번호 재설정 결과를 바꾸지 않게 로그만 남긴다
            log.error("[계정 메일] 발송 중 오류: title={}, message={}", event.title(), e.getMessage());
        }
    }
}
