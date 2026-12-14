package com.jstudy.inout.ai.agent.tool.owner;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.ReadTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.agent.tool.common.InquiryView;
import com.jstudy.inout.inquiry.dto.InquiryListResponse;
import com.jstudy.inout.inquiry.service.InquiryService;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

@Component("ownerGetInquiriesTool")
public class GetInquiriesTool extends ReadTool {

    private static final String TO_ADMIN = "to-admin";

    private final InquiryService inquiryService;
    private final NavLinkFactory links;

    public GetInquiriesTool(InquiryService inquiryService, NavLinkFactory links) {
        super("getInquiries", "문의 조회", Set.of(AgentRole.OWNER),
                ToolSchema.object(
                        "box", ToolSchema.oneOf("from-staff=직원이 점주에게 보낸 문의, to-admin=우리 매장이 본사에 보낸 문의. 비우면 from-staff",
                                List.of("from-staff", TO_ADMIN)),
                        "keyword", ToolSchema.text("제목·내용에 들어 있는 글자", 50),
                        "inquiryId", ToolSchema.id("문의 번호. 내용과 답변을 볼 때")),
                "문의를 최근 것부터 조회한다. inquiryId를 주면 본문과 답변까지 본다. answered=false는 아직 답변이 없다는 뜻이다. "
                        + "내가 답할 문의는 from-staff, 본사 답변을 기다리는 문의는 to-admin이다.");
        this.inquiryService = inquiryService;
        this.links = links;
    }

    /** 다른 매장의 문의면 Service가 막는다 */
    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        if (args.has("inquiryId")) {
            Long id = args.path("inquiryId").asLong();
            return ToolResult.of(InquiryView.detail(inquiryService.getInquiryDetail(id, ctx.userId(), false, ctx.storeId())),
                    links.detail(ctx.role(), AgentRoute.OWNER_INQUIRY_DETAIL, id, "#" + id).stream().toList());
        }
        PageRequest latest = PageRequest.of(0, ROWS);
        Page<InquiryListResponse> page = TO_ADMIN.equals(text(args, "box"))
                ? inquiryService.getOwnerInquiriesToAdmin(ctx.storeId(), text(args, "keyword"), latest)
                : inquiryService.getOwnerInquiriesFromStaff(ctx.storeId(), text(args, "keyword"), latest);
        return ToolResult.of(InquiryView.rows(page), links.listWithDetails(ctx.role(), AgentRoute.OWNER_INQUIRIES, AgentRoute.OWNER_INQUIRY_DETAIL,
                page.getContent(), InquiryListResponse::getInquiryId, i -> "#" + i.getInquiryId()));
    }
}
