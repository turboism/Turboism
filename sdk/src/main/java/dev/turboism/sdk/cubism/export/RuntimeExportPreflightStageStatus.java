package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;

/**
 * Outcome status of one stage in a {@link RuntimeExportPreflightReport}.
 */
@CubismEditor
public enum RuntimeExportPreflightStageStatus {
    /** The stage ran and found no blocking errors. */
    PASSED("passed"),
    /** The stage ran and found one or more blocking errors. */
    BLOCKED("blocked"),
    /** The stage was skipped because it was excluded by options or had no applicable source assets. */
    SKIPPED("skipped");

    private final String id;

    RuntimeExportPreflightStageStatus(final String id) {
        this.id = id;
    }

    /**
     * Returns the stable lowercase wire identifier ({@code "passed"}, {@code "blocked"}, or {@code "skipped"}).
     *
     * @return the lowercase status identifier
     */
    public String id() {
        return id;
    }
}
