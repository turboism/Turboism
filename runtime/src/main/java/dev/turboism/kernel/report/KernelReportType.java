package dev.turboism.kernel.report;

/**
 * The closed set of documents a preview run emits, each bound to a fixed file name inside the
 * preview state directory.
 *
 * <p>A complete run writes every constant: validation of a report set treats a missing file as a
 * failure rather than as an empty report.
 */
public enum KernelReportType {
    /** Overall preview runtime environment and host summary report. */
    PREVIEW_RUNTIME("preview-runtime-report.json"),
    /** Plugin discovery and load outcome report. */
    PLUGIN_LOAD("plugin-load-report.json"),
    /** Capability verification and admission report. */
    CAPABILITY("capability-report.json"),
    /** Internationalization catalog and fallback diagnostic report. */
    I18N("i18n-report.json");

    private final String fileName;

    KernelReportType(final String fileName) {
        this.fileName = fileName;
    }

    /**
     * @return the fixed file name this report is written to and read back from, relative to the
     *     preview state directory; part of the on-disk contract and not configurable
     */
    public String fileName() {
        return fileName;
    }
}
