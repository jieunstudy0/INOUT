package com.jstudy.inout.stock.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReceiptForm;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ReceiptIssueService;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.UseRequest;
import com.jstudy.inout.stock.service.StoreReceiptService;
import com.jstudy.inout.stock.service.StoreStockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "매장 재고 (직원)", description = "소속 매장 재고 조회·사용 처리, 본사 배송 수령 확인")
@RestController
@RequestMapping("/api/emp/store-stocks")
@RequiredArgsConstructor
@PreAuthorize("hasRole('EMPLOYEE')")
public class StoreStockEmpController {

    private final StoreStockService storeStockService;
    private final StoreReceiptService storeReceiptService;
    private final ReceiptIssueService receiptIssueService;

    @Operation(summary = "매장 재고 목록")
    @GetMapping
    public ResponseEntity<?> getStoreStocks(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("매장 재고 조회가 완료되었습니다.",
                storeStockService.getStoreStocks(principal.getUser().getId()));
    }

    @Operation(summary = "매장 재고 사용 처리", description = "소속 매장 재고에서 사용한 수량을 차감합니다. 본사 재고는 바뀌지 않습니다.")
    @PostMapping("/use")
    public ResponseEntity<?> use(@RequestBody @Valid UseRequest request,
                                 @AuthenticationPrincipal CustomUserDetails principal) {
        storeStockService.use(principal.getUser().getId(), request);
        return ResponseResult.successWithMessage("매장 재고 사용 처리가 완료되었습니다.");
    }

    @Operation(summary = "매장 재고 한 건 (직원 상세 화면)", description = "소속 매장 재고만 볼 수 있습니다. 다른 매장 재고면 CROSS_STORE_FORBIDDEN.")
    @GetMapping("/{storeStockId}")
    public ResponseEntity<?> getStoreStock(@PathVariable("storeStockId") Long storeStockId,
                                           @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("매장 재고 조회가 완료되었습니다.",
                storeStockService.getStoreStock(principal.getUser().getId(), storeStockId));
    }

    @Operation(summary = "매장 재고 변경 이력 (최근 50건)")
    @GetMapping("/{storeStockId}/history")
    public ResponseEntity<?> getHistory(@PathVariable("storeStockId") Long storeStockId,
                                        @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("매장 재고 이력 조회가 완료되었습니다.",
                storeStockService.getHistory(principal.getUser().getId(), storeStockId));
    }

    @Operation(summary = "수령 확인 대기 배송", description = "배송 중이거나 최근 14일 안에 배송 완료됐지만 아직 수령 확인하지 않은 소속 매장 배송")
    @GetMapping("/receipts")
    public ResponseEntity<?> getPendingReceipts(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("수령 대기 목록 조회가 완료되었습니다.",
                storeReceiptService.getPendingReceipts(principal.getUser().getId()));
    }

    @Operation(summary = "수령 확인할 배송 한 건", description = "수령 확인 전에 먼저 보낸 이상 신고가 있으면 함께 돌려줍니다.")
    @GetMapping("/receipts/{orderId}")
    public ResponseEntity<?> getReceipt(@PathVariable("orderId") Long orderId,
                                        @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("수령할 배송 조회가 완료되었습니다.",
                receiptIssueService.getReceipt(principal.getUser().getId(), orderId));
    }

    @Operation(summary = "배송 수령 확인과 이상 신고",
            description = "multipart: request(JSON) + photo(선택, jpg·png·webp, 10MB 이하). 정상 수량만 매장 재고에 들어가고, "
                    + "덜 온 수량·파손·잘못 온 상품이 있으면 종류별 이상 신고가 함께 본사로 갑니다.")
    @PostMapping(value = "/receipts/{orderId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> receive(@PathVariable("orderId") Long orderId,
                                     @RequestPart("request") @Valid ReceiptForm request,
                                     @RequestPart(value = "photo", required = false) MultipartFile photo,
                                     @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("수령 확인이 완료되었습니다.",
                receiptIssueService.receive(principal.getUser().getId(), ActorRole.EMPLOYEE, orderId, request, photo));
    }
}
