package com.jstudy.inout.ai.agent.tool.admin;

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
import com.jstudy.inout.leave.service.AnnualLeaveService;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
public class GetLeavesTool extends ReadTool {

    private final AnnualLeaveService annualLeaveService;
    private final StoreNameFinder stores;
    private final NavLinkFactory links;

    public GetLeavesTool(AnnualLeaveService annualLeaveService, StoreNameFinder stores, NavLinkFactory links) {
        super("getLeaves", "연차 현황 조회", Set.of(AgentRole.ADMIN),
                ToolSchema.object(
                        "storeName", ToolSchema.text("이 매장만. 매장 이름", 50),
                        "status", ToolSchema.oneOf("이 상태만", names(LeaveStatus.values())),
                        "keyword", ToolSchema.text("직원 이름에 들어 있는 글자", 50)),
                "모든 매장 직원의 연차 신청을 최근에 신청한 것부터 조회한다. 연차는 점주가 승인하고 본사는 보기만 한다. "
                        + "status: PENDING=점주 승인 대기, HOLD=보류, APPROVED=승인, REJECTED=반려, CANCELLED=취소. 신청 사유는 여기서 볼 수 없다.");
        this.annualLeaveService = annualLeaveService;
        this.stores = stores;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        AnnualLeaveService.Filter filter = new AnnualLeaveService.Filter(oneOf(args, "status", LeaveStatus.class), null, text(args, "keyword"));
        return ToolResult.of(LeaveView.others(annualLeaveService.getLeaveListForHq(stores.find(text(args, "storeName")), filter,
                        PageRequest.of(0, ROWS, Sort.by(Sort.Direction.DESC, "createdAt")))),
                links.list(ctx.role(), AgentRoute.ADMIN_LEAVES).stream().toList());
    }
}
