package com.jstudy.inout.ai.agent.tool.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.agent.tool.common.DeliveryView;
import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.service.DeliveryViewService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
public class GetStoreDeliveriesTool extends ReadTool {

    private final DeliveryViewService deliveryViewService;
    private final NavLinkFactory links;

    record Row(Long orderId, String status, String firstItem, Integer itemCount, String carrier, String trackingNumber,
               LocalDateTime shippedAt, LocalDateTime deliveredAt, LocalDateTime receivedAt, boolean needsReceiptCheck,
               LocalDate deliveryDueDate, LocalDate expectedDate) {
    }

    record Deliveries(long totalCount, List<Row> deliveries) {
    }

    public GetStoreDeliveriesTool(DeliveryViewService deliveryViewService, NavLinkFactory links) {
        super("getStoreDeliveries", "배송 현황 조회", Set.of(AgentRole.OWNER, AgentRole.EMPLOYEE),
                ToolSchema.object(
                        "status", ToolSchema.oneOf("이 상태만", names(DeliveryStatus.values())),
                        "orderId", ToolSchema.id("발주 번호. 하나를 자세히 볼 때")),
                "우리 매장으로 오는 배송을 최근 것부터 조회한다. orderId(발주 번호)를 주면 그 배송 하나를 자세히 본다. 물건이 언제 오는지, 도착했는지 물을 때 쓴다. "
                        + "status: READY=배송 준비, SHIPPING=배송 중, COMPLETED=배송 완료. needsReceiptCheck=true는 매장이 아직 수령 확인을 하지 않았다는 뜻이다. "
                        + "deliveryDueDate는 매장이 요청한 날짜이고, expectedDate가 본사가 적은 도착 예정일이다 (비어 있으면 예정일을 모른다고 답한다). 본사 승인 전 발주는 배송이 없다.");
        this.deliveryViewService = deliveryViewService;
        this.links = links;
    }

    /** 다른 매장의 배송이면 Service가 CROSS_STORE_FORBIDDEN으로 막는다 */
    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        AgentRoute detailRoute = AgentRoute.forRole(ctx.role(), AgentRoute.OWNER_DELIVERY_DETAIL, AgentRoute.EMP_DELIVERY_DETAIL);
        if (args.has("orderId")) {
            Long orderId = args.path("orderId").asLong();
            return ToolResult.of(DeliveryView.from(deliveryViewService.getStoreDeliveryDetail(ctx.storeId(), orderId)),
                    links.detail(ctx.role(), detailRoute, orderId, "#" + orderId).stream().toList());
        }
        Page<DeliveryDto.ListItem> page = deliveryViewService.getStoreDeliveryList(ctx.storeId(), oneOf(args, "status", DeliveryStatus.class),
                PageRequest.of(0, ROWS, Sort.by(Sort.Direction.DESC, "createdAt")));
        return ToolResult.of(new Deliveries(page.getTotalElements(), page.getContent().stream()
                        .map(d -> new Row(d.getOrderId(), d.getStatus().getDescription(), d.getFirstItemName(), d.getItemCount(), d.getCarrier(),
                                d.getTrackingNumber(), d.getShippedAt(), d.getDeliveredAt(), d.getReceivedAt(), d.isReceiptPending(),
                                d.getDeliveryDueDate(), d.getExpectedDate())).toList()),
                links.listWithDetails(ctx.role(), AgentRoute.forRole(ctx.role(), AgentRoute.OWNER_DELIVERIES, AgentRoute.EMP_DELIVERIES), detailRoute,
                        page.getContent(), DeliveryDto.ListItem::getOrderId, d -> "#" + d.getOrderId()));
    }
}
