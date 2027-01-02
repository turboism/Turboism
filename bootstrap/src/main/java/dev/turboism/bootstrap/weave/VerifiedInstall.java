package dev.turboism.bootstrap.weave;

import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.jar.JarFile;

/**
 * The one install protocol every reference-attested hook shares: admit, attest, bind, register,
 * retransform once, prove the weave, and prove the restoration on close.
 *
 * <p>The protocol lives here instead of inside each hook, where the copies had drifted apart:</p>
 *
 * <ol>
 *   <li>{@link #admits} gates the request, the JVM predicate and — unless the hook never consults it —
 *       the startup policy, then the hook's own reviewed-target expression; a refusal is a value, not
 *       an exception;</li>
 *   <li>every target class is loaded without initialization and attested against the artifact and
 *       loader, and its reference bytes come from the one {@link JarFile} this attempt opened;</li>
 *   <li>the hook's slot bridge is installed after that preparation and before any transformer is
 *       registered, all transformers are added in {@link WeavePlan} order — one transformer declared
 *       against several classes is registered once — and one {@code retransformClasses} call covers
 *       them all: a woven site calling an unpublished slot is the one ordering that can fault inside
 *       the host;</li>
 *   <li>every target's match count and recorded failure, then the plan's post-check, must all hold;
 *       otherwise every transformer this attempt registered is removed again and the failure is
 *       rethrown;</li>
 *   <li>{@link #close()} removes every transformer (never abandoning the rest when one removal fails,
 *       and treating a {@code false} removal verdict as the failure it is), withdraws the hook's side
 *       effects, restores the original JVM bytecode of every rewritten class through one
 *       {@code retransformClasses} call, and only then closes the bridge. {@link #restored()} is
 *       readable after {@code close()}; a registration that could not be removed keeps the handle open
 *       for a retry instead of reporting a settled weave.</li>
 * </ol>
 *
 * <p>Per-hook isolation stays where it was: the routine throws on failure and leaves no transformer
 * registered, so {@code TurboismAgent}'s per-contributor containment still decides whether a failing hook
 * can stop startup.</p>
 *
 * @param <T> the target/profile type the hook installs with
 */
public final class VerifiedInstall<T> implements AutoCloseable {

    /** The refusal code a contributor passes to {@code refused(...)} when its spec does not admit the host. */
    public static final String ADMISSION_REFUSED = "host-not-supported-or-hook-disabled";

    /** Prefix a post-check adds to a site-count mismatch it reports. */
    public static final String SITES_PREFIX = "sites=";

    final WeaveSpec<T> spec;
    final InstallContext context;
    private final T contract;
    final WeaveDeferral.LazyBridgeHandle<T> bridgeHandle;
    final List<WeaveTarget> registered = new ArrayList<>();
    final Map<ClassFileTransformer, ClassFileTransformer> registeredTransformers = new IdentityHashMap<>();
    final Set<String> pendingLazyOwners = ConcurrentHashMap.newKeySet();
    final Set<String> wovenLazyOwners = ConcurrentHashMap.newKeySet();
    private final Set<ClassFileTransformer> transformersWithLazyTargets =
            Collections.newSetFromMap(new IdentityHashMap<>());
    final Object lazyLock = new Object();
    volatile PreparedTargets prePreparedTargets;
    volatile boolean eagerRetransformFinished;
    volatile boolean lazyFailed;
    volatile boolean effectsConfirmed;
    private volatile Runnable lazyFailureCallback;
    volatile boolean restoreAllLoadedLazyTargets;
    volatile boolean closed;
    boolean restored;

    private VerifiedInstall(final WeaveSpec<T> spec, final InstallContext context, final T contract) {
        this.spec = spec;
        this.context = context;
        this.contract = contract;
        this.bridgeHandle = new WeaveDeferral.LazyBridgeHandle<>(
                spec.feature(),
                spec.bridge(),
                contract,
                context,
                failure -> failLazyWeave(
                        "<lazy-bridge>",
                        "lazy bridge materialization failed: "
                                + failure.getClass().getSimpleName(),
                        failure));
    }

