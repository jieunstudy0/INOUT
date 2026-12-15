package com.jstudy.inout.payment.controller;

import com.jstudy.inout.payment.entity.DepositSource;
import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal; // 💡 추가
import org.springframework.web.bind.annotation.*;

import com.jstudy.inout.common.auth.dto.CustomUserDetails; // 💡 추가
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.payment.dto.AdminDepositDto;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.service.AdminDepositService;
import com.jstudy.inout.payment.service.DepositService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "관리자 예치금 관리", description = "가맹점 전체의 예치금 보유 현황 및 변동 내역 조회")
@RestController
@RequestMapping("/api/admin/deposits")
@RequiredArgsConstructor
public class AdminDepositController {

    private final AdminDepositService adminDepositService;
    private final DepositService depositService; 
    private final com.jstudy.inout.payment.service.DepositHistoryDetailService historyDetailService;

    @Operation(summary = "전체 가맹점 예치금 내역 및 요약 조회")
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> getAllDepositHistories(
            @RequestParam(name = "storeId", required = false) Long storeId,
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "keyword", required = false) String keyword,
            Pageable pageable) {
            
        AdminDepositDto.ListResponse response = adminDepositService.getAdminDepositHistory(storeId, type, keyword, pageable);
        return ResponseResult.success("예치금 내역 조회가 완료되었습니다.", response);
    }

    @Operation(summary = "예치금 거래 한 건의 상세", description = "금액·잔액과 함께 그 돈이 생긴 충전 신청·카드 결제·카드 취소·발주·배송 신고를 보여 준다")
    @GetMapping("/{historyId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> getHistoryDetail(@PathVariable("historyId") Long historyId) {
        return ResponseResult.success("예치금 거래 상세 조회가 완료되었습니다.", historyDetailService.forAdmin(historyId));
    }

    @Operation(summary = "가맹점 목록 조회 (셀렉트박스용)")
    @GetMapping("/franchisees")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> getFranchiseeList() {
        List<AdminDepositDto.FranchiseeInfo> list = adminDepositService.getFranchiseeList();
        return ResponseResult.success("가맹점 목록 조회 성공", list);
    }

    @Operation(summary = "가맹점 예치금 수동 지급(충전)")
    @PostMapping("/charge")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> chargeDepositToUser(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody AdminDepositDto.AdminChargeRequest request) {

        DepositDto.ChargeRequest chargeReq = DepositDto.ChargeRequest.builder()
                .amount(request.getAmount())
                .description(request.getDescription())
                .build();


        DepositDto.Response responseData = depositService.chargeDeposit(
                request.getTargetUserId(), 
                userDetails.getUser().getId(),
                null,
                chargeReq,
                DepositSource.manual());   // 본사가 신청 없이 직접 지급
        
        return ResponseResult.success("가맹점 수동 충전이 완료되었습니다.", responseData);
    }
}