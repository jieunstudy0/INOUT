package com.jstudy.inout.order.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.order.dto.OrderOverlap;
import com.jstudy.inout.order.entity.CartDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 같은 매장 사람이 이미 보낸 발주와 겹치는지 찾는다 (두 직원이 같은 상품을 따로 기안해 두 배로 주문되는 것 방지).
 * 겹친다고 무조건 막지는 않는다. 정말 더 필요할 수 있어, 알려 준 뒤 사람이 정하게 한다.
 */
@Service
@RequiredArgsConstructor
public class OrderOverlapService {

    private final OrderRequestRepository orderRequestRepository;

    /** 최근에 보낸 것부터. 매장이 없는 사람(본사 관리자 등)은 비교할 매장이 없어 빈 목록 */
    @Transactional(readOnly = true)
    public List<OrderOverlap> find(User user, List<CartDetail> cartItems) {
        if (user.getStore() == null || cartItems.isEmpty()) {
            return List.of();
        }
        Map<Long, Integer> mine = new LinkedHashMap<>();
        cartItems.forEach(c -> mine.merge(c.getItem().getItemId(), c.getQuantity(), Integer::sum));

        return orderRequestRepository.findOpenOrdersOfOthers(user.getStore().getId(), user.getId(), mine.keySet(),
                        LocalDateTime.now().minusDays(Delivery.RECEIPT_WINDOW_DAYS)).stream()
                .map(order -> toOverlap(order, mine))
                .toList();
    }

    private static OrderOverlap toOverlap(OrderRequest order, Map<Long, Integer> mine) {
        Map<Long, Integer> sent = new LinkedHashMap<>();
        Map<Long, String> names = new LinkedHashMap<>();
        order.getOrderDetails().stream()
                .filter(d -> d.getStatus() != OrderDetailStatus.REJECTED)
                .forEach(d -> {
                    sent.merge(d.getItem().getItemId(), d.getRequestQuantity(), Integer::sum);
                    names.put(d.getItem().getItemId(), d.getItem().getName());
                });
        List<OrderOverlap.Line> lines = sent.entrySet().stream()
                .filter(e -> mine.containsKey(e.getKey()))
                .map(e -> new OrderOverlap.Line(e.getKey(), names.get(e.getKey()), e.getValue(), mine.get(e.getKey())))
                .toList();
        User requester = order.getRequestUser();
        boolean byOwner = requester.getUserRoles().stream().anyMatch(r -> "ROLE_OWNER".equals(r.getRole().getRoleName()));
        return new OrderOverlap(order.getId(), UserDisplayNames.displayName(requester), byOwner, order.getRequestDate(),
                order.getStatus(), sent.equals(mine), lines);
    }
}
