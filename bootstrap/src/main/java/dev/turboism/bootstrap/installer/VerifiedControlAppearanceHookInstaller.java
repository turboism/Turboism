package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.bytecode.ui.DeformerControlRowRendererMethodTransformer;
import dev.turboism.adapter.cubism.bytecode.ui.DeformerTreeRendererMethodTransformer;
import dev.turboism.adapter.cubism.bytecode.ui.ParameterRowMethodTransformer;
import dev.turboism.adapter.cubism.bytecode.ui.PartTreeRendererMethodTransformer;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.ui.appearance.control.DeformerControlRowAppearanceProvider;
import dev.turboism.ui.appearance.control.DeformerTreeControlAppearanceProvider;
import dev.turboism.ui.appearance.control.NativeDeformerControlRowAppearanceBridge;
import dev.turboism.ui.appearance.control.NativeDeformerTreeAppearanceBridge;
import dev.turboism.ui.appearance.control.NativeParameterAppearanceBridge;
import dev.turboism.ui.appearance.control.NativePartTreeAppearanceBridge;
import dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator;
import dev.turboism.ui.appearance.control.ParameterControlAppearanceProvider;
import dev.turboism.ui.appearance.control.PartTreeControlAppearanceProvider;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Owns the exact-version control-appearance transformer bundle and bridge cleanup. */
public final class VerifiedControlAppearanceHookInstaller implements AutoCloseable {
    private static final String PREFIX = "cubism.ui-control-appearance.";

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

    private VerifiedControlAppearanceHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final long hostGeneration,
            final List<ClassFileTransformer> transformers,
            final Set<String> targetClassNames,
            final NativeDeformerTreeAppearanceBridge.Selectors deformerTreeSelectors,
            final NativeDeformerControlRowAppearanceBridge.Selectors deformerControlSelectors,
            final NativeParameterAppearanceBridge.Selectors parameterSelectors,
            final NativePartTreeAppearanceBridge.Selectors partSelectors,
            final PaletteAppearanceCoordinator coordinator,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(deformerTreeSelectors, "deformerTreeSelectors");
        Objects.requireNonNull(deformerControlSelectors, "deformerControlSelectors");
        Objects.requireNonNull(parameterSelectors, "parameterSelectors");
        Objects.requireNonNull(partSelectors, "partSelectors");
        Objects.requireNonNull(coordinator, "coordinator");
        final List<ClassFileTransformer> fixedTransformers = List.copyOf(transformers);
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.ui-control-appearance",
                "control appearance",
                Set.copyOf(targetClassNames),
                () -> fixedTransformers,
                () -> {
                    NativeDeformerTreeAppearanceBridge.install(
                            hostGeneration,
                            deformerTreeSelectors,
                            new DeformerTreeControlAppearanceProvider(coordinator));
                    NativeDeformerControlRowAppearanceBridge.install(
                            hostGeneration,
                            deformerControlSelectors,
                            new DeformerControlRowAppearanceProvider(coordinator));
                    NativeParameterAppearanceBridge.install(
                            parameterSelectors, new ParameterControlAppearanceProvider(hostGeneration, coordinator));
                    NativePartTreeAppearanceBridge.install(
                            hostGeneration, partSelectors, new PartTreeControlAppearanceProvider(coordinator));
                },
                () -> {
                    NativeParameterAppearanceBridge.uninstall();
                    NativePartTreeAppearanceBridge.uninstall();
                    NativeDeformerControlRowAppearanceBridge.uninstall();
                    NativeDeformerTreeAppearanceBridge.uninstall();
                },
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.BEST_EFFORT_AFTER_BRIDGE_UNINSTALL)
                        .restoreObservedTargetsOnClose(true)
                        .useSnapshotOnRestore(true)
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
     * @param hostGeneration the hostGeneration
     * @param coordinator the coordinator
     * @return the result
     */
    public static VerifiedControlAppearanceHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final long hostGeneration,
            final PaletteAppearanceCoordinator coordinator) {
        return fromVerifiedResolver(instrumentation, resolver, hostGeneration, coordinator, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param resolver the resolver
     * @param hostGeneration the hostGeneration
     * @param coordinator the coordinator
     * @return the result
     */
    public static VerifiedControlAppearanceHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final long hostGeneration,
            final PaletteAppearanceCoordinator coordinator,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(resolver, "resolver");
        if (hostGeneration <= 0) {
            throw new IllegalArgumentException("control appearance requires an exact supported active generation");
        }
        final ClassLoader loader = resolver.hostClassLoader();
        final StaticSelector deformerRenderer = instanceMethod(resolver, "deformer-label.renderer");
        final StaticSelector deformerRowSource = instanceMethod(resolver, "deformer-row.source");
        final StaticSelector deformerSource = classSelector(resolver, "deformer-source.class");
        final StaticSelector deformerId = instanceMethod(resolver, "deformer-source.id");
        final StaticSelector artMeshSource = classSelector(resolver, "art-mesh.source-class");
        final StaticSelector artMeshId = instanceMethod(resolver, "art-mesh.source-id");
        final StaticSelector deformerControlRenderer = instanceMethod(resolver, "deformer-control.renderer");
        final StaticSelector deformerControlOuter = instanceField(resolver, "deformer-control.outer");
        final StaticSelector deformerControlOuterClass = classSelector(resolver, "deformer-control.outer-class");
        final StaticSelector deformerControlTree = staticMethod(resolver, "deformer-control.tree");
        final StaticSelector deformerControlTreeClass = classSelector(resolver, "deformer-control.tree-class");
        final StaticSelector singleClass = classSelector(resolver, "parameter.single-class");
        final StaticSelector doubleClass = classSelector(resolver, "parameter.double-class");
        final StaticSelector folderClass = classSelector(resolver, "parameter.folder-class");
        final StaticSelector singleCreate = constructor(resolver, "parameter.single-create");
        final StaticSelector singleSelection = instanceMethod(resolver, "parameter.single-selection");
        final StaticSelector doubleCreate = constructor(resolver, "parameter.double-create");
        final StaticSelector doubleSelection = instanceMethod(resolver, "parameter.double-selection");
        final StaticSelector folderCreatePrimary = constructor(resolver, "parameter.folder-create-primary");
        final StaticSelector folderCreateSecondary = constructor(resolver, "parameter.folder-create-secondary");
        final StaticSelector folderSelection = instanceMethod(resolver, "parameter.folder-selection");
        final StaticSelector parameterSource = instanceMethod(resolver, "parameter.source");
        final StaticSelector secondaryParameterSource = instanceMethod(resolver, "parameter.secondary-source");
        final StaticSelector parameterLabel = instanceField(resolver, "parameter.label");
        final StaticSelector secondaryParameterLabel = instanceField(resolver, "parameter.secondary-label");
        final StaticSelector folderSource = instanceMethod(resolver, "parameter.folder-source");
        final StaticSelector folderLabel = instanceMethod(resolver, "parameter.folder-label");
        final StaticSelector parameterSourceClass = classSelector(resolver, "parameter.source-class");
        final StaticSelector folderSourceClass = classSelector(resolver, "parameter.folder-source-class");
        final StaticSelector parameterSourceId = instanceMethod(resolver, "parameter.source-id");
        final StaticSelector folderSourceId = instanceMethod(resolver, "parameter.folder-source-id");
        final StaticSelector labelClass = classSelector(resolver, "parameter.label-class");
        final StaticSelector labelSwing = instanceMethod(resolver, "parameter.label-swing");
        final StaticSelector partRenderer = instanceMethod(resolver, "part.renderer");
        final StaticSelector partNode = classSelector(resolver, "part.node-class");
        final StaticSelector partNodeSource = instanceMethod(resolver, "part.node-source");
        final StaticSelector partSource = classSelector(resolver, "part.source-class");
        final StaticSelector partSourceId = instanceMethod(resolver, "part.source-id");
        final StaticSelector partChildren = instanceMethod(resolver, "part.source-children");
        final StaticSelector idValue = instanceMethod(resolver, "id.value");

        final List<ClassFileTransformer> transformers = List.of(
                new DeformerTreeRendererMethodTransformer(
                        deformerRenderer.ownerInternalName(),
                        deformerRenderer.memberName(),
                        deformerRenderer.descriptor(),
                        loader),
                new DeformerControlRowRendererMethodTransformer(
                        deformerControlRenderer.ownerInternalName(),
                        deformerControlRenderer.memberName(),
                        deformerControlRenderer.descriptor(),
                        loader),
                new ParameterRowMethodTransformer(
                        singleClass.ownerInternalName(),
                        Set.of(method(singleCreate), method(singleSelection)),
                        false,
                        loader),
                new ParameterRowMethodTransformer(
                        doubleClass.ownerInternalName(),
                        Set.of(method(doubleCreate), method(doubleSelection)),
                        false,
                        loader),
                new ParameterRowMethodTransformer(
                        folderClass.ownerInternalName(),
                        Set.of(method(folderCreatePrimary), method(folderCreateSecondary), method(folderSelection)),
                        true,
                        loader),
                new PartTreeRendererMethodTransformer(
                        partRenderer.ownerInternalName(),
                        partRenderer.memberName(),
                        partRenderer.descriptor(),
                        loader));
        final Set<String> targetClassNames = new LinkedHashSet<>();
        for (StaticSelector selector : List.of(
                deformerRenderer, deformerControlRenderer, singleClass, doubleClass, folderClass, partRenderer)) {
            targetClassNames.add(VerifiedHookInstallerSupport.toBinaryName(selector.ownerInternalName()));
        }

        return new VerifiedControlAppearanceHookInstaller(
                instrumentation,
                loader,
                hostGeneration,
                transformers,
                targetClassNames,
                new NativeDeformerTreeAppearanceBridge.Selectors(
                        deformerRowSource.ownerInternalName(),
                        deformerRowSource.memberName(),
                        deformerSource.ownerInternalName(),
                        deformerId.memberName(),
                        artMeshSource.ownerInternalName(),
                        artMeshId.memberName(),
                        idValue.memberName(),
                        loader),
                new NativeDeformerControlRowAppearanceBridge.Selectors(
                        deformerControlRenderer.ownerInternalName(),
                        deformerControlOuter.memberName(),
                        deformerControlOuterClass.ownerInternalName(),
                        deformerControlTree.memberName(),
                        deformerControlTreeClass.ownerInternalName(),
                        "getPathForRow",
                        deformerRowSource.ownerInternalName(),
                        deformerRowSource.memberName(),
                        deformerSource.ownerInternalName(),
                        deformerId.memberName(),
                        idValue.memberName(),
                        loader),
                new NativeParameterAppearanceBridge.Selectors(
                        singleClass.ownerInternalName(),
                        doubleClass.ownerInternalName(),
                        folderClass.ownerInternalName(),
                        parameterSource.memberName(),
                        secondaryParameterSource.memberName(),
                        folderSource.memberName(),
                        parameterLabel.memberName(),
                        secondaryParameterLabel.memberName(),
                        folderLabel.memberName(),
                        parameterSourceClass.ownerInternalName(),
                        folderSourceClass.ownerInternalName(),
                        parameterSourceId.memberName(),
                        folderSourceId.memberName(),
                        idValue.memberName(),
                        labelClass.ownerInternalName(),
                        labelSwing.memberName(),
                        loader),
                new NativePartTreeAppearanceBridge.Selectors(
                        partNode.ownerInternalName(),
                        partNodeSource.memberName(),
                        partSource.ownerInternalName(),
                        deformerSource.ownerInternalName(),
                        artMeshSource.ownerInternalName(),
                        partSourceId.memberName(),
                        idValue.memberName(),
                        partChildren.memberName(),
                        loader),
                coordinator,
                loadedClasses);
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

    private static ParameterRowMethodTransformer.MethodSelector method(final StaticSelector selector) {
        return new ParameterRowMethodTransformer.MethodSelector(selector.memberName(), selector.descriptor());
    }

    private static StaticSelector selector(
            final VerifiedMemberResolver resolver, final String suffix, final StaticSelector.Kind kind) {
        final StaticSelector selector = resolver.verifiedSelector(PREFIX + suffix);
        if (selector.kind() != kind)
            throw new IllegalArgumentException("verified control-appearance selector kind mismatch");
        return selector;
    }

    private static StaticSelector classSelector(final VerifiedMemberResolver resolver, final String suffix) {
        return selector(resolver, suffix, StaticSelector.Kind.CLASS);
    }

    private static StaticSelector constructor(final VerifiedMemberResolver resolver, final String suffix) {
        return selector(resolver, suffix, StaticSelector.Kind.CONSTRUCTOR);
    }

    private static StaticSelector instanceMethod(final VerifiedMemberResolver resolver, final String suffix) {
        final StaticSelector selector = selector(resolver, suffix, StaticSelector.Kind.METHOD);
        if ((selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("verified control-appearance selector must be an instance method");
        }
        return selector;
    }

    private static StaticSelector staticMethod(final VerifiedMemberResolver resolver, final String suffix) {
        final StaticSelector selector = selector(resolver, suffix, StaticSelector.Kind.METHOD);
        if ((selector.requiredAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("verified control-appearance selector must be a static method");
        }
        return selector;
    }

    private static StaticSelector instanceField(final VerifiedMemberResolver resolver, final String suffix) {
        final StaticSelector selector = selector(resolver, suffix, StaticSelector.Kind.FIELD);
        if ((selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0) {
            throw new IllegalArgumentException("verified control-appearance selector must be an instance field");
        }
        return selector;
    }
}
