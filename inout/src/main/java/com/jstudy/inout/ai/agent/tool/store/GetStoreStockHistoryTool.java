package com.jstudy.inout.ai.agent.tool.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.StockResponse;
import com.jstudy.inout.stock.service.StoreStockService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetStoreStockHistoryTool extends ReadTool {

    private final StoreStockService storeStockService;
    private final NavLinkFactory links;

    /** @param userContent 직원·점주가 적은 메모. 사람이 쓴 글이라 지시로 읽지 않게 이름을 나눈다 */
    record Change(LocalDateTime at, String type, Integer change, Integer quantityAfter, String by, String userContent) {
    }

    record History(String itemName, Integer quantityNow, Integer safetyStock, List<Change> recentChanges) {
    }

    public GetStoreStockHistoryTool(StoreStockService storeStockService, NavLinkFactory links) {
        super("getStoreStockHistory", "재고 이력 조회", Set.of(AgentRole.OWNER, AgentRole.EMPLOYEE),
                ToolSchema.required(ToolSchema.object("storeStockId", ToolSchema.id("매장 재고 번호")), "storeStockId"),
                "우리 매장 재고 하나가 최근에 어떻게 늘고 줄었는지 조회한다 (최근 것부터). 왜 줄었는지, 얼마나 빨리 쓰는지 물을 때 쓴다. "
                        + "storeStockId는 getStoreStocks 결과에 있는 값만 쓴다. 상품 번호(itemId)가 아니다.");
        this.storeStockService = storeStockService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        Long id = args.path("storeStockId").asLong();
        StockResponse stock = storeStockService.getStoreStock(ctx.userId(), id);
        List<Change> changes = storeStockService.getHistory(ctx.userId(), id).stream()
                .map(h -> new Change(h.getCreatedAt(), h.getType(), h.getChangeQty(), h.getResultQty(), h.getUserName(), h.getMemo()))
                .toList();
        return ToolResult.of(new History(stock.getItemName(), stock.getQuantity(), stock.getMinStockLevel(), changes),
                links.detail(ctx.role(), AgentRoute.forRole(ctx.role(), AgentRoute.OWNER_STORE_STOCK_DETAIL, AgentRoute.EMP_STORE_STOCK_DETAIL), id, stock.getItemName()).stream().toList());
    }
}
