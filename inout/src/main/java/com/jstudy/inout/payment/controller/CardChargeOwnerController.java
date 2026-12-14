package com.jstudy.inout.payment.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.payment.dto.CardCancelDto;
import com.jstudy.inout.payment.dto.CardChargeDto;
import com.jstudy.inout.payment.service.CardCancelService;
import com.jstudy.inout.payment.service.CardChargeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "가맹점주 카드 충전", description = "토스페이먼츠 카드 결제로 매장 예치금을 바로 충전 (OWNER 전용)")
@RestController
@RequestMapping("/api/owner/card-charges")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class CardChargeOwnerController {

    private final CardChargeService cardChargeService;
    private final CardCancelService cardCancelService;

    @Operation(summary = "카드 충전 내역", description = "우리 매장의 카드 충전(최근 50건)과 각각의 취소 요청")
    @GetMapping
    public ResponseEntity<?> list(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("카드 충전 내역을 불러왔습니다.", cardCancelService.ownerCharges(principal.getUser().getId()));
    }

    @Operation(summary = "카드 충전 취소 요청", description = "본사가 승인하면 예치금에서 빼고 원래 카드 결제를 그 금액만큼 취소합니다.")
    @PostMapping("/{orderId}/cancel-requests")
    public ResponseEntity<?> requestCancel(@AuthenticationPrincipal CustomUserDetails principal,
                                           @PathVariable String orderId,
                                           @RequestBody CardCancelDto.Request request) {
        return ResponseResult.success("카드 충전 취소를 요청했습니다.",
                cardCancelService.request(principal.getUser().getId(), orderId, request.getAmount(), request.getReason()));
    }

    @Operation(summary = "카드 충전 취소 요청 거두기", description = "본사가 승인하기 전에만 거둘 수 있습니다.")
    @PostMapping("/cancel-requests/{cancelId}/withdraw")
    public ResponseEntity<?> withdrawCancel(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable Long cancelId) {
        cardCancelService.withdraw(principal.getUser().getId(), cancelId);
        return ResponseResult.successWithMessage("취소 요청을 거뒀습니다.");
    }

    @Operation(summary = "카드 충전 주문 만들기", description = "결제창을 열기 전에 주문번호와 금액을 저장합니다.")
    @PostMapping
    public ResponseEntity<?> prepare(@AuthenticationPrincipal CustomUserDetails principal,
                                     @RequestBody CardChargeDto.PrepareRequest request) {
        return ResponseResult.success("카드 충전 주문을 만들었습니다.",
                cardChargeService.prepare(principal.getUser().getId(), request.getAmount(), request.getChangeRequestId()));
    }

    @Operation(summary = "카드 결제 승인", description = "결제창에서 돌아온 결제를 승인하고 예치금에 더합니다.")
    @PostMapping("/confirm")
    public ResponseEntity<?> confirm(@AuthenticationPrincipal CustomUserDetails principal,
                                     @RequestBody CardChargeDto.ConfirmRequest request) {
        return ResponseResult.success("카드 충전이 완료되었습니다.",
                cardChargeService.confirm(principal.getUser().getId(), request.getPaymentKey(), request.getOrderId(), request.getAmount()));
    }

    @Operation(summary = "결제창 실패·취소 기록")
    @PostMapping("/{orderId}/fail")
    public ResponseEntity<?> fail(@AuthenticationPrincipal CustomUserDetails principal,
                                  @PathVariable String orderId,
                                  @RequestBody(required = false) CardChargeDto.FailRequest request) {
        cardChargeService.fail(principal.getUser().getId(), orderId,
                request != null ? request.getCode() : null, request != null ? request.getMessage() : null);
        return ResponseResult.successWithMessage("결제 실패를 기록했습니다.");
    }

    @Operation(summary = "카드 충전 결과 조회")
    @GetMapping("/{orderId}")
    public ResponseEntity<?> get(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable String orderId) {
        return ResponseResult.success("카드 충전 결과를 불러왔습니다.", cardChargeService.get(principal.getUser().getId(), orderId));
    }
}
