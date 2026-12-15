package com.jstudy.inout.payment.entity;

import com.jstudy.inout.common.entity.BaseTimeEntity;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED) 
public class DepositHistory extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "deposit_account_id", nullable = false)
    private DepositAccount depositAccount;

    /** VARCHAR로 둔다. 예전 DB의 MySQL ENUM 칼럼은 DepositHistoryTypeColumnRunner가 넓힌다 (새 종류 CARD_CANCEL을 저장할 수 있게) */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private TransactionType type;

    @Column(nullable = false)
    private Long amount;

    @Column(nullable = false)
    private String description;

    @Column(name = "related_order_id", nullable = true)
    private Long relatedOrderId;

    /**
     * 원래 건의 종류와 번호. 설명 글은 사람이 읽는 글이라 문구가 바뀔 수 있어, 상세 화면은 이 두 칸으로 원래 건을 찾는다.
     * 칸이 생기기 전 기록은 비어 있다가 DepositHistorySourceRunner가 한 번 채운다. 새 기록은 DepositService가 늘 채운다.
     */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "source_type", length = 20)
    private DepositSourceType sourceType;

    @Column(name = "source_id")
    private Long sourceId;

    @Column(name = "processed_by", nullable = false)
    private Long processedBy;

    /** 돈을 쓰거나 충전해 달라고 한 사람 (발주한 직원, 충전을 요청한 직원·점주). 본사가 스스로 한 환불·지급은 null */
    @Column(name = "requested_by")
    private Long requestedBy;

    @Column(name = "admin_memo", length = 500)
    private String adminMemo;

    @Column(name = "balance_after")
    private Long balanceAfter;

    @Builder
    public DepositHistory(DepositAccount depositAccount, TransactionType type, 
                          Long amount, String description, 
                          Long relatedOrderId, Long processedBy, Long requestedBy, String adminMemo, Long balanceAfter,
                          DepositSource source) {
        this.depositAccount = depositAccount;
        this.type = type;
        this.amount = amount;
        this.description = description;
        this.relatedOrderId = relatedOrderId != null ? relatedOrderId : source == null ? null : source.orderId();
        if (source != null) {
            this.sourceType = source.type();
            this.sourceId = source.id();
        }
        this.processedBy = processedBy;
        this.requestedBy = requestedBy;
        this.adminMemo = adminMemo;
        this.balanceAfter = balanceAfter;
    }

    /** 칸이 생기기 전 기록에 원래 건을 한 번 적는다. 이미 적힌 기록은 바꾸지 않는다 */
    public boolean fillLegacySource(DepositSource source) {
        if (this.sourceType != null) return false;
        this.sourceType = source.type();
        this.sourceId = source.id();
        if (this.relatedOrderId == null) this.relatedOrderId = source.orderId();
        return true;
    }

    public void updateAdminMemo(String adminMemo) {
        this.adminMemo = adminMemo;
    }
}