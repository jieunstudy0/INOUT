package com.jstudy.inout.request.dto;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import lombok.Builder;

/**
 * 받은 요청함에서 볼 조건. 비운 조건은 쓰지 않는다.
 *
 * @param openOnly  아직 끝나지 않은 요청(접수·처리 중)만
 * @param category  그 종류만
 * @param excluded  그 종류를 빼고 (점주의 [수정 요청]은 예치금 충전 요청을 뺀다)
 * @param orderId   그 발주를 가리키는 요청만 (본사)
 * @param storeId   그 매장이 보낸 요청만 (본사). 점주는 늘 자기 매장만 본다
 * @param issueType 배송 이상의 세부 종류 (본사)
 */
@Builder
public record InboxFilter(boolean openOnly, ChangeRequestCategory category, ChangeRequestCategory excluded,
                          Long orderId, Long storeId, DeliveryIssueType issueType) {

    public Collection<ChangeRequestStatus> statuses() {
        List<ChangeRequestStatus> all = Arrays.asList(ChangeRequestStatus.values());
        return openOnly ? all.stream().filter(s -> !s.isFinished()).toList() : all;
    }
}
