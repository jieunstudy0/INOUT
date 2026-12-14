package com.jstudy.inout.ai.agent.tool.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.delivery.dto.DeliveryDetailDto;
import com.jstudy.inout.delivery.dto.DeliveryTrackingDto;
import com.jstudy.inout.delivery.service.DeliveryTrackingService;
import com.jstudy.inout.delivery.service.DeliveryViewService;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 배송 하나가 지금 어디쯤인지. 운송장 조회는 매장 검사를 하지 않으므로, 번호를 AI에게서 받지 않고
 * 배송 상세(매장 검사를 통과한 것)에서 꺼내 쓴다.
 */
@Component
public class TrackDeliveryTool extends ReadTool {

    private final DeliveryViewService deliveryViewService;
    private final DeliveryTrackingService trackingService;
    private final NavLinkFactory links;

    /** 택배사 응답에는 시각이 없다 (Service가 지금 시각을 채운다). 틀린 시각을 말하지 않게 순서만 보낸다 */
    record Step(String location, String status, String description) {
    }

    /** @param carrierSteps 택배사가 알려 준 이동 순서. 확인하지 못했으면 null */
    record Tracking(Long orderId, String status, String carrier, String trackingNumber, LocalDateTime shippedAt, LocalDateTime deliveredAt,
                    boolean carrierStepsAvailable, List<Step> carrierSteps) {
    }

    public TrackDeliveryTool(DeliveryViewService deliveryViewService, DeliveryTrackingService trackingService, NavLinkFactory links) {
        super("trackDelivery", "배송 위치 조회", EnumSet.allOf(AgentRole.class),
                ToolSchema.required(ToolSchema.object("orderId", ToolSchema.id("발주 번호")), "orderId"),
                "발주 하나의 택배가 지금 어디쯤인지 택배사에 조회한다. carrierStepsAvailable=false면 택배사의 이동 경로를 확인하지 못한 것이니, "
                        + "위치를 짐작하지 말고 배송 상태와 발송한 때만 말한다.");
        this.deliveryViewService = deliveryViewService;
        this.trackingService = trackingService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        Long orderId = args.path("orderId").asLong();
        DeliveryDetailDto d = ctx.role() == AgentRole.ADMIN
                ? deliveryViewService.getDeliveryDetail(orderId) : deliveryViewService.getStoreDeliveryDetail(ctx.storeId(), orderId);
        List<Step> steps = StringUtils.hasText(d.getTrackingNumber()) ? carrierSteps(d) : null;
        AgentRoute route = AgentRoute.forRole(ctx.role(), AgentRoute.ADMIN_DELIVERY_DETAIL, AgentRoute.OWNER_DELIVERY_DETAIL, AgentRoute.EMP_DELIVERY_DETAIL);
        return ToolResult.of(new Tracking(orderId, d.getStatus().getDescription(), d.getCarrier(), d.getTrackingNumber(), d.getShippedAt(),
                d.getDeliveredAt(), steps != null, steps), links.detail(ctx.role(), route, orderId, "#" + orderId).stream().toList());
    }

    /** 택배사 조회가 안 되면 Service는 시연용 경로를 지어서 준다(mockFallback). 사실이 아니므로 AI에 보내지 않는다 */
    private List<Step> carrierSteps(DeliveryDetailDto d) {
        DeliveryTrackingDto.TrackingResponse found = trackingService.track(d.getCarrier(), d.getTrackingNumber());
        return found.isMockFallback() ? null
                : found.getEvents().stream().map(e -> new Step(e.getLocation(), e.getStatus(), e.getDescription())).toList();
    }
}
