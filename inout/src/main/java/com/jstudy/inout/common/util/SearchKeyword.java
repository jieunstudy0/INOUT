package com.jstudy.inout.common.util;

import org.springframework.util.StringUtils;

/**
 * 목록 검색어. 번호로도, 글자 일부로도 찾는다. 검색어가 비면 세 값이 모두 null이고 조건을 쓰지 않는다.
 *
 * @param text    앞뒤 공백을 뺀 소문자 검색어
 * @param id      "#1907"·"1907" → 1907. 숫자가 아니거나 너무 길면 null (번호로는 찾지 않음)
 * @param pattern LIKE 패턴. %와 _가 글자 그대로 찾히도록 !로 막아 두었으니 쿼리에 ESCAPE '!'를 붙인다
 */
public record SearchKeyword(String text, Long id, String pattern) {

    public static SearchKeyword of(String raw) {
        if (!StringUtils.hasText(raw)) {
            return new SearchKeyword(null, null, null);
        }
        String text = raw.trim().toLowerCase();
        String escaped = text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return new SearchKeyword(text, idOf(text), "%" + escaped + "%");
    }

    public boolean isEmpty() {
        return text == null;
    }

    /** 이미 읽어 둔 값을 거를 때: 글자 일부가 들어 있는가 */
    public boolean in(String value) {
        return value != null && value.toLowerCase().contains(text);
    }

    private static Long idOf(String text) {
        String digits = text.startsWith("#") ? text.substring(1).trim() : text;
        if (digits.isEmpty() || digits.length() > 18 || !digits.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return null;
        }
        return Long.parseLong(digits);
    }
}
