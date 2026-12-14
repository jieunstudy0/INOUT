package com.jstudy.inout.leave.dto;

import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.entity.LeaveType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

public class AnnualLeaveDto {

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CreateRequest {
        @NotNull(message = "시작일은 필수입니다.")
        private LocalDate startDate;

        @NotNull(message = "종료일은 필수입니다.")
        private LocalDate endDate;

        @NotNull(message = "연차 종류를 선택해주세요.")
        private LeaveType type;

        @Size(max = 500, message = "사유는 500자 이내로 입력해주세요.")
        private String reason;
    }

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ProcessRequest {
        @NotNull(message = "처리 상태를 선택해주세요.")
        private LeaveStatus status;

        @Size(max = 500, message = "반려 사유는 500자 이내로 입력해주세요.")
        private String rejectReason;

        @Size(max = 500, message = "보류 사유는 500자 이내로 입력해주세요.")
        private String holdReason;
    }

    @Getter
    @Builder
    public static class ListItem {
        private Long leaveId;
        private String employeeName;
        private LocalDate startDate;
        private LocalDate endDate;
        private LeaveType type;
        private LeaveStatus status;
        /** 직원이 적은 신청 사유 — 점주가 목록·처리 창에서 보고 판단한다 */
        private String reason;
        private String rejectReason;
        private String holdReason;
        /** 연차를 쓴 매장 (신청 때 소속 매장. 예전 기록이 비어 있으면 직원의 지금 매장) */
        private Long storeId;
        private String storeName;
        private LocalDateTime createdAt;
    }

    @Getter
    @Builder
    public static class DetailResponse {
        private Long leaveId;
        private Long userId;
        private String employeeName;
        private LocalDate startDate;
        private LocalDate endDate;
        private LeaveType type;
        private String reason;
        private LeaveStatus status;
        private String rejectReason;
        private String holdReason;
        private String processorName;
        private LocalDateTime processedAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    public static ListItem toListItem(AnnualLeave leave) {
        return ListItem.builder()
                .leaveId(leave.getId())
                .employeeName(UserDisplayNames.displayName(leave.getUser()))
                .startDate(leave.getStartDate())
                .endDate(leave.getEndDate())
                .type(leave.getType())
                .status(leave.getStatus())
                .reason(leave.getReason())
                .rejectReason(leave.getRejectReason())
                .holdReason(leave.getHoldReason())
                .storeId(storeOf(leave) != null ? storeOf(leave).getId() : null)
                .storeName(storeOf(leave) != null ? storeOf(leave).getName() : null)
                .createdAt(leave.getCreatedAt())
                .build();
    }

    private static com.jstudy.inout.common.auth.entity.Store storeOf(AnnualLeave leave) {
        return leave.getStore() != null ? leave.getStore() : leave.getUser().getStore();
    }

    public static DetailResponse toDetail(AnnualLeave leave) {
        return DetailResponse.builder()
                .leaveId(leave.getId())
                .userId(leave.getUser().getId())
                .employeeName(UserDisplayNames.displayName(leave.getUser()))
                .startDate(leave.getStartDate())
                .endDate(leave.getEndDate())
                .type(leave.getType())
                .reason(leave.getReason())
                .status(leave.getStatus())
                .rejectReason(leave.getRejectReason())
                .holdReason(leave.getHoldReason())
                .processorName(leave.getProcessor() != null ? leave.getProcessor().getName() : null)
                .processedAt(leave.getProcessedAt())
                .createdAt(leave.getCreatedAt())
                .updatedAt(leave.getUpdatedAt())
                .build();
    }
}
