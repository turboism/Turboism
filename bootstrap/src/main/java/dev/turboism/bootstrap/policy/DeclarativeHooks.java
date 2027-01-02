package dev.turboism.bootstrap.policy;

import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.HookInstallCostProbe;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedBytesCache;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.config.optimization.Optimization;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The declarative hook registry SPI: every install-time hook whose contributor existed only to
 * restate a report label, a persisted preference and an installer is declared through a
 * {@link Provider} discovered via {@link ServiceLoader} instead of in its own contributor class.
 *
 * <p>Concrete installer wiring lives in {@code dev.turboism.bootstrap.wiring} so the root
 * {@code dev.turboism.bootstrap} package maintains a strictly acyclic dependency graph with
 * {@code dev.turboism.bootstrap.installer}.</p>
 */
public final class DeclarativeHooks {

    /** Why a requested {@code mesaGlThread} without deferred checks can still hurt Mesa-only hosts. */
    static final String MESA_ONLY_RISK = NativeOptimizationPolicy.MESA_ONLY_RISK;

    private DeclarativeHooks() {}

    /**
     * Service provider interface implemented by the bootstrap composition root to supply declarative
     * hook entries in manifest order.
     */
    public interface Provider {

        /**
         * Returns the declarative hook entries owned by this provider, in manifest order.
         *
         * @return immutable list of declarative hook entries
         */
        List<DeclarativeHook> hooks();
    }

    private static final class Holder {
        private static final List<DeclarativeHook> ALL = loadAll();

        private static List<DeclarativeHook> loadAll() {
            final ClassLoader classLoader = DeclarativeHooks.class.getClassLoader();
            final ClassLoader effectiveLoader = classLoader != null ? classLoader : ClassLoader.getSystemClassLoader();
            final List<DeclarativeHook> loaded = new ArrayList<>();
            for (final Provider provider : ServiceLoader.load(Provider.class, effectiveLoader)) {
                loaded.addAll(provider.hooks());
            }
            if (loaded.isEmpty()) {
                throw new IllegalStateException("No DeclarativeHooks.Provider registered on classpath");
            }
            return List.copyOf(loaded);
        }
    }

    /**
     * @return every declarative entry, in manifest order
     */
    public static List<DeclarativeHook> all() {
        return Holder.ALL;
    }

    /**
     * @param key the manifest token
     * @return the entry declared under {@code key}, or empty when no entry claims it
     */
    public static Optional<DeclarativeHook> byKey(final String key) {
        return Holder.ALL.stream().filter(hook -> hook.key().equals(key)).findFirst();
    }

