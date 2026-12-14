package com.jstudy.inout.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/**
 * 본사 창고 입고(검수) — 승인한 품목마다 이번에 실제로 받은 수량 (0개 이상, 남은 수량 이하).
 * closeRemaining: 덜 받은 수량을 더 기다리지 않고 취소한다(true면 이번 입고로 닫는다). 생략·false면 남은 수량을 기다린다.
 */
public record HqInboundRequest(@NotEmpty @Valid List<Line> items, Boolean closeRemaining) {

    /**
     * lotNo·expiryDate: 자체 공장 생산 요청을 받을 때만 쓴다. 비우면 공장 출고 때 적은 로트를 그대로 쓴다.
     * 협력사 구매 발주에서는 보내도 무시한다.
     */
    public record Line(@NotNull Long orderDetailId, @NotNull @Min(0) Integer receivedQuantity,
                       @Size(max = 40, message = "로트 번호는 40자 이하로 입력해 주세요.") String lotNo,
                       LocalDate expiryDate) {

        public Line(Long orderDetailId, Integer receivedQuantity) {
            this(orderDetailId, receivedQuantity, null, null);
        }
    }
}
