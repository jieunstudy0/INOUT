package com.jstudy.inout.common.auth.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DtoValidationTest {

    private static Validator validator;

    @BeforeAll
    static void setUp() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @Test
    @DisplayName("UserLogin DTO - 이메일이나 비밀번호가 비어있으면 검증에 실패한다")
    void userLoginValidation() {
        // given
        UserLogin login = UserLogin.builder()
                .email("") 
                .password("   ") 
                .build();

        // when
        Set<ConstraintViolation<UserLogin>> violations = validator.validate(login);

        // then
        assertThat(violations).hasSizeGreaterThanOrEqualTo(2);
        assertThat(violations).extracting(ConstraintViolation::getMessage)
                .contains("이메일 항목은 필수입니다.", "비밀번호 항목은 필수입니다.");
    }

    @Test
    @DisplayName("UserInput DTO - 이메일 형식이 틀리거나 비밀번호가 8자 미만이면, 역할·인증·동의가 없으면 검증에 실패한다")
    void userInputValidation() {
        // given
        UserInput input = UserInput.builder()
                .email("wrong-email-format") 
                .password("123")
                .name("홍길동")
                .confirmPassword("123")
                .phone("010-1234-5678")
                .storeId(1L)
                .build();

        // when
        Set<ConstraintViolation<UserInput>> violations = validator.validate(input);

        // then
        assertThat(violations).extracting(ConstraintViolation::getMessage)
                .contains(
                        "이메일 형식에 맞게 입력해 주세요.",
                        "비밀번호는 8~64자의 영문·숫자·특수문자로 입력해 주세요. (공백·한글 불가)",
                        "역할을 골라 주세요.",
                        "이메일 인증을 해 주세요.",
                        "개인정보 수집·이용에 동의해 주세요.",
                        "생년월일은 필수 항목입니다."
                );
    }

    @Test
    @DisplayName("새 비밀번호 규칙은 8~64자이고 공백·한글은 안 된다. 가입·직원 등록·내 정보·재설정이 같은 규칙을 쓴다")
    void newPasswordRule() {
        String rule = "비밀번호는 8~64자의 영문·숫자·특수문자로 입력해 주세요. (공백·한글 불가)";
        java.util.function.Function<String, Boolean> ok = pw -> validator
                .validate(new com.jstudy.inout.common.auth.dto.UserInputPassword("old", pw)).isEmpty();
        assertThat(ok.apply("abc1234")).isFalse();
        assertThat(ok.apply("abcd1234")).isTrue();
        assertThat(ok.apply("a".repeat(64))).isTrue();
        assertThat(ok.apply("a".repeat(65))).isFalse();
        assertThat(ok.apply("abcd 1234")).isFalse();
        assertThat(ok.apply("비밀번호비밀번호")).isFalse();

        assertThat(validator.validate(com.jstudy.inout.common.auth.dto.OwnerUserDto.CreateRequest.builder().password("abc1234").build()))
                .extracting(ConstraintViolation::getMessage).contains(rule);
        assertThat(validator.validate(com.jstudy.inout.common.auth.dto.PasswordResetCompleteRequest.builder().newPassword("abc1234").build()))
                .extracting(ConstraintViolation::getMessage).contains(rule);
        assertThat(validator.validate(UserInput.builder().password("abc1234").build()))
                .extracting(ConstraintViolation::getMessage).contains(rule);
    }

    @Test
    @DisplayName("입사일은 1950년부터 오늘에서 1년 뒤까지. 비어 있는 것은 이 규칙이 따지지 않는다")
    void hireDateRule() {
        java.util.function.Predicate<java.time.LocalDate> ok = d -> validator.validate(UserInput.builder().hireDate(d).build()).stream()
                .noneMatch(v -> v.getPropertyPath().toString().equals("hireDate"));
        java.time.LocalDate today = java.time.LocalDate.now();
        assertThat(ok.test(null)).isTrue();
        assertThat(ok.test(today.plusYears(1))).isTrue();
        assertThat(ok.test(today.plusYears(1).plusDays(1))).isFalse();
        assertThat(ok.test(java.time.LocalDate.of(1950, 1, 1))).isTrue();
        assertThat(ok.test(java.time.LocalDate.of(1949, 12, 31))).isFalse();
    }
}
