package com.jstudy.inout.leave.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import com.jstudy.inout.leave.service.LeaveDraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "직원 연차 신청서 임시저장", description = "신청하지 않고 저장해 둔 연차 신청서. 본인만 볼 수 있다 (EMPLOYEE)")
@RestController
@RequestMapping("/api/emp/vacation/drafts")
@PreAuthorize("hasRole('EMPLOYEE')")
@RequiredArgsConstructor
public class LeaveDraftEmpController {

    private final LeaveDraftService leaveDraftService;

    @Operation(summary = "임시저장", description = "점주에게 알리지 않고 저장만 합니다. 한 사람이 20건까지 저장할 수 있습니다.")
    @PostMapping
    public ResponseEntity<?> save(@AuthenticationPrincipal CustomUserDetails principal,
                                  @Valid @RequestBody AnnualLeaveDto.CreateRequest request) {
        return ResponseResult.success("연차 신청서를 임시저장했습니다.", leaveDraftService.save(principal.getUser().getId(), request));
    }

    @Operation(summary = "임시저장 목록 조회", description = "최근에 저장한 것부터 모두 조회합니다.")
    @GetMapping
    public ResponseEntity<?> getMyDrafts(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("임시저장한 신청서 조회가 완료되었습니다.", leaveDraftService.getMyDrafts(principal.getUser().getId()));
    }

    @Operation(summary = "임시저장 한 건 조회")
    @GetMapping("/{draftId}")
    public ResponseEntity<?> getMyDraft(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("draftId") Long draftId) {
        return ResponseResult.success("임시저장한 신청서 조회가 완료되었습니다.", leaveDraftService.getMyDraft(principal.getUser().getId(), draftId));
    }

    @Operation(summary = "임시저장 수정")
    @PutMapping("/{draftId}")
    public ResponseEntity<?> update(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("draftId") Long draftId,
                                    @Valid @RequestBody AnnualLeaveDto.CreateRequest request) {
        leaveDraftService.update(principal.getUser().getId(), draftId, request);
        return ResponseResult.success("연차 신청서를 임시저장했습니다.", draftId);
    }

    @Operation(summary = "임시저장 삭제")
    @DeleteMapping("/{draftId}")
    public ResponseEntity<?> delete(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("draftId") Long draftId) {
        leaveDraftService.delete(principal.getUser().getId(), draftId);
        return ResponseResult.success("임시저장한 신청서를 삭제했습니다.", draftId);
    }

    @Operation(summary = "임시저장한 신청서로 신청", description = "저장해 둔 내용으로 연차를 신청하고 임시저장은 지웁니다. 날짜가 겹치면 409이고 임시저장은 그대로 남습니다.")
    @PostMapping("/{draftId}/submit")
    public ResponseEntity<?> submit(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("draftId") Long draftId) {
        return ResponseResult.success("연차 신청이 완료되었습니다.", leaveDraftService.submit(principal.getUser().getId(), draftId));
    }
}
