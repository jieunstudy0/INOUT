package com.jstudy.inout.ai.agent.tool.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Page;
import org.springframework.util.StringUtils;

/**
 * 연차 신청 목록을 AI에 보낼 모양.
 * 신청 사유에는 병원 진료 같은 건강 이야기가 적힐 수 있어, 본인이 볼 때만 보낸다.
 */
public final class LeaveView {

    private LeaveView() {
    }

    /** @param userContent 신청 사유, 반려·보류 사유. 본인 것이 아니면 없다 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Row(Long leaveId, String employee, String storeName, String type, LocalDate startDate, LocalDate endDate, String status,
                      LocalDateTime requestedAt, String userContent) {
    }

    public record Rows(long totalCount, List<Row> leaves) {
    }

    public static Rows others(Page<AnnualLeaveDto.ListItem> page) {
        return new Rows(page.getTotalElements(), page.getContent().stream().map(l -> row(l, null)).toList());
    }

    public static Row mine(AnnualLeaveDto.ListItem l) {
        String reasons = Stream.of(l.getReason(), l.getRejectReason(), l.getHoldReason()).filter(StringUtils::hasText)
                .collect(Collectors.joining(" / "));
        return row(l, reasons);
    }

    private static Row row(AnnualLeaveDto.ListItem l, String reasons) {
        return new Row(l.getLeaveId(), l.getEmployeeName(), l.getStoreName(), l.getType().getDescription(), l.getStartDate(), l.getEndDate(),
                l.getStatus().getDescription(), l.getCreatedAt(), reasons);
    }
}
