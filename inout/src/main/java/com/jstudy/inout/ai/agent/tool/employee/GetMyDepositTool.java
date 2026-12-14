package com.jstudy.inout.ai.agent.tool.employee;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.payment.dto.DepositEmpDto;
import com.jstudy.inout.payment.service.DepositEmpService;
import com.jstudy.inout.request.dto.StoreRequestView;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

@Component
public class GetMyDepositTool extends ReadTool {

    private final DepositEmpService depositEmpService;
    private final ChangeRequestService changeRequestService;
    private final NavLinkFactory links;

    record Transaction(LocalDateTime at, String type, Long amountWon, String description, String requestedBy) {
    }

    record ChargeRequest(Long requestId, LocalDateTime createdAt, String requestedBy, boolean mine, Long amountWon, String status) {
    }

    record Deposit(Long storeBalanceWon, List<Transaction> recentTransactions, List<ChargeRequest> chargeRequestsToOwner) {
    }

    public GetMyDepositTool(DepositEmpService depositEmpService, ChangeRequestService changeRequestService, NavLinkFactory links) {
        super("getMyDeposit", "매장 예치금 조회", Set.of(AgentRole.EMPLOYEE), Map.of(),
                "우리 매장의 예치금 잔액과 최근 거래, 직원이 점주에게 보낸 충전 요청을 조회한다. 예치금은 매장이 함께 쓰는 돈이다.");
        this.depositEmpService = depositEmpService;
        this.changeRequestService = changeRequestService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        DepositEmpDto.HistoryResponse deposit = depositEmpService.getMyDepositHistory(ctx.userId(), PageRequest.of(0, ROWS));
        List<ChargeRequest> requests = changeRequestService.getStoreRequests(ctx.userId(), ActorRole.EMPLOYEE, StoreRequestView.DEPOSIT, null,
                        false, 0).getContent().stream()
                .map(r -> new ChargeRequest(r.getRequestId(), r.getCreatedAt(), r.getRequesterName(), r.isMine(), r.getAmount(), r.getStatusLabel()))
                .toList();
        return ToolResult.of(new Deposit(deposit.getCurrentBalance(), deposit.getHistories().getContent().stream()
                        .map(h -> new Transaction(h.getCreatedAt(), h.getType().getDescription(), h.getAmount(), h.getDescription(), h.getRequester()))
                        .toList(), requests),
                Stream.of(AgentRoute.EMP_DEPOSIT, AgentRoute.EMP_DEPOSIT_REQUESTS).flatMap(r -> links.list(ctx.role(), r).stream()).toList());
    }
}
