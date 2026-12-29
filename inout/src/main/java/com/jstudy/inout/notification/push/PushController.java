package com.jstudy.inout.notification.push;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Collections;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "휴대폰 알림", description = "이 기기에서 알림 받기 켜고 끄기 (모든 역할)")
@RestController
@RequestMapping("/api/push")
@RequiredArgsConstructor
public class PushController {

    private final PushService pushService;

    @Operation(summary = "브라우저에 줄 공개 키", description = "서버에 열쇠가 없으면 publicKey가 null이고, 휴대폰 알림을 쓸 수 없습니다.")
    @GetMapping("/config")
    public ResponseEntity<?> config() {
        return ResponseResult.success("휴대폰 알림 설정 조회가 완료되었습니다.",
                Collections.singletonMap("publicKey", pushService.publicKey()));
    }

    @Operation(summary = "이 기기에서 알림 받기", description = "이미 등록된 기기면 주인을 지금 로그인한 사람으로 바꿉니다.")
    @PostMapping("/subscriptions")
    public ResponseEntity<?> subscribe(@AuthenticationPrincipal CustomUserDetails principal,
                                       @Valid @RequestBody PushRequest.Subscribe request) {
        pushService.subscribe(principal.getUser().getId(), request);
        return ResponseResult.successWithMessage("이 기기로 알림을 보냅니다.");
    }

    @Operation(summary = "이 기기에서 알림 끄기")
    @DeleteMapping("/subscriptions")
    public ResponseEntity<?> unsubscribe(@AuthenticationPrincipal CustomUserDetails principal,
                                         @Valid @RequestBody PushRequest.Unsubscribe request) {
        pushService.unsubscribe(principal.getUser().getId(), request.endpoint());
        return ResponseResult.successWithMessage("이 기기로 알림을 보내지 않습니다.");
    }
}
