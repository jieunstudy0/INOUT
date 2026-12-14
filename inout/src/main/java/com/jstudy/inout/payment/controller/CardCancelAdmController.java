package com.jstudy.inout.payment.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.payment.dto.CardCancelDto;
import com.jstudy.inout.payment.entity.CardCancelStatus;
import com.jstudy.inout.payment.service.CardCancelService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "본사 카드 충전 취소", description = "점주의 카드 충전 취소 요청을 승인(카드 일부 취소)·반려 (ADMIN 전용)")
@RestController
@RequestMapping("/api/admin/card-cancels")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class CardCancelAdmController {

    private final CardCancelService cardCancelService;

    @Operation(summary = "카드 충전 취소 요청 목록", description = "status를 비우면 전부")
    @GetMapping
    public ResponseEntity<?> list(@RequestParam(name = "status", required = false) CardCancelStatus status,
                                  @RequestParam(name = "page", defaultValue = "0") int page,
                                  @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseResult.success("카드 충전 취소 요청을 불러왔습니다.", cardCancelService.adminList(status, page, size));
    }

    @Operation(summary = "취소 요청 상세", description = "요청 내용과 예치금 차감·결제사 취소·되돌림 과정")
    @GetMapping("/{cancelId}")
    public ResponseEntity<?> detail(@PathVariable Long cancelId) {
        return ResponseResult.success("카드 충전 취소 요청을 불러왔습니다.", cardCancelService.adminDetail(cancelId));
    }

    @Operation(summary = "승인", description = "매장 예치금에서 빼고 카드 결제를 그 금액만큼 취소합니다.")
    @PostMapping("/{cancelId}/approve")
    public ResponseEntity<?> approve(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable Long cancelId) {
        return ResponseResult.success("카드 충전 취소를 마쳤습니다.", cardCancelService.approve(principal.getUser().getId(), cancelId));
    }

    @Operation(summary = "반려")
    @PostMapping("/{cancelId}/reject")
    public ResponseEntity<?> reject(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable Long cancelId,
                                    @RequestBody CardCancelDto.Reject request) {
        cardCancelService.reject(principal.getUser().getId(), cancelId, request.getReason());
        return ResponseResult.successWithMessage("취소 요청을 반려했습니다.");
    }
}
