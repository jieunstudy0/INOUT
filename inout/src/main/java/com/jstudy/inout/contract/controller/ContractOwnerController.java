package com.jstudy.inout.contract.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.contract.dto.ContractDtos;
import com.jstudy.inout.contract.entity.ContractStatus;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "점주 근로계약서", description = "우리 매장 직원의 근로계약서 조회·수정·서명")
@RestController
@RequestMapping("/api/owner/contracts")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class ContractOwnerController {

    private final WorkContractService contractService;

    @Operation(summary = "우리 매장 근로계약서 목록")
    @GetMapping
    public ResponseEntity<?> getList(@AuthenticationPrincipal CustomUserDetails principal,
                                     @RequestParam(name = "status", required = false) List<ContractStatus> status,
                                     @RequestParam(name = "workerId", required = false) Long workerId,
                                     @RequestParam(name = "keyword", required = false) String keyword,
                                     @PageableDefault(size = 10) Pageable pageable) {
        return ResponseResult.success("근로계약서 목록을 불러왔습니다.",
                contractService.getList(actor(principal), new WorkContractService.Filter(workerId, null, status, keyword), pageable));
    }

    @Operation(summary = "계약서를 쓰지 않은 직원")
    @GetMapping("/missing")
    public ResponseEntity<?> getMissing(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("계약서를 쓰지 않은 직원을 불러왔습니다.", contractService.getWorkersWithoutContract(actor(principal).storeId()));
    }

    @Operation(summary = "작성 요청", description = "계약서를 쓰지 않은 직원에게 알림을 보냅니다.")
    @PostMapping("/missing/{workerId}/request")
    public ResponseEntity<?> requestWriting(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable(name = "workerId") Long workerId) {
        Actor actor = actor(principal);
        contractService.requestWriting(actor.userId(), actor.storeId(), workerId);
        return ResponseResult.success("작성을 요청했습니다.", null);
    }

    @Operation(summary = "근로계약서 상세")
    @GetMapping("/{id}")
    public ResponseEntity<?> getDetail(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable(name = "id") Long id) {
        return ResponseResult.success("근로계약서를 불러왔습니다.", contractService.getDetail(actor(principal), id));
    }

    @Operation(summary = "근로계약서 고치기", description = "이유가 필요하고, 고치면 서명이 풀려 직원 확인부터 다시 합니다. 체결된 계약서면 변경 계약을 새로 만듭니다.")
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
        if (principal.getUser().getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED);
        }
        return Actor.owner(principal.getUser().getId(), principal.getUser().getStore().getId());
    }
}
