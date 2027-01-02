package dev.turboism.exportsettings.orchestration;

/**
 * Composed host operations port required by protected-export orchestration, census, and preflight.
 *
 * <p>Aggregates the four role-specific narrow ports ({@link ProtectedExportDocumentSessionPort},
 * {@link ProtectedExportModelGraphPort}, {@link ProtectedExportSettingsPort}, and
 * {@link ProtectedExportSurfacePort}) so callers may depend on minimal slices while test doubles
 * and host adapters can implement the unified contract.</p>
 */
public interface ProtectedExportHostPort
        extends ProtectedExportDocumentSessionPort,
                ProtectedExportModelGraphPort,
                ProtectedExportSettingsPort,
                ProtectedExportSurfacePort {}
