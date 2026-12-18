package com.jstudy.inout.order.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 어시스턴트가 점주 대신 적어 두는 발주 초안.
 * 점주 본인이 올린 기안(REQUESTED)으로 저장하고, 예치금은 건드리지 않는다. 결제는 점주가 발주 상세에서 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderDraftService {

    private final UserRepository userRepository;
    private final ItemRepository itemRepository;
    private final OrderRequestRepository orderRequestRepository;

    /** @param reason 이 품목을 고른 이유 (없어도 된다) */
    public record Line(Long itemId, int quantity, String reason) {
    }

    /** @param hqStock 저장할 때 읽은 본사 재고 */
    public record SavedLine(String itemName, int quantity, int hqStock) {
        public boolean shortage() {
            return hqStock < quantity;
        }
    }

    public record Draft(Long orderId, long totalPrice, List<SavedLine> lines) {
    }

    /**
     * 점주에게 알림을 보내지 않는다 (자기가 시킨 일이다). 본사 재고가 모자라도 막지 않고, 얼마나 있는지를 돌려줘 경고하게 한다.
     * 같은 상품을 두 번 적었으면 수량을 더한다.
     */
    @Transactional
    public Draft createAgentDraft(Long ownerId, List<Line> lines, String memo, LocalDate deliveryDueDate) {
        User owner = userRepository.findById(ownerId).orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        if (owner.getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED);
        }
        if (lines == null || lines.isEmpty()) {
            throw new InoutException(ErrorCode.EMPTY_ORDER);
        }
        LocalDate dueDate = OrderRequest.checkDueDate(deliveryDueDate, LocalDate.now());
        Map<Long, Line> byItem = new LinkedHashMap<>();
        for (Line line : lines) {
            if (line.itemId() == null || line.quantity() < 1) {
                throw new InoutException(ErrorCode.INVALID_ITEM_LINE);
            }
            byItem.merge(line.itemId(), line, (a, b) ->
                    new Line(a.itemId(), Math.addExact(a.quantity(), b.quantity()), a.reason() != null ? a.reason() : b.reason()));
        }
        Map<Long, Item> items = new LinkedHashMap<>();
        long total = 0;
        for (Line line : byItem.values()) {
            Item item = itemRepository.findByItemIdAndDeletedFalse(line.itemId())
                    .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND, "본사 상품에 없는 품목입니다: 상품 번호 " + line.itemId()));
            items.put(line.itemId(), item);
            total += item.getUnitPrice() * line.quantity();
        }

        OrderRequest order = OrderRequest.builder()
                .requestUser(owner)
                .status(OrderStatus.REQUESTED)
                .totalPrice(total)
                .requestDate(LocalDateTime.now())
                .memo(memo)
                .receiverName(UserDisplayNames.displayName(owner))
                .receiverPhone(owner.getPhone() == null ? "" : owner.getPhone())
                .destinationAddress(owner.getStore().getAddress() == null ? "" : owner.getStore().getAddress().trim())
                .deliveryDueDate(dueDate)
                .build();
        for (Line line : byItem.values()) {
            Item item = items.get(line.itemId());
            order.getOrderDetails().add(OrderDetail.builder()
                    .orderRequest(order)
                    .item(item)
                    .requestQuantity(line.quantity())
                    .itemPriceSnapshot(item.getUnitPrice())
                    .status(OrderDetailStatus.WAITING)
                    .isAiSuggested(true)
                    .aiReason(line.reason())
                    .build());
        }
        orderRequestRepository.save(order);
        log.info("[발주] AI 초안 저장: orderId={}, {}원, 품목 {}개", order.getId(), total, byItem.size());
        return new Draft(order.getId(), total, byItem.values().stream()
                .map(l -> new SavedLine(items.get(l.itemId()).getName(), l.quantity(), items.get(l.itemId()).getCurrentStock())).toList());
    }
}
