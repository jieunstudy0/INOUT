package com.jstudy.inout.ai.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class ToolContextTest {

    private static CustomUserDetails login(String role, boolean hasStore) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(7L);
        if (hasStore) {
            Store store = mock(Store.class);
            when(store.getId()).thenReturn(1L);
            when(store.getName()).thenReturn("연남점");
            when(user.getStore()).thenReturn(store);
        }
        CustomUserDetails principal = mock(CustomUserDetails.class);
        when(principal.getUser()).thenReturn(user);
        doReturn(List.of(new SimpleGrantedAuthority(role))).when(principal).getAuthorities();
        return principal;
    }

    private static void assertRejected(CustomUserDetails principal, ErrorCode code) {
        assertThatThrownBy(() -> ToolContext.from(principal, null, null))
                .isInstanceOfSatisfying(InoutException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("매장은 로그인 정보에서만 정하고, 화면이 보낸 값은 숫자만 힌트로 남긴다")
    void storeComesFromLogin() {
        ToolContext ctx = ToolContext.from(login("ROLE_OWNER", true), "/owner/orders/:orderId",
                Map.of("orderId", "431", "evil", "1 OR 1=1", "storeId", "99"));

        assertThat(ctx.storeId()).isEqualTo(1L);
        assertThat(ctx.storeName()).isEqualTo("연남점");
        assertThat(ctx.pageParams()).containsEntry("orderId", "431").doesNotContainKey("evil");
    }

    @Test
    @DisplayName("본사는 매장이 없어도 되고, 매장 없는 점주·직원은 거절한다")
    void storeIsRequiredExceptHq() {
        assertThat(ToolContext.from(login("ROLE_ADMIN", true), null, null).storeId()).isNull();
        assertRejected(login("ROLE_OWNER", false), ErrorCode.STORE_REQUIRED);
        assertRejected(login("ROLE_EMPLOYEE", false), ErrorCode.STORE_REQUIRED);
    }

    @Test
    @DisplayName("가입 중인 손님은 직원으로 넘겨짚지 않고 거절한다")
    void guestIsRejected() {
        assertRejected(login("ROLE_GUEST", true), ErrorCode.FORBIDDEN);
    }
}
