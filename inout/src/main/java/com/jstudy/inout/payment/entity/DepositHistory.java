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
                          Long relatedOrderId, Long processedBy, Long requestedBy, String adminMemo, Long balanceAfter) {
        this.depositAccount = depositAccount;
        this.type = type;
        this.amount = amount;
        this.description = description;
        this.relatedOrderId = relatedOrderId;
        this.processedBy = processedBy;
        this.requestedBy = requestedBy;
        this.adminMemo = adminMemo;
        this.balanceAfter = balanceAfter;
    }

    public void updateAdminMemo(String adminMemo) {
        this.adminMemo = adminMemo;
    }
}