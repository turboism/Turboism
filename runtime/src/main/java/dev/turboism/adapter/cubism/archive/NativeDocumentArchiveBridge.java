package dev.turboism.adapter.cubism.archive;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import java.io.File;
import java.util.Objects;

/**
 * Fail-closed static bridge shared between the bytecode format-check/save transformers and the live
 * {@link RuntimeDocumentArchiveService}.
 */
public final class NativeDocumentArchiveBridge {

    private static volatile RuntimeDocumentArchiveService service = new RuntimeDocumentArchiveService();

    private NativeDocumentArchiveBridge() {}

    /**
     * Returns the active runtime document archive service.
     *
     * @return active runtime document archive service
     */
    public static RuntimeDocumentArchiveService service() {
        return service;
    }

    /**
     * Installs a specific service instance for the active runtime session.
     *
     * @param archiveService runtime document archive service to install
     */
    public static void install(final RuntimeDocumentArchiveService archiveService) {
        service = Objects.requireNonNull(archiveService, "archiveService");
    }

    /** Resets the bridge to a fresh default service instance (intended for tests). */
    public static void reset() {
        service = new RuntimeDocumentArchiveService();
    }

    /**
     * Applies updated settings immediately to the active service.
     *
     * @param settings updated document archive settings
     */
    public static void applySettings(final DocumentArchiveSettings settings) {
        service.applySettings(settings);
    }

    /**
     * Returns {@code true} when {@code file} is a standalone model or animation archive ({@code .tcmo3}/{@code .tcan3}).
     *
     * @param file candidate file
     * @return {@code true} when {@code file} is a standalone project archive
     */
    public static boolean isStandaloneProjectFile(final File file) {
        return DocumentArchiveFormat.isStandaloneProjectFile(file);
    }

    /**
     * Returns {@code true} when {@code file} is a standalone model archive ({@code .tcmo3}).
     *
     * @param file candidate file
     * @return {@code true} when {@code file} is a standalone model archive
     */
    public static boolean isStandaloneModelFile(final File file) {
        return DocumentArchiveFormat.isStandaloneModelFile(file);
    }

    /**
     * Returns {@code true} when {@code file} is a standalone animation archive ({@code .tcan3}).
     *
     * @param file candidate file
     * @return {@code true} when {@code file} is a standalone animation archive
     */
    public static boolean isStandaloneAnimationFile(final File file) {
        return DocumentArchiveFormat.isStandaloneAnimationFile(file);
    }

    /**
     * Bytecode ingress invoked immediately before {@code ArchiveWriter.write(File)} inside
     * {@code UUSerialize.serializeToFile}. Appends staged {@code turboism/<namespace>.json}
     * entries for the document being saved directly into the live host {@code ArchiveWriter}.
     *
     * <p>Fails open for non-fatal runtime errors so Cubism's native CAFF save never aborts.</p>
     *
     * @param archiveWriter live host {@code com.live2d.serialize.archiver.ArchiveWriter} instance
     * @param targetFile destination project file passed to {@code ArchiveWriter.write(File)}
     */
    public static void beforeArchiveWrite(final Object archiveWriter, final File targetFile) {
        if (archiveWriter == null) {
            return;
        }
        try {
            service.beforeHostArchiveWrite(archiveWriter, targetFile == null ? null : targetFile.toPath());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    "document-archive",
                    "Failed to append Turboism extension entries before native ArchiveWriter.write"
                            + " (target=" + (targetFile == null ? "null" : targetFile.getName())
                            + ", error=" + failure.getClass().getName() + ": " + failure.getMessage() + ")");
        }
    }
}
