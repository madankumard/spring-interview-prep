package com.shoplite.product.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.*;

@Documented
@Constraint(validatedBy = {NoHtmlValidator.class})
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface NoHtml {

    String message() default "must not contain HTML characters < or >";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
