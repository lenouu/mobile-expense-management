package com.expensemanagement.backend.UserManagement.Dtos.DtoRequests;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

/**
 * BCrypt hashes at most 72 bytes and refuses anything longer. The limit is in bytes, not
 * characters (an accented letter takes two), so {@code @Size} cannot express it.
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = HashablePassword.Validator.class)
public @interface HashablePassword
{
    int MAX_BYTES = 72;

    String message() default "Password is too long (72 characters at most, fewer with accents)";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<HashablePassword, String>
    {
        @Override
        public boolean isValid(String password, ConstraintValidatorContext context)
        {
            return password == null || password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
        }
    }
}
