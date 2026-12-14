package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.payment.dto.AdminDepositDto;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.service.AdminDepositService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

@Component
public class GetDepositOverviewTool extends ReadTool {

    private final AdminDepositService adminDepositService;
    private final StoreNameFinder stores;
    private final NavLinkFactory links;

    record Row(LocalDateTime at, String storeName, String type, long amountWon, long storeBalanceAfterWon, String description) {
    }

    /** 합계 세 개는 매장을 골라도 모든 매장의 값이다. 한 매장의 값으로 읽지 않게 이름에 적는다 */
    record Overview(long allStoresBalanceWon, long allStoresChargedThisMonthWon, long allStoresUsedThisMonthWon, long totalCount,
                    List<Row> transactions) {
    }

    public GetDepositOverviewTool(AdminDepositService adminDepositService, StoreNameFinder stores, NavLinkFactory links) {
        super("getDepositOverview", "예치금 현황 조회", Set.of(AgentRole.ADMIN),
                ToolSchema.object(
                        "storeName", ToolSchema.text("이 매장의 거래만. 매장 이름", 50),
                        "type", ToolSchema.oneOf("이 종류만", names(TransactionType.values())),
                        "keyword", ToolSchema.text("매장 이름이나 거래한 사람 이름에 들어 있는 글자", 50)),
                "모든 매장의 예치금 합계와 거래를 최근 것부터 조회한다. allStores로 시작하는 값은 storeName을 주어도 모든 매장의 합계다. "
                        + "한 매장의 지금 잔액은 그 매장의 가장 최근 거래의 storeBalanceAfterWon이다. "
                        + "type: CHARGE=충전, PAYMENT=발주 결제, REFUND=환불, CARD_CANCEL=카드 충전 취소, CARD_CANCEL_REVERT=카드 취소 실패로 되돌림.");
        this.adminDepositService = adminDepositService;
        this.stores = stores;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        AdminDepositDto.ListResponse d = adminDepositService.getAdminDepositHistory(stores.find(text(args, "storeName")), text(args, "type"), text(args, "keyword"),
                PageRequest.of(0, ROWS));
        AdminDepositDto.Summary s = d.getSummary();
        return ToolResult.of(new Overview(s.getTotalBalance(), s.getMonthlyCharge(), s.getMonthlyUsage(), d.getHistories().getTotalElements(),
                        d.getHistories().getContent().stream().map(h -> new Row(h.getCreatedAt(), h.getStoreName(),
                                TransactionType.valueOf(h.getType()).getDescription(), h.getAmount(), h.getBalanceAfter(), h.getDescription())).toList()),
                links.list(ctx.role(), AgentRoute.ADMIN_DEPOSIT_HISTORY).stream().toList());
    }
}
