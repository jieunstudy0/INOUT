package com.jstudy.inout.stock.dto.count;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.stock.entity.StockCountReceiptSource;
import com.jstudy.inout.stock.entity.StockCountSheet;
import com.jstudy.inout.stock.entity.StockCountStatus;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class StockCountSheetResponse {

    private Long sheetId;
    private String sheetCode;
    private String storeName;
    private StockCountStatus status;
    /** 전체 실사인지 (false면 확인이 필요한 상품만) */
    private boolean fullCount;
    private LocalDateTime createdAt;
    private String createdByName;
    private String photoUrl;
    private Boolean sheetCodeMatched;
    private LocalDateTime scannedAt;
    /** AI_SCAN(제출 전 영수증 인식) / ATTACHED(제출 후 영수증 첨부) / null(사진 없음) */
    private StockCountReceiptSource receiptSource;
    private String submittedByName;
    private LocalDateTime submittedAt;
    private String reviewedByName;
    private LocalDateTime reviewedAt;
    private String rejectReason;
    private List<StockCountLineResponse> lines;

    /** 직원 화면·영수증 출력용 */
    public static StockCountSheetResponse from(StockCountSheet sheet) {
        return from(sheet, Map.of(), Map.of(), Map.of());
    }

    /**
     * 점주 확인 화면용
     * @param currentQtyByStoreStockId 매장 재고 행별 지금 수량
     * @param otherCountByStoreStockId 이 실사표를 만든 뒤 다른 실사로 이미 고친 수량. 없는 행은 0으로 본다
     * @param newerCountByStoreStockId 더 나중에 낸 실사로 이미 반영된 행과 그 제출 시각
     */
    public static StockCountSheetResponse from(StockCountSheet sheet, Map<Long, Integer> currentQtyByStoreStockId,
                                               Map<Long, Integer> otherCountByStoreStockId,
                                               Map<Long, LocalDateTime> newerCountByStoreStockId) {
        return StockCountSheetResponse.builder()
                .sheetId(sheet.getId())
                .sheetCode(sheet.getSheetCode())
                .storeName(sheet.getStore().getName())
                .status(sheet.getStatus())
                .fullCount(sheet.isFullCount())
                .createdAt(sheet.getCreatedAt())
                .createdByName(nameOf(sheet.getCreatedBy(), "자동 생성"))
                .photoUrl(sheet.getPhotoUrl())
                .sheetCodeMatched(sheet.getSheetCodeMatched())
                .scannedAt(sheet.getScannedAt())
                .receiptSource(sheet.getReceiptSource())
                .submittedByName(nameOf(sheet.getSubmittedBy(), null))
                .submittedAt(sheet.getSubmittedAt())
                .reviewedByName(nameOf(sheet.getReviewedBy(), null))
                .reviewedAt(sheet.getReviewedAt())
                .rejectReason(sheet.getRejectReason())
                .lines(sheet.getLines().stream()
                        .map(line -> StockCountLineResponse.from(line,
                                currentQtyByStoreStockId.get(line.getStoreStock().getId()),
                                otherCountByStoreStockId.getOrDefault(line.getStoreStock().getId(), 0),
                                newerCountByStoreStockId.get(line.getStoreStock().getId())))
                        .toList())
                .build();
    }

    static String nameOf(User user, String fallback) {
        return user != null ? user.getName() : fallback;
    }
}