    /**
     * One declarative install-time hook entry: the facts a hook family used to restate in one
     * {@link HookContributor} subclass per install, expressed as data over {@code HookManifest} and
     * {@link WeavePlan}.
     *
     * <p>The installer keeps its reviewed contract table, {@link Admission} row, {@link WeaveSpec} and
     * its static {@code admitted(...)} gate. The admission truth table therefore stays where it is
     * pinned. This entry adds the report label, the launch gate and the install step. Every declared
     * entry installs in {@link HookContributor.Phase#HOST_RESOLVED}, because runtime startup can
     * already open and decode the initial document.</p>
     *
     * <p>Entries are addressed from {@code META-INF/turboism/hooks} by {@link #key()}. A manifest may
     * therefore mix declarative entries with fully-qualified contributor class names, and an unmigrated
     * family keeps loading unchanged.</p>
     *
     * @param reportId the protocol id the installation outcome is recorded and logged under; the
     *     manifest token derives from it, so a token can never drift from the protocol it selects
     * @param hookId the operator-facing id {@code hooks.disabledIds} matches, taken from the
     *     installer's own {@code HOOK_ID} constant so the kill switch has one source of truth
     * @param preference the launch gate, resolved by {@link NativeOptimizationPolicy}
     * @param preferenceRefusalDetail the evidence line the entry reports when its preference is off
     * @param installation the install step, which owns the entry's own admission gate
     * @param precaptureGate side-effect-free launch gate evaluated before phase pre-capture
     * @param precapture supplies reviewed verification classes to warm {@link LoadedBytesCache}
     */
    public record DeclarativeHook(
            String reportId,
            String hookId,
            Predicate<HookEnvironment> preference,
            String preferenceRefusalDetail,
            Installation installation,
            Predicate<HookEnvironment> precaptureGate,
            Function<HookEnvironment, Collection<Class<?>>> precapture) {

        /** Prefix every manifest token carries, so a token is visibly a declarative entry. */
        static final String TOKEN_PREFIX = "verified-";

        /** Prefix the protocol ids carry; the token drops it before deriving its own spelling. */
        private static final String PROTOCOL_PREFIX = "TURBOISM_";

        /** The evidence every entry reports when its preference is off and it states nothing else. */
        private static final String DEFAULT_REFUSAL_DETAIL = "installation=NOT_ADMITTED";

        /** Sentinel supplier indicating this entry declares no pre-capture targets. */
        private static final Function<HookEnvironment, Collection<Class<?>>> NO_PRECAPTURE = environment -> List.of();

        /**
         * How many hook ids a row may declare for an entry to derive one from it. A row that declares
         * several ids describes several weaves, so the entry cannot pick one without guessing.
         */
        private static final int DERIVABLE_HOOK_IDS = 1;

        /**
         * Validates that the declarative hook protocol identifier starts with {@link #PROTOCOL_PREFIX}.
         *
         * @param reportId the protocol id the installation outcome is recorded and logged under
         * @param hookId the operator-facing id {@code hooks.disabledIds} matches
         * @param preference the launch gate, resolved by {@link NativeOptimizationPolicy}
         * @param preferenceRefusalDetail the evidence line the entry reports when its preference is off
         * @param installation the install step, which owns the entry's own admission gate
         * @param precaptureGate side-effect-free launch gate evaluated before phase pre-capture
         * @param precapture supplies reviewed verification classes to warm {@link LoadedBytesCache}
         * @throws IllegalArgumentException when {@code reportId} does not start with
         *     {@link #PROTOCOL_PREFIX}
         */
        public DeclarativeHook {
            if (!reportId.startsWith(PROTOCOL_PREFIX)) {
                throw new IllegalArgumentException("declarative hook protocol id must start with " + PROTOCOL_PREFIX);
            }
        }

        /**
         * Declares one entry from a catalogue row.
         *
         * @param optimization the catalogue row this entry serves
         * @param installation the install step, which owns the entry's own admission gate
         * @return the entry, whose preference gate is the row's own launch decision
         * @throws IllegalArgumentException when the row declares more than one hook id
         */
        public static DeclarativeHook of(final Optimization optimization, final Installation installation) {
            if (optimization.hookIds().size() != DERIVABLE_HOOK_IDS) {
                throw new IllegalArgumentException(
                        "declarative hook " + optimization.protocols().get(0)
                                + " must declare exactly one hook id, not " + optimization.hookIds());
            }
            return of(
                    optimization,
                    optimization.protocols().get(0),
                    optimization.hookIds().iterator().next(),
                    installation);
        }

        /**
         * Declares one entry of a catalogue row that proves one preference through several protocols.
         *
         * @param optimization the catalogue row this entry serves
         * @param protocol the protocol of the row this entry reports installation under
         * @param installation the install step, which owns the entry's own admission gate
         * @return the entry, whose preference gate is the row's own launch decision
         * @throws IllegalArgumentException when the row declares another count of hook ids or does
         *     not declare {@code protocol}
         */
        public static DeclarativeHook of(
                final Optimization optimization, final String protocol, final Installation installation) {
            if (optimization.hookIds().size() != DERIVABLE_HOOK_IDS) {
                throw new IllegalArgumentException("declarative hook " + protocol
                        + " must declare exactly one hook id, not " + optimization.hookIds());
            }
            return of(optimization, protocol, optimization.hookIds().iterator().next(), installation);
        }

        /**
         * Declares one entry with an explicit protocol and kill-switch id, for a row whose preference
         * several weaves serve.
         *
         * @param optimization the catalogue row this entry serves
         * @param protocol the protocol of the row this entry reports installation under
         * @param hookId the kill-switch id this entry exposes
         * @param installation the install step, which owns the entry's own admission gate
         * @return the entry, whose preference gate is still the row's own launch decision
         * @throws IllegalArgumentException when the row does not declare {@code protocol} or
         *     {@code hookId}
         */
        public static DeclarativeHook of(
                final Optimization optimization,
                final String protocol,
                final String hookId,
                final Installation installation) {
            if (!optimization.protocols().contains(protocol)) {
                throw new IllegalArgumentException(
                        "declarative hook " + protocol + " is not a declared protocol of " + optimization.protocols());
            }
            if (!optimization.hookIds().contains(hookId)) {
                throw new IllegalArgumentException("declarative hook " + protocol + " exposes " + hookId
                        + " that its catalogue row does not declare");
            }
            final Predicate<HookEnvironment> defaultGate =
                    environment -> environment.plan().admitted(optimization);
            return new DeclarativeHook(
                    protocol, hookId, defaultGate, DEFAULT_REFUSAL_DETAIL, installation, defaultGate, NO_PRECAPTURE);
        }

        /**
         * Declares one entry whose installer runs the shared verified-install protocol by itself: it
         * admits the launch through its own {@code admits(...)} gate, then installs.
         *
         * @param optimization the catalogue row this entry serves
         * @param installer the installer factory, called once per start attempt
         * @return the entry, whose preference gate is the row's own launch decision
         * @throws IllegalArgumentException when the row declares more than one hook id
         */
        public static DeclarativeHook verified(
                final Optimization optimization,
                final Function<InstallContext, ? extends NativeOptimizationHookContributor.VerifiedHook> installer) {
            return of(optimization, (environment, reporter) -> {
                final var relation = environment.plan().relationRefusal(optimization);
                if (relation.isPresent()) {
                    return Outcome.refused(relation.get().reasonCode());
                }
                final long contextStartedAt = System.nanoTime();
                final InstallContext context = environment.installContext();
                HookInstallCostProbe.recordStep("contextMs", System.nanoTime() - contextStartedAt);
                final long admitStartedAt = System.nanoTime();
                final NativeOptimizationHookContributor.VerifiedHook verified = installer.apply(context);
                final boolean admitted = verified.admits(context);
                HookInstallCostProbe.recordStep("admitMs", System.nanoTime() - admitStartedAt);
                if (!admitted) {
                    return Outcome.refused(VerifiedInstall.ADMISSION_REFUSED);
                }
                verified.install();
                return Outcome.installed(verified);
            });
        }

        /**
         * Replaces the preference gate with one that also arms the installer's bridge default.
         *
         * @param preference the gate to read instead of the row's own launch decision
         * @return this entry with the supplied gate
         */
        public DeclarativeHook withPreference(final Predicate<HookEnvironment> preference) {
            return new DeclarativeHook(
                    reportId, hookId, preference, preferenceRefusalDetail, installation, precaptureGate, precapture);
        }

        /**
         * States the evidence line this entry reports when its preference is off.
         *
         * @param detail the entry-specific marker, without the report id prefix
         * @return this entry with the supplied refusal detail
         */
        public DeclarativeHook withPreferenceRefusalDetail(final String detail) {
            return new DeclarativeHook(reportId, hookId, preference, detail, installation, precaptureGate, precapture);
        }

        /**
         * Declares the read-only verification classes this entry wants pre-captured before the
         * phase binds concurrently.
         *
         * @param precapture supplies verification target classes without mutating bridge state
         * @return this entry with the supplied pre-capture target supplier
         */
        public DeclarativeHook withPrecapture(final Function<HookEnvironment, Collection<Class<?>>> precapture) {
            return new DeclarativeHook(
                    reportId, hookId, preference, preferenceRefusalDetail, installation, precaptureGate, precapture);
        }

        /**
         * Declares the read-only verification classes for a validation-mode-capable entry.
         *
         * @param validationProperty system property that enables validation mode for this hook
         * @param precapture supplies verification target classes without mutating bridge state
         * @return this entry with a validation-aware read-only pre-capture gate and target supplier
         */
        public DeclarativeHook withValidatedPrecapture(
                final String validationProperty, final Function<HookEnvironment, Collection<Class<?>>> precapture) {
            final Predicate<HookEnvironment> baseGate = precaptureGate;
            return new DeclarativeHook(
                    reportId,
                    hookId,
                    preference,
                    preferenceRefusalDetail,
                    installation,
                    environment ->
                            NativeOptimizationPolicy.validationMode(validationProperty) || baseGate.test(environment),
                    precapture);
        }

        /**
         * @return {@code true} when this entry declared a pre-capture supplier via
         *     {@link #withPrecapture} or {@link #withValidatedPrecapture}
         */
        public boolean hasPrecapture() {
            return precapture != NO_PRECAPTURE;
        }

        /**
         * @return the {@code META-INF/turboism/hooks} token that selects this entry
         */
        public String key() {
            return TOKEN_PREFIX
                    + reportId.substring(PROTOCOL_PREFIX.length())
                            .toLowerCase(Locale.ROOT)
                            .replace('_', '-');
        }
    }

