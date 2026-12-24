package com.jstudy.inout.ai.agent.tool.employee;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.stock.service.StockEmpService;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetAiStockSuggestionsTool extends ReadTool {

    private final StockEmpService stockEmpService;
    private final NavLinkFactory links;

    record Row(Long itemId, String itemName, Integer storeStock, Integer safetyStock, Integer orderedNotReceived, Integer recommendedQuantity, String reason, Long unitPriceWon) {
    }

    public GetAiStockSuggestionsTool(StockEmpService stockEmpService, NavLinkFactory links) {
        super("getAiStockSuggestions", "추천 상품 조회", Set.of(AgentRole.EMPLOYEE),
                ToolSchema.object("limit", ToolSchema.number("몇 개까지. 비우면 5", 1, ROWS)),
                "장바구니 화면의 AI 발주 추천과 같은 목록을 조회한다. 우리 매장 재고, 최근 7일 사용량, 이미 발주한 수량으로 계산하고 본사에 남은 수량까지만 권한다. "
                        + "무엇을 얼마나 발주할지 물으면 이 도구를, 지금 부족한 재고만 물으면 getStoreStocks(lowStockOnly=true)를 쓴다.");
        this.stockEmpService = stockEmpService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        return ToolResult.of(stockEmpService.getAiStockSuggestions(ctx.userId(), args.path("limit").asInt(5)).stream()
                        .map(s -> new Row(s.getItemId(), s.getItemName(), s.getCurrentStock(), s.getMinStockLevel(), s.getIncomingQty(), s.getRecommendQty(),
                                s.getReason(), s.getUnitPrice())).toList(),
                links.list(ctx.role(), AgentRoute.EMP_HQ_ITEMS).stream().toList());
    }
}
