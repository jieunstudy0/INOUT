package com.jstudy.inout.stock.controller;

import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.stock.dto.admin.ItemCostDtos;
import com.jstudy.inout.stock.service.ItemCostService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "본사 상품 원가", description = "공급처별 매입가·생산 원가와 지금 재고의 평균 원가 (ADMIN 전용)")
@RestController
@RequestMapping("/api/admin/item-costs")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class ItemCostAdmController {

    private final ItemCostService itemCostService;

    @Operation(summary = "상품별 원가 목록")
    @GetMapping
    public ResponseEntity<?> getRows() {
        return ResponseResult.successWithData(itemCostService.getRows());
    }

    @Operation(summary = "상품 하나의 원가 저장", description = "보낸 공급처만 바꾼다. unitCost를 비우면 지운다. stockCost는 지금 재고의 원가를 바로잡을 때만 보낸다")
    @PutMapping("/{itemId}")
    public ResponseEntity<?> save(@AuthenticationPrincipal CustomUserDetails principal, @PathVariable("itemId") Long itemId,
                                  @Valid @RequestBody ItemCostDtos.SaveRequest request) {
        return ResponseResult.success("원가를 저장했습니다.", itemCostService.save(itemId, request, principal.getUser().getId()));
    }
}
