package com.jstudy.inout.common.auth.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;

/**
 * 입사일로 쓸 수 있는 날짜: 1950년부터 오늘에서 1년 뒤까지 (입사 예정일을 미리 적을 수 있다).
 * 연도를 잘못 눌러 재직일이 엉뚱하게 나오는 것을 막는다. 비어 있는 것은 여기서 따지지 않는다.
 */
@Constraint(validatedBy = HireDate.Validator.class)
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface HireDate {

    String message() default "입사일을 다시 확인해 주세요. 입사 예정이면 1년 안의 날짜까지 적을 수 있습니다.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<HireDate, LocalDate> {

        private static final LocalDate EARLIEST = LocalDate.of(1950, 1, 1);

        @Override
        public boolean isValid(LocalDate date, ConstraintValidatorContext context) {
            return date == null || (!date.isBefore(EARLIEST) && !date.isAfter(LocalDate.now().plusYears(1)));
        }
    }
}
