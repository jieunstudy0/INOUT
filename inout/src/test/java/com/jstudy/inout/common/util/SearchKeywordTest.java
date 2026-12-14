package com.jstudy.inout.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SearchKeywordTest {

    @Test
    @DisplayName("번호는 #이 있어도 없어도 같고, 글자가 섞이거나 너무 길면 번호로 찾지 않는다")
    void id() {
        assertThat(SearchKeyword.of(" #1907 ").id()).isEqualTo(1907L);
        assertThat(SearchKeyword.of("1907").id()).isEqualTo(1907L);
        assertThat(SearchKeyword.of("1907호").id()).isNull();
        assertThat(SearchKeyword.of("#").id()).isNull();
        assertThat(SearchKeyword.of("9".repeat(30)).id()).isNull();
    }

    @Test
    @DisplayName("%와 _는 아무 글자가 아니라 그 글자로 찾고, 빈 검색어는 조건을 쓰지 않는다")
    void pattern() {
        assertThat(SearchKeyword.of(" Milk_50%! ").pattern()).isEqualTo("%milk!_50!%!!%");
        assertThat(SearchKeyword.of("  ")).isEqualTo(new SearchKeyword(null, null, null)).matches(SearchKeyword::isEmpty);
        assertThat(SearchKeyword.of("milk").in("Oat MILK")).isTrue();
        assertThat(SearchKeyword.of("milk").in(null)).isFalse();
    }
}
