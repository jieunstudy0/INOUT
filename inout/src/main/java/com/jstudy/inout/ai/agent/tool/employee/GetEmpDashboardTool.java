package com.jstudy.inout.ai.agent.tool.employee;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.dashboard.dto.DashboardEmpResponse;
import com.jstudy.inout.dashboard.service.DashboardEmpService;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetEmpDashboardTool extends ReadTool {

    private final DashboardEmpService dashboardEmpService;
    private final NavLinkFactory links;

    record Summary(double remainingLeaveDays, int grantedLeaveDays, LocalDate hireDate, Long daysSinceHired, int cartItemCount,
                   long storeDepositBalanceWon) {
    }

    public GetEmpDashboardTool(DashboardEmpService dashboardEmpService, NavLinkFactory links) {
        super("getEmpDashboard", "내 요약 조회", Set.of(AgentRole.EMPLOYEE), Map.of(),
                "내 요약을 조회한다: 남은 연차 일수, 입사일과 근무한 날 수, 장바구니에 담은 품목 수, 매장 예치금 잔액.");
        this.dashboardEmpService = dashboardEmpService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        DashboardEmpResponse d = dashboardEmpService.getSummary(ctx.userId());
        DashboardEmpResponse.Employment e = d.getEmployment();
        return ToolResult.of(new Summary(d.getRemainingLeaveDays(), d.getGrantedLeaveDays(), e == null ? null : e.hireDate(),
                e == null ? null : e.days(), d.getCartItemCount(), d.getDepositBalance()),
                links.list(ctx.role(), AgentRoute.EMP_DASHBOARD).stream().toList());
    }
}
