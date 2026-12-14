package com.jstudy.inout.ai.agent.tool.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.DraftTool;
import com.jstudy.inout.ai.agent.tool.DraftType;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 문의 글을 채운다. 저장하지 않는다 */
@Component
public class PrepareInquiryTool extends DraftTool {

    private final NavLinkFactory links;

    record Result(boolean saved, String sendTo, String title) {
    }

    public PrepareInquiryTool(NavLinkFactory links) {
        super("prepareInquiry", "문의 글 작성", Set.of(AgentRole.EMPLOYEE, AgentRole.OWNER),
                ToolSchema.required(ToolSchema.object(
                        "target", ToolSchema.oneOf("받는 곳. ADMIN=본사, OWNER=우리 매장 점주 (직원만 고를 수 있다). 비우면 ADMIN", names(InquiryTargetType.values())),
                        "title", ToolSchema.text("제목", 200),
                        "content", ToolSchema.text("본문. 사용자가 말한 것과 조회한 사실만 쓴다", 2_000)), "title", "content"),
                "1:1 문의 글을 채워 준다. 저장하거나 등록하지 않으며, 사용자가 화면에서 확인하고 등록해야 보내진다. "
                        + "발주나 배송에 관한 문의면 먼저 조회해 발주 번호와 지금 상태를 본문에 넣는다. 무엇을 물을지 모르면 부르지 말고 먼저 묻는다.");
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        InquiryTargetType target = args.has("target") ? oneOf(args, "target", InquiryTargetType.class) : InquiryTargetType.ADMIN;
        if (ctx.role() == AgentRole.OWNER && target == InquiryTargetType.OWNER) {
            throw invalid("점주는 본사에만 문의할 수 있습니다.");
        }
        String title = requiredText(args, "title");
        String sendTo = target == InquiryTargetType.ADMIN ? "본사" : "우리 매장 점주";
        return drafted(DraftType.INQUIRY, new Result(false, sendTo, title), (target == InquiryTargetType.ADMIN ? "본사에" : "점주에게") + " 보낼 문의\n" + title,
                links.draft(ctx.role(), AgentRoute.forRole(ctx.role(), AgentRoute.EMP_INQUIRY_NEW, AgentRoute.OWNER_INQUIRY_NEW), null,
                        "문의 글 확인하고 등록하기", prefill("targetType", target.name(), "title", title, "content", requiredText(args, "content")))
                        .orElseThrow());
    }
}
