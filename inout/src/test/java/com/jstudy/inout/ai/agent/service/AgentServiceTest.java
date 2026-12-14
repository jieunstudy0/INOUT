package com.jstudy.inout.ai.agent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.ai.agent.client.ScriptedGeminiAgentClient;
import com.jstudy.inout.ai.agent.config.AgentProperties;
import com.jstudy.inout.ai.agent.conversation.ChatMessage;
import com.jstudy.inout.ai.agent.conversation.Conversation;
import com.jstudy.inout.ai.agent.conversation.ConversationStore;
import com.jstudy.inout.ai.agent.dto.AgentChatRequest;
import com.jstudy.inout.ai.agent.dto.AgentChatResponse;
import com.jstudy.inout.ai.agent.dto.AgentStep;
import com.jstudy.inout.ai.agent.link.AgentRoute;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.link.NavLinkFactory;
import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.AgentTool;
import com.jstudy.inout.ai.agent.tool.DraftTool;
import com.jstudy.inout.ai.agent.tool.DraftType;
import com.jstudy.inout.ai.agent.tool.FakeTool;
import com.jstudy.inout.ai.agent.tool.ToolContext;
import com.jstudy.inout.ai.agent.tool.ToolExecutor;
import com.jstudy.inout.ai.agent.tool.ToolRegistry;
import com.jstudy.inout.ai.agent.tool.ToolResult;
import com.jstudy.inout.ai.agent.tool.ToolTier;
import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** 되풀이(루프)의 규칙. 실제 DB·권한과 함께 도는 것은 AgentChatFlowTest가 본다 */
class AgentServiceTest {

    private final NavLinkFactory navLinks = new NavLinkFactory();
    private final ScriptedGeminiAgentClient gemini = new ScriptedGeminiAgentClient();
    private final ConversationStore conversations = mock(ConversationStore.class);
    private final AgentRateLimiter rateLimiter = mock(AgentRateLimiter.class);
    private final AtomicReference<Conversation> saved = new AtomicReference<>();
    private final CustomUserDetails owner = mock(CustomUserDetails.class);

    /** 버튼 두 개(L1 발주, L2 재고)를 주는 도구 */
    private record LinkedTool(NavLinkFactory links) implements AgentTool {
        @Override
        public String name() {
            return "stocks";
        }

        @Override
        public String label() {
            return "재고 조회";
        }

        @Override
        public String description() {
            return "재고";
        }

        @Override
        public Map<String, Object> parameterSchema() {
            return Map.of();
        }

        @Override
        public Set<AgentRole> roles() {
            return Set.of(AgentRole.OWNER);
        }

        @Override
        public ToolTier tier() {
            return ToolTier.READ;
        }

        @Override
        public ToolResult execute(ToolContext ctx, JsonNode args) {
            return ToolResult.of(List.of("원두"), List.of(
                    links.list(ctx.role(), AgentRoute.OWNER_ORDERS).orElseThrow(),
                    links.list(ctx.role(), AgentRoute.OWNER_STORE_STOCKS).orElseThrow()));
        }
    }

    @BeforeEach
    void setUp() {
        User user = mock(User.class);
        Store store = mock(Store.class);
        when(user.getId()).thenReturn(7L);
        when(user.getStore()).thenReturn(store);
        when(store.getId()).thenReturn(3L);
        when(store.getName()).thenReturn("강남점");
        when(owner.getUser()).thenReturn(user);
        doAnswer(i -> List.of(new SimpleGrantedAuthority("ROLE_OWNER"))).when(owner).getAuthorities();
        when(conversations.load(any(), any())).thenAnswer(i -> Optional.ofNullable(saved.get())
                .filter(c -> c.id().equals(i.getArgument(1))));
        doAnswer(i -> {
            saved.set(i.getArgument(1));
            return null;
        }).when(conversations).save(eq(7L), any());
    }

