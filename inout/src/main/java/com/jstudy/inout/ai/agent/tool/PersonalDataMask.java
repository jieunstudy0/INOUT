package com.jstudy.inout.ai.agent.tool;

import java.util.regex.Pattern;

/**
 * 외부 AI로 보내기 전에 글에 섞인 전화번호·이메일을 가린다.
 * 도구가 먼저 빼고 보내는 것이 원칙이고, 이것은 문의 본문처럼 사람이 쓴 글에 남은 것을 막는 마지막 확인이다.
 * 주소는 모양이 일정하지 않아 여기서 찾지 못한다 — 도구가 넣지 않아야 한다.
 */
final class PersonalDataMask {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+");
    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\d-])(?:(?:\\+82[- ]?|0)1[016789][-. ]?\\d{3,4}[-. ]?\\d{4}|0\\d{1,2}[-. ]\\d{3,4}[-. ]\\d{4})(?![\\d-])");

    private PersonalDataMask() {
    }

    static String mask(String text) {
        return PHONE.matcher(EMAIL.matcher(text).replaceAll("(이메일 가림)")).replaceAll("(전화번호 가림)");
    }
}
