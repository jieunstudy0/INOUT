package com.jstudy.inout.common.auth.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.ReportAsSingleViolation;
import jakarta.validation.constraints.Pattern;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 새로 정하는 비밀번호 규칙: 8~64자, 영문·숫자·특수문자만 (공백·한글 불가).
 * 회원가입, 점주의 직원 등록, 내 정보 변경, 재설정이 모두 이 규칙 하나를 쓴다. 로그인과 "현재 비밀번호"에는 붙이지 않는다
 * (예전 규칙으로 만든 짧은 비밀번호도 계속 로그인할 수 있어야 한다).
 * 한글을 막는 이유: BCrypt는 72바이트까지만 쓰는데 한글은 한 글자가 3바이트다.
 */
@Pattern(regexp = "^[\\x21-\\x7E]{8,64}$")
@ReportAsSingleViolation
@Constraint(validatedBy = {})
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface NewPassword {

    String message() default "비밀번호는 8~64자의 영문·숫자·특수문자로 입력해 주세요. (공백·한글 불가)";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
