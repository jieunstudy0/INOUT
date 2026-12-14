package com.jstudy.inout.stock.dto.admin;

import com.jstudy.inout.order.entity.ProductionStage;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** [상품·재고 › 공장] */
public final class FactoryDtos {

    private FactoryDtos() {
    }

    /** 공장 화면 한 장: 모든 공장의 할 일과 생산 상품. 공장이 몇 곳뿐이라 한 번에 주고 화면에서 거른다 */
    public record Overview(List<Factory> factories, List<OpenRequest> requests, List<ProductionItem> items) {
    }

    /** paused: 생산 중단 중. pauseReason·resumeDate(재개 예정일, 모르면 null)는 중단 중일 때만 */
    public record Factory(Long vendorId, String name, String phone, int leadTimeDays,
                          boolean paused, String pauseReason, LocalDate resumeDate) {
    }

    public record PauseRequest(
            @NotBlank(message = "생산을 멈추는 이유를 입력해 주세요.") @Size(max = 200, message = "이유는 200자 이하로 입력해 주세요.") String reason,
            LocalDate resumeDate) {
    }

    /**
     * 진행 중인 생산 요청 (오늘 할 일). 예정일이 이른 순.
     * daysLeft: 예상 입고일까지 남은 날 (0 = 오늘, 음수 = 지남)
     */
    public record OpenRequest(Long orderId, Long factoryId, String factoryName, ProductionStage stage,
                              LocalDate expectedDate, int daysLeft, List<Line> lines) {
    }

    /** remaining: 아직 들어오지 않은 수량 (나눠 받은 경우 처음 수량보다 적다) */
    public record Line(Long orderDetailId, String itemName, int quantity, int remaining, String lineNote) {
    }

    /** 공장에서 만드는 상품. onOrder: 이미 주문·생산 중이라 곧 들어올 수량, low: 그걸 더해도 안전재고 이하 */
    public record ProductionItem(Long itemId, String name, String categoryName, Long factoryId, String factoryName,
                                 int currentStock, int minStockLevel, int onOrder, boolean low) {
    }

    /** 연결할 상품 고르기 목록. factoryId·factoryName: 지금 연결된 다른 공장 (없으면 null) */
    public record Candidate(Long itemId, String name, String categoryName, Long factoryId, String factoryName) {
    }

    public record UpdateRequest(
            @NotBlank(message = "공장 이름을 입력해 주세요.") @Size(max = 60, message = "이름은 60자 이하로 입력해 주세요.") String name,
            @Size(max = 30, message = "연락처는 30자 이하로 입력해 주세요.") String phone,
            @NotNull(message = "생산 기간을 입력해 주세요.")
            @Min(value = 1, message = "생산 기간은 1일 이상이어야 합니다.")
            @Max(value = 90, message = "생산 기간은 90일 이하로 입력해 주세요.") Integer leadTimeDays) {
    }

    /** allowMove: 다른 공장에 연결된 상품을 이 공장으로 옮겨도 되는지 (화면에서 확인을 받았을 때만 true) */
    public record ItemsRequest(
            @NotEmpty(message = "상품을 한 개 이상 골라 주세요.") @Size(max = 500, message = "한 번에 500개까지 처리할 수 있습니다.") List<@NotNull Long> itemIds,
            Boolean allowMove) {
    }
}
