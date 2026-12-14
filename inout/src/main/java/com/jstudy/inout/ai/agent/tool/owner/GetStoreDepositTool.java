package com.jstudy.inout.ai.agent.tool.owner;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.payment.dto.DepositEmpDto;
import com.jstudy.inout.payment.entity.ChargeStatus;
import com.jstudy.inout.payment.service.ChargeService;
import com.jstudy.inout.payment.service.DepositEmpService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

@Component
public class GetStoreDepositTool extends ReadTool {

    private final DepositEmpService depositEmpService;
    private final ChargeService chargeService;
    private final NavLinkFactory links;

    record Transaction(LocalDateTime at, String type, Long amountWon, String description, String requestedBy) {
    }

    /** @param userContent 본사가 적은 반려·조정 사유 */
    record Charge(LocalDateTime requestedAt, Long amountWon, Long approvedAmountWon, String status, String userContent) {
    }

    record Deposit(Long balanceWon, long transactionTotalCount, List<Transaction> recentTransactions, List<Charge> myChargeRequestsToHq) {
    }

    public GetStoreDepositTool(DepositEmpService depositEmpService, ChargeService chargeService, NavLinkFactory links) {
        super("getStoreDeposit", "예치금 조회", Set.of(AgentRole.OWNER), Map.of(),
                "우리 매장의 예치금 잔액, 최근 거래, 내가 본사에 낸 충전 신청을 조회한다. recentTransactions는 최근 일부라 더해서 한 달 합계로 말하지 않는다. "
                        + "이번 달·지난달 발주 금액은 getOwnerDashboard로 본다. 직원이 보낸 충전 요청은 getChangeRequests(category=DEPOSIT_CHARGE)로 본다.");
        this.depositEmpService = depositEmpService;
        this.chargeService = chargeService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        DepositEmpDto.HistoryResponse d = depositEmpService.getStoreDepositHistory(ctx.storeId(), PageRequest.of(0, ROWS));
        List<Charge> charges = chargeService.getMyChargeRequests(ctx.userId()).stream()
                .map(c -> new Charge(c.getRequestDate(), c.getAmount(), c.getApprovedAmount(), label(c.getStatus()),
                        c.getRejectReason() != null ? c.getRejectReason() : c.getAdjustReason())).toList();
        return ToolResult.of(new Deposit(d.getCurrentBalance(), d.getHistories().getTotalElements(), d.getHistories().getContent().stream()
                        .map(h -> new Transaction(h.getCreatedAt(), h.getType().getDescription(), h.getAmount(), h.getDescription(), h.getRequester()))
                        .toList(), charges),
                links.list(ctx.role(), AgentRoute.OWNER_DEPOSIT).stream().toList());
    }

    private static String label(ChargeStatus status) {
        return switch (status) {
            case PENDING -> "본사 승인 대기";
            case APPROVED -> "승인";
            case REJECTED -> "반려";
        };
    }
}
