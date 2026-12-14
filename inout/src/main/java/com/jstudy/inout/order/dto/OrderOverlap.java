package com.jstudy.inout.order.dto;

import com.jstudy.inout.order.entity.OrderStatus;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 같은 매장에서 다른 사람이 이미 보냈고 아직 받지 않은 발주 중, 내가 올리려는 상품과 겹치는 것.
 * @param byOwner   점주가 낸 발주면 true (직원이 낸 것이면 false)
 * @param sameOrder 상품과 수량이 모두 똑같으면 true, 일부만 겹치면 false
 * @param lines     겹치는 상품만
 */
public record OrderOverlap(Long orderId, String requesterName, boolean byOwner, LocalDateTime requestDate,
                           OrderStatus status, boolean sameOrder, List<Line> lines) {

    /** @param sentQuantity 이미 보낸 수량, myQuantity: 내가 올리려는 수량 */
    public record Line(Long itemId, String itemName, int sentQuantity, int myQuantity) {
    }
}
