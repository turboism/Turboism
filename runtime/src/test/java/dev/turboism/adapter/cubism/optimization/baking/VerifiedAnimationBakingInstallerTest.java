package dev.turboism.adapter.cubism.optimization.baking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class VerifiedAnimationBakingInstallerTest {

    @AfterEach
    void tearDown() {
        AnimationBakingBridge.unpublish();
        AnimationBakingBridge.resetForTesting();
    }

    @Test
    void installsInPremainAndDetachesCleanlyOnClose() {
        final List<ClassFileTransformer> registered = new ArrayList<>();
        final List<String> diagnostics = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(new Class<?>[0], registered);

        final VerifiedAnimationBakingInstaller.Installation installation =
                VerifiedAnimationBakingInstaller.install(instrumentation, diagnostics::add);

        assertEquals(VerifiedAnimationBakingInstaller.Status.INSTALLED, installation.status());
        assertEquals(1, registered.size());
        assertTrue(AnimationBakingBridge.isPublished());
        assertEquals(List.of("ANIMATION_BAKING_INSTALLED"), diagnostics);

        installation.close();
        assertEquals(VerifiedAnimationBakingInstaller.Status.CLOSED, installation.status());
        assertTrue(registered.isEmpty());
        assertFalse(AnimationBakingBridge.isPublished());
    }

    @Test
    void declinesInstallationWhenAnyTargetClassIsAlreadyLoaded() {
        final List<ClassFileTransformer> registered = new ArrayList<>();
        final List<String> diagnostics = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(new Class<?>[] {String.class}, registered);

        final VerifiedAnimationBakingInstaller.Installation installation = VerifiedAnimationBakingInstaller.install(
                instrumentation, Set.of(String.class.getName()), diagnostics::add);

        assertEquals(VerifiedAnimationBakingInstaller.Status.TARGET_ALREADY_LOADED, installation.status());
        assertTrue(registered.isEmpty());
        assertFalse(AnimationBakingBridge.isPublished());
        assertEquals(List.of("ANIMATION_BAKING_TARGET_ALREADY_LOADED"), diagnostics);
    }

    private static Instrumentation fakeInstrumentation(
            final Class<?>[] loadedClasses, final List<ClassFileTransformer> registered) {
        return (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAllLoadedClasses" -> loadedClasses;
                    case "addTransformer" -> {
                        registered.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> registered.remove(args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
