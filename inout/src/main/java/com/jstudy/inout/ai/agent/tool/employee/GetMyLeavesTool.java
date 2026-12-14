package com.jstudy.inout.ai.agent.tool.employee;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.agent.tool.common.LeaveView;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import com.jstudy.inout.leave.dto.LeaveDraftResponse;
import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.service.AnnualLeaveService;
import com.jstudy.inout.leave.service.LeaveDraftService;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
public class GetMyLeavesTool extends ReadTool {

    /** Service가 상태로 거르지 못해 넉넉히 읽고 도구에서 거른다 */
    private static final int LATEST = 100;
    private static final int SAVED_BUTTONS = 3;

    private final AnnualLeaveService annualLeaveService;
    private final LeaveDraftService leaveDraftService;
    private final NavLinkFactory links;

    /** @param savedForms 상태로 걸러도 모두 준다. 뺐더니 AI가 PENDING으로 걸러 놓고 저장한 신청서가 없다고 답했다 */
    record Leaves(double remainingLeaveDays, List<LeaveView.Row> leaves, List<SavedForm> savedForms) {
    }

    record SavedForm(Long savedFormId, String type, LocalDate startDate, LocalDate endDate, String userContent) {
        static SavedForm from(LeaveDraftResponse d) {
            return new SavedForm(d.draftId(), d.type().getDescription(), d.startDate(), d.endDate(), d.reason());
        }
    }

    public GetMyLeavesTool(AnnualLeaveService annualLeaveService, LeaveDraftService leaveDraftService, NavLinkFactory links) {
        super("getMyLeaves", "내 연차 조회", Set.of(AgentRole.EMPLOYEE),
                ToolSchema.object("status", ToolSchema.oneOf("이 상태만", names(LeaveStatus.values()))),
                "내 남은 연차 일수와 신청 내역을 최근 것부터 조회한다. remainingLeaveDays는 승인된 것만 뺀 값이라, 대기 중인 신청은 아직 빠지지 않았다. "
                        + "status: PENDING=점주 승인 대기, HOLD=보류, APPROVED=승인, REJECTED=반려, CANCELLED=취소. "
                        + "savedForms는 status와 상관없이 항상 오며, 임시저장만 해 둔 신청서다. 신청한 것이 아니며, 사용자가 화면에서 신청해야 점주에게 간다. "
                        + "저장한 신청서를 보여·열어·고쳐·신청해 달라는 말이면 여기서 멈추고 버튼을 안내하지 말고, 반드시 openSavedLeaveForm까지 불러 화면을 연다. 있는지 묻기만 했으면 열지 않는다.");
        this.annualLeaveService = annualLeaveService;
        this.leaveDraftService = leaveDraftService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        LeaveStatus status = oneOf(args, "status", LeaveStatus.class);
        List<AnnualLeaveDto.ListItem> leaves = annualLeaveService.getMyLeaveList(ctx.userId(),
                        PageRequest.of(0, LATEST, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent().stream()
                .filter(l -> status == null || l.getStatus() == status).toList();
        List<LeaveDraftResponse> saved = leaveDraftService.getMyDrafts(ctx.userId());
        List<NavLink> buttons = Stream.concat(
                saved.stream().limit(SAVED_BUTTONS).flatMap(d -> links.detail(ctx.role(), AgentRoute.EMP_LEAVE_DRAFT, d.draftId(), day(d.startDate())).stream()),
                links.listWithDetails(ctx.role(), AgentRoute.EMP_LEAVES, AgentRoute.EMP_LEAVE_DETAIL, leaves,
                        AnnualLeaveDto.ListItem::getLeaveId, l -> day(l.getStartDate())).stream()).toList();
        return ToolResult.of(new Leaves(annualLeaveService.getRemainingLeaveDays(ctx.userId()), leaves.stream().map(LeaveView::mine).toList(),
                        saved.stream().map(SavedForm::from).toList()), buttons);
    }

    private static String day(LocalDate date) {
        return date.getMonthValue() + "월 " + date.getDayOfMonth() + "일";
    }
}
