package com.jstudy.inout.request.dto;

import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestCategory.Handler;
import java.util.Arrays;
import java.util.Collection;

/**
 * 매장이 보낸 요청을 나눠 보는 목록. 누가 처리하는지(점주·본사)와 누가 보냈는지(직원·점주)로 나눈다.
 * 예치금 충전 요청은 {@link #DEPOSIT}에만 있고 수정 요청 목록에는 섞지 않는다.
 */
public enum StoreRequestView {
    /** 수정 요청 전부 */
    ALL(null, null),
    /** 점주에게 보낸 수정 요청 */
    TO_OWNER(Handler.OWNER, null),
    /** 본사로 보낸 수정 요청 (직원·점주 모두) */
    TO_HQ(Handler.HQ, null),
    /** 직원이 본사로 보낸 수정 요청 */
    TO_HQ_BY_EMPLOYEE(Handler.HQ, false),
    /** 점주가 본사로 보낸 수정 요청 */
    TO_HQ_BY_OWNER(Handler.HQ, true),
    /** 예치금 충전 요청 */
    DEPOSIT(Handler.OWNER, null);

    private final Handler handler;
    private final Boolean byOwner;

    StoreRequestView(Handler handler, Boolean byOwner) {
        this.handler = handler;
        this.byOwner = byOwner;
    }

    /** 이 목록에 나오는 종류. 처리하는 쪽은 종류로 정해지므로 종류만 고르면 된다 */
    public Collection<ChangeRequestCategory> categories() {
        return Arrays.stream(ChangeRequestCategory.values())
                .filter(c -> (c == ChangeRequestCategory.DEPOSIT_CHARGE) == (this == DEPOSIT))
                .filter(c -> handler == null || c.getHandler() == handler)
                .toList();
    }

    /** 점주가 보낸 것만(true) / 직원이 보낸 것만(false) / 모두(null) */
    public Boolean byOwner() {
        return byOwner;
    }
}
