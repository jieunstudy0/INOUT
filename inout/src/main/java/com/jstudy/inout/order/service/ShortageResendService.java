package com.jstudy.inout.order.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StockUsageHistory;
import com.jstudy.inout.stock.exception.NotEnoughStockException;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 부족분 보충 발송.
 *
 * <p>매장이 수령 확인에서 덜 받았다고 적은 수량을, 본사가 본사 재고에서 다시 꺼내 보낸다.
 * 보내면 매장 [수령 확인]에 "보충분"으로 다시 뜨고, 매장이 받은 만큼 매장 재고가 늘어난다 (StoreReceiptService).
 * 한 배송에 보충은 한 번에 하나씩: 매장이 지난 보충분을 받기 전에는 다시 보낼 수 없다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ShortageResendService {

    private final DeliveryRepository deliveryRepository;
    private final ItemRepository itemRepository;
    private final StockUsageHistoryRepository usageHistoryRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final Notifier notifier;

    /**
     * @param quantities 품목(orderDetailId)별 보낼 수량. 적지 않은 품목은 0 (보내지 않음)
     * @return 보낸 품목 수
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public int resend(Long orderId, Long adminId, Map<Long, Integer> quantities) {
        Delivery delivery = deliveryRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));
        OrderRequest order = delivery.getOrderRequest();
        if (order.isHqPurchase()) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "본사 구매 발주는 매장 보충 발송 대상이 아닙니다.");
        }
        // 잠금을 잡은 뒤에 확인한다: 두 번 눌러도 두 번 나가지 않게
        if (!delivery.isReceived()) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "매장이 수령 확인한 뒤에 부족분을 보낼 수 있습니다.");
        }
        if (delivery.isResendPending()) {
            throw new InoutException(ErrorCode.RESEND_IN_PROGRESS);
        }
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));

        // 1) 검사: 이 발주의 승인 품목만, 0 ~ 남은 부족 수량, 하나 이상은 보내야 한다
        Map<Long, OrderDetail> approved = new HashMap<>();
        for (OrderDetail od : order.getOrderDetails()) {
            if (od.getStatus() == OrderDetailStatus.APPROVED) {
                approved.put(od.getOrderDetailId(), od);
            }
        }
        Map<OrderDetail, Integer> toSend = resolve(approved, quantities);

        // 2) 상품을 itemId 오름차순으로 잠그고, 본사 재고가 모두 넉넉한지 먼저 본다 (하나라도 모자라면 아무것도 안 바꾼다)
        List<OrderDetail> lines = toSend.keySet().stream()
                .sorted(Comparator.comparing(od -> od.getItem().getItemId()))
                .toList();
        Map<OrderDetail, Item> locked = new HashMap<>();
        for (OrderDetail od : lines) {
            // 이미 읽어 둔 상품이라 잠그면서 바로 다시 읽는다 (잠금 조회를 따로 하면 기다리는 사이 바뀐 버전과 부딪혀 실패한다)
            Item item = itemRepository.findById(od.getItem().getItemId())
                    .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));
            entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);
            if (item.getCurrentStock() < toSend.get(od)) {
                throw new NotEnoughStockException(item.getName() + "의 본사 재고가 부족합니다. (재고 "
                        + item.getCurrentStock() + "개, 보낼 수량 " + toSend.get(od) + "개)");
            }
            locked.put(od, item);
        }

        // 3) 반영: 본사 재고에서 빼고, 품목에 보충 중 수량을 적고, 배송에 보충 발송 시각을 남긴다
        String storeName = storeName(order);
        for (OrderDetail od : lines) {
            int qty = toSend.get(od);
            Item item = locked.get(od);
            item.removeStock(qty);
            usageHistoryRepository.save(StockUsageHistory.builder()
                    .item(item).user(admin).usageQuantity(qty).resultStock(item.getCurrentStock())
                    .memo("부족분 보충 발송 (#" + order.getId() + (storeName.isEmpty() ? "" : " " + storeName) + ")")
                    .build());
            od.startResend(qty);
        }
        delivery.startResend(LocalDateTime.now());
        log.info("[보충 발송] 발주 #{} 품목 {}개 보충 발송 (관리자 {})", order.getId(), lines.size(), adminId);

        notifyStore(order, lines, toSend, adminId);
        return lines.size();
    }

    /** 품목별 보낼 수량을 검사해 0보다 큰 것만 돌려준다. */
    static Map<OrderDetail, Integer> resolve(Map<Long, OrderDetail> approved, Map<Long, Integer> quantities) {
        if (quantities == null || quantities.isEmpty()) {
            throw new InoutException(ErrorCode.INVALID_RESEND_QUANTITY, "보낼 품목과 수량을 입력해 주세요.");
        }
        Map<OrderDetail, Integer> result = new HashMap<>();
        Set<Long> seen = new HashSet<>();
        for (Map.Entry<Long, Integer> e : quantities.entrySet()) {
            OrderDetail od = approved.get(e.getKey());
            if (od == null || !seen.add(e.getKey())) {
                throw new InoutException(ErrorCode.INVALID_RESEND_QUANTITY, "이 발주에서 승인한 품목이 아닙니다.");
            }
            int qty = e.getValue() == null ? 0 : e.getValue();
            if (qty < 0 || qty > od.remainingShortage()) {
                throw new InoutException(ErrorCode.INVALID_RESEND_QUANTITY,
                        od.getItem().getName() + "의 보충 수량은 0개 이상, 남은 부족 수량(" + od.remainingShortage() + "개) 이하로 입력해 주세요.");
            }
            if (qty > 0) {
                result.put(od, qty);
            }
        }
        if (result.isEmpty()) {
            throw new InoutException(ErrorCode.INVALID_RESEND_QUANTITY, "보낼 수량이 없습니다. 한 품목 이상 1개 이상 입력해 주세요.");
        }
        return result;
    }

    /** 매장 점주·직원에게: 보충분이 출발했으니 도착하면 [수령 확인]에서 받아 달라고 알린다. */
    private void notifyStore(OrderRequest order, List<OrderDetail> lines, Map<OrderDetail, Integer> toSend, Long adminId) {
        User requester = order.getRequestUser();
        if (requester.getStore() == null) {
            return;
        }
        Long storeId = requester.getStore().getId();
        String message = lines.stream()
                .map(od -> od.getItem().getName() + " " + toSend.get(od) + "개")
                .collect(Collectors.joining(", "));
        List<Target> targets = new ArrayList<>();
        targets.add(Target.storeOwners(storeId, "/owner/receipts/" + order.getId()));
        targets.add(Target.storeEmployees(storeId, "/emp/receipts/" + order.getId()));
        notifier.send(NotificationType.SHORTAGE_RESENT,
                "발주 #" + order.getId() + " 부족분을 보충 발송했습니다", message, adminId,
                targets.toArray(new Target[0]));
    }

    private static String storeName(OrderRequest order) {
        User requester = order.getRequestUser();
        return requester.getStore() != null ? requester.getStore().getName() : "";
    }
}
