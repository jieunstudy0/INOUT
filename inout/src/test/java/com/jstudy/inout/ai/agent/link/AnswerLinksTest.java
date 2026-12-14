package com.jstudy.inout.ai.agent.link;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.ai.agent.tool.AgentRole;
import com.jstudy.inout.ai.agent.tool.DraftInfo;
import com.jstudy.inout.ai.agent.tool.DraftType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AnswerLinksTest {

    private final NavLinkFactory factory = new NavLinkFactory();
    private final AnswerLinks links = new AnswerLinks();

    private NavLink list(AgentRoute route) {
        return factory.list(AgentRole.OWNER, route).orElseThrow();
    }

    private List<String> ids(String answer) {
        return links.ordered(answer).stream().map(NavLink::id).toList();
    }

    @Test
    @DisplayName("찾은 순서대로 번호를 붙이고, 같은 화면은 한 번만 담아 같은 번호를 쓴다")
    void numbersWithoutDuplicates() {
        links.add(List.of(list(AgentRoute.OWNER_STORE_STOCKS), list(AgentRoute.OWNER_ORDERS)));

        List<NavLink> again = links.add(List.of(list(AgentRoute.OWNER_ORDERS), list(AgentRoute.OWNER_DELIVERIES)));

        assertThat(again).extracting(NavLink::id).containsExactly("L2", "L3");
        assertThat(ids("")).containsExactly("L1", "L2", "L3");
    }

    @Test
    @DisplayName("버튼 순서는 초안 확인, 본문에서 말한 순서, 나머지다. 없는 번호는 무시한다")
    void orders() {
        links.add(List.of(list(AgentRoute.OWNER_STORE_STOCKS), list(AgentRoute.OWNER_ORDERS), list(AgentRoute.OWNER_DELIVERIES)));
        links.add(new DraftInfo(DraftType.ORDER_REQUEST, "원두 10kg", factory.draft(AgentRole.OWNER, AgentRoute.OWNER_ORDERS, null,
                "발주 초안 확인하기", Map.of("focusOrderId", 431)).orElseThrow()));

        assertThat(ids("먼저 [[link:L3]] 그리고 [[link:L9]] [[ link: l2 ]]")).containsExactly("L4", "L3", "L2", "L1");
        assertThat(links.drafts()).singleElement().satisfies(d -> assertThat(d.reviewLinkId()).isEqualTo("L4"));
    }

    @Test
    @DisplayName("본문에서 토큰과 토큰이 남긴 빈칸을 지운다. 없는 번호나 깨진 토큰도 보이지 않는다")
    void removesTokens() {
        assertThat(AnswerLinks.withoutTokens("원두가 부족해요 [[link:L1]].\n\n\n[[link:L9]] [[LINK: L1, L2]]")).isEqualTo("원두가 부족해요.");
        assertThat(AnswerLinks.withoutTokens("[[link:L1]]")).isEmpty();
        assertThat(AnswerLinks.withoutTokens("- 원두 2개\n- 우유 [급함]")).isEqualTo("- 원두 2개\n- 우유 [급함]");
    }
}
