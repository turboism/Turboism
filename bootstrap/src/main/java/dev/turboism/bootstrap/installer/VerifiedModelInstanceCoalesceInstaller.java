package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceBridge;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceDependencies;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceTarget;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.HookEnvironment;
import dev.turboism.bootstrap.HookInstrumentation;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
import dev.turboism.bootstrap.PolicyCheck;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.core.reflect.HostClassCache;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;

/**
 * Exact admission, dependency-body verification and restoration for the native
 * model-instance coalescer.
 *
 * <p>The three rewritten classes are pinned through the existing reviewed
 * model-update class evidence. Every method the state machine invokes or the
 * transformer rewrites is compared against the official artifact bytes before any
 * retransformation is published, and close restores each class to its original JVM
 * definition.</p>
 */
public final class VerifiedModelInstanceCoalesceInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.model-instance-update-coalesce";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);

    private static final String DOCUMENT = ModelInstanceCoalesceDependencies.DOCUMENT_OWNER;
    private static final String UNDO_GROUP = ModelInstanceCoalesceDependencies.UNDO_GROUP_OWNER;

    private static final List<ReviewedHostContract.Candidate<ModelInstanceCoalesceTarget>> CANDIDATES =
            ReviewedHostContract.candidates(
                    ModelInstanceCoalesceTarget.targetClasses(), ModelInstanceCoalesceTarget::new);

    private final Instrumentation instrumentation;
    private final ModelInstanceCoalesceTarget target;
    private final Class<?> source;
    private final Class<?> document;
    private final Class<?> editMode;
    private final Class<?> undoManager;
    private final Class<?> undoGroup;
    private final ModelInstanceCoalesceTransformer transformer;
    private final ModelInstanceCoalesceBridge bridge;
    private boolean installed;
    private boolean restored;

    /**
     * Executes {@code admitted}.
     *
     * @param artifact the artifact
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     */
    public static boolean admitted(final Path artifact, final boolean requested, final int jvm) {
        // This hook's switch is the persisted preference, so the startup policy is never consulted.
        return VerifiedInstall.admits(
                ADMISSION, null, requested, jvm, () -> ReviewedHostContract.resolved(artifact, CANDIDATES));
    }

    /**
     * Declares the five host classes verified during constructor preparation so the phase pass can
     * pre-capture their loaded bytes in a single batch.
     * @param environment the environment
     * @return the result
     */
    public static Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        final InstallContext context = InstallContext.of(environment);
        if (!admitted(context.artifact(), true, context.jvmFeature())) {
            return List.of();
        }
        final List<Class<?>> targets = new ArrayList<>(5);
        for (final String owner : List.of(
                ModelInstanceCoalesceTarget.SOURCE_OWNER,
                DOCUMENT,
                ModelInstanceCoalesceTarget.EDIT_MODE_OWNER,
                ModelInstanceCoalesceTarget.UNDO_MANAGER_OWNER,
                UNDO_GROUP)) {
            VerifiedHookInstallerSupport.addPrecaptureClass(
                    targets,
                    context.instrumentation(),
                    VerifiedHookInstallerSupport.loadClassForPrecapture(context.hostLoader(), owner));
        }
        return targets;
    }

    /**
     * Creates a new {@code VerifiedModelInstanceCoalesceInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     * @throws Exception if the operation fails
     */
    public VerifiedModelInstanceCoalesceInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) throws Exception {
        final var contract = ReviewedHostContract.requireBound(
                ReviewedHostContract.resolve(artifact, CANDIDATES), "model-instance coalescing");
        target = contract.contract();
        if (Runtime.version().feature() < 17) {
            throw new IllegalArgumentException("model-instance coalescing requires JVM17+");
        }
        this.instrumentation = instrumentation;
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException("retransform unavailable");
        }
        source = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(ModelInstanceCoalesceTarget.SOURCE_OWNER), false);
        document = HostClassCache.load(loader, VerifiedHookInstallerSupport.toBinaryName(DOCUMENT), false);
        editMode = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(ModelInstanceCoalesceTarget.EDIT_MODE_OWNER), false);
        undoManager = HostClassCache.load(
                loader,
                VerifiedHookInstallerSupport.toBinaryName(ModelInstanceCoalesceTarget.UNDO_MANAGER_OWNER),
                false);
        undoGroup = HostClassCache.load(loader, VerifiedHookInstallerSupport.toBinaryName(UNDO_GROUP), false);

        final List<Class<?>> verificationTypes = List.of(source, document, editMode, undoManager, undoGroup);
        for (final Class<?> type : verificationTypes) {
            VerifiedHookInstallerSupport.attestClassSource(
                    type, loader, artifact, "model-instance coalescer dependency loader/source mismatch");
        }
        final Map<Class<?>, byte[]> observed = new HashMap<>(VerifiedHookInstallerSupport.captureLoadedBytes(
                instrumentation,
                verificationTypes,
                "model-instance coalescer dependency unmodifiable",
                "model-instance coalescer dependency inspection absent",
                null));
        try (var jarHandle = dev.turboism.mapping.verification.ArtifactJarSession.openJar(artifact)) {
            final JarFile jar = jarHandle.jar();
            for (final Class<?> type : verificationTypes) {
                verifyMethod(instrumentation, jar, type, observed);
            }
            transformer = new ModelInstanceCoalesceTransformer(
                    loader,
                    artifact,
                    VerifiedHookInstallerSupport.readReferenceBytes(jar, source),
                    VerifiedHookInstallerSupport.readReferenceBytes(jar, editMode),
                    VerifiedHookInstallerSupport.readReferenceBytes(jar, undoManager));
        }
        bridge = new ModelInstanceCoalesceBridge(loader);
        contract.requireUnchanged(artifact);
    }

    private static void verifyMethod(
            final Instrumentation instrumentation,
            final JarFile jar,
            final Class<?> type,
            final Map<Class<?>, byte[]> observed)
            throws Exception {
        for (final Dependency dependency : dependenciesFor(type)) {
            byte[] actual = observed.get(type);
            if (actual == null) {
                actual = VerifiedHookInstallerSupport.captureLoadedBytes(
                        instrumentation,
                        type,
                        "model-instance coalescer dependency unmodifiable",
                        "model-instance coalescer dependency inspection absent");
                observed.put(type, actual);
            }
            final String owner = type.getName().replace('.', '/');
            final var expected = ReviewedMethodShape.read(
                    VerifiedHookInstallerSupport.readReferenceBytes(jar, type),
                    owner,
                    dependency.name(),
                    dependency.descriptor());
            if (expected == null) {
                throw new IllegalStateException("reviewed coalescer dependency absent: " + owner + "."
                        + dependency.name() + dependency.descriptor());
            }
            final var found = ReviewedMethodShape.read(actual, owner, dependency.name(), dependency.descriptor());
            if (!expected.equals(found)) {
                throw new IllegalStateException(
                        "model-instance coalescer dependency body changed: " + owner + "." + dependency.name());
            }
        }
    }

    private static List<Dependency> dependenciesFor(final Class<?> type) {
        final String internalName = type.getName().replace('.', '/');
        return ModelInstanceCoalesceDependencies.forOwner(internalName).stream()
                .map(member -> new Dependency(member.name(), member.descriptor()))
                .toList();
    }

    private record Dependency(String name, String descriptor) {}

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        if (installed) return;
        BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return instrumentation;
            }

            @Override
            public List<Class<?>> prepareAndRegister() throws Exception {
                return VerifiedModelInstanceCoalesceInstaller.this.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() {
                VerifiedModelInstanceCoalesceInstaller.this.finishAfterRetransform();
            }

            @Override
            public void weave() throws Exception {
                VerifiedModelInstanceCoalesceInstaller.this.weaveInline();
            }

            @Override
            public void resetAfterBatchRollback() {
                VerifiedModelInstanceCoalesceInstaller.this.resetAfterBatchRollback();
            }
        });
    }

    private synchronized List<Class<?>> prepareAndRegister() throws Exception {
        if (installed) {
            return List.of();
        }
        for (final Class<?> type : List.of(source, editMode, undoManager)) {
            if (!instrumentation.isModifiableClass(type)) {
                throw new IllegalStateException("model-instance coalescer target unmodifiable: " + type.getName());
            }
        }
        bridge.install();
        HookInstrumentation.addTargetedTransformer(
                instrumentation,
                transformer,
                true,
                Set.of(
                        ModelInstanceCoalesceTarget.SOURCE_OWNER,
                        ModelInstanceCoalesceTarget.EDIT_MODE_OWNER,
                        ModelInstanceCoalesceTarget.UNDO_MANAGER_OWNER));
        installed = true;
        return List.of(source, editMode, undoManager);
    }

    private synchronized void finishAfterRetransform() {
        if (transformer.matches() != 4 || transformer.failure() != null) {
            throw new IllegalStateException("model-instance coalescer seams not admitted: " + transformer.failure());
        }
    }

    private synchronized void weaveInline() throws Exception {
        if (installed) return;
        try {
            final List<Class<?>> targets = prepareAndRegister();
            if (!targets.isEmpty()) {
                VerifiedHookInstallerSupport.retransformAll(instrumentation, targets);
            }
            finishAfterRetransform();
        } catch (Exception | Error failure) {
            VerifiedHookInstallerSupport.closeOnInstallFailure(failure, this);
            throw failure;
        }
    }

    private synchronized void resetAfterBatchRollback() {
        close();
        transformer.resetState();
        restored = false;
    }

    @Override
    public synchronized void close() {
        bridge.close();
        if (!installed) return;
        instrumentation.removeTransformer(transformer);
        final Set<String> woven = transformer.wovenOwners();
        if (woven.isEmpty()) {
            installed = false;
            return;
        }
        final List<Class<?>> targets = new ArrayList<>(3);
        for (final Class<?> type : List.of(source, editMode, undoManager)) {
            if (woven.contains(type.getName().replace('.', '/')) && instrumentation.isModifiableClass(type)) {
                targets.add(type);
            }
        }
        BatchRetransform.restoreOrDefer(
                instrumentation,
                targets,
                () -> {
                    synchronized (VerifiedModelInstanceCoalesceInstaller.this) {
                        restored = true;
                        installed = false;
                    }
                },
                failure -> new IllegalStateException("model-instance coalescer restoration failed", failure));
    }

    /**
     * Executes {@code restored}.
     *
     * @return the result
     */
    public boolean restored() {
        return restored;
    }

    /**
     * Reviewed generation bound to the actual artifact.
     *
     * @return the result
     */
    public String sourceVersion() {
        return target.version();
    }

    /**
     * Coalescer counters for the installation log.
     *
     * @return the result
     */
    public Map<String, Long> snapshot() {
        return bridge.snapshot();
    }
}
