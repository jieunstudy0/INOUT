package com.jstudy.inout.payment.gateway;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.util.StringUtils;

/**
 * 결제사 고르기.
 * - toss.payments.secret-key가 있으면 토스페이먼츠
 * - 없으면 개발(dev·local)·테스트(test)에서만 가짜 결제. 운영에서 키가 빠졌다고 공짜 충전이 되면 안 되므로
 *   그 밖의 환경은 카드 충전을 막는다.
 */
@Slf4j
@Configuration
public class PaymentGatewayConfig {

    @Bean
    public PaymentGateway paymentGateway(Environment env,
                                         @Value("${toss.payments.client-key:}") String clientKey,
                                         @Value("${toss.payments.secret-key:}") String secretKey) {
        if (StringUtils.hasText(secretKey) && StringUtils.hasText(clientKey)) {
            log.info("[카드 결제] 토스페이먼츠로 결제합니다 ({}).", secretKey.startsWith("test_") ? "테스트 키" : "실제 키");
            return new TossPaymentsGateway(clientKey, secretKey);
        }
        if (env.acceptsProfiles(Profiles.of("dev", "local", "test"))) {
            log.info("[카드 결제] 결제 키가 없어 가짜 결제를 씁니다 (개발·테스트 전용).");
            return new FakePaymentGateway();
        }
        log.warn("[카드 결제] 결제 키가 없어 카드 충전을 막습니다.");
        return new DisabledPaymentGateway();
    }

    /** 키가 없는 운영 환경: 카드 충전을 시작하지 못하게 한다 */
    static class DisabledPaymentGateway implements PaymentGateway {
        @Override
        public String clientKey() {
            throw new InoutException(ErrorCode.PAYMENT_NOT_CONFIGURED);
        }

        @Override
        public PaymentApproval confirm(String paymentKey, String orderId, long amount) {
            throw new InoutException(ErrorCode.PAYMENT_NOT_CONFIGURED);
        }

        @Override
        public java.util.Optional<PaymentLookup> lookup(String paymentKey) {
            return java.util.Optional.empty();
        }

        /** 거절로 알린다: 카드 충전 취소 승인이 먼저 줄인 예치금을 되돌리게 (InoutException이면 '취소 중'에 멈춘다) */
        @Override
        public PaymentCancelResult cancel(String paymentKey, String reason, Long cancelAmount, String idempotencyKey) {
            throw new PaymentGatewayException("NOT_CONFIGURED", "카드 결제가 설정되지 않아 취소할 수 없습니다.", true);
        }
    }
}
