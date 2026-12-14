package com.jstudy.inout.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.ai.service.AiAutoOrderService.AiOrderRecommendation;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 본사 구매 발주 수량 = (안전재고 + 7일 출고) − 지금 재고.
 * 예전에는 지금 재고를 빼지 않고 "부족분 + 일주일 치 전부"를 주문해, 재고가 넉넉해도 일주일 치를 통째로 더 샀다
 * (TROUBLESHOOTING 5.6).
 */
class ReorderPlannerTest {

    @Test
    @DisplayName("지금 재고가 목표(안전재고 + 7일 출고)에 못 미치는 만큼만 주문한다")
    void ordersOnlyTheGap() {
        // 원두: 재고 240, 안전 30, 최근 7일 출고 53 → 목표 83, 재고가 넉넉해 주문 없음
        assertThat(ReorderPlanner.recommendQty(240, 30, 53)).isZero();
        // 재고 40, 안전 10, 출고 56 → 목표 66 → 26개
        assertThat(ReorderPlanner.recommendQty(40, 10, 56)).isEqualTo(26);
        // 품절, 출고 없음 → 안전재고만큼
        assertThat(ReorderPlanner.recommendQty(0, 10, 0)).isEqualTo(10);
        // 재고가 안전재고와 같고 출고도 없으면 주문 없음
        assertThat(ReorderPlanner.recommendQty(10, 10, 0)).isZero();
    }

    @Test
    @DisplayName("입고가 빠른 협력사일수록 리드타임 동안 나갈 양이 적어 덜 주문한다")
    void leadTimeChangesQuantity() {
        // 재고 40, 안전 10, 최근 7일 출고 56(하루 8개)
        assertThat(ReorderPlanner.recommendQty(40, 10, 56, 7)).isEqualTo(26);   // 10 + 56 − 40
        assertThat(ReorderPlanner.recommendQty(40, 10, 56, 2)).isZero();        // 10 + 16 − 40 < 0
        assertThat(ReorderPlanner.recommendQty(5, 10, 56, 2)).isEqualTo(21);    // 10 + 16 − 5
        assertThat(ReorderPlanner.leadTimeDemand(10, 3)).isEqualTo(5);          // 10×3/7 = 4.28… → 올림 5
    }

    @Test
    @DisplayName("AI가 계산상 필요 없는 상품을 넣거나 계산값의 2배를 넘게 내면 받아들이지 않는다")
    void aiQtyIsCheckedAgainstPlan() {
        assertThat(ReorderPlanner.checkAiQty(30, 26)).isEqualTo(30);   // 조금 늘린 것은 그대로
        assertThat(ReorderPlanner.checkAiQty(52, 26)).isEqualTo(52);   // 딱 2배까지는 그대로
        assertThat(ReorderPlanner.checkAiQty(400, 26)).isEqualTo(26);  // 2배 초과 → 계산값
        assertThat(ReorderPlanner.checkAiQty(355, 0)).isZero();        // 계산상 필요 없음 → 뺀다
        assertThat(ReorderPlanner.checkAiQty(0, 26)).isZero();
    }

    @Test
    @DisplayName("AI 답은 계산과 맞춰 본 뒤에만 초안에 들어간다")
    void checkAgainstPlan_dropsAndCaps() {
        List<AiOrderRecommendation> fromAi = List.of(
                new AiOrderRecommendation(1L, true, 355, "원두 355개"),     // 계산상 0 → 뺀다
                new AiOrderRecommendation(2L, true, 400, "초코 400개"),     // 계산 26 → 26으로
                new AiOrderRecommendation(3L, true, 12, "말차 12개"),       // 계산 10 → 그대로
                new AiOrderRecommendation(4L, false, 0, "필요 없음"));

        List<AiOrderRecommendation> checked = AiAutoOrderService.checkAgainstPlan(fromAi,
                Map.of(1L, 0, 2L, 26, 3L, 10, 4L, 0));

        assertThat(checked).extracting(AiOrderRecommendation::itemId).containsExactly(2L, 3L);
        assertThat(checked).extracting(AiOrderRecommendation::recommendQty).containsExactly(26, 12);
        assertThat(checked.get(0).reason()).contains("26개로 조정");
    }
}
