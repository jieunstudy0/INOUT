package com.jstudy.inout.ai.agent.tool.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.stock.dto.count.StockCountSheetResponse;
import com.jstudy.inout.stock.entity.StockCountStatus;
import com.jstudy.inout.stock.service.StockCountService;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class GetStockCountSheetsTool extends ReadTool {

    private final StockCountService stockCountService;
    private final NavLinkFactory links;

    /** @param userContent 점주가 적은 반려 사유 */
    record Row(Long sheetId, String code, String status, boolean wholeStore, LocalDateTime createdAt, int itemCount, int countedCount,
               int mismatchCount, String submittedBy, LocalDateTime submittedAt, String userContent) {
    }

    record Line(String itemName, Integer quantityInSystem, Integer counted, Integer difference, Integer quantityAfterApproval) {
    }

    record Detail(Long sheetId, String code, String status, String submittedBy, LocalDateTime submittedAt, String userContent, List<Line> lines) {
    }

    public GetStockCountSheetsTool(StockCountService stockCountService, NavLinkFactory links) {
        super("getStockCountSheets", "재고 실사 조회", Set.of(AgentRole.OWNER, AgentRole.EMPLOYEE),
                ToolSchema.object(
                        "status", ToolSchema.oneOf("이 상태만", names(StockCountStatus.values())),
                        "sheetId", ToolSchema.id("실사표 번호. 품목별 차이를 볼 때")),
                "우리 매장의 재고 실사표를 최근 것부터 조회한다. sheetId를 주면 품목마다 전산 수량과 센 수량의 차이를 큰 것부터 본다. "
                        + "status: OPEN=직원이 세는 중, SUBMITTED=점주 확인을 기다림, APPLIED=승인해서 재고에 반영됨, SUPERSEDED=더 나중 실사로 대신함.");
        this.stockCountService = stockCountService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        List<NavLink> buttons = links.list(ctx.role(),
                AgentRoute.forRole(ctx.role(), AgentRoute.OWNER_STOCK_COUNTS, AgentRoute.EMP_STOCK_COUNTS)).stream().toList();
        if (args.has("sheetId")) {
            return ToolResult.of(detail(ctx, args.path("sheetId").asLong()), buttons);
        }
        return ToolResult.of(stockCountService.getRecentSheets(ctx.userId(), oneOf(args, "status", StockCountStatus.class)).stream()
                .map(s -> new Row(s.getSheetId(), s.getSheetCode(), label(s.getStatus()), s.isFullCount(), s.getCreatedAt(), s.getLineCount(),
                        s.getCountedCount(), s.getMismatchCount(), s.getSubmittedByName(), s.getSubmittedAt(), s.getRejectReason()))
                .toList(), buttons);
    }

    private Detail detail(ToolContext ctx, Long sheetId) {
        StockCountSheetResponse s = ctx.role() == AgentRole.OWNER
                ? stockCountService.getSheetForReview(ctx.userId(), sheetId) : stockCountService.getSheet(ctx.userId(), sheetId);
        List<Line> lines = s.getLines().stream()
                .sorted(Comparator.comparingInt(l -> l.getDiff() == null ? 0 : -Math.abs(l.getDiff())))
                .map(l -> new Line(l.getItemName(), l.getSystemQty(), l.getCountedQty(), l.getDiff(), l.getExpectedAfterApply())).toList();
        return new Detail(sheetId, s.getSheetCode(), label(s.getStatus()), s.getSubmittedByName(), s.getSubmittedAt(), s.getRejectReason(), lines);
    }

    private static String label(StockCountStatus status) {
        return switch (status) {
            case OPEN -> "세는 중";
            case SUBMITTED -> "점주 확인 대기";
            case APPLIED -> "재고 반영됨";
            case SUPERSEDED -> "나중 실사로 대신함";
        };
    }
}
