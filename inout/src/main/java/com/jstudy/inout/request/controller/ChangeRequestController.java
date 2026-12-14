package com.jstudy.inout.request.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ConfirmRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.CreateRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReturnReceiveRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReturnSendRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.SettleRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.StatusRequest;
import com.jstudy.inout.request.dto.InboxFilter;
import com.jstudy.inout.request.dto.StoreRequestView;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import com.jstudy.inout.request.entity.RequestStep;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ProxyReceiptRequest;
import com.jstudy.inout.request.service.DeliveryIssueService;
import com.jstudy.inout.request.service.ReceiptIssueService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * 현장 수정 요청. 모든 역할이 같은 주소를 쓰고, 누가 무엇을 볼·바꿀 수 있는지는 서비스가 역할과 매장으로 판단한다.
 */
@Tag(name = "수정 요청", description = "현장 직원·점주가 남기는 수정 요청과 점주·본사의 처리")
@RestController
@RequestMapping("/api/change-requests")
@RequiredArgsConstructor
public class ChangeRequestController {

    private final ChangeRequestService changeRequestService;
    private final DeliveryIssueService deliveryIssueService;
    private final ReceiptIssueService receiptIssueService;

    @Operation(summary = "수정 요청 남기기",
            description = "multipart: request(JSON) + photo(선택, jpg·png·webp, 10MB 이하). 받는 쪽(점주/본사)은 종류로 정해집니다.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> create(@AuthenticationPrincipal CustomUserDetails principal,
                                    @RequestPart("request") @Valid CreateRequest request,
                                    @RequestPart(value = "photo", required = false) MultipartFile photo) {
        Long id = changeRequestService.create(principal.getUser().getId(), role(principal), request, photo);
        return ResponseResult.success("수정 요청이 접수되었습니다.", id);
    }

    @Operation(summary = "매장이 보낸 요청 (직원·점주)",
            description = "같은 매장 직원·점주가 보낸 요청을 함께 봅니다. view로 목록을 고릅니다: 점주에게(TO_OWNER), 본사로(TO_HQ, 직원이 보낸 것만 TO_HQ_BY_EMPLOYEE, 점주가 보낸 것만 TO_HQ_BY_OWNER), 예치금 충전 요청(DEPOSIT). 비우면 충전 요청을 뺀 수정 요청 전부입니다. step으로 단계를 나누고, 다른 직원의 연차 변경·내 정보 수정 요청은 점주만 봅니다.")
    @GetMapping("/store")
    public ResponseEntity<?> getStoreRequests(@AuthenticationPrincipal CustomUserDetails principal,
                                              @RequestParam(name = "view", defaultValue = "ALL") StoreRequestView view,
                                              @RequestParam(name = "step", required = false) RequestStep step,
                                              @RequestParam(name = "mineOnly", defaultValue = "false") boolean mineOnly,
                                              @RequestParam(name = "page", defaultValue = "0") int page) {
        return ResponseResult.success("매장 요청 조회가 완료되었습니다.",
                changeRequestService.getStoreRequests(principal.getUser().getId(), role(principal), view, step, mineOnly, page));
    }

    @Operation(summary = "매장이 보낸 요청의 단계별 건수 (직원·점주)")
    @GetMapping("/store/counts")
    public ResponseEntity<?> getStoreRequestCounts(@AuthenticationPrincipal CustomUserDetails principal,
                                                   @RequestParam(name = "view", defaultValue = "ALL") StoreRequestView view,
                                                   @RequestParam(name = "mineOnly", defaultValue = "false") boolean mineOnly) {
        return ResponseResult.success("매장 요청 건수 조회가 완료되었습니다.",
                changeRequestService.getStoreRequestCounts(principal.getUser().getId(), role(principal), view, mineOnly));
    }

