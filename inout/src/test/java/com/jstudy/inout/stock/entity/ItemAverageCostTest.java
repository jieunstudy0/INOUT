package com.jstudy.inout.stock.entity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 값이 다른 물건이 같은 창고에 섞일 때의 평균 원가 (이동평균) */
class ItemAverageCostTest {

    private static Item item(int stock) {
        return Item.builder().name("원두").unitPrice(10_000L).currentStock(stock).build();
    }

    @Test
    @DisplayName("받을 때마다 수량만큼 무게를 두어 평균을 낸다. 나갈 때는 평균이 바뀌지 않는다")
    void weightedByQuantity() {
        Item item = item(0);
        item.receiveStock(10, 1_000L);
        item.receiveStock(30, 1_200L);
        assertThat(item.stockUnitCost()).isEqualTo(1_150L);

        item.removeStock(35);
        assertThat(item.stockUnitCost()).isEqualTo(1_150L);
        item.receiveStock(5, 1_250L);
        assertThat(item.stockUnitCost()).isEqualTo(1_200L);
    }

    @Test
    @DisplayName("나누어떨어지지 않아도 소수점을 남겨 두어 여러 번 받아도 어긋나지 않는다")
    void keepsFraction() {
        Item item = item(0);
        item.receiveStock(1, 100L);
        item.receiveStock(2, 101L);                                     // 100.6667
        assertThat(item.getAverageCost()).isEqualByComparingTo("100.6667");
        item.receiveStock(3, 100L);                                     // 602 ÷ 6 = 100.3333… (101로 반올림해 두었다면 100.5 → 101원)
        assertThat(item.stockUnitCost()).isEqualTo(100L);
    }

    @Test
    @DisplayName("원가를 모르고 받으면 평균을 그대로 두고, 처음부터 모르면 0원이 아니라 비어 있다")
    void unknownCost() {
        Item item = item(5);
        item.receiveStock(5, null);
        assertThat(item.stockUnitCost()).isNull();

        item.receiveStock(10, 700L);
        item.receiveStock(10, null);
        assertThat(item.stockUnitCost()).isEqualTo(700L);
        assertThat(item.getCurrentStock()).isEqualTo(30);
    }

    @Test
    @DisplayName("재고가 다 나간 뒤 받으면 예전 평균은 섞지 않는다")
    void emptyStockStartsOver() {
        Item item = item(3);
        item.correctAverageCost(500L);
        item.removeStock(3);
        item.receiveStock(2, 900L);
        assertThat(item.stockUnitCost()).isEqualTo(900L);
    }
}
