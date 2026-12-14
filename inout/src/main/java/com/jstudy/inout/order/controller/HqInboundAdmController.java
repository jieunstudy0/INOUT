package com.jstudy.inout.order.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.order.dto.SupplierDeclineRequest;
import com.jstudy.inout.order.entity.InboundStage;
import com.jstudy.inout.order.service.HqInboundViewService;
import com.jstudy.inout.order.service.HqSupplierReplyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "본사 입고", description = "본사가 공장·협력사에 낸 입고 요청의 목록·상세와 협력사 수락·거절 (ADMIN 전용)")
@RestController
@RequestMapping("/api/admin/inbound")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class HqInboundAdmController {

    private final HqInboundViewService viewService;
    private final HqSupplierReplyService replyService;

    @Operation(summary = "입고 요청 목록",
               description = "stage를 여러 개 줄 수 있다. DRAFT(AI 초안) · REQUESTED(수락 대기) · ACCEPTED(입고 예정) · COMPLETED(입고 완료) · CLOSED(취소·거절). "
                       + "단계별 건수(counts)는 stage와 상관없이 모두 온다. keyword(요청번호·품목·공장/협력사·작성자)를 주면 건수도 찾은 것만 센다.")
    @GetMapping
    public ResponseEntity<?> getList(@RequestParam(name = "stage") List<InboundStage> stages,
                                     @RequestParam(name = "keyword", required = false) String keyword) {
        return ResponseResult.success("입고 요청 목록 조회가 완료되었습니다.", viewService.getList(stages, keyword));
    }

    @Operation(summary = "입고 요청 상세", description = "매장 발주 번호를 주면 404.")
    @GetMapping("/{id}")
    public ResponseEntity<?> getDetail(@PathVariable(name = "id") Long id) {
        return ResponseResult.success("입고 요청 상세 조회가 완료되었습니다.", viewService.getDetail(id));
    }

    @Operation(summary = "협력사 수락", description = "수락 대기 → 입고 예정. 이때 본사 창고로 오는 배송이 시작된다. 공장은 생산 시작이 수락이다.")
    @PostMapping("/{id}/accept")
    public ResponseEntity<?> accept(@PathVariable(name = "id") Long id, @AuthenticationPrincipal CustomUserDetails principal) {
        replyService.accept(id, principal.getUser().getId());
        return ResponseResult.successWithMessage("협력사 수락을 기록했습니다.");
    }

    @Operation(summary = "협력사 거절 · 요청 취소", description = "수락하기 전에만 닫을 수 있다. 이유는 필수.")
    @PostMapping("/{id}/decline")
    public ResponseEntity<?> decline(@PathVariable(name = "id") Long id, @RequestBody @Valid SupplierDeclineRequest request,
                                     @AuthenticationPrincipal CustomUserDetails principal) {
        replyService.decline(id, principal.getUser().getId(), request.reason());
        return ResponseResult.successWithMessage("입고 요청을 거절로 닫았습니다.");
    }
}
