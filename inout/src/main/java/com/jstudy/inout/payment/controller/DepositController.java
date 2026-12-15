package com.jstudy.inout.payment.controller;

import com.jstudy.inout.payment.entity.DepositSource;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.dto.DepositEmpDto; 
import com.jstudy.inout.payment.service.DepositService;
import com.jstudy.inout.payment.service.DepositEmpService; 
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable; 
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "예치금 관리", description = "예치금 충전·환불 및 직원 조회 API")
@RestController
@RequestMapping("/api") 
@RequiredArgsConstructor
public class DepositController {

    private final DepositService depositService;
    private final DepositEmpService depositEmpService; 
    private final com.jstudy.inout.payment.service.DepositHistoryDetailService historyDetailService;

    @Operation(summary = "나의 예치금 및 거래 내역 조회 (직원용)",
               description = "매장 단위 예치금 지갑 잔액·이력을 조회합니다. 충전은 점주 신청 후 본사 승인으로만 반영됩니다.")
    @GetMapping("/emp/deposit") 
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')") 
    public ResponseEntity<?> getMyDeposit(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            Pageable pageable) {

        DepositEmpDto.HistoryResponse response = 
                depositEmpService.getMyDepositHistory(userDetails.getUser().getId(), pageable);
        return ResponseResult.success("예치금 내역 조회가 완료되었습니다.", response);
    }

    @Operation(summary = "매장 예치금 거래 한 건의 상세 (직원용)", description = "[매장 예치금] 목록에 보이는 계좌의 거래만 볼 수 있다")
    @GetMapping("/emp/deposit/{historyId}")
    @PreAuthorize("hasRole('EMPLOYEE')")
    public ResponseEntity<?> getMyDepositDetail(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable("historyId") Long historyId) {
        return ResponseResult.success("예치금 거래 상세 조회가 완료되었습니다.",
                historyDetailService.forEmployee(historyId, userDetails.getUser().getId()));
    }

    @Operation(summary = "예치금 환불 (관리자용)")
    @PostMapping("/deposit/refund")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> refund(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody DepositDto.RefundRequest request) {

        Long adminId = userDetails.getUser().getId();
        DepositDto.Response responseData = depositService.refundDeposit(
                request.getTargetUserId(), adminId, request, DepositSource.manual());   // 본사가 직접 환불

        return ResponseResult.successWithData(responseData);
    }
}