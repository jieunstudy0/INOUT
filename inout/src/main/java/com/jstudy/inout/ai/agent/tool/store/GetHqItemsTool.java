package com.jstudy.inout.ai.agent.tool.store;

import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.stock.dto.emp.ItemResponse;
import com.jstudy.inout.stock.service.StockEmpService;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class GetHqItemsTool extends HqItemsTool {

    private final NavLinkFactory links;

    public GetHqItemsTool(StockEmpService stockEmpService, NavLinkFactory links) {
        super(stockEmpService, "getHqItems", AgentRole.EMPLOYEE);
        this.links = links;
    }

    @Override
    List<NavLink> buttons(List<ItemResponse> items) {
        return links.listWithDetails(AgentRole.EMPLOYEE, AgentRoute.EMP_HQ_ITEMS, AgentRoute.EMP_HQ_ITEM_DETAIL, items,
                ItemResponse::getItemId, ItemResponse::getName);
    }
}
