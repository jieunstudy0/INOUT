package com.jstudy.inout.ai.agent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jstudy.inout.ai.agent.client.GeminiAgentClient;
import com.jstudy.inout.ai.agent.client.GeminiReply;
import com.jstudy.inout.ai.agent.client.GeminiReply.FunctionCall;
import com.jstudy.inout.ai.agent.client.GeminiRequest;
import com.jstudy.inout.ai.agent.config.AgentProperties;
import com.jstudy.inout.ai.agent.conversation.ChatMessage;
import com.jstudy.inout.ai.agent.conversation.Conversation;
import com.jstudy.inout.ai.agent.conversation.ConversationStore;
import com.jstudy.inout.ai.agent.dto.AgentChatRequest;
import com.jstudy.inout.ai.agent.dto.AgentChatResponse;
import com.jstudy.inout.ai.agent.dto.AgentConversationResponse;
import com.jstudy.inout.ai.agent.dto.AgentStatusResponse;
import com.jstudy.inout.ai.agent.dto.AgentStep;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.AnswerLinks;
import com.jstudy.inout.ai.agent.link.ButtonKind;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.AgentTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolExecution;
import com.jstudy.inout.ai.agent.tool.ToolExecutor;
import com.jstudy.inout.ai.agent.tool.ToolRegistry;
import com.jstudy.inout.ai.agent.tool.ToolTier;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 질문 하나에 답한다. AI가 부르겠다는 도구를 실행해 결과를 돌려주기를, AI가 답을 낼 때까지 되풀이한다.
 *
 * 트랜잭션을 열지 않는다. AI를 기다리는 몇 초~몇십 초 동안 DB 연결을 붙잡지 않기 위해서다.
 * 조회와 저장은 도구가 부르는 기존 Service가 각자의 짧은 트랜잭션으로 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentService {

    static final String UNFINISHED = "요청을 끝까지 처리하지 못했어요. 아래 화면에서 확인해 주세요.";
    /** 초안은 이미 저장됐는데 그 뒤 AI가 답하지 못했을 때 */
    static final String DRAFT_ONLY = "초안은 만들었는데 설명을 마치지 못했어요. 아래에서 초안을 확인해 주세요.";
    /** 도구를 부르지 않고 초안을 만들었다고 되풀이해 말할 때 */
    static final String NOT_DRAFTED = "초안을 만들지 못했어요. 날짜나 상품, 수량처럼 필요한 내용을 넣어 다시 말씀해 주세요.";
    /** 초안을 만들었다는 말. 실제로 "연차 신청서를 채워 두었습니다"라고 답하면서 도구를 부르지 않은 적이 있다 */
    private static final Pattern DRAFT_CLAIM = Pattern.compile(
            "(채워|저장해|작성해|만들어|담아|준비해|써)\\s*(두었|뒀|놓았|놨|드렸)(?!던)|열었습니다|열어\\s*드렸|채웠|담았|만들었|작성했|작성되었|준비했|준비되었");
    private static final String DRAFT_REMINDER = """
            [시스템 확인] 이번 질문에서 초안 도구가 성공한 적이 없어 초안이 없다. 방금 답은 사용자에게 보이지 않았다.
            초안이 필요하면 지금 초안 도구를 부른다. 필요한 내용을 모르면 만들었다고 하지 말고 묻는다.
            앞 대화에서 만든 초안을 말한 것이면 다시 만들지 말고 앞에서 만든 초안이라고 밝혀 답한다.
            이 확인에 대해서는 말하지 않는다.""";
    private static final String ONLY_LINKS = "아래 화면에서 확인해 주세요.";
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private final AgentProperties properties;
    private final GeminiAgentClient gemini;
    private final AgentPromptFactory promptFactory;
    private final ToolRegistry registry;
    private final ToolExecutor toolExecutor;
    private final NavLinkFactory navLinks;
    private final ConversationStore conversations;
    private final AgentRateLimiter rateLimiter;
    private final EntityManagerFactory entityManagerFactory;

    public AgentStatusResponse status(CustomUserDetails principal) {
        ToolContext ctx = ToolContext.from(principal, null, null);
        return new AgentStatusResponse(properties.enabled() && gemini.isConfigured() && hasTools(ctx), ctx.role(),
                promptFactory.title(ctx.role()), ctx.storeName(), promptFactory.suggestions(ctx.role()));
    }

    public AgentConversationResponse conversation(CustomUserDetails principal, String conversationId) {
        return conversations.load(principal.getUser().getId(), conversationId)
                .map(c -> new AgentConversationResponse(c.id(), c.messages()))
                .orElseThrow(() -> new InoutException(ErrorCode.AI_CONVERSATION_NOT_FOUND));
    }

    public void deleteConversation(CustomUserDetails principal, String conversationId) {
        conversations.delete(principal.getUser().getId(), conversationId);
    }

    public AgentChatResponse chat(CustomUserDetails principal, AgentChatRequest request) {
        if (!properties.enabled()) {
            throw new InoutException(ErrorCode.AI_AGENT_DISABLED);
        }
        if (!gemini.isConfigured()) {
            throw new InoutException(ErrorCode.AI_NOT_CONFIGURED);
        }
        AgentChatRequest.Page page = request.page();
        ToolContext ctx = ToolContext.from(principal, page == null ? null : page.path(), page == null ? null : page.params());
        if (!hasTools(ctx)) {
            throw new InoutException(ErrorCode.AI_AGENT_DISABLED);
        }
        rateLimiter.count(ctx.userId());

        Object requestSession = TransactionSynchronizationManager.unbindResourceIfPossible(entityManagerFactory);
        try {
            return answer(ctx, request);
        } finally {
            if (requestSession != null) {
                TransactionSynchronizationManager.bindResource(entityManagerFactory, requestSession);
            }
        }
    }

    /** 조회할 도구가 하나도 없는 역할에는 열지 않는다. 실제로 도구 없이 물었더니 AI가 예치금 잔액을 지어냈다 */
    private boolean hasTools(ToolContext ctx) {
        return !registry.toolsFor(ctx.role()).isEmpty();
    }

    /*
     * 위에서 요청 세션을 떼어 두는 이유: open-in-view가 켜져 있으면 첫 도구가 빌린 DB 연결을 요청이 끝날 때까지 놓지 않는다.
     * 그러면 AI를 기다리는 동안에도 연결을 하나씩 차지해, 몇 명만 동시에 물어도 다른 화면까지 멈출 수 있다.
     */
    private AgentChatResponse answer(ToolContext ctx, AgentChatRequest request) {
        long deadline = System.nanoTime() + Duration.ofSeconds(properties.requestTimeoutSeconds()).toNanos();
        LocalDateTime askedAt = LocalDateTime.now(AgentPromptFactory.SEOUL);
        Conversation conversation = conversations.load(ctx.userId(), request.conversationId())
                .orElseGet(() -> new Conversation(UUID.randomUUID().toString(), List.of(), List.of()));

        List<JsonNode> contents = new ArrayList<>(conversation.contents());   // AI에 보낼 것
        List<JsonNode> history = new ArrayList<>(conversation.contents());    // 다음 질문을 위해 남길 것 (버튼 번호를 뺀다)
        addBoth(contents, history, text("user", request.message().strip()));

        List<NavLink> lastDrafts = lastDraftButtons(conversation);
        Turn turn = run(ctx, contents, history, deadline, !lastDrafts.isEmpty());

        AnswerLinks links = turn.links();
        if (links.isEmpty()) {
            links.add(lastDrafts.isEmpty() ? navLinks.list(ctx.role(), dashboard(ctx.role())).stream().toList() : lastDrafts);
        }
        List<NavLink> buttons = links.ordered(turn.answer());
        String shown = AnswerLinks.withoutTokens(turn.answer());
        if (shown.isEmpty()) {
            shown = ONLY_LINKS;
        }

        history.add(text("model", shown));
        List<ChatMessage> messages = new ArrayList<>(conversation.messages());
        messages.add(ChatMessage.user(request.message().strip(), askedAt));
        messages.add(ChatMessage.assistant(shown, buttons, links.drafts(), LocalDateTime.now(AgentPromptFactory.SEOUL)));
        conversations.save(ctx.userId(), new Conversation(conversation.id(), messages, history));
        return new AgentChatResponse(conversation.id(), shown, buttons, links.drafts(), turn.steps());
    }

    /** "그거 결제해줘"처럼 방금 만든 초안을 이어 말했을 때 다시 붙일 버튼 */
    private static List<NavLink> lastDraftButtons(Conversation conversation) {
        List<ChatMessage> messages = conversation.messages();
        return messages.isEmpty() || messages.get(messages.size() - 1).links() == null ? List.of()
                : messages.get(messages.size() - 1).links().stream().filter(l -> l.kind() == ButtonKind.PRIMARY).toList();
    }

    private record Turn(String answer, AnswerLinks links, List<AgentStep> steps) {
    }

    private Turn run(ToolContext ctx, List<JsonNode> contents, List<JsonNode> history, long deadline, boolean hasLastDraft) {
        String prompt = promptFactory.system(ctx);
        List<AgentTool> tools = registry.toolsFor(ctx.role());
        AnswerLinks links = new AnswerLinks();
        List<AgentStep> steps = new ArrayList<>();
        boolean drafted = false;
        boolean reminded = false;

        for (int step = 1; step <= properties.maxSteps(); step++) {
            GeminiReply reply;
            try {
                reply = gemini.generate(new GeminiRequest(prompt, List.copyOf(contents), tools, remaining(deadline)));
            } catch (InoutException e) {
                if (!drafted) {
                    throw e;
                }
                // 실패로 끝내면 사용자가 [다시 시도]를 눌러 같은 초안이 또 생긴다
                log.warn("[AI 에이전트] 초안을 만든 뒤 AI가 답하지 못했습니다. userId={} cause={}", ctx.userId(), e.getMessage());
                return new Turn(links.drafts().isEmpty() ? UNFINISHED : DRAFT_ONLY, links, steps);
            }
            List<FunctionCall> calls = reply.functionCalls();
            if (calls.isEmpty()) {
                if (drafted || !DRAFT_CLAIM.matcher(reply.text()).find()) {
                    return new Turn(reply.text(), links, steps);
                }
                if (reminded) {
                    return new Turn(hasLastDraft ? reply.text() : NOT_DRAFTED, links, steps);
                }
                // 없는 초안을 만들었다고 했다. 사용자에게 보이지 않고 한 번 더 시킨다. 다음 질문이 따라 하지 않게 대화에도 남기지 않는다
                log.warn("[AI 에이전트] 도구 없이 초안을 만들었다고 답해 다시 시킵니다. userId={}", ctx.userId());
                reminded = true;
                contents.add(text("model", reply.text()));
                contents.add(text("user", DRAFT_REMINDER));
                continue;
            }
            if (steps.size() + calls.size() > properties.maxToolCalls()) {
                // 실행하지 않은 도구 호출은 대화에도 남기지 않는다. 결과 없는 호출이 남으면 다음 질문을 Gemini가 거절한다
                log.warn("[AI 에이전트] 도구 호출 한도를 넘어 멈춥니다. userId={} 실행={} 요청={}", ctx.userId(), steps.size(), calls.size());
                return new Turn(UNFINISHED, links, steps);
            }
            addBoth(contents, history, reply.modelContent());   // 받은 그대로 (thoughtSignature 포함)
            ArrayNode results = JSON.arrayNode();
            ArrayNode resultsWithoutLinks = JSON.arrayNode();
            for (FunctionCall call : calls) {
                ToolExecution done = toolExecutor.execute(ctx, call.name(), call.args());
                steps.add(done.step());
                drafted |= done.step().ok() && registry.find(ctx.role(), call.name()).filter(t -> t.tier() == ToolTier.DRAFT).isPresent();
                List<NavLink> numbered = new ArrayList<>(links.add(done.links()));
                if (done.draft() != null) {
                    numbered.add(0, links.add(done.draft()));
                }
                resultsWithoutLinks.add(functionResponse(call, done.data()));
                results.add(functionResponse(call, withLinks(done.data(), numbered)));
            }
            contents.add(content("user", results));
            history.add(content("user", resultsWithoutLinks));
        }
        log.warn("[AI 에이전트] 반복 한도까지 답이 나오지 않아 멈춥니다. userId={} 도구={}", ctx.userId(), steps.size());
        return new Turn(UNFINISHED, links, steps);
    }

    private static Duration remaining(long deadline) {
        Duration left = Duration.ofNanos(deadline - System.nanoTime());
        if (left.toMillis() <= 0) {
            throw new InoutException(ErrorCode.AI_AGENT_TIMEOUT);
        }
        return left;
    }

    /** AI에는 번호와 버튼 문구만 준다. 경로는 주지 않는다 */
    private static ObjectNode withLinks(ObjectNode data, List<NavLink> links) {
        ObjectNode copy = data.deepCopy();
        if (!links.isEmpty()) {
            ArrayNode list = copy.putArray("links");
            links.forEach(l -> list.addObject().put("id", l.id()).put("label", l.label()));
        }
        return copy;
    }

    private static ObjectNode functionResponse(FunctionCall call, ObjectNode response) {
        ObjectNode part = JSON.objectNode();
        ObjectNode body = part.putObject("functionResponse");
        if (call.id() != null) {
            body.put("id", call.id());
        }
        body.put("name", call.name()).set("response", response);
        return part;
    }

    private static ObjectNode text(String role, String text) {
        ArrayNode parts = JSON.arrayNode();
        parts.addObject().put("text", text);
        return content(role, parts);
    }

    private static ObjectNode content(String role, ArrayNode parts) {
        return JSON.objectNode().put("role", role).set("parts", parts);
    }

    private static void addBoth(List<JsonNode> contents, List<JsonNode> history, JsonNode content) {
        contents.add(content);
        history.add(content);
    }

    private static AgentRoute dashboard(AgentRole role) {
        return switch (role) {
            case ADMIN -> AgentRoute.ADMIN_DASHBOARD;
            case OWNER -> AgentRoute.OWNER_DASHBOARD;
            case EMPLOYEE -> AgentRoute.EMP_DASHBOARD;
        };
    }
}
