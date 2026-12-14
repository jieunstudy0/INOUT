package com.jstudy.inout.ai.agent.controller;

import com.jstudy.inout.ai.agent.dto.AgentChatRequest;
import com.jstudy.inout.ai.agent.service.AgentService;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "AI 어시스턴트", description = "질문을 받아 역할별 조회·초안 도구를 골라 쓰고, 관련 화면으로 안내한다. 결제·승인은 하지 않는다 (ADMIN / OWNER / EMPLOYEE)")
@RestController
@RequestMapping("/api/ai/agent")
@RequiredArgsConstructor
public class AgentController {

    private final AgentService agentService;

    @Operation(summary = "어시스턴트를 쓸 수 있는지와 첫 화면 (끈 상태는 오류가 아니라 enabled=false)")
    @GetMapping("/status")
    public ResponseEntity<?> status(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("AI 어시스턴트 상태", agentService.status(principal));
    }

    @Operation(summary = "질문하기 (답변·화면 이동 버튼·초안·확인한 일)")
    @PostMapping("/chat")
    public ResponseEntity<?> chat(@AuthenticationPrincipal CustomUserDetails principal,
                                  @Valid @RequestBody AgentChatRequest request) {
        return ResponseResult.success("AI 어시스턴트 답변", agentService.chat(principal, request));
    }

    @Operation(summary = "대화 다시 불러오기 (만료됐거나 내 대화가 아니면 404)")
    @GetMapping("/conversations/{conversationId}")
    public ResponseEntity<?> conversation(@AuthenticationPrincipal CustomUserDetails principal,
                                          @PathVariable("conversationId") String conversationId) {
        return ResponseResult.success("AI 어시스턴트 대화", agentService.conversation(principal, conversationId));
    }

    @Operation(summary = "대화 지우기 (새 대화)")
    @DeleteMapping("/conversations/{conversationId}")
    public ResponseEntity<?> deleteConversation(@AuthenticationPrincipal CustomUserDetails principal,
                                                @PathVariable("conversationId") String conversationId) {
        agentService.deleteConversation(principal, conversationId);
        return ResponseResult.successWithMessage("AI 어시스턴트 대화를 지웠습니다.");
    }
}
