package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.agent.tool.common.OrderView;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.dto.OrderAdminDetailResponse;
import com.jstudy.inout.order.dto.OrderAdminResponse;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.service.OrderAdmService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

@Component
public class GetOrdersTool extends ReadTool {

    private final OrderAdmService orderAdmService;
    private final NavLinkFactory links;

    record Row(Long orderId, LocalDateTime requestedAt, String status, String storeName, String requestedBy, Long totalWon, String firstItem,
               Integer itemCount, LocalDate deliveryDueDate) {
    }

    record Orders(long totalCount, List<Row> orders) {
    }

    public GetOrdersTool(OrderAdmService orderAdmService, NavLinkFactory links) {
        super("getOrders", "매장 발주 조회", Set.of(AgentRole.ADMIN),
                ToolSchema.object(
                        "status", ToolSchema.oneOf("이 상태만", names(OrderStatus.ORDERED, OrderStatus.APPROVED, OrderStatus.REJECTED, OrderStatus.CANCELLED)),
                        "keyword", ToolSchema.text("매장·요청자·상품 이름이나 발주 번호", 50),
                        "orderId", ToolSchema.id("발주 번호. 품목과 본사 재고까지 볼 때")),
                "매장들이 본사에 넣은 발주를 최근 것부터 조회한다. status: ORDERED=점주가 결제해 본사 승인을 기다림, APPROVED=승인, REJECTED=반려, CANCELLED=취소. "
                        + "승인 대기 발주를 물으면 ORDERED로 부르고 totalCount를 말한다. 점주가 결제하기 전의 직원 기안은 본사에서 볼 수 없다.");
        this.orderAdmService = orderAdmService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        if (args.has("orderId")) {
            return detail(ctx, args.path("orderId").asLong());
        }
        OrderStatus status = oneOf(args, "status", OrderStatus.class);
        Page<OrderAdminResponse> page = orderAdmService.getStoreOrderPage(status == null ? List.of() : List.of(status), text(args, "keyword"), 0, ROWS);
        return ToolResult.of(new Orders(page.getTotalElements(), page.getContent().stream()
                        .map(o -> new Row(o.getOrderRequestId(), o.getRequestDate(), o.getStatus().getDescription(), o.getStoreName(),
                                o.getEmployeeName(), o.getTotalPrice(), o.getRepresentativeItemName(), o.getItemCount(), o.getDeliveryDueDate())).toList()),
                links.listWithDetails(ctx.role(), AgentRoute.ADMIN_ORDERS, AgentRoute.ADMIN_ORDER_DETAIL, page.getContent(),
                        OrderAdminResponse::getOrderRequestId, o -> "#" + o.getOrderRequestId()));
    }

    /** 상세 Service는 직원 기안과 본사 입고 요청도 돌려준다. 목록에 나오지 않는 것은 여기서도 보이지 않게 한다 */
    private ToolResult detail(ToolContext ctx, Long orderId) {
        OrderAdminDetailResponse o = orderAdmService.getOrderDetail(orderId);
        if (o.isAiSuggestedOrder() || o.getStatus() == OrderStatus.REQUESTED) {
            throw new InoutException(ErrorCode.ORDER_NOT_FOUND);
        }
        return ToolResult.of(OrderView.from(o), links.detail(ctx.role(), AgentRoute.ADMIN_ORDER_DETAIL, orderId, "#" + orderId).stream().toList());
    }
}
