package dev.turboism.core.event.failure;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Declares a stable failure boundary for an intercepted plugin callback. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface FailureBoundary {

    /**
     * Stable operation identifier used by advice and structured diagnostics.
     *
     * @return the value
     */
    String value();
}
