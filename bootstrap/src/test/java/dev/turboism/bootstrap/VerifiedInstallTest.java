package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeFactory;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.LoadedClassSnapshot;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import java.io.OutputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Replays the install protocol over a fake {@link Instrumentation}; no host bytecode and no Editor are
 * involved, so every assertion is about the routine itself: admission as a value, registration order,
 * one retransformation, the match/post-check proof, the restoration proof and the merged cleanup.
 */
class VerifiedInstallTest {

    private static final Admission ADMISSION =
            new Admission("test.verified-install.hook", PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    @TempDir
    Path directory;

    /** A rewritten class the plan declares; the fake instrumentation owns its bytes. */
    static final class HostA {}

    /** A second rewritten class, so ordering and per-owner proofs are observable. */
    static final class HostB {}

    /** The payload a test spec binds. */
    record Contract(String label) {}

    @Test
    void refusedAdmissionIsAValueAndNeverTouchesInstrumentation() throws Exception {
        final Fake fake = new Fake();
        final RuntimeStartupConfig safeMode = new RuntimeStartupConfig(true, false, false, false);

        final var attempt = VerifiedInstall.install(spec(fake), context(fake, safeMode));

        final var refused = assertInstanceOf(VerifiedInstall.Attempt.Refused.class, attempt);
        assertEquals("host-not-supported-or-hook-disabled", refused.reason());
        assertTrue(fake.events.isEmpty(), "a refused hook must not register, retransform or open the artifact");
    }

    @Test
    void unadmittedTargetIsARefusalNotAFailure() throws Exception {
        final Fake fake = new Fake();
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.empty(),
                plan(List.of(), WeavePlan.PostCheck.NONE),
                BridgeFactory.none(),
                WeaveEffects.none());

        final var attempt = VerifiedInstall.install(spec, context(fake, openPolicy()));

        assertInstanceOf(VerifiedInstall.Attempt.Refused.class, attempt);
        assertTrue(fake.events.isEmpty());
    }

    @Test
    void registersInSpecOrderThenRetransformsOnceAndClosesInReverse() throws Exception {
        final Fake fake = new Fake();
        final Woven first = fake.transformer("first", HostA.class);
        final Woven second = fake.transformer("second", HostB.class);
        final var effects = new RecordingEffects(fake.events);
        final var bridge = new RecordingBridge(fake.events);
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.of(new Contract("bound")),
                plan(List.of(target(first, HostA.class), target(second, HostB.class)), WeavePlan.PostCheck.NONE),
                (contract, context) -> bridge,
                effects);

        final var installed = install(spec, fake);

        assertEquals(
                List.of(
                        "bridge-install",
                        "add:first",
                        "add:second",
                        "call:retransformClasses",
                        "retransform:" + WeaveTarget.internalName(HostA.class),
                        "retransform:" + WeaveTarget.internalName(HostB.class),
                        "confirmed:bound"),
                fake.events,
                "bridge first, spec order, one retransformation, side effects only after the proof");
        assertEquals("bound", installed.contract().label());
        final int installedEvents = fake.events.size();

        installed.close();

