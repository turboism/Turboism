package dev.turboism.bootstrap.installer.archive;

import dev.turboism.adapter.cubism.archive.DocumentArchiveHostProfile;
import dev.turboism.adapter.cubism.archive.DocumentFormatCheckTransformer;
import dev.turboism.adapter.cubism.archive.NativeDocumentArchiveBridge;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.PremainLifecycleHookSession;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Owns the exact-artifact, premain-only document format-check hook ({@code .tcmo3}/{@code .tcan3})
 * and its lifecycle session.
 *
 * <p>Uses {@link PremainLifecycleHookSession} to verify exact owner, loader, and artifact identity,
 * enforce {@link DocumentFormatCheckTransformer}'s {@code BytecodeContractTable} checks, retransform
 * an already-loaded owner if present, and restore clean bytecode on close.</p>
 */
public final class VerifiedDocumentFormatCheckHookInstaller implements AutoCloseable {

    static final String TARGET_ALREADY_LOADED_TWICE = "DOCUMENT_ARCHIVE_FORMAT_TARGET_DUPLICATE";
    static final String TARGET_LOADER_MISMATCH = "DOCUMENT_ARCHIVE_FORMAT_LOADER_MISMATCH";
    static final String TARGET_UNMODIFIABLE = "DOCUMENT_ARCHIVE_FORMAT_TARGET_UNMODIFIABLE";
    static final String TARGET_ENUMERATION_FAILED = "DOCUMENT_ARCHIVE_FORMAT_OWNER_ENUMERATION_FAILED";
    static final String TRANSFORM_DELTA_MISMATCH = "DOCUMENT_ARCHIVE_FORMAT_TRANSFORM_DELTA_MISMATCH";

    private static final PremainLifecycleHookSession.Labels LABELS = new PremainLifecycleHookSession.Labels(
            "Document format check",
            "document format checker",
            NativeDocumentArchiveBridge.class,
            TARGET_ALREADY_LOADED_TWICE,
            TARGET_LOADER_MISMATCH,
            TARGET_UNMODIFIABLE,
            TARGET_ENUMERATION_FAILED,
            TRANSFORM_DELTA_MISMATCH);

    private final DocumentFormatCheckTransformer transformer;
    private final PremainLifecycleHookSession session;

    /**
     * Creates a new verified document format-check hook installer.
     *
     * @param instrumentation active JVM instrumentation
     * @param attachmentMode agent attachment mode (must be {@link AttachmentMode#PREMAIN})
     * @param hostClassLoader expected Cubism host class loader
     * @param profile reviewed document archive host profile
     * @param expectedArtifact expected verified Cubism host artifact path
     * @param bindBridge callback invoked before transformer registration
     * @param unbindBridge callback invoked after transformer teardown
     */
    public VerifiedDocumentFormatCheckHookInstaller(
            final Instrumentation instrumentation,
            final AttachmentMode attachmentMode,
            final ClassLoader hostClassLoader,
            final DocumentArchiveHostProfile profile,
            final Path expectedArtifact,
            final Runnable bindBridge,
            final Runnable unbindBridge) {
        this(
                instrumentation,
                attachmentMode,
                hostClassLoader,
                profile,
                expectedArtifact,
                bindBridge,
                unbindBridge,
                null);
    }

    /**
     * Creates a new verified document format-check hook installer with an optional loaded-class index.
     *
     * @param instrumentation active JVM instrumentation
     * @param attachmentMode agent attachment mode (must be {@link AttachmentMode#PREMAIN})
     * @param hostClassLoader expected Cubism host class loader
     * @param profile reviewed document archive host profile
     * @param expectedArtifact expected verified Cubism host artifact path
     * @param bindBridge callback invoked before transformer registration
     * @param unbindBridge callback invoked after transformer teardown
     * @param loadedClasses shared loaded-class snapshot for this install phase, or {@code null}
     */
    public VerifiedDocumentFormatCheckHookInstaller(
            final Instrumentation instrumentation,
            final AttachmentMode attachmentMode,
            final ClassLoader hostClassLoader,
            final DocumentArchiveHostProfile profile,
            final Path expectedArtifact,
            final Runnable bindBridge,
            final Runnable unbindBridge,
            final LoadedClassIndex loadedClasses) {
        this.transformer = new DocumentFormatCheckTransformer(
                Objects.requireNonNull(profile, "profile"),
                Objects.requireNonNull(hostClassLoader, "hostClassLoader"),
                Objects.requireNonNull(expectedArtifact, "expectedArtifact"),
                message -> RuntimeDiagnostics.debug("document-archive", message));
        this.session = new PremainLifecycleHookSession(
                instrumentation,
                attachmentMode,
                hostClassLoader,
                transformer,
                List.of(profile.formatCheckOwner()),
                transformer::resetTransformedCount,
                transformer::transformedCount,
                bindBridge,
                unbindBridge,
                loadedClasses,
                LABELS);
    }

    /**
     * Returns the exact reviewed owner internal name this hook targets.
     *
     * @return target owner internal name
     */
    public String targetClassName() {
        return transformer.targetClassName();
    }

    /** Installs the bridge and transformer, then retransforms the owner if already loaded. */
    public void install() {
        session.install();
    }

    /**
     * Returns the latest fail-closed transformation outcome for this hook.
     *
     * @return latest transformation outcome
     */
    public DocumentFormatCheckTransformer.Outcome transformOutcome() {
        return transformer.outcome();
    }

    @Override
    public void close() {
        transformer.deactivate();
        session.close();
    }
}
