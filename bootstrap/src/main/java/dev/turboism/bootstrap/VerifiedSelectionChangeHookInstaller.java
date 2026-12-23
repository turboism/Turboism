package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.editor.NativeSelectionChangeBridge;
import dev.turboism.adapter.cubism.editor.NativeSelectionChangeTransformer;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.instrument.Instrumentation;
import java.util.Objects;
import java.util.Set;

/**
 * Installs and owns the verified {@code CEUpdateManager} selection-change transformer and its
 * loader-neutral {@link System#getProperties()} callback slot.
 */
final class VerifiedSelectionChangeHookInstaller implements AutoCloseable {

    static final String SET_SELECTION_ALIAS = "cubism.editor-model.update-manager.set-selection";
    static final String REFRESH_SELECTION_ALIAS = "cubism.editor-model.update-manager.refresh-selection";

    private static final int ACCESS_PUBLIC = 0x0001;

    private final HookInstallSession session;
    private final NativeSelectionChangeTransformer transformer;

    VerifiedSelectionChangeHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector setSelection,
            final StaticSelector refreshSelection,
            final ClassLoader hostClassLoader) {
        this(instrumentation, setSelection, refreshSelection, hostClassLoader, null);
    }

    VerifiedSelectionChangeHookInstaller(
            final Instrumentation instrumentation,
            final StaticSelector setSelection,
            final StaticSelector refreshSelection,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        verifySelectors(setSelection, refreshSelection);
        final Runnable ingress = NativeSelectionChangeBridge.ingress();
        this.transformer = new NativeSelectionChangeTransformer(
                setSelection.ownerInternalName(),
                setSelection.memberName(),
                setSelection.descriptor(),
                refreshSelection.memberName(),
                refreshSelection.descriptor(),
                hostClassLoader,
                NativeSelectionChangeBridge.CALLBACK_KEY);
        this.session = HookInstallSession.builder(
                        instrumentation,
                        hostClassLoader,
                        Set.of(VerifiedHookInstallerSupport.toBinaryName(setSelection.ownerInternalName())))
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(
                        () -> System.getProperties().put(NativeSelectionChangeBridge.CALLBACK_KEY, ingress),
                        () -> System.getProperties().remove(NativeSelectionChangeBridge.CALLBACK_KEY, ingress))
                .restorePolicy(HookInstallSession.RestorePolicy.BEST_EFFORT_AFTER_BRIDGE_UNINSTALL)
                .build();
    }

    static VerifiedSelectionChangeHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader) {
        return fromVerifiedResolver(instrumentation, resolver, hostClassLoader, null);
    }

    static VerifiedSelectionChangeHookInstaller fromVerifiedResolver(
            final Instrumentation instrumentation,
            final VerifiedMemberResolver resolver,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses) {
        final StaticSelector setSelection =
                Objects.requireNonNull(resolver, "resolver").verifiedSelector(SET_SELECTION_ALIAS);
        final StaticSelector refreshSelection = resolver.verifiedSelector(REFRESH_SELECTION_ALIAS);
        verifySelectors(setSelection, refreshSelection);
        return new VerifiedSelectionChangeHookInstaller(
                instrumentation, setSelection, refreshSelection, hostClassLoader, loadedClasses);
    }

    private static void verifySelectors(final StaticSelector setSelection, final StaticSelector refreshSelection) {
        Objects.requireNonNull(setSelection, "setSelection");
        Objects.requireNonNull(refreshSelection, "refreshSelection");
        if (setSelection.kind() != StaticSelector.Kind.METHOD
                || refreshSelection.kind() != StaticSelector.Kind.METHOD
                || (setSelection.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || (refreshSelection.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC) == 0
                || (setSelection.requiredAccessFlags() & ACCESS_PUBLIC) == 0
                || (refreshSelection.requiredAccessFlags() & ACCESS_PUBLIC) == 0) {
            throw new IllegalArgumentException("Verified selection-change selectors must be public instance methods.");
        }
        if (!setSelection.ownerInternalName().equals(refreshSelection.ownerInternalName())
                || !NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME.equals(setSelection.ownerInternalName())
                || !NativeSelectionChangeTransformer.SET_SELECTION_NAME.equals(setSelection.memberName())
                || !NativeSelectionChangeTransformer.SET_SELECTION_DESCRIPTOR.equals(setSelection.descriptor())
                || !NativeSelectionChangeTransformer.REFRESH_SELECTION_NAME.equals(refreshSelection.memberName())
                || !NativeSelectionChangeTransformer.REFRESH_SELECTION_DESCRIPTOR.equals(
                        refreshSelection.descriptor())) {
            throw new IllegalArgumentException(
                    "Verified selection-change selectors did not match expected CEUpdateManager contract.");
        }
    }

    void install() throws Exception {
        session.install();
    }

    NativeSelectionChangeTransformer transformer() {
        return transformer;
    }

    @Override
    public void close() {
        session.close();
    }
}