    private AgentService service(boolean enabled, int maxSteps, int maxToolCalls, int timeoutSeconds) {
        AgentProperties properties = new AgentProperties(enabled, maxSteps, maxToolCalls, timeoutSeconds, 20, 30, 30);
        FakeTool broken = new FakeTool("broken", Set.of(AgentRole.OWNER), Map.of(), (ctx, args) -> {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN);
        });
        return service(properties, new ToolRegistry(List.of(new LinkedTool(navLinks), broken)));
    }

    private AgentService service(AgentProperties properties, ToolRegistry registry) {
        return new AgentService(properties, gemini, new AgentPromptFactory(), registry,
                new ToolExecutor(registry, new ObjectMapper(), properties), navLinks, conversations, rateLimiter,
                mock(EntityManagerFactory.class));
    }

    private AgentService service() {
        return service(true, 8, 12, 45);
    }

    private AgentChatResponse ask(AgentService service, String conversationId) {
        return service.chat(owner, new AgentChatRequest(conversationId, "재고 알려줘", null));
    }

    private static void assertCode(Runnable work, ErrorCode code) {
        assertThatThrownBy(work::run).isInstanceOfSatisfying(InoutException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("도구 결과를 AI에 돌려주고 나온 답을 준다. 본문에는 표시가 없고, 말한 화면의 버튼이 앞에 온다")
    void answersWithToolResult() {
        gemini.calls("stocks", "{}").says("원두가 부족해요. [[link:L2]]");

        AgentChatResponse response = ask(service(), null);

        assertThat(response.answer()).isEqualTo("원두가 부족해요.");
        assertThat(response.links()).extracting(NavLink::path).containsExactly("/owner/store-stocks", "/owner/orders");
        assertThat(response.steps()).extracting(AgentStep::label).containsExactly("재고 조회");

        JsonNode result = gemini.lastToolResult(0);
        assertThat(result.path("id").asText()).isEqualTo("call-1");
        assertThat(result.path("response").path("links").toString())
                .contains("L1", "매장 재고 보기").doesNotContain("/owner/");   // 경로는 AI에 주지 않는다
        assertThat(gemini.requests.get(1).contents().get(1).toString()).contains("thoughtSignature");
    }

    @Test
    @DisplayName("도구를 쓰지 않은 답에도 대시보드 버튼이 붙는다. 본문이 표시뿐이면 안내 문구를 보인다")
    void alwaysHasLink() {
        gemini.says("안녕하세요!").says("[[link:L9]]");

        assertThat(ask(service(), null).links()).extracting(NavLink::path).containsExactly("/owner/dashboard");
        assertThat(ask(service(), null).answer()).isEqualTo("아래 화면에서 확인해 주세요.");
    }

    @Test
    @DisplayName("도구가 실패하면 이유를 AI에 돌려주고 계속한다. 버튼은 하나 이상 있다")
    void passesToolErrorToModel() {
        gemini.calls("broken", "{}").says("볼 수 없는 정보예요.");

        AgentChatResponse response = ask(service(), null);

        assertThat(gemini.lastToolResult(0).path("response").path("error").asText())
                .isEqualTo(ErrorCode.CROSS_STORE_FORBIDDEN.getMessage());
        assertThat(response.steps()).extracting(AgentStep::ok).containsExactly(false);
        assertThat(response.links()).isNotEmpty();
    }

    @Test
    @DisplayName("답이 나오지 않으면 정한 횟수에서 멈추고 안내한다. 그때까지 찾은 버튼은 준다")
    void stopsAtMaxSteps() {
        gemini.calls("stocks", "{}").calls("stocks", "{}");

        AgentChatResponse response = ask(service(true, 2, 12, 45), null);

        assertThat(gemini.requests).hasSize(2);
        assertThat(response.answer()).isEqualTo(AgentService.UNFINISHED);
        assertThat(response.links()).hasSize(2);
    }

    @Test
    @DisplayName("도구 호출 한도를 넘으면 실행하지 않고 멈춘다. 결과 없는 호출은 대화에 남기지 않는다")
    void stopsAtMaxToolCalls() {
        gemini.calls("stocks", "{}", "stocks", "{}").calls("stocks", "{}", "stocks", "{}");

        AgentChatResponse response = ask(service(true, 8, 3, 45), null);

        assertThat(response.answer()).isEqualTo(AgentService.UNFINISHED);
        assertThat(response.steps()).hasSize(2);
        List<JsonNode> contents = saved.get().contents();
        assertThat(contents).extracting(c -> c.path("role").asText()).containsExactly("user", "model", "user", "model");
        assertThat(contents.get(3).path("parts").path(0).path("text").asText()).isEqualTo(AgentService.UNFINISHED);
    }

    @Test
    @DisplayName("이어서 물으면 앞 대화를 함께 보낸다. 예전 버튼 번호는 빼서 새 번호와 섞이지 않는다")
    void continuesConversation() {
        gemini.calls("stocks", "{}").says("원두가 부족해요. [[link:L1]]").says("네");

        String id = ask(service(), null).conversationId();
        AgentChatResponse second = ask(service(), id);

        assertThat(second.conversationId()).isEqualTo(id);
        assertThat(gemini.requests.get(2).contents().toString())
                .contains("원두가 부족해요.", "functionResponse").doesNotContain("link");
        assertThat(saved.get().messages()).extracting(ChatMessage::role).containsExactly("user", "assistant", "user", "assistant");
    }

    @Test
    @DisplayName("없거나 만료된 대화 번호로 물으면 새 대화가 되고, 새 번호를 돌려준다")
    void startsNewConversation() {
        gemini.says("네");
        String stale = "00000000-0000-0000-0000-000000000000";

        assertThat(ask(service(), stale).conversationId()).isNotEqualTo(stale).hasSize(36);
    }

    @Test
    @DisplayName("전체 제한 시간이 지나면 AI를 다시 부르지 않고 시간 초과로 끝낸다")
    void timesOut() {
        gemini.then(() -> {
            try {
                Thread.sleep(1_100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ScriptedGeminiAgentClient.callReply("stocks", "{}");
        }).says("늦은 답");

        assertCode(() -> ask(service(true, 8, 12, 1), null), ErrorCode.AI_AGENT_TIMEOUT);

        assertThat(gemini.requests).hasSize(1);
        verify(conversations, never()).save(any(), any());
    }

    @Test
    @DisplayName("초안을 만든 뒤 AI가 답하지 못해도 실패로 끝내지 않는다. 실패면 다시 시도하다 초안이 두 벌 생긴다")
    void keepsDraftWhenModelFails() {
        DraftTool drafter = new DraftTool("draft", "초안", Set.of(AgentRole.OWNER), Map.of(), "초안") {
            @Override
            public ToolResult execute(ToolContext ctx, JsonNode args) {
                return drafted(DraftType.ORDER_REQUEST, Map.of(), "초안 #9",
                        navLinks.draft(ctx.role(), AgentRoute.OWNER_ORDER_DETAIL, 9L, "초안 확인하기", null).orElseThrow());
            }
        };
        AgentService service = service(new AgentProperties(true, 8, 12, 45, 20, 30, 30), new ToolRegistry(List.of(drafter, new LinkedTool(navLinks))));
        gemini.calls("draft", "{}").then(() -> {
            throw new InoutException(ErrorCode.AI_API_ERROR);
        });

        AgentChatResponse response = ask(service, null);

        assertThat(response.answer()).isEqualTo(AgentService.DRAFT_ONLY);
        assertThat(response.drafts()).hasSize(1);
        assertThat(response.links()).extracting(NavLink::path).containsExactly("/owner/orders/9");
        verify(conversations).save(eq(7L), any());

        // "결제까지 해줘"처럼 이어 말하면 도구 없이 답하더라도 그 초안으로 가는 버튼을 다시 준다
        gemini.says("결제는 화면에서 직접 해 주세요.");
        assertThat(ask(service, response.conversationId()).links()).extracting(NavLink::path).containsExactly("/owner/orders/9");

        // 조회만 했으면 다시 물어도 해가 없으니 그대로 실패로 알린다
        gemini.calls("stocks", "{}").then(() -> {
            throw new InoutException(ErrorCode.AI_API_ERROR);
        });
        assertCode(() -> ask(service, null), ErrorCode.AI_API_ERROR);
    }

    @Test
    @DisplayName("도구를 부르지 않고 초안을 만들었다고 하면 보여 주지 않고 다시 시킨다. 그 답은 대화에도 남기지 않는다")
    void doesNotShowDraftThatWasNeverMade() {
        DraftTool drafter = new DraftTool("draft", "초안", Set.of(AgentRole.OWNER), Map.of(), "초안") {
            @Override
            public ToolResult execute(ToolContext ctx, JsonNode args) {
                return drafted(DraftType.ORDER_REQUEST, Map.of(), "초안 #9",
                        navLinks.draft(ctx.role(), AgentRoute.OWNER_ORDER_DETAIL, 9L, "초안 확인하기", null).orElseThrow());
            }
        };
        AgentService service = service(new AgentProperties(true, 8, 12, 45, 20, 30, 30), new ToolRegistry(List.of(drafter, new LinkedTool(navLinks))));

        // 다시 시키면 도구를 부른다
        gemini.says("거짓 답: 신청서를 채워 두었습니다.").calls("draft", "{}").says("초안을 만들었습니다.");
        AgentChatResponse made = ask(service, null);
        assertThat(made.answer()).isEqualTo("초안을 만들었습니다.");
        assertThat(made.drafts()).hasSize(1);
        gemini.says("안녕하세요.");
        ask(service, made.conversationId());
        assertThat(gemini.requests.get(gemini.requests.size() - 1).contents().toString()).doesNotContain("거짓 답", "시스템 확인");

        // 그래도 되풀이하면 만들지 못했다고 사실대로 알린다
        gemini.says("신청서를 채워 두었습니다.").says("장바구니에 담았습니다.");
        AgentChatResponse failed = ask(service, null);
        assertThat(failed.answer()).isEqualTo(AgentService.NOT_DRAFTED);
        assertThat(failed.drafts()).isEmpty();

        // 조회만 한 답과 만들지 않았다는 답은 다시 시키지 않는다
        int before = gemini.requests.size();
        gemini.says("장바구니에 담긴 상품은 3개입니다. 초안은 만들지 않았습니다.");
        ask(service, null);
        assertThat(gemini.requests).hasSize(before + 1);
    }

    @Test
    @DisplayName("조회할 도구가 없는 역할에는 열지 않는다. 도구 없이 물으면 AI가 숫자를 지어낸다")
    void closedForRoleWithoutTools() {
        AgentService noTools = service(new AgentProperties(true, 8, 12, 45, 20, 30, 30), new ToolRegistry(List.of()));

        assertThat(noTools.status(owner).enabled()).isFalse();
        assertCode(() -> ask(noTools, null), ErrorCode.AI_AGENT_DISABLED);
        assertThat(gemini.requests).isEmpty();
    }

    @Test
    @DisplayName("꺼져 있거나 키가 없거나 질문을 너무 많이 했으면 AI를 부르지 않는다")
    void refusesBeforeCallingModel() {
        assertCode(() -> ask(service(false, 8, 12, 45), null), ErrorCode.AI_AGENT_DISABLED);
        assertThat(service(false, 8, 12, 45).status(owner).enabled()).isFalse();

        gemini.configured = false;
        assertCode(() -> ask(service(), null), ErrorCode.AI_NOT_CONFIGURED);
        assertThat(service().status(owner).enabled()).isFalse();
        verify(rateLimiter, never()).count(any());

        gemini.configured = true;
        doThrow(new InoutException(ErrorCode.AI_AGENT_RATE_LIMITED)).when(rateLimiter).count(7L);
        assertCode(() -> ask(service(), null), ErrorCode.AI_AGENT_RATE_LIMITED);

        assertThat(gemini.requests).isEmpty();
    }
}
