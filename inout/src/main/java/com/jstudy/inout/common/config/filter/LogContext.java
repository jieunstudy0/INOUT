package com.jstudy.inout.common.config.filter;

import org.slf4j.MDC;

import com.jstudy.inout.common.auth.dto.CustomUserDetails;
import com.jstudy.inout.common.auth.entity.User;

/**
 * 요청마다 쓰는 로그 메모(MDC)에 로그인한 사용자 번호와 매장 번호를 적는다.
 * 적어 두면 그 요청을 처리하는 동안 찍히는 모든 로그 줄에 {@code u=17 s=2}처럼 붙는다 (logback-spring.xml).
 *
 * <p>이메일·이름 같은 개인정보는 적지 않고 번호만 적는다. 누구인지는 본사 사용자 목록에서 번호로 찾는다.
 * 요청이 끝나면 {@link MdcLoggingFilter}가 메모를 모두 비운다.
 */
public final class LogContext {

    public static final String USER_ID = "userId";
    public static final String STORE_ID = "storeId";

    private LogContext() {
    }

    public static void putUser(Object principal) {
        if (!(principal instanceof CustomUserDetails details) || details.getUser() == null) {
            return;
        }
        User user = details.getUser();
        if (user.getId() != null) {
            MDC.put(USER_ID, String.valueOf(user.getId()));
        }
        // 매장은 필요할 때 읽도록(LAZY) 되어 있지만, 번호만 물으면 DB에서 매장을 읽지 않는다
        if (user.getStore() != null && user.getStore().getId() != null) {
            MDC.put(STORE_ID, String.valueOf(user.getStore().getId()));
        }
    }
}
