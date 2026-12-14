package com.jstudy.inout.contract.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.contract.dto.ContractDtos;
import com.jstudy.inout.contract.service.WorkContractService;
import com.jstudy.inout.contract.service.WorkContractService.Actor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "직원 근로계약서", description = "내 근로계약서 작성·서명·조회")
@RestController
@RequestMapping("/api/emp/contracts")
@PreAuthorize("hasRole('EMPLOYEE')")
@RequiredArgsConstructor
public class ContractEmpController {

    private final WorkContractService contractService;

    @Operation(summary = "내 근로계약서 목록")
    @GetMapping
    public ResponseEntity<?> getList(@AuthenticationPrincipal CustomUserDetails principal, @PageableDefault(size = 10) Pageable pageable) {
        return ResponseResult.success("근로계약서 목록을 불러왔습니다.",
                contractService.getList(actor(principal), new WorkContractService.Filter(null, null, List.of(), null), pageable));
    }

    @Operation(summary = "새로 쓰기", description = "끝나지 않은 계약서가 있으면 만들 수 없습니다. 이 매장에서 체결한 계약이 있으면 그 내용을 채워 시작합니다.")
    @PostMapping
    public ResponseEntity<?> create(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("근로계약서를 만들었습니다.", contractService.create(principal.getUser().getId()));
    }

    @Operation(summary = "근로계약서 상세")
    @GetMapping("/{id}")
    public ResponseEntity<?> getDetail(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable(name = "id") Long id) {
        return ResponseResult.success("근로계약서를 불러왔습니다.", contractService.getDetail(actor(principal), id));
    }

    @Operation(summary = "근로계약서 고치기", description = "쓰는 중이면 그대로 저장합니다. 보낸 뒤에는 이유가 필요하고 서명이 풀립니다. 체결된 계약서면 변경 계약을 새로 만듭니다.")
    @PutMapping("/{id}")
    public ResponseEntity<?> edit(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable(name = "id") Long id,
                                  @Valid @RequestBody ContractDtos.EditRequest request) {
        return ResponseResult.success("근로계약서를 저장했습니다.", contractService.edit(actor(principal), id, request));
    }

    @Operation(summary = "서명", description = "보던 내용(revision)이 그사이 바뀌었으면 CONTRACT_REVISION_CHANGED로 거절합니다.")
    @PostMapping("/{id}/sign")
    public ResponseEntity<?> sign(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable(name = "id") Long id,
                                  @Valid @RequestBody ContractDtos.SignRequest request) {
        return ResponseResult.success("서명했습니다.", contractService.sign(actor(principal), id, request));
    }

    @Operation(summary = "취소", description = "체결 전의 계약서만. 보낸 뒤에는 이유가 필요합니다.")
    @PostMapping("/{id}/cancel")
    public ResponseEntity<?> cancel(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable(name = "id") Long id,
                                    @Valid @RequestBody ContractDtos.CancelRequest request) {
        return ResponseResult.success("취소했습니다.", contractService.cancel(actor(principal), id, request.reason()));
    }

    private static Actor actor(CustomUserDetails principal) {
        return Actor.worker(principal.getUser().getId());
    }
}
