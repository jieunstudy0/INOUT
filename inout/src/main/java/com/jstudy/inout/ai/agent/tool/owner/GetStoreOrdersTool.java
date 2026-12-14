package com.jstudy.inout.ai.agent.tool.owner;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.agent.tool.common.OrderView;
import com.jstudy.inout.order.dto.OrderAdminResponse;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.service.OrderOwnerService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

@Component
public class GetStoreOrdersTool extends ReadTool {

    private final OrderOwnerService orderOwnerService;
    private final NavLinkFactory links;

    record Row(Long orderId, LocalDateTime requestedAt, String status, String requestedBy, Long totalWon,
               String firstItem, Integer itemCount, LocalDate deliveryDueDate) {
    }

    record Orders(long totalCount, List<Row> orders) {
    }

    public GetStoreOrdersTool(OrderOwnerService orderOwnerService, NavLinkFactory links) {
        super("getStoreOrders", "발주 조회", Set.of(AgentRole.OWNER),
                ToolSchema.object(
                        "status", ToolSchema.oneOf("이 상태만", names(OrderStatus.REQUESTED, OrderStatus.ORDERED, OrderStatus.APPROVED, OrderStatus.REJECTED, OrderStatus.CANCELLED)),
                        "orderId", ToolSchema.id("발주 번호. 하나를 자세히 볼 때")),
                "우리 매장이 본사에 넣은 발주(주문)를 최근 것부터 조회한다. orderId를 주면 그 발주의 품목까지 본다. "
                        + "status: REQUESTED=점주가 확인하고 결제할 직원 기안, ORDERED=결제하고 본사 승인을 기다림, APPROVED=본사 승인, "
                        + "REJECTED=반려, CANCELLED=취소. 배송이 어디까지 왔는지는 getStoreDeliveries로 본다.");
        this.orderOwnerService = orderOwnerService;
        this.links = links;
    }

    /** 다른 매장의 발주면 Service가 CROSS_STORE_FORBIDDEN으로 막는다 */
    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        if (args.has("orderId")) {
            Long orderId = args.path("orderId").asLong();
            return ToolResult.of(OrderView.from(orderOwnerService.getStoreOrderDetail(ctx.userId(), orderId)),
                    links.detail(ctx.role(), AgentRoute.OWNER_ORDER_DETAIL, orderId, "#" + orderId).stream().toList());
        }
        Page<OrderAdminResponse> page = orderOwnerService.getStoreOrders(ctx.userId(), oneOf(args, "status", OrderStatus.class), PageRequest.of(0, ROWS));
        return ToolResult.of(new Orders(page.getTotalElements(), page.getContent().stream()
                        .map(o -> new Row(o.getOrderRequestId(), o.getRequestDate(), o.getStatus().getDescription(), o.getEmployeeName(),
                                o.getTotalPrice(), o.getRepresentativeItemName(), o.getItemCount(), o.getDeliveryDueDate())).toList()),
                links.listWithDetails(ctx.role(), AgentRoute.OWNER_ORDERS, AgentRoute.OWNER_ORDER_DETAIL, page.getContent(),
                        OrderAdminResponse::getOrderRequestId, o -> "#" + o.getOrderRequestId()));
    }
}
