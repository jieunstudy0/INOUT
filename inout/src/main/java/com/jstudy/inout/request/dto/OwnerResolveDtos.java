package com.jstudy.inout.request.dto;

import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 점주가 받은 요청을 요청 상세에서 바로 고칠 때 쓰는 값.
 * targetId는 대상을 고르지 않고 보낸 요청에서만 쓴다. 요청에 대상이 있으면 서버가 그 대상을 쓴다.
 * message는 직원에게 보이는 답변이고, 비우면 무엇을 고쳤는지가 답변이 된다.
 */
public final class OwnerResolveDtos {

    private OwnerResolveDtos() {
    }

    /** 고를 수 있는 대상 하나. name: "발주 #12"처럼 무엇인지, detail: 고를 때 구분할 설명 */
    public record TargetOption(Long id, String name, String detail) {
    }

    /**
     * 처리 칸에 보여 줄 대상의 지금 값. 요청 종류에 맞는 것 하나만 있고 나머지는 null이다.
     *
     * @param options 대상을 고르지 않고 보낸 요청이면 고를 수 있는 대상 (요청에 대상이 있으면 빈 목록)
     */
    public record Task(ChangeRequestRefType targetType, List<TargetOption> options,
                       StockTarget stock, OrderTarget order, LeaveTarget leave, ProfileTarget profile) {
    }

    public record StockTarget(Long id, String itemName, String imageUrl, String unitDescription, int quantity) {
    }

    /** changeable: 아직 고치거나 취소할 수 있는지 (본사가 처리하기 전) */
    public record OrderTarget(Long id, OrderStatus status, boolean paid, boolean changeable, Long totalPrice,
                              LocalDateTime requestDate, String requestUserName, List<OrderTargetLine> lines) {
    }

    public record OrderTargetLine(Long orderDetailId, String itemName, String imageUrl, Long unitPrice, int quantity) {
    }

    public record LeaveTarget(Long id, LocalDate startDate, LocalDate endDate, LeaveType type, LeaveStatus status,
                              String reason, boolean changeable) {
    }

    public record ProfileTarget(Long id, String name, String phone) {
    }

    public record StockResolve(Long targetId,
                               @NotNull(message = "실제 수량을 입력해 주세요.")
                               @Min(value = 0, message = "실제 수량은 0개 이상이어야 합니다.")
                               @Max(value = 99_999, message = "실제 수량은 99,999개 이하로 입력해 주세요.") Integer actualQuantity,
                               @Size(max = 255, message = "답변은 255자 이하로 입력해 주세요.") String message) {
    }

    /** 품목 하나의 새 수량 (0이면 뺀다) */
    public record OrderLine(@NotNull Long orderDetailId,
                            @NotNull(message = "수량을 입력해 주세요.")
                            @Min(value = 0, message = "수량은 0개 이상이어야 합니다.")
                            @Max(value = 99_999, message = "수량은 99,999개 이하로 입력해 주세요.") Integer quantity) {
    }

    public record OrderResolve(Long targetId, @NotEmpty(message = "발주 품목이 없습니다.") @Valid List<OrderLine> lines,
                               @Size(max = 255, message = "답변은 255자 이하로 입력해 주세요.") String message) {
    }

    public record LeaveResolve(Long targetId,
                               @NotNull(message = "시작일을 골라 주세요.") LocalDate startDate,
                               @NotNull(message = "종료일을 골라 주세요.") LocalDate endDate,
                               @NotNull(message = "연차 종류를 골라 주세요.") LeaveType type,
                               @Size(max = 255, message = "답변은 255자 이하로 입력해 주세요.") String message) {
    }

    public record ProfileResolve(@NotBlank(message = "이름을 입력해 주세요.") @Size(max = 50, message = "이름은 50자 이하로 입력해 주세요.") String name,
                                 @NotBlank(message = "연락처를 입력해 주세요.") @Size(max = 20, message = "연락처는 20자 이하로 입력해 주세요.") String phone,
                                 @Size(max = 255, message = "답변은 255자 이하로 입력해 주세요.") String message) {
    }

    /** 발주나 연차를 취소한다 */
    public record CancelResolve(Long targetId, @Size(max = 255, message = "답변은 255자 이하로 입력해 주세요.") String message) {
    }
}
