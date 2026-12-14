package com.example.acquirer_bank.common.util;

import com.example.acquirer_bank.model.CardBrand;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * PAN mora imati 13-19 cifara, proći Lunovu proveru (vidi {@link LuhnValidator}) i pripadati
 * kartičnoj šemi koju banka prihvata (vidi {@link CardBrand}: Visa, Mastercard, DinaCard).
 * <p>
 * Obe provere su sintaksne, pa greška daje 400 i ne troši jedini pokušaj plaćanja.
 */
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValidPan.Validator.class)
public @interface ValidPan {

    String UNSUPPORTED_BRAND_MESSAGE = "Kartica nije podržana";

    String message() default "Broj kartice nije ispravan";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ValidPan, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            if (!LuhnValidator.isValid(value)) {
                return false; // podrazumevana poruka: "Broj kartice nije ispravan"
            }
            if (CardBrand.detect(LuhnValidator.normalize(value)).isEmpty()) {
                // Ovo je poruka koja se prikazuje kada kartica nije podržana
                context.disableDefaultConstraintViolation();
                context.buildConstraintViolationWithTemplate(UNSUPPORTED_BRAND_MESSAGE)
                        .addConstraintViolation();
                return false;
            }
            return true;
        }
    }
}
