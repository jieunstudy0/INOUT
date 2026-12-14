package com.jstudy.inout.stock.controller;

import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.stock.dto.admin.VendorCreateRequest;
import com.jstudy.inout.stock.service.VendorAdmService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "협력사", description = "본사 구매 발주를 받는 협력사와 생산 요청을 받는 자체 공장 (ADMIN 전용)")
@RestController
@RequestMapping("/api/admin/vendors")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class VendorAdmController {

    private final VendorAdmService vendorAdmService;

    @Operation(summary = "협력사·공장 목록", description = "상품 상세에서 협력사·생산 공장을 고를 때 쓴다. 이름 순. type: SUPPLIER(협력사) | FACTORY(자체 공장)")
    @GetMapping
    public ResponseEntity<?> list() {
        return ResponseResult.success("협력사 목록 조회가 완료되었습니다.", vendorAdmService.list());
    }

    @Operation(summary = "협력사·공장 등록", description = "이름·연락처·걸리는 날(공장은 생산 기간)·종류. 같은 이름은 거절")
    @PostMapping
    public ResponseEntity<?> create(@RequestBody @Valid VendorCreateRequest request) {
        return ResponseResult.success("등록했습니다.", vendorAdmService.create(request));
    }
}
