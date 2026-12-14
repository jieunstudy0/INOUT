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
public class GetOrderableItemsTool extends HqItemsTool {

    private final NavLinkFactory links;

    public GetOrderableItemsTool(StockEmpService stockEmpService, NavLinkFactory links) {
        super(stockEmpService, "getOrderableItems", AgentRole.OWNER);
        this.links = links;
    }

    /** 점주에게는 본사 상품 화면이 없다. 발주를 확인하고 결제하는 화면으로 안내한다 */
    @Override
    List<NavLink> buttons(List<ItemResponse> items) {
        return links.list(AgentRole.OWNER, AgentRoute.OWNER_ORDERS).stream().toList();
    }
}