        assertEquals(
                List.of(
                        "remove:second",
                        "remove:first",
                        "withdrawn",
                        "call:retransformClasses",
                        "retransform:" + WeaveTarget.internalName(HostA.class),
                        "retransform:" + WeaveTarget.internalName(HostB.class),
                        "bridge-close"),
                fake.events.subList(installedEvents, fake.events.size()),
                "transformers are removed in reverse, then the side effects, then one restoration, then the bridge last");
        assertTrue(installed.restored());
        assertTrue(fake.active.isEmpty());
    }

    @Test
    void closeIsIdempotent() throws Exception {
        final Fake fake = new Fake();
        final var installed =
                install(spec(fake, List.of(target(fake.transformer("only", HostA.class), HostA.class))), fake);
        installed.close();
        final int settled = fake.events.size();

        installed.close();

        assertEquals(settled, fake.events.size(), "a settled handle does nothing on a second close");
        assertTrue(installed.restored());
    }

    @Test
    void oneTransformerDeclaredAgainstTwoClassesIsRegisteredOnce() throws Exception {
        final Fake fake = new Fake();
        final Woven shared = fake.transformer("shared", HostA.class, HostB.class);
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.of(new Contract("bound")),
                plan(
                        List.of(
                                new WeaveTarget(HostA.class, shared, 2, shared::matches, shared::failure),
                                new WeaveTarget(HostB.class, shared, 2, shared::matches, shared::failure)),
                        WeavePlan.PostCheck.NONE),
                BridgeFactory.none(),
                WeaveEffects.none());

        final var installed = install(spec, fake);

        assertEquals(
                List.of(
                        "add:shared",
                        "call:retransformClasses",
                        "retransform:" + WeaveTarget.internalName(HostA.class),
                        "retransform:" + WeaveTarget.internalName(HostB.class)),
                fake.events,
                "one transformer declared against two classes is registered once and sees both classes");
        assertEquals(2, shared.matches());

        installed.close();

        assertTrue(installed.restored(), "each owner is proven against the digest the transformer observed");
        assertTrue(fake.active.isEmpty());
    }

    @Test
    void failedMatchCountRemovesEveryTransformerAndRethrows() throws Exception {
        final Fake fake = new Fake();
        final Woven first = fake.transformer("first", HostA.class);
        final Woven second = fake.transformer("second", HostB.class);
        second.matches = 3;
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.of(new Contract("bound")),
                plan(List.of(target(first, HostA.class), target(second, HostB.class, 2)), WeavePlan.PostCheck.NONE),
                (contract, context) -> new RecordingBridge(fake.events),
                WeaveEffects.none());

        final IllegalStateException failure = assertThrows(IllegalStateException.class, () -> install(spec, fake));

        assertTrue(failure.getMessage().contains("rewrite was not admitted"), failure.getMessage());
        assertTrue(fake.active.isEmpty(), "every registration is removed again");
        assertTrue(fake.events.contains("bridge-close"), "the bridge is closed by the rollback");
    }

    @Test
    void recordedTransformerFailureFailsTheInstall() throws Exception {
        final Fake fake = new Fake();
        final Woven only = fake.transformer("only", HostA.class);
        only.failure = "reviewed method absent";
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.of(new Contract("bound")),
                plan(List.of(target(only, HostA.class)), WeavePlan.PostCheck.NONE),
                BridgeFactory.none(),
                WeaveEffects.none());

        final IllegalStateException failure = assertThrows(IllegalStateException.class, () -> install(spec, fake));

        assertTrue(failure.getMessage().contains("reviewed method absent"), failure.getMessage());
        assertTrue(fake.active.isEmpty());
    }

    @Test
    void failedPostCheckRollsTheWeaveBack() throws Exception {
        final Fake fake = new Fake();
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.of(new Contract("bound")),
                plan(List.of(target(fake.transformer("only", HostA.class), HostA.class)), targets -> "elided=0"),
                BridgeFactory.none(),
                new RecordingEffects(fake.events));

        final IllegalStateException failure = assertThrows(IllegalStateException.class, () -> install(spec, fake));

        assertTrue(failure.getMessage().contains("post-check failed: elided=0"), failure.getMessage());
        assertTrue(fake.active.isEmpty());
        assertTrue(fake.events.contains("withdrawn"), "the rollback withdraws the hook's side effects");
    }

    @Test
    void failedRestorationKeepsTheHandleOpenForARetry() throws Exception {
        final Fake fake = new Fake();
        final var installed =
                install(spec(fake, List.of(target(fake.transformer("only", HostA.class), HostA.class))), fake);
        fake.captureFailure = new IllegalStateException("injected restoration failure");

        final IllegalStateException failure = assertThrows(IllegalStateException.class, installed::close);

        assertTrue(failure.getMessage().contains("injected restoration failure"), failure.getMessage());
        assertFalse(installed.restored());
        assertTrue(fake.active.isEmpty(), "the registration is removed before the restoration is attempted");

        fake.captureFailure = null;
        installed.close();

        assertTrue(installed.restored(), "a second close retransforms and settles the handle");
    }

    @Test
    void fatalCleanupFailureOutranksTheOrdinaryOne() throws Exception {
        final Fake fake = new Fake();
        final var installed = install(
                withEffects(
                        spec(fake, List.of(target(fake.transformer("only", HostA.class), HostA.class))),
                        new WeaveEffects<Contract>() {
                            @Override
                            public void withdrawn(final VerifiedInstall<Contract> hook) {
                                throw new IllegalStateException("injected withdrawal failure");
                            }
                        }),
                fake);
        fake.captureFailure = new OutOfMemoryError("injected fatal capture failure");

        final OutOfMemoryError failure = assertThrows(OutOfMemoryError.class, installed::close);

        assertEquals(1, failure.getSuppressed().length, "the ordinary cleanup failure is suppressed");
        assertInstanceOf(IllegalStateException.class, failure.getSuppressed()[0]);
        assertFalse(installed.restored());
    }

    @Test
    void unprovenRemovalFailsTheCloseAndStaysRetryable() throws Exception {
        final Fake fake = new Fake();
        final var installed =
                install(spec(fake, List.of(target(fake.transformer("only", HostA.class), HostA.class))), fake);
        fake.failRemoval = true;

        final IllegalStateException failure = assertThrows(IllegalStateException.class, installed::close);

        assertTrue(failure.getMessage().contains("transformer removal not proven"), failure.getMessage());
        assertEquals(1, fake.active.size(), "the unproven registration stays active");
        assertFalse(
                installed.restored(),
                "a surviving registration rewrites the class again, so the restoration is not proven");

        fake.failRemoval = false;
        installed.close();

        assertTrue(installed.restored(), "the retry removes the registration the first close could not");
        assertTrue(fake.active.isEmpty());
    }

    @Test
    void aTargetWithoutAClassIsRegisteredButNotRetransformed() throws Exception {
        final Fake fake = new Fake();
        final List<String> observed = new ArrayList<>();
        final ClassFileTransformer guard = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final Module module,
                    final ClassLoader loader,
                    final String name,
                    final Class<?> redefined,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                observed.add(name);
                return null;
            }
        };
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.of(new Contract("bound")),
                plan(
                        List.of(
                                WeaveTarget.registeredOnly(guard),
                                target(fake.transformer("only", HostA.class), HostA.class)),
                        WeavePlan.PostCheck.NONE),
                BridgeFactory.none(),
                WeaveEffects.none());

        final var installed = install(spec, fake);

        assertEquals(
                List.of(
                        "add:observer",
                        "add:only",
                        "call:retransformClasses",
                        "retransform:" + WeaveTarget.internalName(HostA.class)),
                fake.events,
                "a registration-only guard joins the registration but not the retransformation");
        assertEquals(
                List.of(WeaveTarget.internalName(HostA.class)),
                observed,
                "the guard observes the class another target declared, without a target of its own");

        installed.close();

        assertTrue(installed.restored());
        assertTrue(fake.active.isEmpty());
    }

    @Test
    void observedOnlyGuardRoutesExactTargetsWithoutWildcardsOrRetransformation() throws Exception {
        final Fake fake = new Fake();
        final Instrumentation wrapped = HookInstrumentation.wrap(fake.instrumentation(), "observed-guard-test");
        final List<String> observed = new ArrayList<>();
        final ClassFileTransformer guard = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final Module module,
                    final ClassLoader loader,
                    final String name,
                    final Class<?> redefined,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                observed.add(name);
                return null;
            }
        };
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.of(new Contract("bound")),
                plan(
                        List.of(
                                WeaveTarget.registeredOnly(guard, List.of(HostB.class)),
                                target(fake.transformer("only", HostA.class), HostA.class)),
                        WeavePlan.PostCheck.NONE),
                BridgeFactory.none(),
                WeaveEffects.none());

        final Path artifact = directory.resolve("host-observed.jar");
        try (OutputStream out = Files.newOutputStream(artifact);
                JarOutputStream ignored = new JarOutputStream(out)) {
            // Empty readable archive; targets are supplied directly by the plan.
        }
        final InstallContext ctx = new InstallContext(
                wrapped,
                artifact,
                getClass().getClassLoader(),
                openPolicy(),
                Runtime.version().feature());
        final var attempt = VerifiedInstall.install(spec, ctx);
        final var installed = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, attempt)
                .hook();

        assertEquals(0, HookInstrumentation.wildcardCount(wrapped, true), "exact guard must not register a wildcard");
        assertEquals(0, HookInstrumentation.wildcardCount(wrapped, false));
        assertEquals(2, HookInstrumentation.entryCount(wrapped, true));
        assertTrue(
                fake.events.contains("retransform:" + WeaveTarget.internalName(HostA.class)),
                "rewrite target must be retransformed");
        assertFalse(
                fake.events.contains("retransform:" + WeaveTarget.internalName(HostB.class)),
                "observed-only class must not join retransformClasses");
        assertTrue(observed.isEmpty(), "guard must not be invoked for non-observed class HostA");

        assertEquals(1, fake.active.size(), "multiplexed retransform lane registers one delegate transformer");
        final ClassFileTransformer lane = fake.active.get(0);
        assertEquals(
                null,
                lane.transform(
                        getClass().getModule(),
                        getClass().getClassLoader(),
                        "com/example/Unrelated",
                        null,
                        null,
                        new byte[0]));
        assertTrue(observed.isEmpty(), "unrelated class load must take O(1) fast path without invoking guard");

        lane.transform(
                HostB.class.getModule(),
                HostB.class.getClassLoader(),
                WeaveTarget.internalName(HostB.class),
                HostB.class,
                HostB.class.getProtectionDomain(),
                new byte[0]);
        assertEquals(
                List.of(WeaveTarget.internalName(HostB.class)),
                observed,
                "observed class redefinition must trigger guard via exact routing");

        installed.close();
        assertTrue(installed.restored());
        assertEquals(0, HookInstrumentation.entryCount(wrapped, true));
        assertTrue(fake.active.isEmpty());
    }

    @Test
    void registeredOnlyWithEmptyObservedTypesIsRejected() {
        final ClassFileTransformer guard = new ClassFileTransformer() {};
        assertThrows(IllegalArgumentException.class, () -> WeaveTarget.registeredOnly(guard, List.of()));
    }

    @Test
    void batchedHooksShareSingleRetransformCallAndRollBackCleanlyOnFailure() throws Exception {
        final Fake fake = new Fake();
        final Woven first = fake.transformer("first", HostA.class);
        final Woven second = fake.transformer("second", HostB.class);
        final InstallContext ctx = context(fake, openPolicy());

        final var boundA = assertInstanceOf(
                        VerifiedInstall.Attempt.Installed.class,
                        VerifiedInstall.bind(spec(fake, List.of(target(first, HostA.class))), ctx))
                .hook();
        final var boundB = assertInstanceOf(
                        VerifiedInstall.Attempt.Installed.class,
                        VerifiedInstall.bind(spec(fake, List.of(target(second, HostB.class))), ctx))
                .hook();

        final List<Class<?>> batch = new ArrayList<>();
        batch.addAll(boundA.prepareAndRegister());
        batch.addAll(boundB.prepareAndRegister());
        ctx.instrumentation().retransformClasses(batch.toArray(Class<?>[]::new));
        boundA.finishAfterRetransform();
        boundB.finishAfterRetransform();

        assertEquals(
                1L,
                fake.events.stream().filter("call:retransformClasses"::equals).count(),
                "two prepared hooks must share one batched retransformClasses safepoint");

        boundA.close();
        boundB.close();
        assertTrue(boundA.restored());
        assertTrue(boundB.restored());
        assertTrue(fake.active.isEmpty());

        final Woven replay = fake.transformer("replay", HostA.class);
        final var boundReplay = assertInstanceOf(
                        VerifiedInstall.Attempt.Installed.class,
                        VerifiedInstall.bind(spec(fake, List.of(target(replay, HostA.class))), ctx))
                .hook();
        boundReplay.prepareAndRegister();
        boundReplay.resetAfterBatchRollback();
        assertTrue(fake.active.isEmpty(), "batch rollback must unregister prepared transformers");
        boundReplay.weave();
        assertEquals(1, replay.matches());
        boundReplay.close();
        assertTrue(boundReplay.restored());
    }

    @Test
    void afterWeaveRunsInlineWithoutBatchAndDefersUntilTargetsArePopulatedInBatch() throws Exception {
        final int[] inlineRuns = {0};
        WeaveDeferral.afterWeave(() -> inlineRuns[0]++);
        assertEquals(1, inlineRuns[0]);

        final Fake fake = new Fake();
        final Woven woven = fake.transformer("deferred", HostA.class);
        final InstallContext ctx = context(fake, openPolicy());
        final List<Integer> observedMatches = new ArrayList<>();
        final List<VerifiedInstall<?>> deferredHooks;
        final List<Runnable> afterWeaveCallbacks;
        try (WeaveDeferral.Batch batch = WeaveDeferral.begin()) {
            final var attempt = VerifiedInstall.install(spec(fake, List.of(target(woven, HostA.class))), ctx);
            final VerifiedInstall<?> installed = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, attempt)
                    .hook();
            assertTrue(installed.targets().isEmpty(), "targets stay empty until deferred weave runs");
            WeaveDeferral.afterWeave(() ->
                    observedMatches.add(installed.targets().get(0).matches().getAsInt()));
            assertTrue(observedMatches.isEmpty(), "afterWeave must wait for deferred weave completion");
            deferredHooks = batch.hooks();
            afterWeaveCallbacks = batch.afterWeave();
        }

        assertEquals(1, deferredHooks.size());
        assertEquals(1, afterWeaveCallbacks.size());
        final VerifiedInstall<?> hook = deferredHooks.get(0);
        final List<Class<?>> retransformTargets = hook.prepareAndRegister();
        ctx.instrumentation().retransformClasses(retransformTargets.toArray(Class<?>[]::new));
        hook.finishAfterRetransform();
        afterWeaveCallbacks.forEach(Runnable::run);

        assertEquals(List.of(1), observedMatches);
        hook.close();
        assertTrue(hook.restored());
    }

    @Test
    void prepareReadOnlyBuildsTargetsWithoutPublishingBridgeOrRegisteringTransformers() throws Exception {
        final Fake fake = new Fake();
        final Woven woven = fake.transformer("only", HostA.class);
        final int[] factoryCalls = {0};
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.of(new Contract("bound")),
                WeavePlan.parallelPrepare(
                        (contract, source) -> {
                            factoryCalls[0]++;
                            return List.of(target(woven, HostA.class));
                        },
                        WeavePlan.PostCheck.NONE),
                (contract, ctx) -> new RecordingBridge(fake.events),
                WeaveEffects.none());
        final InstallContext ctx = context(fake, openPolicy());
        final var bound = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec, ctx))
                .hook();

        assertTrue(bound.supportsParallelPrepare());
        bound.prepareReadOnly();
        assertTrue(bound.hasPrePreparedTargets());
        assertEquals(1, factoryCalls[0], "prepareReadOnly must invoke target factory once");
        assertTrue(fake.events.isEmpty(), "prepareReadOnly must not install bridge or register transformers");
        assertTrue(fake.active.isEmpty());

        final List<Class<?>> retransformTargets = bound.prepareAndRegister();
        assertFalse(bound.hasPrePreparedTargets());
        assertEquals(1, factoryCalls[0], "prepareAndRegister must reuse targets built by prepareReadOnly");
        assertEquals(List.of(HostA.class), retransformTargets);
        assertEquals(List.of("bridge-install", "add:only"), fake.events);

        bound.resetAfterBatchRollback();
        assertTrue(fake.active.isEmpty());
        bound.weave();
        assertEquals(2, factoryCalls[0], "replay after rollback must re-run target preparation cleanly");
        bound.close();
        assertTrue(bound.restored());
    }

    @Test
    void parallelPrepareWithPostCheckPreservesBridgeOrderAndEvaluatesPostCheckAfterRetransform() throws Exception {
        final Fake fake = new Fake();
        final Woven first = fake.transformer("first", HostA.class);
        final Woven second = fake.transformer("second", HostB.class);
        final int[] factoryCalls = {0};
        final int[] postCheckCalls = {0};
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "parallel post-check hook",
                artifact -> Optional.of(new Contract("bound")),
                WeavePlan.parallelPrepare(
                        (contract, source) -> {
                            factoryCalls[0]++;
                            return List.of(target(first, HostA.class), target(second, HostB.class));
                        },
                        targets -> {
                            postCheckCalls[0]++;
                            return targets.size() == 2 ? null : "unexpected=" + targets.size();
                        }),
                (contract, ctx) -> new RecordingBridge(fake.events),
                new RecordingEffects(fake.events));
        final var bound = assertInstanceOf(
                        VerifiedInstall.Attempt.Installed.class,
                        VerifiedInstall.bind(spec, context(fake, openPolicy())))
                .hook();

        assertTrue(bound.supportsParallelPrepare());
        bound.prepareReadOnly();
        assertEquals(1, factoryCalls[0]);
        assertEquals(0, postCheckCalls[0], "postCheck must not run during prepareReadOnly");
        assertTrue(fake.events.isEmpty(), "prepareReadOnly must not publish bridge or register transformers");

        final List<Class<?>> retransformTargets = bound.prepareAndRegister();
        assertEquals(1, factoryCalls[0], "prepareAndRegister must reuse pre-prepared targets");
        assertEquals(0, postCheckCalls[0], "postCheck must not run before retransformation");
        assertEquals(List.of(HostA.class, HostB.class), retransformTargets);
        assertEquals(
                List.of("bridge-install", "add:first", "add:second"),
                fake.events,
                "bridge publication and transformer registration must preserve declaration order");

        fake.instrumentation().retransformClasses(retransformTargets.toArray(Class<?>[]::new));
        bound.finishAfterRetransform();
        assertEquals(1, postCheckCalls[0], "postCheck must run once during finish after retransformation");
        assertEquals("confirmed:bound", fake.events.get(fake.events.size() - 1));

        bound.close();
        assertTrue(bound.restored());
    }

    @Test
    void defaultWeavePlanStaysSerialAndCloseClearsRetainedPrePreparedTargets() throws Exception {
        final Fake fake = new Fake();
        final Woven woven = fake.transformer("serial", HostA.class);
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "serial hook",
                artifact -> Optional.of(new Contract("bound")),
                new WeavePlan<>((contract, source) -> List.of(target(woven, HostA.class)), WeavePlan.PostCheck.NONE),
                BridgeFactory.none(),
                WeaveEffects.none());
        final var bound = assertInstanceOf(
                        VerifiedInstall.Attempt.Installed.class,
                        VerifiedInstall.bind(spec, context(fake, openPolicy())))
                .hook();
        assertFalse(bound.supportsParallelPrepare(), "default WeavePlan must stay on the serial prepare path");

        bound.prepareReadOnly();
        assertTrue(bound.hasPrePreparedTargets());
        bound.close();
        assertFalse(bound.hasPrePreparedTargets(), "close()/release() must clear retained prePreparedTargets");
    }

    @Test
    void prepareLoadingNonTargetDependencyClassRefreshesLoadedClassSnapshot() throws Exception {
        final Fake fake = new Fake();
        final List<Class<?>> jvmLoaded = new ArrayList<>();
        jvmLoaded.add(HostA.class);
        final java.util.concurrent.atomic.AtomicInteger enumerations = new java.util.concurrent.atomic.AtomicInteger();
        final Instrumentation base = fake.instrumentation();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                VerifiedInstallTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> {
                    if ("getAllLoadedClasses".equals(method.getName())) {
                        enumerations.incrementAndGet();
                        return jvmLoaded.toArray(Class<?>[]::new);
                    }
                    return method.invoke(base, args);
                });
        final LoadedClassSnapshot snapshot = new LoadedClassSnapshot(instrumentation);
        // Prime snapshot before prepare: only HostA is loaded, HostB (dependency) is not.
        final LoadedClassIndex before = snapshot.current();
        assertTrue(before.containsName(HostA.class.getName(), HostA.class.getClassLoader()));
        assertFalse(before.containsName(HostB.class.getName(), HostB.class.getClassLoader()));
        assertEquals(1, enumerations.get());

        // HostB's real code source location so WeaveSource.load attests it cleanly.
        final Path codeSourceArtifact = Path.of(
                HostB.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        final Path jarArtifact = directory.resolve("dep-host.jar");
        try (OutputStream out = Files.newOutputStream(jarArtifact);
                JarOutputStream ignored = new JarOutputStream(out)) {}
        final Woven woven = fake.transformer("dep-hook", HostA.class);
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "dependency-loading hook",
                artifact -> Optional.of(new Contract("bound")),
                WeavePlan.parallelPrepare(
                        (contract, source) -> {
                            // Load a non-target dependency class (HostB) while only HostA is a WeaveTarget.
                            final Class<?> dep =
                                    source.load(HostB.class.getName().replace('.', '/'));
                            jvmLoaded.add(dep);
                            return List.of(target(woven, HostA.class));
                        },
                        WeavePlan.PostCheck.NONE),
                BridgeFactory.none(),
                WeaveEffects.none());
        // If codeSourceArtifact is a JAR, we can open it directly; if it's a classes directory (typical under Gradle),
        // test via WeaveSource by using a jar-backed artifact for openJar or testing LoadedClassSnapshot invalidation.
        if (Files.isRegularFile(codeSourceArtifact)) {
            final InstallContext ctx = new InstallContext(
                    instrumentation,
                    codeSourceArtifact,
                    HostB.class.getClassLoader(),
                    openPolicy(),
                    Runtime.version().feature(),
                    snapshot);
            final var bound = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec, ctx))
                    .hook();
            bound.prepareReadOnly();
            bound.prepareAndRegister();
            final LoadedClassIndex after = snapshot.current();
            assertEquals(2, enumerations.get());
            assertTrue(after.containsName(HostB.class.getName(), HostB.class.getClassLoader()));
            assertEquals(List.of(HostB.class), after.named(HostB.class.getName()));
            assertEquals(
                    List.of(HostB.class), after.select(Set.of(HostB.class.getName()), HostB.class.getClassLoader()));
            assertTrue(java.util.Arrays.asList(after.all()).contains(HostB.class));
            bound.close();
        } else {
            // Classes directory in Gradle test runtime: load a real JAR-backed synthetic class via URLClassLoader.
            final byte[] hostBBytes = Files.readAllBytes(
                    codeSourceArtifact.resolve(HostB.class.getName().replace('.', '/') + ".class"));
            final Path syntheticJar = directory.resolve("synthetic-dep.jar");
            try (OutputStream out = Files.newOutputStream(syntheticJar);
                    JarOutputStream jarOut = new JarOutputStream(out)) {
                jarOut.putNextEntry(
                        new java.util.jar.JarEntry(HostB.class.getName().replace('.', '/') + ".class"));
                jarOut.write(hostBBytes);
                jarOut.closeEntry();
            }
            try (java.net.URLClassLoader childLoader =
                    new java.net.URLClassLoader(
                            new java.net.URL[] {syntheticJar.toUri().toURL()}, null) {
                        @Override
                        protected Class<?> loadClass(final String name, final boolean resolve)
                                throws ClassNotFoundException {
                            if (name.equals(HostB.class.getName())) {
                                final Class<?> found = findLoadedClass(name);
                                return found != null ? found : findClass(name);
                            }
                            return super.loadClass(name, resolve);
                        }
                    }) {
                final InstallContext ctx = new InstallContext(
                        instrumentation,
                        syntheticJar,
                        childLoader,
                        openPolicy(),
                        Runtime.version().feature(),
                        snapshot);
                final var bound = assertInstanceOf(
                                VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec, ctx))
                        .hook();
                bound.prepareReadOnly();
                bound.prepareAndRegister();

                final LoadedClassIndex after = snapshot.current();
                assertEquals(2, enumerations.get(), "loading a non-target dependency class must refresh snapshot");
                assertTrue(after.containsName(HostB.class.getName(), childLoader));
                assertEquals(1, after.named(HostB.class.getName()).size());
                assertEquals(
                        1,
                        after.select(Set.of(HostB.class.getName()), childLoader).size());
                assertTrue(java.util.Arrays.stream(after.all()).anyMatch(c -> c.getClassLoader() == childLoader));
                bound.close();
            }
        }
    }

    @Test
    void unloadedTargetUsesLazyLoadTimeWeavingWithoutLoadingClassAtStartup() throws Exception {
        final byte[] hostBBytes = classBytes(HostB.class);
        final Path syntheticJar = buildJarWithClass(HostB.class, hostBBytes);
        final String hostBInternal = WeaveTarget.internalName(HostB.class);
        final Fake fake = new Fake();
        final List<Class<?>> jvmLoaded = new ArrayList<>();
        jvmLoaded.add(HostA.class);
        final Instrumentation instrumentation = instrumentationWithLoadedList(fake, jvmLoaded);
        final LoadedClassSnapshot snapshot = new LoadedClassSnapshot(instrumentation);
        final java.util.concurrent.atomic.AtomicInteger hostBLoadCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final List<String> events = new ArrayList<>();
        final int[] postCheckCalls = {0};

        try (java.net.URLClassLoader childLoader =
                new java.net.URLClassLoader(
                        new java.net.URL[] {syntheticJar.toUri().toURL()}, null) {
                    @Override
                    protected Class<?> loadClass(final String name, final boolean resolve)
                            throws ClassNotFoundException {
                        if (name.equals(HostB.class.getName())) {
                            hostBLoadCalls.incrementAndGet();
                            final Class<?> found = findLoadedClass(name);
                            return found != null ? found : findClass(name);
                        }
                        return super.loadClass(name, resolve);
                    }
                }) {
            final LazyTestTransformer lazyTransformer = new LazyTestTransformer(hostBInternal);
            final var spec = new WeaveSpec<>(
                    ADMISSION,
                    "lazy hook",
                    artifact -> Optional.of(new Contract("lazy-bound")),
                    WeavePlan.parallelPrepare(
                            (contract, source) -> {
                                // Must not load HostB because snapshot only contains HostA.
                                final byte[] ref = source.referenceBytes(hostBInternal);
                                assertEquals(hostBBytes.length, ref.length);
                                return List.of(source.target(
                                        hostBInternal,
                                        lazyTransformer,
                                        1,
                                        lazyTransformer::matches,
                                        lazyTransformer::failure));
                            },
                            targets -> {
                                postCheckCalls[0]++;
                                return null;
                            }),
                    BridgeFactory.none(),
                    new RecordingEffects(events));
            final InstallContext ctx = new InstallContext(
                    instrumentation,
                    syntheticJar,
                    childLoader,
                    openPolicy(),
                    Runtime.version().feature(),
                    snapshot);
            final var bound = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec, ctx))
                    .hook();

            final List<Class<?>> eagerRetransformTargets = bound.prepareAndRegister();
            assertTrue(eagerRetransformTargets.isEmpty(), "unloaded target must be omitted from eager retransform");
            assertEquals(0, hostBLoadCalls.get(), "preparing an unloaded target must not load the class");

            bound.finishAfterRetransform();
            assertEquals(0, postCheckCalls[0], "postCheck must wait until lazy targets load");
            assertFalse(events.contains("confirmed:lazy-bound"), "effects must wait until lazy targets load");
            assertEquals(1, fake.active.size(), "lazy transformer must stay registered");

            // Simulate JVM first-load of HostB (classBeingRedefined == null).
            final ClassFileTransformer registeredTransformer = fake.active.get(0);
            final byte[] woven = registeredTransformer.transform(childLoader, hostBInternal, null, null, hostBBytes);
            assertTrue(woven != null && woven.length > 0, "lazy first-load weave must return transformed bytes");
            assertEquals(1, postCheckCalls[0], "postCheck must run when all lazy targets have loaded");
            assertTrue(events.contains("confirmed:lazy-bound"), "effects must confirm after lazy weave succeeds");

            // Now simulate that HostB is loaded in the JVM and close the hook to verify restoration.
            final Class<?> loadedHostB = childLoader.loadClass(HostB.class.getName());
            fake.official.put(loadedHostB, hostBBytes);
            fake.current.put(loadedHostB, woven);
            jvmLoaded.add(loadedHostB);
            bound.close();
            assertTrue(bound.restored(), "closing after lazy load must restore the woven class");
            assertTrue(
                    fake.events.contains("retransform:" + hostBInternal),
                    "close() must retransform the lazily woven class to restore original bytecode");
        }
    }

    @Test
    void closeBeforeLazyTargetLoadsRestoresWithoutLoadingOrRetransforming() throws Exception {
        final byte[] hostBBytes = classBytes(HostB.class);
        final Path syntheticJar = buildJarWithClass(HostB.class, hostBBytes);
        final String hostBInternal = WeaveTarget.internalName(HostB.class);
        final Fake fake = new Fake();
        final List<Class<?>> jvmLoaded = new ArrayList<>();
        jvmLoaded.add(HostA.class);
        final Instrumentation instrumentation = instrumentationWithLoadedList(fake, jvmLoaded);
        final LoadedClassSnapshot snapshot = new LoadedClassSnapshot(instrumentation);
        final java.util.concurrent.atomic.AtomicInteger hostBLoadCalls =
                new java.util.concurrent.atomic.AtomicInteger();

        try (java.net.URLClassLoader childLoader =
                new java.net.URLClassLoader(
                        new java.net.URL[] {syntheticJar.toUri().toURL()}, null) {
                    @Override
                    protected Class<?> loadClass(final String name, final boolean resolve)
                            throws ClassNotFoundException {
                        if (name.equals(HostB.class.getName())) {
                            hostBLoadCalls.incrementAndGet();
                            return findClass(name);
                        }
                        return super.loadClass(name, resolve);
                    }
                }) {
            final Woven lazyTransformer = fake.transformer("lazy-unused", HostB.class);
            final var spec = new WeaveSpec<>(
                    ADMISSION,
                    "lazy unused hook",
                    artifact -> Optional.of(new Contract("lazy-unused")),
                    WeavePlan.parallelPrepare(
                            (contract, source) -> List.of(source.target(
                                    hostBInternal,
                                    lazyTransformer,
                                    1,
                                    lazyTransformer::matches,
                                    lazyTransformer::failure)),
                            WeavePlan.PostCheck.NONE),
                    BridgeFactory.none(),
                    WeaveEffects.none());
            final InstallContext ctx = new InstallContext(
                    instrumentation,
                    syntheticJar,
                    childLoader,
                    openPolicy(),
                    Runtime.version().feature(),
                    snapshot);
            final var bound = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec, ctx))
                    .hook();

            bound.weave();
            bound.close();

            assertTrue(bound.restored(), "closing before lazy load must report restored");
            assertEquals(0, hostBLoadCalls.get(), "closing before lazy load must never load the target class");
            assertFalse(
                    fake.events.contains("call:retransformClasses"),
                    "closing before lazy load must not invoke retransformClasses");
        }
    }

    @Test
    void lazyLoadTimeVerificationFailureFailsClosedWithdrawsEffectsAndRevokesCapabilities() throws Exception {
        final byte[] hostBBytes = classBytes(HostB.class);
        final Path syntheticJar = buildJarWithClass(HostB.class, hostBBytes);
        final String hostBInternal = WeaveTarget.internalName(HostB.class);
        final Fake fake = new Fake();
        final List<Class<?>> jvmLoaded = new ArrayList<>();
        jvmLoaded.add(HostA.class);
        final Instrumentation instrumentation = instrumentationWithLoadedList(fake, jvmLoaded);
        final LoadedClassSnapshot snapshot = new LoadedClassSnapshot(instrumentation);
        final List<String> events = new ArrayList<>();
        final java.util.concurrent.atomic.AtomicBoolean capabilityRevoked =
                new java.util.concurrent.atomic.AtomicBoolean();

        try (java.net.URLClassLoader childLoader = new java.net.URLClassLoader(
                new java.net.URL[] {syntheticJar.toUri().toURL()}, null)) {
            final Woven failingTransformer = fake.transformer("lazy-fail", HostB.class);
            failingTransformer.failure = "simulated mismatch on first load";
            final var spec = new WeaveSpec<>(
                    ADMISSION,
                    "lazy failing hook",
                    artifact -> Optional.of(new Contract("lazy-fail")),
                    WeavePlan.parallelPrepare(
                            (contract, source) -> List.of(source.target(
                                    hostBInternal,
                                    failingTransformer,
                                    1,
                                    failingTransformer::matches,
                                    failingTransformer::failure)),
                            WeavePlan.PostCheck.NONE),
                    BridgeFactory.none(),
                    new RecordingEffects(events));
            final InstallContext ctx = new InstallContext(
                    instrumentation,
                    syntheticJar,
                    childLoader,
                    openPolicy(),
                    Runtime.version().feature(),
                    snapshot);
            final var bound = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec, ctx))
                    .hook();
            bound.setLazyFailureCallback(() -> capabilityRevoked.set(true));

            bound.weave();

            final ClassFileTransformer registeredTransformer = fake.active.get(0);
            final byte[] result = registeredTransformer.transform(childLoader, hostBInternal, null, null, hostBBytes);
            assertEquals(null, result, "failed lazy load-time verification must fail closed and return null");
            assertTrue(events.contains("withdrawn"), "lazy failure must withdraw effects");
            assertFalse(events.contains("confirmed:lazy-fail"), "lazy failure must not confirm effects");
            assertTrue(capabilityRevoked.get(), "lazy failure must invoke capability revocation callback");

            // Subsequent calls must stay latched fail-closed.
            assertEquals(null, registeredTransformer.transform(childLoader, hostBInternal, null, null, hostBBytes));
            bound.close();
        }
    }

    @Test
    void lazyLoadTimeMultiHookOrderingPreservesPremainThenHostResolvedDuringBatchPrepareScope() throws Exception {
        final byte[] hostBBytes = classBytes(HostB.class);
        final Path syntheticJar = buildJarWithClass(HostB.class, hostBBytes);
        final String hostBInternal = WeaveTarget.internalName(HostB.class);
        final Fake fake = new Fake();
        final List<Class<?>> jvmLoaded = new ArrayList<>();
        jvmLoaded.add(HostA.class);
        final Instrumentation baseInstrumentation = instrumentationWithLoadedList(fake, jvmLoaded);
        final Instrumentation instrumentation = HookInstrumentation.wrap(baseInstrumentation, "test.lazy-order");
        final LoadedClassSnapshot snapshot = new LoadedClassSnapshot(instrumentation);
        final List<String> chainOrder = new ArrayList<>();

        final ClassFileTransformer premainTransformer = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String className,
                    final Class<?> classBeingRedefined,
                    final ProtectionDomain protectionDomain,
                    final byte[] classfileBuffer) {
                if (hostBInternal.equals(className)) {
                    chainOrder.add("PREMAIN");
                    return classfileBuffer;
                }
                return null;
            }
        };
        HookInstrumentation.addTargetedTransformer(instrumentation, premainTransformer, true, Set.of(hostBInternal));

        try (java.net.URLClassLoader childLoader = new java.net.URLClassLoader(
                new java.net.URL[] {syntheticJar.toUri().toURL()}, null)) {
            final InstallContext ctx = new InstallContext(
                    instrumentation,
                    syntheticJar,
                    childLoader,
                    openPolicy(),
                    Runtime.version().feature(),
                    snapshot);
            final ClassFileTransformer hostResolved1 = new ClassFileTransformer() {
                @Override
                public byte[] transform(
                        final ClassLoader loader,
                        final String className,
                        final Class<?> classBeingRedefined,
                        final ProtectionDomain protectionDomain,
                        final byte[] classfileBuffer) {
                    if (hostBInternal.equals(className)) {
                        chainOrder.add("HOST_RESOLVED_1");
                        return classfileBuffer;
                    }
                    return null;
                }
            };
            final ClassFileTransformer hostResolved2 = new ClassFileTransformer() {
                @Override
                public byte[] transform(
                        final ClassLoader loader,
                        final String className,
                        final Class<?> classBeingRedefined,
                        final ProtectionDomain protectionDomain,
                        final byte[] classfileBuffer) {
                    if (hostBInternal.equals(className)) {
                        chainOrder.add("HOST_RESOLVED_2");
                        return classfileBuffer;
                    }
                    return null;
                }
            };
            final var spec1 = new WeaveSpec<>(
                    ADMISSION,
                    "lazy order 1",
                    artifact -> Optional.of(new Contract("o1")),
                    WeavePlan.parallelPrepare(
                            (contract, source) ->
                                    List.of(source.target(hostBInternal, hostResolved1, -1, () -> 1, () -> null)),
                            WeavePlan.PostCheck.NONE),
                    BridgeFactory.none(),
                    WeaveEffects.none());
            final var spec2 = new WeaveSpec<>(
                    ADMISSION,
                    "lazy order 2",
                    artifact -> Optional.of(new Contract("o2")),
                    WeavePlan.parallelPrepare(
                            (contract, source) ->
                                    List.of(source.target(hostBInternal, hostResolved2, -1, () -> 1, () -> null)),
                            WeavePlan.PostCheck.NONE),
                    BridgeFactory.none(),
                    WeaveEffects.none());

            try (HookInstrumentation.BatchPrepareScope ignoredScope = HookInstrumentation.beginBatchPrepare()) {
                final var bound1 = assertInstanceOf(
                                VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec1, ctx))
                        .hook();
                final var bound2 = assertInstanceOf(
                                VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec2, ctx))
                        .hook();
                bound1.prepareAndRegister();
                bound2.prepareAndRegister();

                // Even while BatchPrepareScope is active, first-load (classBeingRedefined == null)
                // must dispatch through PREMAIN -> HOST_RESOLVED_1 -> HOST_RESOLVED_2 in exact order.
                for (final ClassFileTransformer active : List.copyOf(fake.active)) {
                    active.transform(childLoader, hostBInternal, null, null, hostBBytes);
                }
                assertEquals(List.of("PREMAIN", "HOST_RESOLVED_1", "HOST_RESOLVED_2"), chainOrder);

                bound1.close();
                bound2.close();
            } finally {
                instrumentation.removeTransformer(premainTransformer);
            }
        }
    }

    @Test
    void eagerHookDefersBridgeCreationOutOfBindAndPrepareReadOnlyAndInstallsBeforeRegister() throws Exception {
        final Fake fake = new Fake();
        final Woven woven = fake.transformer("only", HostA.class);
        final var spec = new WeaveSpec<>(
                ADMISSION,
                "eager deferred-bridge hook",
                artifact -> Optional.of(new Contract("eager-bound")),
                WeavePlan.parallelPrepare(
                        (contract, source) -> List.of(target(woven, HostA.class)), WeavePlan.PostCheck.NONE),
                (contract, ctx) -> {
                    fake.events.add("bridge-create");
                    return new RecordingBridge(fake.events);
                },
                WeaveEffects.none());
        final var bound = assertInstanceOf(
                        VerifiedInstall.Attempt.Installed.class,
                        VerifiedInstall.bind(spec, context(fake, openPolicy())))
                .hook();

        assertTrue(fake.events.isEmpty(), "bind() must not construct or install the bridge");
        bound.prepareReadOnly();
        assertTrue(fake.events.isEmpty(), "prepareReadOnly() must not construct or install the bridge");

        final List<Class<?>> targets = bound.prepareAndRegister();
        assertEquals(List.of(HostA.class), targets);
        assertEquals(
                List.of("bridge-create", "bridge-install", "add:only"),
                fake.events,
                "eager hook must construct and install bridge strictly before transformer registration");

        fake.instrumentation().retransformClasses(targets.toArray(Class<?>[]::new));
        bound.finishAfterRetransform();
        bound.close();
        assertTrue(bound.restored());
        assertTrue(fake.events.contains("bridge-close"));
    }

    @Test
    void pureLazyHookDefersBridgeConstructionUntilFirstConcurrentSlotInvocation() throws Exception {
        final String slotKey = "turboism.test.verified-install.lazy-slot." + System.nanoTime();
        final byte[] hostBBytes = classBytes(HostB.class);
        final Path syntheticJar = buildJarWithClass(HostB.class, hostBBytes);
        final String hostBInternal = WeaveTarget.internalName(HostB.class);
        final Fake fake = new Fake();
        final List<Class<?>> jvmLoaded = new ArrayList<>();
        jvmLoaded.add(HostA.class);
        final Instrumentation instrumentation = instrumentationWithLoadedList(fake, jvmLoaded);
        final LoadedClassSnapshot snapshot = new LoadedClassSnapshot(instrumentation);
        final java.util.concurrent.atomic.AtomicInteger bridgeCreateCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger bridgeInstallCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger bridgeCloseCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<dev.turboism.core.reflect.HostSlotRegistry.Lease> slotLease =
                new java.util.concurrent.atomic.AtomicReference<>();

        final LazyTestTransformer delegate = new LazyTestTransformer(hostBInternal);
        final ClassFileTransformer slotRecordingTransformer = slotRecordingTransformer(delegate, slotKey);

        try (java.net.URLClassLoader childLoader = new java.net.URLClassLoader(
                new java.net.URL[] {syntheticJar.toUri().toURL()}, null)) {
            final var spec = new WeaveSpec<>(
                    ADMISSION,
                    "pure-lazy slot bridge hook",
                    artifact -> Optional.of(new Contract("lazy-bridge")),
                    WeavePlan.parallelPrepare(
                            (contract, source) -> List.of(source.target(
                                    hostBInternal, slotRecordingTransformer, 1, delegate::matches, delegate::failure)),
                            WeavePlan.PostCheck.NONE),
                    (contract, ctx) -> {
                        bridgeCreateCalls.incrementAndGet();
                        return new BridgeLayer() {
                            @Override
                            public void install() {
                                bridgeInstallCalls.incrementAndGet();
                                slotLease.set(dev.turboism.core.reflect.HostSlotRegistry.publish(
                                        slotKey, (java.util.function.Predicate<Object>) "hit"::equals));
                            }

                            @Override
                            public void close() {
                                bridgeCloseCalls.incrementAndGet();
                                final var lease = slotLease.getAndSet(null);
                                if (lease != null) {
                                    lease.close();
                                }
                            }
                        };
                    },
                    WeaveEffects.none());
            final InstallContext ctx = new InstallContext(
                    instrumentation,
                    syntheticJar,
                    childLoader,
                    openPolicy(),
                    Runtime.version().feature(),
                    snapshot);
            final var bound = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec, ctx))
                    .hook();

            assertEquals(0, bridgeCreateCalls.get(), "bind must not create lazy bridge");
            bound.prepareReadOnly();
            assertEquals(0, bridgeCreateCalls.get(), "prepareReadOnly must not create lazy bridge");
            final List<Class<?>> eagerTargets = bound.prepareAndRegister();
            assertTrue(eagerTargets.isEmpty(), "unloaded target must stay pure-lazy");
            bound.finishAfterRetransform();
            assertEquals(0, bridgeCreateCalls.get(), "prepareAndRegister/finish must not create lazy bridge");
            assertEquals(0, bridgeInstallCalls.get());

            // Simulate JVM first-load transformation: bridge must STILL not be created inside transform().
            final ClassFileTransformer registered = fake.active.get(0);
            final byte[] wovenBytes = registered.transform(childLoader, hostBInternal, null, null, hostBBytes);
            assertTrue(wovenBytes != null && wovenBytes.length > 0);
            assertEquals(0, bridgeCreateCalls.get(), "transform() must never construct lazy bridge");
            assertEquals(0, bridgeInstallCalls.get(), "transform() must never install lazy bridge");

            // Race 4 threads on the very first ConstantDynamic slot cell resolution.
            final java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
            try {
                final List<java.util.concurrent.Future<Boolean>> results = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    results.add(pool.submit(() -> {
                        start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                        return invokeSlotPredicate(slotKey, "hit");
                    }));
                }
                start.countDown();
                for (final var future : results) {
                    assertTrue(
                            future.get(10, java.util.concurrent.TimeUnit.SECONDS),
                            "every concurrent first call must observe materialized slot callback");
                }
            } finally {
                pool.shutdownNow();
            }

            assertEquals(1, bridgeCreateCalls.get(), "lazy bridge must be created exactly once");
            assertEquals(1, bridgeInstallCalls.get(), "lazy bridge must be installed exactly once");
            assertFalse(invokeSlotPredicate(slotKey, "miss"));

            final Class<?> loadedHostB = childLoader.loadClass(HostB.class.getName());
            fake.official.put(loadedHostB, hostBBytes);
            fake.current.put(loadedHostB, wovenBytes);
            jvmLoaded.add(loadedHostB);
            bound.close();
            assertEquals(1, bridgeCloseCalls.get(), "close must close materialized lazy bridge once");
            assertFalse(invokeSlotPredicate(slotKey, "hit"), "closing lazy bridge must withdraw slot callback");
            assertTrue(bound.restored());
        } finally {
            dev.turboism.core.reflect.HostSlotRegistry.remove(slotKey);
        }
    }

    @Test
    void pureLazyHookBridgeMaterializationFailureFailsClosedWithdrawsEffectsAndInvokesCallback() throws Exception {
        final String slotKey = "turboism.test.verified-install.lazy-fail." + System.nanoTime();
        final byte[] hostBBytes = classBytes(HostB.class);
        final Path syntheticJar = buildJarWithClass(HostB.class, hostBBytes);
        final String hostBInternal = WeaveTarget.internalName(HostB.class);
        final Fake fake = new Fake();
        final List<Class<?>> jvmLoaded = new ArrayList<>();
        jvmLoaded.add(HostA.class);
        final Instrumentation instrumentation = instrumentationWithLoadedList(fake, jvmLoaded);
        final LoadedClassSnapshot snapshot = new LoadedClassSnapshot(instrumentation);
        final List<String> events = new ArrayList<>();
        final java.util.concurrent.atomic.AtomicInteger bridgeCreateCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicBoolean capabilityRevoked =
                new java.util.concurrent.atomic.AtomicBoolean();

        final LazyTestTransformer delegate = new LazyTestTransformer(hostBInternal);
        final ClassFileTransformer slotRecordingTransformer = slotRecordingTransformer(delegate, slotKey);

        try (java.net.URLClassLoader childLoader = new java.net.URLClassLoader(
                new java.net.URL[] {syntheticJar.toUri().toURL()}, null)) {
            final var spec = new WeaveSpec<>(
                    ADMISSION,
                    "pure-lazy failing bridge hook",
                    artifact -> Optional.of(new Contract("lazy-bridge-fail")),
                    WeavePlan.parallelPrepare(
                            (contract, source) -> List.of(source.target(
                                    hostBInternal, slotRecordingTransformer, 1, delegate::matches, delegate::failure)),
                            WeavePlan.PostCheck.NONE),
                    (contract, ctx) -> {
                        bridgeCreateCalls.incrementAndGet();
                        throw new IllegalStateException("injected lazy bridge construction failure");
                    },
                    new RecordingEffects(events));
            final InstallContext ctx = new InstallContext(
                    instrumentation,
                    syntheticJar,
                    childLoader,
                    openPolicy(),
                    Runtime.version().feature(),
                    snapshot);
            final var bound = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec, ctx))
                    .hook();
            bound.setLazyFailureCallback(() -> capabilityRevoked.set(true));

            bound.weave();
            final ClassFileTransformer registered = fake.active.get(0);
            final byte[] wovenBytes = registered.transform(childLoader, hostBInternal, null, null, hostBBytes);
            assertTrue(wovenBytes != null && wovenBytes.length > 0);
            assertTrue(events.contains("confirmed:lazy-bridge-fail"));

            // First slot resolution triggers lazy materialization, which fails and must fail-closed (null slot ->
            // false).
            assertFalse(
                    invokeSlotPredicate(slotKey, "hit"),
                    "failed lazy bridge materialization must fall back to native path");
            assertEquals(1, bridgeCreateCalls.get());
            assertTrue(events.contains("withdrawn"), "lazy bridge failure must withdraw effects");
            assertTrue(capabilityRevoked.get(), "lazy bridge failure must invoke lazyFailureCallback");

            // Subsequent calls stay fail-closed and do not retry bridge construction.
            assertFalse(invokeSlotPredicate(slotKey, "hit"));
            assertEquals(1, bridgeCreateCalls.get(), "failed lazy bridge must stay latched");

            final Class<?> loadedHostB = childLoader.loadClass(HostB.class.getName());
            fake.official.put(loadedHostB, hostBBytes);
            fake.current.put(loadedHostB, wovenBytes);
            jvmLoaded.add(loadedHostB);
            bound.close();
            assertTrue(bound.restored());
        } finally {
            dev.turboism.core.reflect.HostSlotRegistry.remove(slotKey);
        }
    }

    @Test
    void pureLazyHookCloseAndRollbackBeforeMaterializationSkipBridgeClose() throws Exception {
        final String slotKey = "turboism.test.verified-install.lazy-close." + System.nanoTime();
        final byte[] hostBBytes = classBytes(HostB.class);
        final Path syntheticJar = buildJarWithClass(HostB.class, hostBBytes);
        final String hostBInternal = WeaveTarget.internalName(HostB.class);
        final Fake fake = new Fake();
        final List<Class<?>> jvmLoaded = new ArrayList<>();
        jvmLoaded.add(HostA.class);
        final Instrumentation instrumentation = instrumentationWithLoadedList(fake, jvmLoaded);
        final LoadedClassSnapshot snapshot = new LoadedClassSnapshot(instrumentation);
        final java.util.concurrent.atomic.AtomicInteger bridgeCreateCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger bridgeCloseCalls =
                new java.util.concurrent.atomic.AtomicInteger();

        final LazyTestTransformer delegate = new LazyTestTransformer(hostBInternal);
        final ClassFileTransformer slotRecordingTransformer = slotRecordingTransformer(delegate, slotKey);

        try (java.net.URLClassLoader childLoader = new java.net.URLClassLoader(
                new java.net.URL[] {syntheticJar.toUri().toURL()}, null)) {
            final var spec = new WeaveSpec<>(
                    ADMISSION,
                    "pure-lazy close-before-materialize hook",
                    artifact -> Optional.of(new Contract("lazy-close")),
                    WeavePlan.parallelPrepare(
                            (contract, source) -> List.of(source.target(
                                    hostBInternal, slotRecordingTransformer, 1, delegate::matches, delegate::failure)),
                            WeavePlan.PostCheck.NONE),
                    (contract, ctx) -> {
                        bridgeCreateCalls.incrementAndGet();
                        return new BridgeLayer() {
                            @Override
                            public void install() {}

                            @Override
                            public void close() {
                                bridgeCloseCalls.incrementAndGet();
                            }
                        };
                    },
                    WeaveEffects.none());
            final InstallContext ctx = new InstallContext(
                    instrumentation,
                    syntheticJar,
                    childLoader,
                    openPolicy(),
                    Runtime.version().feature(),
                    snapshot);
            final var bound = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, VerifiedInstall.bind(spec, ctx))
                    .hook();

            bound.prepareAndRegister();
            bound.resetAfterBatchRollback();
            assertTrue(fake.active.isEmpty(), "batch rollback must remove lazy transformer");
            assertEquals(0, bridgeCreateCalls.get());
            assertEquals(0, bridgeCloseCalls.get());

            // Replay cleanly after rollback, transform class, then close BEFORE any slot call.
            bound.weave();
            final ClassFileTransformer registered = fake.active.get(0);
            final byte[] wovenBytes = registered.transform(childLoader, hostBInternal, null, null, hostBBytes);
            final Class<?> loadedHostB = childLoader.loadClass(HostB.class.getName());
            fake.official.put(loadedHostB, hostBBytes);
            fake.current.put(loadedHostB, wovenBytes);
            jvmLoaded.add(loadedHostB);

            bound.close();
            assertTrue(bound.restored());
            assertEquals(0, bridgeCreateCalls.get(), "closing before first slot call must never create bridge");
            assertEquals(0, bridgeCloseCalls.get(), "closing unmaterialized bridge must not call bridge.close()");

            // Resolving the slot after close must NOT trigger bridge creation either.
            assertFalse(invokeSlotPredicate(slotKey, "hit"));
            assertEquals(0, bridgeCreateCalls.get(), "slot call after close must not materialize bridge");
        } finally {
            dev.turboism.core.reflect.HostSlotRegistry.remove(slotKey);
        }
    }

    private static ClassFileTransformer slotRecordingTransformer(
            final LazyTestTransformer delegate, final String slotKey) {
        return new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String name,
                    final Class<?> redefined,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                final byte[] out = delegate.transform(loader, name, redefined, domain, bytes);
                if (out != null) {
                    dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter.recordSlotKey(slotKey);
                }
                return out;
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static boolean invokeSlotPredicate(final String slotKey, final Object input) {
        dev.turboism.core.reflect.HostSlotRegistry.ensureCellResolverPublished();
        final java.util.function.Function<Object, Object> resolver = (java.util.function.Function<Object, Object>)
                System.getProperties().get(dev.turboism.core.reflect.HostSlotRegistry.SLOT_CELL_RESOLVER_PROPERTY);
        final java.util.concurrent.atomic.AtomicReference<Object> cell =
                (java.util.concurrent.atomic.AtomicReference<Object>) resolver.apply(slotKey);
        final Object value = cell.get();
        return value instanceof java.util.function.Predicate<?> predicate
                && ((java.util.function.Predicate<Object>) predicate).test(input);
    }

    private byte[] classBytes(final Class<?> type) throws Exception {
        final String resource = WeaveTarget.internalName(type) + ".class";
        try (var in = type.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing class resource: " + resource);
            }
            return in.readAllBytes();
        }
    }

    private Path buildJarWithClass(final Class<?> type, final byte[] bytes) throws Exception {
        final Path syntheticJar = directory.resolve("lazy-" + type.getSimpleName() + "-" + System.nanoTime() + ".jar");
        try (OutputStream out = Files.newOutputStream(syntheticJar);
                JarOutputStream jarOut = new JarOutputStream(out)) {
            jarOut.putNextEntry(new java.util.jar.JarEntry(WeaveTarget.internalName(type) + ".class"));
            jarOut.write(bytes);
            jarOut.closeEntry();
        }
        return syntheticJar;
    }

    private static Instrumentation instrumentationWithLoadedList(final Fake fake, final List<Class<?>> jvmLoaded) {
        final Instrumentation base = fake.instrumentation();
        return (Instrumentation) Proxy.newProxyInstance(
                VerifiedInstallTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> {
                    if ("getAllLoadedClasses".equals(method.getName())) {
                        return jvmLoaded.toArray(Class<?>[]::new);
                    }
                    return method.invoke(base, args);
                });
    }

    private WeaveSpec<Contract> spec(final Fake fake) {
        return spec(fake, List.of(target(fake.transformer("only", HostA.class), HostA.class)));
    }

    private WeaveSpec<Contract> spec(final Fake fake, final List<WeaveTarget> targets) {
        return new WeaveSpec<>(
                ADMISSION,
                "test hook",
                artifact -> Optional.of(new Contract("bound")),
                plan(targets, WeavePlan.PostCheck.NONE),
                BridgeFactory.none(),
                WeaveEffects.none());
    }

    private static WeavePlan<Contract> plan(final List<WeaveTarget> targets, final WeavePlan.PostCheck postCheck) {
        return new WeavePlan<>((contract, source) -> targets, postCheck);
    }

    private static WeaveTarget target(final Woven transformer, final Class<?> type) {
        return target(transformer, type, 1);
    }

    private static WeaveTarget target(final Woven transformer, final Class<?> type, final int expectedMatches) {
        return WeaveTarget.single(type, transformer, expectedMatches, transformer::matches, transformer::failure);
    }

    private VerifiedInstall<Contract> install(final WeaveSpec<Contract> spec, final Fake fake) throws Exception {
        final var attempt = VerifiedInstall.install(spec, context(fake, openPolicy()));
        if (!(attempt instanceof VerifiedInstall.Attempt.Installed<Contract> installed)) {
            throw new AssertionError("the spec was refused instead of installed: " + attempt);
        }
        return installed.hook();
    }

    private static WeaveSpec<Contract> withEffects(
            final WeaveSpec<Contract> spec, final WeaveEffects<Contract> effects) {
        return new WeaveSpec<>(spec.admission(), spec.feature(), spec.resolver(), spec.plan(), spec.bridge(), effects);
    }

    private InstallContext context(final Fake fake, final RuntimeStartupConfig policy) throws Exception {
        final Path artifact = directory.resolve("host.jar");
        try (OutputStream out = Files.newOutputStream(artifact);
                JarOutputStream ignored = new JarOutputStream(out)) {
            // The plan supplies its own targets, so the artifact only has to be a readable archive.
        }
        return new InstallContext(
                fake.instrumentation(),
                artifact,
                getClass().getClassLoader(),
                policy,
                Runtime.version().feature());
    }

    private static RuntimeStartupConfig openPolicy() {
        return new RuntimeStartupConfig(false, false, false, false);
    }

    /** Side effects recorded in the same event log, so their position in the protocol is observable. */
    private static final class RecordingEffects implements WeaveEffects<Contract> {
        private final List<String> events;

        RecordingEffects(final List<String> events) {
            this.events = events;
        }

        @Override
        public void confirmed(final VerifiedInstall<Contract> hook) {
            events.add("confirmed:" + hook.contract().label());
        }

        @Override
        public void withdrawn(final VerifiedInstall<Contract> hook) {
            events.add("withdrawn");
        }
    }

    /** Slot bridge recorded in the same event log. */
    private static final class RecordingBridge implements BridgeLayer {
        private final List<String> events;

        RecordingBridge(final List<String> events) {
            this.events = events;
        }

        @Override
        public void install() {
            events.add("bridge-install");
        }

        @Override
        public void close() {
            events.add("bridge-close");
        }
    }

    /** First-load-capable transformer double for testing lazy load-time weaving by internal name. */
    private static final class LazyTestTransformer implements ClassFileTransformer {
        private final String targetInternalName;
        private int matches;
        private String failure;

        LazyTestTransformer(final String targetInternalName) {
            this.targetInternalName = targetInternalName;
        }

        @Override
        public byte[] transform(
                final ClassLoader loader,
                final String name,
                final Class<?> redefined,
                final ProtectionDomain domain,
                final byte[] bytes) {
            if (bytes == null || !targetInternalName.equals(name)) {
                return null;
            }
            matches++;
            final byte[] woven = bytes.clone();
            woven[woven.length - 1] ^= 1;
            return woven;
        }

        int matches() {
            return matches;
        }

        String failure() {
            return failure;
        }
    }

    /** Byte-rewriting transformer double whose own bookkeeping the routine reads. */
    private static final class Woven implements ClassFileTransformer {
        private final String label;
        private final Set<Class<?>> owners;
        private int matches;
        private String failure;

        Woven(final String label, final Class<?>... owners) {
            this.label = label;
            this.owners = Set.of(owners);
        }

        @Override
        public byte[] transform(
                final Module module,
                final ClassLoader loader,
                final String name,
                final Class<?> redefined,
                final ProtectionDomain domain,
                final byte[] bytes) {
            if (bytes == null || redefined == null || !owners.contains(redefined)) return null;
            matches++;
            final byte[] woven = bytes.clone();
            woven[woven.length - 1] ^= 1;
            return woven;
        }

        int matches() {
            return matches;
        }

        String failure() {
            return failure;
        }
    }

    /**
     * JVM instrumentation double: byte arrays are synthetic, but registration, retransformation and the
     * retransform-visible bytes follow the real protocol, including the injected failures.
     */
    private static final class Fake implements InvocationHandler {
        final List<ClassFileTransformer> active = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        private final Map<Class<?>, byte[]> official = new LinkedHashMap<>();
        private final Map<Class<?>, byte[]> current = new LinkedHashMap<>();
        private final Map<ClassFileTransformer, String> labels = new IdentityHashMap<>();
        Throwable captureFailure;
        boolean failRemoval;

        Instrumentation instrumentation() {
            return (Instrumentation) Proxy.newProxyInstance(
                    VerifiedInstallTest.class.getClassLoader(), new Class<?>[] {Instrumentation.class}, this);
        }

        Woven transformer(final String label, final Class<?>... owners) {
            final Woven woven = new Woven(label, owners);
            labels.put(woven, label);
            for (final Class<?> owner : owners) {
                final byte[] bytes = ("official:" + owner.getName()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                official.put(owner, bytes);
                current.put(owner, bytes);
            }
            return woven;
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] args) {
            return switch (method.getName()) {
                case "isRetransformClassesSupported", "isModifiableClass" -> true;
                case "addTransformer" -> {
                    final ClassFileTransformer transformer = (ClassFileTransformer) args[0];
                    active.add(transformer);
                    events.add("add:" + label(transformer));
                    yield null;
                }
                case "removeTransformer" -> {
                    final ClassFileTransformer transformer = (ClassFileTransformer) args[0];
                    events.add("remove:" + label(transformer));
                    // Only a hook registration can be reported as not proven; the routine's own
                    // capture observer is always removable.
                    yield failRemoval && labels.containsKey(transformer) ? false : active.remove(transformer);
                }
                case "retransformClasses" -> {
                    events.add("call:retransformClasses");
                    for (final Class<?> type : (Class<?>[]) args[0]) {
                        retransform(type);
                    }
                    yield null;
                }
                case "toString" -> "FakeInstrumentation";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> throw new UnsupportedOperationException(method.getName());
            };
        }

        private void retransform(final Class<?> type) {
            events.add("retransform:" + WeaveTarget.internalName(type));
            if (captureFailure instanceof Error fatal) throw fatal;
            if (captureFailure instanceof RuntimeException ordinary) throw ordinary;
            byte[] bytes = official.get(type);
            for (final ClassFileTransformer transformer : List.copyOf(active)) {
                bytes = apply(transformer, type, bytes);
            }
            current.put(type, bytes);
        }

        private byte[] apply(final ClassFileTransformer transformer, final Class<?> type, final byte[] bytes) {
            try {
                final byte[] next = transformer.transform(
                        type.getModule(),
                        type.getClassLoader(),
                        WeaveTarget.internalName(type),
                        type,
                        type.getProtectionDomain(),
                        bytes);
                return next == null ? bytes : next;
            } catch (final IllegalClassFormatException impossible) {
                throw new AssertionError(impossible);
            }
        }

        private String label(final ClassFileTransformer transformer) {
            return labels.getOrDefault(transformer, "observer");
        }
    }

    @Test
    void lazyTargetsSelectsOnlyHostLoaderFromSameNameCollisionBucketOnInstallAndRestore() throws Exception {
        final class DefiningLoader extends ClassLoader {
            DefiningLoader() {
                super(VerifiedInstallTest.class.getClassLoader());
            }

            Class<?> define(final String binaryName, final byte[] bytes) {
                return defineClass(binaryName, bytes, 0, bytes.length);
            }
        }
        final DefiningLoader hostLoader = new DefiningLoader();
        final DefiningLoader siblingLoader = new DefiningLoader();
        final byte[] targetBytes = classBytes(HostA.class);
        final Class<?> hostTarget = hostLoader.define(HostA.class.getName(), targetBytes);
        final Class<?> siblingTarget = siblingLoader.define(HostA.class.getName(), targetBytes);
        assertFalse(hostTarget == siblingTarget);

        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = lazyFakeInstrumentation(
                () -> new Class<?>[] {siblingTarget, hostTarget, HostB.class}, type -> true, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final List<Class<?>> afterTargets = new ArrayList<>();
        final WeaveSpec<String> spec = WeaveSpec.forLazyTargets(
                "test.lazy.collision",
                "lazy collision",
                List.of(HostA.class.getName()),
                () -> List.of(new ClassFileTransformer() {}),
                null,
                null,
                afterTargets::addAll,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .build());

        final var attempt =
                VerifiedInstall.install(spec, InstallContext.withoutArtifact(instrumentation, hostLoader, snapshot));
        final var installed = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, attempt)
                .hook();
        assertEquals(List.of(hostTarget), afterTargets);
        assertEquals(List.of(hostTarget), retransformed);

        retransformed.clear();
        installed.close();
        assertEquals(List.of(hostTarget), retransformed);
    }

    @Test
    void lazyTargetsHandlesEmptyTargetListWithoutRetransforming() throws Exception {
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation =
                lazyFakeInstrumentation(() -> new Class<?>[] {HostA.class}, type -> true, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final List<Class<?>> afterTargets = new ArrayList<>();
        final WeaveSpec<String> spec = WeaveSpec.forLazyTargets(
                "test.lazy.empty",
                "lazy empty",
                List.of(),
                () -> List.of(new ClassFileTransformer() {}),
                null,
                null,
                afterTargets::addAll,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .build());

        final var attempt = VerifiedInstall.install(
                spec, InstallContext.withoutArtifact(instrumentation, HostA.class.getClassLoader(), snapshot));
        final var installed = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, attempt)
                .hook();
        assertTrue(afterTargets.isEmpty());
        assertTrue(retransformed.isEmpty());

        installed.close();
        assertTrue(retransformed.isEmpty());
    }

    @Test
    void lazyTargetsFiltersUnmodifiableClassesOnInstallAndRestoreWhenCheckModifiableDisabled() throws Exception {
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = lazyFakeInstrumentation(
                () -> new Class<?>[] {HostA.class, HostB.class}, type -> type != HostB.class, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final List<Class<?>> afterTargets = new ArrayList<>();
        final WeaveSpec<String> spec = WeaveSpec.forLazyTargets(
                "test.lazy.unmodifiable",
                "lazy unmodifiable",
                List.of(HostA.class.getName(), HostB.class.getName()),
                () -> List.of(new ClassFileTransformer() {}),
                null,
                null,
                afterTargets::addAll,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .build());

        final var attempt = VerifiedInstall.install(
                spec, InstallContext.withoutArtifact(instrumentation, HostA.class.getClassLoader(), snapshot));
        final var installed = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, attempt)
                .hook();
        assertEquals(List.of(HostA.class), afterTargets);
        assertEquals(List.of(HostA.class), retransformed);

        retransformed.clear();
        installed.close();
        assertEquals(List.of(HostA.class), retransformed);
    }

    @Test
    void lazyTargetsRestoreUsesSnapshotWhenConfiguredAndFreshEnumerationOtherwise() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<Class<?>[]> liveClasses =
                new java.util.concurrent.atomic.AtomicReference<>(new Class<?>[] {HostA.class});
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = lazyFakeInstrumentation(liveClasses::get, type -> true, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final WeaveSpec<String> snapshotRestoreSpec = WeaveSpec.forLazyTargets(
                "test.lazy.snapshot-restore",
                "lazy snapshot restore",
                List.of(HostA.class.getName(), HostB.class.getName()),
                () -> List.of(new ClassFileTransformer() {}),
                null,
                null,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .useSnapshotOnRestore(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .build());
        final var snapshotHook = assertInstanceOf(
                        VerifiedInstall.Attempt.Installed.class,
                        VerifiedInstall.install(
                                snapshotRestoreSpec,
                                InstallContext.withoutArtifact(
                                        instrumentation, HostA.class.getClassLoader(), snapshot)))
                .hook();
        assertEquals(List.of(HostA.class), retransformed);

        liveClasses.set(new Class<?>[] {HostA.class, HostB.class});
        retransformed.clear();
        snapshotHook.close();
        assertEquals(List.of(HostA.class), retransformed);

        final WeaveSpec<String> freshRestoreSpec = WeaveSpec.forLazyTargets(
                "test.lazy.fresh-restore",
                "lazy fresh restore",
                List.of(HostA.class.getName(), HostB.class.getName()),
                () -> List.of(new ClassFileTransformer() {}),
                null,
                null,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .useSnapshotOnRestore(false)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .build());
        retransformed.clear();
        final var freshHook = assertInstanceOf(
                        VerifiedInstall.Attempt.Installed.class,
                        VerifiedInstall.install(
                                freshRestoreSpec,
                                InstallContext.withoutArtifact(
                                        instrumentation, HostA.class.getClassLoader(), snapshot)))
                .hook();
        assertEquals(List.of(HostA.class), retransformed);

        retransformed.clear();
        freshHook.close();
        assertEquals(2, retransformed.size());
        assertEquals(Set.of(HostA.class, HostB.class), Set.copyOf(retransformed));
    }

    @Test
    void optionsBuilderConfiguresAllFieldsIncludingPostRegisterScanBinaryNames() {
        final List<String> mutableScanNames = new ArrayList<>(List.of(HostA.class.getName(), HostB.class.getName()));
        final WeaveSpec.Options built = WeaveSpec.Options.builder()
                .restorePolicy(WeaveSpec.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE)
                .requirePremain(true)
                .restoreObservedTargetsOnClose(true)
                .useSnapshotOnRestore(true)
                .lenientRemoval(true)
                .checkModifiableOnRestore(false)
                .retransformUnavailableMessage("no-retransform")
                .restoreFailureMessage("restore-failed")
                .premainOnlyMessage("premain-only")
                .postRegisterScanBinaryNames(mutableScanNames)
                .build();
        mutableScanNames.add("com.example.MutatedAfterBuild");

        assertEquals(WeaveSpec.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE, built.restorePolicy());
        assertTrue(built.requirePremain());
        assertTrue(built.restoreObservedTargetsOnClose());
        assertTrue(built.useSnapshotOnRestore());
        assertTrue(built.lenientRemoval());
        assertFalse(built.checkModifiableOnRestore());
        assertEquals("no-retransform", built.retransformUnavailableMessage());
        assertEquals("restore-failed", built.restoreFailureMessage());
        assertEquals("premain-only", built.premainOnlyMessage());
        assertEquals(List.of(HostA.class.getName(), HostB.class.getName()), built.postRegisterScanBinaryNames());

        assertEquals(built, built.toBuilder().build());
        assertEquals(
                List.of(),
                built.toBuilder().postRegisterScanBinaryNames(null).build().postRegisterScanBinaryNames());
    }

    @Test
    void optionsBuilderPostRegisterScanBinaryNamesDrivesDirectWeaveSpecScan() throws Exception {
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation =
                lazyFakeInstrumentation(() -> new Class<?>[] {HostA.class, HostB.class}, type -> true, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final WeaveSpec<String> spec = new WeaveSpec<>(
                new Admission("test.builder.post-scan", PolicyCheck.SKIP, JvmCheck.ANY),
                "builder post-register scan",
                ctx -> Optional.of("bound"),
                new WeavePlan<>(
                        (ignored, source) -> List.of(WeaveTarget.registeredOnlyInternalNames(
                                new ClassFileTransformer() {}, Set.of(WeaveTarget.internalName(HostA.class)))),
                        WeavePlan.PostCheck.NONE),
                BridgeFactory.none(),
                WeaveEffects.none(),
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .postRegisterScanBinaryNames(List.of(HostA.class.getName()))
                        .build());

        final var installed = assertInstanceOf(
                        VerifiedInstall.Attempt.Installed.class,
                        VerifiedInstall.install(
                                spec,
                                InstallContext.withoutArtifact(
                                        instrumentation, HostA.class.getClassLoader(), snapshot)))
                .hook();
        assertEquals(List.of(HostA.class), installed.lastScannedTargets());
        assertEquals(List.of(HostA.class), retransformed);

        retransformed.clear();
        installed.close();
        assertEquals(List.of(HostA.class), retransformed);
    }

    @Test
    void lazyTargetsDeferredParticipantSupportsParallelPrepareAndBuildsTransformersOnce() throws Exception {
        final List<Class<?>> retransformed = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                VerifiedInstallTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> new Class<?>[] {HostA.class};
                    case "isModifiableClass" -> true;
                    case "addTransformer" -> {
                        events.add("addTransformer");
                        yield null;
                    }
                    case "removeTransformer" -> {
                        events.add("removeTransformer");
                        yield true;
                    }
                    case "retransformClasses" -> {
                        retransformed.addAll(List.of((Class<?>[]) arguments[0]));
                        yield null;
                    }
                    case "toString" -> "LazyParallelPrepareInstrumentation";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == arguments[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);
        final java.util.concurrent.atomic.AtomicInteger factoryCalls = new java.util.concurrent.atomic.AtomicInteger();
        final WeaveSpec<String> spec = WeaveSpec.forLazyTargets(
                "test.lazy.parallel-prepare",
                "lazy parallel prepare",
                List.of(HostA.class.getName()),
                () -> {
                    factoryCalls.incrementAndGet();
                    events.add("buildTransformer");
                    return List.of(new ClassFileTransformer() {});
                },
                () -> events.add("installBridge"),
                () -> events.add("uninstallBridge"),
                targets -> events.add("afterRetransform:" + targets.size()),
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .build());

        final List<dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant> deferred = new ArrayList<>();
        final VerifiedInstall<?> handle;
        try (AutoCloseable ignored = dev.turboism.adapter.cubism.optimization.BatchRetransform.openWeaveSink(
                new dev.turboism.adapter.cubism.optimization.BatchRetransform.WeaveSink() {
                    @Override
                    public void defer(
                            final dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant participant) {
                        deferred.add(participant);
                    }

                    @Override
                    public void afterWeave(final Runnable action) {}
                })) {
            handle = assertInstanceOf(
                            VerifiedInstall.Attempt.Installed.class,
                            VerifiedInstall.install(
                                    spec,
                                    InstallContext.withoutArtifact(
                                            instrumentation, HostA.class.getClassLoader(), snapshot)))
                    .hook();
        }

        assertEquals(1, deferred.size());
        final var participant = deferred.get(0);
        assertTrue(participant.supportsParallelPrepare());

        // prepareReadOnly must only build transformers, never touch bridges or Instrumentation.addTransformer.
        participant.prepareReadOnly();
        assertEquals(1, factoryCalls.get());
        assertEquals(List.of("buildTransformer"), events);

        // prepareAndRegister must reuse prepared transformers, install bridge, and register transformer.
        final List<Class<?>> targets = participant.prepareAndRegister();
        assertEquals(List.of(HostA.class), targets);
        assertEquals(1, factoryCalls.get(), "transformerFactory must not be invoked twice");
        assertEquals(List.of("buildTransformer", "installBridge", "addTransformer"), events);

        participant.finishAfterRetransform();
        assertEquals(List.of("buildTransformer", "installBridge", "addTransformer", "afterRetransform:1"), events);

        // Rollback must reset state so a replay builds fresh transformers cleanly.
        participant.resetAfterBatchRollback();
        participant.weave();
        assertEquals(2, factoryCalls.get());
        handle.close();
    }

    private static Instrumentation lazyFakeInstrumentation(
            final java.util.function.Supplier<Class<?>[]> loadedClasses,
            final java.util.function.Predicate<Class<?>> modifiable,
            final List<Class<?>> retransformed) {
        return (Instrumentation) Proxy.newProxyInstance(
                VerifiedInstallTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> loadedClasses.get();
                    case "isModifiableClass" -> modifiable.test((Class<?>) arguments[0]);
                    case "addTransformer" -> null;
                    case "removeTransformer" -> true;
                    case "retransformClasses" -> {
                        retransformed.addAll(List.of((Class<?>[]) arguments[0]));
                        yield null;
                    }
                    case "toString" -> "LazyFakeInstrumentation";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == arguments[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
