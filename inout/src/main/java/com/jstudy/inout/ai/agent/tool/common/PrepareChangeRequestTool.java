package com.jstudy.inout.ai.agent.tool.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.DraftTool;
import com.jstudy.inout.ai.agent.tool.DraftType;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.dto.DeliveryDetailDto;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.service.DeliveryViewService;
import com.jstudy.inout.request.dto.OwnerResolveDtos.TargetOption;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import com.jstudy.inout.request.service.OwnerResolveService;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 수정 요청 작성 창을 채운다. 저장하지 않는다. 본사는 요청을 받는 쪽이라 쓰지 않는다.
 * 대상은 작성 창에서 고를 수 있는 것 중에서만 받는다 (우리 매장 재고, 내가 올린 발주·연차).
 */
@Component
public class PrepareChangeRequestTool extends DraftTool {

    /** 예치금 충전 요청은 이 창이 아니라 예치금 화면에서 한다 */
    private static final List<String> CATEGORIES = Arrays.stream(ChangeRequestCategory.values())
            .filter(c -> c != ChangeRequestCategory.DEPOSIT_CHARGE).map(Enum::name).toList();

    private final OwnerResolveService ownerResolveService;
    private final DeliveryViewService deliveryViewService;
    private final NavLinkFactory links;

    /** @param leftForUser 사용자가 화면에서 직접 적거나 골라야 하는 것 */
    record Result(boolean saved, String sendTo, String category, String target, String title, String leftForUser) {
    }

    private record Target(ChangeRequestRefType type, Long id, String label) {
    }

