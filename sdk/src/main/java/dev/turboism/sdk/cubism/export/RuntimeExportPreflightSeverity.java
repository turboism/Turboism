package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;

/**
 * Severity classification for one {@link RuntimeExportPreflightIssue}.
 */
@CubismEditor
public enum RuntimeExportPreflightSeverity {
    /** Blocking issue that causes {@link RuntimeExportPreflightDecision#BLOCKED}. */
    ERROR("error"),
    /** Non-blocking diagnostic warning that may affect runtime behavior or fidelity. */
    WARNING("warning"),
    /** Informational observation recorded during preflight evaluation. */
    INFO("info");

    private final String id;

    RuntimeExportPreflightSeverity(final String id) {
        this.id = id;
    }

    /**
     * Returns the stable lowercase wire identifier ({@code "error"}, {@code "warning"}, or {@code "info"}).
     *
     * @return the lowercase severity identifier
     */
    public String id() {
        return id;
    }
}
