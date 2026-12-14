package com.jstudy.inout.stock.controller;

import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.stock.dto.admin.FactoryDtos;
import com.jstudy.inout.stock.service.FactoryAdmService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "자체 공장", description = "공장 정보, 생산 상품 연결, 진행 중인 생산 요청 (ADMIN 전용). 등록은 POST /api/admin/vendors")
@RestController
@RequestMapping("/api/admin/factories")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class FactoryAdmController {

    private final FactoryAdmService factoryAdmService;

    @Operation(summary = "공장 화면", description = "모든 공장의 정보, 진행 중인 생산 요청(예정일 순), 생산 상품(재고·주문 중 수량·부족 여부)")
    @GetMapping
    public ResponseEntity<?> overview() {
        return ResponseResult.success("공장 조회가 완료되었습니다.", factoryAdmService.overview());
    }

    @Operation(summary = "공장 정보 수정", description = "이름·연락처·생산 기간")
    @PutMapping("/{factoryId}")
    public ResponseEntity<?> update(@PathVariable(name = "factoryId") Long factoryId,
                                    @RequestBody @Valid FactoryDtos.UpdateRequest request) {
        factoryAdmService.update(factoryId, request);
        return ResponseResult.success("공장 정보를 수정했습니다.", null);
    }

    @Operation(summary = "생산 중단", description = "이유와 재개 예정일(선택). 중단 중에는 새 요청의 기본 공급처가 주 협력사가 된다")
    @PostMapping("/{factoryId}/pause")
    public ResponseEntity<?> pause(@PathVariable(name = "factoryId") Long factoryId,
                                   @RequestBody @Valid FactoryDtos.PauseRequest request) {
        factoryAdmService.pause(factoryId, request);
        return ResponseResult.success("생산을 중단했습니다.", null);
    }

    @Operation(summary = "생산 재개")
    @PostMapping("/{factoryId}/resume")
    public ResponseEntity<?> resume(@PathVariable(name = "factoryId") Long factoryId) {
        factoryAdmService.resume(factoryId);
        return ResponseResult.success("생산을 재개했습니다.", null);
    }

    @Operation(summary = "연결할 상품 목록", description = "이 공장에 아직 연결되지 않은 활성 상품과, 지금 연결된 다른 공장")
    @GetMapping("/{factoryId}/candidates")
    public ResponseEntity<?> candidates(@PathVariable(name = "factoryId") Long factoryId) {
        return ResponseResult.success("상품 목록 조회가 완료되었습니다.", factoryAdmService.candidates(factoryId));
    }

    @Operation(summary = "생산 상품 연결", description = "여러 상품을 한 번에 연결. 다른 공장의 상품은 allowMove=true일 때만 옮긴다")
    @PostMapping("/{factoryId}/items")
    public ResponseEntity<?> connect(@PathVariable(name = "factoryId") Long factoryId,
                                     @RequestBody @Valid FactoryDtos.ItemsRequest request) {
        factoryAdmService.connectItems(factoryId, request);
        return ResponseResult.success("생산 상품을 연결했습니다.", null);
    }

    @Operation(summary = "생산 상품 연결 해제", description = "이 공장에 연결된 상품만 푼다. 진행 중인 생산 요청은 그대로")
    @PostMapping("/{factoryId}/items/disconnect")
    public ResponseEntity<?> disconnect(@PathVariable(name = "factoryId") Long factoryId,
                                        @RequestBody @Valid FactoryDtos.ItemsRequest request) {
        factoryAdmService.disconnectItems(factoryId, request);
        return ResponseResult.success("생산 상품 연결을 풀었습니다.", null);
    }
}
