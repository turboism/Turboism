package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.DeformerLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.DrawableLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.NativeDeformerLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.NativeDrawableLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.NativePartLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.test.Stubs;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Verifies exact-selector installation, cleanup, and selector validation for object hook installers. */
class VerifiedObjectHookInstallersTest {

    @Test
    void drawableHookInstallerRetransformsLoadedTargetsAndRejectsInvalidSelectors() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(calls, FormTarget.class, SourceTarget.class);
        final DrawableLifecycleCoordinator coordinator = new DrawableLifecycleCoordinator();
        final CubismModelAccess access = unavailableAccess();
        final NativeDrawableLifecycleBridge bridge =
                new NativeDrawableLifecycleBridge(coordinator, access, ignored -> null, ignored -> null);

        try (VerifiedDrawableHookInstaller installer = new VerifiedDrawableHookInstaller(
                instrumentation,
                methodSelector(
                        VerifiedDrawableHookInstaller.DRAWABLE_OPACITY_ALIAS, FormTarget.class, "setOpacity", "(F)V"),
                methodSelector(
                        VerifiedDrawableHookInstaller.CONTROLLABLE_VISIBLE_ALIAS,
                        SourceTarget.class,
                        "setVisible",
                        "(Z)V"),
                methodSelector(
                        VerifiedDrawableHookInstaller.CONTROLLABLE_LOCKED_ALIAS,
                        SourceTarget.class,
                        "setLocked",
                        "(Z)V"),
                FormTarget.class.getClassLoader(),
                bridge,
                null)) {
            installer.install();
        }

        assertEquals("add:true", calls.get(0));
        assertTrue(calls.contains("retransform:" + FormTarget.class.getName()));
        assertTrue(calls.contains("retransform:" + SourceTarget.class.getName()));
        assertEquals("remove", calls.get(calls.size() - 1));

