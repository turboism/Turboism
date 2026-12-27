package dev.turboism.adapter.cubism.optimization.geometry;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class WarpPositionProjectionBridgeTest {
    @TempDir
    Path tempDir;

    public static class Vector {
        final float x, y;
        static volatile CountDownLatch entered, release;

        public Vector(float x, float y) {
            this.x = x;
            this.y = y;
            if (entered != null) {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("release absent");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
            }
        }
    }

    private URLClassLoader compileFormFixture() throws Exception {
        final Map<String, String> sources = Map.of(
                "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerSource.java",
                """
                package com.live2d.cubism.doc.model.deformer.warp;
                public class CWarpDeformerSource {}
                """,
                "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerForm.java",
                """
                package com.live2d.cubism.doc.model.deformer.warp;
                public class CWarpDeformerForm {
                    public float[] positions;
                    public CWarpDeformerSource source = new CWarpDeformerSource();
                    public int sourceCalls;
                    public CWarpDeformerForm(float[] positions) { this.positions = positions; }
                    public float[] getPositions() { return positions; }
                    public CWarpDeformerSource getSource() { sourceCalls++; return source; }
                }
                """,
                "com/live2d/cubism/doc/model/deformer/warp/ForeignForm.java",
                """
                package com.live2d.cubism.doc.model.deformer.warp;
                public class ForeignForm extends CWarpDeformerForm {
                    public ForeignForm(float[] positions) { super(positions); }
                    @Override
                    public float[] getPositions() { throw new AssertionError("foreign getter"); }
                }
                """);
        final var args = new java.util.ArrayList<String>();
        args.add("-d");
        args.add(tempDir.toString());
        for (final var entry : sources.entrySet()) {
            final Path path = tempDir.resolve(entry.getKey());
            Files.createDirectories(path.getParent());
            Files.writeString(path, entry.getValue());
            args.add(path.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
        return new URLClassLoader(
                new URL[] {tempDir.toUri().toURL()}, getClass().getClassLoader());
    }

    private static Function<Object, Object> callback() {
        @SuppressWarnings("unchecked")
        var function =
                (Function<Object, Object>) System.getProperties().get(WarpPositionProjectionBridge.CALLBACK_PROPERTY);
        return function;
    }

    @Test
    void projectsExactBitsIntoFreshOwnedVectorsAndPreservesInput() throws Exception {
        String old = System.getProperty(WarpPositionProjectionBridge.ENABLE_PROPERTY);
        try (URLClassLoader loader = compileFormFixture()) {
            Class<?> formClass = loader.loadClass("com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerForm");
            try (var bridge = new WarpPositionProjectionBridge(formClass, Vector.class)) {
                System.setProperty(WarpPositionProjectionBridge.ENABLE_PROPERTY, "true");
                bridge.install();
                float[] values = {
                    0f, -0f, Float.intBitsToFloat(0x7fc00003), Float.POSITIVE_INFINITY, Float.MIN_VALUE, -12.5f, 99f
                };
                Object form = formClass.getConstructor(float[].class).newInstance((Object) values.clone());
                var first = (List<?>) callback().apply(form);
                var second = (List<?>) callback().apply(form);
                assertNotSame(first, second);
                assertEquals(3, first.size());
                for (int i = 0; i < first.size(); i++) {
                    Vector v = (Vector) first.get(i);
                    assertNotSame(v, second.get(i));
                    assertEquals(Float.floatToRawIntBits(values[2 * i]), Float.floatToRawIntBits(v.x));
                    assertEquals(Float.floatToRawIntBits(values[2 * i + 1]), Float.floatToRawIntBits(v.y));
                }
                assertArrayEquals(
                        values, (float[]) formClass.getField("positions").get(form));
                assertEquals(6L, bridge.snapshot().get("points"));
                System.setProperty(WarpPositionProjectionBridge.ENABLE_PROPERTY, "false");
                assertNull(callback().apply(form));
            }
        } finally {
            restore(old);
        }
    }

    @Test
    void rejectsForeignInvalidOversizeAndClosedCallsWithoutRetainingInputs() throws Exception {
        String old = System.getProperty(WarpPositionProjectionBridge.ENABLE_PROPERTY);
        try (URLClassLoader loader = compileFormFixture()) {
            Class<?> formClass = loader.loadClass("com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerForm");
            Class<?> foreignClass = loader.loadClass("com.live2d.cubism.doc.model.deformer.warp.ForeignForm");
            try (var bridge = new WarpPositionProjectionBridge(formClass, Vector.class)) {
                System.setProperty(WarpPositionProjectionBridge.ENABLE_PROPERTY, "true");
                bridge.install();
                var function = callback();
                assertNull(function.apply(null));
                assertNull(function.apply(new Object()));
                assertNull(
                        function.apply(formClass.getConstructor(float[].class).newInstance((Object) null)));
                assertNull(function.apply(
                        formClass.getConstructor(float[].class).newInstance((Object) new float[262146])));
                assertNull(function.apply(
                        foreignClass.getConstructor(float[].class).newInstance((Object) new float[2])));
                Object invalid = formClass.getConstructor(float[].class).newInstance((Object) new float[2]);
                formClass.getField("source").set(invalid, null);
                assertNull(function.apply(invalid));
                Object empty = formClass.getConstructor(float[].class).newInstance((Object) new float[1]);
                formClass.getField("source").set(empty, null);
                assertEquals(List.of(), function.apply(empty));
                assertEquals(0, formClass.getField("sourceCalls").getInt(empty));
                bridge.close();
                assertNull(
                        function.apply(formClass.getConstructor(float[].class).newInstance((Object) new float[2])));
                assertFalse(System.getProperties().containsKey(WarpPositionProjectionBridge.CALLBACK_PROPERTY));
            }
        } finally {
            restore(old);
        }
    }

    @Test
    void closeDiscardsOutstandingProjection() throws Exception {
        String old = System.getProperty(WarpPositionProjectionBridge.ENABLE_PROPERTY);
        var executor = Executors.newSingleThreadExecutor();
        Vector.entered = new CountDownLatch(1);
        Vector.release = new CountDownLatch(1);
        try (URLClassLoader loader = compileFormFixture()) {
            Class<?> formClass = loader.loadClass("com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerForm");
            try (var bridge = new WarpPositionProjectionBridge(formClass, Vector.class)) {
                System.setProperty(WarpPositionProjectionBridge.ENABLE_PROPERTY, "true");
                bridge.install();
                var function = callback();
                Object form = formClass.getConstructor(float[].class).newInstance((Object) new float[] {1, 2});
                var result = executor.submit(() -> function.apply(form));
                assertTrue(Vector.entered.await(5, TimeUnit.SECONDS));
                bridge.close();
                Vector.release.countDown();
                assertNull(result.get(5, TimeUnit.SECONDS));
                assertEquals(0L, bridge.snapshot().get("projected"));
            }
        } finally {
            Vector.release.countDown();
            Vector.entered = null;
            Vector.release = null;
            executor.shutdownNow();
            restore(old);
        }
    }

    private static void restore(String old) {
        if (old == null) System.clearProperty(WarpPositionProjectionBridge.ENABLE_PROPERTY);
        else System.setProperty(WarpPositionProjectionBridge.ENABLE_PROPERTY, old);
    }
}
