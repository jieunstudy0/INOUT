package com.jstudy.inout.ai.agent.service;

import com.jstudy.inout.ai.agent.config.AgentProperties;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 사용자별 시간당 질문 수 제한. Redis에서 세고, Redis가 안 되면 이 서버의 메모리에서 센다.
 * 시각(1시간 단위)이 키에 들어 있어, 만료 설정이 실패해도 다음 시간에는 새로 센다.
 */
@Slf4j
@Component
public class AgentRateLimiter {

    private final StringRedisTemplate redis;
    private final int limitPerHour;
    private final Clock clock;
    private final Map<String, Long> memory = new ConcurrentHashMap<>();

    @Autowired
    public AgentRateLimiter(StringRedisTemplate redis, AgentProperties properties) {
        this(redis, properties.rateLimitPerHour(), Clock.systemUTC());
    }

    AgentRateLimiter(StringRedisTemplate redis, int limitPerHour, Clock clock) {
        this.redis = redis;
        this.limitPerHour = limitPerHour;
        this.clock = clock;
    }

    /** 질문 하나를 센다. 넘었으면 AI를 부르기 전에 거절한다 */
    public void count(Long userId) {
        long hour = clock.instant().getEpochSecond() / 3600;
        if (increase("agent:rate:" + hour + ":" + userId, "agent:rate:" + hour + ":") > limitPerHour) {
            throw new InoutException(ErrorCode.AI_AGENT_RATE_LIMITED);
        }
    }

    private long increase(String key, String thisHour) {
        try {
            Long count = redis.opsForValue().increment(key);
            redis.expire(key, Duration.ofHours(1));
            if (count != null) {
                return count;
            }
        } catch (DataAccessException e) {
            log.warn("[AI 에이전트] 질문 수를 Redis에서 세지 못해 메모리에서 셉니다: {}", e.getClass().getSimpleName());
        }
        memory.keySet().removeIf(k -> !k.startsWith(thisHour));
        return memory.merge(key, 1L, Long::sum);
    }
}
