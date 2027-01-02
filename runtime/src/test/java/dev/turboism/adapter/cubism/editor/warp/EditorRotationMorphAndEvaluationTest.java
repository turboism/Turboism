package dev.turboism.adapter.cubism.editor.warp;

import static dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Tests Rotation Deformer morph creation, undo/rollback, admission, and evaluated snapshot parity. */
class EditorRotationMorphAndEvaluationTest {

    @FunctionalInterface
    interface ThrowingConsumer {
        void run(EditorArtMeshMorphFixture fixture) throws Exception;
    }

    @Test
    void createsFormAndOpacityMorphsOnBoundRotationDeformerWithUndoAndRedo() throws Exception {
        edt(true, f -> {
            f.source.baseAngle = 12.5f;
            final var before = f.rotationState();
            assertEquals("f4", before.baseGuid);
            assertEquals(9, before.ordinaryGuids.size());

            final var formA = new RotationDeformerForm(45f, 10f, -20f, 1.5f, true, false);
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> {
                                f.createRotationMorph("m", 1f, null, formA);
                                f.createRotationMorph("n", 1f, .35f, null);
                            })
                            .outcome());

            final var snap = f.rotationState().snapshot(new DeformerId("rot"));
            assertEquals("f4", snap.base().formGuid());
            assertEquals(2, snap.keys().size());
            assertEquals(formA, snap.keys().get(0).form().form());
            assertEquals(1f, snap.keys().get(0).form().opacity());
            assertEquals(.35f, snap.keys().get(1).form().opacity());
            assertTrue(before.protectedSame(f.rotationState()));

            f.undo();
            assertTrue(before.sameValues(f.rotationState()));
            assertEquals(0, f.rotationState().keys.size());

            f.redo();
            final var redone = f.rotationState().snapshot(new DeformerId("rot"));
            assertEquals(snap, redone);
        });
    }

    @Test
    void preservesConstraintsSyncsExtendedInterpolationAndSupportsRepeatNonZeroDefault() throws Exception {
        edt(false, f -> {
            final var constraint = new Object();
            f.source.targets.constraints.entries.add(constraint);
            final var ext = new EditorArtMeshMorphFixture.Extended();
            f.source.extensions.add(ext);
            final var param = f.model.parameters.get(2);
            param.repeat = true;
            param.minimum = -1f;
            param.defaultValue = .5f;
            param.maximum = 2f;

            assertThrows(IllegalArgumentException.class, () -> f.createRotationMorph("m", .5f, .4f, null));
            assertEquals(0, f.mutations);

            final var before = f.rotationState();
            final var customForm = new RotationDeformerForm(-30f, 5f, 6f, 0.8f, false, true);
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> f.createRotationMorph("m", 0f, null, customForm))
                            .outcome());
            assertEquals(List.of(constraint), f.source.targets.constraints.entries);
            assertEquals(1, ext.undoRecorded);
            assertEquals(1, ext.setupCalls);
            assertEquals(1, ext.updateCalls);

            final var snap = f.rotationState().snapshot(new DeformerId("rot"));
            assertEquals(1, snap.keys().size());
            assertEquals(0f, snap.keys().get(0).keyValue());
            assertEquals(customForm, snap.keys().get(0).form().form());

            f.undo();
            assertEquals(1, ext.undoApplied);
            assertEquals(2, ext.setupCalls);
            assertTrue(before.sameValues(f.rotationState()));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"locked", "extended", "forms-immutable", "targets-immutable"})
    void rejectsForbiddenDomainsWithoutNativeMutation(final String fault) throws Exception {
        edt(false, f -> {
            switch (fault) {
                case "locked" -> f.source.locked = true;
                case "extended" -> f.source.extended = new Object();
                case "forms-immutable" -> f.source.forms.immutable = true;
                case "targets-immutable" -> f.source.targets.targets.immutable = true;
                default -> throw new AssertionError(fault);
            }
            assertNotEquals(
                    COMMITTED,
                    f.transaction(() -> f.createRotationMorph("m", 1f, .5f, null))
                            .outcome());
            assertEquals(0, f.mutations);
        });
    }

    @Test
    void evaluatedSnapshotReadsCalculatedAndInterpolatedFormsWithMetadata() throws Exception {
        edt(true, f -> {
            f.source.baseAngle = 7.5f;
            f.model.defaultKeyformLocked = true;
            final var calc = new EditorArtMeshMorphFixture.NativeForm(f.source, "calc", f.source.positions);
            calc.angle = 35f;
            calc.originX = 12f;
            calc.originY = -4f;
            calc.scale = 1.2f;
            calc.reflectX = true;
            calc.reflectY = false;

            final var interp = new EditorArtMeshMorphFixture.NativeForm(f.source, "interp", f.source.positions);
            interp.angle = 15f;
            interp.originX = 3f;
            interp.originY = 4f;
            interp.scale = 1.0f;
            interp.reflectX = false;
            interp.reflectY = true;

            final var instance = new EditorArtMeshMorphFixture.DeformerInstance();
            instance.calculated = calc;
            instance.interpolated = interp;
            instance.currentKeyform = f.source.forms.get(0);

            final var access = new EditorRotationEvaluationAccess(f.resolver);
            final var snap = access.read(new DeformerId("rot"), f.source, instance, f.model);
            assertEquals(new DeformerId("rot"), snap.deformerId());
            assertEquals("source", snap.sourceGuid());
            assertEquals(7.5f, snap.baseAngle());
            assertEquals(new RotationDeformerForm(35f, 12f, -4f, 1.2f, true, false), snap.calculatedForm());
            assertEquals(new RotationDeformerForm(15f, 3f, 4f, 1.0f, false, true), snap.interpolatedForm());
            assertEquals(Optional.of("f0"), snap.currentKeyformGuid());
            assertTrue(snap.currentKeyformStored());
            assertTrue(snap.currentKeyformIsDefault());
            assertTrue(snap.defaultKeyformLocked());
            assertFalse(snap.hasMorphTargets());

            // Create a morph target and verify hasMorphTargets flips to true.
            assertEquals(
                    COMMITTED,
                    f.transaction(() -> f.createRotationMorph("m", 1f, .5f, null))
                            .outcome());
            final var afterMorph = access.read(new DeformerId("rot"), f.source, instance, f.model);
            assertTrue(afterMorph.hasMorphTargets());
        });
    }

    @Test
    void evaluatedSnapshotRejectsOffEdtAndFormatsUnauthorizedDiagnostics() throws Exception {
        final var unauthorized = TestVerifiedResolvers.create(
                "5.3.04",
                "adapter.editor-model.read",
                Set.of("cubism.editor-model.unrelated"),
                List.of(StaticSelector.classSelector(
                        "cubism.editor-model.unrelated",
                        EditorRotationEvaluationAccess.class.getName().replace('.', '/'))),
                EditorRotationEvaluationAccess.class.getClassLoader());
        final var access = new EditorRotationEvaluationAccess(unauthorized);

        final var offEdt = assertThrows(
                IllegalStateException.class,
                () -> access.read(new DeformerId("rot"), new Object(), new Object(), new Object()));
        assertEquals("Evaluated Rotation reads require the Editor thread", offEdt.getMessage());

        edt(true, f -> {
            final var denied = assertThrows(
                    UnsupportedOperationException.class,
                    () -> access.read(new DeformerId("rot"), f.source, new Object(), f.model));
            assertTrue(denied.getMessage().startsWith("Verified evaluated Rotation reads are unavailable (admitted="));
            assertTrue(denied.getMessage().contains("missing=["));
            assertTrue(denied.getMessage().contains(EditorDeformerEvaluationSupport.CALCULATED_FORM));
        });
    }

    private static void edt(final boolean bound, final ThrowingConsumer body) throws Exception {
        final Throwable[] failure = new Throwable[1];
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final var fixture = new EditorArtMeshMorphFixture();
            fixture.rotationDeformer(bound);
            try {
                body.run(fixture);
            } catch (Throwable t) {
                failure[0] = t;
            } finally {
                EditorArtMeshMorphFixture.CURRENT.remove();
            }
        });
        if (failure[0] != null) throw new AssertionError(failure[0]);
    }
}
