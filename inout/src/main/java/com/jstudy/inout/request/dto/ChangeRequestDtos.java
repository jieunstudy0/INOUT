package com.jstudy.inout.request.dto;

import java.time.LocalDateTime;
import java.util.List;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.PendingReceipt;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.request.entity.IssueStoreStock;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

public final class ChangeRequestDtos {

    private ChangeRequestDtos() {
    }

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CreateRequest {
        @NotNull(message = "요청 종류를 선택해 주세요.")
        private ChangeRequestCategory category;

        /** 배송 이상의 세부 종류 (수량 부족·파손·오배송·기타). 다른 종류의 요청에서는 무시한다 */
        private DeliveryIssueType issueType;

        /** 예치금 충전 요청 금액(원). 예치금 충전 요청에서만 필수, 다른 종류에서는 무시한다 */
        private Long amount;

        /** 대상이 없으면 NONE 또는 비움 */
        private ChangeRequestRefType refType;

        private Long refId;

        @NotBlank(message = "제목을 입력해 주세요.")
        @Size(max = 100, message = "제목은 100자 이하로 입력해 주세요.")
        private String title;

        @NotBlank(message = "내용을 입력해 주세요.")
        @Size(max = 1000, message = "내용은 1000자 이하로 입력해 주세요.")
        private String content;

        /** 덜 왔거나 파손된 품목. 발주의 수량 부족·파손 신고에서만 필수, 오배송에서는 선택, 다른 요청에서는 무시한다 */
        @Valid
        private List<ItemQuantity> items;

        /** 잘못 온 상품. 발주의 오배송 신고에서만 필수, 다른 요청에서는 무시한다 */
        @Valid
        private List<WrongItemQuantity> wrongItems;
    }

    /** 발주 품목 하나와 수량 (신고, 다시 보내기, 환불) */
    public record ItemQuantity(@NotNull Long orderDetailId, @NotNull @Min(0) Integer quantity) {
    }

    /** 잘못 온 상품 하나와 수량 (0은 본사가 확인할 때만: 잘못 간 것이 아님) */
    public record WrongItemQuantity(@NotNull Long itemId,
                                    @NotNull @Min(0) @Max(value = 1000, message = "수량은 1,000개까지 입력할 수 있습니다.") Integer quantity) {
    }

    /**
     * 수령 확인에서 적는 품목 하나. 보낸 수량에서 둘을 뺀 나머지는 덜 온 수량이다.
     *
     * @param goodQty    정상으로 받은 수량 (매장 재고에 들어간다)
     * @param damagedQty 도착했지만 못 쓰는 수량
     */
    public record ReceiptLine(@NotNull Long orderDetailId, @NotNull @Min(0) Integer goodQty, @NotNull @Min(0) Integer damagedQty) {
    }

    /** 수령 확인과 이상 신고를 한 번에 보낸다. wrongItems: 주문하지 않았는데 온 상품 (없으면 비움) */
    public record ReceiptForm(@NotEmpty(message = "수령 품목이 없습니다.") @Valid List<ReceiptLine> lines,
                              @Valid List<WrongItemQuantity> wrongItems,
                              @Size(max = 500, message = "설명은 500자 이하로 입력해 주세요.") String memo) {
        public ReceiptForm {
            wrongItems = wrongItems == null ? List.of() : wrongItems;
        }
    }

    /** @param requestIds 함께 남긴 이상 신고 (없으면 빈 목록) */
    public record ReceiptResult(int itemCount, List<Long> requestIds) {
    }

    /** 수령 확인 상세. reports: 수령 확인 전에 먼저 보낸, 아직 본사가 확인하지 않은 이상 신고 (화면에 수량을 채워 둔다) */
    public record ReceiptDetail(PendingReceipt receipt, List<EarlyReport> reports) {
    }

    public record EarlyReport(Long requestId, DeliveryIssueType issueType, String issueTypeLabel, String content, String photoUrl,
                              List<ItemQuantity> items, List<EarlyWrongItem> wrongItems) {
    }

