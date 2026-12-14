package com.jstudy.inout.ai.agent.tool.owner;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.agent.tool.common.LeaveView;
import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.leave.service.AnnualLeaveService;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
public class GetLeaveRequestsTool extends ReadTool {

    private final AnnualLeaveService annualLeaveService;
    private final NavLinkFactory links;

    public GetLeaveRequestsTool(AnnualLeaveService annualLeaveService, NavLinkFactory links) {
        super("getLeaveRequests", "연차 신청 조회", Set.of(AgentRole.OWNER),
                ToolSchema.object(
                        "status", ToolSchema.oneOf("이 상태만", names(LeaveStatus.values())),
                        "type", ToolSchema.oneOf("이 종류만", names(LeaveType.values())),
                        "keyword", ToolSchema.text("직원 이름에 들어 있는 글자", 50)),
                "우리 매장 직원들의 연차 신청을 최근에 신청한 것부터 조회한다. status: PENDING=점주 승인 대기, HOLD=보류, APPROVED=승인, REJECTED=반려, CANCELLED=취소. "
                        + "승인할 연차를 물으면 PENDING으로 부른다. 신청 사유는 여기서 볼 수 없으니 연차 화면에서 보도록 안내한다.");
        this.annualLeaveService = annualLeaveService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        AnnualLeaveService.Filter filter = new AnnualLeaveService.Filter(oneOf(args, "status", LeaveStatus.class),
                oneOf(args, "type", LeaveType.class), text(args, "keyword"));
        return ToolResult.of(LeaveView.others(annualLeaveService.getLeaveListByStore(ctx.storeId(), filter,
                        PageRequest.of(0, ROWS, Sort.by(Sort.Direction.DESC, "createdAt")))),
                links.list(ctx.role(), AgentRoute.OWNER_LEAVES).stream().toList());
    }
}