    /**
     * The one install step of a declarative entry: its own admission gate followed by the weave.
     */
    @FunctionalInterface
    public interface Installation {

        /**
         * @param environment the resolved host environment of this install phase
         * @param reporter the evidence channel of this entry
         * @return the installed handle, or the refusal this entry's own gate reported
         * @throws Exception when the entry is admitted but verification, registration,
         *     retransformation or a post-check fails
         */
        Outcome install(HookEnvironment environment, Reporter reporter) throws Exception;
    }

    /** What one entry's install step produced: an installed handle, or a refusal code. */
    public sealed interface Outcome {

        /**
         * @param handle the handle the agent closes on shutdown
         */
        record Installed(AutoCloseable handle) implements Outcome {}

        /**
         * @param code the refusal code the installation outcome is reported under
         */
        record Refused(String code) implements Outcome {}

        /**
         * @param handle the handle the agent closes on shutdown
         * @return the installed outcome
         */
        static Outcome installed(final AutoCloseable handle) {
            return new Installed(handle);
        }

        /**
         * @param code the refusal code the installation outcome is reported under
         * @return the refused outcome
         */
        static Outcome refused(final String code) {
            return new Refused(code);
        }
    }

    /**
     * The evidence channel of one declarative install attempt. Every line carries the entry's report
     * id, and one place chooses the destination. No entry therefore restates a log prefix.
     */
    public interface Reporter {

        /**
         * @param detail the evidence line, without the report id prefix
         */
        void info(String detail);

        /**
         * Reports a line that reads installer state only after the deferred weave of this phase ran.
         *
         * @param detail supplies the evidence line, without the report id prefix
         */
        void infoAfterWeave(Supplier<String> detail);

        /**
         * @param detail the warning line, without the report id prefix
         */
        void warn(String detail);
    }
}
