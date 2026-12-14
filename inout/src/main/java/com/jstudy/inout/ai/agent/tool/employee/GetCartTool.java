package com.jstudy.inout.ai.agent.tool.employee;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.order.dto.CartResponse;
import com.jstudy.inout.order.service.CartEmpService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetCartTool extends ReadTool {

    private final CartEmpService cartEmpService;
    private final NavLinkFactory links;

    record Row(Long itemId, String itemName, Integer quantity, Long unitPriceWon, Long subTotalWon) {
    }

    record Cart(Integer totalQuantity, Long totalWon, List<Row> items) {
    }

    public GetCartTool(CartEmpService cartEmpService, NavLinkFactory links) {
        super("getCart", "장바구니 조회", Set.of(AgentRole.EMPLOYEE), Map.of(),
                "내 장바구니에 담긴 품목과 합계를 조회한다. 담기만 한 것이고 아직 발주(기안)를 올린 것이 아니다.");
        this.cartEmpService = cartEmpService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        CartResponse c = cartEmpService.getCartList(ctx.userId());
        return ToolResult.of(new Cart(c.getTotalQuantity(), c.getTotalPrice(), c.getItems().stream()
                .map(i -> new Row(i.getItemId(), i.getItemName(), i.getQuantity(), i.getUnitPrice(), i.getSubTotal())).toList()),
                links.list(ctx.role(), AgentRoute.EMP_CART).stream().toList());
    }
}
