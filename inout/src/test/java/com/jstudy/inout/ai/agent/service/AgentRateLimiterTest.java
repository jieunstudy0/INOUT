package com.jstudy.inout.ai.agent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class AgentRateLimiterTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final Clock clock = mock(Clock.class);
    private final AgentRateLimiter limiter = new AgentRateLimiter(redis, 2, clock);
    private final Map<String, Long> counts = new HashMap<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenAnswer(i -> counts.merge(i.getArgument(0), 1L, Long::sum));
        at("2026-12-12T10:59:00Z");
    }

    private void at(String time) {
        when(clock.instant()).thenReturn(Instant.parse(time));
    }

    private void assertLimited(Long userId) {
        assertThatThrownBy(() -> limiter.count(userId)).isInstanceOfSatisfying(InoutException.class,
                e -> assertThat(e.getCode()).isEqualTo(ErrorCode.AI_AGENT_RATE_LIMITED));
    }

    @Test
    @DisplayName("한 사람이 한 시간에 정한 수까지만 묻는다. 다른 사람과 다음 시간에는 영향이 없다")
    void limitsPerUserAndHour() {
        limiter.count(1L);
        limiter.count(1L);
        assertLimited(1L);
        assertThatCode(() -> limiter.count(2L)).doesNotThrowAnyException();

        at("2026-12-12T11:00:00Z");
        assertThatCode(() -> limiter.count(1L)).doesNotThrowAnyException();
        long hour = Instant.parse("2026-12-12T11:00:00Z").getEpochSecond() / 3600;
        verify(redis).expire("agent:rate:" + hour + ":1", Duration.ofHours(1));
    }

    @Test
    @DisplayName("Redis가 안 되어도 제한이 풀리지 않는다")
    void limitsWithoutRedis() {
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("down"));

        limiter.count(1L);
        limiter.count(1L);
        assertLimited(1L);

        at("2026-12-12T11:00:00Z");
        assertThatCode(() -> limiter.count(1L)).doesNotThrowAnyException();
    }
}
