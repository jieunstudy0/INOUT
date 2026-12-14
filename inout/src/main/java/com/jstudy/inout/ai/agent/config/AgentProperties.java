package com.jstudy.inout.ai.agent.config;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * AI 어시스턴트 설정 (ai.agent.*). 값이 없으면 아래 기본값을 쓴다.
 *
 * @param enabled                false면 어시스턴트를 끈다
 * @param maxSteps               질문 하나에 AI를 다시 부를 수 있는 횟수
 * @param maxToolCalls           질문 하나에 도구를 부를 수 있는 총 횟수
 * @param requestTimeoutSeconds  질문 하나의 전체 제한 시간
 * @param toolResultMaxRows      도구 결과의 목록 하나를 AI에 보낼 때 최대 행 수
 * @param rateLimitPerHour       사용자별 시간당 질문 수
 * @param conversationTtlMinutes 마지막 질문 뒤 대화를 보관하는 시간
 */
@Validated
@ConfigurationProperties("ai.agent")
public record AgentProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("8") @Min(1) int maxSteps,
        @DefaultValue("12") @Min(1) int maxToolCalls,
        @DefaultValue("45") @Min(1) int requestTimeoutSeconds,
        @DefaultValue("20") @Min(1) int toolResultMaxRows,
        @DefaultValue("30") @Min(1) int rateLimitPerHour,
        @DefaultValue("30") @Min(1) int conversationTtlMinutes) {
}
