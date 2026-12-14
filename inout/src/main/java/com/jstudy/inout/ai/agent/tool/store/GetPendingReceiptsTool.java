package com.jstudy.inout.ai.agent.tool.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.stock.service.StoreReceiptService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetPendingReceiptsTool extends ReadTool {

    private final StoreReceiptService storeReceiptService;
    private final NavLinkFactory links;

    record Line(String itemName, String unit, Integer quantity) {
    }

    record Row(Long orderId, String status, boolean resendOfShortage, LocalDateTime shippedAt, LocalDateTime deliveredAt, String requestedBy,
               List<Line> items) {
    }

    public GetPendingReceiptsTool(StoreReceiptService storeReceiptService, NavLinkFactory links) {
        super("getPendingReceipts", "수령 확인할 배송 조회", Set.of(AgentRole.OWNER, AgentRole.EMPLOYEE), Map.of(),
                "우리 매장이 아직 수령 확인하지 않은 배송과 그 품목을 조회한다. 수령 확인을 해야 매장 재고가 늘어난다. "
                        + "resendOfShortage=true는 본사가 부족분을 다시 보낸 배송이다. 받을 것, 입고 처리할 것, 수령할 것이 있는지 물을 때 쓴다.");
        this.storeReceiptService = storeReceiptService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        List<Row> rows = storeReceiptService.getPendingReceipts(ctx.userId()).stream()
                .map(r -> new Row(r.getOrderId(), DeliveryStatus.valueOf(r.getDeliveryStatus()).getDescription(), r.isResend(), r.getShippedAt(),
                        r.getDeliveredAt(), r.getRequestUserName(),
                        r.getLines().stream().map(l -> new Line(l.getItemName(), l.getUnitDescription(), l.getOrderedQty())).toList()))
                .toList();
        return ToolResult.of(rows, links.list(ctx.role(),
                AgentRoute.forRole(ctx.role(), AgentRoute.OWNER_RECEIPTS, AgentRoute.EMP_RECEIPTS)).stream().toList());
    }
}
