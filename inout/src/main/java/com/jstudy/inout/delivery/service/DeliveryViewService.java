package com.jstudy.inout.delivery.service;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.dto.DeliveryDetailDto;
import com.jstudy.inout.delivery.dto.HqReceiptDto;
import com.jstudy.inout.delivery.dto.StoreReceiptSummary;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 배송 조회 화면: 무엇을 보내는지, 어디까지 갔는지, 매장의 수령 확인 결과와 이상 신고를 함께 읽는다 (쓰기는 없다).
 * 본사는 모든 매장을, 점주·직원은 자기 매장으로 오는 배송만 본다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DeliveryViewService {

    private final DeliveryService deliveryService;
    private final DeliveryRepository deliveryRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final ChangeRequestRepository changeRequestRepository;

    /** 본사 배송 관리 목록 + 무엇을 보내는지(첫 품목·품목 수) + 발주별 이상 신고 수 */
    public Page<DeliveryDto.ListItem> getDeliveryList(DeliveryStatus status, String keyword, Pageable pageable) {
        Page<DeliveryDto.ListItem> page = deliveryService.getDeliveryList(status, keyword, pageable);
        List<Long> orderIds = page.getContent().stream().map(DeliveryDto.ListItem::getOrderId).toList();
        Map<Long, IssueCount> issues = issueCounts(orderIds);
        Map<Long, List<OrderDetail>> details = approvedLines(orderIds);
        return page.map(item -> {
            IssueCount c = issues.getOrDefault(item.getOrderId(), IssueCount.NONE);
            List<OrderDetail> lines = details.getOrDefault(item.getOrderId(), List.of());
            return item.toBuilder().issueCount(c.total()).openIssueCount(c.open())
                    .firstItemName(lines.isEmpty() ? null : lines.get(0).getItem().getName())
                    .itemCount(lines.size())
                    .build();
        });
    }

    /** 점주·직원 배송 조회: 우리 매장으로 오는 배송 + 무엇이 오는지 */
    public Page<DeliveryDto.ListItem> getStoreDeliveryList(Long storeId, DeliveryStatus status, Pageable pageable) {
        Page<DeliveryDto.ListItem> page = deliveryService.getStoreDeliveryList(storeId, status, pageable);
        Map<Long, List<OrderDetail>> details = approvedLines(page.getContent().stream().map(DeliveryDto.ListItem::getOrderId).toList());
        return page.map(item -> {
            List<OrderDetail> lines = details.getOrDefault(item.getOrderId(), List.of());
            return item.toBuilder().firstItemName(lines.isEmpty() ? null : lines.get(0).getItem().getName()).itemCount(lines.size()).build();
        });
    }

    /** 본사 배송 상세 (모든 매장) */
    public DeliveryDetailDto getDeliveryDetail(Long orderId) {
        return toDetail(findStoreDelivery(orderId));
    }

    /** 점주·직원 배송 상세. 우리 매장의 발주가 아니면 볼 수 없다 (번호를 바꿔 다른 매장의 연락처·금액을 보지 못하게) */
    public DeliveryDetailDto getStoreDeliveryDetail(Long storeId, Long orderId) {
        Delivery d = findStoreDelivery(orderId);
        Store store = d.getOrderRequest().getRequestUser().getStore();
        if (store == null || !store.getId().equals(storeId)) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN, "소속 매장의 배송만 조회할 수 있습니다.");
        }
        return toDetail(d);
    }

    /** 본사 창고로 들어오는 배송은 [입고] 상세에서 본다 */
    private Delivery findStoreDelivery(Long orderId) {
        return deliveryRepository.findDetailByOrderId(orderId).filter(found -> !found.getOrderRequest().isHqPurchase())
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));
    }

    private DeliveryDetailDto toDetail(Delivery d) {
        OrderRequest order = d.getOrderRequest();
        Long orderId = order.getId();
        List<OrderDetail> all = orderDetailRepository.findAllWithItemByOrderId(orderId);
        List<OrderDetail> sent = all.stream().filter(od -> od.getStatus() == OrderDetailStatus.APPROVED).toList();
        IssueCount issues = issueCounts(List.of(orderId)).getOrDefault(orderId, IssueCount.NONE);
        return DeliveryDetailDto.builder()
                .deliveryId(d.getId())
                .status(d.getStatus())
                .toName(UserDisplayNames.storeName(order.getRequestUser()))
                .receiverName(d.getReceiverName())
                .receiverPhone(d.getReceiverPhone())
                .destinationAddress(d.getDestinationAddress())
                .carrier(d.getCarrier())
                .trackingNumber(d.getTrackingNumber())
                .createdAt(d.getCreatedAt())
                .shippedAt(d.getShippedAt())
                .deliveredAt(d.getDeliveredAt())
                .expectedDate(d.getExpectedDate())
                .receivedAt(d.getReceivedAt())
                .receivedByName(d.getReceivedBy() == null ? null : UserDisplayNames.displayName(d.getReceivedBy()))
                .resendShippedAt(d.getResendShippedAt())
                .receiptPending(d.awaitsStoreReceipt(LocalDateTime.now()))
                .orderId(orderId)
                .requestUserName(UserDisplayNames.displayName(order.getRequestUser()))
                .requestDate(order.getRequestDate())
                .deliveryDueDate(order.getDeliveryDueDate())
                // processUser는 본사 승인자가 아니라 결제한 점주다
                .paidByName(order.getProcessUser() == null ? null : UserDisplayNames.displayName(order.getProcessUser()))
                .approvedAt(order.getProcessDate())
                .memo(order.getMemo())
                .lines(sent.stream().map(DeliveryViewService::toLine).toList())
                .linesTotal(sent.stream().mapToLong(od -> od.getItemPriceSnapshot() * od.getRequestQuantity()).sum())
                .excluded(all.stream().filter(od -> od.getStatus() != OrderDetailStatus.APPROVED)
                        .map(od -> new DeliveryDetailDto.ExcludedLine(od.getItem().getName(), od.getRequestQuantity(),
                                od.getStatus().getDescription(), od.getProcessReason()))
                        .toList())
                .issueCount(issues.total())
                .openIssueCount(issues.open())
                .build();
    }

    /** 발주별 승인된 품목. 페이지의 발주들을 한 번에 가져온다 (배송마다 따로 읽으면 N+1) */
    private Map<Long, List<OrderDetail>> approvedLines(List<Long> orderIds) {
        return orderIds.isEmpty() ? Map.of()
                : orderDetailRepository.findApprovedWithItemByOrderIds(orderIds).stream()
                        .collect(Collectors.groupingBy(od -> od.getOrderRequest().getId()));
    }

    /** 본사 [수령 확인]: 매장이 수령 확인한 배송과 품목별 발주·수령 수량 */
    public Page<HqReceiptDto> getStoreReceipts(Long orderId, Long storeId, boolean shortOnly, Pageable pageable) {
        Page<Delivery> page = deliveryRepository.findStoreReceipts(orderId, storeId, shortOnly, pageable);
        List<Long> orderIds = page.getContent().stream().map(d -> d.getOrderRequest().getId()).toList();
        Map<Long, List<OrderDetail>> details = approvedLines(orderIds);
        Map<Long, IssueCount> issues = issueCounts(orderIds);
        return page.map(d -> {
            Long id = d.getOrderRequest().getId();
            return toReceipt(d, details.getOrDefault(id, List.of()), issues.getOrDefault(id, IssueCount.NONE));
        });
    }

    /** 본사 [수령 확인 › 지점별]: 확인할 것(덜 받은 발주 + 처리 안 한 신고)이 많은 지점 먼저, 같으면 이름순 */
    public List<StoreReceiptSummary> getReceiptSummaryByStore() {
        Map<Long, Integer> shorts = countByStore(deliveryRepository.countShortReceiptsByStore());
        Map<Long, Integer> issues = countByStore(deliveryRepository.countOpenIssuesByStore());
        return deliveryRepository.summarizeReceiptsByStore().stream()
                .map(row -> {
                    long id = storeKey(row[0]);
                    return new StoreReceiptSummary(id, id == StoreReceiptSummary.NO_STORE ? "지점 없음 (퇴사한 직원의 발주)" : (String) row[1],
                            ((Number) row[2]).intValue(), shorts.getOrDefault(id, 0), issues.getOrDefault(id, 0), (LocalDateTime) row[3]);
                })
                .sorted(Comparator.comparingInt((StoreReceiptSummary s) -> s.shortCount() + s.openIssueCount()).reversed()
                        .thenComparing(StoreReceiptSummary::storeName))
                .toList();
    }

    private static Map<Long, Integer> countByStore(List<Object[]> rows) {
        Map<Long, Integer> result = new HashMap<>();
        rows.forEach(row -> result.put(storeKey(row[0]), ((Number) row[1]).intValue()));
        return result;
    }

    private static long storeKey(Object storeId) {
        return storeId == null ? StoreReceiptSummary.NO_STORE : ((Number) storeId).longValue();
    }

    private static HqReceiptDto.Line toLine(OrderDetail od) {
        return HqReceiptDto.Line.builder()
                .orderDetailId(od.getOrderDetailId())
                .itemId(od.getItem().getItemId())
                .itemName(od.getItem().getName())
                .imageUrl(od.getItem().getImageUrl())
                .unitDescription(od.getItem().getUnitDescription())
                .orderedQty(od.getRequestQuantity())
                .unitPrice(od.getItemPriceSnapshot())
                .receivedQty(od.getReceivedQuantity())
                .resendPendingQty(od.resendPending())
                .resentQty(od.getResentQuantity() == null ? 0 : od.getResentQuantity())
                .refundedQty(od.refunded())
                .remainingShortQty(od.remainingShortage())
                .build();
    }

    private static HqReceiptDto toReceipt(Delivery d, List<OrderDetail> details, IssueCount issues) {
        OrderRequest order = d.getOrderRequest();
        User requester = order.getRequestUser();
        List<HqReceiptDto.Line> lines = details.stream()
                .map(DeliveryViewService::toLine)
                .toList();
        int shortItems = (int) lines.stream()
                .filter(l -> l.getReceivedQty() != null && l.getReceivedQty() + l.getRefundedQty() < l.getOrderedQty())
                .count();
        return HqReceiptDto.builder()
                .deliveryId(d.getId())
                .orderId(order.getId())
                .storeName(requester.getStore() != null ? requester.getStore().getName() : null)
                .requestUserName(requester.getName())
                .receivedByName(d.getReceivedBy() != null ? d.getReceivedBy().getName() : null)
                .receivedAt(d.getReceivedAt())
                .shippedAt(d.getShippedAt())
                .deliveredAt(d.getDeliveredAt())
                .carrier(d.getCarrier())
                .trackingNumber(d.getTrackingNumber())
                .itemCount(lines.size())
                .shortItemCount(shortItems)
                .resendableItemCount((int) lines.stream().filter(l -> l.getRemainingShortQty() > 0).count())
                .resendShippedAt(d.getResendShippedAt())
                .orderedTotal(lines.stream().mapToInt(HqReceiptDto.Line::getOrderedQty).sum())
                .receivedTotal(lines.stream().mapToInt(l -> l.getReceivedQty() == null ? 0 : l.getReceivedQty()).sum())
                .issueCount(issues.total())
                .openIssueCount(issues.open())
                .lines(lines)
                .build();
    }

    private Map<Long, IssueCount> issueCounts(Collection<Long> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, IssueCount> result = new HashMap<>();
        for (Object[] row : changeRequestRepository.countDeliveryIssuesByOrder(orderIds)) {
            int open = row[2] == null ? 0 : ((Number) row[2]).intValue();
            result.put(((Number) row[0]).longValue(), new IssueCount(((Number) row[1]).intValue(), open));
        }
        return result;
    }

    private record IssueCount(int total, int open) {
        static final IssueCount NONE = new IssueCount(0, 0);
    }
}
