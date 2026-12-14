package com.jstudy.inout.ai.agent.tool.owner;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.DraftTool;
import com.jstudy.inout.ai.agent.tool.DraftType;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.order.service.OrderDraftService;
import com.jstudy.inout.order.service.OrderDraftService.Draft;
import com.jstudy.inout.order.service.OrderDraftService.Line;
import com.jstudy.inout.order.service.OrderDraftService.SavedLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class CreateOrderDraftTool extends DraftTool {

    private static final int SHOWN = 5;

    private final OrderDraftService orderDraftService;
    private final NavLinkFactory links;

    record Result(Long orderId, long totalWon, List<SavedLine> items, String warning) {
    }

    public CreateOrderDraftTool(OrderDraftService orderDraftService, NavLinkFactory links) {
        super("createOrderDraft", "발주 초안 작성", Set.of(AgentRole.OWNER),
                ToolSchema.required(ToolSchema.object(
                        "items", ToolSchema.list("발주할 품목", ToolSchema.required(ToolSchema.object(
                                "itemId", ToolSchema.id("상품 번호. getOrderableItems나 getStoreStocks에서 본 것"),
                                "quantity", ToolSchema.number("수량", 1, 99_999),
                                "reason", ToolSchema.text("이 품목과 수량을 고른 이유 한 줄", 200)), "itemId", "quantity"), 30),
                        "memo", ToolSchema.text("남겨 둘 메모. 화면에는 보이지 않는 기록이다", 200),
                        "deliveryDueDate", ToolSchema.text("배송 요청 기한 yyyy-MM-dd. 내일부터 90일 안. 사용자가 말했을 때만 넣는다", 10)), "items"),
                "본사에 보낼 발주의 초안을 저장한다. 결제되지 않고, 점주가 발주 상세 화면에서 수량을 고치거나 결제하거나 반려한다. "
                        + "사용자가 발주(주문) 초안을 만들어 달라고 했을 때만 부른다. 부를 때마다 새 초안이 생기므로 한 번만 부른다. "
                        + "상품 번호를 모르면 먼저 조회한다. 수량을 말하지 않았으면 안전재고와 지금 재고의 차이를 바탕으로 정하고, 어떻게 정했는지 답변에서 알린다. "
                        + "warning이 있으면 그 내용을 반드시 전한다.");
        this.orderDraftService = orderDraftService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        List<Line> lines = new ArrayList<>();
        args.path("items").forEach(i -> lines.add(new Line(i.path("itemId").asLong(), i.path("quantity").asInt(), text(i, "reason"))));
        Draft draft = orderDraftService.createAgentDraft(ctx.userId(), lines, text(args, "memo"), date(args, "deliveryDueDate"));
        String warning = warning(draft);
        return drafted(DraftType.ORDER_REQUEST, new Result(draft.orderId(), draft.totalPrice(), draft.lines(), warning),
                summary(draft) + (warning == null ? "" : "\n" + warning),
                links.draft(ctx.role(), AgentRoute.OWNER_ORDER_DETAIL, draft.orderId(), "발주 초안 확인하고 결제하기", null).orElseThrow());
    }

    private static String summary(Draft draft) {
        String items = draft.lines().stream().limit(SHOWN).map(l -> "%s %,d개".formatted(l.itemName(), l.quantity())).collect(Collectors.joining(", "));
        int more = draft.lines().size() - SHOWN;
        return "발주 초안 #%d · %d개 품목 · 합계 %,d원\n%s%s".formatted(draft.orderId(), draft.lines().size(), draft.totalPrice(), items,
                more > 0 ? " 외 " + more + "개" : "");
    }

    /** 결제할 때는 본사 재고를 다시 보지 않는다. 모자란 채로 결제하면 본사 승인에서 걸리므로 여기서 알린다 */
    private static String warning(Draft draft) {
        String shortages = draft.lines().stream().filter(SavedLine::shortage)
                .map(l -> "%s(초안 %,d개, 본사 재고 %,d개)".formatted(l.itemName(), l.quantity(), l.hqStock())).collect(Collectors.joining(", "));
        return shortages.isEmpty() ? null
                : "본사 재고가 모자란 품목이 있습니다: " + shortages + ". 이대로 결제하면 본사 승인 때 발주 전체가 반려될 수 있습니다.";
    }
}
