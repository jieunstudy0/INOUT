package com.jstudy.inout.delivery.service;

import com.jstudy.inout.notification.service.Notifier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.dto.DeliveryTrackingDto;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.entity.OrderRequest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DeliveryWaybillAndTrackingTest {

    @Mock
    private DeliveryRepository deliveryRepository;

    @Mock
    private Notifier notifier;

    @InjectMocks
    private DeliveryService deliveryService;

    @Test
    @DisplayName("운송장 Mock 발급 — CJ 형식(56 + 10자리) 저장")
    void generateWaybill_savesCjStyleNumber() {
        OrderRequest order = OrderRequest.builder().id(10L).build();
        Delivery delivery = Delivery.builder()
                .orderRequest(order)
                .status(DeliveryStatus.READY)
                .receiverName("홍길동")
                .receiverPhone("010")
                .destinationAddress("서울")
                .build();
        // id reflection not needed if we stub findByIdForUpdate returning this instance
        given(deliveryRepository.findByIdForUpdate(1L)).willReturn(Optional.of(delivery));

        DeliveryDto.DetailResponse result = deliveryService.generateWaybill(1L);

        assertThat(result.getTrackingNumber()).matches("^56\\d{10}$");
        assertThat(result.getCarrier()).isEqualTo("CJ대한통운");
        assertThat(delivery.getTrackingNumber()).isEqualTo(result.getTrackingNumber());
    }

    @Test
    @DisplayName("배송조회 — Mock 송장(초기 경과) 시 집화처리 1단계 타임라인")
    void track_returnsInitialMockTimelineForCjMockNumber() {
        DeliveryTrackingService service = new DeliveryTrackingService(deliveryRepository, "", "https://example.invalid");
        given(deliveryRepository.findAllByTrackingNumberWithOrder("561234567890"))
                .willReturn(List.of());

        DeliveryTrackingDto.TrackingResponse res = service.track("CJ대한통운", "561234567890");

        assertThat(res.isMockFallback()).isTrue();
        assertThat(res.getCurrentStatus()).isEqualTo("집화처리");
        assertThat(res.getEvents()).hasSize(1);
        assertThat(res.getEvents().get(0).getStatus()).isEqualTo("집화처리");
    }

    @Test
    @DisplayName("배송조회 — 이동 내역은 실제 배송 상태를 넘지 않는다: 발송 전이면 없음, 배송 중이면 배송출발까지, 완료면 완료한 때로 끝남")
    void track_mockTimelineFollowsDeliveryStatus() {
        LocalDateTime now = LocalDateTime.now();

        assertThat(track(DeliveryStatus.READY, null, null).getCurrentStatus()).isEqualTo("발송 전");
        assertThat(track(DeliveryStatus.READY, null, null).getEvents()).isEmpty();

        assertThat(statuses(track(DeliveryStatus.SHIPPING, now.minusHours(2), null))).containsExactly("집화처리");
        assertThat(statuses(track(DeliveryStatus.SHIPPING, now.minusHours(30), null))).containsExactly("집화처리", "간선수송");
        assertThat(statuses(track(DeliveryStatus.SHIPPING, now.minusDays(10), null)))
                .as("오래 지나도 배송 중이면 배송완료로 보이지 않는다").containsExactly("집화처리", "간선수송", "배송출발");

        LocalDateTime deliveredAt = now.minusHours(1);
        DeliveryTrackingDto.TrackingResponse quick = track(DeliveryStatus.COMPLETED, now.minusHours(30), deliveredAt);
        assertThat(statuses(quick)).containsExactly("집화처리", "간선수송", "배송완료");
        assertThat(quick.getEvents().get(2).getTime()).isEqualTo(deliveredAt);
        assertThat(quick.getEvents().get(2).getLocation()).isEqualTo("서울 마포구");
    }

    private DeliveryTrackingDto.TrackingResponse track(DeliveryStatus status, LocalDateTime shippedAt, LocalDateTime deliveredAt) {
        Delivery delivery = Delivery.builder().orderRequest(OrderRequest.builder().id(30L).build()).status(status)
                .receiverName("홍길동").receiverPhone("010").destinationAddress("서울 마포구")
                .trackingNumber("561234567891").shippedAt(shippedAt).deliveredAt(deliveredAt).build();
        given(deliveryRepository.findAllByTrackingNumberWithOrder("561234567891")).willReturn(List.of(delivery));
        return new DeliveryTrackingService(deliveryRepository, "", "https://example.invalid").track("CJ대한통운", "561234567891");
    }

    private static List<String> statuses(DeliveryTrackingDto.TrackingResponse res) {
        return res.getEvents().stream().map(DeliveryTrackingDto.TrackingEvent::getStatus).toList();
    }

    @Test
    @DisplayName("기존 구형 송장(CJ…) 백필 — CJ대한통운 + 56xxxxxxxxxx")
    void backfillMockWaybills_updatesLegacyCompleted() {
        OrderRequest order = OrderRequest.builder().id(20L).build();
        Delivery legacy = Delivery.builder()
                .orderRequest(order)
                .status(DeliveryStatus.COMPLETED)
                .receiverName("홍길동")
                .receiverPhone("010")
                .destinationAddress("서울")
                .trackingNumber("CJ1730000000000")
                .build();
        given(deliveryRepository.findAll()).willReturn(List.of(legacy));

        int updated = deliveryService.backfillMockWaybills();

        assertThat(updated).isEqualTo(1);
        assertThat(legacy.getCarrier()).isEqualTo("CJ대한통운");
        assertThat(legacy.getTrackingNumber()).matches("^56\\d{10}$");
    }
}
