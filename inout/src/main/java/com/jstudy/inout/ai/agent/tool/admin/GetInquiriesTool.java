package com.jstudy.inout.ai.agent.tool.admin;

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
import org.springframework.transaction.annotation.Transactional;

@Component("adminGetInquiriesTool")
public class GetInquiriesTool extends ReadTool {

    private static final String EMPLOYEES = "employees";

    private final InquiryService inquiryService;
    private final NavLinkFactory links;

    public GetInquiriesTool(InquiryService inquiryService, NavLinkFactory links) {
        super("getInquiries", "문의 조회", Set.of(AgentRole.ADMIN),
                ToolSchema.object(
                        "from", ToolSchema.oneOf("owners=점주가 보낸 문의, employees=직원이 보낸 문의. 비우면 owners", List.of("owners", EMPLOYEES)),
                        "unansweredOnly", ToolSchema.flag("아직 답변하지 않은 것만. 점주와 직원의 문의가 함께 나온다"),
                        "keyword", ToolSchema.text("제목·내용·작성자에 들어 있는 글자", 50),
                        "inquiryId", ToolSchema.id("문의 번호. 내용과 답변을 볼 때")),
                "본사로 온 문의를 최근 것부터 조회한다. 답변이 안 달린 문의를 물으면 unansweredOnly=true로 부른다 (이때는 오래 기다린 것부터). inquiryId를 주면 본문과 답변까지 본다.");
        this.inquiryService = inquiryService;
        this.links = links;
    }

    /**
     * 본사가 문의 상세를 부르면 Service가 '읽음'으로 바꾼다. 사람이 화면에서 읽은 것이 아니므로 남기지 않는다:
     * 읽기 전용 트랜잭션 안에서 부르면 바뀐 값이 저장되지 않는다.
     */
    @Override
    @Transactional(readOnly = true)
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        if (args.has("inquiryId")) {
            Long id = args.path("inquiryId").asLong();
            return ToolResult.of(InquiryView.detail(inquiryService.getInquiryDetail(id, ctx.userId(), true)),
                    links.detail(ctx.role(), AgentRoute.ADMIN_INQUIRY_DETAIL, id, "#" + id).stream().toList());
        }
        String keyword = text(args, "keyword");
        PageRequest latest = PageRequest.of(0, ROWS);
        Page<InquiryListResponse> page;
        if (args.path("unansweredOnly").asBoolean()) {
            page = inquiryService.getWaitingInquiries(keyword, latest);
        } else if (EMPLOYEES.equals(text(args, "from"))) {
            page = inquiryService.getAdminInquiriesFromEmployees(keyword, latest);
        } else {
            page = inquiryService.getAdminInquiriesFromOwners(keyword, latest);
        }
        return ToolResult.of(InquiryView.rows(page), links.listWithDetails(ctx.role(), AgentRoute.ADMIN_INQUIRIES, AgentRoute.ADMIN_INQUIRY_DETAIL,
                page.getContent(), InquiryListResponse::getInquiryId, i -> "#" + i.getInquiryId()));
    }
}
