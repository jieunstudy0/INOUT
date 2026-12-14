package com.jstudy.inout.ai.agent.link;

import java.util.Map;

/**
 * 답변 아래의 화면 이동 버튼 하나. {@link NavLinkFactory}만 만든다.
 *
 * @param id    한 답변 안에서 쓰는 번호 (L1, L2 …). 답변을 모을 때 붙이므로 만든 직후에는 null
 * @param state 이동할 화면에 넘길 값 (미리 채울 내용 등). 없으면 null
 */
public record NavLink(String id, String label, String path, Map<String, Object> state, ButtonKind kind, String icon) {

    public NavLink withId(String newId) {
        return new NavLink(newId, label, path, state, kind, icon);
    }
}
