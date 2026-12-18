package com.jstudy.inout.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LogMaskingTest {

    @Test
    @DisplayName("이메일은 아이디 앞 두 글자와 도메인만 남긴다")
    void email_keepsTwoLettersAndDomain() {
        assertThat(LogMasking.email("admin1@test.com")).isEqualTo("ad***@test.com");
        assertThat(LogMasking.email("  owner1@test.com ")).isEqualTo("ow***@test.com");
    }

    @Test
    @DisplayName("아이디가 두 글자 이하면 한 글자만 남긴다")
    void email_shortLocalPart() {
        assertThat(LogMasking.email("ab@x.com")).isEqualTo("a***@x.com");
        assertThat(LogMasking.email("a@x.com")).isEqualTo("a***@x.com");
    }

    @Test
    @DisplayName("이메일 모양이 아니거나 비어 있으면 입력값을 남기지 않는다")
    void email_notAnEmail() {
        assertThat(LogMasking.email("my-password-123")).isEqualTo("***");
        assertThat(LogMasking.email("@test.com")).isEqualTo("***");
        assertThat(LogMasking.email(null)).isEqualTo("(없음)");
        assertThat(LogMasking.email(" ")).isEqualTo("(없음)");
    }
}
