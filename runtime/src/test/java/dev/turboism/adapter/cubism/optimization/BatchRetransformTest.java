package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.BatchRetransform;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class BatchRetransformTest {

    private static final class TargetA {}

    private static final class TargetB {}

    private static final class TargetC {}

    @Test
    void retransformWithFallbackBatchesHealthyTargetsIntoOneCall() throws Exception {
        final List<List<Class<?>>> calls = new ArrayList<>();
        final Instrumentation instrumentation = recordingInstrumentation(calls, null, null);

        final int count = BatchRetransform.retransformWithFallback(
                instrumentation, List.of(TargetA.class, TargetB.class, TargetA.class));

        assertEquals(2, count);
        assertEquals(List.of(List.of(TargetA.class, TargetB.class)), calls);
    }

    @Test
    void retransformWithFallbackIsolatesFailingClassAndRestoresSiblings() {
        final List<List<Class<?>>> calls = new ArrayList<>();
        final Instrumentation instrumentation =
                recordingInstrumentation(calls, TargetB.class, new IllegalStateException("target B rejected"));

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> BatchRetransform.retransformWithFallback(
                        instrumentation, List.of(TargetA.class, TargetB.class, TargetC.class)));

        assertEquals("target B rejected", thrown.getMessage());
        assertEquals(
                List.of(
                        List.of(TargetA.class, TargetB.class, TargetC.class),
                        List.of(TargetA.class),
                        List.of(TargetB.class),
                        List.of(TargetC.class)),
                calls);
    }

    @Test
    void retransformBestEffortSwallowsNonFatalFailureAfterPerClassFallback() {
        final List<List<Class<?>>> calls = new ArrayList<>();
        final Instrumentation instrumentation =
                recordingInstrumentation(calls, TargetB.class, new IllegalStateException("best-effort failure"));

        BatchRetransform.retransformBestEffort(instrumentation, List.of(TargetA.class, TargetB.class, TargetC.class));

        assertEquals(
                List.of(
                        List.of(TargetA.class, TargetB.class, TargetC.class),
                        List.of(TargetA.class),
                        List.of(TargetB.class),
                        List.of(TargetC.class)),
                calls);
    }

    @Test
    void retransformBestEffortPropagatesFatalErrorsImmediately() {
        final List<List<Class<?>>> calls = new ArrayList<>();
        final OutOfMemoryError fatal = new OutOfMemoryError("fatal");
        final Instrumentation instrumentation = recordingInstrumentation(calls, TargetB.class, fatal);

        final OutOfMemoryError thrown = assertThrows(
                OutOfMemoryError.class,
                () -> BatchRetransform.retransformBestEffort(instrumentation, List.of(TargetA.class, TargetB.class)));

        assertSame(fatal, thrown);
        assertEquals(List.of(List.of(TargetA.class, TargetB.class)), calls);
    }

    @Test
    void deferOrWeaveRunsInlineWithoutSinkAndDefersWhenSinkIsOpen() throws Exception {
        final List<String> events = new ArrayList<>();
        final BatchRetransform.Participant participant = new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return null;
            }

            @Override
            public List<Class<?>> prepareAndRegister() {
                events.add("prepare");
                return List.of(TargetA.class);
            }

            @Override
            public void finishAfterRetransform() {
                events.add("finish");
            }

            @Override
            public void weave() {
                events.add("weave");
            }

            @Override
            public void resetAfterBatchRollback() {
                events.add("rollback");
            }
        };

        assertFalse(BatchRetransform.isWeaveBatchActive());
        BatchRetransform.deferOrWeave(participant);
        assertEquals(List.of("weave"), events);

        events.clear();
        final List<BatchRetransform.Participant> deferred = new ArrayList<>();
        final List<Runnable> afterWeave = new ArrayList<>();
        try (AutoCloseable ignored = BatchRetransform.openWeaveSink(new BatchRetransform.WeaveSink() {
            @Override
            public void defer(final BatchRetransform.Participant item) {
                deferred.add(item);
            }

            @Override
            public void afterWeave(final Runnable action) {
                afterWeave.add(action);
            }
        })) {
            assertTrue(BatchRetransform.isWeaveBatchActive());
            BatchRetransform.deferOrWeave(participant);
            BatchRetransform.afterWeave(() -> events.add("after"));
        }
        assertFalse(BatchRetransform.isWeaveBatchActive());
        assertEquals(List.of(), events);
        assertEquals(List.of(participant), deferred);
        assertEquals(1, afterWeave.size());
        afterWeave.get(0).run();
        assertEquals(List.of("after"), events);
    }

    @Test
    void restoreBatchCoalescesTargetsAndRunsAfterRestoreCallbacks() {
        final List<List<Class<?>>> calls = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        final Instrumentation instrumentation = recordingInstrumentation(calls, null, null);

        try (BatchRetransform.RestoreBatch batch = BatchRetransform.beginRestoreBatch(inst -> inst)) {
            assertTrue(BatchRetransform.isRestoreBatchActive());
            BatchRetransform.restoreOrDefer(
                    instrumentation, List.of(TargetA.class, TargetB.class), () -> events.add("ok-1"), null);
            BatchRetransform.afterRestore(() -> events.add("after-1"));
            BatchRetransform.restoreBestEffortOrDefer(instrumentation, List.of(TargetB.class, TargetC.class));
            BatchRetransform.afterRestore(() -> events.add("after-2"));
            assertTrue(calls.isEmpty(), "restore must stay deferred until flush");
            batch.flush(msg -> {}, msg -> {});
        }
        assertFalse(BatchRetransform.isRestoreBatchActive());
        assertEquals(List.of(List.of(TargetA.class, TargetB.class, TargetC.class)), calls);
        assertEquals(List.of("ok-1", "after-1", "after-2"), events);
    }

    private static Instrumentation recordingInstrumentation(
            final List<List<Class<?>>> calls, final Class<?> failingTarget, final Throwable failure) {
        return (Instrumentation) Proxy.newProxyInstance(
                BatchRetransformTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported", "isModifiableClass" -> true;
                    case "retransformClasses" -> {
                        final Class<?>[] targets = (Class<?>[]) args[0];
                        calls.add(List.of(targets));
                        if (failingTarget != null) {
                            for (final Class<?> target : targets) {
                                if (target == failingTarget) {
                                    throw failure;
                                }
                            }
                        }
                        yield null;
                    }
                    case "toString" -> "RecordingBatchRetransformInstrumentation";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
