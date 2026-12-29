package com.jstudy.inout.delivery.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.dto.HqReceiptDto;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.delivery.service.DeliveryViewService;
import com.jstudy.inout.order.service.ShortageResendService;
import com.jstudy.inout.order.dto.ShortageResendRequest;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.LinkedHashMap;
import java.util.Map;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "배송 관리", description = "배송 정보 조회, 배송 시작·완료 처리 (ADMIN 전용). 발주 COMPLETED 시 자동 생성됩니다.")
@RestController
@RequestMapping("/api/admin/deliveries")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class DeliveryAdmController {

    private final DeliveryService deliveryService;
    private final DeliveryViewService deliveryViewService;
    private final ShortageResendService shortageResendService;

    @Operation(summary = "배송 목록 조회 (페이징)",
               description = """
                       전체 배송 내역을 최신순으로 페이징 조회합니다.
                       `status` 파라미터로 상태별 필터링이 가능합니다.
                       - **READY**: 배송 준비 중 목록
                       - **SHIPPING**: 배송 중 목록
                       - **COMPLETED**: 배송 완료 목록
                       - 생략 시 전체 조회

                       `keyword`로 주문번호(앞의 # 무시)·수령인·운송장 번호·연락처를 검색합니다. 상태 필터와 함께 쓸 수 있습니다.
                       """)
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @GetMapping
    public ResponseEntity<?> getDeliveryList(
            @Parameter(description = "배송 상태 필터 (READY | SHIPPING | COMPLETED), 생략 시 전체 조회")
            @RequestParam(name = "status", required = false) DeliveryStatus status,
            @Parameter(description = "검색어: 주문번호·수령인·운송장 번호·연락처")
            @RequestParam(name = "keyword", required = false) String keyword,
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        // 항목마다 매장 수령 확인 시각(receivedAt)과 배송 이상 신고 수(issueCount·openIssueCount)가 함께 온다
        Page<DeliveryDto.ListItem> result = deliveryViewService.getDeliveryList(status, keyword, pageable);
        return ResponseResult.success("배송 목록 조회가 완료되었습니다.", result);
    }

    @Operation(summary = "매장 수령 확인 결과 (본사 [수령 확인])",
               description = """
                       매장(직원·점주 누구든)이 [수령 확인]을 마친 배송을 조회합니다. 덜 받았거나 처리 안 한 신고가 있는 것이 먼저, 그다음 최근에 받은 순입니다.
                       품목마다 발주 수량과 매장이 받았다고 적은 수량, 발주별 배송 이상 신고 수가 함께 옵니다.
                       - `orderId`: 그 발주 한 건만 (배송 관리의 [수령 확인] 버튼)
                       - `storeId`: 그 지점만 (0 = 지점이 없어진 직원의 발주)
                       - `shortOnly=true`: 덜 받은 품목이 있는 배송만
                       본사 구매 발주의 본사 창고 입고는 포함하지 않습니다.
                       """)
    @GetMapping("/receipts")
    public ResponseEntity<?> getStoreReceipts(
            @RequestParam(name = "orderId", required = false) Long orderId,
            @RequestParam(name = "storeId", required = false) Long storeId,
            @RequestParam(name = "shortOnly", defaultValue = "false") boolean shortOnly,
            @PageableDefault(size = 10) Pageable pageable
    ) {
        Page<HqReceiptDto> result = deliveryViewService.getStoreReceipts(orderId, storeId, shortOnly, pageable);
        return ResponseResult.success("수령 확인 내역 조회가 완료되었습니다.", result);
    }

    @Operation(summary = "지점별 수령 확인 요약 (본사 [수령 확인])",
               description = "지점마다 수령 확인한 배송 수, 덜 받은 발주 수, 처리 안 한 배송 이상 신고 수, 최근 수령 시각. 확인할 것이 많은 지점 먼저.")
    @GetMapping("/receipts/stores")
    public ResponseEntity<?> getReceiptSummaryByStore() {
        return ResponseResult.success("지점별 수령 확인 조회가 완료되었습니다.", deliveryViewService.getReceiptSummaryByStore());
    }

    @Operation(summary = "배송 정보 조회",
               description = "발주 ID로 해당 발주의 배송 정보(수신자, 주소, 운송장, 상태)를 조회합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "조회 성공"),
            @ApiResponse(responseCode = "404", description = "배송 정보 없음 (발주가 COMPLETED 상태가 아니면 배송이 생성되지 않음)")
    })
    @GetMapping("/orders/{orderId}")
    public ResponseEntity<?> getDelivery(          
            @Parameter(description = "발주 ID") @PathVariable(name = "orderId") Long orderId) {
        DeliveryDto.DetailResponse response = deliveryService.getDeliveryByOrderId(orderId);
        return ResponseResult.success("배송 정보 조회가 완료되었습니다.", response);
    }

    @Operation(summary = "배송 상세 (본사 [배송 관리 › 배송 상세])",
               description = "보내는 품목과 수량, 보내는 곳 → 받는 곳, 이 배송이 시작된 발주, 승인·발송·완료·수령 확인 기록.")
    @GetMapping("/orders/{orderId}/detail")
    public ResponseEntity<?> getDeliveryDetail(@PathVariable(name = "orderId") Long orderId) {
        return ResponseResult.success("배송 상세 조회가 완료되었습니다.", deliveryViewService.getDeliveryDetail(orderId));
    }

    @Operation(summary = "택배사 연동 Mock 운송장 발급",
               description = """
                       외부 연동 지연(약 1초)을 모방한 뒤 CJ대한통운 형식(56xxxxxxxxxx) 송장번호를 발급·저장합니다.
                       배송 상태는 READY를 유지하며, 이후 배송 시작 API로 발송 처리합니다.
                       """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "운송장 발급 성공"),
            @ApiResponse(responseCode = "400", description = "READY 상태가 아님"),
            @ApiResponse(responseCode = "404", description = "배송 정보 없음")
    })
    @PostMapping("/{id}/generate-waybill")
    public ResponseEntity<?> generateWaybill(
            @Parameter(description = "배송 ID") @PathVariable(name = "id") Long deliveryId) {
        DeliveryDto.DetailResponse response = deliveryService.generateWaybill(deliveryId);
        return ResponseResult.success("운송장 번호가 발급되었습니다.", response);
    }

    @Operation(summary = "배송 시작",
               description = """
                       운송장 번호를 등록하고 배송 상태를 **READY → SHIPPING** 으로 변경합니다.
                       - `trackingNumber` 필드는 필수입니다.
                       - `shippedAt` 생략 시 현재 시각이 자동 기록됩니다.
                       - `expectedDate`(도착 예정일)는 발송일부터 30일 안의 날짜입니다.
                       - 비관적 락(PESSIMISTIC_WRITE)으로 동시 처리를 방지합니다.
                       """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "배송 시작 성공"),
            @ApiResponse(responseCode = "400", description = "운송장 번호 누락 / READY 상태가 아닌 배송"),
            @ApiResponse(responseCode = "404", description = "배송 정보 없음")
    })
    @PatchMapping("/orders/{orderId}/start")
    public ResponseEntity<?> startShipping(
            @Parameter(description = "발주 ID") @PathVariable(name = "orderId") Long orderId,
            @Valid @RequestBody DeliveryDto.StartShippingRequest request) {
        DeliveryDto.DetailResponse response = deliveryService.startShipping(orderId, request);
        return ResponseResult.success("배송 시작 처리가 완료되었습니다.", response);
    }

    @Operation(summary = "도착 예정일 변경", description = "매장으로 배송 중일 때만 바꿀 수 있고, 바뀌면 매장에 알림이 갑니다.")
    @PatchMapping("/orders/{orderId}/expected-date")
    public ResponseEntity<?> changeExpectedDate(
            @Parameter(description = "발주 ID") @PathVariable(name = "orderId") Long orderId,
            @Valid @RequestBody DeliveryDto.ExpectedDateRequest request) {
        return ResponseResult.success("도착 예정일을 바꿨습니다.",
                deliveryService.changeExpectedDate(orderId, request.expectedDate()));
    }

    @Operation(summary = "배송 완료",
               description = """
                       배송 상태를 **SHIPPING → DELIVERED** 로 변경합니다.
                       - `deliveredAt` 생략 시 현재 시각이 자동 기록됩니다.
                       - SHIPPING 상태인 배송에만 적용 가능합니다.
                       """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "배송 완료 처리 성공"),
            @ApiResponse(responseCode = "400", description = "SHIPPING 상태가 아닌 배송"),
            @ApiResponse(responseCode = "404", description = "배송 정보 없음")
    })
    @PatchMapping("/orders/{orderId}/complete")
    public ResponseEntity<?> completeDelivery(
            @Parameter(description = "발주 ID") @PathVariable(name = "orderId") Long orderId,
            @RequestBody(required = false) DeliveryDto.CompleteDeliveryRequest request) {
        DeliveryDto.DetailResponse response = deliveryService.completeDelivery(orderId, request);
        return ResponseResult.success("배송 완료 처리가 완료되었습니다.", response);
    }

    @Operation(summary = "부족분 보충 발송",
               description = """
                       매장이 수령 확인에서 덜 받은 수량을 본사 재고에서 다시 보냅니다.
                       - 품목마다 0 ~ 남은 부족 수량(발주 - 받음 - 보충 중). 0이면 그 품목은 보내지 않습니다.
                       - 본사 재고에서 빠지고(사용 이력 남김), 매장 [수령 확인]에 보충분으로 다시 뜹니다.
                       - 매장이 지난 보충분을 받기 전에는 다시 보낼 수 없습니다 (RESEND_IN_PROGRESS).
                       """)
    @PostMapping("/orders/{orderId}/resend")
    public ResponseEntity<?> resendShortage(
            @Parameter(description = "발주 ID") @PathVariable(name = "orderId") Long orderId,
            @RequestBody @Valid ShortageResendRequest request,
            @AuthenticationPrincipal CustomUserDetails principal) {
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        for (ShortageResendRequest.Line line : request.items()) {
            if (quantities.put(line.orderDetailId(), line.quantity()) != null) {
                throw new InoutException(ErrorCode.INVALID_RESEND_QUANTITY, "같은 품목이 두 번 들어 있습니다.");
            }
        }
        int count = shortageResendService.resend(orderId, principal.getUser().getId(), quantities);
        return ResponseResult.success("부족분을 보충 발송했습니다.", count);
    }
}
