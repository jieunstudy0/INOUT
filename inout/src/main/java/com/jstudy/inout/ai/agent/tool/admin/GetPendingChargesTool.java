package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.payment.service.ChargeService;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetPendingChargesTool extends ReadTool {

    private final ChargeService chargeService;
    private final NavLinkFactory links;

    /** @param userContent 점주가 적은 충전 이유 */
    record Row(Long chargeId, String storeName, String requestedBy, Long amountWon, LocalDateTime requestedAt, String userContent) {
    }

    public GetPendingChargesTool(ChargeService chargeService, NavLinkFactory links) {
        super("getPendingCharges", "충전 신청 조회", Set.of(AgentRole.ADMIN), Map.of(),
                "매장들이 낸 예치금 충전 신청 중 본사 승인을 기다리는 것을 최근 것부터 조회한다. 카드로 바로 충전한 것은 승인이 필요 없어 여기에 없다.");
        this.chargeService = chargeService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        return ToolResult.of(chargeService.getPendingChargeRequests().stream().map(c -> new Row(c.getId(), c.getStoreName(), c.getRequestUserName(),
                        c.getAmount(), c.getRequestDate(), c.getReason())).toList(),
                links.list(ctx.role(), AgentRoute.ADMIN_CHARGES).stream().toList());
    }
}
