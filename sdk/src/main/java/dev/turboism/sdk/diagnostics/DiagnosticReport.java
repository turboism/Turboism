package dev.turboism.sdk.diagnostics;

import java.time.Instant;
import java.util.List;

/**
 * Public diagnostic report view.
 */
public interface DiagnosticReport {

    /**
     * Returns when this report was produced.
     *
     * @return the resulting {@code Instant}
     */
    Instant createdAt();

    /**
     * Returns the problems recorded in this report, in emission order.
     *
     * @return the problems
     */
    List<Problem> problems();

    /** One reported problem entry. */
    interface Problem {
        /**
         * Returns the stable machine-readable problem code.
         *
         * @return the code
         */
        String code();

        /**
         * Returns the human-readable problem description.
         *
         * @return the message
         */
        String message();

        /**
         * Returns the path or location the problem refers to.
         *
         * @return the path
         */
        String path();

        /**
         * Returns how severe this problem is.
         *
         * @return the severity
         */
        Severity severity();
    }

    /** Severity classification of a reported problem. */
    enum Severity {
        /** Error option. */
        ERROR,
        /** Warning option. */
        WARNING,
        /** Info option. */
        INFO
    }
}
