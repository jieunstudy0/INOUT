package com.jstudy.inout.ai.agent.tool.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.StockResponse;
import com.jstudy.inout.stock.service.StoreStockService;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetStoreStocksTool extends ReadTool {

    private final StoreStockService storeStockService;
    private final NavLinkFactory links;

    record Row(Long storeStockId, Long itemId, String itemName, String category, String unit,
               Integer quantity, Integer safetyStock, boolean low, String location) {
    }

    public GetStoreStocksTool(StoreStockService storeStockService, NavLinkFactory links) {
        super("getStoreStocks", "매장 재고 조회", Set.of(AgentRole.OWNER, AgentRole.EMPLOYEE),
                ToolSchema.object(
                        "lowStockOnly", ToolSchema.flag("안전재고 이하인 것만"),
                        "keyword", ToolSchema.text("상품 이름에 들어 있는 글자", 50)),
                "우리 매장에 있는 재고를 조회한다 (본사 창고 재고가 아니다). 안전재고에 견주어 많이 모자란 것부터 나온다. "
                        + "low=true는 수량이 안전재고 이하라는 뜻이다. 부족하거나 곧 떨어질 재고를 물으면 lowStockOnly=true로 부른다.");
        this.storeStockService = storeStockService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        boolean lowOnly = args.path("lowStockOnly").asBoolean();
        String keyword = args.path("keyword").asText().strip().toLowerCase();
        List<StockResponse> found = storeStockService.getStoreStocks(ctx.userId()).stream()
                .filter(s -> !lowOnly || s.isLow())
                .filter(s -> s.getItemName().toLowerCase().contains(keyword))
                .sorted(Comparator.comparingInt(s -> s.getQuantity() - s.getMinStockLevel()))
                .toList();

        List<NavLink> buttons = links.listWithDetails(ctx.role(),
                AgentRoute.forRole(ctx.role(), AgentRoute.OWNER_STORE_STOCKS, AgentRoute.EMP_STORE_STOCKS),
                AgentRoute.forRole(ctx.role(), AgentRoute.OWNER_STORE_STOCK_DETAIL, AgentRoute.EMP_STORE_STOCK_DETAIL),
                found, StockResponse::getStoreStockId, StockResponse::getItemName);
        return ToolResult.of(found.stream().map(s -> new Row(s.getStoreStockId(), s.getItemId(), s.getItemName(), s.getCategoryName(),
                s.getUnitDescription(), s.getQuantity(), s.getMinStockLevel(), s.isLow(), s.getLocation())).toList(), buttons);
    }
}