        // Wrong descriptor is rejected fail-closed before instrumentation is touched.
        assertThrows(
                IllegalArgumentException.class,
                () -> new VerifiedDrawableHookInstaller(
                        instrumentation,
                        methodSelector(
                                VerifiedDrawableHookInstaller.DRAWABLE_OPACITY_ALIAS,
                                FormTarget.class,
                                "setOpacity",
                                "(I)V"),
                        methodSelector(
                                VerifiedDrawableHookInstaller.CONTROLLABLE_VISIBLE_ALIAS,
                                SourceTarget.class,
                                "setVisible",
                                "(Z)V"),
                        methodSelector(
                                VerifiedDrawableHookInstaller.CONTROLLABLE_LOCKED_ALIAS,
                                SourceTarget.class,
                                "setLocked",
                                "(Z)V"),
                        FormTarget.class.getClassLoader(),
                        bridge,
                        null));
        coordinator.close();
    }

    @Test
    void deformerHookInstallerRetransformsLoadedTargetsAndRejectsInvalidSelectors() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation =
                fakeInstrumentation(calls, FormTarget.class, SourceTarget.class, RotationTarget.class);
        final DeformerLifecycleCoordinator coordinator = new DeformerLifecycleCoordinator();
        final CubismModelAccess access = unavailableAccess();
        final NativeDeformerLifecycleBridge bridge = new NativeDeformerLifecycleBridge(
                coordinator, access, ignored -> null, ignored -> null, ignored -> null);

        try (VerifiedDeformerHookInstaller installer = new VerifiedDeformerHookInstaller(
                instrumentation,
                methodSelector(
                        VerifiedDeformerHookInstaller.DEFORMER_OPACITY_ALIAS, FormTarget.class, "setOpacity", "(F)V"),
                methodSelector(
                        VerifiedDeformerHookInstaller.CONTROLLABLE_VISIBLE_ALIAS,
                        SourceTarget.class,
                        "setVisible",
                        "(Z)V"),
                methodSelector(
                        VerifiedDeformerHookInstaller.CONTROLLABLE_LOCKED_ALIAS,
                        SourceTarget.class,
                        "setLocked",
                        "(Z)V"),
                methodSelector(
                        VerifiedDeformerHookInstaller.ROTATION_BASE_ANGLE_ALIAS,
                        RotationTarget.class,
                        "setBaseAngle",
                        "(F)V"),
                FormTarget.class.getClassLoader(),
                bridge,
                null)) {
            installer.install();
        }

        assertTrue(calls.contains("retransform:" + FormTarget.class.getName()));
        assertTrue(calls.contains("retransform:" + SourceTarget.class.getName()));
        assertTrue(calls.contains("retransform:" + RotationTarget.class.getName()));

        assertThrows(
                IllegalArgumentException.class,
                () -> new VerifiedDeformerHookInstaller(
                        instrumentation,
                        methodSelector(
                                VerifiedDeformerHookInstaller.DEFORMER_OPACITY_ALIAS,
                                FormTarget.class,
                                "setOpacity",
                                "(F)V"),
                        methodSelector(
                                VerifiedDeformerHookInstaller.CONTROLLABLE_VISIBLE_ALIAS,
                                SourceTarget.class,
                                "setVisible",
                                "(Z)V"),
                        methodSelector(
                                VerifiedDeformerHookInstaller.CONTROLLABLE_LOCKED_ALIAS,
                                FormTarget.class,
                                "setLocked",
                                "(Z)V"),
                        methodSelector(
                                VerifiedDeformerHookInstaller.ROTATION_BASE_ANGLE_ALIAS,
                                RotationTarget.class,
                                "setBaseAngle",
                                "(F)V"),
                        FormTarget.class.getClassLoader(),
                        bridge,
                        null));
        coordinator.close();
    }

    @Test
    void partHookInstallerSupportsOptionalPartFormOpacityForCubism53AndAbove() throws Exception {
        final List<String> calls50 = new ArrayList<>();
        final Instrumentation instrumentation50 = fakeInstrumentation(calls50, SourceTarget.class, FormTarget.class);
        final PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator();
        final CubismModelAccess access = unavailableAccess();
        final NativePartLifecycleBridge bridge =
                new NativePartLifecycleBridge(coordinator, access, ignored -> null, ignored -> null);

        // Cubism 5.0-5.2: setOpacity selector is null (absent), only setLocalName is instrumented.
        try (VerifiedPartHookInstaller installer = new VerifiedPartHookInstaller(
                instrumentation50,
                methodSelector(
                        VerifiedPartHookInstaller.PART_SET_NAME_ALIAS,
                        SourceTarget.class,
                        "setLocalName",
                        "(Ljava/lang/String;)V"),
                null,
                SourceTarget.class.getClassLoader(),
                bridge,
                null)) {
            installer.install();
        }
        assertTrue(calls50.contains("retransform:" + SourceTarget.class.getName()));
        assertFalse(calls50.contains("retransform:" + FormTarget.class.getName()));

        // Cubism 5.3+: both setLocalName and CPartForm#setOpacity are instrumented.
        final List<String> calls53 = new ArrayList<>();
        final Instrumentation instrumentation53 = fakeInstrumentation(calls53, SourceTarget.class, FormTarget.class);
        try (VerifiedPartHookInstaller installer = new VerifiedPartHookInstaller(
                instrumentation53,
                methodSelector(
                        VerifiedPartHookInstaller.PART_SET_NAME_ALIAS,
                        SourceTarget.class,
                        "setLocalName",
                        "(Ljava/lang/String;)V"),
                methodSelector(
                        VerifiedPartHookInstaller.PART_SET_OPACITY_ALIAS, FormTarget.class, "setOpacity", "(F)V"),
                SourceTarget.class.getClassLoader(),
                bridge,
                null)) {
            installer.install();
        }
        coordinator.close();
        assertTrue(calls53.contains("retransform:" + SourceTarget.class.getName()));
        assertTrue(calls53.contains("retransform:" + FormTarget.class.getName()));
    }

    private static Instrumentation fakeInstrumentation(final List<String> calls, final Class<?>... loaded) {
        return (Instrumentation) Proxy.newProxyInstance(
                VerifiedObjectHookInstallersTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "addTransformer" -> {
                        calls.add("add:" + arguments[1]);
                        yield null;
                    }
                    case "getAllLoadedClasses" -> loaded;
                    case "isModifiableClass" -> true;
                    case "retransformClasses" -> {
                        for (Class<?> c : (Class<?>[]) arguments[0]) {
                            calls.add("retransform:" + c.getName());
                        }
                        yield null;
                    }
                    case "removeTransformer" -> {
                        calls.add("remove");
                        yield true;
                    }
                    default -> Stubs.defaultValue(method.getReturnType());
                });
    }

    private static StaticSelector methodSelector(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.method(
                alias, owner.getName().replace('.', '/'), name, descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static CubismModelAccess unavailableAccess() {
        return () -> {
            throw new IllegalStateException();
        };
    }

    public static final class FormTarget {
        public void setOpacity(final float value) {}
    }

    public static final class SourceTarget {
        public void setVisible(final boolean value) {}

        public void setLocked(final boolean value) {}

        public void setLocalName(final String value) {}
    }

    public static final class RotationTarget {
        public void setBaseAngle(final float value) {}
    }
}
