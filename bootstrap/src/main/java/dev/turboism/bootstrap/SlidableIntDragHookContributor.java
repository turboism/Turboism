package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.bytecode.ui.SlidableIntDragFix;

/** Declarative contributor for the verified {@code CSlidableInt} drag truncation fix. */
final class SlidableIntDragHookContributor implements HookContributor {

    private static final String ID = "TURBOISM_SLIDABLE_INT_DRAG_HOOK";

    @Override
    public String id() {
        return ID;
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
    public boolean admitted(final HookEnvironment environment) {
        if (!environment.hookRuntimeAdmitted() || !environment.instrumentation().isRetransformClassesSupported()) {
            return false;
        }
        if (environment.safeMode()) {
            environment
                    .runtime()
                    .ifPresent(runtime ->
                            runtime.info("bootstrap", "Turboism CSlidableInt drag fix skipped in safe mode"));
            return false;
        }
        return true;
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final SlidableIntDragFix fix = SlidableIntDragFix.install(
                environment.instrumentation(), environment.host().orElseThrow().classLoader());
        WeaveDeferral.afterWeave(() -> environment
                .runtime()
                .ifPresent(runtime -> runtime.info("bootstrap", "Turboism CSlidableInt drag fix installed")));
        return fix;
    }
}
