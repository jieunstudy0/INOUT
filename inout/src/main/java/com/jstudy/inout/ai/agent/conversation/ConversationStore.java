package com.jstudy.inout.ai.agent.conversation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.ai.agent.config.AgentProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 대화 기록. Redis에 두고, Redis가 안 되면 이 서버의 메모리에 둔다.
 * 키에 로그인한 사람의 번호가 들어가 다른 사람의 대화 번호로는 읽을 수 없다.
 * 메모리에 둔 대화는 서버가 꺼지면 사라지고, 서버가 여러 대면 다른 서버에서 보이지 않는다.
 */
@Slf4j
@Component
public class ConversationStore {

    static final int MAX_IN_MEMORY = 500;
    private static final String UUID_PATTERN = "[0-9a-fA-F-]{36}";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Duration ttl;
    private final Clock clock;

    /** Redis에 저장하지 못한 것만 있다. 그래서 여기 있으면 Redis에 남은 것보다 새것이다 */
    private final Map<String, Entry> memory = new ConcurrentHashMap<>();

    private record Entry(String json, Instant expiresAt) {
    }

    @Autowired
    public ConversationStore(StringRedisTemplate redis, ObjectMapper objectMapper, AgentProperties properties) {
        this(redis, objectMapper, Duration.ofMinutes(properties.conversationTtlMinutes()), Clock.systemUTC());
    }

    ConversationStore(StringRedisTemplate redis, ObjectMapper objectMapper, Duration ttl, Clock clock) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttl = ttl;
        this.clock = clock;
    }

    /** 없거나, 만료됐거나, 내 것이 아니면 빈 값 */
    public Optional<Conversation> load(Long userId, String conversationId) {
        if (!isValidId(conversationId)) {
            return Optional.empty();
        }
        String key = key(userId, conversationId);
        String json = readMemory(key);
        if (json == null) {
            try {
                json = redis.opsForValue().get(key);
            } catch (DataAccessException e) {
                log.warn("[AI 에이전트] 대화를 Redis에서 읽지 못했습니다: {}", e.getClass().getSimpleName());
            }
        }
        if (json == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(json, Conversation.class));
        } catch (JsonProcessingException e) {
            // 배포로 저장 모양이 바뀐 예전 대화. 새 대화로 시작하면 된다
            log.warn("[AI 에이전트] 저장된 대화를 읽을 수 없어 버립니다. conversationId={}", conversationId);
            return Optional.empty();
        }
    }

    public void save(Long userId, Conversation conversation) {
        if (!isValidId(conversation.id())) {
            throw new IllegalArgumentException("대화 번호가 UUID가 아닙니다");
        }
        String key = key(userId, conversation.id());
        String json;
        try {
            json = objectMapper.writeValueAsString(conversation.trimmed());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("대화를 저장할 모양으로 바꾸지 못했습니다", e);
        }
        try {
            redis.opsForValue().set(key, json, ttl);
            memory.remove(key);
        } catch (DataAccessException e) {
            log.warn("[AI 에이전트] 대화를 Redis에 저장하지 못해 메모리에 둡니다: {}", e.getClass().getSimpleName());
            writeMemory(key, json);
        }
    }

    public void delete(Long userId, String conversationId) {
        if (!isValidId(conversationId)) {
            return;
        }
        String key = key(userId, conversationId);
        memory.remove(key);
        try {
            redis.delete(key);
        } catch (DataAccessException e) {
            // 남은 것은 보관 시간이 지나면 지워진다
            log.warn("[AI 에이전트] 대화를 Redis에서 지우지 못했습니다: {}", e.getClass().getSimpleName());
        }
    }

    private String readMemory(String key) {
        Entry entry = memory.get(key);
        if (entry == null) {
            return null;
        }
        if (!entry.expiresAt().isAfter(clock.instant())) {
            memory.remove(key, entry);
            return null;
        }
        return entry.json();
    }

    /** Redis가 오래 안 될 때 메모리가 끝없이 늘지 않게, 만료된 것을 지우고 그래도 많으면 가장 오래된 것을 버린다 */
    private synchronized void writeMemory(String key, String json) {
        Instant now = clock.instant();
        memory.values().removeIf(entry -> !entry.expiresAt().isAfter(now));
        if (memory.size() >= MAX_IN_MEMORY && !memory.containsKey(key)) {
            memory.entrySet().stream()
                    .min(Map.Entry.comparingByValue(Comparator.comparing(Entry::expiresAt)))
                    .ifPresent(oldest -> memory.remove(oldest.getKey()));
        }
        memory.put(key, new Entry(json, now.plus(ttl)));
    }

    private static boolean isValidId(String conversationId) {
        return conversationId != null && conversationId.matches(UUID_PATTERN);
    }

    private static String key(Long userId, String conversationId) {
        return "agent:conv:" + userId + ":" + conversationId;
    }
}
