package com.jstudy.inout.request.entity;

import com.jstudy.inout.order.entity.OrderDetail;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 배송 이상 신고의 품목 한 줄: 매장이 신고한 수량과 본사가 확인한 결과 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "change_request_item",
        uniqueConstraints = @UniqueConstraint(columnNames = {"request_id", "order_detail_id"}))
public class ChangeRequestItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "request_item_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id", nullable = false)
    private ChangeRequest request;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_detail_id", nullable = false)
    private OrderDetail orderDetail;

    /** 매장이 신고한 수량. 품목을 고르지 않고 보낸 예전 신고에 본사가 더한 줄이면 0 */
    @Column(nullable = false)
    private int quantity;

    /** 본사가 확인한 수량 (0 = 문제없음). 확인 전이면 null */
    @Column(name = "confirmed_quantity")
    private Integer confirmedQuantity;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "store_stock_handling", length = 20)
    private IssueStoreStock storeStock;

    /** 덜 온 물건이 본사 창고에 남아 있어 본사 재고로 되돌렸는지. 확인 전이면 null */
    @Column(name = "back_to_hq")
    private Boolean backToHq;

    ChangeRequestItem(ChangeRequest request, OrderDetail orderDetail, int quantity) {
        this.request = request;
        this.orderDetail = orderDetail;
        this.quantity = quantity;
    }

    void changeQuantity(int quantity) {
        this.quantity = quantity;
    }

    void confirm(int quantity, IssueStoreStock storeStock, boolean backToHq) {
        this.confirmedQuantity = quantity;
        this.storeStock = quantity > 0 ? storeStock : null;
        this.backToHq = quantity > 0 && backToHq;
    }

    /** 본사가 문제가 있다고 확인한 품목인지 */
    public boolean isConfirmedProblem() {
        return confirmedQuantity != null && confirmedQuantity > 0;
    }
}
