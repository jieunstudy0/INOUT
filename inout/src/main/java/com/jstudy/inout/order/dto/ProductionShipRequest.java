package com.jstudy.inout.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** 공장 출고 — 만든 품목마다 로트 번호(필수)와 유통기한(선택) */
public record ProductionShipRequest(@NotEmpty(message = "출고할 품목이 없습니다.") @Valid List<Line> items) {

    public record Line(
            @NotNull Long orderDetailId,
            @NotBlank(message = "로트 번호를 입력해 주세요.")
            @Size(max = 40, message = "로트 번호는 40자 이하로 입력해 주세요.") String lotNo,
            LocalDate expiryDate) {
    }
}
