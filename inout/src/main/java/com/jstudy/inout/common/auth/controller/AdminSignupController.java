package com.jstudy.inout.common.auth.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.auth.dto.SignupApprovalDto;
import com.jstudy.inout.common.auth.service.SignupApprovalService;
import com.jstudy.inout.common.dto.ResponseResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "가입 승인", description = "이메일로 가입한 사람의 역할·소속 매장·재직 상태를 정해 승인하거나 반려 (ADMIN)")
@RestController
@RequestMapping("/api/admin/signups")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminSignupController {

    private final SignupApprovalService signupApprovalService;

    @Operation(summary = "승인 대기 중인 가입 신청")
    @GetMapping
    public ResponseEntity<?> getPending() {
        return ResponseResult.success("가입 신청 목록을 불러왔습니다.", signupApprovalService.getPendingSignups());
    }

    @Operation(summary = "가입 승인", description = "role = EMPLOYEE | OWNER, status = ACTIVE | ON_LEAVE, storeId = 소속 매장. 승인하면 로그인할 수 있습니다.")
    @PostMapping("/{userId}/approve")
    public ResponseEntity<?> approve(@PathVariable("userId") Long userId,
                                     @RequestBody @Valid SignupApprovalDto.ApproveRequest request,
                                     @AuthenticationPrincipal CustomUserDetails principal) {
        signupApprovalService.approve(principal.getUser().getId(), userId, request);
        return ResponseResult.successWithMessage("가입을 승인했습니다.");
    }

    @Operation(summary = "가입 반려", description = "사유를 메일로 알리고 가입 신청을 지웁니다.")
    @PostMapping("/{userId}/reject")
    public ResponseEntity<?> reject(@PathVariable("userId") Long userId,
                                    @RequestBody @Valid SignupApprovalDto.RejectRequest request,
                                    @AuthenticationPrincipal CustomUserDetails principal) {
        signupApprovalService.reject(principal.getUser().getId(), userId, request.reason());
        return ResponseResult.successWithMessage("가입 신청을 반려했습니다.");
    }
}
