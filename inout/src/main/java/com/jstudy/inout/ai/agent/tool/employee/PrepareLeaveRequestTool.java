package com.jstudy.inout.ai.agent.tool.employee;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.DraftTool;
import com.jstudy.inout.ai.agent.tool.DraftType;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.leave.service.AnnualLeaveService;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

/** 연차 신청서를 채운다. 저장하지 않는다 */
@Component
public class PrepareLeaveRequestTool extends DraftTool {

    private static final int LATEST = 100;
    /** "다음 주 수요일"이 맞게 계산됐는지 바로 보이게 요일을 붙인다 */
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd (E)", Locale.KOREAN);

    private final AnnualLeaveService annualLeaveService;
    private final NavLinkFactory links;

    record Result(boolean saved, String type, LocalDate startDate, LocalDate endDate, double days, double remainingLeaveDays, String warning) {
    }

    public PrepareLeaveRequestTool(AnnualLeaveService annualLeaveService, NavLinkFactory links) {
        super("prepareLeaveRequest", "연차 신청서 작성", Set.of(AgentRole.EMPLOYEE),
                ToolSchema.required(ToolSchema.object(
                        "leaveType", ToolSchema.oneOf("ANNUAL=연차, HALF_DAY=반차, SICK=병가. 비우면 ANNUAL", names(LeaveType.values())),
                        "startDate", ToolSchema.text("첫날 yyyy-MM-dd", 10),
                        "endDate", ToolSchema.text("마지막 날 yyyy-MM-dd. 하루면 비운다", 10),
                        "reason", ToolSchema.text("사용자가 말한 사유. 말하지 않았으면 비운다. 지어내지 않는다. 신청서에 오전·오후를 고르는 칸이 없으니 반차에서 말했으면 여기에 함께 적는다", 500)), "startDate"),
                "내 연차 신청서를 새로 채워 준다. 이미 임시저장해 둔 것을 열거나 신청하려는 말이면 이 도구 대신 openSavedLeaveForm을 부른다. 저장하거나 신청하지 않으며, 사용자가 화면에서 확인하고 신청해야 점주에게 간다. "
                        + "임시저장은 대신 할 수 없으니, 저장만 해 달라고 하면 이 도구로 채운 뒤 화면에서 [임시저장]을 누르라고 알린다. 날짜를 모르면 부르지 말고 먼저 묻는다. warning이 있으면 전한다.");
        this.annualLeaveService = annualLeaveService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        LeaveType type = args.has("leaveType") ? oneOf(args, "leaveType", LeaveType.class) : LeaveType.ANNUAL;
        requiredText(args, "startDate");
        LocalDate start = date(args, "startDate");
        LocalDate end = args.has("endDate") ? date(args, "endDate") : start;
        end = end == null ? start : end;
        if (start.isAfter(end)) {
            throw new InoutException(ErrorCode.INVALID_LEAVE_PERIOD);
        }
        if (type == LeaveType.HALF_DAY && !start.equals(end)) {
            throw invalid("반차는 하루만 신청할 수 있습니다.");
        }
        requireFree(ctx.userId(), start, end);

        double days = type == LeaveType.HALF_DAY ? 0.5 : ChronoUnit.DAYS.between(start, end) + 1;
        double remaining = annualLeaveService.getRemainingLeaveDays(ctx.userId());
        String reason = text(args, "reason");
        // 신청 자체는 막지 않는다. 남은 일수보다 많이 신청해도 화면은 받고, 점주가 정한다
        String warning = days > remaining ? "신청하는 일수(" + number(days) + "일)가 남은 연차(" + number(remaining) + "일)보다 많습니다."
                : start.isBefore(LocalDate.now()) ? "지난 날짜입니다." : null;
        return drafted(DraftType.LEAVE_REQUEST, new Result(false, type.getDescription(), start, end, days, remaining, warning),
                "%s · %s (%s일) · 남은 연차 %s일".formatted(type.getDescription(), period(start, end), number(days), number(remaining))
                        + (reason == null ? "" : "\n사유: " + reason)
                        + (warning == null ? "" : "\n" + warning),
                links.draft(ctx.role(), AgentRoute.EMP_LEAVE_REGISTER, null, "연차 신청서 확인하고 신청하기",
                        prefill("startDate", start.toString(), "endDate", end.toString(), "type", type.name(), "reason", reason)).orElseThrow());
    }

    /** 겹치면 신청할 때 거절된다. 화면까지 가서 알게 하지 않는다 */
    private void requireFree(Long userId, LocalDate start, LocalDate end) {
        annualLeaveService.getMyLeaveList(userId, PageRequest.of(0, LATEST, Sort.by(Sort.Direction.DESC, "endDate"))).getContent().stream()
                .filter(l -> !l.getStatus().isClosed() && !l.getStartDate().isAfter(end) && !l.getEndDate().isBefore(start))
                .findFirst().ifPresent(l -> {
                    throw new InoutException(ErrorCode.LEAVE_PERIOD_OVERLAP,
                            "이미 신청한 연차와 날짜가 겹칩니다: " + l.getStartDate() + " ~ " + l.getEndDate());
                });
    }

    static String period(LocalDate start, LocalDate end) {
        return start.equals(end) ? DAY.format(start) : DAY.format(start) + " ~ " + DAY.format(end);
    }

    private static String number(double days) {
        return days == Math.rint(days) ? String.valueOf((long) days) : String.valueOf(days);
    }
}
