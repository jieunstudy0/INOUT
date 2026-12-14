package com.jstudy.inout.common.auth.entity;

/**
 * 직원 계정 상태 (HR).
 * ACTIVE(재직)만 로그인 허용.
 * PENDING은 이메일로 가입만 하고 본사 [가입 승인]을 기다리는 상태다 (역할·매장·재직 상태가 아직 정해지지 않음).
 */
public enum UserStatus {
    ACTIVE,    // 재직
    ON_LEAVE,  // 휴직 (구 LEAVE)
    RESIGNED,  // 퇴사
    PENDING;   // 가입 승인 대기

    /** 로그인 가능 여부 — ACTIVE만 허용 */
    public boolean allowsLogin() {
        return this == ACTIVE;
    }

    /**
     * API/필터 문자열 파싱. 구버전 {@code LEAVE}는 {@code ON_LEAVE}로 매핑.
     */
    public static UserStatus fromApi(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        if ("LEAVE".equalsIgnoreCase(value)) {
            return ON_LEAVE;
        }
        return UserStatus.valueOf(value.toUpperCase());
    }
}
