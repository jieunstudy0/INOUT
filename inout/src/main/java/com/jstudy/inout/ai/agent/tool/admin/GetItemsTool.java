package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.stock.dto.admin.StockAdminResponse;
import com.jstudy.inout.stock.service.StockAdmService;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
public class GetItemsTool extends ReadTool {

    private final StockAdmService stockAdmService;
    private final NavLinkFactory links;

    record Row(Long itemId, String itemName, String category, String unit, Long unitPriceWon, Integer hqStock, Integer safetyStock) {
    }

    record Items(long totalCount, List<Row> items) {
    }

    public GetItemsTool(StockAdmService stockAdmService, NavLinkFactory links) {
        super("getItems", "본사 재고 조회", Set.of(AgentRole.ADMIN),
                ToolSchema.object(
                        "keyword", ToolSchema.text("상품 이름에 들어 있는 글자", 50),
                        "lowStockOnly", ToolSchema.flag("안전재고 이하인 것만 (품절 포함)")),
                "본사 창고의 상품과 재고를 조회한다 (매장 재고가 아니다). 품절이거나 곧 떨어질 상품을 물으면 lowStockOnly=true로 부른다. "
                        + "그때는 안전재고에 견주어 많이 모자란 것부터 나온다. hqStock이 0이면 품절이다.");
        this.stockAdmService = stockAdmService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        String keyword = text(args, "keyword");
        List<StockAdminResponse> found;
        long total;
        if (args.path("lowStockOnly").asBoolean()) {
            found = stockAdmService.getLowStockAlerts().stream().filter(i -> keyword == null || i.getName().toLowerCase().contains(keyword.toLowerCase()))
                    .sorted(Comparator.comparingInt(i -> i.getCurrentStock() - i.getMinStockLevel())).toList();
            total = found.size();
        } else {
            Page<StockAdminResponse> page = stockAdmService.getAdminStockList(keyword, false, PageRequest.of(0, ROWS, Sort.by("name")));
            found = page.getContent();
            total = page.getTotalElements();
        }
        return ToolResult.of(new Items(total, found.stream().limit(ROWS).map(i -> new Row(i.getItemId(), i.getName(), i.getCategoryName(),
                        i.getUnitDescription(), i.getUnitPrice(), i.getCurrentStock(), i.getMinStockLevel())).toList()),
                links.listWithDetails(ctx.role(), AgentRoute.ADMIN_STOCK, AgentRoute.ADMIN_STOCK_DETAIL, found,
                        StockAdminResponse::getItemId, StockAdminResponse::getName));
    }
}
