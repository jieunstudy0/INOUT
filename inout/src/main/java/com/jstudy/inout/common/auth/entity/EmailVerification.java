package com.jstudy.inout.common.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 가입 전 이메일 인증. 이메일마다 한 줄이고, 가입이 끝나면 지운다.
 * 인증번호와 확인 토큰은 해시로만 저장한다 (DB를 보더라도 남의 인증을 쓸 수 없게).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "email_verification")
public class EmailVerification {

    public static final Duration CODE_VALID = Duration.ofMinutes(10);
    public static final Duration TOKEN_VALID = Duration.ofMinutes(30);
    public static final Duration RESEND_WAIT = Duration.ofSeconds(60);
    public static final Duration SEND_WINDOW = Duration.ofHours(1);
    public static final int MAX_SENDS = 5;
    public static final int MAX_WRONG = 5;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "email_verification_id")
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    /** 확인이 끝나면 비운다 (같은 번호를 두 번 쓸 수 없다) */
    @Column(name = "code_hash", length = 100)
    private String codeHash;

    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt;

    @Column(name = "wrong_count", nullable = false)
    private int wrongCount;

    @Column(name = "window_started_at", nullable = false)
    private LocalDateTime windowStartedAt;

    @Column(name = "send_count", nullable = false)
    private int sendCount;

    @Column(name = "token_hash", length = 100)
    private String tokenHash;

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    public EmailVerification(String email, String codeHash, LocalDateTime now) {
        this.email = email;
        this.windowStartedAt = now;
        issue(codeHash, now);
    }

    /** 다시 받기까지 남은 초. 0이면 바로 보낼 수 있다 */
    public long secondsUntilResend(LocalDateTime now) {
        return Math.max(0, Duration.between(now, sentAt.plus(RESEND_WAIT)).toSeconds());
    }

    public boolean isSendLimitReached(LocalDateTime now) {
        return sendCount >= MAX_SENDS && now.isBefore(windowStartedAt.plus(SEND_WINDOW));
    }

    /** 새 인증번호. 예전 번호와 예전 확인은 쓸 수 없게 된다 */
    public void issue(String codeHash, LocalDateTime now) {
        if (!now.isBefore(windowStartedAt.plus(SEND_WINDOW))) {
            this.windowStartedAt = now;
            this.sendCount = 0;
        }
        this.codeHash = codeHash;
        this.sentAt = now;
        this.sendCount++;
        this.wrongCount = 0;
        this.tokenHash = null;
        this.verifiedAt = null;
    }

    public boolean isCodeUsable(LocalDateTime now) {
        return codeHash != null && wrongCount < MAX_WRONG && now.isBefore(sentAt.plus(CODE_VALID));
    }

    /** @return 더 틀려도 되는 횟수 */
    public int recordWrong() {
        this.wrongCount++;
        return MAX_WRONG - wrongCount;
    }

    public void verify(String tokenHash, LocalDateTime now) {
        this.codeHash = null;
        this.tokenHash = tokenHash;
        this.verifiedAt = now;
    }

    public boolean isTokenUsable(LocalDateTime now) {
        return tokenHash != null && now.isBefore(verifiedAt.plus(TOKEN_VALID));
    }
}
