package com.jstudy.inout.ai.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Set;

/**
 * AI가 부를 수 있는 기능 하나. 기존 Service를 감싸기만 하고 새 업무 규칙은 넣지 않는다.
 * 누구의 어느 매장인지는 args가 아니라 항상 {@link ToolContext}에서 가져온다.
 */
public interface AgentTool {

    /** 예: getStoreStocks */
    String name();

    /** 화면의 "확인한 내용"에 보이는 이름. 예: 매장 재고 조회 */
    String label();

    /** AI가 읽는 설명. 언제 쓰는지까지 적는다 */
    String description();

    /** 입력값 모양 (JSON Schema). 입력이 없으면 빈 Map. storeId·userId는 넣을 수 없다 ({@link ToolRegistry}) */
    Map<String, Object> parameterSchema();

    Set<AgentRole> roles();

    ToolTier tier();

    /** @param args {@link ToolArguments}가 검사한 값. parameterSchema에 적은 이름만 들어 있다 */
    ToolResult execute(ToolContext ctx, JsonNode args);
}
