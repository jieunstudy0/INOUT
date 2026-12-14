package com.jstudy.inout.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 생산 불가 — 공장이 만들 수 없는 이유 */
public record ProductionCancelRequest(
        @NotBlank(message = "만들 수 없는 이유를 입력해 주세요.")
        @Size(max = 200, message = "이유는 200자 이하로 입력해 주세요.") String reason) {
}