    public PrepareChangeRequestTool(OwnerResolveService ownerResolveService, DeliveryViewService deliveryViewService, NavLinkFactory links) {
        super("prepareChangeRequest", "수정 요청 작성", Set.of(AgentRole.EMPLOYEE, AgentRole.OWNER),
                ToolSchema.required(ToolSchema.object(
                        "category", ToolSchema.oneOf("본사에 보내는 것: DELIVERY_ISSUE=배송 이상(덜 옴·파손·오배송), ITEM_INFO=본사 상품 정보 오류. "
                                + "점주에게 보내는 것(직원만): STOCK_CORRECTION=매장 재고 수량 정정, ORDER_CHANGE=발주 수정·취소, LEAVE_CHANGE=연차 변경·취소, "
                                + "PROFILE_CHANGE=내 정보 수정, OTHER=기타", CATEGORIES),
                        "targetId", ToolSchema.id("대상 번호. DELIVERY_ISSUE·ORDER_CHANGE는 발주 번호, STOCK_CORRECTION은 storeStockId, LEAVE_CHANGE는 연차 번호. 모르면 비운다"),
                        "issueType", ToolSchema.oneOf("DELIVERY_ISSUE일 때만. SHORTAGE=덜 옴, DAMAGED=파손, WRONG_ITEM=다른 상품, OTHER=기타", names(DeliveryIssueType.values())),
                        "title", ToolSchema.text("제목. 무엇이 어떻게 잘못됐는지 한 줄", 100),
                        "content", ToolSchema.text("내용. 사용자가 말한 것과 조회한 사실만 쓴다", 1_000)), "category", "title", "content"),
                "수정 요청(배송 이상 신고 포함)을 채워 준다. 저장하거나 보내지 않으며, 사용자가 화면에서 확인하고 보내야 한다. "
                        + "대상 번호를 모르면 먼저 조회한다. 예치금 충전 요청은 여기서 할 수 없다. 예치금을 조회해 예치금 화면 버튼이 붙게 하고 거기서 요청하라고 안내한다. leftForUser가 있으면 화면에서 직접 해야 한다고 알린다.");
        this.ownerResolveService = ownerResolveService;
        this.deliveryViewService = deliveryViewService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        ChangeRequestCategory category = oneOf(args, "category", ChangeRequestCategory.class);
        if (ctx.role() == AgentRole.OWNER && category.getHandler() == ChangeRequestCategory.Handler.OWNER) {
            throw invalid("점주는 본사에 보내는 요청(배송 이상, 상품 정보 오류)만 남길 수 있습니다. 매장 일은 해당 화면에서 직접 처리합니다.");
        }
        boolean delivery = category == ChangeRequestCategory.DELIVERY_ISSUE;
        DeliveryIssueType issue = delivery ? oneOf(args, "issueType", DeliveryIssueType.class) : null;
        Long targetId = args.has("targetId") ? args.path("targetId").asLong() : null;

        Target target = null;
        if (targetId != null && delivery) {
            DeliveryDetailDto d = deliveryViewService.getStoreDeliveryDetail(ctx.storeId(), targetId);
            if (d.getStatus() == DeliveryStatus.READY) {
                throw invalid("아직 출발하지 않은 배송은 신고할 수 없습니다.");
            }
            if (d.isReceiptPending() && d.getReceivedAt() == null && (issue == null || issue.changesStock())) {
                return receiptFirst(ctx, targetId);
            }
            target = new Target(ChangeRequestRefType.ORDER, targetId, "발주 #" + targetId);
        } else if (targetId != null && category.targetType() != ChangeRequestRefType.NONE) {
            target = ownerResolveService.getTargets(ctx.userId(), category).stream().filter(t -> t.id().equals(targetId)).findFirst()
                    .map(t -> new Target(category.targetType(), t.id(), t.name()))
                    .orElseThrow(() -> new InoutException(ErrorCode.INVALID_REQUEST_TARGET,
                            "고칠 수 있는 대상이 아닙니다. 매장 재고는 우리 매장 것, 발주는 내가 올려 본사가 처리하기 전인 것, 연차는 내 것만 됩니다."));
        }

        String title = requiredText(args, "title");
        String content = requiredText(args, "content");
        String sendTo = category.getHandler() == ChangeRequestCategory.Handler.HQ ? "본사" : "우리 매장 점주";
        String kind = category.getLabel() + (issue == null ? "" : " · " + issue.getLabel());
        Map<String, Object> state = prefill("category", category.name(), "issueType", issue == null ? null : issue.name(),
                "refType", target == null ? null : target.type().name(), "refId", target == null ? null : target.id(),
                "refLabel", target == null ? null : target.label(), "title", title, "content", delivery ? null : content);
        return drafted(DraftType.CHANGE_REQUEST,
                new Result(false, sendTo, kind, target == null ? null : target.label(), title, leftForUser(category, target)),
                (sendTo.equals("본사") ? "본사에" : "점주에게") + " 보낼 요청 · " + kind + (target == null ? "" : " · " + target.label()) + "\n" + title,
                links.draft(ctx.role(), AgentRoute.forRole(ctx.role(), AgentRoute.EMP_REQUESTS, AgentRoute.OWNER_REQUESTS), null,
                        "요청 내용 확인하고 보내기", state).orElseThrow());
    }

    /** 받기 전의 수량 부족·파손·오배송은 수령 확인 화면에서 함께 신고한다. 여기서 보내면 서버가 거절한다 */
    private ToolResult receiptFirst(ToolContext ctx, Long orderId) {
        AgentRoute route = AgentRoute.forRole(ctx.role(), AgentRoute.EMP_RECEIPT_DETAIL, AgentRoute.OWNER_RECEIPT_DETAIL);
        return ToolResult.of(Map.of("saved", false, "orderId", orderId, "message",
                        "아직 수령 확인하지 않은 배송이라 신고서를 채우지 않았다. 수령 확인 화면에서 받은 수량을 적으면서 함께 신고해야 한다고 안내한다."),
                links.detail(ctx.role(), route, orderId, "#" + orderId).stream().toList());
    }

    /** 배송 이상 신고 창은 세부 종류에 맞춘 안내를 내용 칸에 넣는다. 그 칸과 품목별 수량은 사용자가 적는다 */
    private static String leftForUser(ChangeRequestCategory category, Target target) {
        if (category == ChangeRequestCategory.DELIVERY_ISSUE) {
            return (target == null ? "발주 고르기, " : "") + "문제 있는 품목과 수량, 내용, 사진";
        }
        return target == null && category.targetType() != ChangeRequestRefType.NONE ? "대상 고르기" : null;
    }
}
