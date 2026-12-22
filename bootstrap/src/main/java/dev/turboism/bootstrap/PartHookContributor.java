package dev.turboism.bootstrap;

/** Declarative contributor for the verified part lifecycle hook. */
final class PartHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_PART_HOOK";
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
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final VerifiedPartHookInstaller installer = VerifiedPartHookInstaller.fromVerifiedResolver(
                environment.instrumentation(),
                runtime.editorModelResolver(),
                host.classLoader(),
                runtime.hostAccess().partLifecycle(),
                runtime.hostAccess().modelAccess(),
                environment.loadedClasses());
        installer.install();
        runtime.info("bootstrap", id() + " installation=COMPLETE");
        return installer;
    }
}
