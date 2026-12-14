package com.jstudy.inout.ai.agent.tool;

import com.jstudy.inout.ai.agent.link.NavLink;
import java.util.List;

/**
 * 도구가 돌려주는 값.
 *
 * @param data  AI에 보낼 요약 데이터
 * @param links 이 결과와 관련된 기존 화면
 * @param draft 초안을 만들었을 때만. 아니면 null
 */
public record ToolResult(Object data, List<NavLink> links, DraftInfo draft) {

    public ToolResult {
        links = links == null ? List.of() : List.copyOf(links);
    }

    public static ToolResult of(Object data, List<NavLink> links) {
        return new ToolResult(data, links, null);
    }
}
