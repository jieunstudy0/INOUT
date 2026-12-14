package com.jstudy.inout.request.dto;

import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.RequestStep;
import java.util.Arrays;
import java.util.Collection;

/**
 * 매장이 보낸 요청 목록에서 볼 조건. 내가 보낸 요청은 늘 보인다.
 *
 * @param userId       보는 사람
 * @param storeId      보는 사람의 매장 (없으면 내가 보낸 요청만)
 * @param seesPersonal 다른 사람의 개인적인 요청(연차·내 정보)도 보는지 (점주만)
 * @param mineOnly     내가 보낸 요청만
 * @param view         어느 목록인지 (누구에게 보냈는지, 누가 보냈는지)
 * @param step         그 단계만. 비우면 전부
 */
public record StoreRequestFilter(Long userId, Long storeId, boolean seesPersonal, boolean mineOnly, StoreRequestView view,
                                 RequestStep step) {

    public Collection<ChangeRequestCategory> personal() {
        return Arrays.stream(ChangeRequestCategory.values()).filter(ChangeRequestCategory::isPersonal).toList();
    }

    public String stepName() {
        return step == null ? null : step.name();
    }

    public StoreRequestFilter with(RequestStep next) {
        return new StoreRequestFilter(userId, storeId, seesPersonal, mineOnly, view, next);
    }
}
