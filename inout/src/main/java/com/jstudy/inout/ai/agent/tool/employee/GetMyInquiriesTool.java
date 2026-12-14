package com.jstudy.inout.ai.agent.tool.employee;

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
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import com.jstudy.inout.inquiry.service.InquiryService;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

@Component
public class GetMyInquiriesTool extends ReadTool {

    private final InquiryService inquiryService;
    private final NavLinkFactory links;

    public GetMyInquiriesTool(InquiryService inquiryService, NavLinkFactory links) {
        super("getMyInquiries", "내 문의 조회", Set.of(AgentRole.EMPLOYEE),
                ToolSchema.object(
                        "target", ToolSchema.oneOf("ADMIN=본사에 보낸 문의, OWNER=점주에게 보낸 문의. 비우면 본사", names(InquiryTargetType.values())),
                        "keyword", ToolSchema.text("제목·내용에 들어 있는 글자", 50),
                        "inquiryId", ToolSchema.id("문의 번호. 내용과 답변을 볼 때")),
                "내가 보낸 문의를 최근 것부터 조회한다. inquiryId를 주면 본문과 답변까지 본다. answered=true는 답변이 달렸다는 뜻이다. "
                        + "누구에게 보냈는지 모르면 ADMIN과 OWNER를 모두 조회한다.");
        this.inquiryService = inquiryService;
        this.links = links;
    }

    /** 남의 문의면 Service가 막는다 */
    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        if (args.has("inquiryId")) {
            Long id = args.path("inquiryId").asLong();
            return ToolResult.of(InquiryView.detail(inquiryService.getInquiryDetail(id, ctx.userId(), false)),
                    links.detail(ctx.role(), AgentRoute.EMP_INQUIRY_DETAIL, id, "#" + id).stream().toList());
        }
        InquiryTargetType target = args.has("target") ? oneOf(args, "target", InquiryTargetType.class) : InquiryTargetType.ADMIN;
        Page<InquiryListResponse> page = inquiryService.getEmpInquiriesByTarget(ctx.userId(), target, text(args, "keyword"), PageRequest.of(0, ROWS));
        return ToolResult.of(InquiryView.rows(page), links.listWithDetails(ctx.role(), AgentRoute.EMP_INQUIRIES, AgentRoute.EMP_INQUIRY_DETAIL,
                page.getContent(), InquiryListResponse::getInquiryId, i -> "#" + i.getInquiryId()));
    }
}
