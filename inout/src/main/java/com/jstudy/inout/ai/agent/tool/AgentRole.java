package com.jstudy.inout.ai.agent.tool;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.GrantedAuthority;

/** 어시스턴트를 쓰는 사람의 역할. 로그인 정보(권한 목록)에서만 정한다. */
public enum AgentRole {
    ADMIN, OWNER, EMPLOYEE;

    /** 세 역할이 아니면(가입 중인 손님 등) 직원으로 넘겨짚지 않고 거절한다 */
    public static AgentRole from(Collection<? extends GrantedAuthority> authorities) {
        Set<String> names = authorities.stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
        for (AgentRole role : values()) {
            if (names.contains("ROLE_" + role.name())) {
                return role;
            }
        }
        throw new InoutException(ErrorCode.FORBIDDEN);
    }
}
