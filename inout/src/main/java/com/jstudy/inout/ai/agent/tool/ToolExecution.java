package com.jstudy.inout.ai.agent.tool;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jstudy.inout.ai.agent.dto.AgentStep;
import com.jstudy.inout.ai.agent.link.NavLink;
import java.util.List;

/**
 * 도구를 한 번 부른 결과. 실패해도 예외 대신 이 값으로 돌아와 AI가 다음 행동을 정하게 한다.
 *
 * @param data  AI에 돌려줄 내용. 실패면 {"error": "이유"}
 * @param step  화면의 "확인한 내용" 한 줄
 */
public record ToolExecution(ObjectNode data, List<NavLink> links, DraftInfo draft, AgentStep step) {
}
