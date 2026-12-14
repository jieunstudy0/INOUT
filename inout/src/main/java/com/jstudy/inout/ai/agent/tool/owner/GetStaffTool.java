package com.jstudy.inout.ai.agent.tool.owner;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.agent.tool.common.UserLabels;
import com.jstudy.inout.common.auth.dto.OwnerUserDto;
import com.jstudy.inout.common.auth.dto.UserDetailDto;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.service.AuthService;
import com.jstudy.inout.common.auth.service.UserManageService;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
public class GetStaffTool extends ReadTool {

    private final AuthService authService;
    private final UserManageService userManageService;
    private final NavLinkFactory links;

    record Row(Long staffId, String name, String status, boolean locked, Long dailyOrderLimitWon, Long usedTodayWon) {
    }

    record Staff(long totalCount, List<Row> staff) {
    }

    record Detail(Long staffId, String name, String status, boolean locked, LocalDate hireDate, Long dailyOrderLimitWon, Long usedTodayWon) {
    }

    public GetStaffTool(AuthService authService, UserManageService userManageService, NavLinkFactory links) {
        super("getStaff", "직원 조회", Set.of(AgentRole.OWNER),
                ToolSchema.object(
                        "keyword", ToolSchema.text("이름에 들어 있는 글자", 50),
                        "status", ToolSchema.oneOf("이 상태만", names(UserStatus.ACTIVE, UserStatus.ON_LEAVE, UserStatus.RESIGNED)),
                        "staffId", ToolSchema.id("직원 번호. 입사일까지 볼 때")),
                "우리 매장 사람들(점주 포함)을 조회한다. status: ACTIVE=재직, ON_LEAVE=휴직, RESIGNED=퇴사. locked=true는 로그인이 잠긴 계정이다. "
                        + "dailyOrderLimitWon은 하루에 쓸 수 있는 예치금 한도이고 null이면 한도가 없다. 연락처·이메일·생일은 여기서 볼 수 없으니 직원 화면에서 보도록 안내한다.");
        this.authService = authService;
        this.userManageService = userManageService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        if (args.has("staffId")) {
            UserDetailDto.Detail u = userManageService.getDetailForOwner(ctx.userId(), args.path("staffId").asLong());
            return ToolResult.of(new Detail(u.getId(), u.getName(), UserLabels.of(u.getStatus()), u.isLocked(), u.getHireDate(),
                            u.getDailyDepositLimit(), u.getTodayUsedDeposit()),
                    links.detail(ctx.role(), AgentRoute.OWNER_USER_DETAIL, u.getId(), u.getName()).stream().toList());
        }
        Page<OwnerUserDto.UserListItem> page = authService.getOwnerUserList(ctx.userId(), text(args, "status"), text(args, "keyword"),
                PageRequest.of(0, ROWS, Sort.by("name"))).getUsers();
        return ToolResult.of(new Staff(page.getTotalElements(), page.getContent().stream().map(u -> new Row(u.getId(), u.getName(),
                        UserLabels.of(u.getStatus()), u.isLocked(), u.getDailyDepositLimit(), u.getTodayUsedDeposit())).toList()),
                links.listWithDetails(ctx.role(), AgentRoute.OWNER_USERS, AgentRoute.OWNER_USER_DETAIL, page.getContent(),
                        OwnerUserDto.UserListItem::getId, OwnerUserDto.UserListItem::getName));
    }
}
