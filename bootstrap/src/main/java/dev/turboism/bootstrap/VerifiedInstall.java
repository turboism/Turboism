package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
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

    private final WeaveSpec<T> spec;
    private final InstallContext context;
    private final T contract;
    private final WeaveDeferral.LazyBridgeHandle<T> bridgeHandle;
    private final List<WeaveTarget> registered = new ArrayList<>();
    private final Map<ClassFileTransformer, ClassFileTransformer> registeredTransformers = new IdentityHashMap<>();
    private final Set<String> pendingLazyOwners = ConcurrentHashMap.newKeySet();
    private final Set<String> wovenLazyOwners = ConcurrentHashMap.newKeySet();
    private final Set<ClassFileTransformer> transformersWithLazyTargets =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private final Object lazyLock = new Object();
    private volatile PreparedTargets prePreparedTargets;
    private volatile boolean eagerRetransformFinished;
    private volatile boolean lazyFailed;
    private volatile boolean effectsConfirmed;
    private volatile Runnable lazyFailureCallback;
    private volatile boolean restoreAllLoadedLazyTargets;
    private volatile List<Class<?>> lastScannedTargets = List.of();
    private volatile boolean closed;
    private boolean restored;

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
            if (WeaveDeferral.current() != null) {
                // A binding pass collects the weave so the phase can retransform in hook order.
                WeaveDeferral.defer(installed.hook());
            } else if (BatchRetransform.isWeaveBatchActive()) {
                installed.hook().deferToBatchRetransform();
            } else {
                installed.hook().weave();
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

    /** Registers a callback invoked when a lazy load-time weave fails verification. */
    void setLazyFailureCallback(final Runnable callback) {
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
        lastScannedTargets = List.of();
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
    boolean supportsParallelPrepare() {
        return spec.plan().parallelPrepare();
    }

    private void deferToBatchRetransform() throws Exception {
        BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return context.instrumentation();
            }

            @Override
            public List<Class<?>> prepareAndRegister() throws Exception {
                return VerifiedInstall.this.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() throws Exception {
                VerifiedInstall.this.finishAfterRetransform();
            }

            @Override
            public void weave() throws Exception {
                VerifiedInstall.this.weave();
            }

            @Override
            public void resetAfterBatchRollback() {
                VerifiedInstall.this.resetAfterBatchRollback();
            }
        });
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
    void prepareReadOnly() throws Exception {
        prePreparedTargets = null;
        final Instrumentation instrumentation = context.instrumentation();
        checkInstallPreconditions(instrumentation);
        prePreparedTargets = prepareTargets(instrumentation);
    }

    private void checkInstallPreconditions(final Instrumentation instrumentation) {
        final WeaveSpec.Options options = spec.options();
        if (options.requirePremain() && context.attachmentMode() != AttachmentMode.PREMAIN) {
            throw new IllegalStateException(
                    options.premainOnlyMessage() != null
                            ? options.premainOnlyMessage()
                            : spec.feature() + " lifecycle hook is premain-only.");
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException(
                    options.retransformUnavailableMessage() != null
                            ? options.retransformUnavailableMessage()
                            : spec.feature() + " host cannot be transformed");
        }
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
        checkInstallPreconditions(instrumentation);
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
                        ? new LazyWeaveTransformer(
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
        final List<String> postScanNames = spec.options().postRegisterScanBinaryNames();
        if (!postScanNames.isEmpty()) {
            final List<Class<?>> scanned = new ArrayList<>();
            for (final Class<?> loaded : context.loadedClassIndex().select(postScanNames, context.hostLoader())) {
                if (instrumentation.isModifiableClass(loaded)) {
                    scanned.add(loaded);
                    distinctTargets.add(loaded);
                }
            }
            this.lastScannedTargets = List.copyOf(scanned);
        } else {
            this.lastScannedTargets = List.of();
        }
        return new ArrayList<>(distinctTargets);
    }

    /** Package-private accessor for targets discovered during post-registration scanning. */
    List<Class<?>> lastScannedTargets() {
        return lastScannedTargets;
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

    /** Package-private test hook reporting whether pre-prepared targets are currently retained. */
    boolean hasPrePreparedTargets() {
        return prePreparedTargets != null;
    }

    private record PreparedTargets(List<WeaveTarget> targets, List<Class<?>> loadedClasses) {}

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

    private void verifyWeave() {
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

    private void failLazyWeave(final String className, final String detail, final Throwable cause) {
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

    /**
     * Wraps a transformer that covers one or more unloaded lazy targets so first-load weaving runs
     * match-count and post-weave verification fail-closed without triggering eager class loading.
     */
    private final class LazyWeaveTransformer implements ClassFileTransformer {

        private final ClassFileTransformer delegate;
        private final Map<String, WeaveTarget> lazyTargetsByOwner;
        private final boolean singleTargetForTransformer;

        private LazyWeaveTransformer(
                final ClassFileTransformer delegate,
                final Map<String, WeaveTarget> lazyTargetsByOwner,
                final boolean singleTargetForTransformer) {
            this.delegate = delegate;
            this.lazyTargetsByOwner = lazyTargetsByOwner;
            this.singleTargetForTransformer = singleTargetForTransformer;
        }

        @Override
        public byte[] transform(
                final ClassLoader loader,
                final String className,
                final Class<?> classBeingRedefined,
                final ProtectionDomain protectionDomain,
                final byte[] classfileBuffer)
                throws IllegalClassFormatException {
            return transform(null, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
        }

        @Override
        public byte[] transform(
                final Module module,
                final ClassLoader loader,
                final String className,
                final Class<?> classBeingRedefined,
                final ProtectionDomain protectionDomain,
                final byte[] classfileBuffer)
                throws IllegalClassFormatException {
            if (lazyFailed || closed) {
                return null;
            }
            final WeaveTarget lazyTarget = className == null ? null : lazyTargetsByOwner.get(className);
            if (lazyTarget == null) {
                return invokeDelegate(
                        module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
            }
            synchronized (lazyLock) {
                if (lazyFailed || closed) {
                    return null;
                }
                if (!pendingLazyOwners.contains(className)) {
                    return invokeDelegate(
                            module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                }
                final int beforeMatches = lazyTarget.matches().getAsInt();
                final boolean captureLazySlots = bridgeHandle.shouldCaptureLazySlots();
                final Set<String> emittedSlotKeys = captureLazySlots ? new LinkedHashSet<>() : Set.of();
                final byte[] transformed;
                try (AutoCloseable ignoredCapture =
                        captureLazySlots ? SlotBridgeEmitter.captureSlotKeys(emittedSlotKeys) : null) {
                    transformed = invokeDelegate(
                            module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failLazyWeave(
                            className, "transformer threw " + failure.getClass().getSimpleName(), failure);
                    return null;
                }
                final String failureMessage = lazyTarget.failure().get();
                if (failureMessage != null) {
                    failLazyWeave(className, "rewrite was not admitted: " + failureMessage, null);
                    return null;
                }
                final int afterMatches = lazyTarget.matches().getAsInt();
                final int expected = lazyTarget.expectedMatches();
                if (expected > 0) {
                    if (transformed == null) {
                        failLazyWeave(
                                className,
                                "rewrite returned null bytecode for " + lazyTarget.displayName() + ", expected "
                                        + expected + " match(es)",
                                null);
                        return null;
                    }
                    if (afterMatches <= beforeMatches) {
                        failLazyWeave(
                                className,
                                "rewrite did not match in " + lazyTarget.displayName() + " (matches=" + afterMatches
                                        + ", expected=" + expected + ")",
                                null);
                        return null;
                    }
                    if (afterMatches > expected) {
                        failLazyWeave(
                                className,
                                "matched " + afterMatches + " site(s) in " + lazyTarget.displayName() + ", expected "
                                        + expected,
                                null);
                        return null;
                    }
                    if (singleTargetForTransformer && afterMatches != expected) {
                        failLazyWeave(
                                className,
                                "matched " + afterMatches + " site(s) in " + lazyTarget.displayName() + ", expected "
                                        + expected,
                                null);
                        return null;
                    }
                } else if (expected == 0 && afterMatches != 0) {
                    failLazyWeave(
                            className,
                            "matched " + afterMatches + " site(s) in " + lazyTarget.displayName() + ", expected 0",
                            null);
                    return null;
                }
                pendingLazyOwners.remove(className);
                if (transformed != null) {
                    wovenLazyOwners.add(className);
                }
                if (pendingLazyOwners.isEmpty() && eagerRetransformFinished) {
                    try {
                        verifyWeave();
                        spec.effects().confirmed(VerifiedInstall.this);
                        effectsConfirmed = true;
                    } catch (Throwable verificationFailure) {
                        FatalErrors.rethrowIfFatal(verificationFailure);
                        wovenLazyOwners.remove(className);
                        failLazyWeave(className, verificationFailure.getMessage(), verificationFailure);
                        return null;
                    }
                }
                if (captureLazySlots && !emittedSlotKeys.isEmpty()) {
                    bridgeHandle.registerLazySlots(emittedSlotKeys);
                }
                return transformed;
            }
        }

        private byte[] invokeDelegate(
                final Module module,
                final ClassLoader loader,
                final String className,
                final Class<?> classBeingRedefined,
                final ProtectionDomain protectionDomain,
                final byte[] classfileBuffer)
                throws IllegalClassFormatException {
            return delegate.transform(
                    module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
        }
    }

    /**
     * Removes every registration, withdraws the hook's side effects, restores the original bytecode and
     * closes the bridge last.
     *
     * @return the merged failure, or {@code null} when the handle is settled
     */
    private synchronized Throwable release() {
        prePreparedTargets = null;
        if (closed) {
            return null;
        }
        bridgeHandle.beginClose();
        final Throwable removed = attempt(this::removeEveryTransformer);
        final Throwable withdrawn = attempt(() -> spec.effects().withdrawn(this));
        final WeaveSpec.Options options = spec.options();
        final WeaveSpec.RestorePolicy restorePolicy = options.restorePolicy();
        if (restorePolicy == WeaveSpec.RestorePolicy.NONE) {
            restored = registeredTransformers.isEmpty();
            final Throwable bridgeFailure = attempt(bridgeHandle::closeIfMaterialized);
            closed = removed == null;
            return FatalErrors.mergeForCleanup(FatalErrors.mergeForCleanup(removed, withdrawn), bridgeFailure);
        }
        if (restorePolicy == WeaveSpec.RestorePolicy.BEST_EFFORT_AFTER_BRIDGE_UNINSTALL) {
            final Throwable bridgeFailure = attempt(bridgeHandle::closeIfMaterialized);
            final Set<Class<?>> owners = collectRestoreOwners();
            BatchRetransform.restoreBestEffortOrDefer(context.instrumentation(), owners);
            restored = registeredTransformers.isEmpty();
            closed = removed == null;
            return FatalErrors.mergeForCleanup(FatalErrors.mergeForCleanup(removed, withdrawn), bridgeFailure);
        }
        final java.util.function.Function<Throwable, RuntimeException> restoreFailureWrapper =
                options.restoreFailureMessage() != null
                        ? failure -> new IllegalStateException(options.restoreFailureMessage(), failure)
                        : null;
        if (BatchRetransform.isRestoreBatchActive() && removed == null && withdrawn == null) {
            final Set<Class<?>> owners = collectRestoreOwners();
            if (owners.isEmpty()) {
                restored = registeredTransformers.isEmpty();
                final Throwable bridgeFailure = attempt(bridgeHandle::closeIfMaterialized);
                closed = true;
                return bridgeFailure;
            }
            BatchRetransform.restoreOrDefer(
                    context.instrumentation(),
                    owners,
                    () -> {
                        synchronized (VerifiedInstall.this) {
                            restored = registeredTransformers.isEmpty();
                            final Throwable bridgeFailure = attempt(bridgeHandle::closeIfMaterialized);
                            closed = true;
                            if (bridgeFailure != null) {
                                throw FatalErrors.propagate(bridgeFailure);
                            }
                        }
                    },
                    restoreFailureWrapper);
            return null;
        }
        if (restorePolicy == WeaveSpec.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE && removed != null) {
            restored = false;
            return FatalErrors.mergeForCleanup(removed, withdrawn);
        }
        Throwable restoredBytes = attempt(this::restoreOriginalDefinitions);
        if (restoredBytes != null && restoreFailureWrapper != null && !(restoredBytes instanceof Error)) {
            restoredBytes = restoreFailureWrapper.apply(restoredBytes);
        }
        if (restorePolicy == WeaveSpec.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE && restoredBytes != null) {
            restored = false;
            return FatalErrors.mergeForCleanup(FatalErrors.mergeForCleanup(removed, withdrawn), restoredBytes);
        }
        final Throwable bridgeFailure = attempt(bridgeHandle::closeIfMaterialized);
        // A registration that could not be removed and a restoration that failed are the two
        // retryable steps: either one leaves the handle open so a second close can finish the job
        // under RETRYABLE_BEFORE_BRIDGE_CLOSE. Under ALWAYS, the handle settles after one attempt.
        closed = restorePolicy == WeaveSpec.RestorePolicy.ALWAYS || (removed == null && restoredBytes == null);
        return FatalErrors.mergeForCleanup(
                FatalErrors.mergeForCleanup(removed, withdrawn),
                FatalErrors.mergeForCleanup(restoredBytes, bridgeFailure));
    }

    /**
     * Removes every registration in reverse spec order, never abandoning the rest when one removal
     * fails. A transformer declared against several classes is removed once.
     *
     * @throws RuntimeException the merged removal failure, thrown after every registration was attempted
     */
    private void removeEveryTransformer() {
        final List<WeaveTarget> reverse = new ArrayList<>(registered);
        Collections.reverse(reverse);
        final Set<ClassFileTransformer> attempted = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable failure = null;
        synchronized (lazyLock) {
            for (final WeaveTarget target : reverse) {
                final ClassFileTransformer original = target.transformer();
                if (!attempted.add(original)) {
                    continue;
                }
                final ClassFileTransformer registeredTransformer = registeredTransformers.get(original);
                if (registeredTransformer == null) continue;
                final Throwable removal = attempt(() -> remove(registeredTransformer));
                if (removal == null) registeredTransformers.remove(original);
                failure = FatalErrors.mergeForCleanup(failure, removal);
            }
        }
        if (failure != null) {
            throw FatalErrors.propagate(failure);
        }
    }

    /**
     * Removes one registration and treats a {@code false} verdict as a failure: an instrumentation that
     * reports the transformer as never registered has not proven that this hook's weave is gone.
     *
     * @param transformer the registration to remove
     */
    private void remove(final ClassFileTransformer transformer) {
        if (!context.instrumentation().removeTransformer(transformer)
                && !spec.options().lenientRemoval()) {
            throw new IllegalStateException(spec.feature() + " transformer removal not proven: "
                    + transformer.getClass().getName());
        }
    }

    /**
     * Restores the original JVM definition of every class this hook rewrote. Removing the registration
     * already detaches the weave, so one {@code retransformClasses} call over the touched owners is the
     * whole proof: the JVM replays the chain on the pre-weave bytes and the host definition returns to
     * its official body.
     *
     * <p>A registration that survived removal still rewrites the class during that replay, so the
     * handle reports an unproven restoration and stays open for a retry.</p>
     */
    private Set<Class<?>> collectRestoreOwners() {
        final WeaveSpec.Options options = spec.options();
        final LoadedClassIndex snapshot = options.useSnapshotOnRestore() ? context.loadedClassIndex() : null;
        return VerifiedHookInstallerSupport.collectRestoreOwners(
                context.instrumentation(),
                context.hostLoader(),
                snapshot,
                registered,
                wovenLazyOwners,
                restoreAllLoadedLazyTargets,
                options.restoreObservedTargetsOnClose(),
                options.checkModifiableOnRestore());
    }

    private void restoreOriginalDefinitions() throws Exception {
        final Set<Class<?>> owners = collectRestoreOwners();
        if (owners.isEmpty()) {
            restored = registeredTransformers.isEmpty();
            return;
        }
        final Class<?>[] targets = owners.toArray(Class<?>[]::new);
        if (spec.options().checkModifiableOnRestore()) {
            for (final Class<?> owner : targets) {
                if (!context.instrumentation().isModifiableClass(owner)) {
                    throw new IllegalStateException(spec.feature() + " owner is not modifiable: " + owner.getName());
                }
            }
        }
        final Throwable batchFailure = attempt(() -> context.instrumentation().retransformClasses(targets));
        if (batchFailure == null) {
            restored = registeredTransformers.isEmpty();
            return;
        }
        if (targets.length == 1) {
            throw FatalErrors.propagate(batchFailure);
        }
        // Replay single-owner restoration when batch retransformation fails so sibling classes recover.
        Throwable merged = null;
        for (final Class<?> owner : targets) {
            merged = FatalErrors.mergeForCleanup(
                    merged, attempt(() -> context.instrumentation().retransformClasses(owner)));
        }
        throw FatalErrors.propagate(merged != null ? merged : batchFailure);
    }

    /**
     * Runs one cleanup step, keeping its failure for the merged report. The fatal rethrow is delayed until
     * every mandatory step has run: {@link FatalErrors#mergeForCleanup} then prioritises the fatal failure
     * over the ordinary ones, so a fatal condition never abandons a class that still has to be restored.
     *
     * @param step the step to run
     * @return the step's failure, or {@code null}
     */
    private static Throwable attempt(final Step step) {
        try {
            step.run();
            return null;
        } catch (Exception | Error failure) {
            // @containment-exempt: the close sequence runs every step and rethrows via FatalErrors.propagate of the
            // merged failure
            return failure;
        }
    }

    /** One cleanable step of the close sequence. */
    @FunctionalInterface
    private interface Step {
        public void run() throws Exception;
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
