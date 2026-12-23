package dev.turboism.adapter.cubism.editor;

import static dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.COMMITTED;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.List;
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

    private static NativeBlendShapeBridge bridge(
            final EditorArtMeshMorphFixture f, final ParameterBindingTargetType type, final String param) {
        final var parameter = f.model.parameters.stream()
                .filter(p -> p.id.equals(param))
                .findFirst()
                .orElseThrow();
        final ParameterBindingTarget target =
                switch (type) {
                    case ART_MESH -> ParameterBindingTarget.artMesh(new ArtMeshId("mesh"));
                    case WARP_DEFORMER -> ParameterBindingTarget.warpDeformer(new DeformerId("warp"));
                    case ROTATION_DEFORMER -> ParameterBindingTarget.rotationDeformer(new DeformerId("rot"));
                    default -> throw new AssertionError(type);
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
                () -> f.binding);
    }

    private static void edt(final ParameterBindingTargetType type, final Consumer<EditorArtMeshMorphFixture> test)
            throws Exception {
        final Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                final var fixture = new EditorArtMeshMorphFixture();
                if (type == ParameterBindingTargetType.WARP_DEFORMER) {
                    fixture.neutralWarp();
                } else if (type == ParameterBindingTargetType.ROTATION_DEFORMER) {
                    fixture.rotationDeformer(false);
                }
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
