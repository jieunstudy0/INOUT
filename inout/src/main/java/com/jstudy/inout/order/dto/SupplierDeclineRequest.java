package com.jstudy.inout.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 협력사가 거절했거나 본사가 거둬들이는 이유 */
public record SupplierDeclineRequest(
        @NotBlank(message = "거절하거나 취소하는 이유를 입력해 주세요.")
        @Size(max = 200, message = "이유는 200자 이하로 입력해 주세요.") String reason) {
}
