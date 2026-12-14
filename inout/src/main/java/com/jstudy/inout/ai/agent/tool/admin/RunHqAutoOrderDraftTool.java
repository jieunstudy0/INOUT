package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.DraftTool;
import com.jstudy.inout.ai.agent.tool.DraftType;
import com.jstudy.inout.ai.agent.tool.SlowDraftRunner;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.service.AiAutoOrderService;
import com.jstudy.inout.ai.service.AiAutoOrderService.DraftResult;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 본사 화면의 [AI 발주 제안]과 같은 일. 협력사마다 초안이 하나씩 생긴다 */
@Component
public class RunHqAutoOrderDraftTool extends DraftTool {

    private final AiAutoOrderService aiAutoOrderService;
    private final SlowDraftRunner slowDrafts;
    private final NavLinkFactory links;

    public RunHqAutoOrderDraftTool(AiAutoOrderService aiAutoOrderService, SlowDraftRunner slowDrafts, NavLinkFactory links) {
        super("runHqAutoOrderDraft", "본사 입고 초안 작성", Set.of(AgentRole.ADMIN), Map.of(),
                "본사 창고에 채워야 할 상품을 모두 분석해 협력사별 입고(구매) 초안을 저장한다. 승인하지는 않는다. "
                        + "사용자가 본사 자동 발주나 입고 초안을 만들어 달라고 분명히 말했을 때만, 한 번만 부른다. 상품을 골라서 만들 수는 없다. "
                        + "매장이 보낸 발주와는 다른 것이다. ruleBased=true면 AI 대신 정해진 계산식으로 만든 것이다.");
        this.aiAutoOrderService = aiAutoOrderService;
        this.slowDrafts = slowDrafts;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        Optional<DraftResult> result = slowDrafts.run("본사 자동 발주", aiAutoOrderService::createAutoOrderDraft);
        if (result.isEmpty()) {
            return withList(ctx, Map.of("stillWorking", true, "message", "초안을 아직 만들고 있다. 잠시 뒤 입고 목록에서 볼 수 있다고 알린다."));
        }
        int count = result.get().savedCount();
        if (count == 0) {
            return withList(ctx, Map.of("savedCount", 0, "message", "지금 채워야 할 상품이 없어 초안을 만들지 않았다."));
        }
        return drafted(DraftType.HQ_PURCHASE, result.get(),
                "협력사별 본사 입고 초안 " + count + "건" + (result.get().ruleBased() ? " (AI가 답하지 않아 계산식으로 작성)" : ""),
                links.draft(ctx.role(), AgentRoute.ADMIN_INBOUND, null, "입고 초안 확인하고 승인하기", null).orElseThrow());
    }

    private ToolResult withList(ToolContext ctx, Map<String, Object> data) {
        return ToolResult.of(data, links.list(ctx.role(), AgentRoute.ADMIN_INBOUND).stream().toList());
    }
}
