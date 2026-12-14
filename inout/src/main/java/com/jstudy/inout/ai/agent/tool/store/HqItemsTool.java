package com.jstudy.inout.ai.agent.tool.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.stock.dto.emp.ItemResponse;
import com.jstudy.inout.stock.service.StockEmpService;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/**
 * 본사 상품 조회의 공통 부분. 직원과 점주가 같은 Service를 쓰지만,
 * 도구 이름과 안내할 화면이 달라 역할마다 따로 둔다 ({@code getHqItems}, {@code getOrderableItems}).
 */
abstract class HqItemsTool extends ReadTool {

    private final StockEmpService stockEmpService;

    record Row(Long itemId, String itemName, String category, String unit, Long unitPriceWon, Integer hqStock, String hqStatus) {
    }

    record Items(long totalCount, int page, int totalPages, List<Row> items) {
    }

    HqItemsTool(StockEmpService stockEmpService, String name, AgentRole role) {
        super(name, "본사 상품 조회", Set.of(role),
                ToolSchema.object(
                        "keyword", ToolSchema.text("상품 이름에 들어 있는 글자", 50),
                        "page", ToolSchema.number("몇 번째 쪽 (0부터)", 0, 1000)),
                "본사에 발주할 수 있는 상품을 이름순으로 조회한다. 가격과 단위, 본사 창고의 재고(hqStock)가 나온다. "
                        + "우리 매장에 얼마나 있는지는 getStoreStocks로 본다. 본사 재고는 조회한 순간의 값이라 발주할 때 달라질 수 있다.");
        this.stockEmpService = stockEmpService;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        Page<ItemResponse> page = stockEmpService.getEmployeeStockList(text(args, "keyword"),
                PageRequest.of(args.path("page").asInt(), ROWS, Sort.by("name")));
        return ToolResult.of(new Items(page.getTotalElements(), page.getNumber(), page.getTotalPages(), page.getContent().stream()
                .map(i -> new Row(i.getItemId(), i.getName(), i.getCategoryName(), i.getUnitDescription(), i.getUnitPrice(),
                        i.getCurrentStock(), i.getStatus())).toList()), buttons(page.getContent()));
    }

    abstract List<NavLink> buttons(List<ItemResponse> items);
}
