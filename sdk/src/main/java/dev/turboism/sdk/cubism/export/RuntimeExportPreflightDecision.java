package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;

/**
 * Overall admission decision emitted by {@link RuntimeExportPreflightEngine}.
 */
@CubismEditor
public enum RuntimeExportPreflightDecision {
    /** No blocking errors were detected; export may proceed to planning and execution. */
    READY("ready"),
    /** One or more blocking errors were detected; issues should be resolved before export. */
    BLOCKED("blocked");

    private final String id;

    RuntimeExportPreflightDecision(final String id) {
        this.id = id;
    }

    /**
     * Returns the stable lowercase wire identifier ({@code "ready"} or {@code "blocked"}).
     *
     * @return the lowercase decision identifier
     */
    public String id() {
        return id;
    }
}
