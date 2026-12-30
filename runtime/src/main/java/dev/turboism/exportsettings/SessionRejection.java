package dev.turboism.exportsettings;

import dev.turboism.exportsettings.orchestration.OrchestrationRejection;
import dev.turboism.exportsettings.orchestration.SourceFileMetadata;
import java.io.IOException;

/**
 * Bounded rejection carrying a stable failure identity for one armed protected-export
 * session: the {@code protected-export.*} key the terminal report publishes plus an
 * optional bounded diagnostic detail.
 *
 * <p>Thrown from anywhere in the session — the orchestrator's phases and the
 * {@link ProtectedExportModelCensus} drift checks alike — and unwrapped unchanged
 * across the EDT boundary, so the failure identity a caller sees never depends on
 * which thread observed the fault first. The stack trace is deliberately unused;
 * only the key and the detail are published.</p>
 */
final class SessionRejection extends OrchestrationRejection {

    final String failureKey;
    final String detail;

    SessionRejection(final String failureKey) {
        this(failureKey, null);
    }

    SessionRejection(final String failureKey, final String detail) {
        super(failureKey, detail);
        this.failureKey = failureKey;
        this.detail = detail;
    }

    /**
     * Bounded detail for a failed publish: the primary IOException plus up to
     * four suppressed diagnostics. A suppressed {@link
     * ProtectedExportStaging.RetainedRecoveryException} is instead emitted as
     * {@code recovery-path:} with the path verbatim — the recovery location must
     * stay complete to be usable and is never displaced by the suppressed cap.
     */
    static String describePublishFailure(final IOException failure) {
        final StringBuilder detail = new StringBuilder(SourceFileMetadata.describe(failure));
        int reported = 0;
        int omitted = 0;
        for (final Throwable entry : failure.getSuppressed()) {
            if (entry instanceof ProtectedExportStaging.RetainedRecoveryException retained) {
                detail.append(" | recovery-path: ").append(retained.retainedPath());
            } else if (reported < 4) {
                reported++;
                detail.append(" | suppressed: ").append(SourceFileMetadata.describe(entry));
            } else {
                omitted++;
            }
        }
        if (omitted > 0) {
            detail.append(" | +").append(omitted).append(" more suppressed");
        }
        return detail.toString();
    }
}
