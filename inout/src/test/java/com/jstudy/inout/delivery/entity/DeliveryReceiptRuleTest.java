package com.jstudy.inout.delivery.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 직원 배송 조회의 [수령 확인하기] 버튼은 수령 확인 목록과 같은 규칙으로 보여야 한다 */
class DeliveryReceiptRuleTest {

    private final LocalDateTime now = LocalDateTime.of(2026, 11, 26, 12, 0);

    @Test
    @DisplayName("배송 준비 중이면 아직 받을 수 없다")
    void ready() {
        assertThat(delivery(DeliveryStatus.READY, null).awaitsStoreReceipt(now)).isFalse();
    }

    @Test
    @DisplayName("배송 중이면 받을 수 있다")
    void shipping() {
        assertThat(delivery(DeliveryStatus.SHIPPING, null).awaitsStoreReceipt(now)).isTrue();
    }

    @Test
    @DisplayName("배송 완료 후 14일 안이면 받을 수 있고, 지나면 받을 수 없다")
    void completedWindow() {
        LocalDateTime edge = now.minusDays(Delivery.RECEIPT_WINDOW_DAYS);
        assertThat(delivery(DeliveryStatus.COMPLETED, edge).awaitsStoreReceipt(now)).isTrue();
        assertThat(delivery(DeliveryStatus.COMPLETED, edge.minusMinutes(1)).awaitsStoreReceipt(now)).isFalse();
    }

    @Test
    @DisplayName("이미 수령 확인했으면 받을 수 없다")
    void alreadyReceived() {
        Delivery d = delivery(DeliveryStatus.SHIPPING, null);
        d.confirmReceipt(null, now);
        assertThat(d.awaitsStoreReceipt(now)).isFalse();
    }

    @Test
    @DisplayName("이미 받았어도 본사가 부족분을 보충 발송했으면 다시 받을 수 있고, 받고 나면 끝난다")
    void resendPending() {
        Delivery d = delivery(DeliveryStatus.COMPLETED, now.minusDays(30));
        d.confirmReceipt(null, now.minusDays(30));
        d.startResend(now);
        assertThat(d.awaitsStoreReceipt(now)).as("14일이 지났어도 보충분은 받는다").isTrue();

        d.finishResend();
        assertThat(d.awaitsStoreReceipt(now)).isFalse();
    }

    private static Delivery delivery(DeliveryStatus status, LocalDateTime deliveredAt) {
        return Delivery.builder().status(status).deliveredAt(deliveredAt).build();
    }
}
