package dev.turboism.exportsettings.orchestration;

/**
 * Bounded rejection carrying a stable failure identity for one armed protected-export session.
 */
public class OrchestrationRejection extends RuntimeException {
    /** Stable {@code protected-export.*} failure identity. */
    private final String failureKey;

    /** Optional bounded diagnostic detail. */
    private final String detail;

    /**
     * Creates a rejection with only a failure key.
     *
     * @param failureKey stable {@code protected-export.*} failure key
     */
    public OrchestrationRejection(final String failureKey) {
        this(failureKey, null);
    }

    /**
     * Creates a rejection with a failure key and optional bounded diagnostic detail.
     *
     * @param failureKey stable {@code protected-export.*} failure key
     * @param detail optional bounded diagnostic detail
     */
    public OrchestrationRejection(final String failureKey, final String detail) {
        super(failureKey);
        this.failureKey = failureKey;
        this.detail = detail;
    }

    /**
     * Returns the stable {@code protected-export.*} failure key.
     *
     * @return stable failure key
     */
    public String failureKey() {
        return failureKey;
    }

    /**
     * Returns the optional bounded diagnostic detail, or {@code null}.
     *
     * @return optional bounded diagnostic detail
     */
    public String detail() {
        return detail;
    }
}