    @Operation(summary = "받은 요청함 (점주·본사)")
    @GetMapping("/inbox")
    public ResponseEntity<?> getInbox(@AuthenticationPrincipal CustomUserDetails principal,
                                      @RequestParam(name = "openOnly", defaultValue = "false") boolean openOnly,
                                      @RequestParam(name = "category", required = false) ChangeRequestCategory category,
                                      @RequestParam(name = "excludeCategory", required = false) ChangeRequestCategory excludeCategory,
                                      @RequestParam(name = "orderId", required = false) Long orderId,
                                      @RequestParam(name = "storeId", required = false) Long storeId,
                                      @RequestParam(name = "issueType", required = false) DeliveryIssueType issueType,
                                      @RequestParam(name = "page", defaultValue = "0") int page) {
        return ResponseResult.success("받은 요청 조회가 완료되었습니다.",
                changeRequestService.getInbox(principal.getUser().getId(), role(principal),
                        new InboxFilter(openOnly, category, excludeCategory, orderId, storeId, issueType), page));
    }

    @Operation(summary = "받은 요청함의 매장·종류별 건수 (본사)")
    @GetMapping("/inbox/counts")
    public ResponseEntity<?> getInboxCounts(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseResult.success("받은 요청 건수 조회가 완료되었습니다.",
                changeRequestService.getInboxCounts(role(principal)));
    }

    @Operation(summary = "오배송 신고에서 고를 본사 상품")
    @GetMapping("/items")
    public ResponseEntity<?> getItemOptions() {
        return ResponseResult.success("상품 목록 조회가 완료되었습니다.", changeRequestService.getItemOptions());
    }

    @Operation(summary = "요청 상세")
    @GetMapping("/{requestId}")
    public ResponseEntity<?> getDetail(@AuthenticationPrincipal CustomUserDetails principal,
                                       @PathVariable("requestId") Long requestId) {
        return ResponseResult.success("요청 조회가 완료되었습니다.",
                changeRequestService.getDetail(principal.getUser().getId(), role(principal), requestId));
    }

    @Operation(summary = "요청 상태 변경 (처리 중·완료·반려)", description = "반려는 사유가 필요합니다. 완료·반려된 요청은 다시 바꿀 수 없습니다.")
    @PatchMapping("/{requestId}/status")
    public ResponseEntity<?> changeStatus(@AuthenticationPrincipal CustomUserDetails principal,
                                          @PathVariable("requestId") Long requestId,
                                          @RequestBody @Valid StatusRequest request) {
        changeRequestService.changeStatus(principal.getUser().getId(), role(principal), requestId, request);
        return ResponseResult.successWithMessage("요청 상태가 변경되었습니다.");
    }

    @Operation(summary = "매장에 수령 확인 요청 (본사)", description = "수령 확인이 빠진 이상 신고에서 매장에 알림을 보냅니다. 하루에 한 번만 할 수 있습니다.")
    @PostMapping("/{requestId}/receipt/ask")
    public ResponseEntity<?> askReceipt(@AuthenticationPrincipal CustomUserDetails principal,
                                        @PathVariable("requestId") Long requestId) {
        receiptIssueService.askReceipt(principal.getUser().getId(), role(principal), requestId);
        return ResponseResult.successWithMessage("매장에 수령 확인을 요청했습니다.");
    }

    @Operation(summary = "매장 대신 수령 처리 (본사)",
            description = "수령 확인이 빠진 이상 신고에서 본사가 품목별 받은 수량을 대신 적습니다. 그만큼 매장 재고가 늘어납니다. 배송 완료 후 14일이 지났어도 됩니다.")
    @PostMapping("/{requestId}/receipt")
    public ResponseEntity<?> receiveForStore(@AuthenticationPrincipal CustomUserDetails principal,
                                             @PathVariable("requestId") Long requestId,
                                             @RequestBody @Valid ProxyReceiptRequest request) {
        receiptIssueService.receiveForStore(principal.getUser().getId(), role(principal), requestId, request.lines());
        return ResponseResult.successWithMessage("매장 대신 수령 처리했습니다.");
    }

