package com.jstudy.inout.dashboard.controller;

import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.dashboard.service.DashboardAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "본사 대시보드", description = "먼저 볼 것과 그래프 (ADMIN 전용, /api/admin/** 규칙)")
@RestController
@RequestMapping("/api/admin/dashboard")
@RequiredArgsConstructor
public class DashboardAdminController {

    private final DashboardAdminService dashboardAdminService;

    @Operation(summary = "먼저 볼 것", description = "종류별로 가장 오래 기다린 건과, 배송 요청 기한이 가깝거나 지난 발주")
    @GetMapping("/board")
    public ResponseEntity<?> getBoard() {
        return ResponseResult.successWithData(dashboardAdminService.getBoard());
    }

    @Operation(summary = "그래프", description = "최근 6개월 발주 금액, 최근 한 달 발주가 많은 매장과 많이 나간 상품")
    @GetMapping("/statistics")
    public ResponseEntity<?> getStatistics() {
        return ResponseResult.successWithData(dashboardAdminService.getStatistics());
    }
}
