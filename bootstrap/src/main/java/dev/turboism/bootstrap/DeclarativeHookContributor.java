package dev.turboism.bootstrap;

/**
 * The contributor the agent synthesizes for one {@link DeclarativeHooks.DeclarativeHook} entry, so a declarative hook
 * runs through the same install, bind, report and cleanup protocol as a hand-written contributor.
 *
 * <p>Only {@link #installAdmitted} differs from the hand-written family it replaces: the persisted
 * preference and the installer's own {@code admitted(...)} gate are read from the entry, and the
 * installer is created from the launch facts. Reporting, refusal codes and failure containment stay
 * in {@link NativeOptimizationHookContributor}, so a declarative hook cannot drift from a
 * class-declared one.</p>
 */
final class DeclarativeHookContributor extends NativeOptimizationHookContributor {

    private final DeclarativeHooks.DeclarativeHook entry;

    private DeclarativeHookContributor(final DeclarativeHooks.DeclarativeHook entry) {
        super(entry.reportId(), entry.hookId());
        this.entry = entry;
    }

    /**
     * @param entry a declared entry
     * @return the contributor that installs it
     */
    static DeclarativeHookContributor of(final DeclarativeHooks.DeclarativeHook entry) {
        return new DeclarativeHookContributor(entry);
    }

    @Override
    AutoCloseable installAdmitted(final HookEnvironment environment) throws Exception {
        final long preferenceStartedAt = System.nanoTime();
        final boolean preferred = entry.preference().test(environment);
        HookInstallCostProbe.recordStep("preferenceMs", System.nanoTime() - preferenceStartedAt);
        if (!preferred) {
            debug(environment, id() + " installation=NOT_ADMITTED");
            return refused(REFUSED_PREFERENCE_DISABLED);
        }
        final long contextStartedAt = System.nanoTime();
        final InstallContext context = InstallContext.of(environment);
        HookInstallCostProbe.recordStep("contextMs", System.nanoTime() - contextStartedAt);
        final long admitStartedAt = System.nanoTime();
        final VerifiedHookInstaller installer = entry.installer().apply(context);
        final boolean admitted = installer.admits(context);
        HookInstallCostProbe.recordStep("admitMs", System.nanoTime() - admitStartedAt);
        if (!admitted) {
            debug(environment, id() + " installation=NOT_ADMITTED");
            return refused(VerifiedInstall.ADMISSION_REFUSED);
        }
        final long installStartedAt = System.nanoTime();
        installer.install();
        HookInstallCostProbe.recordStep("protocolMs", System.nanoTime() - installStartedAt);
        return installer;
    }
}
