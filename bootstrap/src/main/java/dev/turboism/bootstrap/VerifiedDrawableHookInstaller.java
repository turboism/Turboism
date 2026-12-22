package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.lifecycle.DrawableLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.DrawableNativeMethodTransformer;
import dev.turboism.adapter.cubism.lifecycle.NativeDrawableLifecycleBridge;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import java.lang.instrument.Instrumentation;
import java.util.Objects;
import java.util.Set;

/** Installs and owns the exact native drawable lifecycle transformer. */
final class VerifiedDrawableHookInstaller implements AutoCloseable {

    static final String DRAWABLE_OPACITY_ALIAS = "cubism.editor-model.drawable-form.set-opacity";
    static final String CONTROLLABLE_VISIBLE_ALIAS = "cubism.editor-model.parameter-controllable-source.set-visible";
    static final String CONTROLLABLE_LOCKED_ALIAS = "cubism.editor-model.parameter-controllable-source.set-locked";
    static final String ART_MESH_FORM_CLASS_ALIAS = "cubism.editor-history.semantic.art-mesh-form.class";
    static final String ART_MESH_FORM_SOURCE_ALIAS = "cubism.editor-history.semantic.art-mesh-form.source";
    static final String ART_MESH_SOURCE_CLASS_ALIAS = "cubism.editor-model.art-mesh-source.class";
    static final String SOURCE_ID_ALIAS = "cubism.editor-model.parameter-controllable-source.id";
    static final String ID_VALUE_ALIAS = "cubism.editor-model.id.value";

    private final HookInstallSession session;

    VerifiedDrawableHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector opacity,
            final StaticSelector visible,
            final StaticSelector locked,
            final ClassLoader hostClassLoader,
            final NativeDrawableLifecycleBridge bridge,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(bridge, "bridge");
        requireInstanceMethod(opacity, "(F)V", DRAWABLE_OPACITY_ALIAS);
        requireInstanceMethod(visible, "(Z)V", CONTROLLABLE_VISIBLE_ALIAS);
        requireInstanceMethod(locked, "(Z)V", CONTROLLABLE_LOCKED_ALIAS);
        if (!visible.ownerInternalName().equals(locked.ownerInternalName())) {
            throw new IllegalArgumentException(
                    "Verified drawable visibility and lock selectors must share an owner class.");
        }
        final DrawableNativeMethodTransformer transformer = new DrawableNativeMethodTransformer(
                opacity.ownerInternalName(),
                opacity.memberName(),
                opacity.descriptor(),
                visible.ownerInternalName(),
                visible.memberName(),
                visible.descriptor(),
                locked.memberName(),
                locked.descriptor(),
                hostClassLoader);
        this.session = HookInstallSession.builder(
                        instrumentation,
                        hostClassLoader,
                        Set.of(
                                VerifiedHookInstallerSupport.toBinaryName(opacity.ownerInternalName()),
                                VerifiedHookInstallerSupport.toBinaryName(visible.ownerInternalName())))
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(
                        () -> NativeDrawableLifecycleBridge.install(bridge),
                        () -> NativeDrawableLifecycleBridge.uninstall(bridge))
                .build();
    }

    static VerifiedDrawableHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final DrawableLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(resolver, "resolver");
        final StaticSelector opacity = resolver.verifiedSelector(DRAWABLE_OPACITY_ALIAS);
        final StaticSelector visible = resolver.verifiedSelector(CONTROLLABLE_VISIBLE_ALIAS);
        final StaticSelector locked = resolver.verifiedSelector(CONTROLLABLE_LOCKED_ALIAS);
        resolver.verifiedSelector(ART_MESH_FORM_CLASS_ALIAS);
        resolver.verifiedSelector(ART_MESH_FORM_SOURCE_ALIAS);
        resolver.verifiedSelector(ART_MESH_SOURCE_CLASS_ALIAS);
        resolver.verifiedSelector(SOURCE_ID_ALIAS);
        resolver.verifiedSelector(ID_VALUE_ALIAS);
        final NativeDrawableLifecycleBridge bridge =
                new NativeDrawableLifecycleBridge(coordinator, modelAccess, resolver);
        return new VerifiedDrawableHookInstaller(
                instrumentation, opacity, visible, locked, hostClassLoader, bridge, loadedClasses);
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
                    "Verified drawable selector " + alias + " must be an instance method " + expectedDescriptor + ".");
        }
    }
}
