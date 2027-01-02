package dev.turboism.bootstrap.installer.modeling;

import dev.turboism.adapter.cubism.modeling.ModelingToolHostProfile;
import dev.turboism.adapter.cubism.modeling.ModelingToolLifecycleTransformer;
import dev.turboism.adapter.cubism.modeling.NativeModelingToolBridge;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Owns the exact-artifact, premain-only modeling-tool lifecycle hook and its bridge binding.
 *
 * <p>Registration and binding run through {@link VerifiedInstall}: the bridge installs before
 * transformer registration so transformed bytecode never runs unbound, the transformer registers
 * and retransforms already-loaded owners, and teardown removes the transformer, restores original
 * bytecode, and unbinds the bridge.</p>
 */
public final class VerifiedModelingToolHookInstaller implements AutoCloseable {
    static final String TARGET_ALREADY_LOADED_TWICE = "MODELING_TOOL_TARGET_DUPLICATE";
    static final String TARGET_LOADER_MISMATCH = "MODELING_TOOL_LOADER_MISMATCH";
    static final String TARGET_UNMODIFIABLE = "MODELING_TOOL_TARGET_UNMODIFIABLE";
    static final String TARGET_ENUMERATION_FAILED = "MODELING_TOOL_OWNER_ENUMERATION_FAILED";
    static final String TRANSFORM_DELTA_MISMATCH = "MODELING_TOOL_TRANSFORM_DELTA_MISMATCH";

    private static final Admission ADMISSION =
            new Admission("cubism.modeling.tool-lifecycle", PolicyCheck.SKIP, JvmCheck.ANY);

    private final Instrumentation instrumentation;
    private final AttachmentMode attachmentMode;
    private final ClassLoader hostClassLoader;
    private final ModelingToolHostProfile profile;
    private final ModelingToolLifecycleTransformer transformer;
    private final Set<String> targetInternalNames;
    private final List<String> targetBinaryNames;
    private final Runnable bindBridge;
    private final Runnable unbindBridge;
    private final LoadedClassIndex loadedClasses;
    private VerifiedInstall<ModelingToolHostProfile> handle;
    private boolean installed;
    private int stagedTargetCount;

