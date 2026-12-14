package com.jstudy.inout.contract.controller;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "본사 근로계약서", description = "모든 매장의 근로계약서 조회·수정. 당사자가 아니라 서명·취소는 할 수 없습니다")
@RestController
@RequestMapping("/api/admin/contracts")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class ContractAdmController {

    private final WorkContractService contractService;

    @Operation(summary = "근로계약서 목록", description = "매장·직원·상태·이름으로 거릅니다. 직원이 쓰는 중인 계약서는 보이지 않습니다.")
    @GetMapping
    public ResponseEntity<?> getList(@AuthenticationPrincipal CustomUserDetails principal,
                                     @RequestParam(name = "status", required = false) List<ContractStatus> status,
                                     @RequestParam(name = "storeId", required = false) Long storeId,
                                     @RequestParam(name = "workerId", required = false) Long workerId,
                                     @RequestParam(name = "keyword", required = false) String keyword,
                                     @PageableDefault(size = 10) Pageable pageable) {
        return ResponseResult.success("근로계약서 목록을 불러왔습니다.",
                contractService.getList(actor(principal), new WorkContractService.Filter(workerId, storeId, status, keyword), pageable));
    }

    @Operation(summary = "근로계약서 상세")
    @GetMapping("/{id}")
    public ResponseEntity<?> getDetail(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable(name = "id") Long id) {
        return ResponseResult.success("근로계약서를 불러왔습니다.", contractService.getDetail(actor(principal), id));
    }

    @Operation(summary = "근로계약서 고치기", description = "이유가 필요하고, 고치면 서명이 풀려 직원과 점주가 다시 서명해야 합니다. 체결된 계약서면 변경 계약을 새로 만듭니다.")
    @PutMapping("/{id}")
    public ResponseEntity<?> edit(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable(name = "id") Long id,
                                  @Valid @RequestBody ContractDtos.EditRequest request) {
        return ResponseResult.success("근로계약서를 저장했습니다.", contractService.edit(actor(principal), id, request));
    }

    private static Actor actor(CustomUserDetails principal) {
        return Actor.hq(principal.getUser().getId());
    }
}
