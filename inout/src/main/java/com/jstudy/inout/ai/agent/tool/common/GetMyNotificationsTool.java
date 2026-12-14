package com.jstudy.inout.ai.agent.tool.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.notification.service.NotificationService;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class GetMyNotificationsTool extends ReadTool {

    private static final int LATEST = 50;

    private final NotificationService notificationService;
    private final NavLinkFactory links;

    /** @param userContent 알림 문구. 사람이 적은 사유가 섞여 있을 수 있다 */
    record Row(LocalDateTime at, boolean read, String title, String userContent) {
    }

    record Notifications(long unreadCount, List<Row> latest) {
    }

    public GetMyNotificationsTool(NotificationService notificationService, NavLinkFactory links) {
        super("getMyNotifications", "알림 조회", EnumSet.allOf(AgentRole.class),
                ToolSchema.object("unreadOnly", ToolSchema.flag("안 읽은 것만")),
                "나에게 온 알림을 최근 것부터 조회한다. unreadCount는 안 읽은 알림 전체 수다. 새 소식이나 놓친 일이 있는지 물을 때 쓴다. 조회해도 읽음으로 바뀌지 않는다.");
        this.notificationService = notificationService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        boolean unreadOnly = args.path("unreadOnly").asBoolean();
        List<Row> latest = notificationService.getMyNotifications(ctx.userId(), 0, LATEST).getContent().stream()
                .filter(n -> !unreadOnly || !n.isRead()).limit(ROWS)
                .map(n -> new Row(n.getCreatedAt(), n.isRead(), n.getTitle(), n.getMessage())).toList();
        AgentRoute route = AgentRoute.forRole(ctx.role(), AgentRoute.ADMIN_NOTIFICATIONS, AgentRoute.OWNER_NOTIFICATIONS, AgentRoute.EMP_NOTIFICATIONS);
        return ToolResult.of(new Notifications(notificationService.getUnreadCount(ctx.userId()), latest), links.list(ctx.role(), route).stream().toList());
    }
}
