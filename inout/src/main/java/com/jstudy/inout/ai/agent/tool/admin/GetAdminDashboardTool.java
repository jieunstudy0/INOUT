package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.dashboard.dto.DashboardSummaryResponse;
import com.jstudy.inout.dashboard.service.DashboardService;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class GetAdminDashboardTool extends ReadTool {

    private final DashboardService dashboardService;
    private final UserRepository userRepository;
    private final NavLinkFactory links;

    record Summary(long ordersToday, long orderWonToday, long ordersApprovedAllTime, long ordersRejectedAllTime, long ordersAllTime,
                   long partlyDecidedOrders, long inquiriesWaitingAnswer, long inquiriesWithAiDraft,
                   long itemsActive, long itemsLowStock, long itemsOutOfStock) {
    }

    public GetAdminDashboardTool(DashboardService dashboardService, UserRepository userRepository, NavLinkFactory links) {
        super("getAdminDashboard", "본사 요약 조회", Set.of(AgentRole.ADMIN), Map.of(),
                "본사 전체 요약을 조회한다: 오늘 들어온 매장 발주 건수와 금액, 품목이 일부만 처리된 발주 수(partlyDecidedOrders), 답변을 기다리는 문의 수, "
                        + "본사 상품 수와 부족·품절 수. AllTime으로 끝나는 값은 지금까지의 누적이다. 본사 승인을 기다리는 발주 수는 여기에 없으니 getOrders(status=ORDERED)로 본다.");
        this.dashboardService = dashboardService;
        this.userRepository = userRepository;
        this.links = links;
    }

    /** Service가 사용자의 소속 이름까지 읽으므로, 사용자를 읽는 것과 한 트랜잭션에 둔다 */
    @Override
    @Transactional(readOnly = true)
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        DashboardSummaryResponse d = dashboardService.getDashboardSummary(userRepository.findById(ctx.userId()).orElseThrow());
        return ToolResult.of(new Summary(d.getTodayNewOrderCount(), d.getTodayOrderAmount(), d.getCompletedOrderCount(), d.getRejectedOrderCount(),
                        d.getTotalOrderCount(), d.getUndecidedOrderCount(), d.getWaitingInquiryCount(), d.getAiDraftInquiryCount(),
                        d.getTotalActiveStockCount(), d.getLowStockCount(), d.getOutOfStockCount()),
                links.list(ctx.role(), AgentRoute.ADMIN_DASHBOARD).stream().toList());
    }
}
