package com.jstudy.inout.request.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.request.dto.OwnerResolveDtos.CancelResolve;
import com.jstudy.inout.request.dto.OwnerResolveDtos.LeaveResolve;
import com.jstudy.inout.request.dto.OwnerResolveDtos.OrderResolve;
import com.jstudy.inout.request.dto.OwnerResolveDtos.ProfileResolve;
import com.jstudy.inout.request.dto.OwnerResolveDtos.StockResolve;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.OwnerResolveService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 점주가 받은 요청을 요청 상세에서 바로 고친다. 고치면 요청도 함께 완료된다 */
@Tag(name = "수정 요청 처리 (점주)", description = "매장 재고 정정, 발주 수정·취소, 연차 변경·취소, 내 정보 수정")
@RestController
@RequestMapping("/api/change-requests")
@RequiredArgsConstructor
public class OwnerResolveController {

    private final OwnerResolveService ownerResolveService;

    @Operation(summary = "요청을 보낼 때 고를 대상", description = "매장 재고는 우리 매장 것, 발주와 연차는 내가 올린 것 중 아직 바꿀 수 있는 것")
    @GetMapping("/targets")
    public ResponseEntity<?> getTargets(@AuthenticationPrincipal CustomUserDetails principal,
                                        @RequestParam("category") ChangeRequestCategory category) {
        return ResponseResult.success("대상 조회가 완료되었습니다.", ownerResolveService.getTargets(id(principal), category));
    }

    @Operation(summary = "고칠 대상의 지금 값", description = "대상을 고르지 않고 보낸 요청이면 고를 수 있는 대상이 options로 옵니다. 고른 것은 targetId로 보냅니다.")
    @GetMapping("/{requestId}/task")
    public ResponseEntity<?> getTask(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("requestId") Long requestId,
                                     @RequestParam(name = "targetId", required = false) Long targetId) {
        return ResponseResult.success("처리할 대상 조회가 완료되었습니다.", ownerResolveService.getTask(id(principal), role(principal), requestId, targetId));
    }

    @Operation(summary = "매장 재고를 실제 수량으로 고치고 요청 완료")
    @PostMapping("/{requestId}/resolve/stock")
    public ResponseEntity<?> resolveStock(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("requestId") Long requestId,
                                          @RequestBody @Valid StockResolve request) {
        ownerResolveService.resolveStock(id(principal), role(principal), requestId, request);
        return ResponseResult.successWithMessage("매장 재고를 고쳤습니다.");
    }

    @Operation(summary = "발주 수량을 고치고 요청 완료", description = "본사가 처리하기 전까지. 결제한 발주면 차액을 예치금에서 더 결제하거나 돌려줍니다.")
    @PostMapping("/{requestId}/resolve/order")
    public ResponseEntity<?> resolveOrder(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("requestId") Long requestId,
                                          @RequestBody @Valid OrderResolve request) {
        ownerResolveService.resolveOrder(id(principal), role(principal), requestId, request);
        return ResponseResult.successWithMessage("발주 수량을 고쳤습니다.");
    }

    @Operation(summary = "발주를 취소하고 요청 완료", description = "본사가 처리하기 전까지. 결제한 발주면 전액을 예치금에 돌려줍니다.")
    @PostMapping("/{requestId}/resolve/order/cancel")
    public ResponseEntity<?> cancelOrder(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("requestId") Long requestId,
                                         @RequestBody @Valid CancelResolve request) {
        ownerResolveService.cancelOrder(id(principal), role(principal), requestId, request);
        return ResponseResult.successWithMessage("발주를 취소했습니다.");
    }

    @Operation(summary = "연차 날짜·종류를 바꾸고 요청 완료", description = "이미 승인한 연차도 됩니다. 바꾸면 승인된 연차가 됩니다.")
    @PostMapping("/{requestId}/resolve/leave")
    public ResponseEntity<?> resolveLeave(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("requestId") Long requestId,
                                          @RequestBody @Valid LeaveResolve request) {
        ownerResolveService.resolveLeave(id(principal), role(principal), requestId, request);
        return ResponseResult.successWithMessage("연차를 바꿨습니다.");
    }

    @Operation(summary = "연차를 취소하고 요청 완료")
    @PostMapping("/{requestId}/resolve/leave/cancel")
    public ResponseEntity<?> cancelLeave(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("requestId") Long requestId,
                                         @RequestBody @Valid CancelResolve request) {
        ownerResolveService.cancelLeave(id(principal), role(principal), requestId, request);
        return ResponseResult.successWithMessage("연차를 취소했습니다.");
    }

    @Operation(summary = "직원 이름·연락처를 고치고 요청 완료")
    @PostMapping("/{requestId}/resolve/profile")
    public ResponseEntity<?> resolveProfile(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("requestId") Long requestId,
                                            @RequestBody @Valid ProfileResolve request) {
        ownerResolveService.resolveProfile(id(principal), role(principal), requestId, request);
        return ResponseResult.successWithMessage("직원 정보를 고쳤습니다.");
    }

    private static Long id(CustomUserDetails principal) {
        return principal.getUser().getId();
    }

    private static ActorRole role(CustomUserDetails principal) {
        return ActorRole.from(principal.getAuthorities());
    }
}
