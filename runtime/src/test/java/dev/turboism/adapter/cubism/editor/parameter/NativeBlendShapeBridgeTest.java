package dev.turboism.adapter.cubism.editor.parameter;

import static dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.COMMITTED;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.warp.EditorArtMeshMorphFixture;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Verifies key lifecycle, draw-order, color, and extended-interpolation authoring in {@link NativeBlendShapeBridge}. */
class NativeBlendShapeBridgeTest {

    @ParameterizedTest
    @EnumSource(
            value = ParameterBindingTargetType.class,
            names = {"ART_MESH", "WARP_DEFORMER", "ROTATION_DEFORMER"})
    void moveDeleteAndUnbindPreserveUnrelatedParametersAndRestoreOnUndoRedo(final ParameterBindingTargetType type)
            throws Exception {
        edt(type, f -> {
            final var bridgeM = bridge(f, type, "m");
            final var bridgeN = bridge(f, type, "n");
            final int initialForms = f.source.forms.size();

            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeM.bind(List.of(0f, 0.5f, 1f))).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeN.bind(List.of(0f, 1f))).outcome());
            final var afterBind = bridgeM.snapshot();
            assertEquals(3, afterBind.keys().size());
            assertEquals(initialForms + 3, f.source.forms.size());

            // Move key 0.5 -> 0.6 on parameter m
            assertEquals(
                    COMMITTED, f.transaction(() -> bridgeM.moveKey(0.5f, 0.6f)).outcome());
            final var afterMove = bridgeM.snapshot();
            final var mValuesAfterMove = afterMove.keys().stream()
                    .filter(k -> k.parameterGuid().equals("m"))
                    .map(BlendShapeOperations.Key::value)
                    .sorted()
                    .toList();
            assertEquals(List.of(0.6f, 1f), mValuesAfterMove);
            assertEquals(
                    1,
                    afterMove.keys().stream()
                            .filter(k -> k.parameterGuid().equals("n"))
                            .count());

            // Moving to the same key is a no-op with no Undo entry
            final int positionAfterMove = f.position;
            bridgeM.moveKey(0.6f, 0.6f);
            assertEquals(positionAfterMove, f.position);

            // Undo & Redo moveKey
            f.undo();
            assertEquals(afterBind, bridgeM.snapshot());
            f.redo();
            assertEquals(afterMove, bridgeM.snapshot());

            // Delete key 0.6 on parameter m: removes orphaned form, keeps key 1.0 and parameter n
            assertEquals(COMMITTED, f.transaction(() -> bridgeM.deleteKey(0.6f)).outcome());
            final var afterDelete = bridgeM.snapshot();
            assertEquals(2, afterDelete.keys().size());
            assertEquals(initialForms + 2, f.source.forms.size());

            // Undo & Redo deleteKey
            f.undo();
            assertEquals(afterMove, bridgeM.snapshot());
            assertEquals(initialForms + 3, f.source.forms.size());
            f.redo();
            assertEquals(afterDelete, bridgeM.snapshot());
            assertEquals(initialForms + 2, f.source.forms.size());

            // Unbind parameter m: removes remaining key and orphaned form, preserves parameter n
            assertEquals(COMMITTED, f.transaction(bridgeM::unbind).outcome());
            final var afterUnbind = bridgeM.snapshot();
            assertEquals(1, afterUnbind.keys().size());
            assertEquals("n", afterUnbind.keys().get(0).parameterGuid());
            assertEquals(initialForms + 1, f.source.forms.size());

            // Unbinding an already-unbound parameter creates no Undo entry
            final int positionAfterUnbind = f.position;
            bridgeM.unbind();
            assertEquals(positionAfterUnbind, f.position);

