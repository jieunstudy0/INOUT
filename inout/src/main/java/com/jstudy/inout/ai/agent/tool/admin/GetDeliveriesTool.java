package com.jstudy.inout.ai.agent.tool.admin;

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
public class GetDeliveriesTool extends ReadTool {

    private final DeliveryViewService deliveryViewService;
    private final NavLinkFactory links;

    record Row(Long orderId, String status, String storeName, String firstItem, Integer itemCount, String carrier, String trackingNumber,
               LocalDateTime shippedAt, LocalDateTime deliveredAt, LocalDateTime receivedAt, LocalDate deliveryDueDate, LocalDate expectedDate, Integer openIssueCount) {
    }

    record Deliveries(long totalCount, List<Row> deliveries) {
    }

    public GetDeliveriesTool(DeliveryViewService deliveryViewService, NavLinkFactory links) {
        super("getDeliveries", "배송 조회", Set.of(AgentRole.ADMIN),
                ToolSchema.object(
                        "status", ToolSchema.oneOf("이 상태만", names(DeliveryStatus.values())),
                        "keyword", ToolSchema.text("발주 번호나 운송장 번호. 매장 이름으로는 찾지 못한다", 50),
                        "orderId", ToolSchema.id("발주 번호. 품목까지 자세히 볼 때")),
                "본사가 매장들로 보내는 배송을 최근 것부터 조회한다. status: READY=배송 준비(아직 발송 안 함), SHIPPING=배송 중, COMPLETED=배송 완료. "
                        + "receivedAt이 null이면 매장이 아직 수령 확인을 하지 않은 것이다. openIssueCount는 처리하지 않은 배송 이상 신고 수다. "
                        + "deliveryDueDate는 매장이 요청한 날짜이고, expectedDate가 본사가 적은 도착 예정일이다.");
        this.deliveryViewService = deliveryViewService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        if (args.has("orderId")) {
            Long orderId = args.path("orderId").asLong();
            return ToolResult.of(DeliveryView.from(deliveryViewService.getDeliveryDetail(orderId)),
                    links.detail(ctx.role(), AgentRoute.ADMIN_DELIVERY_DETAIL, orderId, "#" + orderId).stream().toList());
        }
        Page<DeliveryDto.ListItem> page = deliveryViewService.getDeliveryList(oneOf(args, "status", DeliveryStatus.class), text(args, "keyword"),
                PageRequest.of(0, ROWS, Sort.by(Sort.Direction.DESC, "createdAt")));
        return ToolResult.of(new Deliveries(page.getTotalElements(), page.getContent().stream()
                        .map(d -> new Row(d.getOrderId(), d.getStatus().getDescription(), d.getToName(), d.getFirstItemName(), d.getItemCount(),
                                d.getCarrier(), d.getTrackingNumber(), d.getShippedAt(), d.getDeliveredAt(), d.getReceivedAt(), d.getDeliveryDueDate(), d.getExpectedDate(),
                                d.getOpenIssueCount())).toList()),
                links.listWithDetails(ctx.role(), AgentRoute.ADMIN_DELIVERIES, AgentRoute.ADMIN_DELIVERY_DETAIL, page.getContent(),
                        DeliveryDto.ListItem::getOrderId, d -> "#" + d.getOrderId()));
    }
}
