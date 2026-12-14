package com.jstudy.inout.ai.agent.tool.employee;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.DraftTool;
import com.jstudy.inout.ai.agent.tool.DraftType;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolSchema;
import com.jstudy.inout.leave.dto.LeaveDraftResponse;
import com.jstudy.inout.leave.service.LeaveDraftService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 임시저장한 연차 신청서를 연다. 새로 만들거나 바꾸지 않는다. 버튼의 state에 autoOpen을 담으면 채팅 창이 그 화면으로 바로 옮긴다 */
@Component
public class OpenSavedLeaveFormTool extends DraftTool {

    private final LeaveDraftService leaveDraftService;
    private final NavLinkFactory links;

    record Result(boolean opened, String type, LocalDate startDate, LocalDate endDate, String warning) {
    }

    public OpenSavedLeaveFormTool(LeaveDraftService leaveDraftService, NavLinkFactory links) {
        super("openSavedLeaveForm", "저장한 연차 신청서 열기", Set.of(AgentRole.EMPLOYEE),
                ToolSchema.object("savedFormId", ToolSchema.id("열 신청서 번호. 사용자가 어느 것인지 말하지 않았으면 비운다")),
                "임시저장해 둔 내 연차 신청서 화면을 바로 연다. 저장한 신청서를 열어·보여·고쳐 달라고 할 때뿐 아니라 신청해 달라고 할 때도 부른다. "
                        + "신청은 열린 화면에서 사용자가 직접 한다. 하나뿐이면 번호 없이 불러도 된다. 여러 건이라는 error가 오면 날짜를 알려 주고 어느 것인지 묻는다.");
        this.leaveDraftService = leaveDraftService;
        this.links = links;
    }

    @Override
    public ToolResult execute(ToolContext ctx, JsonNode args) {
        LeaveDraftResponse form = args.has("savedFormId") ? leaveDraftService.getMyDraft(ctx.userId(), args.path("savedFormId").asLong())
                : onlyOne(leaveDraftService.getMyDrafts(ctx.userId()));
        String warning = form.startDate().isBefore(LocalDate.now()) ? "지난 날짜입니다." : null;
        return drafted(DraftType.LEAVE_REQUEST, new Result(true, form.type().getDescription(), form.startDate(), form.endDate(), warning),
                "임시저장한 신청서\n" + describe(form) + (form.reason() == null || form.reason().isBlank() ? "" : "\n사유: " + form.reason())
                        + (warning == null ? "" : "\n" + warning),
                links.draft(ctx.role(), AgentRoute.EMP_LEAVE_DRAFT, form.draftId(), "저장한 신청서 확인하고 신청하기",
                        Map.of("autoOpen", true)).orElseThrow());
    }

    private static LeaveDraftResponse onlyOne(List<LeaveDraftResponse> forms) {
        if (forms.isEmpty()) {
            throw invalid("임시저장한 연차 신청서가 없습니다.");
        }
        if (forms.size() > 1) {
            throw invalid("저장한 신청서가 여러 건입니다. " + forms.stream().map(f -> "savedFormId " + f.draftId() + ": " + describe(f))
                    .collect(Collectors.joining(", ")));
        }
        return forms.get(0);
    }

    private static String describe(LeaveDraftResponse form) {
        return form.type().getDescription() + " · " + PrepareLeaveRequestTool.period(form.startDate(), form.endDate());
    }
}