    /**
     * The shared admission gate: the request, then the hook's JVM predicate, then its policy check.
     *
     * @param admission the hook's admission row
     * @param policy the launch startup policy, tolerated {@code null} for {@link PolicyCheck#SKIP}
     * @param requested whether the hook's own preference or switch requested it
     * @param jvmFeature {@code Runtime.version().feature()} of the running JVM
     * @return whether those three facts admit the hook
     */
    public static boolean admits(
            final Admission admission,
            final RuntimeStartupConfig policy,
            final boolean requested,
            final int jvmFeature) {
        return requested
                && admission.jvmCheck().admits(jvmFeature)
                && admission.policyCheck().admits(policy, admission.hookId());
    }

    /**
     * Resolves the hook's reviewed contract for one launch container.
     *
     * <p>Implementations report an absent contract as {@link Optional#empty()} and an unreadable
     * artifact as an exception, so {@link #admitsLaunch} can treat both as a refusal.</p>
     */
    @FunctionalInterface
    public interface TargetProbe {

        /**
         * @param context the launch facts for this attempt
         * @return the reviewed contract of this launch, or empty when this family has no reviewed target
         * @throws Exception when the artifact cannot be read
         */
        public Optional<?> resolve(InstallContext context) throws Exception;
    }

    /**
     * Admits one launch: the shared gate first, then the hook's reviewed-target expression. A refused
     * launch never opens the artifact, and an unreadable artifact is a refusal rather than a failure.
     *
     * @param admission the hook's admission row
     * @param context the launch facts for this attempt
     * @param probe the hook's reviewed-target expression
     * @return whether the installer's reviewed contract admits the host
     */
    public static boolean admitsLaunch(
            final Admission admission, final InstallContext context, final TargetProbe probe) {
        if (!admits(admission, context.policy(), true, context.jvmFeature())) {
            return false;
        }
        try {
            return probe.resolve(context).isPresent();
        } catch (final Exception unreadable) {
            return false;
        }
    }

    /**
     * Builds the message a hook throws when its own install call reported a refusal.
     *
     * @param featureName the hook's feature name, as it appears in its spec
     * @return the message naming the feature and the {@link #ADMISSION_REFUSED} code
     */
    public static String refusedMessage(final String featureName) {
        return featureName + " refused: " + ADMISSION_REFUSED;
    }

    /**
     * The whole admission row: the shared gate, then the hook's reviewed-target expression. The target
     * expression is lazy so a refused hook never opens the artifact.
     *
     * @param admission the hook's admission row
     * @param policy the launch startup policy, tolerated {@code null} for {@link PolicyCheck#SKIP}
     * @param requested whether the hook's own preference or switch requested it
     * @param jvmFeature {@code Runtime.version().feature()} of the running JVM
     * @param target the hook's reviewed-target expression
     * @return whether the hook is admitted for this artifact
     */
    public static boolean admits(
            final Admission admission,
            final RuntimeStartupConfig policy,
            final boolean requested,
            final int jvmFeature,
            final BooleanSupplier target) {
        return admits(admission, policy, requested, jvmFeature) && target.getAsBoolean();
    }

    /**
     * Admits, attests, binds, registers, retransforms and proves the weave. Refusal is a value, failure
     * is an exception — the split the contributors report ({@code NOT_ADMITTED} vs {@code FAILED}).
     *
     * @param spec everything the hook declares
     * @param context the launch facts for this attempt
     * @param <T> the target/profile type the hook installs with
     * @return the installed handle, or the refusal code for an unadmitted host
     * @throws Exception when the host is admitted but verification, registration, retransformation or a
     *     post-check fails. On throw {@code close()} removes every transformer this call registered and
     *     restores every rewritten class to its pre-weave definition; a cleanup failure is suppressed
     *     onto the installation failure with fatal JVM conditions prioritized
     */
    public static <T> Attempt<T> install(final WeaveSpec<T> spec, final InstallContext context) throws Exception {
        final long bindStartedAt = System.nanoTime();
        final Attempt<T> attempt = bind(spec, context);
        HookInstallCostProbe.recordStep("bindMs", System.nanoTime() - bindStartedAt);
        if (attempt instanceof Attempt.Installed<T> installed) {
            final long protocolStartedAt = System.nanoTime();
            if (WeaveDeferral.current() == null) {
                installed.hook().weave();
            } else {
                // A binding pass collects the weave so the phase can retransform in hook order.
                WeaveDeferral.defer(installed.hook());
            }
            HookInstallCostProbe.recordStep("protocolTotalMs", System.nanoTime() - protocolStartedAt);
        }
        return attempt;
    }

