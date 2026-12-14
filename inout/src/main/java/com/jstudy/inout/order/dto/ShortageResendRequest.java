package com.jstudy.inout.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * 부족분 보충 발송 — 품목마다 다시 보낼 수량.
 * 0개 이상, 남은 부족 수량(발주 - 받음 - 보충 중) 이하. 0이면 그 품목은 보내지 않는다.
 */
public record ShortageResendRequest(@NotEmpty @Valid List<Line> items) {

    public record Line(@NotNull Long orderDetailId, @NotNull @Min(0) Integer quantity) {
    }
}
