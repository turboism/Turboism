package dev.turboism.kernel.report;

import java.util.Objects;

/**
 * Raised when a preview report document violates the report contract.
 *
 * <p>Every instance carries a non-blank, machine-readable {@link #code()} alongside the human
 * message, so callers and tests can assert on the specific violation rather than matching text.
 * Unchecked because a malformed report is a defect in whatever produced it, not a condition
 * callers are expected to recover from.
 */
public final class KernelReportValidationException extends RuntimeException {

    /** Machine-readable identifier of the violated report contract rule. */
    private final String code;

    /**
     * Creates a validation exception with a machine-readable violation code and detail message.
     *
     * @param code non-blank machine-readable violation code
     * @param message human-readable explanation of the contract violation
     */
    public KernelReportValidationException(final String code, final String message) {
        super(Objects.requireNonNull(message, "message"));
        this.code = requireCode(code);
    }

    /**
     * Creates a validation exception with a machine-readable violation code, detail message, and cause.
     *
     * @param code non-blank machine-readable violation code
     * @param message human-readable explanation of the contract violation
     * @param cause underlying exception that triggered the validation failure, or {@code null}
     */
    public KernelReportValidationException(final String code, final String message, final Throwable cause) {
        super(Objects.requireNonNull(message, "message"), cause);
        this.code = requireCode(code);
    }

    /**
     * @return the stable machine-readable identifier of the violated rule; never blank, and the
     *     value callers should branch or assert on instead of the message text
     */
    public String code() {
        return code;
    }

    private static String requireCode(final String value) {
        Objects.requireNonNull(value, "code");
        if (value.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        return value;
    }
}
