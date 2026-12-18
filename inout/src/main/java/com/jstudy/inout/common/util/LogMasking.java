package com.jstudy.inout.common.util;

/**
 * 로그에 개인정보를 그대로 남기지 않도록 가린다.
 * 로그인 전처럼 사용자 번호를 아직 모를 때만 쓰고, 번호를 알면 번호를 남긴다.
 */
public final class LogMasking {

    private LogMasking() {
    }

    /**
     * 이메일의 아이디 부분을 앞 두 글자만 남기고 가린다. 도메인은 남긴다.
     * {@code admin1@test.com → ad***@test.com}, {@code a@b.com → a***@b.com}
     */
    public static String email(String email) {
        if (email == null || email.isBlank()) {
            return "(없음)";
        }
        String value = email.strip();
        int at = value.indexOf('@');
        if (at <= 0) {
            // 이메일 모양이 아니면 입력값이 무엇이든 남기지 않는다
            return "***";
        }
        String local = value.substring(0, at);
        String keep = local.length() <= 2 ? local.substring(0, 1) : local.substring(0, 2);
        return keep + "***" + value.substring(at);
    }
}
