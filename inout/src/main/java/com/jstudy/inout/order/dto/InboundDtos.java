package com.jstudy.inout.order.dto;

import com.jstudy.inout.order.entity.InboundStage;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 본사 [상품·재고 › 입고] — 공장·협력사에 낸 입고 요청. 매장 발주와는 목록도 상세도 따로다 */
public final class InboundDtos {

    private InboundDtos() {
    }

    /** counts: 단계별 건수(탭 숫자), rows: 고른 단계의 요청 (최근에 요청한 순) */
    public record ListResult(Map<InboundStage, Long> counts, List<Row> rows) {
    }

    /**
     * 목록 한 줄.
     * ai: AI가 만든 초안에서 시작했는지(아니면 직접 작성), statusLabel: 단계 안의 자세한 상태,
     * totalCost: 사 오는 값(공장은 만드는 비용) 합계. 원가를 아는 품목이 없으면 null, unknownCostCount: 원가를 몰라 빠진 품목 수,
     * expectedAt: 입고 예정일, completedAt: 입고를 마친 때
     */
    public record Row(Long id, InboundStage stage, String statusLabel, boolean ai, boolean production,
                      String supplierName, String firstItemName, int itemCount, int totalQuantity, Long totalCost, int unknownCostCount,
                      String requesterName, LocalDateTime requestedAt, LocalDateTime expectedAt, LocalDateTime completedAt) {
    }

    /**
     * 상세. order: 품목·금액·생산 단계 등 (본사 상세 공통 내용)
     * approvedAt: 본사가 AI 초안을 승인한 때, supplierRepliedAt: 협력사가 답한 때
     */
    public record Detail(Long id, InboundStage stage, boolean ai, String requesterName, String supplierPhone, String memo,
                         LocalDateTime approvedAt, LocalDateTime supplierRepliedAt, LocalDateTime shippedAt,
                         LocalDateTime completedAt, String completedByName, String carrier, String trackingNumber,
                         OrderAdminDetailResponse order) {
    }
}
