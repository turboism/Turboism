package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.lifecycle.DeformerLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.DeformerNativeMethodTransformer;
import dev.turboism.adapter.cubism.lifecycle.NativeDeformerLifecycleBridge;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import java.lang.instrument.Instrumentation;
import java.util.Objects;
import java.util.Set;

/** Installs and owns the exact native deformer lifecycle transformer. */
final class VerifiedDeformerHookInstaller implements AutoCloseable {

    static final String DEFORMER_OPACITY_ALIAS = "cubism.editor-model.deformer-form.set-opacity";
    static final String CONTROLLABLE_VISIBLE_ALIAS = "cubism.editor-model.parameter-controllable-source.set-visible";
    static final String CONTROLLABLE_LOCKED_ALIAS = "cubism.editor-model.parameter-controllable-source.set-locked";
    static final String ROTATION_BASE_ANGLE_ALIAS = "cubism.editor-model.rotation-source.set-base-angle";
    static final String DEFORMER_FORM_SOURCE_ALIAS = "cubism.editor-history.semantic.deformer-form.source";
    static final String WARP_SOURCE_CLASS_ALIAS = "cubism.editor-model.warp-source.class";
    static final String ROTATION_SOURCE_CLASS_ALIAS = "cubism.editor-model.rotation-source.class";
    static final String SOURCE_ID_ALIAS = "cubism.editor-model.parameter-controllable-source.id";
    static final String ID_VALUE_ALIAS = "cubism.editor-model.id.value";

    private final HookInstallSession session;

    VerifiedDeformerHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector opacity,
            final StaticSelector visible,
            final StaticSelector locked,
            final StaticSelector baseAngle,
            final ClassLoader hostClassLoader,
            final NativeDeformerLifecycleBridge bridge,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(bridge, "bridge");
        requireInstanceMethod(opacity, "(F)V", DEFORMER_OPACITY_ALIAS);
        requireInstanceMethod(visible, "(Z)V", CONTROLLABLE_VISIBLE_ALIAS);
        requireInstanceMethod(locked, "(Z)V", CONTROLLABLE_LOCKED_ALIAS);
        requireInstanceMethod(baseAngle, "(F)V", ROTATION_BASE_ANGLE_ALIAS);
        if (!visible.ownerInternalName().equals(locked.ownerInternalName())) {
            throw new IllegalArgumentException(
                    "Verified deformer visibility and lock selectors must share an owner class.");
        }
        final DeformerNativeMethodTransformer transformer = new DeformerNativeMethodTransformer(
                opacity.ownerInternalName(),
                opacity.memberName(),
                opacity.descriptor(),
                visible.ownerInternalName(),
                visible.memberName(),
                visible.descriptor(),
                locked.memberName(),
                locked.descriptor(),
                baseAngle.ownerInternalName(),
                baseAngle.memberName(),
                baseAngle.descriptor(),
                hostClassLoader);
        this.session = HookInstallSession.builder(
                        instrumentation,
                        hostClassLoader,
                        Set.of(
                                VerifiedHookInstallerSupport.toBinaryName(opacity.ownerInternalName()),
                                VerifiedHookInstallerSupport.toBinaryName(visible.ownerInternalName()),
                                VerifiedHookInstallerSupport.toBinaryName(baseAngle.ownerInternalName())))
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(
                        () -> NativeDeformerLifecycleBridge.install(bridge),
                        () -> NativeDeformerLifecycleBridge.uninstall(bridge))
                .build();
    }

    static VerifiedDeformerHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final DeformerLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(resolver, "resolver");
        final StaticSelector opacity = resolver.verifiedSelector(DEFORMER_OPACITY_ALIAS);
        final StaticSelector visible = resolver.verifiedSelector(CONTROLLABLE_VISIBLE_ALIAS);
        final StaticSelector locked = resolver.verifiedSelector(CONTROLLABLE_LOCKED_ALIAS);
        final StaticSelector baseAngle = resolver.verifiedSelector(ROTATION_BASE_ANGLE_ALIAS);
        resolver.verifiedSelector(DEFORMER_FORM_SOURCE_ALIAS);
        resolver.verifiedSelector(WARP_SOURCE_CLASS_ALIAS);
        resolver.verifiedSelector(ROTATION_SOURCE_CLASS_ALIAS);
        resolver.verifiedSelector(SOURCE_ID_ALIAS);
        resolver.verifiedSelector(ID_VALUE_ALIAS);
        final NativeDeformerLifecycleBridge bridge =
                new NativeDeformerLifecycleBridge(coordinator, modelAccess, resolver);
        return new VerifiedDeformerHookInstaller(
                instrumentation, opacity, visible, locked, baseAngle, hostClassLoader, bridge, loadedClasses);
    }

    void install() throws Exception {
        session.install();
    }

    @Override
    public void close() {
        session.close();
    }

    private static void requireInstanceMethod(
            final StaticSelector selector, final String expectedDescriptor, final String alias) {
        if (selector.kind() != StaticSelector.Kind.METHOD
                || (selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || !expectedDescriptor.equals(selector.descriptor())) {
            throw new IllegalArgumentException(
                    "Verified deformer selector " + alias + " must be an instance method " + expectedDescriptor + ".");
        }
    }
}