            // Undo & Redo unbind
            f.undo();
            assertEquals(afterDelete, bridgeM.snapshot());
            assertEquals(initialForms + 2, f.source.forms.size());
            f.redo();
            assertEquals(afterUnbind, bridgeM.snapshot());
            assertEquals(initialForms + 1, f.source.forms.size());
        });
    }

    @Test
    void moveAndDeleteRejectDefaultKeyOutOfRangeCollisionsAndMissingKeys() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.ART_MESH, "m");
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.bind(List.of(0f, 0.5f, 1f))).outcome());

            // Immutable zero/default base key invariant
            assertThrows(IllegalArgumentException.class, () -> bridge.deleteKey(0f));
            assertThrows(IllegalArgumentException.class, () -> bridge.moveKey(0f, 0.6f));
            assertThrows(IllegalArgumentException.class, () -> bridge.moveKey(0.5f, 0f));

            // Out-of-range and non-finite
            assertThrows(IllegalArgumentException.class, () -> bridge.moveKey(0.5f, 1.5f));
            assertThrows(IllegalArgumentException.class, () -> bridge.moveKey(0.5f, Float.NaN));
            assertThrows(IllegalArgumentException.class, () -> bridge.deleteKey(-0.5f));

            // Snap-epsilon collision with existing key 1.0f (epsilon = 0.001f)
            assertThrows(IllegalArgumentException.class, () -> bridge.moveKey(0.5f, 0.9995f));

            // Missing key
            assertThrows(NoSuchElementException.class, () -> bridge.deleteKey(0.25f));
            assertThrows(NoSuchElementException.class, () -> bridge.moveKey(0.25f, 0.75f));
        });
    }

    @Test
    void drawOrderAndColorsUpdateOnlyTargetKeyformAndSkipUnchangedValues() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.ART_MESH, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());
            final var snap = bridge.snapshot();
            final String baseGuid = snap.base().formGuid();
            final String keyGuid = snap.keys().get(0).form().formGuid();

            assertEquals(500, bridge.formDrawOrders().get(baseGuid));
            assertEquals(500, bridge.formDrawOrders().get(keyGuid));
            assertEquals(new Color(1, 1, 1, 1), bridge.formMultiplyColors().get(keyGuid));
            assertEquals(new Color(0, 0, 0, 1), bridge.formScreenColors().get(keyGuid));

            // Out-of-range draw orders rejected without clamping
            assertThrows(IllegalArgumentException.class, () -> bridge.writeDrawOrder(1f, -1));
            assertThrows(IllegalArgumentException.class, () -> bridge.writeDrawOrder(1f, 1001));
            assertThrows(IllegalArgumentException.class, () -> bridge.writeDrawOrder(0f, 600));

            // Write draw order, multiply color, screen color
            final Color tint = new Color(0.8f, 0.5f, 0.25f, 1f);
            final Color glow = new Color(0.1f, 0.2f, 0.3f, 1f);
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeDrawOrder(1f, 750)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeMultiplyColor(1f, tint)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeScreenColor(1f, glow)).outcome());

            assertEquals(750, bridge.formDrawOrders().get(keyGuid));
            assertEquals(500, bridge.formDrawOrders().get(baseGuid));
            assertEquals(tint, bridge.formMultiplyColors().get(keyGuid));
            assertEquals(new Color(1, 1, 1, 1), bridge.formMultiplyColors().get(baseGuid));
            assertEquals(glow, bridge.formScreenColors().get(keyGuid));
            assertEquals(new Color(0, 0, 0, 1), bridge.formScreenColors().get(baseGuid));

            // Writing identical values creates no Undo entry
            final int posBeforeNoOp = f.position;
            bridge.writeDrawOrder(1f, 750);
            bridge.writeMultiplyColor(1f, tint);
            bridge.writeScreenColor(1f, glow);
            assertEquals(posBeforeNoOp, f.position);

            // Undo all three writes and verify exact restoration
            f.undo();
            assertEquals(new Color(0, 0, 0, 1), bridge.formScreenColors().get(keyGuid));
            f.undo();
            assertEquals(new Color(1, 1, 1, 1), bridge.formMultiplyColors().get(keyGuid));
            f.undo();
            assertEquals(500, bridge.formDrawOrders().get(keyGuid));

            // Redo all three writes
            f.redo();
            f.redo();
            f.redo();
            assertEquals(750, bridge.formDrawOrders().get(keyGuid));
            assertEquals(tint, bridge.formMultiplyColors().get(keyGuid));
            assertEquals(glow, bridge.formScreenColors().get(keyGuid));
        });
    }

    @ParameterizedTest
    @EnumSource(
            value = ParameterBindingTargetType.class,
            names = {"WARP_DEFORMER", "ROTATION_DEFORMER"})
    void deformersRejectDrawOrderAndSupportColors(final ParameterBindingTargetType type) throws Exception {
        edt(type, f -> {
            final var bridge = bridge(f, type, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());
            final String keyGuid = bridge.snapshot().keys().get(0).form().formGuid();

            assertTrue(bridge.formDrawOrders().isEmpty());
            assertThrows(UnsupportedOperationException.class, () -> bridge.writeDrawOrder(1f, 500));

            final Color tint = new Color(0.75f, 0.5f, 0.25f, 1f);
            final Color glow = new Color(0.2f, 0.3f, 0.4f, 1f);
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeMultiplyColor(1f, tint)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeScreenColor(1f, glow)).outcome());
            assertEquals(tint, bridge.formMultiplyColors().get(keyGuid));
            assertEquals(glow, bridge.formScreenColors().get(keyGuid));

            f.undo();
            assertEquals(new Color(0, 0, 0, 1), bridge.formScreenColors().get(keyGuid));
            f.undo();
            assertEquals(new Color(1, 1, 1, 1), bridge.formMultiplyColors().get(keyGuid));
        });
    }

    @ParameterizedTest
    @EnumSource(
            value = ParameterBindingTargetType.class,
            names = {"ART_MESH", "WARP_DEFORMER", "ROTATION_DEFORMER"})
    void extendedInterpolationTargetsAdmitWritesAndRebuildCacheOnApplyAndUndo(final ParameterBindingTargetType type)
            throws Exception {
        edt(type, f -> {
            final var ext = new EditorArtMeshMorphFixture.Extended();
            f.source.extensions.add(ext);
            f.source.extended = new Object();

            final var bridge = bridge(f, type, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());
            assertEquals(1, ext.undoRecorded);
            assertEquals(1, ext.setupCalls);
            assertEquals(1, ext.updateCalls);

            final var geom = type == ParameterBindingTargetType.ROTATION_DEFORMER
                    ? new BlendShapeOperations.Geometry(
                            List.of(), new RotationDeformerForm(15f, 1f, 2f, 1.5f, false, false))
                    : new BlendShapeOperations.Geometry(
                            bridge.snapshot().base().geometry().positions().stream()
                                    .map(p -> new Point2(p.x() + 5f, p.y() + 5f))
                                    .toList(),
                            null);
            assertEquals(COMMITTED, f.transaction(() -> bridge.write(1f, geom)).outcome());
            assertEquals(2, ext.undoRecorded);
            assertEquals(2, ext.setupCalls);
            assertEquals(2, ext.updateCalls);

            f.undo();
            assertEquals(1, ext.undoApplied);
            assertEquals(3, ext.setupCalls);
            assertEquals(3, ext.updateCalls);
        });
    }

    @Test
    void unsupportedExtendedMorphSetWithoutExtensionStillFailsClosed() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            f.source.extended = new Object();
            final var bridge = bridge(f, ParameterBindingTargetType.ART_MESH, "m");
            assertThrows(UnsupportedOperationException.class, () -> bridge.bind(List.of(0f, 1f)));
        });
    }

    @Test
    void metadataWritesDecodeZeroPositionsAndScanKeyformsAtMostOncePerWrite() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.ART_MESH, "m");
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.bind(List.of(0f, 0.5f, 1f))).outcome());
            final int formCount = f.source.forms.size();
            final String keyGuid = bridge.snapshot().keys().stream()
                    .filter(k -> k.value() == 1f)
                    .findFirst()
                    .orElseThrow()
                    .form()
                    .formGuid();

            // writeOpacity: 0 position reads, 0 parameter scans, at most 1 keyform scan (+1 target identity check)
            f.resetReadCounters();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeOpacity(1f, 0.4f)).outcome());
            assertEquals(0, f.positionsReads, "writeOpacity must not decode any vertex positions");
            assertEquals(0, f.parametersReads, "writeOpacity must not scan model parameters");
            assertEquals(
                    formCount + 1,
                    f.formGuidReads,
                    "writeOpacity must scan keyforms once plus one target identity check");
            assertEquals(0.4f, bridge.formOpacities().get(keyGuid));

            // writeDrawOrder
            f.resetReadCounters();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeDrawOrder(1f, 700)).outcome());
            assertEquals(0, f.positionsReads, "writeDrawOrder must not decode any vertex positions");
            assertEquals(0, f.parametersReads, "writeDrawOrder must not scan model parameters");
            assertEquals(
                    formCount + 1,
                    f.formGuidReads,
                    "writeDrawOrder must scan keyforms once plus one target identity check");
            assertEquals(700, bridge.formDrawOrders().get(keyGuid));

            // writeMultiplyColor
            final Color tint = new Color(0.8f, 0.5f, 0.25f, 1f);
            f.resetReadCounters();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeMultiplyColor(1f, tint)).outcome());
            assertEquals(0, f.positionsReads, "writeMultiplyColor must not decode any vertex positions");
            assertEquals(0, f.parametersReads, "writeMultiplyColor must not scan model parameters");
            assertEquals(
                    formCount + 1,
                    f.formGuidReads,
                    "writeMultiplyColor must scan keyforms once plus one target identity check");
            assertEquals(tint, bridge.formMultiplyColors().get(keyGuid));

            // writeScreenColor
            final Color glow = new Color(0.1f, 0.2f, 0.3f, 1f);
            f.resetReadCounters();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeScreenColor(1f, glow)).outcome());
            assertEquals(0, f.positionsReads, "writeScreenColor must not decode any vertex positions");
            assertEquals(0, f.parametersReads, "writeScreenColor must not scan model parameters");
            assertEquals(
                    formCount + 1,
                    f.formGuidReads,
                    "writeScreenColor must scan keyforms once plus one target identity check");
            assertEquals(glow, bridge.formScreenColors().get(keyGuid));

            // Rollback safety: failed opacity write restores previous value cleanly
            f.afterMutation = () -> {
                throw new IllegalStateException("injected failure");
            };
            try {
                assertEquals(
                        dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.ROLLED_BACK,
                        f.transaction(() -> bridge.writeOpacity(1f, 0.1f)).outcome());
            } finally {
                f.afterMutation = () -> {};
            }
            assertEquals(0.4f, bridge.formOpacities().get(keyGuid));
        });
    }

    @Test
    void geometryWriteReadsOnlyMutatedKeyformAndRestoresOnRollback() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.ART_MESH, "m");
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.bind(List.of(0f, 0.5f, 1f))).outcome());
            final var snap = bridge.snapshot();
            final String targetGuid = snap.keys().stream()
                    .filter(k -> k.value() == 1f)
                    .findFirst()
                    .orElseThrow()
                    .form()
                    .formGuid();
            final var originalPositions = snap.base().geometry().positions();
            final var updatedPositions = originalPositions.stream()
                    .map(p -> new Point2(p.x() + 10f, p.y() + 20f))
                    .toList();
            final var updatedGeom = new BlendShapeOperations.Geometry(updatedPositions, null);

            final int[] readsBeforeMutation = {0};
            f.resetReadCounters();
            f.afterMutation = () -> readsBeforeMutation[0] = f.positionsReads;
            try {
                assertEquals(
                        COMMITTED,
                        f.transaction(() -> bridge.write(1f, updatedGeom)).outcome());
            } finally {
                f.afterMutation = () -> {};
            }

            // At most 1 pre-check read before mutation and 1 geometry readback after mutation, both on target only
            assertEquals(1, readsBeforeMutation[0], "write() should read target geometry once before mutating");
            assertEquals(
                    1,
                    f.positionsReads - readsBeforeMutation[0],
                    "write() must invoke at most one geometry readback after mutating");
            assertEquals(0, f.parametersReads, "write() must not scan model parameters");
            for (EditorArtMeshMorphFixture.NativeForm form : f.source.forms) {
                if (form.guid.value().equals(targetGuid)) {
                    assertEquals(2, form.positionsReads, "mutated keyform should have 1 pre-check + 1 readback");
                } else {
                    assertEquals(0, form.positionsReads, "non-mutated keyform must not be decoded: " + form.guid);
                }
            }

            // Rollback safety: failed geometry write restores previous geometry
            final var badPositions = originalPositions.stream()
                    .map(p -> new Point2(p.x() + 99f, p.y() + 99f))
                    .toList();
            f.afterMutation = () -> {
                throw new IllegalStateException("injected geometry failure");
            };
            try {
                assertEquals(
                        dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.ROLLED_BACK,
                        f.transaction(() -> bridge.write(1f, new BlendShapeOperations.Geometry(badPositions, null)))
                                .outcome());
            } finally {
                f.afterMutation = () -> {};
            }
            final var afterRollback = bridge.snapshot().keys().stream()
                    .filter(k -> k.value() == 1f)
                    .findFirst()
                    .orElseThrow()
                    .form()
                    .geometry()
                    .positions();
            assertEquals(updatedPositions, afterRollback);
        });
    }

    @Test
    void readAndSetWeightLimitsEnumerateParameterListOncePerCall() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            f.enableWeightConstraints();
            for (int p = 0; p < 120; p++) {
                f.model.parameters.add(new EditorArtMeshMorphFixture.Definition("p" + p, false));
            }
            final var bridge = bridge(f, ParameterBindingTargetType.ART_MESH, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());

            final var limitsA = new java.util.ArrayList<BlendShapeOperations.WeightLimit>();
            final var limitsB = new java.util.ArrayList<BlendShapeOperations.WeightLimit>();
            for (int i = 0; i < 32; i++) {
                limitsA.add(new BlendShapeOperations.WeightLimit(new ParameterId("Paramp" + i), 0.5f, 0.5f));
                limitsB.add(new BlendShapeOperations.WeightLimit(new ParameterId("Paramp" + i), 0.5f, 0.25f));
            }

            // Initial setWeightLimits: 1 parameter-list enumeration, 0 vertex decodes
            f.resetReadCounters();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.setWeightLimits(limitsA)).outcome());
            assertEquals(1, f.parametersReads, "setWeightLimits must enumerate model parameters only once");
            assertEquals(0, f.positionsReads, "setWeightLimits must not decode any vertex positions");

            // Replacing existing weight limits: still 1 parameter-list enumeration, 0 vertex decodes
            f.resetReadCounters();
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.setWeightLimits(limitsB)).outcome());
            assertEquals(1, f.parametersReads, "replacing weight limits must enumerate model parameters only once");
            assertEquals(0, f.positionsReads, "replacing weight limits must not decode any vertex positions");

            // snapshot() / read() with 32 weight limits: 1 parameter-list enumeration
            f.resetReadCounters();
            final var snap = bridge.snapshot();
            assertEquals(limitsB, snap.weightLimits());
            assertEquals(1, f.parametersReads, "read() must enumerate model parameters only once");

            // Undo & Redo preserve weight limits
            f.undo();
            assertEquals(limitsA, bridge.snapshot().weightLimits());
            f.redo();
            assertEquals(limitsB, bridge.snapshot().weightLimits());
        });
    }

    @Test
    void largeFixtureBenchmark() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            f.enableWeightConstraints();
            f.source.grid.bindings.clear();
            f.source.grid.rows.clear();
            f.source.forms.clear();
            final int vertices = 8192;
            final float[] basePositions = new float[vertices * 2];
            for (int i = 0; i < vertices; i++) {
                basePositions[i * 2] = i * 0.5f;
                basePositions[i * 2 + 1] = i * 0.25f;
            }
            f.source.positions = basePositions;
            f.source.forms.add(new EditorArtMeshMorphFixture.NativeForm(f.source, "base", basePositions));
            for (int p = 0; p < 120; p++) {
                f.model.parameters.add(new EditorArtMeshMorphFixture.Definition("p" + p, false));
            }

            final var bridge = bridge(f, ParameterBindingTargetType.ART_MESH, "m");
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.bind(List.of(0f, 0.25f, 0.5f, 1f)))
                            .outcome());

            final var limitsA = new java.util.ArrayList<BlendShapeOperations.WeightLimit>();
            final var limitsB = new java.util.ArrayList<BlendShapeOperations.WeightLimit>();
            for (int i = 0; i < 32; i++) {
                limitsA.add(new BlendShapeOperations.WeightLimit(new ParameterId("Paramp" + i), 0.5f, 0.5f));
                limitsB.add(new BlendShapeOperations.WeightLimit(new ParameterId("Paramp" + i), 0.5f, 0.75f));
            }
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.setWeightLimits(limitsA)).outcome());

            final var ptsA = new java.util.ArrayList<Point2>(vertices);
            final var ptsB = new java.util.ArrayList<Point2>(vertices);
            for (int i = 0; i < vertices; i++) {
                ptsA.add(new Point2(i * 0.5f + 1f, i * 0.25f + 1f));
                ptsB.add(new Point2(i * 0.5f + 2f, i * 0.25f + 2f));
            }
            final var geomA = new BlendShapeOperations.Geometry(ptsA, null);
            final var geomB = new BlendShapeOperations.Geometry(ptsB, null);
            final var colorA = new Color(0.8f, 0.5f, 0.25f, 1f);
            final var colorB = new Color(0.4f, 0.6f, 0.75f, 1f);

            // Warmup (even iteration count so measured loop starts with mutating values)
            for (int i = 0; i < 16; i++) {
                final boolean even = (i & 1) == 0;
                f.transaction(() -> bridge.writeOpacity(1f, even ? 0.4f : 0.6f));
                f.transaction(() -> bridge.writeDrawOrder(1f, even ? 400 : 600));
                f.transaction(() -> bridge.writeMultiplyColor(1f, even ? colorA : colorB));
                f.transaction(() -> bridge.writeScreenColor(1f, even ? colorA : colorB));
                f.transaction(() -> bridge.write(1f, even ? geomA : geomB));
                f.transaction(() -> bridge.setWeightLimits(even ? limitsB : limitsA));
                bridge.snapshot();
            }

            final int iterations = 20;
            f.resetReadCounters();
            final long t0 = System.nanoTime();
            for (int i = 0; i < iterations; i++) {
                final float opacity = (i & 1) == 0 ? 0.4f : 0.6f;
                assertEquals(
                        COMMITTED,
                        f.transaction(() -> bridge.writeOpacity(1f, opacity)).outcome());
            }
            final long opacityNs = System.nanoTime() - t0;
            final int opacityPosReads = f.positionsReads;
            final int opacityGuidReads = f.formGuidReads;
            final int opacityParamReads = f.parametersReads;

            f.resetReadCounters();
            final long t1 = System.nanoTime();
            for (int i = 0; i < iterations; i++) {
                final var geom = (i & 1) == 0 ? geomA : geomB;
                assertEquals(
                        COMMITTED, f.transaction(() -> bridge.write(1f, geom)).outcome());
            }
            final long writeNs = System.nanoTime() - t1;
            final int writePosReads = f.positionsReads;

            f.resetReadCounters();
            final long t2 = System.nanoTime();
            for (int i = 0; i < iterations; i++) {
                final var limits = (i & 1) == 0 ? limitsB : limitsA;
                assertEquals(
                        COMMITTED,
                        f.transaction(() -> bridge.setWeightLimits(limits)).outcome());
            }
            final long limitsNs = System.nanoTime() - t2;
            final int limitsParamReads = f.parametersReads;
            final int limitsPosReads = f.positionsReads;

            f.resetReadCounters();
            final long t3 = System.nanoTime();
            for (int i = 0; i < iterations; i++) {
                bridge.snapshot();
            }
            final long snapshotNs = System.nanoTime() - t3;
            final int snapshotParamReads = f.parametersReads;

            // Baseline reference: 4 full snapshots per write (previous bridge behavior)
            final long fourSnapshotNs = snapshotNs * 4L;
            System.out.printf(
                    "BENCHMARK (%d iters, 4x%d verts, %d params, 32 limits):%n"
                            + "  writeOpacity:    %.2f ms/op (posReads=%d, guidReads=%d, paramReads=%d)%n"
                            + "  write(geometry): %.2f ms/op (posReads=%d)%n"
                            + "  setWeightLimits: %.2f ms/op (paramReads=%d, posReads=%d)%n"
                            + "  snapshot():      %.2f ms/op (paramReads=%d, 4x-snapshot=%.2f ms)%n",
                    iterations,
                    vertices,
                    f.model.parameters.size(),
                    opacityNs / (iterations * 1_000_000.0),
                    opacityPosReads,
                    opacityGuidReads,
                    opacityParamReads,
                    writeNs / (iterations * 1_000_000.0),
                    writePosReads,
                    limitsNs / (iterations * 1_000_000.0),
                    limitsParamReads,
                    limitsPosReads,
                    snapshotNs / (iterations * 1_000_000.0),
                    snapshotParamReads,
                    fourSnapshotNs / (iterations * 1_000_000.0));

            // Structural read counters verify O(1) targeted writes without wall-clock runner contention flakes.
            assertEquals(0, opacityPosReads);
            assertEquals(0, opacityParamReads);
            assertEquals(iterations * (f.source.forms.size() + 1), opacityGuidReads);
            assertEquals(iterations * 2, writePosReads);
            assertEquals(iterations, limitsParamReads);
            assertEquals(0, limitsPosReads);
            assertEquals(iterations, snapshotParamReads);
        });
    }

    @Test
    void artPathDispatchesDrawOrderAndColorsToDrawableFormNotDeformerForm() throws Exception {
        edt(ParameterBindingTargetType.ART_PATH, f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.ART_PATH, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());
            final String keyGuid = bridge.snapshot().keys().get(0).form().formGuid();

            assertEquals(500, bridge.formDrawOrders().get(keyGuid));
            final Color tint = new Color(0.6f, 0.4f, 0.2f, 1f);
            final Color glow = new Color(0.15f, 0.25f, 0.35f, 1f);
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeDrawOrder(1f, 650)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeMultiplyColor(1f, tint)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeScreenColor(1f, glow)).outcome());

            assertEquals(650, bridge.formDrawOrders().get(keyGuid));
            assertEquals(tint, bridge.formMultiplyColors().get(keyGuid));
            assertEquals(glow, bridge.formScreenColors().get(keyGuid));

            f.undo();
            f.undo();
            f.undo();
            assertEquals(500, bridge.formDrawOrders().get(keyGuid));
            assertEquals(new Color(1, 1, 1, 1), bridge.formMultiplyColors().get(keyGuid));
            assertEquals(new Color(0, 0, 0, 1), bridge.formScreenColors().get(keyGuid));
        });
    }

    @Test
    void glueSupportsIntensityAndRejectsGeometryOpacityDrawOrderAndColors() throws Exception {
        edt(ParameterBindingTargetType.GLUE, f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.GLUE, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());
            final var snap = bridge.snapshot();
            assertTrue(snap.base().geometry().isAttributeOnly());
            final String keyGuid = snap.keys().get(0).form().formGuid();

            assertTrue(bridge.formOpacities().isEmpty());
            assertTrue(bridge.formDrawOrders().isEmpty());
            assertTrue(bridge.formMultiplyColors().isEmpty());
            assertTrue(bridge.formScreenColors().isEmpty());
            assertEquals(0.5f, bridge.formGlueIntensities().get(keyGuid));

            assertThrows(
                    UnsupportedOperationException.class,
                    () -> bridge.write(1f, BlendShapeOperations.Geometry.attributeOnly()));
            assertThrows(UnsupportedOperationException.class, () -> bridge.writeOpacity(1f, 0.5f));
            assertThrows(UnsupportedOperationException.class, () -> bridge.writeDrawOrder(1f, 500));
            assertThrows(
                    UnsupportedOperationException.class, () -> bridge.writeMultiplyColor(1f, new Color(1, 1, 1, 1)));
            assertThrows(UnsupportedOperationException.class, () -> bridge.writeScreenColor(1f, new Color(0, 0, 0, 1)));
            assertThrows(IllegalArgumentException.class, () -> bridge.writeGlueIntensity(1f, -0.1f));
            assertThrows(IllegalArgumentException.class, () -> bridge.writeGlueIntensity(1f, 1.1f));

            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeGlueIntensity(1f, 0.85f)).outcome());
            assertEquals(0.85f, bridge.formGlueIntensities().get(keyGuid));

            f.undo();
            assertEquals(0.5f, bridge.formGlueIntensities().get(keyGuid));
            f.redo();
            assertEquals(0.85f, bridge.formGlueIntensities().get(keyGuid));
        });
    }

    @Test
    void partSupportsDrawOrderOn50Through52AndRejectsExtendedAttributes() throws Exception {
        edtCustom(f -> f.part(false), f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.PART, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());
            final var snap = bridge.snapshot();
            assertTrue(snap.base().geometry().isAttributeOnly());
            final String keyGuid = snap.keys().get(0).form().formGuid();

            assertEquals(500, bridge.formDrawOrders().get(keyGuid));
            assertTrue(bridge.formOpacities().isEmpty());
            assertTrue(bridge.formMultiplyColors().isEmpty());
            assertTrue(bridge.formScreenColors().isEmpty());

            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeDrawOrder(1f, 720)).outcome());
            assertEquals(720, bridge.formDrawOrders().get(keyGuid));
            f.undo();
            assertEquals(500, bridge.formDrawOrders().get(keyGuid));

            assertThrows(UnsupportedOperationException.class, () -> bridge.writeOpacity(1f, 0.5f));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> bridge.writeMultiplyColor(1f, new Color(0.5f, 0.5f, 0.5f, 1f)));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> bridge.writeScreenColor(1f, new Color(0.1f, 0.1f, 0.1f, 1f)));
        });
    }

    @Test
    void partSupportsDrawOrderOpacityAndColorsOn53Plus() throws Exception {
        edtCustom(f -> f.part(true), f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.PART, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());
            final String keyGuid = bridge.snapshot().keys().get(0).form().formGuid();

            final Color tint = new Color(0.7f, 0.6f, 0.5f, 1f);
            final Color glow = new Color(0.1f, 0.2f, 0.3f, 1f);
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeDrawOrder(1f, 600)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeOpacity(1f, 0.4f)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeMultiplyColor(1f, tint)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeScreenColor(1f, glow)).outcome());

            assertEquals(600, bridge.formDrawOrders().get(keyGuid));
            assertEquals(0.4f, bridge.formOpacities().get(keyGuid));
            assertEquals(tint, bridge.formMultiplyColors().get(keyGuid));
            assertEquals(glow, bridge.formScreenColors().get(keyGuid));

            f.undo();
            f.undo();
            f.undo();
            assertEquals(1f, bridge.formOpacities().get(keyGuid));
            assertEquals(new Color(1, 1, 1, 1), bridge.formMultiplyColors().get(keyGuid));
        });
    }

    @Test
    void aliasSupportsAttributesOn53PlusAndFailsClosedOn50Through52() throws Exception {
        edtCustom(f -> f.alias(false), f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.ALIAS, "m");
            assertThrows(UnsupportedOperationException.class, bridge::snapshot);
            assertThrows(UnsupportedOperationException.class, () -> bridge.bind(List.of(0f, 1f)));
            assertThrows(UnsupportedOperationException.class, () -> bridge.writeOpacity(1f, 0.5f));
            assertThrows(UnsupportedOperationException.class, () -> bridge.writeDrawOrder(1f, 500));
        });

        edtCustom(f -> f.alias(true), f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.ALIAS, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());
            final var snap = bridge.snapshot();
            assertTrue(snap.base().geometry().isAttributeOnly());
            final String keyGuid = snap.keys().get(0).form().formGuid();

            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeOpacity(1f, 0.75f)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeDrawOrder(1f, 880)).outcome());
            assertEquals(0.75f, bridge.formOpacities().get(keyGuid));
            assertEquals(880, bridge.formDrawOrders().get(keyGuid));

            f.undo();
            assertEquals(500, bridge.formDrawOrders().get(keyGuid));
        });
    }

    @Test
    void editBaseParametersReadCaptureWriteClearAndUndoRedo() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            final var bridge = bridge(f, ParameterBindingTargetType.ART_MESH, "m");
            assertEquals(
                    COMMITTED, f.transaction(() -> bridge.bind(List.of(0f, 1f))).outcome());

            // Initially empty
            assertTrue(bridge.editBaseParameters(1f).isEmpty());

            // Set ordinary parameter values and capture
            final var paramX = f.model.parameters.stream()
                    .filter(p -> !p.morph)
                    .findFirst()
                    .orElseThrow();
            final ParameterId paramXId = new ParameterId(paramX.id().value());
            paramX.value = 0.5f;

            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.captureEditBaseParameters(1f)).outcome());
            assertNotNull(f.lastChangeEditBaseUndo);
            assertEquals(0.5f, bridge.editBaseParameters(1f).get(paramXId));

            // Undo/Redo capture
            f.undo();
            assertTrue(bridge.editBaseParameters(1f).isEmpty());
            f.redo();
            assertEquals(0.5f, bridge.editBaseParameters(1f).get(paramXId));

            // Explicit write via setup_exe
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.writeEditBaseParameters(1f, Map.of(paramXId, -0.25f)))
                            .outcome());
            assertEquals(Map.of(paramXId, -0.25f), bridge.editBaseParameters(1f));

            // Validation rejects non-finite, out-of-range, and unknown parameters
            assertThrows(
                    IllegalArgumentException.class,
                    () -> bridge.writeEditBaseParameters(1f, Map.of(paramXId, Float.NaN)));
            assertThrows(
                    IllegalArgumentException.class, () -> bridge.writeEditBaseParameters(1f, Map.of(paramXId, 999f)));
            assertThrows(
                    NoSuchElementException.class,
                    () -> bridge.writeEditBaseParameters(1f, Map.of(new ParameterId("ParamMissing"), 0f)));

            // Undo/Redo write
            f.undo();
            assertEquals(0.5f, bridge.editBaseParameters(1f).get(paramXId));
            f.redo();
            assertEquals(Map.of(paramXId, -0.25f), bridge.editBaseParameters(1f));

            // Clear and Undo/Redo clear
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.clearEditBaseParameters(1f)).outcome());
            assertTrue(bridge.editBaseParameters(1f).isEmpty());
            f.undo();
            assertEquals(Map.of(paramXId, -0.25f), bridge.editBaseParameters(1f));
            f.redo();
            assertTrue(bridge.editBaseParameters(1f).isEmpty());
        });
    }

    @Test
    void metadataAndWeightLimitsDecodeZeroVerticesAndSucceedOnDenseMeshAboveMaxPoints() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            f.enableWeightConstraints();
            f.source.grid.bindings.clear();
            f.source.grid.rows.clear();
            f.source.forms.clear();
            final int vertices = 40_000; // exceeds MAX_POINTS = 32768
            final float[] densePositions = new float[vertices * 2];
            for (int i = 0; i < vertices; i++) {
                densePositions[i * 2] = i * 0.25f;
                densePositions[i * 2 + 1] = i * 0.125f;
            }
            f.source.positions = densePositions;
            f.source.forms.add(new EditorArtMeshMorphFixture.NativeForm(f.source, "base-dense", densePositions));
            for (int p = 0; p < 16; p++) {
                f.model.parameters.add(new EditorArtMeshMorphFixture.Definition("p" + p, false));
            }

            final var bridge = bridge(f, ParameterBindingTargetType.ART_MESH, "m");
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.bind(List.of(0f, 0.5f, 1f))).outcome());
            final var limits = List.of(
                    new BlendShapeOperations.WeightLimit(new ParameterId("Paramp0"), 0.5f, 0.75f),
                    new BlendShapeOperations.WeightLimit(new ParameterId("Paramp1"), 0.25f, 0.5f));
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridge.setWeightLimits(limits)).outcome());

            // snapshot() fails closed on dense meshes > MAX_POINTS (32768)
            assertThrows(UnsupportedOperationException.class, bridge::snapshot);

            // metadata() succeeds with 0 vertex decodes and returns exact structure
            f.resetReadCounters();
            final var meta = bridge.metadata();
            assertEquals(0, f.positionsReads, "metadata() must decode 0 vertex positions");
            assertEquals("base-dense", meta.baseFormGuid());
            assertEquals(2, meta.keys().size());
            assertEquals(
                    List.of(0.5f, 1f),
                    meta.keys().stream()
                            .map(BlendShapeOperations.KeyMetadata::value)
                            .sorted()
                            .toList());
            assertEquals(limits, meta.weightLimits());

            // weightLimits() succeeds with 0 vertex decodes and 0 keyform scans
            f.resetReadCounters();
            assertEquals(limits, bridge.weightLimits());
            assertEquals(0, f.positionsReads, "weightLimits() must decode 0 vertex positions");
            assertEquals(0, f.formGuidReads, "weightLimits() must not scan keyforms");
        });
    }

    @Test
    void readScopeSharesParameterIndexAcrossCallsAndInvalidatesOnWrite() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            f.enableWeightConstraints();
            for (int p = 0; p < 100; p++) {
                f.model.parameters.add(new EditorArtMeshMorphFixture.Definition("p" + p, false));
            }
            final var readCore = new dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore(
                    f.resolver, (id, model) -> {}, null);
            final java.util.function.Supplier<
                            dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.ReadSnapshotState>
                    readSnapshot = () -> readCore.activeReadSnapshot("model", f.model, f.model);
            final var bridgeM = bridge(f, ParameterBindingTargetType.ART_MESH, "m", readSnapshot);
            final var bridgeN = bridge(f, ParameterBindingTargetType.ART_MESH, "n", readSnapshot);

            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeM.bind(List.of(0f, 1f))).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeN.bind(List.of(0f, 1f))).outcome());
            final var limitsM = List.of(
                    new BlendShapeOperations.WeightLimit(new ParameterId("Paramp0"), 0.5f, 0.5f),
                    new BlendShapeOperations.WeightLimit(new ParameterId("Paramp1"), 0.5f, 0.25f));
            final var limitsN = List.of(new BlendShapeOperations.WeightLimit(new ParameterId("Paramp2"), 0.5f, 0.75f));
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeM.setWeightLimits(limitsM)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeN.setWeightLimits(limitsN)).outcome());

            // Inside ReadScope: ParameterIndex is built once and shared across metadata, weightLimits, and snapshot
            f.resetReadCounters();
            try (var ignored = readCore.openReadSnapshotScope()) {
                assertEquals(limitsM, bridgeM.metadata().weightLimits());
                assertEquals(limitsM, bridgeM.weightLimits());
                assertEquals(limitsN, bridgeN.weightLimits());
                assertEquals(limitsM, bridgeM.snapshot().weightLimits());
                assertEquals(1, f.parametersReads, "ReadScope must share ParameterIndex across all reads");

                // Write invalidates ReadScope cache immediately via HostReadEpoch
                dev.turboism.ui.host.HostReadEpoch.noteHostWrite();
                assertEquals(limitsN, bridgeN.weightLimits());
                assertEquals(
                        2,
                        f.parametersReads,
                        "Host write must invalidate cached ParameterIndex immediately within ReadScope");
            }

            // Outside ReadScope: each call enumerates parameters freshly without retaining state
            f.resetReadCounters();
            assertEquals(limitsM, bridgeM.metadata().weightLimits());
            assertEquals(limitsN, bridgeN.weightLimits());
            assertEquals(2, f.parametersReads, "Reads outside ReadScope must not cache ParameterIndex");
            readCore.close();
        });
    }

    @Test
    void metadataAndReadScopeBenchmarkComparedToSnapshot() throws Exception {
        edt(ParameterBindingTargetType.ART_MESH, f -> {
            f.enableWeightConstraints();
            f.source.grid.bindings.clear();
            f.source.grid.rows.clear();
            f.source.forms.clear();
            final int vertices = 4096;
            final float[] basePositions = new float[vertices * 2];
            for (int i = 0; i < vertices; i++) {
                basePositions[i * 2] = i * 0.5f;
                basePositions[i * 2 + 1] = i * 0.25f;
            }
            f.source.positions = basePositions;
            f.source.forms.add(new EditorArtMeshMorphFixture.NativeForm(f.source, "base", basePositions));
            for (int p = 0; p < 120; p++) {
                f.model.parameters.add(new EditorArtMeshMorphFixture.Definition("p" + p, false));
            }
            final var readCore = new dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore(
                    f.resolver, (id, model) -> {}, null);
            final java.util.function.Supplier<
                            dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.ReadSnapshotState>
                    readSnapshot = () -> readCore.activeReadSnapshot("model", f.model, f.model);
            final var bridgeM = bridge(f, ParameterBindingTargetType.ART_MESH, "m", readSnapshot);
            final var bridgeN = bridge(f, ParameterBindingTargetType.ART_MESH, "n", readSnapshot);
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeM.bind(List.of(0f, 0.25f, 0.5f, 1f)))
                            .outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeN.bind(List.of(0f, 0.5f, 1f))).outcome());
            final var limits = new java.util.ArrayList<BlendShapeOperations.WeightLimit>();
            for (int i = 0; i < 32; i++) {
                limits.add(new BlendShapeOperations.WeightLimit(new ParameterId("Paramp" + i), 0.5f, 0.5f));
            }
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeM.setWeightLimits(limits)).outcome());
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> bridgeN.setWeightLimits(limits)).outcome());

            // Warmup
            for (int i = 0; i < 10; i++) {
                bridgeM.snapshot();
                bridgeM.metadata();
                bridgeN.weightLimits();
            }

            final int iterations = 20;
            // Before: B+1 full snapshot() calls without ReadScope
            f.resetReadCounters();
            final long tBefore = System.nanoTime();
            for (int i = 0; i < iterations; i++) {
                bridgeM.snapshot();
                bridgeM.snapshot();
                bridgeN.snapshot();
            }
            final long beforeNs = System.nanoTime() - tBefore;
            final int beforePosReads = f.positionsReads;
            final int beforeParamReads = f.parametersReads;

            // After (includeGeometry=false): 1 metadata() + B weightLimits() inside 1 ReadScope
            f.resetReadCounters();
            final long tAfterMeta = System.nanoTime();
            for (int i = 0; i < iterations; i++) {
                try (var ignored = readCore.openReadSnapshotScope()) {
                    bridgeM.metadata();
                    bridgeM.weightLimits();
                    bridgeN.weightLimits();
                }
            }
            final long afterMetaNs = System.nanoTime() - tAfterMeta;
            final int afterMetaPosReads = f.positionsReads;
            final int afterMetaParamReads = f.parametersReads;

            // After (includeGeometry=true): 1 snapshot() + B weightLimits() inside 1 ReadScope
            f.resetReadCounters();
            final long tAfterGeom = System.nanoTime();
            for (int i = 0; i < iterations; i++) {
                try (var ignored = readCore.openReadSnapshotScope()) {
                    bridgeM.snapshot();
                    bridgeM.weightLimits();
                    bridgeN.weightLimits();
                }
            }
            final long afterGeomNs = System.nanoTime() - tAfterGeom;
            final int afterGeomPosReads = f.positionsReads;
            final int afterGeomParamReads = f.parametersReads;

            System.out.printf(
                    "BLENDSHAPE METADATA BENCHMARK (%d iters, %d verts, 6 forms, 2 bound params, 120 params, 32 limits):%n"
                            + "  BEFORE (3x snapshot):                %.3f ms/op (posReads=%d, paramReads=%d)%n"
                            + "  AFTER  (metadata + 2x weightLimits): %.3f ms/op (posReads=%d, paramReads=%d)%n"
                            + "  AFTER  (snapshot + 2x weightLimits): %.3f ms/op (posReads=%d, paramReads=%d)%n",
                    iterations,
                    vertices,
                    beforeNs / (iterations * 1_000_000.0),
                    beforePosReads,
                    beforeParamReads,
                    afterMetaNs / (iterations * 1_000_000.0),
                    afterMetaPosReads,
                    afterMetaParamReads,
                    afterGeomNs / (iterations * 1_000_000.0),
                    afterGeomPosReads,
                    afterGeomParamReads);

            assertEquals(iterations * 18, beforePosReads);
            assertEquals(iterations * 3, beforeParamReads);
            assertEquals(0, afterMetaPosReads);
            assertEquals(iterations, afterMetaParamReads);
            assertEquals(iterations * 6, afterGeomPosReads);
            assertEquals(iterations, afterGeomParamReads);
            readCore.close();
        });
    }

    private static NativeBlendShapeBridge bridge(
            final EditorArtMeshMorphFixture f, final ParameterBindingTargetType type, final String param) {
        return bridge(f, type, param, null);
    }

    private static NativeBlendShapeBridge bridge(
            final EditorArtMeshMorphFixture f,
            final ParameterBindingTargetType type,
            final String param,
            final java.util.function.Supplier<
                            dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore.ReadSnapshotState>
                    readSnapshot) {
        final var parameter = f.model.parameters.stream()
                .filter(p -> p.id.equals(param))
                .findFirst()
                .orElseThrow();
        final ParameterBindingTarget target =
                switch (type) {
                    case ART_MESH -> ParameterBindingTarget.artMesh(new ArtMeshId("mesh"));
                    case ART_PATH -> ParameterBindingTarget.artPath(new ArtPathId("path"));
                    case WARP_DEFORMER -> ParameterBindingTarget.warpDeformer(new DeformerId("warp"));
                    case ROTATION_DEFORMER -> ParameterBindingTarget.rotationDeformer(new DeformerId("rot"));
                    case GLUE -> ParameterBindingTarget.glue(new GlueId("glue"));
                    case PART -> ParameterBindingTarget.part(new PartId("part"));
                    case ALIAS -> ParameterBindingTarget.alias(new AliasId("alias"));
                };
        return new NativeBlendShapeBridge(
                f.resolver,
                target,
                new ParameterId("Param" + param),
                f.source,
                parameter,
                f.model,
                f.model,
                () -> {},
                write -> f.coordinator.mutate(f.binding, write.contribution(() -> false)),
                f.coordinator,
                () -> f.binding,
                null,
                readSnapshot);
    }

    private static void edt(final ParameterBindingTargetType type, final Consumer<EditorArtMeshMorphFixture> test)
            throws Exception {
        edtCustom(
                fixture -> {
                    if (type == ParameterBindingTargetType.WARP_DEFORMER) {
                        fixture.neutralWarp();
                    } else if (type == ParameterBindingTargetType.ROTATION_DEFORMER) {
                        fixture.rotationDeformer(false);
                    } else if (type == ParameterBindingTargetType.ART_PATH) {
                        fixture.artPath();
                    } else if (type == ParameterBindingTargetType.GLUE) {
                        fixture.glue();
                    } else if (type == ParameterBindingTargetType.PART) {
                        fixture.part(true);
                    } else if (type == ParameterBindingTargetType.ALIAS) {
                        fixture.alias(true);
                    }
                },
                test);
    }

    private static void edtCustom(
            final Consumer<EditorArtMeshMorphFixture> setup, final Consumer<EditorArtMeshMorphFixture> test)
            throws Exception {
        final Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                final var fixture = new EditorArtMeshMorphFixture();
                setup.accept(fixture);
                test.accept(fixture);
            } catch (Throwable t) {
                failure[0] = t;
            } finally {
                EditorArtMeshMorphFixture.CURRENT.remove();
            }
        });
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }
}
