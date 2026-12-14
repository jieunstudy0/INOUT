package com.jstudy.inout.ai.agent.tool.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.request.dto.ChangeRequestDtos;
import com.jstudy.inout.request.dto.ChangeRequestDtos.Response;
import com.jstudy.inout.request.dto.InboxFilter;
import com.jstudy.inout.request.dto.StoreRequestView;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

@Component
public class GetChangeRequestsTool extends ReadTool {

    private final ChangeRequestService changeRequestService;
    private final NavLinkFactory links;

    /** @param userContent 요청한 사람이 적은 제목 */
    record Row(Long requestId, String category, String issueType, String status, String handledBy, String storeName, String requestedBy,
               boolean mine, Long amountWon, LocalDateTime createdAt, String userContent) {
    }

    record Requests(String box, long totalCount, List<Row> requests) {
    }

    record Log(String by, LocalDateTime at, String userContent) {
    }

    /** @param target 요청이 가리키는 발주·재고·연차의 이름 */
    record Detail(Row request, String target, String userContent, List<Log> history) {
    }

    public GetChangeRequestsTool(ChangeRequestService changeRequestService, NavLinkFactory links) {
        super("getChangeRequests", "수정 요청 조회", EnumSet.allOf(AgentRole.class),
                ToolSchema.object(
                        "box", ToolSchema.oneOf("store=우리 매장이 보낸 요청, inbox=내가 처리할 받은 요청", List.of("store", "inbox")),
                        "category", ToolSchema.oneOf("이 종류만 (inbox에서만. store에서는 DEPOSIT_CHARGE만 된다)", names(ChangeRequestCategory.values())),
                        "openOnly", ToolSchema.flag("아직 끝나지 않은 것만 (inbox에서만)"),
                        "mineOnly", ToolSchema.flag("내가 보낸 것만 (store에서만)"),
                        "requestId", ToolSchema.id("요청 번호. 하나를 자세히 볼 때")),
                "수정 요청을 최근 것부터 조회한다. 직원·점주가 보내는 요청으로 배송 이상 신고(수량 부족·파손·오배송), 재고 정정, 발주 수정, 연차 변경, 예치금 충전 요청 등이 있다. "
                        + "본사는 inbox만, 직원은 store만 볼 수 있어 box를 비워도 된다. 점주는 둘 다 볼 수 있고 비우면 inbox다. "
                        + "예치금 충전 요청은 category=DEPOSIT_CHARGE로 따로 조회해야 나온다. handledBy는 처리하는 쪽이다. "
                        + "category: DELIVERY_ISSUE=배송 이상, ITEM_INFO=상품 정보 오류, STOCK_CORRECTION=재고 정정, ORDER_CHANGE=발주 수정·취소, "
                        + "LEAVE_CHANGE=연차 변경·취소, PROFILE_CHANGE=내 정보 수정, DEPOSIT_CHARGE=예치금 충전, OTHER=기타.");
        this.changeRequestService = changeRequestService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        ActorRole actor = ActorRole.valueOf(ctx.role().name());
        if (args.has("requestId")) {
            return detail(ctx, actor, args.path("requestId").asLong());
        }
        ChangeRequestCategory category = oneOf(args, "category", ChangeRequestCategory.class);
        boolean deposit = category == ChangeRequestCategory.DEPOSIT_CHARGE;
        boolean sent = ctx.role() == AgentRole.EMPLOYEE || (ctx.role() == AgentRole.OWNER && "store".equals(text(args, "box")));
        Page<Response> page = sent
                ? changeRequestService.getStoreRequests(ctx.userId(), actor, deposit ? StoreRequestView.DEPOSIT : StoreRequestView.ALL, null,
                        args.path("mineOnly").asBoolean(), 0)
                : changeRequestService.getInbox(ctx.userId(), actor, new InboxFilter(args.path("openOnly").asBoolean(), category,
                        deposit ? null : ChangeRequestCategory.DEPOSIT_CHARGE, null, null, null), 0);

        AgentRoute list = deposit && ctx.role() != AgentRole.ADMIN
                ? AgentRoute.forRole(ctx.role(), AgentRoute.OWNER_DEPOSIT_REQUESTS, AgentRoute.EMP_DEPOSIT_REQUESTS)
                : AgentRoute.forRole(ctx.role(), AgentRoute.ADMIN_REQUESTS, AgentRoute.OWNER_REQUESTS, AgentRoute.EMP_REQUESTS);
        return ToolResult.of(new Requests(sent ? "store" : "inbox", page.getTotalElements(), page.getContent().stream().map(GetChangeRequestsTool::row).toList()),
                links.listWithDetails(ctx.role(), list, detailRoute(ctx), page.getContent(), Response::getRequestId, r -> "#" + r.getRequestId()));
    }

    /** 볼 수 없는 요청이면 Service가 막는다 */
    private ToolResult detail(ToolContext ctx, ActorRole actor, Long requestId) {
        ChangeRequestDtos.Detail d = changeRequestService.getDetail(ctx.userId(), actor, requestId);
        Response r = d.request();
        return ToolResult.of(new Detail(row(r), r.getRefLabel(), r.getContent(),
                        d.logs().stream().map(l -> new Log(l.actorName(), l.createdAt(), l.message())).toList()),
                links.detail(ctx.role(), detailRoute(ctx), requestId, "#" + requestId).stream().toList());
    }

    private static AgentRoute detailRoute(ToolContext ctx) {
        return AgentRoute.forRole(ctx.role(), AgentRoute.ADMIN_REQUEST_DETAIL, AgentRoute.OWNER_REQUEST_DETAIL, AgentRoute.EMP_REQUEST_DETAIL);
    }

    private static Row row(Response r) {
        return new Row(r.getRequestId(), r.getCategoryLabel(), r.getIssueTypeLabel(), r.getStatusLabel(),
                r.getHandler() == ChangeRequestCategory.Handler.HQ ? "본사" : "점주", r.getStoreName(), r.getRequesterName(), r.isMine(),
                r.getAmount(), r.getCreatedAt(), r.getTitle());
    }
}
