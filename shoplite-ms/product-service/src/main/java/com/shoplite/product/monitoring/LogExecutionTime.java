package com.shoplite.product.monitoring;

import java.lang.annotation.*;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface LogExecutionTime {

    /** Log a WARN when the call takes longer than this many milliseconds. */
    long warnAboveMs() default 500;
}
