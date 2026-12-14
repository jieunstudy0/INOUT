package com.jstudy.inout.sales.controller;

import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.sales.service.SupplySalesService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "본사 공급 매출", description = "본사가 매장에 상품을 공급하고 받은 돈 (ADMIN 전용)")
@RestController
@RequestMapping("/api/admin/sales")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class SupplySalesAdmController {

    private final SupplySalesService supplySalesService;

    @Operation(summary = "공급 매출", description = "기간의 결제·환불·순매출, 최근 6개월, 매장별, 상품별. 날짜를 비우면 이번 달 1일부터 오늘까지")
    @GetMapping
    public ResponseEntity<?> getReport(
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseResult.successWithData(supplySalesService.getReport(from, to));
    }
}