    public record EarlyWrongItem(Long itemId, String name, int quantity) {
    }

    /** 본사가 매장 대신 적는 받은 수량 (품목마다 하나씩) */
    public record ProxyReceiptRequest(@NotEmpty @Valid List<ItemQuantity> lines) {
    }

    /** 신고할 때 고르는 본사 상품 */
    public record ItemOption(Long itemId, String name, String unitDescription) {
    }

    /** 매장이 잘못 온 상품을 본사로 보냈다고 알린다. note: 택배사·송장번호 등 (선택) */
    public record ReturnSendRequest(@Size(max = 100, message = "보낸 방법은 100자 이하로 입력해 주세요.") String note) {
    }

    /** 돌려받은 상품 하나. restockQuantity만큼 본사 재고에 넣고, 나머지는 못 쓰거나 돌려받지 않은 것으로 끝낸다 */
    public record ReturnLine(@NotNull Long itemId, @NotNull @Min(0) Integer restockQuantity) {
    }

    public record ReturnReceiveRequest(@NotEmpty @Valid List<ReturnLine> lines) {
    }

    /** 다시 보내거나 환불할 품목과 수량 */
    public record SettleRequest(@NotEmpty @Valid List<ItemQuantity> items) {
    }

    /**
     * 본사가 확인한 품목 하나.
     *
     * @param quantity   확인한 수량 (0 = 문제없음)
     * @param storeStock 매장 기록에 들어 있는지. 수량이 1 이상이면 필수
     * @param backToHq   수량 부족·오배송에서 주문한 물건이 본사 창고에 남아 있었으면 true → 본사 재고로 되돌린다. 파손에서는 무시한다
     */
    public record ConfirmLine(@NotNull Long orderDetailId, @NotNull @Min(0) Integer quantity,
                              IssueStoreStock storeStock, boolean backToHq) {
    }

    /** @param wrongItems 잘못 간 상품 (오배송에서만) */
    public record ConfirmRequest(@NotNull @Valid List<ConfirmLine> lines, @Valid List<WrongItemQuantity> wrongItems) {
        public ConfirmRequest {
            wrongItems = wrongItems == null ? List.of() : wrongItems;
        }
    }

    /**
     * 요청 상세.
     *
     * @param order      가리키는 발주와 품목 (발주를 가리키지 않으면 null)
     * @param stockIssue 품목·수량으로 처리하는 신고(발주의 수량 부족·파손·오배송)인지
     * @param confirmed  본사가 수량을 확인해 재고에 반영했는지
     * @param wrong      잘못 온 상품 (오배송이 아니면 null)
     */
    public record Detail(Response request, IssueOrder order, boolean stockIssue, boolean confirmed, WrongDelivery wrong, List<LogLine> logs) {
    }

    /**
     * 잘못 온 상품과 돌려보내기.
     *
     * @param sentAt  매장이 본사로 보낸 때 (아직이면 null)
     * @param canSend 지금 보는 사람이 [본사로 보냈어요]를 누를 수 있는지
     */
    public record WrongDelivery(List<WrongLine> items, LocalDateTime sentAt, String note, boolean canSend) {
    }

    /** restockedQty: 돌려받아 본사 재고에 넣은 수량 (아직 정리하지 않았으면 null). hqStock은 본사에만 보인다 */
    public record WrongLine(Long itemId, String itemName, String imageUrl, String unitDescription,
                            int reportedQty, Integer confirmedQty, Integer restockedQty, Integer hqStock) {
    }

    public record LogLine(String actorName, String message, LocalDateTime createdAt) {
    }

    @Getter
    @Builder
    public static class IssueOrder {
        private Long orderId;
        private LocalDateTime requestDate;
        private String requestUserName;
        /** 배송이 아직 없으면 null */
        private DeliveryStatus deliveryStatus;
        private LocalDateTime receivedAt;
        /** 매장이 지금 [수령 확인]을 할 수 있는지 (배송 완료 후 14일이 지났으면 false → 본사가 대신 처리한다) */
        private boolean receiptPending;
        private String receivedByName;
        /** 보충분을 보냈고 매장이 아직 받지 않았으면 보낸 때 */
        private LocalDateTime resendShippedAt;
        private List<IssueLine> lines;
    }

