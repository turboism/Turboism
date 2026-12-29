package dev.turboism.adapter.cubism.editor.timeline.loopassist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Behavioral tests for {@link TimelineLoopEditAssistHook} across all three reviewed Cubism
 * generations ({@code 5.0.00–5.1.03} no-op, {@code 5.2.00–5.2.02} post-sync, {@code 5.2.03–5.3.05}
 * before/after snapshot), verifying lazy class loading, single-undo boundary mirroring, no-UI
 * fallback, exception/postcondition static field cleanup, and re-entrancy protection.
 */
public final class TimelineLoopEditAssistHookTest {

    private static final String FAKE_SCENE_SOURCE_INTERNAL =
            FakeSceneSource.class.getName().replace('.', '/');

    /** Public test scene source carrying boundary keyframes and a single-step undo snapshot. */
    public static final class FakeSceneSource {
        boolean loopMotionEditAssist;
        final Map<Integer, Double> keyframes = new LinkedHashMap<>();

        Map<Integer, Double> snapshot() {
            return new LinkedHashMap<>(keyframes);
        }

        void restore(final Map<Integer, Double> state) {
            keyframes.clear();
            keyframes.putAll(state);
        }
    }

    /** Callback bridge invoked by ASM-generated fake native loop assist classes. */
    public interface NativeCallback {
        void onBefore(FakeSceneSource scene);

        void onAfter(FakeSceneSource scene);
    }

    public static volatile NativeCallback activeCallback;

    @AfterEach
    void clearCallback() {
        activeCallback = null;
    }

    @Test
    void pre52GenerationIsNoopAndNeverLoadsHostAssistClass() {
        final TrackingAssistClassLoader loader = new TrackingAssistClassLoader();
        final AnimationLoopEditAssistHostProfile profile =
                AnimationLoopEditAssistHostProfile.forVersion("5.1.03").orElseThrow();
        final TimelineLoopEditAssistHook hook = TimelineLoopEditAssistHook.forCustomHost(
                Optional.of(profile), loader, FAKE_SCENE_SOURCE_INTERNAL, s -> true);
        final FakeSceneSource scene = new FakeSceneSource();
        scene.loopMotionEditAssist = true;

        try (TimelineLoopEditAssistHook.Session session = hook.begin(scene)) {
            assertSame(TimelineLoopEditAssistHook.NOOP_SESSION, session);
            session.afterPrimaryMutation();
        }
        assertTrue(loader.loadedAssistClasses.isEmpty(), "5.1.03 must never load any loop assist class");
    }

    @Test
    void disabledLoopAssistFlagNeverLoadsOrInvokesHostAssistClass() {
        final TrackingAssistClassLoader loader = new TrackingAssistClassLoader();
        final AnimationLoopEditAssistHostProfile profile =
                AnimationLoopEditAssistHostProfile.forVersion("5.3.05").orElseThrow();
        final TimelineLoopEditAssistHook hook = TimelineLoopEditAssistHook.forCustomHost(
                Optional.of(profile),
                loader,
                FAKE_SCENE_SOURCE_INTERNAL,
                s -> ((FakeSceneSource) s).loopMotionEditAssist);
        final FakeSceneSource scene = new FakeSceneSource();
        scene.loopMotionEditAssist = false;

        try (TimelineLoopEditAssistHook.Session session = hook.begin(scene)) {
            assertSame(TimelineLoopEditAssistHook.NOOP_SESSION, session);
            session.afterPrimaryMutation();
        }
        assertTrue(loader.loadedAssistClasses.isEmpty(), "disabled flag must not load loop assist class");
    }

