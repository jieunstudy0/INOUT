package com.jstudy.inout.common.auth.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.auth.dto.SocialOnboardingRequest;
import com.jstudy.inout.common.auth.service.SocialOnboardingService;
import com.jstudy.inout.common.dto.ResponseResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "소셜 온보딩", description = "Google 소셜 최초 가입 후 역할 선택 및 프로필 완성 API")
@RestController
@RequestMapping("/api/auth/social")
@RequiredArgsConstructor
public class SocialOnboardingController {

    private final SocialOnboardingService socialOnboardingService;

    @Operation(
            summary = "소셜 가입 신청",
            description = "처음 들어온 소셜 사용자(ROLE_GUEST)가 실명·연락처·생년월일과 신청할 역할·근무할 매장을 보냅니다. " +
                          "이메일 가입과 같이 본사가 승인해야 로그인할 수 있으며, 로그인 토큰은 주지 않습니다."
    )
    @PostMapping("/complete-profile")
    @PreAuthorize("hasRole('GUEST')")
    public ResponseEntity<?> completeProfile(
            @AuthenticationPrincipal CustomUserDetails principal,
            @RequestBody @Valid SocialOnboardingRequest request
    ) {
        socialOnboardingService.complete(principal.getUser().getId(), request);
        return ResponseResult.successWithMessage("가입 신청이 접수되었습니다.");
    }
}
