package dev.turboism.kernel.logging;

import dev.turboism.sdk.diagnostics.DiagnosticReport;
import java.time.Instant;
import java.util.List;

/**
 * Minimal empty {@link DiagnosticReport} snapshot supplied to plugins during context construction.
 *
 * @param createdAt timestamp at which the report was created
 */
public record KernelDiagnosticReport(Instant createdAt) implements DiagnosticReport {

    /** Creates a diagnostic report stamped with {@link Instant#now()}. */
    public KernelDiagnosticReport() {
        this(Instant.now());
    }

    @Override
    public List<Problem> problems() {
        return List.of();
    }
}