    @Test
    void postSyncGeneration5200MirrorsBoundaryInsideSingleUndoAndClearsStaticFields() throws Exception {
        final TrackingAssistClassLoader loader = new TrackingAssistClassLoader();
        final AnimationLoopEditAssistHostProfile profile =
                AnimationLoopEditAssistHostProfile.forVersion("5.2.00").orElseThrow();
        final TimelineLoopEditAssistHook hook = TimelineLoopEditAssistHook.forCustomHost(
                Optional.of(profile),
                loader,
                FAKE_SCENE_SOURCE_INTERNAL,
                s -> ((FakeSceneSource) s).loopMotionEditAssist);

        final FakeSceneSource scene = new FakeSceneSource();
        scene.loopMotionEditAssist = true;
        scene.keyframes.put(0, 0.0);
        scene.keyframes.put(30, 0.0);

        final List<String> events = new ArrayList<>();
        activeCallback = new NativeCallback() {
            @Override
            public void onBefore(final FakeSceneSource s) {
                events.add("unexpected-before");
            }

            @Override
            public void onAfter(final FakeSceneSource s) {
                events.add("after");
                // Mirror workspace start frame 0 -> end frame 30
                s.keyframes.put(30, s.keyframes.get(0));
            }
        };

        // Simulate single GroupUndo transaction: snapshot before mutation, mutate, mirror, commit
        final Map<Integer, Double> undoSnapshot = scene.snapshot();
        try (TimelineLoopEditAssistHook.Session session = hook.begin(scene)) {
            events.add("mutate");
            scene.keyframes.put(0, 1.0);
            session.afterPrimaryMutation();
        }
        final Map<Integer, Double> redoSnapshot = scene.snapshot();

        assertEquals(List.of("mutate", "after"), events);
        assertEquals(1.0, scene.keyframes.get(0));
        assertEquals(1.0, scene.keyframes.get(30));

        // Single undo restores both primary edit and mirrored boundary; redo restores both
        scene.restore(undoSnapshot);
        assertEquals(0.0, scene.keyframes.get(0));
        assertEquals(0.0, scene.keyframes.get(30));
        scene.restore(redoSnapshot);
        assertEquals(1.0, scene.keyframes.get(0));
        assertEquals(1.0, scene.keyframes.get(30));

        final Class<?> assistClass = loader.loadClass("com.live2d.cubism.view.palette.timeline.b.a");
        for (final String fieldName : profile.cleanupFields()) {
            assertNull(readStaticField(assistClass, fieldName), "5.2.00 field " + fieldName + " must be cleared");
        }
    }

