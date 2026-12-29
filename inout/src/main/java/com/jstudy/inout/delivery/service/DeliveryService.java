package com.jstudy.inout.delivery.service;

import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.util.SearchKeyword;
import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DeliveryService {

    public static final String CARRIER_CJ = "CJ대한통운";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일");

    private final DeliveryRepository deliveryRepository;
    private final Notifier notifier;
    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * 본사 처리가 끝난 매장 발주의 배송을 만든다. 일부 품목만 승인한 발주도 만든다 —
     * 예전에는 모두 승인했을 때만 만들어, 일부만 승인하면 본사 재고는 빠졌는데 보낼 배송이 없었다.
     */
    @Transactional
    public void createDeliveryIfAbsentForCompletedOrder(OrderRequest order) {
        if (order == null || order.getId() == null) {
            return;
        }
        if (!order.getStatus().isHqApproved() && !order.isPartialDecided()) {
            return;
        }
        if (deliveryRepository.findByOrderRequest_Id(order.getId()).isPresent()) {
            return;
        }
        if (!StringUtils.hasText(order.getReceiverName())
                || !StringUtils.hasText(order.getReceiverPhone())
                || !StringUtils.hasText(order.getDestinationAddress())) {
            throw new InoutException(ErrorCode.ORDER_SHIPPING_SNAPSHOT_MISSING);
        }
        Delivery delivery = Delivery.builder()
                .orderRequest(order)
                .receiverName(order.getReceiverName().trim())
                .receiverPhone(order.getReceiverPhone().trim())
                .destinationAddress(order.getDestinationAddress().trim())
                .build();
        deliveryRepository.save(delivery);
    }

    public Page<DeliveryDto.ListItem> getDeliveryList(DeliveryStatus status, Pageable pageable) {
        return getDeliveryList(status, null, pageable);
    }

    /**
     * 본사 배송 목록. keyword가 있으면 주문번호(앞의 # 무시)·수령인·운송장 번호·연락처로 찾는다.
     */
    public Page<DeliveryDto.ListItem> getDeliveryList(DeliveryStatus status, String keyword, Pageable pageable) {
        SearchKeyword search = SearchKeyword.of(keyword);
        if (!search.isEmpty()) {
            return deliveryRepository.searchWithOrder(status, search.id(), search.pattern(), pageable)
                    .map(DeliveryDto::toHqListItem);
        }
        Page<Delivery> page = (status != null)
                ? deliveryRepository.findByStatusWithOrder(status, pageable)
                : deliveryRepository.findAllWithOrder(pageable);
        return page.map(DeliveryDto::toHqListItem);
    }

    public Page<DeliveryDto.ListItem> getStoreDeliveryList(Long storeId, DeliveryStatus status, Pageable pageable) {
        Page<Delivery> page = (status != null)
                ? deliveryRepository.findByStoreIdAndStatusWithOrder(storeId, status, pageable)
                : deliveryRepository.findByStoreIdWithOrder(storeId, pageable);
        return page.map(DeliveryDto::toListItem);
    }

    public DeliveryDto.DetailResponse getDeliveryByOrderId(Long orderId) {
        Delivery delivery = deliveryRepository.findByOrderRequest_Id(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));
        return DeliveryDto.from(delivery);
    }

    /**
     * 택배사 연동 Mock 운송장 발급.
     * 외부 연동 지연을 모방한 후 CJ 형식(56 + 10자리) 송장번호를 저장한다.
     */
    @Transactional
    public DeliveryDto.DetailResponse generateWaybill(Long deliveryId) {
        try {
            Thread.sleep(1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InoutException(ErrorCode.WAYBILL_INTERRUPTED, e);
        }

        Delivery delivery = deliveryRepository.findByIdForUpdate(deliveryId)
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));

        if (delivery.getStatus() != DeliveryStatus.READY) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "배송 준비 상태에서만 운송장 발급이 가능합니다.");
        }

        String trackingNumber = generateCjStyleTrackingNumber();
        delivery.assignWaybill(CARRIER_CJ, trackingNumber);
        log.info("[운송장 Mock 발급] deliveryId={}, trackingNumber={}", deliveryId, trackingNumber);
        return DeliveryDto.from(delivery);
    }

    private String generateCjStyleTrackingNumber() {
        StringBuilder sb = new StringBuilder("56");
        for (int i = 0; i < 10; i++) {
            sb.append(secureRandom.nextInt(10));
        }
        return sb.toString();
    }

    /**
     * 협력사가 입고 요청을 수락했거나 공장이 출고하면 → 본사 중앙창고 입고 배송을 만들고 '배송 중'으로 둔다.
     * 일부 품목만 승인한 발주(PARTIAL)도 만든다. 예전에는 승인 완료(APPROVED)일 때만 배송을 만들어,
     * 일부만 승인하면 다음 단계가 "배송 정보를 찾을 수 없습니다"로 실패했다.
     * 도착하면 [입고 완료]({@code HqInboundService.receive})에서 본사 재고가 늘어난다.
     */
    @Transactional
    public void startHqInbound(OrderRequest order) {
        if (order == null || order.getId() == null) {
            return;
        }
        // 공장은 [공장 출고] 전, 협력사는 [수락] 전에는 오고 있는 물건이 없다 — 어느 길로 불려도 배송을 만들지 않는다
        if (!order.isReadyToShipToHq()) {
            return;
        }
        Delivery delivery = deliveryRepository.findByOrderRequest_Id(order.getId()).orElse(null);
        if (delivery == null) {
            if (!StringUtils.hasText(order.getReceiverName())
                    || !StringUtils.hasText(order.getReceiverPhone())
                    || !StringUtils.hasText(order.getDestinationAddress())) {
                throw new InoutException(ErrorCode.ORDER_SHIPPING_SNAPSHOT_MISSING);
            }
            delivery = deliveryRepository.save(Delivery.builder()
                    .orderRequest(order)
                    .receiverName(order.getReceiverName().trim())
                    .receiverPhone(order.getReceiverPhone().trim())
                    .destinationAddress(order.getDestinationAddress().trim())
                    .build());
        }
        if (delivery.getStatus() == DeliveryStatus.READY) {
            delivery.startShipping(CARRIER_CJ, generateCjStyleTrackingNumber(), LocalDateTime.now());
        }
    }

    /**
     * 기존 SHIPPING/COMPLETED 배송의 구형 송장(CJ…)·미설정 택배사를
     * CJ대한통운 + 56xxxxxxxxxx Mock 형식으로 일괄 정규화한다.
     */
    @Transactional
    public int backfillMockWaybills() {
        int updated = 0;
        for (Delivery delivery : deliveryRepository.findAll()) {
            if (delivery.getStatus() == DeliveryStatus.READY) {
                continue;
            }
            boolean needsCarrier = !StringUtils.hasText(delivery.getCarrier());
            boolean needsNumber = !StringUtils.hasText(delivery.getTrackingNumber())
                    || !delivery.getTrackingNumber().matches("^56\\d{10}$");
            if (!needsCarrier && !needsNumber) {
                continue;
            }
            String trackingNumber = needsNumber
                    ? generateCjStyleTrackingNumber()
                    : delivery.getTrackingNumber().trim();
            delivery.assignWaybill(CARRIER_CJ, trackingNumber);
            updated++;
        }
        if (updated > 0) {
            log.info("[운송장 Mock 백필] {}건을 CJ대한통운/56xxxxxxxxxx 형식으로 갱신했습니다.", updated);
        }
        return updated;
    }

    @Transactional
    public DeliveryDto.DetailResponse startShipping(
            Long orderId, DeliveryDto.StartShippingRequest request) {

        if (request == null || request.getTrackingNumber() == null
                || request.getTrackingNumber().trim().isEmpty()) {
            throw new InoutException(ErrorCode.INVALID_TRACKING_NUMBER);
        }

        LocalDateTime shippedAt = request.getShippedAt() != null
                ? request.getShippedAt() : LocalDateTime.now();

        Delivery delivery = deliveryRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));

        if (delivery.getStatus() != DeliveryStatus.READY) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "배송 준비 상태에서만 배송 시작이 가능합니다.");
        }

        String carrier = StringUtils.hasText(delivery.getCarrier()) ? delivery.getCarrier() : CARRIER_CJ;
        delivery.startShipping(carrier, request.getTrackingNumber().trim(), shippedAt);
        delivery.changeExpectedDate(checkExpectedDate(request.getExpectedDate(), shippedAt.toLocalDate()));
        notifyShipped(delivery);
        return DeliveryDto.from(delivery);
    }

    /** 배송이 늦어지거나 날짜를 잘못 적었을 때 본사가 도착 예정일을 고친다. 바뀌면 매장에 알린다. */
    @Transactional
    public DeliveryDto.DetailResponse changeExpectedDate(Long orderId, LocalDate expectedDate) {
        Delivery delivery = deliveryRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));
        if (delivery.getStatus() != DeliveryStatus.SHIPPING || delivery.getOrderRequest().isHqPurchase()) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "매장으로 배송 중일 때만 도착 예정일을 바꿀 수 있습니다.");
        }
        checkExpectedDate(expectedDate, LocalDate.now());
        if (!expectedDate.equals(delivery.getExpectedDate())) {
            delivery.changeExpectedDate(expectedDate);
            notifyStore(delivery, NotificationType.DELIVERY_SHIPPED,
                    "발주 #" + orderId + " 도착 예정일이 " + expectedDate.format(DAY) + "로 바뀌었습니다",
                    "그때까지 쓸 재고가 충분한지 확인해 주세요.");
        }
        return DeliveryDto.from(delivery);
    }

    private static LocalDate checkExpectedDate(LocalDate date, LocalDate from) {
        if (date != null && (date.isBefore(from) || date.isAfter(from.plusDays(Delivery.EXPECTED_DATE_MAX_DAYS)))) {
            throw new InoutException(ErrorCode.INVALID_EXPECTED_DATE);
        }
        return date;
    }

    /** 배송이 출발하면 매장에 알린다. 도착하면 수령 확인을 눌러야 매장 재고가 늘어난다. */
    private void notifyShipped(Delivery delivery) {
        LocalDate expected = delivery.getExpectedDate();
        notifyStore(delivery, NotificationType.DELIVERY_SHIPPED,
                "발주 #" + delivery.getOrderRequest().getId() + " 배송이 출발했습니다",
                (expected == null ? "" : expected.format(DAY) + " 도착 예정입니다. ") + "물건이 도착하면 [수령 확인]에서 받은 수량을 확인해 주세요.");
    }

    /** 배송이 도착하면 매장에 알린다. 이미 수령 확인한 배송은 부르지 않는다. */
    private void notifyArrived(Delivery delivery) {
        notifyStore(delivery, NotificationType.DELIVERY_ARRIVED,
                "발주 #" + delivery.getOrderRequest().getId() + " 배송이 도착했습니다",
                "받은 수량을 확인하면 매장 재고에 반영됩니다.");
    }

    /** 발주한 직원과 그 매장 점주에게. 누르면 수령 확인 화면이 열린다 */
    private void notifyStore(Delivery delivery, NotificationType type, String title, String message) {
        var requester = delivery.getOrderRequest().getRequestUser();
        String receipt = "/receipts/" + delivery.getOrderRequest().getId();
        if (requester.getStore() == null) {
            notifier.send(type, title, message, null,
                    Target.user(requester.getId(), "/emp" + receipt));
            return;
        }
        notifier.send(type, title, message, null,
                Target.user(requester.getId(), "/emp" + receipt),
                Target.storeOwners(requester.getStore().getId(), "/owner" + receipt));
    }

    @Transactional
    public DeliveryDto.DetailResponse completeDelivery(
            Long orderId, DeliveryDto.CompleteDeliveryRequest request) {

        LocalDateTime deliveredAt = request != null && request.getDeliveredAt() != null
                ? request.getDeliveredAt() : LocalDateTime.now();

        Delivery delivery = deliveryRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));

        if (delivery.getStatus() != DeliveryStatus.SHIPPING) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "배송 중 상태에서만 배송 완료 처리가 가능합니다.");
        }
        // 본사 구매 발주는 배송만 끝내면 본사 재고가 늘지 않는다. 입고(HqInboundService.receive)로 처리한다.
        if (delivery.getOrderRequest().isHqPurchase()) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "본사 창고 입고 건은 [입고 완료]로 처리해 주세요.");
        }

        delivery.completeDelivery(deliveredAt);
        notifyArrived(delivery);
        return DeliveryDto.from(delivery);
    }

    /**
     * 출발한 지 오래됐는데 본사가 완료를 누르지 않은 배송을 완료로 바꾼다.
     * 도착 예정일이 아직 안 지난 배송은 정말 오는 중이므로 건드리지 않는다.
     */
    @Transactional
    public int autoCompleteShippedBefore(LocalDateTime threshold) {
        LocalDate today = LocalDate.now();
        List<Delivery> old = deliveryRepository.findByStatusAndShippedAtBefore(DeliveryStatus.SHIPPING, threshold).stream()
                .filter(d -> d.getExpectedDate() == null || d.getExpectedDate().isBefore(today))
                .toList();
        for (Delivery d : old) {
            d.completeDelivery(LocalDateTime.now());
            if (!d.getOrderRequest().isHqPurchase()) {
                notifyArrived(d);
            }
            log.info("배송 ID {} 자동 완료 처리", d.getId());
        }
        return old.size();
    }
}
