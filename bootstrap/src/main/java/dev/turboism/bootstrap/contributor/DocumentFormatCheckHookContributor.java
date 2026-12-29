package dev.turboism.bootstrap.contributor;

import dev.turboism.adapter.cubism.archive.DocumentArchiveHostProfile;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.bootstrap.HookContributor;
import dev.turboism.bootstrap.HookEnvironment;
import dev.turboism.bootstrap.installer.VerifiedDocumentFormatCheckHookInstaller;
import dev.turboism.mapping.verification.HostArtifactDigest;

/**
 * Declarative contributor for the verified standalone document format-check hook
 * ({@code .tcmo3}/{@code .tcan3}).
 */
public final class DocumentFormatCheckHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_DOCUMENT_FORMAT_CHECK_HOOK";
    }

    @Override
    public Phase phase() {
        return Phase.RUNTIME_STARTED;
    }

    @Override
    public boolean closesOnProcessExit() {
        return true;
    }

    @Override
    public boolean requiredInSafeMode() {
        return true;
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.attachmentMode() == AttachmentMode.PREMAIN && environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        if (!admitted(environment)) {
            throw new IllegalStateException("Document format-check hook is not admitted");
        }
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final var profile = environment
                .hostProfile(
                        HostArtifactDigest.cached(host.artifact()),
                        DocumentArchiveHostProfile::forArtifact,
                        DocumentArchiveHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported document archive host artifact"));
        final VerifiedDocumentFormatCheckHookInstaller installer = new VerifiedDocumentFormatCheckHookInstaller(
                environment.instrumentation(),
                environment.attachmentMode(),
                host.classLoader(),
                profile,
                host.artifact().toAbsolutePath().normalize(),
                () -> {},
                () -> {},
                environment.loadedClasses());
        installer.install();
        runtime.info("bootstrap", id() + " installation=COMPLETE");
        return installer;
    }
}
