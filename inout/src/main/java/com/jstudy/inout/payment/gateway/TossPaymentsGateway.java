package com.jstudy.inout.payment.gateway;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 토스페이먼츠 결제 승인·취소 API.
 * 인증은 "시크릿 키 + :"를 Base64로 바꾼 Basic 인증이다. 시크릿 키는 로그·응답에 남기지 않는다.
 */
@Slf4j
public class TossPaymentsGateway implements PaymentGateway {

    private static final String BASE_URL = "https://api.tosspayments.com/v1/payments";
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    /**
     * 4xx지만 "거절"로 볼 수 없는 응답. 같은 요청이 이미 처리됐거나 처리 중이라는 뜻이라, 돈이 움직였을 수 있다.
     * 거절로 보면 예치금을 되돌리거나 주문을 실패로 바꿔 실제 결제와 어긋난다 — 결과를 모르는 것으로 다룬다.
     * (토스 문서: 같은 멱등키 요청이 처리 중이면 409 IDEMPOTENT_REQUEST_PROCESSING)
     */
    static final Set<String> NOT_A_DECLINE = Set.of(
            "IDEMPOTENT_REQUEST_PROCESSING",
            "ALREADY_PROCESSED_PAYMENT", "ALREADY_PROCESSING_REQUEST",
            "ALREADY_CANCELED_PAYMENT", "ALREADY_REFUND_PAYMENT", "ALREADY_REFUNDING_PAYMENT",
            "DUPLICATED_REQUEST");

    private final String clientKey;
    private final String authorization;
    private final RestClient restClient;

    public TossPaymentsGateway(String clientKey, String secretKey) {
        this.clientKey = clientKey;
        this.authorization = "Basic " + Base64.getEncoder()
                .encodeToString((secretKey + ":").getBytes(StandardCharsets.UTF_8));
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        // 승인은 카드사까지 다녀오므로 오래 걸릴 수 있다 (토스 안내: 최대 60초)
        factory.setReadTimeout(60_000);
        this.restClient = RestClient.builder().baseUrl(BASE_URL).requestFactory(factory).build();
    }

    @Override
    public String clientKey() {
        return clientKey;
    }

    @Override
    @SuppressWarnings("unchecked")
    public PaymentApproval confirm(String paymentKey, String orderId, long amount) {
        Map<String, Object> body = call(() -> restClient.post().uri("/confirm")
                .header("Authorization", authorization)
                .header("Idempotency-Key", "confirm-" + orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("paymentKey", paymentKey, "orderId", orderId, "amount", amount))
                .retrieve()
                .body(Map.class));
        Map<String, Object> card = body.get("card") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        Map<String, Object> receipt = body.get("receipt") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        return new PaymentApproval(
                ((Number) body.getOrDefault("totalAmount", 0)).longValue(),
                (String) body.get("method"),
                (String) card.get("number"),
                parseTime((String) body.get("approvedAt")),
                (String) receipt.get("url"));
    }

    @Override
    @SuppressWarnings("unchecked")
    public PaymentCancelResult cancel(String paymentKey, String reason, Long cancelAmount, String idempotencyKey) {
        Map<String, Object> body = cancelAmount == null
                ? Map.of("cancelReason", reason)
                : Map.of("cancelReason", reason, "cancelAmount", cancelAmount);
        Map<String, Object> payment = call(() -> restClient.post().uri("/{paymentKey}/cancel", paymentKey)
                .header("Authorization", authorization)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class));
        // 응답은 결제 전체. 취소 기록(cancels)의 마지막이 방금 한 취소다
        Map<String, Object> last = Map.of();
        if (payment.get("cancels") instanceof java.util.List<?> cancels && !cancels.isEmpty()
                && cancels.get(cancels.size() - 1) instanceof Map<?, ?> m) {
            last = (Map<String, Object>) m;
        }
        return new PaymentCancelResult(parseTime((String) last.get("canceledAt")), (String) last.get("transactionKey"));
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<PaymentLookup> lookup(String paymentKey) {
        Map<String, Object> p = call(() -> restClient.get().uri("/{paymentKey}", paymentKey)
                .header("Authorization", authorization)
                .retrieve()
                .body(Map.class));
        Map<String, Object> card = p.get("card") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        Map<String, Object> receipt = p.get("receipt") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        long total = ((Number) p.getOrDefault("totalAmount", 0)).longValue();
        PaymentApproval approval = new PaymentApproval(total, (String) p.get("method"), (String) card.get("number"),
                p.get("approvedAt") == null ? null : parseTime((String) p.get("approvedAt")), (String) receipt.get("url"));
        List<PaymentLookup.Cancel> cancels = new ArrayList<>();
        if (p.get("cancels") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> c && !"FAILED".equals(c.get("cancelStatus"))) {
                    cancels.add(new PaymentLookup.Cancel(((Number) c.get("cancelAmount")).longValue(),
                            parseTime((String) c.get("canceledAt")), (String) c.get("transactionKey")));
                }
            }
        }
        return Optional.of(new PaymentLookup((String) p.get("orderId"), (String) p.get("status"), total,
                ((Number) p.getOrDefault("balanceAmount", 0)).longValue(), approval, List.copyOf(cancels)));
    }

    /**
     * 결제사가 분명히 거절했는가(돈이 움직이지 않음). 아니면 결과를 모르는 것으로 다룬다.
     * 4xx는 대부분 거절이지만 409와 "이미 처리됨·처리 중" 계열은 아니다. 429(요청 너무 많음)도 다시 해 보면 되므로 모름으로 둔다.
     */
    static boolean isDecline(int status, String code) {
        if (status == 409 || status == 429 || NOT_A_DECLINE.contains(code)) {
            return false;
        }
        return status >= 400 && status < 500;
    }

    /** 4xx는 대부분 결제사가 거절한 것(돈이 빠져나가지 않음), 5xx·연결 오류·이미 처리됨은 결과를 알 수 없는 것 ({@link #isDecline}) */
    @SuppressWarnings("unchecked")
    private Map<String, Object> call(java.util.function.Supplier<Map<String, Object>> request) {
        try {
            Map<String, Object> body = request.get();
            if (body == null) {
                throw new PaymentGatewayException("EMPTY_RESPONSE", "결제 서비스 응답이 비어 있습니다.", false);
            }
            return body;
        } catch (RestClientResponseException e) {
            HttpStatusCode status = e.getStatusCode();
            Map<String, Object> error = Map.of();
            try {
                error = e.getResponseBodyAs(Map.class);
            } catch (RuntimeException ignored) {
                // 오류 본문을 읽지 못해도 상태 코드로 판단한다
            }
            String code = error != null && error.get("code") != null ? String.valueOf(error.get("code")) : "HTTP_" + status.value();
            String message = error != null && error.get("message") != null ? String.valueOf(error.get("message")) : "결제를 처리하지 못했습니다.";
            log.warn("[카드 결제] 결제사 오류: status={}, code={}", status.value(), code);
            throw new PaymentGatewayException(code, message, isDecline(status.value(), code));
        } catch (RestClientException e) {
            log.warn("[카드 결제] 결제사 연결 실패: {}", e.getClass().getSimpleName());
            throw new PaymentGatewayException("NETWORK_ERROR", "결제 서비스에 연결하지 못했습니다.", false);
        }
    }

    private static LocalDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return LocalDateTime.now(SEOUL);
        }
        return OffsetDateTime.parse(value).atZoneSameInstant(SEOUL).toLocalDateTime();
    }
}