    /**
     * Creates a new {@code VerifiedModelingToolHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param attachmentMode the attachmentMode
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param expectedArtifact the expectedArtifact
     * @param bindBridge the bindBridge
     * @param unbindBridge the unbindBridge
     */
    public VerifiedModelingToolHookInstaller(
            final Instrumentation instrumentation,
            final AttachmentMode attachmentMode,
            final ClassLoader hostClassLoader,
            final ModelingToolHostProfile profile,
            final Path expectedArtifact,
            final Runnable bindBridge,
            final Runnable unbindBridge) {
        this(
                instrumentation,
                attachmentMode,
                hostClassLoader,
                profile,
                expectedArtifact,
                bindBridge,
                unbindBridge,
                null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param attachmentMode the attachmentMode
     * @param hostClassLoader the hostClassLoader
     * @param profile the profile
     * @param expectedArtifact the expectedArtifact
     * @param bindBridge the bindBridge
     * @param unbindBridge the unbindBridge
     */
    public VerifiedModelingToolHookInstaller(
            final Instrumentation instrumentation,
            final AttachmentMode attachmentMode,
            final ClassLoader hostClassLoader,
            final ModelingToolHostProfile profile,
            final Path expectedArtifact,
            final Runnable bindBridge,
            final Runnable unbindBridge,
            final LoadedClassIndex loadedClasses) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.attachmentMode = Objects.requireNonNull(attachmentMode, "attachmentMode");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.transformer = new ModelingToolLifecycleTransformer(
                this.profile,
                hostClassLoader,
                Objects.requireNonNull(expectedArtifact, "expectedArtifact"),
                message -> dev.turboism.runtime.log.RuntimeDiagnostics.debug("modeling-tool", message));
        final Set<String> orderedInternal = new LinkedHashSet<>(transformer.targetClassNames());
        this.targetInternalNames = Set.copyOf(orderedInternal);
        this.targetBinaryNames = orderedInternal.stream()
                .map(VerifiedHookInstallerSupport::toBinaryName)
                .toList();
        this.bindBridge = Objects.requireNonNull(bindBridge, "bindBridge");
        this.unbindBridge = Objects.requireNonNull(unbindBridge, "unbindBridge");
        this.loadedClasses = loadedClasses;
    }

    /**
     * Returns the exact reviewed owner internal name this hook targets.
     *
     * @return the result
     */
    public String targetClassName() {
        return transformer.targetClassName();
    }

    /** Installs the bridge and transformer, then retransforms every already-loaded exact owner. */
    public synchronized void install() {
        if (installed) {
            return;
        }
        if (handle != null) {
            throw new IllegalStateException("Modeling-tool cleanup must finish before reinstalling.");
        }
        if (attachmentMode != AttachmentMode.PREMAIN) {
            throw new IllegalStateException("Modeling-tool lifecycle hook is premain-only.");
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException("Modeling-tool retransformation is unavailable.");
        }
        requireBridgeLinkage();
        final WeaveSpec<ModelingToolHostProfile> spec = new WeaveSpec<>(
                ADMISSION,
                "Modeling-tool",
                ctx -> Optional.of(profile),
                new WeavePlan<>(
                        (ignoredProfile, source) -> {
                            final List<Class<?>> exact = preflight(source.loadedClassIndex());
                            transformer.resetTransformedCount();
                            stagedTargetCount = exact.size();
                            final List<WeaveTarget> targets = new ArrayList<>(exact.size() + 1);
                            for (final Class<?> type : exact) {
                                targets.add(WeaveTarget.single(type, transformer, -1, () -> 0, () -> null));
                            }
                            targets.add(WeaveTarget.registeredOnlyInternalNames(transformer, targetInternalNames));
                            return List.copyOf(targets);
                        },
                        targets -> {
                            if (transformer.transformedCount() != stagedTargetCount) {
                                return TRANSFORM_DELTA_MISMATCH
                                        + ": expected " + stagedTargetCount
                                        + " transformed owner(s), got " + transformer.transformedCount();
                            }
                            return null;
                        }),
                (ignoredProfile, ctx) -> BridgeLayer.of(bindBridge::run, unbindBridge::run),
                new WeaveEffects<>() {
                    @Override
                    public void confirmed(final VerifiedInstall<ModelingToolHostProfile> h) {
                        synchronized (VerifiedModelingToolHookInstaller.this) {
                            installed = true;
                        }
                    }
                },
                WeaveSpec.Options.builder()
                        .requirePremain(true)
                        .premainOnlyMessage("Modeling-tool lifecycle hook is premain-only.")
                        .retransformUnavailableMessage("Modeling-tool retransformation is unavailable.")
                        .restorePolicy(WeaveSpec.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE)
                        .restoreObservedTargetsOnClose(true)
                        .restoreFailureMessage("native tool bytecode restore failed")
                        .build());
        final InstallContext context =
                InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses, attachmentMode);
        try {
            final var attempt = VerifiedInstall.install(spec, context);
            if (attempt instanceof VerifiedInstall.Attempt.Installed<ModelingToolHostProfile> ok) {
                handle = ok.hook();
            }
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("native tool target retransform failed", failure);
        }
    }

    private List<Class<?>> preflight(final LoadedClassIndex index) {
        final Class<?>[] loaded;
        try {
            loaded = index.all();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException(TARGET_ENUMERATION_FAILED, failure);
        }
        final var seen = new HashSet<String>();
        final List<Class<?>> exact = new ArrayList<>();
        for (final Class<?> type : loaded) {
            if (type == null || !targetBinaryNames.contains(type.getName())) continue;
            final String targetName = type.getName();
            if (type.getClassLoader() != hostClassLoader) {
                throw new IllegalStateException(TARGET_LOADER_MISMATCH + ": " + targetName);
            }
            if (!instrumentation.isModifiableClass(type)) {
                throw new IllegalStateException(TARGET_UNMODIFIABLE + ": " + targetName);
            }
            if (!seen.add(targetName)) {
                throw new IllegalStateException(TARGET_ALREADY_LOADED_TWICE + ": " + targetName);
            }
            exact.add(type);
        }
        return List.copyOf(exact);
    }

    private void requireBridgeLinkage() {
        try {
            if (HostClassCache.load(hostClassLoader, NativeModelingToolBridge.class.getName(), false)
                    != NativeModelingToolBridge.class) {
                throw new IllegalStateException("Modeling-tool bridge class identity mismatch.");
            }
        } catch (ClassNotFoundException | LinkageError failure) {
            throw new IllegalStateException("Modeling-tool bridge is not visible to the host loader.", failure);
        }
    }

    /**
     * Returns the latest fail-closed transformation outcome for this hook.
     *
     * @return the result
     */
    public ModelingToolLifecycleTransformer.Outcome transformOutcome() {
        return transformer.outcome();
    }

    @Override
    public synchronized void close() {
        installed = false;
        if (handle == null) {
            return;
        }
        handle.close();
        handle = null;
    }
}
