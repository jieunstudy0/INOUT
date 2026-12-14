package com.jstudy.inout.common.auth.service;

import com.jstudy.inout.common.auth.entity.EmailVerification;
import com.jstudy.inout.common.auth.event.SignupMailEvent;
import com.jstudy.inout.common.auth.repository.EmailVerificationRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원가입 이메일 인증: 번호 받기 → 번호 확인(토큰 발급) → 가입할 때 토큰 사용.
 *
 * <p>번호를 확인한 사람에게만 토큰을 주고 가입할 때 그 토큰을 받는다. "이 이메일은 인증됨"만 저장하면
 * 본인이 인증한 사이에 다른 사람이 그 이메일로 가입할 수 있기 때문이다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailVerificationRepository repository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public void sendCode(String rawEmail) {
        String email = normalize(rawEmail);
        LocalDateTime now = LocalDateTime.now();
        // 1) 검사
        if (userRepository.existsByEmail(email)) {
            throw new InoutException(ErrorCode.DUPLICATE_EMAIL);
        }
        Optional<EmailVerification> existing = repository.findByEmailForUpdate(email);
        existing.ifPresent(v -> {
            long wait = v.secondsUntilResend(now);
            if (wait > 0) {
                throw new InoutException(ErrorCode.EMAIL_CODE_TOO_SOON, "인증번호를 방금 보냈습니다. " + wait + "초 뒤에 다시 요청해 주세요.");
            }
            if (v.isSendLimitReached(now)) {
                throw new InoutException(ErrorCode.EMAIL_CODE_LIMIT);
            }
        });

        // 2) 반영
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        String hash = passwordEncoder.encode(code);
        if (existing.isPresent()) {
            existing.get().issue(hash, now);
        } else {
            try {
                repository.saveAndFlush(new EmailVerification(email, hash, now));
            } catch (DataIntegrityViolationException e) {
                // 같은 이메일로 처음 요청이 동시에 들어온 경우: 먼저 저장된 쪽만 메일을 보낸다
                throw new InoutException(ErrorCode.EMAIL_CODE_TOO_SOON);
            }
        }
        eventPublisher.publishEvent(new SignupMailEvent(email, email, "[INOUT] 이메일 인증번호", // 제목은 발송 실패 로그에 남으므로 번호를 넣지 않는다
                "회원가입 화면에 아래 인증번호를 입력해 주세요.<br><br><b style=\"font-size:24px;letter-spacing:4px\">" + code + "</b><br><br>"
                        + EmailVerification.CODE_VALID.toMinutes() + "분 안에 입력해야 합니다. 본인이 요청하지 않았다면 이 메일을 무시해 주세요."));
    }

    /**
     * @return 가입할 때 보낼 토큰
     */
    @Transactional(noRollbackFor = InoutException.class) // 틀린 횟수는 예외를 던져도 저장되어야 한다
    public String verifyCode(String rawEmail, String code) {
        LocalDateTime now = LocalDateTime.now();
        EmailVerification v = repository.findByEmailForUpdate(normalize(rawEmail))
                .filter(found -> found.isCodeUsable(now))
                .orElseThrow(() -> new InoutException(ErrorCode.EMAIL_CODE_EXPIRED));
        if (!passwordEncoder.matches(code, v.getCodeHash())) {
            int left = v.recordWrong();
            throw left > 0
                    ? new InoutException(ErrorCode.EMAIL_CODE_INVALID, "인증번호가 맞지 않습니다. (" + left + "번 더 입력할 수 있습니다)")
                    : new InoutException(ErrorCode.EMAIL_CODE_EXPIRED, "인증번호를 " + EmailVerification.MAX_WRONG + "번 틀렸습니다. 인증번호를 다시 받아 주세요.");
        }
        String token = UUID.randomUUID().toString();
        v.verify(passwordEncoder.encode(token), now);
        return token;
    }

    /** 가입할 때 토큰을 쓴다. 가입 트랜잭션 안에서 지우므로, 가입이 실패하면 인증도 그대로 남아 다시 누를 수 있다 */
    @Transactional
    public void consume(String rawEmail, String token) {
        EmailVerification v = repository.findByEmailForUpdate(normalize(rawEmail))
                .filter(found -> found.isTokenUsable(LocalDateTime.now()))
                .filter(found -> token != null && passwordEncoder.matches(token, found.getTokenHash()))
                .orElseThrow(() -> new InoutException(ErrorCode.EMAIL_NOT_VERIFIED));
        repository.delete(v);
    }

    /** 가입하지 않고 나간 사람의 이메일을 남겨 두지 않는다: 매일 새벽, 하루 지난 인증을 지운다 */
    @Scheduled(cron = "0 10 4 * * *", zone = "Asia/Seoul")
    @Transactional
    public void deleteOld() {
        int deleted = repository.deleteSentBefore(LocalDateTime.now().minusDays(1));
        if (deleted > 0) {
            log.info("[이메일 인증] 지난 인증 {}건 삭제", deleted);
        }
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
