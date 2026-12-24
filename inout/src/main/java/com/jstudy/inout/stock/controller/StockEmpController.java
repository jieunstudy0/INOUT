package com.jstudy.inout.stock.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.domain.Page;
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
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.stock.dto.emp.ItemResponse;
import com.jstudy.inout.stock.dto.emp.StockUserDetailResponse;
import com.jstudy.inout.stock.service.StockEmpService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "본사 상품 조회 (직원)", description = "발주할 본사 상품 목록/상세 조회. 매장 재고 사용은 /api/emp/store-stocks")
@RestController
@RequestMapping("/api/emp/stocks")
@RequiredArgsConstructor
public class StockEmpController {

    private final StockEmpService stockEmpService;

    @Operation(summary = "직원용 재고 목록 조회",
               description = "삭제되지 않은 상품만 조회합니다. 상품명으로 부분 검색이 가능합니다.")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @GetMapping
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    public ResponseEntity<?> getEmployeeStockList(
            @Parameter(description = "상품명 검색어 (부분 일치, 생략 시 전체)") @RequestParam(value = "name", required = false) String name,
            @PageableDefault(size = 10, sort = "name", direction = Sort.Direction.ASC) Pageable pageable
    ) {
        Page<ItemResponse> pageResult = stockEmpService.getEmployeeStockList(name, pageable);
        return ResponseResult.success("상품 목록 조회가 완료되었습니다.", pageResult);
    }

    @Operation(summary = "AI 스마트 발주 추천",
               description = "우리 매장 재고와 최근 7일 사용량, 아직 받지 않은 발주로 곧 떨어질 상품과 추천 수량을 계산합니다. 본사에 남은 수량을 넘지 않습니다.")
    @ApiResponse(responseCode = "200", description = "추천 목록 반환")
    @GetMapping("/ai-suggestions")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    public ResponseEntity<?> getAiStockSuggestions(
            @AuthenticationPrincipal CustomUserDetails principal,
            @RequestParam(name = "limit", defaultValue = "8") int limit) {
        return ResponseResult.success("AI 스마트 발주 추천을 불러왔습니다.",
                stockEmpService.getAiStockSuggestions(principal.getUser().getId(), limit));
    }

    @Operation(summary = "직원용 상품 상세 조회",
               description = "상품의 기본 정보와 현재 재고를 반환합니다. 삭제된 상품은 조회되지 않습니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공"),
            @ApiResponse(responseCode = "404", description = "상품 없음 또는 삭제된 상품")
    })
    @GetMapping("/{itemId}")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    public ResponseEntity<?> getStockDetail(
            @Parameter(description = "조회할 상품 ID") @PathVariable("itemId") Long itemId) {
        StockUserDetailResponse detail = stockEmpService.getEmployeeStockDetail(itemId);
        return ResponseResult.success("재고 상세 조회가 완료되었습니다.", detail);
    }
}