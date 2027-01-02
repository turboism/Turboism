package dev.turboism.bootstrap.contributor.archive;

import dev.turboism.adapter.cubism.archive.DocumentArchiveHostProfile;
import dev.turboism.bootstrap.installer.archive.VerifiedDocumentArchiveHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Declarative {@link HookContributor.Phase#HOST_RESOLVED} contributor for Turboism's document
 * archive extension hooks.
 *
 * <p>Admitted exclusively for exact reviewed Cubism Editor artifacts where the document archive
 * host profile resolves. Installs both {@code DocumentFormatCheckTransformer} and
 * {@code DocumentArchiveSaveTransformer} with fail-closed admission and reversible shutdown
 * semantics.</p>
 */
public final class DocumentArchiveHookContributor implements HookContributor {

    static final String HOOK_ID = VerifiedDocumentArchiveHookInstaller.HOOK_ID;

    @Override
    public String id() {
        return "TURBOISM_DOCUMENT_ARCHIVE_HOOK";
    }

    @Override
    public Phase phase() {
        return Phase.HOST_RESOLVED;
    }

    @Override
    public boolean hasPrecaptureTargets() {
        return false;
    }

    @Override
    public String policyId() {
        return HOOK_ID;
    }

    @Override
    public boolean defersWeave() {
        return true;
    }

    @Override
    public boolean closesOnProcessExit() {
        return true;
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        if (!environment.ordinaryReviewedRuntimeAdmitted()
                || environment.host().isEmpty()
                || environment.instrumentation() == null
                || !environment.instrumentation().isRetransformClassesSupported()) {
            return false;
        }
        final Path artifact = environment.host().orElseThrow().artifact();
        try {
            return DocumentArchiveHostProfile.forArtifact(HostArtifactDigestCache.cached(artifact))
                    .isPresent();
        } catch (final IOException unreadable) {
            return false;
        }
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final VerifiedDocumentArchiveHookInstaller installer = new VerifiedDocumentArchiveHookInstaller(
                environment.instrumentation(), host.artifact(), host.classLoader(), environment.loadedClasses());
        installer.install();
        return installer;
    }
}
