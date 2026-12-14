package com.jstudy.inout.ai.agent.tool;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 로그인한 사람과 지금 보는 화면. 매장은 로그인 정보에서만 정한다.
 *
 * @param storeId     본사는 null
 * @param currentPath 화면이 보낸 현재 경로. 힌트일 뿐 권한을 주지 않는다
 * @param pageParams  현재 경로의 번호들 (예: orderId → 431). 숫자만 남긴다
 */
public record ToolContext(Long userId, AgentRole role, Long storeId, String storeName,
                          String currentPath, Map<String, String> pageParams) {

    public static ToolContext from(CustomUserDetails principal, String currentPath, Map<String, String> pageParams) {
        AgentRole role = AgentRole.from(principal.getAuthorities());
        Store store = principal.getUser().getStore();
        if (role != AgentRole.ADMIN && store == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED);
        }
        boolean hq = role == AgentRole.ADMIN;
        return new ToolContext(principal.getUser().getId(), role,
                hq ? null : store.getId(), hq ? null : store.getName(), currentPath, numbersOnly(pageParams));
    }

    private static Map<String, String> numbersOnly(Map<String, String> params) {
        if (params == null) {
            return Map.of();
        }
        return params.entrySet().stream()
                .filter(e -> e.getKey() != null && e.getValue() != null && e.getValue().matches("\\d{1,18}"))
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
