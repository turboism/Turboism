package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.editor.NativeSelectionChangeBridge;
import dev.turboism.adapter.cubism.editor.NativeSelectionChangeTransformer;
import dev.turboism.mapping.verification.StaticSelector;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Verifies fail-closed selector validation and clean bridge lifecycle in VerifiedSelectionChangeHookInstaller. */
final class VerifiedSelectionChangeHookInstallerTest {

    @AfterEach
    void cleanup() {
        System.getProperties().remove(NativeSelectionChangeBridge.CALLBACK_KEY);
    }

    @Test
    void installsAndRemovesBridgeSlotAndTransformerCleanly() throws Exception {
        final List<ClassFileTransformer> registered = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(registered);
        final ClassLoader loader = getClass().getClassLoader();
        final StaticSelector setSelector = new StaticSelector(
                VerifiedSelectionChangeHookInstaller.SET_SELECTION_ALIAS,
                VerifiedSelectionChangeHookInstaller.SET_SELECTION_ALIAS,
                StaticSelector.Kind.METHOD,
                NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME,
                NativeSelectionChangeTransformer.SET_SELECTION_NAME,
                NativeSelectionChangeTransformer.SET_SELECTION_DESCRIPTOR,
                StaticSelector.ACCESS_PUBLIC,
                StaticSelector.ACCESS_STATIC);
        final StaticSelector refreshSelector = new StaticSelector(
                VerifiedSelectionChangeHookInstaller.REFRESH_SELECTION_ALIAS,
                VerifiedSelectionChangeHookInstaller.REFRESH_SELECTION_ALIAS,
                StaticSelector.Kind.METHOD,
                NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME,
                NativeSelectionChangeTransformer.REFRESH_SELECTION_NAME,
                NativeSelectionChangeTransformer.REFRESH_SELECTION_DESCRIPTOR,
                StaticSelector.ACCESS_PUBLIC,
                StaticSelector.ACCESS_STATIC);

        try (VerifiedSelectionChangeHookInstaller installer =
                new VerifiedSelectionChangeHookInstaller(instrumentation, setSelector, refreshSelector, loader)) {
            installer.install();
            assertEquals(1, registered.size());
            assertSame(
                    NativeSelectionChangeBridge.ingress(),
                    System.getProperties().get(NativeSelectionChangeBridge.CALLBACK_KEY));
        }

        assertEquals(0, registered.size());
        assertNull(System.getProperties().get(NativeSelectionChangeBridge.CALLBACK_KEY));
    }

    @Test
    void rejectsWrongDescriptorOrStaticSelectorFailClosed() {
        final Instrumentation instrumentation = fakeInstrumentation(new ArrayList<>());
        final ClassLoader loader = getClass().getClassLoader();
        final StaticSelector badDescriptor = new StaticSelector(
                VerifiedSelectionChangeHookInstaller.SET_SELECTION_ALIAS,
                VerifiedSelectionChangeHookInstaller.SET_SELECTION_ALIAS,
                StaticSelector.Kind.METHOD,
                NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME,
                NativeSelectionChangeTransformer.SET_SELECTION_NAME,
                "()V",
                StaticSelector.ACCESS_PUBLIC,
                StaticSelector.ACCESS_STATIC);
        final StaticSelector validRefresh = new StaticSelector(
                VerifiedSelectionChangeHookInstaller.REFRESH_SELECTION_ALIAS,
                VerifiedSelectionChangeHookInstaller.REFRESH_SELECTION_ALIAS,
                StaticSelector.Kind.METHOD,
                NativeSelectionChangeTransformer.OWNER_INTERNAL_NAME,
                NativeSelectionChangeTransformer.REFRESH_SELECTION_NAME,
                NativeSelectionChangeTransformer.REFRESH_SELECTION_DESCRIPTOR,
                StaticSelector.ACCESS_PUBLIC,
                StaticSelector.ACCESS_STATIC);

        assertThrows(
                IllegalArgumentException.class,
                () -> new VerifiedSelectionChangeHookInstaller(instrumentation, badDescriptor, validRefresh, loader));
    }

    private static Instrumentation fakeInstrumentation(final List<ClassFileTransformer> registered) {
        return (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> new Class<?>[0];
                    case "addTransformer" -> {
                        registered.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> registered.remove(args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
