package com.jstudy.inout.leave.dto;

import com.jstudy.inout.leave.entity.LeaveDraft;
import com.jstudy.inout.leave.entity.LeaveType;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 임시저장한 연차 신청서. savedAt: 마지막으로 저장한 때 */
public record LeaveDraftResponse(Long draftId, LocalDate startDate, LocalDate endDate, LeaveType type, String reason, LocalDateTime savedAt) {

    public static LeaveDraftResponse from(LeaveDraft d) {
        return new LeaveDraftResponse(d.getId(), d.getStartDate(), d.getEndDate(), d.getType(), d.getReason(), d.getUpdatedAt());
    }
}
