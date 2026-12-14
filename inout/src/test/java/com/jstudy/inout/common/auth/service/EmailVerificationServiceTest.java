package com.jstudy.inout.common.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.jstudy.inout.common.auth.entity.EmailVerification;
import com.jstudy.inout.common.auth.repository.EmailVerificationRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.mail.config.MailComponent;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 회원가입 이메일 인증: 번호는 10분·5번까지, 다시 받기는 60초에 한 번·1시간 5번, 확인 토큰은 30분 동안 한 번 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EmailVerificationServiceTest {

    @MockBean private MailComponent mailComponent;
    @Autowired private EmailVerificationService service;
    @Autowired private EmailVerificationRepository repository;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private MockMvc mockMvc;

    private final String email = "code-" + UUID.randomUUID().toString().substring(0, 8) + "@signup-test.com";

    @AfterEach
    void tearDown() {
        new TransactionTemplate(tm).executeWithoutResult(t -> repository.findByEmailForUpdate(email).ifPresent(repository::delete));
    }

    @Test
    @DisplayName("메일로 받은 번호를 확인하면 토큰이 나오고, 토큰은 한 번만 쓸 수 있다. 대소문자가 달라도 같은 이메일이다")
    void sendVerifyConsume() {
        service.sendCode(email);
        String code = mailedCode();
        assertThat(row().getCodeHash()).as("번호는 해시로만 저장").doesNotContain(code);

        String token = service.verifyCode(email.toUpperCase(), code);

        assertCode(() -> service.verifyCode(email, code), ErrorCode.EMAIL_CODE_EXPIRED); // 같은 번호를 두 번 쓸 수 없다
        assertCode(() -> service.consume(email, "다른사람토큰"), ErrorCode.EMAIL_NOT_VERIFIED);
        assertCode(() -> service.consume(email, null), ErrorCode.EMAIL_NOT_VERIFIED);
        service.consume(email, token);
        assertCode(() -> service.consume(email, token), ErrorCode.EMAIL_NOT_VERIFIED);
    }

    @Test
    @DisplayName("5번 틀리면 맞는 번호를 넣어도 거절된다 (예외가 나도 틀린 횟수가 저장된다)")
    void wrongFiveTimes() {
        service.sendCode(email);
        String code = mailedCode();
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 4; i++) {
            assertCode(() -> service.verifyCode(email, wrong), ErrorCode.EMAIL_CODE_INVALID);
        }
        assertCode(() -> service.verifyCode(email, wrong), ErrorCode.EMAIL_CODE_EXPIRED);
        assertCode(() -> service.verifyCode(email, code), ErrorCode.EMAIL_CODE_EXPIRED);
    }

    @Test
    @DisplayName("번호를 동시에 여러 개 넣어 봐도 틀린 횟수가 빠짐없이 세어진다")
    void concurrentGuesses() throws Exception {
        service.sendCode(email);
        String code = mailedCode();
        String wrong = code.equals("000000") ? "111111" : "000000";
        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    service.verifyCode(email, wrong);
                } catch (com.jstudy.inout.common.exception.InoutException ignored) {
                    // 틀린 번호라 항상 거절된다
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            f.get(20, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(row().getWrongCount()).isEqualTo(5);
        assertCode(() -> service.verifyCode(email, code), ErrorCode.EMAIL_CODE_EXPIRED);
    }

    @Test
    @DisplayName("10분이 지난 번호, 30분이 지난 토큰은 쓸 수 없다")
    void expired() {
        service.sendCode(email);
        String code = mailedCode();
        shift("sentAt", EmailVerification.CODE_VALID.plusSeconds(1));
        assertCode(() -> service.verifyCode(email, code), ErrorCode.EMAIL_CODE_EXPIRED);

        shift("sentAt", Duration.ofSeconds(-120)); // 다시 유효하게
        String token = service.verifyCode(email, code);
        shift("verifiedAt", EmailVerification.TOKEN_VALID.plusSeconds(1));
        assertCode(() -> service.consume(email, token), ErrorCode.EMAIL_NOT_VERIFIED);
    }

    @Test
    @DisplayName("다시 받기는 60초 뒤부터, 1시간에 5번까지. 새로 받으면 예전 확인은 무효가 되고 1시간이 지나면 다시 받을 수 있다")
    void resendLimits() {
        service.sendCode(email);
        assertCode(() -> service.sendCode(email), ErrorCode.EMAIL_CODE_TOO_SOON);
        String token = service.verifyCode(email, mailedCode());

        for (int i = 2; i <= EmailVerification.MAX_SENDS; i++) {
            shift("sentAt", EmailVerification.RESEND_WAIT.plusSeconds(1));
            service.sendCode(email);
        }
        assertCode(() -> service.consume(email, token), ErrorCode.EMAIL_NOT_VERIFIED);
        shift("sentAt", EmailVerification.RESEND_WAIT.plusSeconds(1));
        assertCode(() -> service.sendCode(email), ErrorCode.EMAIL_CODE_LIMIT);

        shift("windowStartedAt", EmailVerification.SEND_WINDOW.plusSeconds(1));
        service.sendCode(email);
        assertThat(row().getSendCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("하루 지난 인증은 지운다 (가입하지 않은 사람의 이메일을 남기지 않는다)")
    void deleteOld() {
        service.sendCode(email);
        service.deleteOld();
        assertThat(row()).isNotNull();
        shift("sentAt", Duration.ofHours(25));
        service.deleteOld();
        assertThat(row()).isNull();
    }

    @Test
    @DisplayName("API: 로그인하지 않아도 번호 받기·매장 목록을 쓸 수 있다. 너무 자주 요청하면 429")
    void api_isPublic() throws Exception {
        String body = "{\"email\":\"" + email + "\"}";
        mockMvc.perform(MockMvcRequestBuilders.post("/api/user/public/email-code").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(MockMvcResultMatchers.status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.post("/api/user/public/email-code").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(MockMvcResultMatchers.status().isTooManyRequests())
                .andExpect(MockMvcResultMatchers.jsonPath("$.header.resultCode").value("EMAIL_CODE_TOO_SOON"));
        mockMvc.perform(MockMvcRequestBuilders.get("/api/user/public/stores")).andExpect(MockMvcResultMatchers.status().isOk());
    }

    private String mailedCode() {
        ArgumentCaptor<String> contents = ArgumentCaptor.forClass(String.class);
        verify(mailComponent, timeout(5000).atLeastOnce()).send(anyString(), anyString(), eq(email), anyString(), anyString(), contents.capture());
        Matcher m = Pattern.compile(">(\\d{6})<").matcher(contents.getValue());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private EmailVerification row() {
        return new TransactionTemplate(tm).execute(t -> repository.findByEmailForUpdate(email).orElse(null));
    }

    private void shift(String field, Duration back) {
        new TransactionTemplate(tm).executeWithoutResult(t -> {
            EmailVerification v = repository.findByEmailForUpdate(email).orElseThrow();
            LocalDateTime base = back.isNegative() ? LocalDateTime.now() : (LocalDateTime) ReflectionTestUtils.getField(v, field);
            ReflectionTestUtils.setField(v, field, back.isNegative() ? base.plus(back) : base.minus(back));
        });
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).extracting("code").isEqualTo(code);
    }
}
