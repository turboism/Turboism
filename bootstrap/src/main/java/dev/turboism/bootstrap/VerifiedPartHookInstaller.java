package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.lifecycle.NativePartLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartNativeMethodTransformer;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import java.lang.instrument.Instrumentation;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** Installs and owns the exact native part lifecycle transformer. */
final class VerifiedPartHookInstaller implements AutoCloseable {

    static final String PART_SET_NAME_ALIAS = "cubism.editor-model.part-source.set-local-name";
    static final String PART_SET_OPACITY_ALIAS = "cubism.editor-model.part-form.set-opacity";
    static final String PART_SOURCE_CLASS_ALIAS = "cubism.editor-model.part-source.class";
    static final String PART_SOURCE_ID_ALIAS = "cubism.editor-model.part-source.id";
    static final String PART_ID_VALUE_ALIAS = "cubism.editor-model.part-id.value";
    static final String PART_FORM_CLASS_ALIAS = "cubism.editor-model.part-form.class";
    static final String PART_CURRENT_KEYFORM_ALIAS = "cubism.editor-model.part.current-keyform";
    static final String PART_SOURCE_ALIAS = "cubism.editor-model.part.source";
    static final String MODEL_PARTS_ALIAS = "cubism.editor-model.model.parts";

    private final HookInstallSession session;

    VerifiedPartHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector setName,
            final StaticSelector setOpacity,
            final ClassLoader hostClassLoader,
            final NativePartLifecycleBridge bridge,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(bridge, "bridge");
        requireInstanceMethod(setName, "(Ljava/lang/String;)V", PART_SET_NAME_ALIAS);
        if (setOpacity != null) {
            requireInstanceMethod(setOpacity, "(F)V", PART_SET_OPACITY_ALIAS);
        }
        final PartNativeMethodTransformer transformer = new PartNativeMethodTransformer(
                setName.ownerInternalName(),
                setName.memberName(),
                setName.descriptor(),
                setOpacity == null ? null : setOpacity.ownerInternalName(),
                setOpacity == null ? null : setOpacity.memberName(),
                setOpacity == null ? null : setOpacity.descriptor(),
                hostClassLoader);
        final Set<String> targets = new LinkedHashSet<>();
        targets.add(VerifiedHookInstallerSupport.toBinaryName(setName.ownerInternalName()));
        if (setOpacity != null) {
            targets.add(VerifiedHookInstallerSupport.toBinaryName(setOpacity.ownerInternalName()));
        }
        this.session = HookInstallSession.builder(instrumentation, hostClassLoader, Set.copyOf(targets))
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(
                        () -> NativePartLifecycleBridge.install(bridge),
                        () -> NativePartLifecycleBridge.uninstall(bridge))
                .build();
    }

    static VerifiedPartHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final PartLifecycleCoordinator coordinator,
            final CubismModelAccess modelAccess,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(resolver, "resolver");
        final StaticSelector setName = resolver.verifiedSelector(PART_SET_NAME_ALIAS);
        resolver.verifiedSelector(PART_SOURCE_CLASS_ALIAS);
        resolver.verifiedSelector(PART_SOURCE_ID_ALIAS);
        resolver.verifiedSelector(PART_ID_VALUE_ALIAS);
        StaticSelector setOpacity = null;
        if (resolver.hasAlias(PART_SET_OPACITY_ALIAS)
                && resolver.hasAlias(PART_FORM_CLASS_ALIAS)
                && resolver.hasAlias(PART_CURRENT_KEYFORM_ALIAS)
                && resolver.hasAlias(PART_SOURCE_ALIAS)
                && resolver.hasAlias(MODEL_PARTS_ALIAS)) {
            setOpacity = resolver.verifiedSelector(PART_SET_OPACITY_ALIAS);
        }
        final NativePartLifecycleBridge bridge = new NativePartLifecycleBridge(coordinator, modelAccess, resolver);
        return new VerifiedPartHookInstaller(
                instrumentation, setName, setOpacity, hostClassLoader, bridge, loadedClasses);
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
                    "Verified part selector " + alias + " must be an instance method " + expectedDescriptor + ".");
        }
    }
}
