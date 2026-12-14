package com.jstudy.inout.ai.agent.dto;

import com.jstudy.inout.ai.agent.tool.AgentRole;
import java.util.List;

/**
 * 버튼을 그릴지와 창의 첫 화면.
 *
 * @param storeName   본사는 null
 * @param suggestions 예시 질문
 */
public record AgentStatusResponse(boolean enabled, AgentRole role, String title, String storeName, List<String> suggestions) {
}
