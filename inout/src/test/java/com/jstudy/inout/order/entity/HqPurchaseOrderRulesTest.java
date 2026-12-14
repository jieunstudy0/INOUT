package com.jstudy.inout.order.entity;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.stock.entity.Vendor;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 본사 구매 발주 판별·입고 예정일·배송 정보는 OrderRequest 한 곳에서 정한다.
 * 예전에는 "모든 품목이 AI 제안이면 본사 구매"를 다섯 클래스가 각자 추측했고,
 * 입고 예정일은 협력사와 상관없이 승인일 + 3일, 협력사 이름은 고정값이었다.
 */
class HqPurchaseOrderRulesTest {

    private static final LocalDateTime APPROVED_AT = LocalDateTime.of(2026, 11, 25, 10, 0);

    @Test
    @DisplayName("종류를 적지 않은(예전) 발주는 매장 발주로 본다")
    void nullTypeIsStoreOrder() {
        OrderRequest legacy = OrderRequest.builder().orderType(null).build();
        assertThat(legacy.getOrderType()).isEqualTo(OrderType.STORE_ORDER);
        assertThat(legacy.isHqPurchase()).isFalse();
        assertThat(OrderRequest.builder().orderType(OrderType.HQ_PURCHASE).build().isHqPurchase()).isTrue();
    }

    @Test
    @DisplayName("입고 예정일 = 승인일 + 협력사 리드타임, 협력사가 없으면 기본 7일")
    void expectedInboundUsesVendorLeadTime() {
        Vendor cold = Vendor.builder().name("냉장사").leadTimeDays(2).build();
        assertThat(order(cold).expectedInboundAt()).isEqualTo(APPROVED_AT.plusDays(2));
        assertThat(order(null).expectedInboundAt()).isEqualTo(APPROVED_AT.plusDays(Vendor.DEFAULT_LEAD_TIME_DAYS));
    }

    @Test
    @DisplayName("승인할 때 배송 정보는 그 발주의 협력사 이름·연락처와 본사 창고 주소로 채운다")
    void snapshotUsesVendor() {
        Vendor beans = Vendor.builder().name("(주)한빛로스터리").phone("02-3141-0501").leadTimeDays(5).build();
        OrderRequest o = order(beans);
        o.prepareHqPurchaseSnapshot();
        assertThat(o.getReceiverName()).isEqualTo("(주)한빛로스터리");
        assertThat(o.getReceiverPhone()).isEqualTo("02-3141-0501");
        assertThat(o.getDestinationAddress()).isEqualTo(OrderRequest.HQ_INBOUND_ADDRESS);
        assertThat(o.getMemo()).contains("[공급처:(주)한빛로스터리]");

        OrderRequest noVendor = order(null);
        noVendor.prepareHqPurchaseSnapshot();
        assertThat(noVendor.getReceiverName()).isEqualTo(Vendor.DEFAULT_NAME);
    }

    private static OrderRequest order(Vendor vendor) {
        return OrderRequest.builder().orderType(OrderType.HQ_PURCHASE).vendor(vendor).processDate(APPROVED_AT)
                .receiverName("(AI 초안)").receiverPhone("미정").destinationAddress("미정 - 발주 확정 전 수정 필요")
                .memo("AI 자동 분석에 의해 생성된 발주 초안입니다.").build();
    }
}
