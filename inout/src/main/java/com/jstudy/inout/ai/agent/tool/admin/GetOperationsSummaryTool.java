package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetOperationsSummaryTool extends ReadTool {

    private static final int DEFAULT_MONTHS = 6;

    private final OperationsReader operationsReader;
    private final NavLinkFactory links;

    public GetOperationsSummaryTool(OperationsReader operationsReader, NavLinkFactory links) {
        super("getOperationsSummary", "운영 현황 조회", Set.of(AgentRole.ADMIN),
                ToolSchema.object("months", ToolSchema.number("최근 몇 달치 (이번 달 포함). 비우면 6", 1, 12)),
                "본사 운영 흐름을 조회한다: 달마다 매장 발주 금액, 최근 30일에 발주를 많이 한 매장 5곳, 승인 대기·승인·반려 발주 수, 재고가 부족한 상품. "
                        + "추이나 비교를 물을 때 쓴다. 마지막 달은 이번 달이라 아직 끝나지 않았다. 발주가 없던 달은 나오지 않는다.");
        this.operationsReader = operationsReader;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        return ToolResult.of(operationsReader.read(args.path("months").asInt(DEFAULT_MONTHS)),
                links.list(ctx.role(), AgentRoute.ADMIN_DASHBOARD).stream().toList());
    }
}
