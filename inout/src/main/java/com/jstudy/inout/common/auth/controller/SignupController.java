package com.jstudy.inout.common.auth.controller;

import com.jstudy.inout.common.auth.dto.EmailCodeDto;
import com.jstudy.inout.common.auth.service.EmailVerificationService;
import com.jstudy.inout.common.auth.service.UserManageService;
import com.jstudy.inout.common.dto.ResponseResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "회원가입 준비", description = "로그인 전에 쓰는 이메일 인증번호와 근무할 매장 목록")
@RestController
@RequestMapping("/api/user/public")
@RequiredArgsConstructor
public class SignupController {

    private final EmailVerificationService emailVerificationService;
    private final UserManageService userManageService;

    @Operation(summary = "근무할 매장 목록", description = "매장 이름과 주소만 준다. 본사 사무실은 빠진다.")
    @GetMapping("/stores")
    public ResponseEntity<?> getStores() {
        return ResponseResult.success("매장 목록 조회가 완료되었습니다.", userManageService.getSignupStores());
    }

    @Operation(summary = "이메일 인증번호 받기", description = "이미 가입한 이메일이면 DUPLICATE_EMAIL. 60초에 한 번, 1시간에 5번까지.")
    @PostMapping("/email-code")
    public ResponseEntity<?> sendCode(@RequestBody @Valid EmailCodeDto.SendRequest request) {
        emailVerificationService.sendCode(request.email());
        return ResponseResult.successWithMessage("인증번호를 보냈습니다.");
    }

    @Operation(summary = "이메일 인증번호 확인", description = "맞으면 가입할 때 보낼 emailToken을 준다 (30분 동안 한 번).")
    @PostMapping("/email-code/verify")
    public ResponseEntity<?> verifyCode(@RequestBody @Valid EmailCodeDto.VerifyRequest request) {
        return ResponseResult.success("이메일 인증이 완료되었습니다.",
                Map.of("emailToken", emailVerificationService.verifyCode(request.email(), request.code())));
    }
}
