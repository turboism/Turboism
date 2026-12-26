package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeMeshMirrorReflectionOpsTest {
    @TempDir
    Path root;

    /**
     * The host hands the eraser a list of lists, but a plain list arrives on the point routes.
     * Both must flatten to the same dispatch argument, and nulls must never reach the host.
     */
    @Test
    void flattensNestedAndPlainSourceLists() {
        final List<Object> first = List.of("a", "b");
        final List<Object> second = List.of("c");

        assertEquals(List.of("a", "b", "c"), NativeMeshMirrorReflectionOps.flatten(List.of(first, second)));
        assertEquals(List.of("a", "b"), NativeMeshMirrorReflectionOps.flatten(first));
        assertEquals(List.of("a"), NativeMeshMirrorReflectionOps.flatten(java.util.Arrays.asList("a", null)));
        assertTrue(NativeMeshMirrorReflectionOps.flatten("not a collection").isEmpty());
        assertTrue(NativeMeshMirrorReflectionOps.flatten(null).isEmpty());
    }

    /** Host handles have no useful equals(), so membership is answered by reference alone. */
    @Test
    void answersMembershipByIdentity() {
        final List<Object> collected = new ArrayList<>();
        final Object first = new String("equal");
        final Object second = new String("equal");
        collected.add(first);

        assertTrue(NativeMeshMirrorReflectionOps.containsSame(collected, first));
        assertFalse(NativeMeshMirrorReflectionOps.containsSame(collected, second));
        assertTrue(NativeMeshMirrorReflectionOps.containsIdentity(List.of(first), first));
        assertFalse(NativeMeshMirrorReflectionOps.containsIdentity(List.of(first), second));
    }

    @Test
    void buildsAnIdentityKeyedSet() {
        final Object first = new String("equal");
        final Object second = new String("equal");

        final Set<Object> set = NativeMeshMirrorReflectionOps.identitySet(List.of(first, second, first));

        assertEquals(2, set.size());
        assertTrue(set.contains(first));
        assertTrue(set.contains(second));
    }

    @Test
    void readsNumbersAndRejectsEverythingElse() {
        assertEquals(3, NativeMeshMirrorReflectionOps.number(3).intValue());
        assertEquals(2.5f, NativeMeshMirrorReflectionOps.number(2.5f).floatValue(), 0.0001f);
        assertThrows(IllegalArgumentException.class, () -> NativeMeshMirrorReflectionOps.number("3"));
    }

    @Test
    void cachesVectorOpsAndFailsClosedWhenMissingConstructor() throws Exception {
        final Object created = NativeMeshMirrorReflectionOps.newVector(FloatVec.class, 3.5f, -4.25f);
        assertEquals(3.5f, NativeMeshMirrorReflectionOps.vectorX(created), 0.0001f);
        assertEquals(-4.25f, NativeMeshMirrorReflectionOps.vectorY(created), 0.0001f);

        final IntVec intVec = new IntVec(11, -7);
        assertEquals(11.0f, NativeMeshMirrorReflectionOps.vectorX(intVec), 0.0001f);
        assertEquals(-7.0f, NativeMeshMirrorReflectionOps.vectorY(intVec), 0.0001f);

        assertThrows(
                NoSuchMethodException.class, () -> NativeMeshMirrorReflectionOps.newVector(IntVec.class, 1.0f, 2.0f));
        assertThrows(NoSuchMethodException.class, () -> NativeMeshMirrorReflectionOps.vectorX(null));
    }

    @Test
    void cachesLegacyDrawAndCanvasSizeOpsAndFailsClosedOnMissingMembers() throws Exception {
        final LegacyDrawer drawer = new LegacyDrawer();
        NativeMeshMirrorReflectionOps.invokeLegacyAxisDraw(drawer, "s", "e", "c", 1.5f, 2.5f, 9, null);
        assertEquals("s", drawer.start);
        assertEquals("e", drawer.end);
        assertEquals(9, drawer.flags);

        assertTrue(NativeMeshMirrorReflectionOps.drawerSortOrder(drawer, "layer"));
        assertTrue(NativeMeshMirrorReflectionOps.drawerSortOrder(drawer, 51));
        assertEquals(51, drawer.lastOrder);
        assertTrue(NativeMeshMirrorReflectionOps.drawAxesLine(drawer, "s2", "e2", "c2", 2.0f, 0.0f));
        assertEquals("s2", drawer.start);

        assertThrows(
                NoSuchMethodException.class,
                () -> NativeMeshMirrorReflectionOps.invokeLegacyAxisDraw(new Object(), "s", "e", "c", 1, 2, 3, null));
        assertThrows(
                NoSuchMethodException.class,
                () -> NativeMeshMirrorReflectionOps.drawAxesLine(new Object(), "s", "e", "c", 1, 0));

        assertEquals(800.0f, NativeMeshMirrorReflectionOps.canvasWidth(new FallbackCanvas()), 0.0001f);
        assertEquals(600.0f, NativeMeshMirrorReflectionOps.canvasHeight(new FallbackCanvas()), 0.0001f);
        assertThrows(NoSuchMethodException.class, () -> NativeMeshMirrorReflectionOps.canvasWidth(new Object()));
    }

    @Test
    void isolatesPerClassLoaderHostValueCaches() throws Exception {
        final Path src = root.resolve("com/live2d/type/CPoint.java");
        Files.createDirectories(src.getParent());
        Files.writeString(src, """
                package com.live2d.type;
                public record CPoint(int x, int y) {
                    public int getX() { return x; }
                    public int getY() { return y; }
                }
                """);
        final Path classes = Files.createDirectories(root.resolve("classes"));
        assertEquals(
                0,
                ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(), src.toString()));
        final URL url = classes.toUri().toURL();
        try (URLClassLoader loaderA = new URLClassLoader(new URL[] {url}, ClassLoader.getPlatformClassLoader());
                URLClassLoader loaderB = new URLClassLoader(new URL[] {url}, ClassLoader.getPlatformClassLoader())) {
            final Object pointA = NativeMeshMirrorReflectionOps.point(loaderA, 10, 20);
            final Object pointB = NativeMeshMirrorReflectionOps.point(loaderB, 30, 40);
            assertEquals(loaderA, pointA.getClass().getClassLoader());
            assertEquals(loaderB, pointB.getClass().getClassLoader());
            assertEquals(10.0f, NativeMeshMirrorReflectionOps.vectorX(pointA), 0.0001f);
            assertEquals(40.0f, NativeMeshMirrorReflectionOps.vectorY(pointB), 0.0001f);
        }
    }

    public static final class FloatVec {
        private final float x;
        private final float y;

        public FloatVec(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static final class IntVec {
        private final int x;
        private final int y;

        IntVec(final int x, final int y) {
            this.x = x;
            this.y = y;
        }

        public int getX() {
            return x;
        }

        public int getY() {
            return y;
        }
    }

    public static final class LegacyDrawer {
        Object start;
        Object end;
        int flags;
        int lastOrder;

        public void a(final Object ignored) {}

        public void a(final int order) {
            lastOrder = order;
        }

        public void a(final Object s, final Object e, final Object c, final float w, final float d) {
            start = s;
            end = e;
        }

        public static void a(
                final LegacyDrawer drawer,
                final Object s,
                final Object e,
                final Object c,
                final float first,
                final float second,
                final int flags,
                final Object defaults) {
            drawer.start = s;
            drawer.end = e;
            drawer.flags = flags;
        }
    }

    public static final class FallbackCanvas {
        public float getWidth() {
            return 800.0f;
        }

        public float getHeight() {
            return 600.0f;
        }
    }
}
