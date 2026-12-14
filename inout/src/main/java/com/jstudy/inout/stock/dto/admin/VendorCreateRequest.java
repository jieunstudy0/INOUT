package com.jstudy.inout.stock.dto.admin;

import com.jstudy.inout.stock.entity.VendorType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 협력사·자체 공장 등록. leadTimeDays: 협력사는 입고까지, 공장은 만들어 보내기까지 걸리는 날 */
public record VendorCreateRequest(
        @NotBlank(message = "이름을 입력해 주세요.") @Size(max = 60, message = "이름은 60자 이하로 입력해 주세요.") String name,
        @Size(max = 30, message = "연락처는 30자 이하로 입력해 주세요.") String phone,
        @NotNull(message = "걸리는 날을 입력해 주세요.")
        @Min(value = 1, message = "걸리는 날은 1일 이상이어야 합니다.")
        @Max(value = 90, message = "걸리는 날은 90일 이하로 입력해 주세요.") Integer leadTimeDays,
        @NotNull(message = "종류를 골라 주세요.") VendorType type) {
}
