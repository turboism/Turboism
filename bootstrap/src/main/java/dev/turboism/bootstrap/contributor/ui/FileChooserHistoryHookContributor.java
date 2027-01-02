package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.adapter.cubism.filechooser.FileChooserHistoryHostProfile;
import dev.turboism.bootstrap.installer.ui.VerifiedFileChooserHistoryHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.util.concurrent.atomic.AtomicReference;

/** Declarative contributor for the verified file-chooser history hook. */
public final class FileChooserHistoryHookContributor implements HookContributor {

    private final AtomicReference<VerifiedFileChooserHistoryHookInstaller> activeInstaller = new AtomicReference<>();

    @Override
    public String id() {
        return "TURBOISM_FILE_CHOOSER_HISTORY_HOOK";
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
        final var host = environment.host().orElseThrow();
        final var profile = environment
                .hostProfile(
                        HostArtifactDigestCache.cached(host.artifact()),
                        FileChooserHistoryHostProfile::forArtifact,
                        FileChooserHistoryHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported file-chooser history host artifact"));
        final VerifiedFileChooserHistoryHookInstaller installer = new VerifiedFileChooserHistoryHookInstaller(
                environment.instrumentation(), host.classLoader(), profile, environment.loadedClasses());
        installer.install();
        activeInstaller.set(installer);
        return () -> {
            activeInstaller.compareAndSet(installer, null);
            installer.close();
        };
    }

    @Override
    public void bind(final HookEnvironment environment) {
        final VerifiedFileChooserHistoryHookInstaller installer = activeInstaller.get();
        if (installer == null) {
            return;
        }
        final var runtime = environment.runtime().orElseThrow();
        installer.bind(runtime.fileChooserHistoryService());
        runtime.info("bootstrap", id() + " installation=COMPLETE");
    }
}
