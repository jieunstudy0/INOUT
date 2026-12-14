package com.jstudy.inout.request.dto;

import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.DeliveryIssueType;

/** 본사 받은 요청함의 매장·종류별 건수 한 줄. issueType은 배송 이상에만 있다. open은 아직 끝나지 않은(접수·처리 중) 건수 */
public record InboxCount(Long storeId, String storeName, ChangeRequestCategory category,
                         DeliveryIssueType issueType, long total, long open) {
}
