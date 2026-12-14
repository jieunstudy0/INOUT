package com.jstudy.inout.request.entity;

import com.jstudy.inout.stock.entity.Item;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

/**
 * 오배송 신고에서 매장에 잘못 온 상품 한 줄.
 * 매장 재고에는 넣지 않는다. 본사가 확인할 때 본사 재고에서 빠지고, 돌려받은 만큼 본사 재고로 돌아온다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "change_request_wrong_item",
        uniqueConstraints = @UniqueConstraint(columnNames = {"request_id", "item_id"}))
public class ChangeRequestWrongItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "wrong_item_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id", nullable = false)
    private ChangeRequest request;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id", nullable = false)
    private Item item;

    /** 매장이 신고한 수량. 신고에 없던 상품을 본사가 더한 줄이면 0 */
    @Column(nullable = false)
    private int quantity;

    /** 본사가 확인한 수량 (0 = 잘못 간 것이 아님). 확인 전이면 null */
    @Column(name = "confirmed_quantity")
    private Integer confirmedQuantity;

    /** 돌려받아 본사 재고에 넣은 수량. 나머지는 못 쓰거나 돌려받지 않은 것이다. 아직 정리하지 않았으면 null */
    @Column(name = "restocked_quantity")
    private Integer restockedQuantity;

    ChangeRequestWrongItem(ChangeRequest request, Item item, int quantity) {
        this.request = request;
        this.item = item;
        this.quantity = quantity;
    }

    void changeQuantity(int quantity) {
        this.quantity = quantity;
    }

    void confirm(int quantity) {
        this.confirmedQuantity = quantity;
    }

    /** 돌려받기를 끝낸다. 검사는 서비스가 먼저 한다 */
    public void finishReturn(int restocked) {
        this.restockedQuantity = restocked;
    }

    /** 잘못 간 것이 맞는데 아직 정리하지 않았는지 */
    public boolean isWaitingReturn() {
        return confirmedQuantity != null && confirmedQuantity > 0 && restockedQuantity == null;
    }
}
