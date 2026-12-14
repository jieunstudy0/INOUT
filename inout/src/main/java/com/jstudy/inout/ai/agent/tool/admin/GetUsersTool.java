package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.agent.tool.common.UserLabels;
import com.jstudy.inout.common.auth.dto.AdminUserDto;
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
public class GetUsersTool extends ReadTool {

    private final AuthService authService;
    private final UserManageService userManageService;
    private final StoreNameFinder stores;
    private final NavLinkFactory links;

    record Row(Long personId, String name, String storeName, String status, boolean locked, boolean hqAdmin) {
    }

    record People(long totalCount, List<Row> people) {
    }

    record Detail(Long personId, String name, String storeName, List<String> roles, String status, boolean locked, LocalDate hireDate,
                  Long dailyOrderLimitWon, Long usedTodayWon) {
    }

    public GetUsersTool(AuthService authService, UserManageService userManageService, StoreNameFinder stores, NavLinkFactory links) {
        super("getUsers", "사용자 조회", Set.of(AgentRole.ADMIN),
                ToolSchema.object(
                        "storeName", ToolSchema.text("이 매장 사람만. 매장 이름", 50),
                        "status", ToolSchema.oneOf("이 상태만", names(UserStatus.values())),
                        "keyword", ToolSchema.text("이름에 들어 있는 글자", 50),
                        "personId", ToolSchema.id("사용자 번호. 역할과 입사일까지 볼 때")),
                "본사와 매장의 모든 사용자를 조회한다. status: ACTIVE=재직, ON_LEAVE=휴직, RESIGNED=퇴사, PENDING=가입 승인 대기. locked=true는 로그인이 잠긴 계정이다. "
                        + "roles: ROLE_OWNER=점주, ROLE_EMPLOYEE=직원, ROLE_ADMIN=본사. 연락처·이메일·생일은 여기서 볼 수 없으니 사용자 화면에서 보도록 안내한다.");
        this.authService = authService;
        this.userManageService = userManageService;
        this.stores = stores;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        if (args.has("personId")) {
            UserDetailDto.Detail u = userManageService.getDetailForAdmin(args.path("personId").asLong());
            return ToolResult.of(new Detail(u.getId(), u.getName(), u.getStoreName(), u.getRoles(), UserLabels.of(u.getStatus()), u.isLocked(),
                            u.getHireDate(), u.getDailyDepositLimit(), u.getTodayUsedDeposit()),
                    links.detail(ctx.role(), AgentRoute.ADMIN_USER_DETAIL, u.getId(), u.getName()).stream().toList());
        }
        Page<AdminUserDto.UserListItem> page = authService.getAdminUserList(stores.find(text(args, "storeName")), text(args, "status"),
                text(args, "keyword"), PageRequest.of(0, ROWS, Sort.by("name"))).getUsers();
        return ToolResult.of(new People(page.getTotalElements(), page.getContent().stream().map(u -> new Row(u.getId(), u.getName(), u.getStoreName(),
                        UserLabels.of(u.getStatus()), u.isLocked(), u.isAdmin())).toList()),
                links.listWithDetails(ctx.role(), AgentRoute.ADMIN_USERS, AgentRoute.ADMIN_USER_DETAIL, page.getContent(),
                        AdminUserDto.UserListItem::getId, AdminUserDto.UserListItem::getName));
    }
}
