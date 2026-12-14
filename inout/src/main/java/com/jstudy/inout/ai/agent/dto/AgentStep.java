package com.jstudy.inout.ai.agent.dto;

/** 답변을 만들며 확인한 일 하나 (예: 매장 재고 조회, 성공, 120ms) */
public record AgentStep(String tool, String label, boolean ok, long ms) {
}
