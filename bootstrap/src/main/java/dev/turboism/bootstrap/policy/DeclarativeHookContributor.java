package dev.turboism.bootstrap.policy;

import dev.turboism.bootstrap.weave.HookInstallCostProbe;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

/**
 * The contributor the agent synthesizes for one {@link DeclarativeHooks.DeclarativeHook} entry, so a
 * declarative hook runs through the same install, bind, report and cleanup protocol as a
 * hand-written contributor.
 *
 * <p>Only {@link #installAdmitted} differs from the hand-written family it replaces: the persisted
 * preference is read from the entry, and the entry's own install step owns its admission gate.
 * Reporting, refusal codes and failure containment stay in {@link NativeOptimizationHookContributor},
 * so a declarative hook cannot drift from a class-declared one.</p>
 */
public final class DeclarativeHookContributor extends NativeOptimizationHookContributor {

    private final DeclarativeHooks.DeclarativeHook entry;

    private DeclarativeHookContributor(final DeclarativeHooks.DeclarativeHook entry) {
        super(entry.reportId(), entry.hookId());
        this.entry = entry;
    }

    /**
     * @param entry a declared entry
     * @return the contributor that installs it
     */
    public static DeclarativeHookContributor of(final DeclarativeHooks.DeclarativeHook entry) {
        return new DeclarativeHookContributor(entry);
    }

    @Override
    public boolean hasPrecaptureTargets() {
        return entry.hasPrecapture();
    }

    @Override
    public Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        if (!entry.precaptureGate().test(environment)) {
            return List.of();
        }
        return entry.precapture().apply(environment);
    }

    @Override
    public AutoCloseable installAdmitted(final HookEnvironment environment) throws Exception {
        final long preferenceStartedAt = System.nanoTime();
        final boolean preferred = entry.preference().test(environment);
        HookInstallCostProbe.recordStep("preferenceMs", System.nanoTime() - preferenceStartedAt);
        if (!preferred) {
            debug(environment, id() + " " + entry.preferenceRefusalDetail());
            return refused(REFUSED_PREFERENCE_DISABLED);
        }
        final long protocolStartedAt = System.nanoTime();
        final DeclarativeHooks.Outcome outcome = entry.installation().install(environment, reporter(environment));
        HookInstallCostProbe.recordStep("protocolMs", System.nanoTime() - protocolStartedAt);
        if (outcome instanceof DeclarativeHooks.Outcome.Refused refusal) {
            debug(environment, id() + " installation=NOT_ADMITTED" + refusalReason(refusal.code()));
            return refused(refusal.code());
        }
        return ((DeclarativeHooks.Outcome.Installed) outcome).handle();
    }

    /**
     * States the refusal a reader can act on. A host that fails its own reviewed contract is the
     * ordinary refusal, so it adds nothing to the line. A declared relation or a missing seam names the
     * cause.
     *
     * @param code the refusal the entry reported
     * @return the suffix that completes the refusal line
     */
    private static String refusalReason(final String code) {
        return VerifiedInstall.ADMISSION_REFUSED.equals(code) ? "" : " reason=" + code;
    }

    /**
     * @param environment the environment of this install attempt
     * @return the evidence channel every line of this entry reports through
     */
    private DeclarativeHooks.Reporter reporter(final HookEnvironment environment) {
        return new DeclarativeHooks.Reporter() {
            @Override
            public void info(final String detail) {
                log(environment, id() + " " + detail);
            }

            @Override
            public void infoAfterWeave(final Supplier<String> detail) {
                WeaveDeferral.afterWeave(() -> log(environment, id() + " " + detail.get()));
            }

            @Override
            public void warn(final String detail) {
                final String line = id() + " " + detail;
                if (environment.runtime().isPresent()) {
                    environment.runtime().get().warn("bootstrap", line);
                } else {
                    RuntimeDiagnostics.warn("bootstrap", line);
                }
            }
        };
    }
}