    @Getter
    @Builder
    public static class IssueLine {
        private Long orderDetailId;
        private Long itemId;
        private String itemName;
        private String imageUrl;
        private String unitDescription;
        private Long unitPrice;
        private int orderedQty;
        private Integer receivedQty;
        private int resendPendingQty;
        private int refundedQty;
        private int damagedQty;
        /** 다시 보내거나 환불할 수 있는 수량 */
        private int remainingShortQty;
        /** 보냈지만 받은 기록도 파손·되돌린 기록도 없는 수량 */
        private int unaccountedQty;
        /** 매장이 신고한 수량. 신고에 없는 품목이면 null */
        private Integer reportedQty;
        private Integer confirmedQty;
        private String storeStockLabel;
        private Boolean backToHq;
        /** 지금 본사 재고·매장 재고 (본사에만 보인다. 매장 재고 기록이 없으면 null) */
        private Integer hqStock;
        private Integer storeStock;
    }

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StatusRequest {
        @NotNull(message = "바꿀 상태를 선택해 주세요.")
        private ChangeRequestStatus status;

        @Size(max = 255, message = "답변은 255자 이하로 입력해 주세요.")
        private String message;
    }

    @Getter
    @Builder
    public static class Response {
        private Long requestId;
        private ChangeRequestCategory category;
        private String categoryLabel;
        /** 배송 이상의 세부 종류 (배송 이상이 아니면 null) */
        private DeliveryIssueType issueType;
        private String issueTypeLabel;
        /** 예치금 충전 요청 금액 (그 밖의 요청은 null) */
        private Long amount;
        /** OWNER: 소속 매장 점주가 처리 / HQ: 본사가 처리 */
        private ChangeRequestCategory.Handler handler;
        private ChangeRequestRefType refType;
        private Long refId;
        private String refLabel;
        private String title;
        private String content;
        private String photoUrl;
        private ChangeRequestStatus status;
        private String statusLabel;
        private String storeName;
        private String requesterName;
        private boolean requestedByOwner;
        /** 지금 보는 사람이 보낸 요청인지. 취소 버튼을 보일지 정한다 (매장이 보낸 요청 목록과 상세에서만 채운다) */
        private boolean mine;
        private String handledByName;
        private LocalDateTime handledAt;
        private String responseMessage;
        private LocalDateTime createdAt;
        /** 지금 보는 사람이 이 요청의 상태를 바꿀 수 있는지 */
        private boolean canHandle;

        public static Response from(ChangeRequest r, boolean canHandle) {
            return from(r, canHandle, false);
        }

        public static Response from(ChangeRequest r, boolean canHandle, boolean mine) {
            return Response.builder()
                    .requestId(r.getId())
                    .category(r.getCategory())
                    .categoryLabel(r.getCategory().getLabel())
                    .issueType(r.getIssueType())
                    .issueTypeLabel(r.getIssueType() != null ? r.getIssueType().getLabel() : null)
                    .amount(r.getAmount())
                    .handler(r.getHandler())
                    .refType(r.getRefType())
                    .refId(r.getRefId())
                    .refLabel(r.getRefLabel())
                    .title(r.getTitle())
                    .content(r.getContent())
                    .photoUrl(r.getPhotoUrl())
                    .status(r.getStatus())
                    .statusLabel(r.getStatus().getLabel())
                    .storeName(r.getStore().getName())
                    .requesterName(r.getRequester().getName())
                    .requestedByOwner(r.isRequestedByOwner())
                    .mine(mine)
                    .handledByName(r.getHandledBy() != null ? r.getHandledBy().getName() : null)
                    .handledAt(r.getHandledAt())
                    .responseMessage(r.getResponseMessage())
                    .createdAt(r.getCreatedAt())
                    .canHandle(canHandle && !r.getStatus().isFinished())
                    .build();
        }
    }
}
