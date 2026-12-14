package com.jstudy.inout.request.service;

import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestCategory.Handler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 수정 요청 알림과, 알림을 눌렀을 때 가는 화면 (요청 상세. 예치금 충전 요청만 예치금 메뉴) */
@Component
@RequiredArgsConstructor
class ChangeRequestNotices {

    /** 예치금 충전 요청 알림은 예치금 메뉴로 보낸다. 같은 알림이 [알림] 목록과 [예치금 → 직원 충전 요청]에 함께 보인다. */
    static final String OWNER_DEPOSIT_REQUESTS_LINK = "/owner/deposit/requests";
    static final String EMP_DEPOSIT_LINK = "/emp/deposit/requests";

    private final Notifier notifier;

    /** 처리하는 쪽(점주 또는 본사)에게 */
    void toHandler(NotificationType type, ChangeRequest r, String title, Long actorId) {
        notifier.send(type, title, r.getTitle(), actorId, r.getHandler() == Handler.OWNER
                ? Target.storeOwners(r.getStore().getId(), ownerLink(r)) : Target.admins(adminLink(r)));
    }

    /** 요청한 사람에게 바뀐 상태를 */
    void statusToRequester(ChangeRequest r, Long actorId) {
        notifier.send(NotificationType.CHANGE_REQUEST_UPDATED,
                "요청이 '" + r.getStatus().getLabel() + "' 상태가 되었습니다", r.getTitle(), actorId, requester(r));
    }

    /** 돈이 들어오거나 매장이 할 일이 생겼을 때: 요청한 사람과 함께 점주에게도 */
    void toStore(ChangeRequest r, String title, String message, Long actorId) {
        notifier.send(NotificationType.CHANGE_REQUEST_UPDATED, title, message, actorId,
                requester(r), Target.storeOwners(r.getStore().getId(), ownerLink(r)));
    }

    /** 매장 직원·점주에게: 이상 신고를 처리하려면 수령 확인이 필요하다 */
    void askReceipt(ChangeRequest r, Long actorId) {
        String path = "/receipts/" + r.getRefId();
        notifier.send(NotificationType.CHANGE_REQUEST_UPDATED, "발주 #" + r.getRefId() + " 수령 확인을 해 주세요",
                "받은 수량을 적어 주시면 본사가 " + r.getIssueType().getLabel() + " 신고를 바로 처리합니다.", actorId,
                Target.storeOwners(r.getStore().getId(), "/owner" + path), Target.storeEmployees(r.getStore().getId(), "/emp" + path));
    }

    private static Target requester(ChangeRequest r) {
        String link = r.isRequestedByOwner() ? "/owner/requests/" + r.getId()
                : r.getCategory() == ChangeRequestCategory.DEPOSIT_CHARGE ? EMP_DEPOSIT_LINK : "/emp/requests/" + r.getId();
        return Target.user(r.getRequester().getId(), link);
    }

    private static String ownerLink(ChangeRequest r) {
        return r.getCategory() == ChangeRequestCategory.DEPOSIT_CHARGE ? OWNER_DEPOSIT_REQUESTS_LINK : "/owner/requests/" + r.getId();
    }

    private static String adminLink(ChangeRequest r) {
        return "/admin/requests/" + r.getId();
    }
}
