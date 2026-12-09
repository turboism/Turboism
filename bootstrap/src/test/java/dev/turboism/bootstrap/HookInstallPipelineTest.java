package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Pins the hook phase schedule: binding, declaration-ordered weaving, batch-retransform eligibility,
 * deferred post-weave callbacks, and per-hook containment.
 *
 * <p>The retransformation gateway is a fake, so every path runs without a real
 * {@link Instrumentation}.</p>
 */
class HookInstallPipelineTest {

    private static final HookContributor.Phase PHASE = HookContributor.Phase.HOST_RESOLVED;

    private final List<String> events = new ArrayList<>();
    private final HookRegistry registry = new HookRegistry();

    /** Target stand-in: the fake gateway never hands these classes to a JVM. */
    private static final class FirstTarget {}

    /** Second target stand-in, so a batch covers more than one hook. */
    private static final class SecondTarget {}

    @Test
    void deferredHooksWeaveInDeclarationOrderUnderOneBatchedRetransformation() {
        final FakeRetransform retransform = new FakeRetransform(events, true, false);
        final HookContributor inline = FakeContributor.inline("inline", events);
        final HookContributor first =
                FakeContributor.deferring("first", events, new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second =
                FakeContributor.deferring("second", events, new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed =
                pipeline(retransform).installPhase(List.of(first, inline, second), PHASE, environment());

        assertEquals(List.of(first, inline, second), installed);
        assertEquals(List.of("gateway", "prepare:a", "prepare:b", "retransform", "finish:a", "finish:b"), events);
        assertEquals(List.of(List.of(FirstTarget.class, SecondTarget.class)), retransform.batched());
    }

    @Test
    void phaseWithoutASharedGatewayWeavesEveryHookOnItsOwnInDeclarationOrder() {
        final FakeRetransform retransform = new FakeRetransform(events, false, false);
        final HookContributor first =
                FakeContributor.deferring("first", events, new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second =
                FakeContributor.deferring("second", events, new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed =
                pipeline(retransform).installPhase(List.of(first, second), PHASE, environment());

        assertEquals(List.of(first, second), installed);
        assertEquals(List.of("gateway", "weave:a", "weave:b"), events);
        assertTrue(retransform.batched().isEmpty(), "a refused gateway must see no retransformation");
    }

    @Test
    void failedBatchedRetransformationRollsBackAndReplaysEveryHookAlone() {
        final FakeRetransform retransform = new FakeRetransform(events, true, true);
        final List<String> warnings = new ArrayList<>();
        final HookContributor first =
                FakeContributor.deferring("first", events, new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second =
                FakeContributor.deferring("second", events, new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed =
                pipeline(retransform, warnings::add).installPhase(List.of(first, second), PHASE, environment());

        assertEquals(List.of(first, second), installed);
        assertEquals(
                List.of("gateway", "prepare:a", "prepare:b", "rollback:b", "rollback:a", "weave:a", "weave:b"), events);
        assertEquals(
                List.of("Turboism batched retransform fell back to per-hook weaving: IllegalStateException"), warnings);
    }

    @Test
    void deferredPostWeaveLoggingRunsAfterTheWeaveThatPopulatesItsTargets() {
        final FakeWeave woven = new FakeWeave(events, "a", false, FirstTarget.class);
        final FakeWeave sibling = new FakeWeave(events, "b", false, SecondTarget.class);
        final HookContributor first = FakeContributor.deferred("first", events, List.of(woven::logAfterWeave), woven);
        final HookContributor second =
                FakeContributor.deferred("second", events, List.of(sibling::logAfterWeave), sibling);

        pipeline(new FakeRetransform(events, true, false)).installPhase(List.of(first, second), PHASE, environment());

        assertEquals(
                List.of(
                        "gateway",
                        "prepare:a",
                        "prepare:b",
                        "retransform",
                        "finish:a",
                        "log:a:after-weave",
                        "finish:b",
                        "log:b:after-weave"),
                events);
    }

    @Test
    void failedInstallWithdrawsOnlyThatHookAndNeverEnrollsIt() {
        final HookContributor rejected = FakeContributor.rejectingInstall("rejected", events);
        final HookContributor first =
                FakeContributor.deferring("first", events, new FakeWeave(events, "a", false, FirstTarget.class));
        final HookContributor second =
                FakeContributor.deferring("second", events, new FakeWeave(events, "b", false, SecondTarget.class));

        final List<HookContributor> installed = pipeline(new FakeRetransform(events, true, false))
                .installPhase(List.of(rejected, first, second), PHASE, environment());

        assertEquals(List.of(first, second), installed);
        assertFalse(registry.contains(rejected.id()), "a failed install must not enroll a handle");
        assertTrue(registry.contains(first.id()));
        assertTrue(registry.contains(second.id()));
    }

    @Test
    void failedWeaveProofWithdrawsOnlyThatHookAndKeepsItsSiblingWoven() {
        final HookContributor failing =
                FakeContributor.deferring("failing", events, new FakeWeave(events, "bad", true, FirstTarget.class));
        final HookContributor healthy =
                FakeContributor.deferring("healthy", events, new FakeWeave(events, "good", false, SecondTarget.class));

        final List<HookContributor> installed = pipeline(new FakeRetransform(events, true, false))
                .installPhase(List.of(failing, healthy), PHASE, environment());

        assertEquals(List.of(healthy), installed);
        assertEquals(
                List.of(
                        "gateway",
                        "prepare:bad",
                        "prepare:good",
                        "retransform",
                        "finish:bad",
                        "close:failing",
                        "finish:good"),
                events);
        assertFalse(registry.contains(failing.id()), "a failed weave proof must close its handle");
        assertTrue(registry.contains(healthy.id()));
    }

    private HookInstallPipeline pipeline(final WeaveRetransform retransform) {
        return pipeline(retransform, message -> {});
    }

    private HookInstallPipeline pipeline(final WeaveRetransform retransform, final Consumer<String> warn) {
        return HookInstallPipeline.create(() -> registry, message -> {}, warn, retransform);
    }

    private static HookEnvironment environment() {
        return HookEnvironment.builder().build();
    }

    /** One scheduling unit that records each protocol step the phase ran on it. */
    private static final class FakeWeave implements DeferredWeave {

        private final List<String> events;
        private final String id;
        private final boolean failsOnFinish;
        private final List<Class<?>> targets;
        private boolean finished;

        private FakeWeave(
                final List<String> events, final String id, final boolean failsOnFinish, final Class<?>... targets) {
            this.events = events;
            this.id = id;
            this.failsOnFinish = failsOnFinish;
            this.targets = List.of(targets);
        }

        @Override
        public Instrumentation instrumentation() {
            return null;
        }

        @Override
        public List<Class<?>> prepareAndRegister() {
            events.add("prepare:" + id);
            return targets;
        }

        @Override
        public void finishAfterRetransform() {
            events.add("finish:" + id);
            if (failsOnFinish) {
                throw new IllegalStateException("weave proof rejected: " + id);
            }
            finished = true;
        }

        @Override
        public void weave() {
            events.add("weave:" + id);
            finished = true;
        }

        @Override
        public void resetAfterBatchRollback() {
            events.add("rollback:" + id);
        }

        private void logAfterWeave() {
            events.add("log:" + id + (finished ? ":after-weave" : ":before-weave"));
        }
    }

    /** Contributor that publishes its weaves through the phase batch, like the verified family. */
    private static final class FakeContributor implements HookContributor {

        private final String id;
        private final List<String> events;
        private final List<Runnable> afterWeave;
        private final List<DeferredWeave> weaves;
        private final boolean defersWeave;
        private final boolean rejectsInstall;

        private FakeContributor(
                final String id,
                final List<String> events,
                final List<Runnable> afterWeave,
                final List<DeferredWeave> weaves,
                final boolean defersWeave,
                final boolean rejectsInstall) {
            this.id = id;
            this.events = events;
            this.afterWeave = afterWeave;
            this.weaves = weaves;
            this.defersWeave = defersWeave;
            this.rejectsInstall = rejectsInstall;
        }

        private static FakeContributor deferred(
                final String id,
                final List<String> events,
                final List<Runnable> afterWeave,
                final DeferredWeave weave) {
            return new FakeContributor(id, events, afterWeave, List.of(weave), true, false);
        }

        private static FakeContributor deferring(
                final String id, final List<String> events, final DeferredWeave weave) {
            return deferred(id, events, List.of(), weave);
        }

        private static FakeContributor inline(final String id, final List<String> events) {
            return new FakeContributor(id, events, List.of(), List.of(), false, false);
        }

        private static FakeContributor rejectingInstall(final String id, final List<String> events) {
            return new FakeContributor(id, events, List.of(), List.of(), false, true);
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public Phase phase() {
            return PHASE;
        }

        @Override
        public boolean admitted(final HookEnvironment environment) {
            return true;
        }

        @Override
        public AutoCloseable install(final HookEnvironment environment) {
            if (rejectsInstall) {
                throw new IllegalStateException("install rejected: " + id);
            }
            for (DeferredWeave weave : weaves) {
                WeaveDeferral.defer(weave);
            }
            for (Runnable action : afterWeave) {
                WeaveDeferral.afterWeave(action);
            }
            return () -> events.add("close:" + id);
        }

        @Override
        public boolean defersWeave() {
            return defersWeave;
        }
    }

    /** Fake seam: records the batched targets, and can refuse or fail the batch. */
    private static final class FakeRetransform implements WeaveRetransform {

        private final List<String> events;
        private final List<List<Class<?>>> batched = new ArrayList<>();
        private final boolean batches;
        private final boolean fails;

        private FakeRetransform(final List<String> events, final boolean batches, final boolean fails) {
            this.events = events;
            this.batches = batches;
            this.fails = fails;
        }

        @Override
        public Optional<Gateway> gatewayFor(final List<DeferredWeave> weaves) {
            events.add("gateway");
            if (!batches) {
                return Optional.empty();
            }
            return Optional.of(targets -> {
                if (fails) {
                    throw new IllegalStateException("retransformation rejected");
                }
                batched.add(List.copyOf(targets));
                events.add("retransform");
            });
        }

        private List<List<Class<?>>> batched() {
            return List.copyOf(batched);
        }
    }
}