    @Test
    void snapshotGeneration5305RunsBeforeAndAfterAndCleansStaticSnapshotFields() throws Exception {
        final TrackingAssistClassLoader loader = new TrackingAssistClassLoader();
        final AnimationLoopEditAssistHostProfile profile =
                AnimationLoopEditAssistHostProfile.forVersion("5.3.05").orElseThrow();
        final TimelineLoopEditAssistHook hook = TimelineLoopEditAssistHook.forCustomHost(
                Optional.of(profile),
                loader,
                FAKE_SCENE_SOURCE_INTERNAL,
                s -> ((FakeSceneSource) s).loopMotionEditAssist);

        final FakeSceneSource scene = new FakeSceneSource();
        scene.loopMotionEditAssist = true;
        scene.keyframes.put(0, 0.25);
        scene.keyframes.put(30, 0.25);

        final List<String> events = new ArrayList<>();
        activeCallback = new NativeCallback() {
            @Override
            public void onBefore(final FakeSceneSource s) {
                events.add("before");
                try {
                    final Class<?> cls = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
                    writeStaticField(cls, "h", List.of("pre-snapshot"));
                    writeStaticField(cls, "i", List.of("post-snapshot"));
                    writeStaticField(cls, "j", "range-0..30");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public void onAfter(final FakeSceneSource s) {
                events.add("after");
                s.keyframes.put(30, s.keyframes.get(0));
            }
        };

        try (TimelineLoopEditAssistHook.Session session = hook.begin(scene)) {
            events.add("mutate");
            scene.keyframes.put(0, 0.75);
            session.afterPrimaryMutation();
        }

        assertEquals(List.of("before", "mutate", "after"), events);
        assertEquals(0.75, scene.keyframes.get(0));
        assertEquals(0.75, scene.keyframes.get(30));

        final Class<?> assistClass = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
        for (final String fieldName : profile.cleanupFields()) {
            assertNull(readStaticField(assistClass, fieldName), "5.3.05 field " + fieldName + " must be cleared");
        }
    }

    @Test
    void noUiFailureInBeforeSnapshotDegradesCleanlyToRootTrackMirror() throws Exception {
        final TrackingAssistClassLoader loader = new TrackingAssistClassLoader();
        final AnimationLoopEditAssistHostProfile profile =
                AnimationLoopEditAssistHostProfile.forVersion("5.3.05").orElseThrow();
        final TimelineLoopEditAssistHook hook = TimelineLoopEditAssistHook.forCustomHost(
                Optional.of(profile),
                loader,
                FAKE_SCENE_SOURCE_INTERNAL,
                s -> ((FakeSceneSource) s).loopMotionEditAssist);

        final FakeSceneSource scene = new FakeSceneSource();
        scene.loopMotionEditAssist = true;
        final AtomicBoolean sawClearedSnapshotInAfter = new AtomicBoolean(false);
        activeCallback = new NativeCallback() {
            @Override
            public void onBefore(final FakeSceneSource s) {
                try {
                    final Class<?> cls = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
                    writeStaticField(cls, "h", List.of("partial-snapshot"));
                    writeStaticField(cls, "i", List.of("stale"));
                    writeStaticField(cls, "j", "stale-range");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                throw new NullPointerException("Simulated Utils.v.a.K() failure without timeline UI");
            }

            @Override
            public void onAfter(final FakeSceneSource s) {
                try {
                    final Class<?> cls = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
                    sawClearedSnapshotInAfter.set(readStaticField(cls, "h") == null
                            && readStaticField(cls, "i") == null
                            && readStaticField(cls, "j") == null);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                s.keyframes.put(30, s.keyframes.get(0));
            }
        };

        try (TimelineLoopEditAssistHook.Session session = hook.begin(scene)) {
            scene.keyframes.put(0, 0.9);
            session.afterPrimaryMutation();
        }

        assertTrue(sawClearedSnapshotInAfter.get(), "beforeEdit failure must clear h/i/j before afterEdit");
        assertEquals(0.9, scene.keyframes.get(30), "afterEdit must still mirror via CSceneSource root tracks");
    }

    @Test
    void noUiFailureInAfterDiffRetriesOnceWithClearedSnapshot() throws Exception {
        final TrackingAssistClassLoader loader = new TrackingAssistClassLoader();
        final AnimationLoopEditAssistHostProfile profile =
                AnimationLoopEditAssistHostProfile.forVersion("5.3.05").orElseThrow();
        final TimelineLoopEditAssistHook hook = TimelineLoopEditAssistHook.forCustomHost(
                Optional.of(profile),
                loader,
                FAKE_SCENE_SOURCE_INTERNAL,
                s -> ((FakeSceneSource) s).loopMotionEditAssist);

        final FakeSceneSource scene = new FakeSceneSource();
        scene.loopMotionEditAssist = true;
        final AtomicInteger afterAttempts = new AtomicInteger(0);
        activeCallback = new NativeCallback() {
            @Override
            public void onBefore(final FakeSceneSource s) {
                try {
                    final Class<?> cls = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
                    writeStaticField(cls, "h", List.of("captured"));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public void onAfter(final FakeSceneSource s) {
                final int attempt = afterAttempts.incrementAndGet();
                try {
                    final Class<?> cls = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
                    if (attempt == 1) {
                        assertNotNull(readStaticField(cls, "h"));
                        throw new IllegalStateException("Simulated UI diff failure inside f(CSceneSource)");
                    }
                    assertNull(readStaticField(cls, "h"), "retry must run with cleared h snapshot");
                    s.keyframes.put(30, s.keyframes.get(0));
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };

        try (TimelineLoopEditAssistHook.Session session = hook.begin(scene)) {
            scene.keyframes.put(0, 0.5);
            session.afterPrimaryMutation();
        }

        assertEquals(2, afterAttempts.get());
        assertEquals(0.5, scene.keyframes.get(30));
    }

    @Test
    void primaryMutationFailureCleansStaticSnapshotFieldsAndAllowsNextTransaction() throws Exception {
        final TrackingAssistClassLoader loader = new TrackingAssistClassLoader();
        final AnimationLoopEditAssistHostProfile profile =
                AnimationLoopEditAssistHostProfile.forVersion("5.3.05").orElseThrow();
        final TimelineLoopEditAssistHook hook = TimelineLoopEditAssistHook.forCustomHost(
                Optional.of(profile),
                loader,
                FAKE_SCENE_SOURCE_INTERNAL,
                s -> ((FakeSceneSource) s).loopMotionEditAssist);

        final FakeSceneSource scene = new FakeSceneSource();
        scene.loopMotionEditAssist = true;
        final AtomicInteger afterCalls = new AtomicInteger(0);
        activeCallback = new NativeCallback() {
            @Override
            public void onBefore(final FakeSceneSource s) {
                try {
                    final Class<?> cls = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
                    writeStaticField(cls, "b", 1);
                    writeStaticField(cls, "c", Boolean.TRUE);
                    writeStaticField(cls, "h", List.of("dirty-h"));
                    writeStaticField(cls, "i", List.of("dirty-i"));
                    writeStaticField(cls, "j", "dirty-j");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public void onAfter(final FakeSceneSource s) {
                afterCalls.incrementAndGet();
                s.keyframes.put(30, s.keyframes.get(0));
            }
        };

        assertThrows(IllegalStateException.class, () -> {
            try (TimelineLoopEditAssistHook.Session session = hook.begin(scene)) {
                throw new IllegalStateException("Simulated verifyApplied failure");
            }
        });

        assertEquals(0, afterCalls.get(), "afterPrimaryMutation must not run on failed transaction");
        final Class<?> assistClass = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
        for (final String fieldName : profile.cleanupFields()) {
            assertNull(readStaticField(assistClass, fieldName), "failed transaction must clear " + fieldName);
        }

        // Subsequent transaction runs cleanly (re-entrancy lock was released)
        try (TimelineLoopEditAssistHook.Session next = hook.begin(scene)) {
            scene.keyframes.put(0, 0.42);
            next.afterPrimaryMutation();
        }
        assertEquals(1, afterCalls.get());
        assertEquals(0.42, scene.keyframes.get(30));
    }

    @Test
    void reentrantBeginReturnsNoopAndPreservesOuterSnapshotState() throws Exception {
        final TrackingAssistClassLoader loader = new TrackingAssistClassLoader();
        final AnimationLoopEditAssistHostProfile profile =
                AnimationLoopEditAssistHostProfile.forVersion("5.3.05").orElseThrow();
        final TimelineLoopEditAssistHook hook = TimelineLoopEditAssistHook.forCustomHost(
                Optional.of(profile),
                loader,
                FAKE_SCENE_SOURCE_INTERNAL,
                s -> ((FakeSceneSource) s).loopMotionEditAssist);

        final FakeSceneSource scene = new FakeSceneSource();
        scene.loopMotionEditAssist = true;
        final AtomicInteger beforeCalls = new AtomicInteger(0);
        final AtomicInteger afterCalls = new AtomicInteger(0);
        activeCallback = new NativeCallback() {
            @Override
            public void onBefore(final FakeSceneSource s) {
                beforeCalls.incrementAndGet();
                try {
                    final Class<?> cls = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
                    writeStaticField(cls, "h", List.of("outer-snapshot"));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public void onAfter(final FakeSceneSource s) {
                afterCalls.incrementAndGet();
            }
        };

        final Class<?> assistClass;
        try (TimelineLoopEditAssistHook.Session outer = hook.begin(scene)) {
            assistClass = loader.loadClass("com.live2d.cubism.view.palette.timeline.loopAnimation.a");
            try (TimelineLoopEditAssistHook.Session nested = hook.begin(scene)) {
                assertSame(TimelineLoopEditAssistHook.NOOP_SESSION, nested);
                nested.afterPrimaryMutation();
            }
            // Inner close must NOT have cleared outer's h snapshot
            assertFalse(((List<?>) readStaticField(assistClass, "h")).isEmpty());
            outer.afterPrimaryMutation();
        }
        assertEquals(1, beforeCalls.get());
        assertEquals(1, afterCalls.get());
        assertNull(readStaticField(assistClass, "h"));
    }

    private static Object readStaticField(final Class<?> cls, final String name) throws Exception {
        final Field field = cls.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static void writeStaticField(final Class<?> cls, final String name, final Object value) throws Exception {
        final Field field = cls.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    /**
     * Child-first test {@link ClassLoader} that dynamically defines fake Cubism loop assist
     * singletons matching the exact JVM internal names, static fields, and method signatures
     * declared in {@code animation-loop-edit-assist.json}.
     */
    private static final class TrackingAssistClassLoader extends ClassLoader {
        final List<String> loadedAssistClasses = new ArrayList<>();

        TrackingAssistClassLoader() {
            super(TimelineLoopEditAssistHookTest.class.getClassLoader());
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            if ("com.live2d.cubism.view.palette.timeline.b.a".equals(name)) {
                loadedAssistClasses.add(name);
                final byte[] bytes = generateAssistClass("com/live2d/cubism/view/palette/timeline/b/a", false);
                return defineClass(name, bytes, 0, bytes.length);
            }
            if ("com.live2d.cubism.view.palette.timeline.loopAnimation.a".equals(name)) {
                loadedAssistClasses.add(name);
                final byte[] bytes =
                        generateAssistClass("com/live2d/cubism/view/palette/timeline/loopAnimation/a", true);
                return defineClass(name, bytes, 0, bytes.length);
            }
            return super.findClass(name);
        }

        private static byte[] generateAssistClass(final String internalName, final boolean hasBeforeAndAfter) {
            final String selfDesc = "L" + internalName + ";";
            final String sceneDesc = "L" + FAKE_SCENE_SOURCE_INTERNAL + ";";
            final String methodDesc = "(" + sceneDesc + ")V";
            final String testOwner =
                    TimelineLoopEditAssistHookTest.class.getName().replace('.', '/');
            final String cbInternal = NativeCallback.class.getName().replace('.', '/');
            final String cbDesc = "L" + cbInternal + ";";

            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);

            // Singleton field 'a' and static state fields b, c, d, e, f (+ h, i, j for 5.2.03+)
            cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "a", selfDesc, null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "b", "Ljava/lang/Integer;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "c", "Ljava/lang/Boolean;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "d", "Ljava/lang/Object;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "e", "Ljava/lang/Integer;", null, null)
                    .visitEnd();
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "f", "Ljava/lang/Integer;", null, null)
                    .visitEnd();
            if (hasBeforeAndAfter) {
                cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "h", "Ljava/util/List;", null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "i", "Ljava/util/List;", null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "j", "Ljava/lang/Object;", null, null)
                        .visitEnd();
            }

            // Private constructor
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            // Static initializer setting a = new <self>()
            final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(Opcodes.NEW, internalName);
            clinit.visitInsn(Opcodes.DUP);
            clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, internalName, "<init>", "()V", false);
            clinit.visitFieldInsn(Opcodes.PUTSTATIC, internalName, "a", selfDesc);
            clinit.visitInsn(Opcodes.RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();

            if (hasBeforeAndAfter) {
                emitDelegator(cw, "a", methodDesc, testOwner, cbInternal, cbDesc, "onBefore");
                emitDelegator(cw, "b", methodDesc, testOwner, cbInternal, cbDesc, "onAfter");
            } else {
                emitDelegator(cw, "a", methodDesc, testOwner, cbInternal, cbDesc, "onAfter");
            }

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static void emitDelegator(
                final ClassWriter cw,
                final String methodName,
                final String methodDesc,
                final String testOwner,
                final String cbInternal,
                final String cbDesc,
                final String callbackMethod) {
            final MethodVisitor mv =
                    cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, methodName, methodDesc, null, null);
            mv.visitCode();
            mv.visitFieldInsn(Opcodes.GETSTATIC, testOwner, "activeCallback", cbDesc);
            mv.visitVarInsn(Opcodes.ASTORE, 2);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            final org.objectweb.asm.Label done = new org.objectweb.asm.Label();
            mv.visitJumpInsn(Opcodes.IFNULL, done);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, cbInternal, callbackMethod, methodDesc, true);
            mv.visitLabel(done);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
    }
}
