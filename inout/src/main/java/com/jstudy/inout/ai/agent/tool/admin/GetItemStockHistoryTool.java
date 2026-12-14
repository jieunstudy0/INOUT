package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.stock.dto.admin.StockDetailResponse;
import com.jstudy.inout.stock.service.StockAdmService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetItemStockHistoryTool extends ReadTool {

    private final StockAdmService stockAdmService;
    private final NavLinkFactory links;

    /** @param userContent 담당자가 적은 메모 */
    record Change(LocalDateTime at, String type, Integer change, Integer stockAfter, String by, String userContent) {
    }

    record History(String itemName, Integer hqStockNow, Integer safetyStock, String vendor, String factory, Integer leadTimeDays,
                   Long totalReceivedAllTime, Long totalUsedAllTime, List<Change> recentChanges) {
    }

    public GetItemStockHistoryTool(StockAdmService stockAdmService, NavLinkFactory links) {
        super("getItemStockHistory", "본사 재고 이력 조회", Set.of(AgentRole.ADMIN),
                ToolSchema.required(ToolSchema.object("itemId", ToolSchema.id("상품 번호")), "itemId"),
                "본사 상품 하나의 재고와 최근에 들어오고 나간 이력을 조회한다. 협력사·공장, 들여오는 데 걸리는 날(leadTimeDays)도 나온다. itemId는 getItems 결과에 있는 값만 쓴다.");
        this.stockAdmService = stockAdmService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        StockDetailResponse s = stockAdmService.getStockDetail(args.path("itemId").asLong(), 0, ROWS);
        return ToolResult.of(new History(s.getItemName(), s.getCurrentStock(), s.getMinStockLevel(), s.getVendorName(), s.getFactoryName(),
                        s.getLeadTimeDays(), s.getTotalReceived(), s.getTotalUsed(), s.getHistory().stream()
                        .map(h -> new Change(h.getDate(), h.getType(), h.getChangeQty(), h.getResultStock(), h.getWorkerName(), h.getRemarks())).toList()),
                links.detail(ctx.role(), AgentRoute.ADMIN_STOCK_DETAIL, s.getItemId(), s.getItemName()).stream().toList());
    }
}
