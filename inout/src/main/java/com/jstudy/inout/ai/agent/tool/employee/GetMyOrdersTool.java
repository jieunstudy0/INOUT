package com.jstudy.inout.ai.agent.tool.employee;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.agent.tool.common.OrderView;
import com.jstudy.inout.order.dto.OrderListResponse;
import com.jstudy.inout.order.service.OrderEmpService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

@Component
public class GetMyOrdersTool extends ReadTool {

    private final OrderEmpService orderEmpService;
    private final NavLinkFactory links;

    record Row(Long orderId, LocalDateTime requestedAt, String status, String deliveryStatus, String requestedBy, boolean mine, Long totalWon,
               String items, LocalDate deliveryDueDate) {
    }

    record Orders(long totalCount, List<Row> orders) {
    }

    public GetMyOrdersTool(OrderEmpService orderEmpService, NavLinkFactory links) {
        super("getMyOrders", "발주 조회", Set.of(AgentRole.EMPLOYEE),
                ToolSchema.object(
                        "mineOnly", ToolSchema.flag("내가 올린 것만. 비우면 우리 매장 전체"),
                        "orderId", ToolSchema.id("발주 번호. 품목까지 자세히 볼 때")),
                "발주(주문, 기안)를 최근 것부터 조회한다. \"내 주문\"처럼 물으면 mineOnly=true로 부른다. 발주는 직원이 기안을 올리면 점주가 결제하고 본사가 승인한다. "
                        + "deliveryStatus는 배송 상태이고, null이면 아직 배송이 시작되지 않은 것이다.");
        this.orderEmpService = orderEmpService;
        this.links = links;
    }

    /** 다른 매장의 발주면 Service가 NOT_OWNER로 막는다 */
    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        if (args.has("orderId")) {
            Long orderId = args.path("orderId").asLong();
            return ToolResult.of(OrderView.from(orderEmpService.getOrderDetails(ctx.userId(), ctx.storeId(), orderId)),
                    links.detail(ctx.role(), AgentRoute.EMP_ORDER_DETAIL, orderId, "#" + orderId).stream().toList());
        }
        Page<OrderListResponse> page = orderEmpService.getOrders(ctx.userId(), args.path("mineOnly").asBoolean() ? null : ctx.storeId(),
                PageRequest.of(0, ROWS));
        return ToolResult.of(new Orders(page.getTotalElements(), page.getContent().stream()
                        .map(o -> new Row(o.getOrderRequestId(), o.getRequestDate(), o.getStatus().getDescription(),
                                o.getDeliveryStatus() == null ? null : o.getDeliveryStatus().getDescription(), o.getEmployeeName(), o.isMine(),
                                o.getTotalPrice(), o.getRepresentativeItemName(), o.getDeliveryDueDate())).toList()),
                links.listWithDetails(ctx.role(), AgentRoute.EMP_ORDERS, AgentRoute.EMP_ORDER_DETAIL, page.getContent(),
                        OrderListResponse::getOrderRequestId, o -> "#" + o.getOrderRequestId()));
    }
}
