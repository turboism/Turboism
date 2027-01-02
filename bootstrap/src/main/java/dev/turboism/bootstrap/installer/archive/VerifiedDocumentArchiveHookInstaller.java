package dev.turboism.bootstrap.installer.archive;

import dev.turboism.adapter.cubism.archive.DocumentArchiveHostProfile;
import dev.turboism.adapter.cubism.archive.DocumentArchiveSaveTransformer;
import dev.turboism.adapter.cubism.archive.DocumentFormatCheckTransformer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Owns the exact-reviewed document archive extension bytecode hooks and their reversible
 * {@link VerifiedInstall} lifecycle.
 *
 * <p>Installs both {@link DocumentFormatCheckTransformer} (extending Cubism's project-file format
 * checks to recognize {@code .tcmo3}/{@code .tcan3}) and {@link DocumentArchiveSaveTransformer}
 * (appending staged {@code turboism/<namespace>.json} entries directly to Cubism's native CAFF
 * {@code ArchiveWriter} before {@code ArchiveWriter.write(File)}), retransforms already-loaded
 * target classes, and deactivates and restores original bytecode on {@link #close()}.</p>
 */
public final class VerifiedDocumentArchiveHookInstaller implements AutoCloseable {

    /** Startup policy kill-switch identifier for document archive extension hooks. */
    public static final String HOOK_ID = "cubism.document.archive-extension";

    private final DocumentFormatCheckTransformer formatCheckTransformer;
    private final DocumentArchiveSaveTransformer saveTransformer;
    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

    /**
     * Creates a new {@code VerifiedDocumentArchiveHookInstaller} for an exact reviewed Cubism
     * host artifact.
     *
     * @param instrumentation the JVM instrumentation instance
     * @param hostArtifact path to the Cubism host JAR artifact
     * @param hostClassLoader the Cubism host class loader
     * @param loadedClasses optional index of already-loaded classes
     * @throws IOException when reading or digesting the host artifact fails
     */
    public VerifiedDocumentArchiveHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses)
            throws IOException {
        this(
                instrumentation,
                Objects.requireNonNull(hostArtifact, "hostArtifact"),
                hostClassLoader,
                resolveProfileForExactArtifact(hostArtifact),
                loadedClasses,
                message -> RuntimeDiagnostics.warn("archive", message));
    }

    /**
     * Creates a new {@code VerifiedDocumentArchiveHookInstaller} for an explicit host profile.
     *
     * @param instrumentation the JVM instrumentation instance
     * @param hostArtifact path to the Cubism host JAR artifact
     * @param hostClassLoader the Cubism host class loader
     * @param profile resolved document archive host profile
     * @param loadedClasses optional index of already-loaded classes
     * @param diagnostic sink for diagnostic messages
     */
    public VerifiedDocumentArchiveHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final DocumentArchiveHostProfile profile,
            final LoadedClassIndex loadedClasses,
            final Consumer<String> diagnostic) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(diagnostic, "diagnostic");
        this.formatCheckTransformer =
                new DocumentFormatCheckTransformer(profile, hostClassLoader, hostArtifact, diagnostic);
        this.saveTransformer = new DocumentArchiveSaveTransformer(profile, hostClassLoader, hostArtifact, diagnostic);
        final List<String> targetClassNames = profile.targetClasses().stream()
                .map(VerifiedHookInstallerSupport::toBinaryName)
                .toList();
        this.spec = WeaveSpec.forLazyTargets(
                HOOK_ID,
                "Document archive extension",
                targetClassNames,
                () -> List.of(formatCheckTransformer, saveTransformer),
                null,
                null,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Document archive extension retransformation is unavailable.")
                        .restoreFailureMessage("Document archive extension hook restoration failed.")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
    }

    private static DocumentArchiveHostProfile resolveProfileForExactArtifact(final Path hostArtifact)
            throws IOException {
        final HostArtifactDigest digest = HostArtifactDigestCache.cached(hostArtifact);
        return DocumentArchiveHostProfile.forArtifact(digest)
                .orElseThrow(() ->
                        new IllegalArgumentException("Unsupported Cubism artifact for document archive extension hook"
                                + " (expected an exact reviewed 5.0.00–5.3.05 artifact; got size="
                                + digest.size()
                                + " sha256="
                                + digest.sha256()
                                + ")"));
    }

    /**
     * Installs both transformers and retransforms any already-loaded target classes.
     *
     * @throws Exception when retransformation is unavailable or installation fails
     */
    public synchronized void install() throws Exception {
        if (handle != null) {
            return;
        }
        final var attempt = VerifiedInstall.install(spec, context);
        if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
            handle = ok.hook();
        }
    }

    /**
     * Returns the number of native save-target class definitions transformed by this installer.
     *
     * @return count of transformed save-target classes
     */
    public int saveMatches() {
        return saveTransformer.matches();
    }

    @Override
    public synchronized void close() {
        formatCheckTransformer.deactivate();
        saveTransformer.deactivate();
        final VerifiedInstall<String> toClose = handle;
        handle = null;
        if (toClose != null) {
            toClose.close();
        }
    }
}
