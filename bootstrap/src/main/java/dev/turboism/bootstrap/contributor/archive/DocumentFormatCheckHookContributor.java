package dev.turboism.bootstrap.contributor.archive;

import dev.turboism.adapter.cubism.archive.DocumentArchiveHostProfile;
import dev.turboism.bootstrap.HookContributor;
import dev.turboism.bootstrap.HookEnvironment;
import dev.turboism.bootstrap.installer.archive.VerifiedDocumentFormatCheckHookInstaller;
import dev.turboism.mapping.verification.HostArtifactDigest;
import java.io.IOException;

/**
 * Declarative {@link HookContributor.Phase#HOST_RESOLVED} contributor for standalone
 * {@code .tcmo3}/{@code .tcan3} document archive format recognition.
 *
 * <p>Admitted exclusively for reviewed Cubism Editor hosts outside safe mode when JVM
 * retransformation is available and a reviewed {@link DocumentArchiveHostProfile} resolves for the
 * located host artifact.</p>
 */
public final class DocumentFormatCheckHookContributor implements HookContributor {

    /** Operator-facing startup policy hook identifier. */
    public static final String HOOK_ID = "document-archive-extension";

    @Override
    public String id() {
        return "TURBOISM_DOCUMENT_FORMAT_CHECK_HOOK";
    }

    @Override
    public Phase phase() {
        return Phase.HOST_RESOLVED;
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
        if (environment.safeMode()
                || !environment.hookRuntimeAdmitted()
                || environment.host().isEmpty()
                || environment.instrumentation() == null
                || !environment.instrumentation().isRetransformClassesSupported()) {
            return false;
        }
        final var host = environment.host().orElseThrow();
        try {
            return environment
                    .hostProfile(
                            HostArtifactDigest.cached(host.artifact()),
                            DocumentArchiveHostProfile::forArtifact,
                            DocumentArchiveHostProfile::forReviewedVersion)
                    .isPresent();
        } catch (final IOException unreadable) {
            return false;
        }
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final DocumentArchiveHostProfile profile = environment
                .hostProfile(
                        HostArtifactDigest.cached(host.artifact()),
                        DocumentArchiveHostProfile::forArtifact,
                        DocumentArchiveHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported document archive host artifact"));
        final VerifiedDocumentFormatCheckHookInstaller installer = new VerifiedDocumentFormatCheckHookInstaller(
                environment.instrumentation(),
                host.artifact(),
                host.classLoader(),
                profile,
                environment.loadedClasses());
        installer.install();
        return installer;
    }
}
