package dev.turboism.bootstrap;

/**
 * Declarative contributor for the verified {@code CEUpdateManager} selection-change hook.
 *
 * <p>Needs the runtime's verified editor-model resolver, so it installs in
 * {@link Phase#RUNTIME_STARTED} and closes on process exit.</p>
 */
final class SelectionChangeHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_SELECTION_CHANGE_HOOK";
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
    public boolean admitted(final HookEnvironment environment) {
        return environment.runtimeSliceAdmitted("editor-model");
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final VerifiedSelectionChangeHookInstaller installer =
                VerifiedSelectionChangeHookInstaller.fromVerifiedResolver(
                        environment.instrumentation(),
                        runtime.editorModelResolver(),
                        host.classLoader(),
                        environment.loadedClasses());
        installer.install();
        runtime.info("bootstrap", id() + " installation=COMPLETE");
        return installer;
    }
}
