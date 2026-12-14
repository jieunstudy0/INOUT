package com.jstudy.inout.ai.agent.tool;

import static com.jstudy.inout.ai.agent.tool.AgentRole.ADMIN;
import static com.jstudy.inout.ai.agent.tool.AgentRole.EMPLOYEE;
import static com.jstudy.inout.ai.agent.tool.AgentRole.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ToolRegistryTest {

    @Test
    @DisplayName("역할마다 자기 도구만 보이고, 남의 도구는 이름으로도 찾을 수 없다")
    void toolsAreSplitByRole() {
        ToolRegistry registry = new ToolRegistry(List.of(
                FakeTool.of("getMyNotifications", ADMIN, OWNER, EMPLOYEE), FakeTool.of("getStoreDeposit", OWNER)));

        assertThat(registry.toolsFor(OWNER)).extracting(AgentTool::name).containsExactly("getMyNotifications", "getStoreDeposit");
        assertThat(registry.toolsFor(EMPLOYEE)).extracting(AgentTool::name).containsExactly("getMyNotifications");
        assertThat(registry.find(EMPLOYEE, "getStoreDeposit")).isEmpty();
        assertThat(registry.find(OWNER, "getStoreDeposit")).isPresent();
    }

    @Test
    @DisplayName("한 역할 안에서 이름이 겹치면 서버가 켜지지 않는다. 역할이 다르면 같은 이름을 쓸 수 있다")
    void duplicateNameInOneRoleFails() {
        assertThatThrownBy(() -> new ToolRegistry(List.of(FakeTool.of("getOrders", OWNER), FakeTool.of("getOrders", OWNER, ADMIN))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("getOrders");

        ToolRegistry registry = new ToolRegistry(List.of(FakeTool.of("getStoreStocks", OWNER), FakeTool.of("getStoreStocks", EMPLOYEE)));
        assertThat(registry.toolsFor(OWNER)).hasSize(1);
    }

    @Test
    @DisplayName("매장·사용자 번호를 입력으로 받는 도구가 있으면 서버가 켜지지 않는다 (목록 안쪽에 숨어 있어도)")
    void storeIdParameterFails() {
        Map<String, Object> direct = Map.of("type", "object", "properties", Map.of("storeId", Map.of("type", "integer")));
        Map<String, Object> nested = Map.of("type", "object", "properties", Map.of(
                "items", Map.of("type", "array", "items", Map.of("type", "object", "properties", Map.of("user_id", Map.of("type", "integer"))))));

        for (Map<String, Object> schema : List.of(direct, nested)) {
            assertThatThrownBy(() -> new ToolRegistry(List.of(new FakeTool("bad", Set.of(OWNER), schema, (c, a) -> null))))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("bad");
        }
    }
}
