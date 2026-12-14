package com.jstudy.inout.ai.agent.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.jstudy.inout.ai.agent.link.ButtonKind;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.ai.agent.dto.AgentDraft;
import com.jstudy.inout.ai.agent.tool.DraftType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class ConversationStoreTest {

    private static final String ID = "c7f1a6de-0000-4000-8000-000000000001";
    private static final Duration TTL = Duration.ofMinutes(30);
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 12, 18, 0);

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final Map<String, String> redisData = new HashMap<>();
    private final Map<String, Duration> redisTtl = new HashMap<>();
    private boolean redisDown;
    private Instant now = Instant.parse("2026-12-12T09:00:00Z");
    private ConversationStore store;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(any())).thenAnswer(i -> {
            failIfDown();
            return redisData.get(i.<String>getArgument(0));
        });
        doAnswer(i -> {
            failIfDown();
            redisData.put(i.getArgument(0), i.getArgument(1));
            redisTtl.put(i.getArgument(0), i.getArgument(2));
            return null;
        }).when(values).set(anyString(), anyString(), any(Duration.class));
        when(redis.delete(anyString())).thenAnswer(i -> {
            failIfDown();
            return redisData.remove(i.<String>getArgument(0)) != null;
        });
        Clock clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now; }
        };
        store = new ConversationStore(redis, mapper, TTL, clock);
    }

    private void failIfDown() {
        if (redisDown) {
            throw new RedisConnectionFailureException("down");
        }
    }

    private JsonNode content(String role, String partKey, Object value) {
        return mapper.valueToTree(Map.of("role", role, "parts", List.of(Map.of(partKey, value))));
    }

    private Conversation talk(String id, String text) {
        return new Conversation(id, List.of(ChatMessage.user(text, AT)), List.of(content("user", "text", text)));
    }

    private String loadedText(Long userId, String id) {
        return store.load(userId, id).map(c -> c.messages().get(0).text()).orElse(null);
    }

    @Test
    @DisplayName("저장한 대화를 버튼·초안까지 그대로 다시 읽는다. 보관 시간은 30분이다")
    void savesAndLoads() {
        NavLink link = new NavLink("L1", "발주 초안 확인하고 결제하기", "/owner/orders", Map.of("focusOrderId", 431), ButtonKind.PRIMARY, "order");
        Conversation saved = new Conversation(ID,
                List.of(ChatMessage.user("초안 만들어줘", AT),
                        ChatMessage.assistant("만들었어요", List.of(link), List.of(new AgentDraft(DraftType.ORDER_REQUEST, "원두 10kg", "L1")), AT)),
                List.of(content("user", "text", "초안 만들어줘"), content("model", "thoughtSignature", "SIGN")));

        store.save(7L, saved);

        assertThat(store.load(7L, ID)).contains(saved);
        assertThat(redisTtl).containsEntry("agent:conv:7:" + ID, TTL);
    }

    @Test
    @DisplayName("다른 사람은 대화 번호를 알아도 읽거나 지울 수 없다")
    void otherUserCannotRead() {
        store.save(7L, talk(ID, "내 질문"));

        store.delete(8L, ID);

        assertThat(store.load(8L, ID)).isEmpty();
        assertThat(loadedText(7L, ID)).isEqualTo("내 질문");
    }

    @Test
    @DisplayName("UUID가 아닌 대화 번호는 없는 대화로 본다")
    void rejectsStrangeId() {
        redisData.put("agent:conv:7:8:x", "{}");
        assertThat(store.load(7L, "8:x")).isEmpty();
        assertThat(store.load(7L, null)).isEmpty();
    }

    @Test
    @DisplayName("Redis가 안 되면 메모리에 두고, 30분이 지나면 사라진다")
    void fallsBackToMemory() {
        redisDown = true;
        store.save(7L, talk(ID, "장애 중 질문"));

        assertThat(loadedText(7L, ID)).isEqualTo("장애 중 질문");
        assertThat(store.load(8L, ID)).isEmpty();
        now = now.plus(TTL);
        assertThat(store.load(7L, ID)).isEmpty();
    }

    @Test
    @DisplayName("Redis가 돌아와도 장애 중에 이어 쓴 대화가 예전 것에 덮이지 않는다")
    void memoryWinsAfterRecovery() {
        store.save(7L, talk(ID, "장애 전"));
        redisDown = true;
        store.save(7L, talk(ID, "장애 중"));
        redisDown = false;
        assertThat(loadedText(7L, ID)).isEqualTo("장애 중");

        store.save(7L, talk(ID, "복구 뒤"));
        assertThat(loadedText(7L, ID)).isEqualTo("복구 뒤");
    }

    @Test
    @DisplayName("Redis가 오래 안 돼도 메모리에는 500개까지만 두고 가장 오래된 것부터 버린다")
    void memoryIsLimited() {
        redisDown = true;
        store.save(7L, talk(ID, "가장 오래됨"));
        String last = null;
        for (int i = 0; i < ConversationStore.MAX_IN_MEMORY; i++) {
            now = now.plusMillis(1);
            last = UUID.randomUUID().toString();
            store.save(7L, talk(last, "질문"));
        }
        assertThat(store.load(7L, ID)).isEmpty();
        assertThat(store.load(7L, last)).isPresent();
    }

    @Test
    @DisplayName("새 대화를 누르면 지워진다. 모양이 바뀐 예전 대화는 오류 대신 없는 대화로 본다")
    void deletesAndIgnoresBrokenData() {
        store.save(7L, talk(ID, "질문"));
        store.delete(7L, ID);
        assertThat(store.load(7L, ID)).isEmpty();

        redisData.put("agent:conv:7:" + ID, "{\"old\":");
        assertThat(store.load(7L, ID)).isEmpty();
    }

    @Test
    @DisplayName("최근 20개만 남기되, AI에 보낼 내용은 항상 사용자 질문에서 시작한다")
    void trimsAtQuestion() {
        List<ChatMessage> messages = new ArrayList<>();
        List<JsonNode> contents = new ArrayList<>();
        for (int turn = 1; turn <= 7; turn++) {   // 질문 → 도구 호출 → 도구 결과 → 답: 한 번에 4개, 모두 28개
            messages.add(ChatMessage.user("질문" + turn, AT));
            messages.add(ChatMessage.assistant("답" + turn, List.of(), List.of(), AT));
            messages.add(ChatMessage.assistant("덧붙임" + turn, List.of(), List.of(), AT));
            contents.add(content("user", "text", "질문" + turn));
            contents.add(content("model", "functionCall", Map.of("name", "getStoreStocks")));
            contents.add(content("user", "functionResponse", Map.of("name", "getStoreStocks")));
            contents.add(content("model", "text", "답" + turn));
        }
        contents.add(content("user", "text", "질문8"));   // 29개라 개수로만 자르면 도구 호출에서 시작한다

        store.save(7L, new Conversation(ID, messages, contents));

        Conversation loaded = store.load(7L, ID).orElseThrow();
        assertThat(loaded.messages()).hasSize(20);
        assertThat(loaded.contents()).hasSize(17);
        assertThat(loaded.contents().get(0).at("/parts/0/text").asText()).isEqualTo("질문4");
    }

    @Test
    @DisplayName("질문 하나가 20개를 넘으면 도구 호출과 결과의 짝이 깨지지 않게 통째로 남긴다")
    void keepsLongSingleTurn() {
        List<JsonNode> contents = new ArrayList<>(List.of(content("user", "text", "예전 질문"), content("user", "text", "긴 질문")));
        for (int i = 0; i < 12; i++) {
            contents.add(content("model", "functionCall", Map.of("name", "a")));
            contents.add(content("user", "functionResponse", Map.of("name", "a")));
        }

        store.save(7L, new Conversation(ID, List.of(), contents));

        assertThat(store.load(7L, ID).orElseThrow().contents()).hasSize(25);
    }
}
