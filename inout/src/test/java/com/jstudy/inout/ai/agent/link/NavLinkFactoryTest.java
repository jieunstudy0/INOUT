package com.jstudy.inout.ai.agent.link;

import static com.jstudy.inout.ai.agent.tool.AgentRole.EMPLOYEE;
import static com.jstudy.inout.ai.agent.tool.AgentRole.OWNER;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NavLinkFactoryTest {

    private final NavLinkFactory factory = new NavLinkFactory();

    @Test
    @DisplayName("그 역할의 화면이면 경로와 문구를 채워 만든다")
    void createsLink() {
        NavLink link = factory.detail(OWNER, AgentRoute.OWNER_STORE_STOCK_DETAIL, 12L, "원두").orElseThrow();

        assertThat(link.path()).isEqualTo("/owner/store-stocks/12");
        assertThat(link.label()).isEqualTo("원두 재고 상세 보기");
        assertThat(link.kind()).isEqualTo(ButtonKind.SECONDARY);
        assertThat(link.icon()).isEqualTo("stock");
    }

    @Test
    @DisplayName("다른 역할의 화면으로 가는 버튼은 만들지 않는다")
    void rejectsOtherRole() {
        assertThat(factory.list(EMPLOYEE, AgentRoute.OWNER_DEPOSIT)).isEmpty();
        assertThat(factory.draft(EMPLOYEE, AgentRoute.OWNER_ORDER_DETAIL, 1L, "확인하기", null)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "0", "-1", "1/../../admin", "1?x=1", "", "１２"})
    @DisplayName("숫자가 아닌 번호로는 만들지 않는다")
    void rejectsNonNumericId(String id) {
        assertThat(factory.detail(OWNER, AgentRoute.OWNER_ORDER_DETAIL, id, null)).isEmpty();
    }

    @Test
    @DisplayName("번호가 필요한 화면에 번호가 없거나, 필요 없는데 있으면 만들지 않는다")
    void idMustMatchRoute() {
        assertThat(factory.list(OWNER, AgentRoute.OWNER_ORDER_DETAIL)).isEmpty();
        assertThat(factory.detail(OWNER, AgentRoute.OWNER_ORDERS, 1L, null)).isEmpty();
    }

    @Test
    @DisplayName("문구는 20자를 넘지 않고, 이름이 길어도 할 일은 남는다")
    void labelIsShort() {
        NavLink link = factory.detail(OWNER, AgentRoute.OWNER_STORE_STOCK_DETAIL, 1L, "에티오피아 예가체프 원두 로스팅 1kg").orElseThrow();

        assertThat(link.label()).hasSizeLessThanOrEqualTo(20).contains("…").endsWith("재고 상세 보기");
    }

    @Test
    @DisplayName("초안 확인 버튼은 강조 버튼이고 넘길 값을 담는다")
    void draftLink() {
        NavLink link = factory.draft(OWNER, AgentRoute.OWNER_ORDERS, null, "발주 초안 확인하고 결제하기", Map.of("focusOrderId", 431)).orElseThrow();

        assertThat(link.kind()).isEqualTo(ButtonKind.PRIMARY);
        assertThat(link.label()).isEqualTo("발주 초안 확인하고 결제하기");
        assertThat(link.state()).containsEntry("focusOrderId", 431);
    }
}
