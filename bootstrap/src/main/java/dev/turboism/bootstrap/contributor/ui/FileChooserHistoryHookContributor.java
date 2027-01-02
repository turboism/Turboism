package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.adapter.cubism.filechooser.FileChooserHistoryHostProfile;
import dev.turboism.bootstrap.installer.ui.VerifiedFileChooserHistoryHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.HostArtifactDigest;

/** Declarative contributor for the verified file-chooser history hook. */
public final class FileChooserHistoryHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_FILE_CHOOSER_HISTORY_HOOK";
    }

    @Override
    public Phase phase() {
        return Phase.RUNTIME_STARTED;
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
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final var profile = environment
                .hostProfile(
                        HostArtifactDigest.cached(host.artifact()),
                        FileChooserHistoryHostProfile::forArtifact,
                        FileChooserHistoryHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported file-chooser history host artifact"));
        final VerifiedFileChooserHistoryHookInstaller installer = new VerifiedFileChooserHistoryHookInstaller(
                environment.instrumentation(),
                host.classLoader(),
                profile,
                runtime.fileChooserHistoryService(),
                environment.loadedClasses());
        installer.install();
        runtime.info("bootstrap", id() + " installation=COMPLETE");
        return installer;
    }
}
