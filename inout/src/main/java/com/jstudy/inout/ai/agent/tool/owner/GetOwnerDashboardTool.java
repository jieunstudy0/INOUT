package com.jstudy.inout.ai.agent.tool.owner;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.dashboard.dto.DashboardOwnerResponse;
import com.jstudy.inout.dashboard.service.DashboardOwnerService;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetOwnerDashboardTool extends ReadTool {

    private final DashboardOwnerService dashboardOwnerService;
    private final NavLinkFactory links;

    /** 이름에 뜻을 적어 AI가 숫자를 잘못 읽지 않게 한다 */
    record Summary(long depositBalanceWon, long draftOrdersWaitingOwnerPayment, long draftOrdersTotalWon,
                   long thisMonthOrderWon, long lastMonthOrderWon, long ordersWaitingHqApproval,
                   long deliveriesPreparing, long deliveriesShipping, long deliveriesArrivedToday) {
    }

    public GetOwnerDashboardTool(DashboardOwnerService dashboardOwnerService, NavLinkFactory links) {
        super("getOwnerDashboard", "매장 요약 조회", Set.of(AgentRole.OWNER),
                Map.of(),
                "우리 매장의 오늘 요약을 조회한다: 예치금 잔액, 점주가 결제할 기안 수와 금액, 이번 달·지난달 발주 금액, "
                        + "본사 승인을 기다리는 발주 수, 준비 중·배송 중·오늘 도착한 배송 수. 전체 상황을 묻거나 금액·건수를 물을 때 쓴다.");
        this.dashboardOwnerService = dashboardOwnerService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        DashboardOwnerResponse d = dashboardOwnerService.getSummary(ctx.userId());
        Summary summary = new Summary(d.getDepositBalance(), d.getDraftCount(), d.getDraftAmount(),
                d.getMonthOrderAmount(), d.getLastMonthOrderAmount(), d.getPendingOrderCount(),
                d.getReadyDeliveryCount(), d.getShippingDeliveryCount(), d.getArrivedTodayCount());
        return ToolResult.of(summary, links.list(ctx.role(), AgentRoute.OWNER_DASHBOARD).stream().toList());
    }
}
