package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.installer.ui.VerifiedDockTabPopupHookInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedFloatingFrameDisposeHookInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedFloatingTabCloseHookInstaller;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.LoadedClassSnapshot;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.test.Stubs;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Pins the one-enumeration-per-phase contract: every hook of a phase pass shares one
 * {@link Instrumentation#getAllLoadedClasses()} sample, and a new phase or an explicit
 * invalidation samples again.
 */
class LoadedClassSnapshotTest {

    @Test
    void onePhasePassEnumeratesTheLoadedClassesOnceForEveryRetransformingHook() throws Exception {
        final AtomicInteger enumerations = new AtomicInteger();
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = countingInstrumentation(enumerations, retransformed);
        final LoadedClassSnapshot phase = new LoadedClassSnapshot(instrumentation);

        for (int hook = 0; hook < 5; hook++) {
            VerifiedHookInstallerSupport.retransformIfLoaded(
                    instrumentation, phase.current(), Set.of(Target.class.getName()), Target.class.getClassLoader());
        }

        assertEquals(1, enumerations.get(), "one phase pass must enumerate the loaded classes once");
        assertEquals(5, retransformed.size(), "every hook must still reach its loaded target");
        assertTrue(retransformed.stream().allMatch(type -> type == Target.class));
    }

    @Test
    void aHookThatDefinesAClassTheSampleCannotAnswerForInvalidatesAndRefreshesIncludingDependencies() {
        final AtomicInteger enumerations = new AtomicInteger();
        final List<Class<?>> loadedInJvm = new ArrayList<>();
        loadedInJvm.add(Target.class);
        final Instrumentation instrumentation = dynamicInstrumentation(enumerations, loadedInJvm, new ArrayList<>());
        final LoadedClassSnapshot phase = new LoadedClassSnapshot(instrumentation);

        final LoadedClassIndex first = phase.current();
        assertSame(first, phase.current(), "a phase pass must reuse its sample");
        assertEquals(1, enumerations.get());
        assertFalse(first.containsName(Other.class.getName(), Other.class.getClassLoader()));
        assertFalse(first.containsName(Dependency.class.getName(), Dependency.class.getClassLoader()));

        // The sample already answers for Target, so re-observing it keeps the sample untouched.
        phase.invalidateUnlessContains(List.of(Target.class));
        assertSame(first, phase.current(), "a class the sample answers for must not drop it");
        assertEquals(1, enumerations.get());
        assertEquals(1, first.size());

        // Simulate a hook prepare loading both a target class and a non-target dependency class.
        loadedInJvm.add(Other.class);
        loadedInJvm.add(Dependency.class);
        phase.invalidateUnlessContains(List.of(Other.class));
        final LoadedClassIndex refreshed = phase.current();

        assertNotSame(first, refreshed, "missing class must invalidate and refresh the snapshot");
        assertEquals(2, enumerations.get(), "refresh must perform a full getAllLoadedClasses() enumeration");
        assertTrue(refreshed.containsName(Other.class.getName(), Other.class.getClassLoader()));
        assertTrue(refreshed.containsName(Dependency.class.getName(), Dependency.class.getClassLoader()));
        assertEquals(List.of(Dependency.class), refreshed.named(Dependency.class.getName()));
        assertEquals(
                List.of(Dependency.class),
                refreshed.select(Set.of(Dependency.class.getName()), Dependency.class.getClassLoader()));
        assertEquals(3, refreshed.size());
        assertEquals(3, refreshed.all().length);

        // Ending the phase drops the retained snapshot so a subsequent read enumerates fresh.
        phase.endPhase();
        final LoadedClassIndex afterEnd = phase.current();
        assertNotSame(refreshed, afterEnd, "after endPhase(), a new sample must be captured");
        assertEquals(3, enumerations.get());
    }

    @Test
    void aNewPhaseStartsFromItsOwnSample() {
        final AtomicInteger enumerations = new AtomicInteger();
        final Instrumentation instrumentation = countingInstrumentation(enumerations, new ArrayList<>());

        final LoadedClassIndex premain = new LoadedClassSnapshot(instrumentation).current();
        final LoadedClassIndex hostResolved = new LoadedClassSnapshot(instrumentation).current();

        assertNotSame(premain, hostResolved, "each phase must own its snapshot");
        assertEquals(2, enumerations.get());
    }

    @Test
    void indexesNamesSoALookupDoesNotScanEveryLoadedClass() {
        final Instrumentation instrumentation = countingInstrumentation(new AtomicInteger(), new ArrayList<>());
        final LoadedClassIndex index = LoadedClassIndex.snapshot(instrumentation);

        assertTrue(index.containsName(Target.class.getName()));
        assertTrue(index.containsName(Target.class.getName(), Target.class.getClassLoader()));
        assertFalse(index.containsName(Target.class.getName(), new FixtureLoader()));
        assertFalse(index.containsName("absent.Fixture"));
        assertEquals(
                List.of(Target.class), index.select(Set.of(Target.class.getName()), Target.class.getClassLoader()));
        assertEquals(List.of(), index.select(Set.of(Target.class.getName()), new FixtureLoader()));
    }

    @Test
    void anEnvironmentWithoutInstrumentationFailsOnlyWhenTheSnapshotIsRead() {
        final HookEnvironment environment = HookEnvironment.builder().build();

        assertThrows(IllegalStateException.class, environment::loadedClasses);
    }

    @Test
    void threeRealInstallersOfOnePhasePassShareOneEnumeration() throws Exception {
        final AtomicInteger enumerations = new AtomicInteger();
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = countingInstrumentation(enumerations, retransformed);
        final LoadedClassIndex phase = new LoadedClassSnapshot(instrumentation).current();
        final String owner = Target.class.getName().replace('.', '/');
        final ClassLoader loader = Target.class.getClassLoader();

        try (var dock = new VerifiedDockTabPopupHookInstaller(
                        instrumentation,
                        method(owner, "open"),
                        field(owner, "palette"),
                        method("fixture/Menu", "append"),
                        loader,
                        phase);
                var dispose = new VerifiedFloatingFrameDisposeHookInstaller(
                        instrumentation, method(owner, "dispose"), loader, phase);
                var close = new VerifiedFloatingTabCloseHookInstaller(
                        instrumentation, method(owner, "close"), field(owner, "palette"), loader, phase)) {
            dock.install();
            dispose.install();
            close.install();

            assertEquals(1, enumerations.get(), "three installers of one phase must enumerate once");
            assertEquals(3, retransformed.size(), "every installer must still reach its loaded target");
        }
    }

    @Test
    void runtimeInstallersSharePhaseSnapshotAndRefreshAfterEndPhase() {
        final AtomicInteger enumerations = new AtomicInteger();
        final Instrumentation raw = countingInstrumentation(enumerations, new ArrayList<>());
        final LoadedClassSnapshot phase = new LoadedClassSnapshot(raw);
        final Instrumentation wrappedA = HookInstrumentation.wrap(raw, "runtime-a", phase, null);
        final Instrumentation wrappedB = HookInstrumentation.wrap(raw, "runtime-b", phase, null);

        final var handleA = dev.turboism.adapter.cubism.optimization.PremainTransformerInstaller.install(
                wrappedA,
                Set.of("com.example.NotLoadedA"),
                "TEST_A",
                () -> new java.lang.instrument.ClassFileTransformer() {},
                code -> {});
        final var handleB = dev.turboism.adapter.cubism.optimization.PremainTransformerInstaller.install(
                wrappedB,
                Set.of("com.example.NotLoadedB"),
                "TEST_B",
                () -> new java.lang.instrument.ClassFileTransformer() {},
                code -> {});
        final var pipe = dev.turboism.adapter.jdk.PipeImplLoopbackInstaller.install(wrappedB, code -> {});
        try {
            assertEquals(1, enumerations.get(), "runtime installers in one phase must share one snapshot");

            // After endPhase(), subsequent lookups take a fresh enumeration.
            phase.endPhase();
            assertTrue(dev.turboism.adapter.cubism.weaving.LoadedClassIndex.snapshot(wrappedA)
                    .containsName(Target.class.getName()));
            assertEquals(2, enumerations.get(), "after endPhase(), lookups must take a fresh enumeration");
        } finally {
            handleA.close();
            handleB.close();
            pipe.close();
        }
    }

    private static dev.turboism.mapping.verification.contract.StaticSelector method(
            final String owner, final String name) {
        return dev.turboism.mapping.verification.contract.StaticSelector.method(
                owner + "." + name,
                owner,
                name,
                "(Ljava/lang/Object;)V",
                dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_PUBLIC);
    }

    private static dev.turboism.mapping.verification.contract.StaticSelector field(
            final String owner, final String name) {
        return new dev.turboism.mapping.verification.contract.StaticSelector(
                owner + "." + name,
                owner + "." + name,
                dev.turboism.mapping.verification.contract.StaticSelector.Kind.FIELD,
                owner,
                name,
                "Ljava/lang/Object;",
                0,
                dev.turboism.mapping.verification.contract.StaticSelector.ACCESS_STATIC);
    }

    private static Instrumentation countingInstrumentation(
            final AtomicInteger enumerations, final List<Class<?>> retransformed) {
        return dynamicInstrumentation(enumerations, List.of(Target.class), retransformed);
    }

    private static Instrumentation dynamicInstrumentation(
            final AtomicInteger enumerations, final List<Class<?>> loadedClasses, final List<Class<?>> retransformed) {
        return (Instrumentation) Proxy.newProxyInstance(
                LoadedClassSnapshotTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getAllLoadedClasses" -> {
                        enumerations.incrementAndGet();
                        yield loadedClasses.toArray(Class<?>[]::new);
                    }
                    case "isRetransformClassesSupported" -> true;
                    case "isModifiableClass" -> true;
                    case "addTransformer" -> null;
                    case "removeTransformer" -> true;
                    case "retransformClasses" -> {
                        retransformed.addAll(List.of((Class<?>[]) arguments[0]));
                        yield null;
                    }
                    default -> Stubs.defaultValue(method.getReturnType());
                });
    }

    private static final class FixtureLoader extends ClassLoader {}

    static final class Other {}

    static final class Dependency {}

    static final class Target {
        private final Object palette = new Object();

        public void open(final Object event) {}

        public void dispose(final Object event) {}

        public void close(final Object event) {}
    }
}