    @Operation(summary = "수량 부족·파손·오배송 확인 (본사)",
            description = "확인한 수량만큼 매장 재고에서 빼거나 본사 재고로 되돌립니다. 오배송이면 잘못 간 상품을 본사 재고에서 뺍니다. 한 신고에 한 번만 할 수 있습니다.")
    @PostMapping("/{requestId}/confirm")
    public ResponseEntity<?> confirm(@AuthenticationPrincipal CustomUserDetails principal,
                                     @PathVariable("requestId") Long requestId,
                                     @RequestBody @Valid ConfirmRequest request) {
        deliveryIssueService.confirm(principal.getUser().getId(), role(principal), requestId, request.lines(), request.wrongItems());
        return ResponseResult.successWithMessage("수량을 확인해 재고에 반영했습니다.");
    }

    @Operation(summary = "부족분 다시 보내기 (본사)", description = "본사 재고에서 빠지고, 매장이 받으면 매장 재고가 늘며 신고가 완료됩니다.")
    @PostMapping("/{requestId}/resend")
    public ResponseEntity<?> resend(@AuthenticationPrincipal CustomUserDetails principal,
                                    @PathVariable("requestId") Long requestId,
                                    @RequestBody @Valid SettleRequest request) {
        deliveryIssueService.resend(principal.getUser().getId(), role(principal), requestId, request.items());
        return ResponseResult.successWithMessage("부족분을 다시 보냈습니다.");
    }

    @Operation(summary = "부족분 예치금 환불 (본사)", description = "발주할 때의 단가 × 수량을 매장 예치금에 넣습니다.")
    @PostMapping("/{requestId}/refund")
    public ResponseEntity<?> refund(@AuthenticationPrincipal CustomUserDetails principal,
                                    @PathVariable("requestId") Long requestId,
                                    @RequestBody @Valid SettleRequest request) {
        deliveryIssueService.refund(principal.getUser().getId(), role(principal), requestId, request.items());
        return ResponseResult.successWithMessage("예치금으로 환불했습니다.");
    }

    @Operation(summary = "잘못 온 상품을 본사로 보냈다고 알리기 (매장)", description = "요청한 본인이나 같은 매장 점주만. 재고는 본사가 받을 때 바뀝니다.")
    @PostMapping("/{requestId}/return/send")
    public ResponseEntity<?> sendReturn(@AuthenticationPrincipal CustomUserDetails principal,
                                        @PathVariable("requestId") Long requestId,
                                        @RequestBody @Valid ReturnSendRequest request) {
        changeRequestService.sendReturn(principal.getUser().getId(), role(principal), requestId, request.note());
        return ResponseResult.successWithMessage("본사에 알렸습니다.");
    }

    @Operation(summary = "잘못 간 상품 돌려받기 (본사)", description = "다시 팔 수 있는 수량만 본사 재고에 넣고, 나머지는 못 쓰거나 돌려받지 않은 것으로 끝냅니다.")
    @PostMapping("/{requestId}/return/receive")
    public ResponseEntity<?> receiveReturn(@AuthenticationPrincipal CustomUserDetails principal,
                                           @PathVariable("requestId") Long requestId,
                                           @RequestBody @Valid ReturnReceiveRequest request) {
        deliveryIssueService.receiveReturn(principal.getUser().getId(), role(principal), requestId, request.lines());
        return ResponseResult.successWithMessage("잘못 간 상품을 정리했습니다.");
    }

    @Operation(summary = "보낸 요청 취소", description = "요청한 본인만, 받는 쪽이 처리를 시작하기 전('접수' 상태)에만 취소할 수 있습니다.")
    @PostMapping("/{requestId}/cancel")
    public ResponseEntity<?> cancel(@AuthenticationPrincipal CustomUserDetails principal,
                                    @PathVariable("requestId") Long requestId) {
        changeRequestService.cancel(principal.getUser().getId(), requestId);
        return ResponseResult.successWithMessage("요청이 취소되었습니다.");
    }

    private static ActorRole role(CustomUserDetails principal) {
        return ActorRole.from(principal.getAuthorities());
    }
}
