package dev.turboism.bootstrap.installer.lifecycle;

import dev.turboism.adapter.cubism.lifecycle.NativeParameterLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterNativeMethodTransformer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Installs and owns the exact native parameter lifecycle transformer. */
public final class VerifiedParameterHookInstaller implements AutoCloseable {

    static final String PARAMETER_OPERATION_ALIAS = "cubism.editor-model.parameter-operation.set-value";
    static final String PARAMETER_SOURCE_ID_ALIAS = "cubism.editor-model.parameter-source.id";
    static final String PARAMETER_ID_VALUE_ALIAS = "cubism.editor-model.id.value";

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

    /**
     * Creates a new {@code VerifiedParameterHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param selector the selector
     * @param sourceId the sourceId
     * @param idValue the idValue
     * @param hostClassLoader the hostClassLoader
     * @param coordinator the coordinator
     * @param modelAccess the modelAccess
     */
    public VerifiedParameterHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector selector,
            final StaticSelector sourceId,
            final StaticSelector idValue,
            final ClassLoader hostClassLoader,
            final ParameterLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess) {
        this(instrumentation, selector, sourceId, idValue, hostClassLoader, coordinator, modelAccess, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param selector the selector
     * @param sourceId the sourceId
     * @param idValue the idValue
     * @param hostClassLoader the hostClassLoader
     * @param coordinator the coordinator
     * @param modelAccess the modelAccess
     */
    public VerifiedParameterHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector selector,
            final StaticSelector sourceId,
            final StaticSelector idValue,
            final ClassLoader hostClassLoader,
            final ParameterLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final ParameterNativeMethodTransformer transformer = new ParameterNativeMethodTransformer(
                selector.ownerInternalName(),
                selector.memberName(),
                selector.descriptor(),
                hostClassLoader,
                sourceId.ownerInternalName(),
                sourceId.memberName(),
                sourceId.descriptor(),
                idValue.ownerInternalName(),
                idValue.memberName(),
                idValue.descriptor());
        final NativeParameterLifecycleBridge bridge = new NativeParameterLifecycleBridge(coordinator, modelAccess);
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.parameter-lifecycle",
                "parameter lifecycle",
                Set.of(VerifiedHookInstallerSupport.toBinaryName(selector.ownerInternalName())),
                () -> List.of(transformer),
                () -> NativeParameterLifecycleBridge.install(bridge),
                () -> NativeParameterLifecycleBridge.uninstall(bridge),
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.NONE)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Class retransformation is unavailable.")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
    }

    /**
     * Executes {@code fromVerifiedResolver}.
     *
     * @param instrumentation the instrumentation
     * @param resolver the resolver
     * @param hostClassLoader the hostClassLoader
     * @param coordinator the coordinator
     * @param modelAccess the modelAccess
     * @return the result
     */
    public static VerifiedParameterHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final ParameterLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess) {
        return fromVerifiedResolver(instrumentation, resolver, hostClassLoader, coordinator, modelAccess, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param resolver the resolver
     * @param hostClassLoader the hostClassLoader
     * @param coordinator the coordinator
     * @param modelAccess the modelAccess
     * @return the result
     */
    public static VerifiedParameterHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final ParameterLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final LoadedClassIndex loadedClasses) {
        final StaticSelector selector =
                Objects.requireNonNull(resolver, "resolver").verifiedSelector(PARAMETER_OPERATION_ALIAS);
        final StaticSelector sourceId = resolver.verifiedSelector(PARAMETER_SOURCE_ID_ALIAS);
        final StaticSelector idValue = resolver.verifiedSelector(PARAMETER_ID_VALUE_ALIAS);
        if (selector.kind() != StaticSelector.Kind.METHOD
                || sourceId.kind() != StaticSelector.Kind.METHOD
                || idValue.kind() != StaticSelector.Kind.METHOD
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || (sourceId.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || (idValue.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("Verified parameter operation must be an instance method.");
        }
        return new VerifiedParameterHookInstaller(
                instrumentation, selector, sourceId, idValue, hostClassLoader, coordinator, modelAccess, loadedClasses);
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        if (handle != null) {
            return;
        }
        final var attempt = VerifiedInstall.install(spec, context);
        if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
            handle = ok.hook();
        }
    }

    @Override
    public synchronized void close() {
        final VerifiedInstall<String> toClose = handle;
        handle = null;
        if (toClose != null) {
            toClose.close();
        }
    }
}
