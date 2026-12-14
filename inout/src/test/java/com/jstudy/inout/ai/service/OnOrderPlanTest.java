package com.jstudy.inout.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.stock.entity.Item;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * AI 입고 초안 계산은 "창고 재고 + 이미 주문해 둔 수량"을 기준으로 한다.
 * (예전: 창고 재고만 봐서, 입고 대기 중인 물량이 있어도 같은 품목을 또 제안했다)
 */
class OnOrderPlanTest {

    private static Item item(long id, int stock, int safety) {
        return Item.builder().itemId(id).name("상품" + id).unitPrice(1000L).currentStock(stock).minStockLevel(safety).build();
    }

    @Test
    @DisplayName("주문 중 수량이 없으면 창고 재고만으로 계산하고, 주문 중 수량만큼 덜 제안하며, 충분하면 제안하지 않는다")
    void onOrderReducesPlan() {
        Item a = item(1L, 0, 10);
        Map<Long, Long> shipped = Map.of(1L, 0L);

        int none = AiAutoOrderService.planQuantities(List.of(a), shipped, Map.of()).get(1L);
        int some = AiAutoOrderService.planQuantities(List.of(a), shipped, Map.of(1L, 4)).get(1L);
        int enough = AiAutoOrderService.planQuantities(List.of(a), shipped, Map.of(1L, 100)).get(1L);

        assertThat(none).isEqualTo(10);          // 안전재고 10 − 재고 0
        assertThat(some).isEqualTo(6);           // 10 − (0 + 주문 중 4)
        assertThat(enough).isZero();             // 이미 충분히 주문해 둠 → 또 제안하지 않음
    }
}