    /**
     * Admits the host and binds the hook without weaving, so a hook that must prove its own
     * restoration after a failed weave still holds the handle that proves it.
     *
     * @param spec everything the hook declares
     * @param context the launch facts for this attempt
     * @param <T> the target/profile type the hook installs with
     * @return the bound handle, or the refusal code for an unadmitted host
     * @throws Exception when the artifact cannot be read or the hook's bridge cannot be built
     */
    public static <T> Attempt<T> bind(final WeaveSpec<T> spec, final InstallContext context) throws Exception {
        if (!admits(spec.admission(), context.policy(), true, context.jvmFeature())) {
            return new Attempt.Refused<>(ADMISSION_REFUSED);
        }
        final Optional<T> bound;
        final long resolveStartedAt = System.nanoTime();
        try {
            bound = spec.resolver().resolve(context);
        } finally {
            HookInstallCostProbe.recordStep("resolveMs", System.nanoTime() - resolveStartedAt);
        }
        if (bound.isEmpty()) {
            return new Attempt.Refused<>(ADMISSION_REFUSED);
        }
        return new Attempt.Installed<>(new VerifiedInstall<>(spec, context, bound.orElseThrow()));
    }

    /**
     * @return the contract bound for this artifact, for a hook that still needs it after installation
     */
    public T contract() {
        return contract;
    }

    /**
     * @return the launch facts this handle was installed with
     */
    public InstallContext context() {
        return context;
    }

    /**
     * @return the registered targets in registration order, for the hook's own post-check and report
     *     line
     */
    public List<WeaveTarget> targets() {
        return List.copyOf(registered);
    }

    /**
     * @return whether every class this hook rewrote was restored to its original JVM definition;
     *     readable after {@link #close()}
     */
    public boolean restored() {
        return restored;
    }

    @Override
    public void close() {
        final Throwable failure = release();
        if (failure != null) {
            throw FatalErrors.propagate(failure);
        }
    }

    /**
     * Registers a callback invoked when a lazy load-time weave fails verification.
     *
     * @param callback failure callback, or {@code null} to clear
     */
    public void setLazyFailureCallback(final Runnable callback) {
        this.lazyFailureCallback = callback;
    }

    /**
     * Marks this handle so {@link #close()} restores every currently loaded, modifiable lazy target
     * under the host loader even when no lazy load-time transform event was observed locally.
     */
    public void restoreLoadedLazyTargetsOnClose() {
        this.restoreAllLoadedLazyTargets = true;
    }

    /**
     * Retransforms any currently loaded, modifiable lazy targets declared by this handle that are
     * not yet present in {@code alreadyWovenOwners}.
     *
     * <p>Intended for hooks whose pre-loaded targets wait for an event-driven readiness milestone
     * (such as host Look-and-Feel initialization) before running a single deferred retransform.</p>
     *
     * @param alreadyWovenOwners internal class names already transformed on load
     * @throws Exception when retransformation fails
     */
    public void retransformLoadedLazyTargets(final Set<String> alreadyWovenOwners) throws Exception {
        if (closed || lazyFailed) {
            return;
        }
        VerifiedHookInstallerSupport.retransformLoadedLazyTargets(
                context.instrumentation(), context.hostLoader(), registered, alreadyWovenOwners);
    }

    /** Closes and resets handle state so a failed batched retransform can replay this hook alone. */
    public synchronized void resetAfterBatchRollback() {
        close();
        prePreparedTargets = null;
        registered.clear();
        registeredTransformers.clear();
        pendingLazyOwners.clear();
        wovenLazyOwners.clear();
        transformersWithLazyTargets.clear();
        eagerRetransformFinished = false;
        lazyFailed = false;
        effectsConfirmed = false;
        bridgeHandle.reset();
        closed = false;
        restored = false;
    }

    /**
     * Runs the weave for a handle that was obtained from {@link #bind}: on failure every transformer this
     * attempt registered is removed again, and the handle stays open so a close can still prove the
     * restoration of the bytes that were rewritten before the failure.
     *
     * @throws Exception when registration, retransformation or the match/post-check proof fails
     */
    public void weave() throws Exception {
        try {
            final List<Class<?>> targets = prepareAndRegister();
            final long weaveStartedAt = System.nanoTime();
            if (!targets.isEmpty()) {
                context.instrumentation().retransformClasses(targets.toArray(Class<?>[]::new));
            }
            HookInstallCostProbe.recordStep("weaveMs", System.nanoTime() - weaveStartedAt);
            finishAfterRetransform();
        } catch (Exception | Error failure) {
            VerifiedHookInstallerSupport.closeOnInstallFailure(failure, this);
            throw failure;
        }
    }

