package com.jstudy.inout.ai.agent.tool.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.DraftTool;
import com.jstudy.inout.ai.agent.tool.DraftType;
import com.jstudy.inout.ai.agent.tool.SlowDraftRunner;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.ai.service.AiCsService;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.inquiry.dto.InquiryDetailResponse;
import com.jstudy.inout.inquiry.service.InquiryService;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * 문의 답변 초안. 저장된 초안이 있으면 그것을 주고, 없을 때만 새로 만든다.
 * 초안의 말투가 본사 담당자용이라 점주에게는 열지 않는다.
 */
@Component
public class DraftInquiryReplyTool extends DraftTool {

    private final InquiryService inquiryService;
    private final AiCsService aiCsService;
    private final SlowDraftRunner slowDrafts;
    private final NavLinkFactory links;
    private final TransactionTemplate readOnly;

    record Result(Long inquiryId, boolean alreadySaved, boolean alreadyAnswered, String category, String draftAnswer) {
    }

    public DraftInquiryReplyTool(InquiryService inquiryService, AiCsService aiCsService, SlowDraftRunner slowDrafts,
                                 NavLinkFactory links, PlatformTransactionManager transactionManager) {
        super("draftInquiryReply", "문의 답변 초안 작성", Set.of(AgentRole.ADMIN),
                ToolSchema.required(ToolSchema.object("inquiryId", ToolSchema.id("문의 번호. 모르면 getInquiries로 찾는다")), "inquiryId"),
                "본사로 온 문의 하나의 답변 초안을 만들어 문의에 저장한다. 이미 저장된 초안이 있으면 새로 만들지 않고 그것을 준다 (alreadySaved=true). "
                        + "답변을 등록하지는 않는다. 초안에 [확인 후 입력: …] 같은 빈칸이 있으면 담당자가 채워야 한다고 알린다. "
                        + "alreadyAnswered=true면 이미 답변이 등록된 문의라고 알린다.");
        this.inquiryService = inquiryService;
        this.aiCsService = aiCsService;
        this.slowDrafts = slowDrafts;
        this.links = links;
        // 문의 상세를 부르면 '읽음'이 된다. 담당자가 읽은 것이 아니므로 읽기 전용 트랜잭션에서 불러 저장되지 않게 한다
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    /** 트랜잭션을 열지 않는다. 초안을 만드는 동안 AI를 기다리고, 초안은 AiCsService가 따로 저장한다 */
    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        Long id = args.path("inquiryId").asLong();
        InquiryDetailResponse inquiry = detail(ctx, id);
        if (!inquiry.isCanAnswer()) {
            throw new InoutException(ErrorCode.FORBIDDEN, "본사가 답하는 문의가 아닙니다.");
        }
        boolean saved = StringUtils.hasText(inquiry.getAiDraftAnswer());
        if (!saved) {
            if (slowDrafts.run("문의 #" + id, () -> create(ctx, id)).isEmpty()) {
                return ToolResult.of(Map.of("inquiryId", id, "stillWorking", true,
                                "message", "초안을 아직 만들고 있다. 잠시 뒤 문의 상세 화면에서 볼 수 있다고 알린다."),
                        links.detail(ctx.role(), AgentRoute.ADMIN_INQUIRY_DETAIL, id, "#" + id).stream().toList());
            }
            inquiry = detail(ctx, id);
        }
        NavLink review = links.draft(ctx.role(), AgentRoute.ADMIN_INQUIRY_DETAIL, id, "초안 확인하고 답변하기", null).orElseThrow();
        return drafted(DraftType.INQUIRY_REPLY,
                new Result(id, saved, inquiry.isAnswered(), inquiry.getAiCategory(), inquiry.getAiDraftAnswer()),
                "문의 #" + id + " 답변 초안\n" + inquiry.getAiDraftAnswer(), review);
    }

    private boolean create(ToolContext ctx, Long id) {
        try {
            aiCsService.processSingleInquiry(id, ctx.userId(), true, null);
        } catch (InoutException e) {
            if (e.getCode() != ErrorCode.AI_DRAFT_ALREADY_EXISTS) {
                throw e;
            }
            // 그사이 10분마다 도는 스케줄러가 만들었다. 저장된 것을 읽으면 된다
        }
        return true;
    }

    private InquiryDetailResponse detail(ToolContext ctx, Long id) {
        return readOnly.execute(t -> inquiryService.getInquiryDetail(id, ctx.userId(), true));
    }
}
