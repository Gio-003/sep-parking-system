package com.example.acquirer_bank.common.util;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** PAN mora imati 13-19 cifara i proći Lunovu proveru (vidi {@link LuhnValidator}). */
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidPan.Validator.class)
public @interface ValidPan {

    String message() default "Broj kartice nije ispravan";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ValidPan, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return LuhnValidator.isValid(value);
        }
    }
}
