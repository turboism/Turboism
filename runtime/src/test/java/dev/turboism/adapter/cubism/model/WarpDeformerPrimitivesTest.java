package dev.turboism.adapter.cubism.model;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class WarpDeformerPrimitivesTest {

    private record FakeBezierExt(Object source, int col, int row, int editLevel) {}

    @Test
    void defaultLevelTwoBezierDivisionsMatchCubismFormula() {
        assertEquals(1, WarpDeformerPrimitives.defaultLevelTwoBezierDivisions(0));
        assertEquals(1, WarpDeformerPrimitives.defaultLevelTwoBezierDivisions(1));
        assertEquals(2, WarpDeformerPrimitives.defaultLevelTwoBezierDivisions(2));
        assertEquals(2, WarpDeformerPrimitives.defaultLevelTwoBezierDivisions(5));
        assertEquals(3, WarpDeformerPrimitives.defaultLevelTwoBezierDivisions(6));
        assertEquals(3, WarpDeformerPrimitives.defaultLevelTwoBezierDivisions(10));
    }

    @Test
    void attachDefaultBezierExtensionsAttachesLevel2AndLevel3WithAppendSentinel() {
        final Object source = new Object();
        final List<FakeBezierExt> extensions = new ArrayList<>();
        final List<Integer> indices = new ArrayList<>();
        final WarpDeformerPrimitives.BezierExtensionBridge bridge = new WarpDeformerPrimitives.BezierExtensionBridge() {
            @Override
            public Object createBezierExtension(
                    final Object warpSource, final int col, final int row, final int editLevel) {
                return new FakeBezierExt(warpSource, col, row, editLevel);
            }

            @Override
            public void addExtension(final Object warpSource, final Object extension, final int index) {
                assertSame(source, warpSource);
                extensions.add((FakeBezierExt) extension);
                indices.add(index);
            }
        };

        WarpDeformerPrimitives.attachDefaultBezierExtensions(bridge, source, 6, 3);
        assertEquals(2, extensions.size());
        assertEquals(new FakeBezierExt(source, 3, 2, 2), extensions.get(0));
        assertEquals(new FakeBezierExt(source, 1, 1, 3), extensions.get(1));
        assertEquals(
                List.of(WarpDeformerPrimitives.APPEND_EXTENSION_INDEX, WarpDeformerPrimitives.APPEND_EXTENSION_INDEX),
                indices);
    }

    @Test
    void findBezierExtensionReturnsMatchingLevelOrEmpty() {
        final FakeBezierExt level3 = new FakeBezierExt(null, 1, 1, 3);
        final FakeBezierExt level2 = new FakeBezierExt(null, 2, 2, 2);
        final List<Object> extensions = List.of("other", level3, level2);

        assertSame(
                level2,
                WarpDeformerPrimitives.findBezierExtension(
                                extensions,
                                FakeBezierExt.class::isInstance,
                                ext -> ((FakeBezierExt) ext).editLevel(),
                                2)
                        .orElseThrow());
        assertSame(
                level3,
                WarpDeformerPrimitives.findBezierExtension(
                                extensions,
                                FakeBezierExt.class::isInstance,
                                ext -> ((FakeBezierExt) ext).editLevel(),
                                3)
                        .orElseThrow());
        assertTrue(WarpDeformerPrimitives.findBezierExtension(
                        extensions, FakeBezierExt.class::isInstance, ext -> ((FakeBezierExt) ext).editLevel(), 4)
                .isEmpty());
        assertTrue(WarpDeformerPrimitives.findBezierExtension(
                        null, FakeBezierExt.class::isInstance, ext -> ((FakeBezierExt) ext).editLevel(), 2)
                .isEmpty());
    }

    @Test
    void captureBezierExtensionUndoRegistersSimpleUndo() {
        final Object ext = new Object();
        final List<Object> registered = new ArrayList<>();
        final Object createdUndo = new Object();

        WarpDeformerPrimitives.captureBezierExtensionUndo(
                ext,
                "Edit Bezier",
                (label, target) -> {
                    assertEquals("Edit Bezier", label);
                    assertSame(ext, target);
                    return createdUndo;
                },
                registered::add);

        assertEquals(List.of(createdUndo), registered);
    }

    @Test
    void resolveAttachmentPartFollowsExplicitThenTargetThenRootPrecedence() {
        final String explicit = "part:explicit";
        final String targetPart = "part:target";
        final String rootPart = "part:root";

        assertSame(
                explicit,
                WarpDeformerPrimitives.resolveAttachmentPart(
                        explicit,
                        () -> targetPart,
                        () -> rootPart,
                        v -> v instanceof String s && s.startsWith("part:"),
                        () -> new IllegalStateException("missing")));

        assertSame(
                targetPart,
                WarpDeformerPrimitives.resolveAttachmentPart(
                        null,
                        () -> targetPart,
                        () -> rootPart,
                        v -> v instanceof String s && s.startsWith("part:"),
                        () -> new IllegalStateException("missing")));

        assertSame(
                rootPart,
                WarpDeformerPrimitives.resolveAttachmentPart(
                        null,
                        () -> "not-a-part",
                        () -> rootPart,
                        v -> v instanceof String s && s.startsWith("part:"),
                        () -> new IllegalStateException("missing")));

        assertSame(
                rootPart,
                WarpDeformerPrimitives.resolveAttachmentPart(
                        null,
                        null,
                        () -> rootPart,
                        v -> v instanceof String s && s.startsWith("part:"),
                        () -> new IllegalStateException("missing")));

        assertThrows(
                IllegalStateException.class,
                () -> WarpDeformerPrimitives.resolveAttachmentPart(
                        null,
                        null,
                        () -> null,
                        v -> v instanceof String s && s.startsWith("part:"),
                        () -> new IllegalStateException("missing root")));
    }

    @Test
    void computeBoundsUnionsFinitePointsIgnoresNonFiniteAndExpandsDegenerateAxes() {
        assertFalse(WarpDeformerPrimitives.computeBounds(List.of()).isPresent());
        assertFalse(WarpDeformerPrimitives.computeBounds(List.of(new float[] {Float.NaN, 1f}))
                .isPresent());

        final Optional<WarpDeformerPrimitives.Bounds2D> bounds = WarpDeformerPrimitives.computeBounds(List.of(
                new float[] {10f, 20f, 50f, 60f}, new float[] {-5f, 30f, Float.POSITIVE_INFINITY, 999f, 25f, 100f}));
        assertTrue(bounds.isPresent());
        assertEquals(-5f, bounds.get().minX(), 1.0e-5f);
        assertEquals(20f, bounds.get().minY(), 1.0e-5f);
        assertEquals(50f, bounds.get().maxX(), 1.0e-5f);
        assertEquals(100f, bounds.get().maxY(), 1.0e-5f);

        final Optional<WarpDeformerPrimitives.Bounds2D> degenerate =
                WarpDeformerPrimitives.computeBounds(List.of(new float[] {10f, 20f}));
        assertTrue(degenerate.isPresent());
        assertEquals(9.5f, degenerate.get().minX(), 1.0e-5f);
        assertEquals(19.5f, degenerate.get().minY(), 1.0e-5f);
        assertEquals(10.5f, degenerate.get().maxX(), 1.0e-5f);
        assertEquals(20.5f, degenerate.get().maxY(), 1.0e-5f);
    }

    @Test
    void buildInitialWarpPositionsUsesUnitGridWhenAbsentAndWrapsBoundsWhenPresent() {
        final float[] unit = WarpDeformerPrimitives.buildInitialWarpPositions(1, 1, Optional.empty());
        assertArrayEquals(new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f}, unit, 1.0e-5f);

        final WarpDeformerPrimitives.Bounds2D bounds = new WarpDeformerPrimitives.Bounds2D(10f, 20f, 50f, 60f);
        final float[] wrapped = WarpDeformerPrimitives.buildInitialWarpPositions(2, 1, Optional.of(bounds));
        assertNotNull(wrapped);
        assertArrayEquals(
                new float[] {
                    10f, 20f, 30f, 20f, 50f, 20f,
                    10f, 60f, 30f, 60f, 50f, 60f,
                },
                wrapped,
                1.0e-5f);
    }
}