    /**
     * @return {@code true} when this hook's target factory is read-only and eligible for
     *     concurrent preparation before serial bridge publication and transformer registration
     */
    public boolean supportsParallelPrepare() {
        return spec.plan().parallelPrepare();
    }

    /**
     * Runs read-only target creation and modifiability verification without publishing any
     * {@link HostSlotRegistry} slots, installing the bridge, or registering transformers.
     *
     * <p>The prepared targets are retained for the subsequent serial {@link #prepareAndRegister()}
     * call on the phase thread.</p>
     *
     * @throws Exception when the host cannot be transformed or target preparation fails
     */
    public void prepareReadOnly() throws Exception {
        prePreparedTargets = null;
        final Instrumentation instrumentation = context.instrumentation();
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException(spec.feature() + " host cannot be transformed");
        }
        prePreparedTargets = prepareTargets(instrumentation);
    }

    /**
     * Prepares reviewed targets (reusing any targets already built by {@link #prepareReadOnly()}),
     * invalidates the phase loaded-class snapshot when preparation loaded any class missing from it,
     * publishes the bridge, and registers transformers without retransforming yet so a phase can
     * combine retransformations into one safepoint.
     *
     * @return distinct non-null target classes requiring retransformation
     * @throws Exception if the operation fails
     */
    public List<Class<?>> prepareAndRegister() throws Exception {
        final Instrumentation instrumentation = context.instrumentation();
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException(spec.feature() + " host cannot be transformed");
        }
        // Preparation first: every target is built and attested from the artifact before the bridge
        // publishes a single slot, so a refused weave never leaves a callback behind. Registration then
        // happens after the bridge, because a woven site calling an unpublished slot is the one ordering
        // that can fault inside the host.
        final PreparedTargets prePrepared = prePreparedTargets;
        prePreparedTargets = null;
        final PreparedTargets prepared = prePrepared != null ? prePrepared : prepareTargets(instrumentation);
        registered.addAll(prepared.targets());
        // Building the plan may have defined target or dependency classes the phase snapshot cannot
        // answer for; drop the snapshot if any observed class is missing so later readers enumerate fresh.
        final long invalidateStartedAt = System.nanoTime();
        final List<Class<?>> observedClasses =
                new ArrayList<>(registered.size() + prepared.loadedClasses().size());
        for (final WeaveTarget target : registered) {
            if (target.type() != null) {
                observedClasses.add(target.type());
            }
        }
        observedClasses.addAll(prepared.loadedClasses());
        context.invalidateLoadedClassesUnlessContains(observedClasses);
        HookInstallCostProbe.recordStep("invalidateMs", System.nanoTime() - invalidateStartedAt);
        HostSlotRegistry.ensureCellResolverPublished();
        final Map<ClassFileTransformer, Set<String>> targetNamesByTransformer = new IdentityHashMap<>();
        final Map<ClassFileTransformer, Map<String, WeaveTarget>> lazyTargetsByTransformer = new IdentityHashMap<>();
        final Map<ClassFileTransformer, Integer> targetCountByTransformer = new IdentityHashMap<>();
        final Set<ClassFileTransformer> wildcardTransformers = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<Class<?>> distinctTargets = new LinkedHashSet<>();
        for (final WeaveTarget target : registered) {
            final ClassFileTransformer original = target.transformer();
            targetCountByTransformer.merge(original, 1, Integer::sum);
            if (target.type() != null) {
                distinctTargets.add(target.type());
                targetNamesByTransformer
                        .computeIfAbsent(original, ignored -> new LinkedHashSet<>())
                        .add(WeaveTarget.internalName(target.type()));
            }
            if (target.isLazyLoadTarget()) {
                final String internalName = target.targetInternalName();
                targetNamesByTransformer
                        .computeIfAbsent(original, ignored -> new LinkedHashSet<>())
                        .add(internalName);
                lazyTargetsByTransformer
                        .computeIfAbsent(original, ignored -> new LinkedHashMap<>())
                        .put(internalName, target);
                pendingLazyOwners.add(internalName);
                transformersWithLazyTargets.add(original);
            }
            if (!target.observedInternalNames().isEmpty()) {
                targetNamesByTransformer
                        .computeIfAbsent(original, ignored -> new LinkedHashSet<>())
                        .addAll(target.observedInternalNames());
            }
            if (target.type() == null
                    && !target.isLazyLoadTarget()
                    && target.observedInternalNames().isEmpty()) {
                wildcardTransformers.add(original);
            }
        }
        final boolean pureLazyWeave = distinctTargets.isEmpty() && !pendingLazyOwners.isEmpty();
        if (pureLazyWeave) {
            bridgeHandle.enableLazyMode();
        } else {
            bridgeHandle.materializeAndInstallEagerly();
        }
        for (final WeaveTarget target : registered) {
            final ClassFileTransformer original = target.transformer();
            if (!registeredTransformers.containsKey(original)) {
                final Map<String, WeaveTarget> lazyTargets = lazyTargetsByTransformer.get(original);
                final ClassFileTransformer toRegister = lazyTargets != null && !lazyTargets.isEmpty()
                        ? new VerifiedLazyWeaveTransformer<>(
                                this,
                                original,
                                Map.copyOf(lazyTargets),
                                targetCountByTransformer.getOrDefault(original, 0) == 1)
                        : original;
                registeredTransformers.put(original, toRegister);
                final Set<String> targetNames =
                        wildcardTransformers.contains(original) ? Set.of() : targetNamesByTransformer.get(original);
                HookInstrumentation.addTargetedTransformer(instrumentation, toRegister, true, targetNames);
            }
        }
        return new ArrayList<>(distinctTargets);
    }

    /** Package-private test hook reporting whether the bridge has been materialized. */
    boolean isBridgeMaterialized() {
        return bridgeHandle.isMaterialized();
    }

    private PreparedTargets prepareTargets(final Instrumentation instrumentation) throws Exception {
        if (context.artifact() == null) {
            return prepareTargetsFromSource(instrumentation, new WeaveSource(spec.feature(), context, null));
        }
        try (ArtifactJarSession.JarHandle jarHandle = ArtifactJarSession.openJar(context.artifact())) {
            return prepareTargetsFromSource(instrumentation, new WeaveSource(spec.feature(), context, jarHandle.jar()));
        }
    }

    private PreparedTargets prepareTargetsFromSource(final Instrumentation instrumentation, final WeaveSource source)
            throws Exception {
        final List<WeaveTarget> prepared = new ArrayList<>();
        final long prepareStartedAt = System.nanoTime();
        try {
            for (final WeaveTarget target : spec.plan().targets().create(contract, source)) {
                if (target.type() != null && !instrumentation.isModifiableClass(target.type())) {
                    throw new IllegalStateException(spec.feature() + " target unmodifiable: "
                            + target.type().getName());
                }
                prepared.add(target);
            }
        } finally {
            HookInstallCostProbe.recordStep("prepareMs", System.nanoTime() - prepareStartedAt);
        }
        return new PreparedTargets(List.copyOf(prepared), source.loadedClasses());
    }

    /**
     * Test hook reporting whether pre-prepared targets are currently retained.
     *
     * @return {@code true} when pre-prepared targets are retained
     */
    public boolean hasPrePreparedTargets() {
        return prePreparedTargets != null;
    }

    record PreparedTargets(List<WeaveTarget> targets, List<Class<?>> loadedClasses) {}

    /**
     * Verifies every target's weave proof and confirms post-weave effects after retransformation.
     * When the hook declares lazy load-time targets that have not loaded yet, already-loaded targets
     * are verified immediately and full post-check/effect confirmation completes once every lazy
     * target loads and passes verification.
     *
     * @throws Exception if the operation fails
     */
    public void finishAfterRetransform() throws Exception {
        final long verifyStartedAt = System.nanoTime();
        final boolean confirmNow;
        synchronized (lazyLock) {
            eagerRetransformFinished = true;
            if (lazyFailed) {
                throw new IllegalStateException(spec.feature() + " lazy load-time weave failed");
            }
            if (pendingLazyOwners.isEmpty()) {
                verifyWeave();
                confirmNow = !effectsConfirmed;
                effectsConfirmed = true;
            } else {
                verifyEagerTargets();
                confirmNow = false;
            }
        }
        HookInstallCostProbe.recordStep("verifyMs", System.nanoTime() - verifyStartedAt);
        if (confirmNow) {
            final long effectsStartedAt = System.nanoTime();
            spec.effects().confirmed(this);
            HookInstallCostProbe.recordStep("effectsMs", System.nanoTime() - effectsStartedAt);
        }
    }

    private void verifyEagerTargets() {
        for (final WeaveTarget target : registered) {
            if (target.isLazyLoadTarget()) {
                continue;
            }
            final String failure = target.failure().get();
            if (failure != null) {
                throw new IllegalStateException(spec.feature() + " rewrite was not admitted: " + failure);
            }
            if (transformersWithLazyTargets.contains(target.transformer())) {
                continue;
            }
            final int matches = target.matches().getAsInt();
            if (target.expectedMatches() >= 0 && matches != target.expectedMatches()) {
                throw new IllegalStateException(spec.feature() + " rewrite was not admitted: matched " + matches
                        + " site(s) in " + target.displayName() + ", expected " + target.expectedMatches());
            }
        }
    }

    void verifyWeave() {
        for (final WeaveTarget target : registered) {
            final String failure = target.failure().get();
            if (failure != null) {
                throw new IllegalStateException(spec.feature() + " rewrite was not admitted: " + failure);
            }
            final int matches = target.matches().getAsInt();
            if (target.expectedMatches() >= 0 && matches != target.expectedMatches()) {
                throw new IllegalStateException(spec.feature() + " rewrite was not admitted: matched " + matches
                        + " site(s) in " + target.displayName() + ", expected " + target.expectedMatches());
            }
        }
        final String unproven = spec.plan().postCheck().unsatisfied(registered);
        if (unproven != null) {
            throw new IllegalStateException(spec.feature() + " post-check failed: " + unproven);
        }
    }

    void failLazyWeave(final String className, final String detail, final Throwable cause) {
        lazyFailed = true;
        pendingLazyOwners.clear();
        bridgeHandle.clearLazySlotInitializers();
        RuntimeDiagnostics.error(
                "bootstrap", spec.feature() + " lazy load-time weave failed for " + className + ": " + detail, cause);
        try {
            removeEveryTransformer();
        } catch (Throwable removalFailure) {
            FatalErrors.rethrowIfFatal(removalFailure);
            RuntimeDiagnostics.error(
                    "bootstrap",
                    spec.feature() + " lazy failure transformer removal failed for " + className,
                    removalFailure);
        }
        try {
            spec.effects().withdrawn(this);
        } catch (Throwable withdrawalFailure) {
            FatalErrors.rethrowIfFatal(withdrawalFailure);
            RuntimeDiagnostics.error(
                    "bootstrap",
                    spec.feature() + " lazy failure effect withdrawal failed for " + className,
                    withdrawalFailure);
        }
        final Runnable callback = lazyFailureCallback;
        if (callback != null) {
            try {
                callback.run();
            } catch (Throwable callbackFailure) {
                FatalErrors.rethrowIfFatal(callbackFailure);
                RuntimeDiagnostics.error(
                        "bootstrap",
                        spec.feature() + " lazy failure capability revocation failed for " + className,
                        callbackFailure);
            }
        }
    }

    private Throwable release() {
        return VerifiedInstallRollback.release(this);
    }

    private void removeEveryTransformer() {
        VerifiedInstallRollback.removeEveryTransformer(this);
    }

    /**
     * The outcome of {@link #install}: an installed handle, or the refusal code for an unadmitted host.
     * Refusal is a value so a contributor can report {@code NOT_ADMITTED} instead of {@code FAILED}.
     *
     * @param <T> the target/profile type the hook installs with
     */
    public sealed interface Attempt<T> permits Attempt.Installed, Attempt.Refused {

        /**
         * @param hook the installed handle
         * @param <T> the target/profile type the hook installs with
         */
        public record Installed<T>(VerifiedInstall<T> hook) implements Attempt<T> {}

        /**
         * @param reason the refusal code the contributor passes to {@code refused(...)}
         * @param <T> the target/profile type the hook installs with
         */
        public record Refused<T>(String reason) implements Attempt<T> {}
    }
}
