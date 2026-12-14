package com.jstudy.inout.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** [상품·재고 › 입고] 입고 요청 직접 작성 */
public final class HqPurchaseDtos {

    private HqPurchaseDtos() {
    }

    /**
     * items: 상품·수량·협력사. memo: 선택 (예: 신상품 첫 입고, 행사 물량).
     * 실제 구매 발주는 협력사마다 따로 나가므로, 고른 협력사가 다르면 협력사별로 입고 요청이 나뉘어 만들어진다.
     */
    public record CreateRequest(
            @NotEmpty(message = "입고 요청할 상품을 한 개 이상 넣어 주세요.") @Valid List<Line> items,
            @Size(max = 200, message = "메모는 200자 이하로 입력해 주세요.") String memo,
            /* 입고 구분. null이면 정기 보충 */
            com.jstudy.inout.order.entity.InboundPurpose purpose,
            /* 나눠 받기 허용. null이면 허용 */
            Boolean allowPartial,
            /* 협력사별 희망 입고일 (선택). 없는 협력사는 입고 기간대로 */
            @Valid List<Schedule> schedules) {

        /** 상품·메모만으로 만들 때 (구분 = 정기 보충, 나눠 받기 허용, 희망 입고일 없음) */
        public CreateRequest(List<Line> items, String memo) {
            this(items, memo, null, null, null);
        }

        /** vendorId: 희망 입고일을 정할 협력사 (null = 주 협력사가 정해지지 않은 상품의 기본 협력사) */
        public record Schedule(Long vendorId,
                               @NotNull(message = "희망 입고일을 골라 주세요.") java.time.LocalDate desiredDate) {
        }

        /** vendorId: 이 상품을 살 협력사 (주 협력사 또는 대체 협력사). null이면 주 협력사 */
        public record Line(
                @NotNull(message = "상품을 골라 주세요.") Long itemId,
                Long vendorId,
                @NotNull(message = "수량을 입력해 주세요.")
                @Min(value = 1, message = "수량은 1개 이상이어야 합니다.")
                @Max(value = 100_000, message = "수량은 100,000개 이하로 입력해 주세요.") Integer quantity,
                @Size(max = 100, message = "품목별 요청 사항은 100자 이하로 입력해 주세요.") String note) {

            public Line(Long itemId, Long vendorId, Integer quantity) {
                this(itemId, vendorId, quantity, null);
            }
        }
    }

    /** 상품 고르기 목록 한 줄: 창고 재고와 이미 주문 중인 수량, 살 수 있는 협력사들(주 협력사 먼저)을 같이 보여 준다 */
    public record ItemOption(Long itemId, String name, String unitDescription,
                             int currentStock, int minStockLevel, int onOrder,
                             List<VendorOption> vendors) {
    }

    /**
     * vendorId가 null이면 기본 협력사(주 협력사가 정해지지 않은 상품). primary: 주 협력사인지.
     * factory: 자체 공장인지 (고르면 구매 발주가 아니라 생산 요청이 되고, leadTimeDays는 생산 기간)
     * paused: 생산 중단 중인 공장 (고를 수 없다)
     * unitCost: 이곳에서 들여올 때 한 개당 원가. [원가 관리]에 적지 않았으면 null
     */
    public record VendorOption(Long vendorId, String name, int leadTimeDays, boolean primary, boolean factory, boolean paused,
                               Long unitCost) {
    }

    /** 만든 입고 요청들 — 협력사가 여럿이면 여러 건 */
    public record CreateResult(List<Long> orderIds) {
    }
}
