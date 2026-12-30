package com.datasoft.uir.auth;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

/** At least 10 characters, one capital letter and one number, and not longer than bcrypt can read (9.2). */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = GoodPassword.Check.class)
public @interface GoodPassword {

    String message() default "Please use at least 10 characters, one capital letter and one number.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Check implements ConstraintValidator<GoodPassword, String> {

        @Override
        public boolean isValid(String password, ConstraintValidatorContext context) {
            if (password == null) {
                return false;
            }
            if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
                context.disableDefaultConstraintViolation();
                context.buildConstraintViolationWithTemplate("This password is too long.").addConstraintViolation();
                return false;
            }
            return password.codePointCount(0, password.length()) >= 10 && password.codePoints().anyMatch(Character::isUpperCase)
                    && password.chars().anyMatch(letter -> letter >= '0' && letter <= '9');
        }
    }
}
