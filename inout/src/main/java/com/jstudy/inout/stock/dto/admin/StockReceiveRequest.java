package com.jstudy.inout.stock.dto.admin;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockReceiveRequest {

    @NotNull(message = "상품 ID는 필수입니다.")
    private Long itemId;

    @Min(value = 1, message = "입고 수량은 1개 이상이어야 합니다.")
    private int quantity;

    /**
     * 기타 입고 사유 (필수). 구매 발주 없이 재고를 늘리는 입고라, 나중에 "왜 늘었는지" 알 수 있게 사유를 꼭 받는다.
     * 협력사에서 들어오는 평소 입고는 [상품·재고 › 입고]에서 구매 발주로 처리한다.
     */
    @NotBlank(message = "기타 입고 사유를 입력해 주세요.")
    @Size(max = 200, message = "기타 입고 사유는 200자 이하로 입력해 주세요.")
    private String memo;
}
