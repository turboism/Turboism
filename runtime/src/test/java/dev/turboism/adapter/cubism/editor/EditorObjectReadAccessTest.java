package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorObjectReadTestFixtures.*;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.adapter.cubism.editor.object.ObjectPackageTestBridge;
import dev.turboism.adapter.cubism.editor.parameter.EditorMorphTargetAccess;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.warp.EditorWarpMirrorAccess;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorClipMaskReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.mirror.WarpMirrorBlockerCode;
import dev.turboism.sdk.cubism.mirror.WarpMirrorDirection;
import dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome;
import dev.turboism.sdk.cubism.mirror.WarpMirrorRequest;
import dev.turboism.sdk.cubism.mirror.WarpMirrorResult;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.ui.host.HostReadEpoch;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EditorObjectReadAccessTest {

    private static final float[] SHEARED_WARP = {0, 0, 1, 150, 0, 1, 1, 151};
    private static final float[] MIRRORED_WARP = {0, 0, 1, 0, 0, 1, 1, 1};
    private static final float[] GLUED_MESH_POSITIONS = {1, 0, 0, 0, 0, 1};
    private static final int FIRST_VERTEX_Y = 1;
    private static final float GLUE_WEIGHT = 0.5f;
    /** Fraction of a stored-position write that the damped evaluation below applies. */
    private static final float DAMPED_EVALUATION_GAIN = 0.5f;

    private static final int XY_STRIDE = 2;
    private static final float MORPH_OFFSET_Y = 75f;

    @Test
    void ordinaryWriterSupportIsWiredForAllObjectsWithoutPublishedEffects() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver("5.3.02", true), "session-a").active();
        var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
        var warp = model.warpDeformers().find(new DeformerId("WarpFace"));
        var rotation = model.rotationDeformers().find(new DeformerId("RotationHead"));
        for (var support : List.of(
                mesh.ordinaryKeyformWriteSupport(),
                warp.ordinaryKeyformWriteSupport(),
                rotation.ordinaryKeyformWriteSupport())) {
            assertEquals("5.3.02", support.hostVersion());
            assertEquals(
                    dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport.Check.PRESENT, support.reviewedHost());
            assertEquals(
                    dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport.Check.PRESENT,
                    support.transactionCoordinator());
            assertEquals(
                    dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport.Check.UNKNOWN, support.writePermission());
        }
        assertEquals(0, fixture.source.updateCount);
        assertTrue(fixture.document.editMode.edits.isEmpty());
        assertFalse(fixture.document.dirty);
    }

    @Test
    void namingIndexReportsNamesAndParentLinksInOneReadWithoutEditing() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver("5.3.02", false), "session-a").active();

        final var index = model.namingIndex();

        assertEquals(
                List.of("ParamAngleX", "ParamAngleY"),
                index.parameters().stream().map(entry -> entry.id().value()).toList());
        assertEquals(
                List.of("PartFace"),
                index.parts().stream().map(entry -> entry.id().value()).toList());
        assertEquals(
                List.of("WarpFace", "RotationHead"),
                index.deformers().stream().map(entry -> entry.id().value()).toList());
        assertEquals(
                List.of(false, true),
                index.deformers().stream().map(entry -> entry.rotation()).toList());
        assertEquals(
                List.of("RotationHead"),
                index.deformers().get(0).parentDeformerId().map(id -> id.value()).stream()
                        .toList());
        assertEquals(
                List.of("ArtMeshFace", "ArtMeshMask"),
                index.artMeshes().stream().map(entry -> entry.id().value()).toList());
        assertEquals(
                "WarpFace",
                index.artMeshes().get(0).parentDeformerId().orElseThrow().value());
        assertEquals(
                "PartFace",
                index.artMeshes().get(0).parentPartId().orElseThrow().value());
        assertEquals(0, fixture.source.updateCount);
        assertTrue(fixture.document.editMode.edits.isEmpty());
        assertFalse(fixture.document.dirty);
    }

    @Test
    void namingIndexReportsIdentifierTextWhenPartNamesAreNotAdmitted() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver("5.3.02", false), "session-a").active();

        // The object-read contract does not require the Part-name capability, so the batch reports
        // the identifier instead of failing on a host that lacks it.
        assertEquals("PartFace", model.namingIndex().parts().get(0).name());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void warpMirrorIgnoresGlueOutsideSelectedHierarchy(final boolean preserveDescendants) {
        final Fixture fixture = new Fixture();
        fixture.source.artMeshSources.get(0).targetDeformer = null;
        final var result = mirrorWithGlue(fixture, preserveDescendants);
        assertEquals(WarpMirrorOutcome.NO_CHANGE, result.outcome());
        assertTrue(result.blockers().isEmpty());
        assertEquals(0, fixture.source.updateCount);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a-direct", "b-direct", "a-nested", "b-nested"})
    void warpMirrorAllowsGlueTouchingEitherDescendantEndpoint(final String relationship) {
        final Fixture fixture = new Fixture();
        final var root = fixture.source.deformerSources.get(0);
        final var rotation = fixture.source.deformerSources.get(1);
        root.targetDeformer = null;
        rotation.targetDeformer = relationship.endsWith("nested") ? root : null;
        final var mesh = fixture.source.artMeshSources.get(0);
        final var mask = fixture.source.artMeshSources.get(1);
        mesh.targetDeformer = null;
        mask.targetDeformer = null;
        final var endpoint = relationship.startsWith("a") ? mesh : mask;
        endpoint.targetDeformer = relationship.endsWith("nested") ? rotation : root;
        if (relationship.endsWith("nested")) rotation.locked = true;
        final var result = mirrorWithGlue(fixture, true);
        if (relationship.endsWith("nested")) {
            assertEquals(
                    List.of(WarpMirrorBlockerCode.DESCENDANT_LOCKED),
                    result.blockers().stream().map(b -> b.code()).toList());
        } else {
            assertEquals(WarpMirrorOutcome.NO_CHANGE, result.outcome());
            assertTrue(result.blockers().isEmpty());
        }
        assertEquals(0, fixture.source.updateCount);
    }

    @Test
    void unrelatedGlueDoesNotMaskDescendantLockCheck() {
        final Fixture fixture = new Fixture();
        fixture.source.artMeshSources.get(0).locked = true;
        final var mask = fixture.source.artMeshSources.get(1);
        final var other = new ArtMeshSource("ArtMeshOther", "Other Mesh", false, fixture.failures);
        fixture.source.artMeshSources.add(other);
        fixture.source.model.artMeshes.add(new ArtMesh(other));
        fixture.source.glueSources.clear();
        fixture.source.glueSources.add(new GlueSource(mask, other, fixture.failures));
        final var result = mirrorWithGlue(fixture, true);
        assertEquals(
                List.of(WarpMirrorBlockerCode.DESCENDANT_LOCKED),
                result.blockers().stream().map(b -> b.code()).toList());
    }

    @Test
    void warpMirrorIgnoresHierarchyOnlyLockOnTarget() {
        final Fixture fixture = new Fixture();
        final var root = (Warp) fixture.source.model.deformers.get(0);
        final var source = (WarpSource) root.source;
        final var rootForm = (WarpForm) root.form;
        source.row = 1;
        source.col = 1;
        source.targetDeformer = null;
        rootForm.positions = SHEARED_WARP.clone();
        source.locked = false;
        source.hierarchyLocked = true;
        detachMirrorDescendants(fixture);

        final var result = warpMirror(
                        fixture,
                        () -> new EditorAuthoringTransactionCoordinator.Binding(
                                "probe", "doc", 1, "session", 1, Thread.currentThread()))
                .apply(new WarpMirrorRequest(new DeformerId("WarpFace"), WarpMirrorDirection.LEFT_TO_RIGHT, false));

        assertEquals(
                WarpMirrorOutcome.APPLIED,
                result.outcome(),
                () -> result.blockers().toString());
        assertArrayEquals(MIRRORED_WARP, rootForm.positions());
    }

    @Test
    void warpMirrorStillRejectsOwnLockedTarget() {
        final Fixture fixture = new Fixture();
        final var root = (Warp) fixture.source.model.deformers.get(0);
        final var source = (WarpSource) root.source;
        final var rootForm = (WarpForm) root.form;
        source.row = 1;
        source.col = 1;
        source.targetDeformer = null;
        rootForm.positions = SHEARED_WARP.clone();
        source.locked = true;
        source.hierarchyLocked = true;

        final var result = warpMirror(fixture, () -> {
                    throw new AssertionError("Preflight must not open a transaction");
                })
                .apply(new WarpMirrorRequest(new DeformerId("WarpFace"), WarpMirrorDirection.LEFT_TO_RIGHT, false));

        assertEquals(
                List.of(WarpMirrorBlockerCode.TARGET_LOCKED),
                result.blockers().stream().map(blocker -> blocker.code()).toList());
        assertArrayEquals(SHEARED_WARP, rootForm.positions());
        assertEquals(0, fixture.source.updateCount);
    }

    @Test
    void warpMirrorIgnoresHierarchyOnlyLockOnPreservedDescendant() {
        final Fixture fixture = new Fixture();
        fixture.source.artMeshSources.get(0).hierarchyLocked = true;

        final var result = mirrorWithGlue(fixture, true);

        assertEquals(WarpMirrorOutcome.NO_CHANGE, result.outcome());
        assertTrue(result.blockers().isEmpty());
        assertEquals(0, fixture.source.updateCount);
    }

    private static void detachMirrorDescendants(final Fixture fixture) {
        for (final ObjectSource deformer : fixture.source.deformerSources) {
            deformer.targetDeformer = null;
        }
        for (final ArtMeshSource mesh : fixture.source.artMeshSources) {
            mesh.targetDeformer = null;
        }
        fixture.source.glueSources.clear();
    }

    @Test
    void warpMirrorPreservesCanvasPositionsAcrossGlueToAnExternalArtMesh() {
        final Fixture fixture = new Fixture();
        final var root = (Warp) fixture.source.model.deformers.get(0);
        final var source = (WarpSource) root.source;
        final var rootForm = (WarpForm) root.form;
        final var child = fixture.source.model.artMeshes.get(0);
        final var external = fixture.source.model.artMeshes.get(1);
        source.row = 1;
        source.col = 1;
        source.targetDeformer = null;
        rootForm.positions = SHEARED_WARP.clone();
        child.form.positions = GLUED_MESH_POSITIONS.clone();
        external.form.positions = GLUED_MESH_POSITIONS.clone();
        fixture.source.evaluate = () -> evaluateGlue(root, child, external);
        fixture.source.updateInstances();
        final float[] beforeChild = child.calculated.positions();
        final float[] beforeExternal = external.calculated.positions();

        final var result = warpMirror(
                        fixture,
                        () -> new EditorAuthoringTransactionCoordinator.Binding(
                                "probe", "doc", 1, "session", 1, Thread.currentThread()))
                .apply(new WarpMirrorRequest(new DeformerId("WarpFace"), WarpMirrorDirection.LEFT_TO_RIGHT, true));

        assertEquals(
                WarpMirrorOutcome.APPLIED,
                result.outcome(),
                () -> result.blockers().toString());
        assertArrayEquals(MIRRORED_WARP, rootForm.positions());
        assertArrayEquals(beforeChild, child.calculated.positions());
        assertArrayEquals(beforeExternal, external.calculated.positions());
        assertArrayEquals(GLUED_MESH_POSITIONS, external.form.positions());
        assertEquals(2, fixture.document.editMode.edits.get(0).undoAddCount);
    }

    private static void evaluateGlue(final Warp root, final ArtMesh child, final ArtMesh external) {
        final float[] childCanvas = transformMirrorFixture(root, child.form.positions());
        final float[] externalCanvas = external.form.positions();
        final float gluedY = GLUE_WEIGHT * (childCanvas[FIRST_VERTEX_Y] + externalCanvas[FIRST_VERTEX_Y]);
        childCanvas[FIRST_VERTEX_Y] = gluedY;
        externalCanvas[FIRST_VERTEX_Y] = gluedY;
        child.calculated.positions = childCanvas;
        external.calculated.positions = externalCanvas;
    }

    @Test
    void warpMirrorPreservesNestedWarpAndArtMeshWithAnActiveMorphOffset() {
        final Fixture fixture = new Fixture();
        final var root = (Warp) fixture.source.model.deformers.get(0);
        final var rootSource = (WarpSource) root.source;
        final var childSource = new WarpSource("WarpChild", "Child Warp", fixture.failures);
        final var child = new Warp(childSource);
        final var mesh = fixture.source.model.artMeshes.get(0);
        final var rootForm = (WarpForm) root.form;
        final var childForm = (WarpForm) child.form;
        rootSource.row = 1;
        rootSource.col = 1;
        rootSource.targetDeformer = null;
        rootForm.positions = SHEARED_WARP.clone();
        childSource.targetDeformer = rootSource;
        childForm.positions = MIRRORED_WARP.clone();
        child.interpolated = new WarpForm(fixture.failures);
        child.calculated = new WarpForm(fixture.failures);
        fixture.source.deformerSources.add(childSource);
        fixture.source.model.deformers.add(child);
        fixture.source.glueSources.clear();
        mesh.source.targetDeformer = childSource;
        fixture.source.evaluate = () -> {
            final float[] interpolated = childForm.positions();
            for (int coordinate = FIRST_VERTEX_Y; coordinate < interpolated.length; coordinate += XY_STRIDE) {
                interpolated[coordinate] += MORPH_OFFSET_Y;
            }
            child.interpolated.positions = interpolated;
            child.calculated.positions = transformMirrorFixture(root, interpolated);
            mesh.calculated.positions = transformMirrorFixture(child, mesh.form.positions());
        };
        fixture.source.updateInstances();
        final float[] beforeWarp = child.calculated.positions();
        final float[] beforeMesh = mesh.calculated.positions();
        final float[] beforeMeshKeyform = mesh.form.positions();

        final var result = warpMirror(
                        fixture,
                        () -> new EditorAuthoringTransactionCoordinator.Binding(
                                "probe", "doc", 1, "session", 1, Thread.currentThread()))
                .apply(new WarpMirrorRequest(new DeformerId("WarpFace"), WarpMirrorDirection.LEFT_TO_RIGHT, true));

        assertEquals(
                WarpMirrorOutcome.APPLIED,
                result.outcome(),
                () -> result.blockers().toString());
        assertArrayEquals(MIRRORED_WARP, rootForm.positions());
        assertArrayEquals(beforeWarp, child.calculated.positions());
        assertArrayEquals(beforeMesh, mesh.calculated.positions());
        assertArrayEquals(beforeMeshKeyform, mesh.form.positions());
        assertTrue(rootForm.updatedCalls > 0);
        assertTrue(childForm.updatedCalls > 0);
        assertTrue(rootSource.updatedFlagCalls > 0);
        assertTrue(childSource.updatedFlagCalls > 0);
        assertEquals(2, fixture.document.editMode.edits.get(0).undoAddCount);
    }

    @Test
    void warpMirrorConvergesWhenDescendantEvaluationAppliesHalfOfTheWrite() {
        final Fixture fixture = new Fixture();
        final var root = (Warp) fixture.source.model.deformers.get(0);
        final var rootSource = (WarpSource) root.source;
        final var rootForm = (WarpForm) root.form;
        final var mesh = fixture.source.model.artMeshes.get(0);
        rootSource.row = 1;
        rootSource.col = 1;
        rootSource.targetDeformer = null;
        rootForm.positions = SHEARED_WARP.clone();
        mesh.form.positions = GLUED_MESH_POSITIONS.clone();
        final float[] baseline = mesh.form.positions.clone();
        fixture.source.evaluate = () -> {
            final float[] stored = mesh.form.positions();
            final float[] partial = new float[stored.length];
            for (int index = 0; index < stored.length; index++) {
                partial[index] = baseline[index] + DAMPED_EVALUATION_GAIN * (stored[index] - baseline[index]);
            }
            mesh.calculated.positions = transformMirrorFixture(root, partial);
        };
        fixture.source.updateInstances();
        final float[] beforeMesh = mesh.calculated.positions();

        final var result = warpMirror(
                        fixture,
                        () -> new EditorAuthoringTransactionCoordinator.Binding(
                                "probe", "doc", 1, "session", 1, Thread.currentThread()))
                .apply(new WarpMirrorRequest(new DeformerId("WarpFace"), WarpMirrorDirection.LEFT_TO_RIGHT, true));

        assertEquals(
                WarpMirrorOutcome.APPLIED,
                result.outcome(),
                () -> result.blockers().toString());
        assertArrayEquals(MIRRORED_WARP, rootForm.positions());
        assertArrayEquals(beforeMesh, mesh.calculated.positions(), 1.0E-3F);
    }

    private static float[] transformMirrorFixture(final Warp warp, final float[] positions) {
        final float[] canvas = new float[positions.length];
        warp.toCanvas(positions, canvas, positions.length / XY_STRIDE, 0, XY_STRIDE);
        return canvas;
    }

    private static WarpMirrorResult mirrorWithGlue(final Fixture fixture, final boolean preserveDescendants) {
        final var root = (Warp) fixture.source.model.deformers.get(0);
        final var source = (WarpSource) root.source;
        source.row = 1;
        source.col = 1;
        ((WarpForm) root.form).positions = MIRRORED_WARP.clone();
        return warpMirror(fixture, () -> {
                    throw new AssertionError("Preflight must not open a transaction");
                })
                .apply(new WarpMirrorRequest(
                        new DeformerId("WarpFace"), WarpMirrorDirection.LEFT_TO_RIGHT, preserveDescendants));
    }

    private static EditorWarpMirrorAccess warpMirror(
            final Fixture fixture,
            final java.util.function.Supplier<EditorAuthoringTransactionCoordinator.Binding> transactionBinding) {
        final var aliases = new java.util.ArrayList<>(selectors());
        aliases.add(
                method("cubism.editor-model.warp-source.keyforms", WarpSource.class, "keyforms", "()Ljava/util/List;"));
        aliases.add(method(
                "cubism.editor-model.model-source.default-keyform-locked",
                ModelSource.class,
                "defaultKeyformLocked",
                "()Z"));
        aliases.add(method(
                "cubism.editor-model.parameter-controllable.calculated-form",
                MirrorForms.class,
                "calculatedForm",
                desc(Form.class)));
        aliases.add(method(
                "cubism.editor-model.parameter-controllable.interpolated-form",
                MirrorForms.class,
                "interpolatedForm",
                desc(Form.class)));
        aliases.add(method(
                "cubism.editor-model.art-mesh-source.keyforms", ArtMeshSource.class, "keyforms", "()Ljava/util/List;"));
        aliases.add(
                method("cubism.editor-model.deformer.transform-local-to-canvas", Warp.class, "toCanvas", "([F[FIII)V"));
        aliases.add(
                method("cubism.editor-model.deformer.transform-canvas-to-local", Warp.class, "toLocal", "([F[FIII)V"));
        aliases.add(method(
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit",
                Handler.class,
                "undo",
                "(Ljava/lang/String;)" + type(Undo.class)));
        aliases.add(method("cubism.editor-model.form.set-updated", Form.class, "setUpdated", "()V"));
        aliases.add(method(
                "cubism.editor-model.deformer-source.set-updated-flag", ObjectSource.class, "setUpdatedFlag", "()V"));
        aliases.add(new StaticSelector(
                "cubism.editor-model.copy-helper.copy",
                "cubism.editor-model.copy-helper.copy",
                StaticSelector.Kind.METHOD,
                internal(MirrorForms.class),
                "detachedForm",
                "(Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)Ljava/lang/Object;",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                0));
        final var resolver = TestVerifiedResolvers.create(
                "5.3.02",
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(EditorObjectReadSelectorContract.CAPABILITY_ID),
                aliases,
                Host.class.getClassLoader());
        final var objects = new EditorObjectReadAccess(
                resolver,
                (identity, model) -> {},
                new EditorMorphTargetAccess(resolver, (identity, model) -> {}),
                null);
        final var coordinator = new EditorAuthoringTransactionCoordinator(new GridRootHost(fixture));
        return new EditorWarpMirrorAccess(
                resolver,
                objects,
                () -> new EditorWarpMirrorAccess.NativeBinding("session", 1, fixture.source, fixture.source.model),
                coordinator,
                transactionBinding);
    }

    @ParameterizedTest
    @ValueSource(strings = {"artmesh", "deformer"})
    void objectMembershipRetainsSourceInstanceBijectionAcrossFreshReads(final String kind) {
        final Fixture fixture = new Fixture();
        var core = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        var source = fixture.source;
        var model = source.model;
        final boolean isArtMesh = "artmesh".equals(kind);
        final java.util.function.Supplier<List<?>> reader = () ->
                isArtMesh ? core.artMeshes("session", source, model) : core.deformerRefs("session", source, model);

        assertEquals(2, reader.get().size());
        if (isArtMesh) {
            var original = model.artMeshes.get(0);
            model.artMeshes.add(new ArtMesh(original.source));
            assertThrows(IllegalStateException.class, reader::get);
            model.artMeshes.remove(model.artMeshes.size() - 1);
            model.artMeshes.set(
                    0, new ArtMesh(new ArtMeshSource("ArtMeshFace", "Replacement", true, fixture.failures)));
            assertThrows(IllegalStateException.class, reader::get);
            model.artMeshes.set(0, original);
            var replaced = new ArtMesh(original.source);
            model.artMeshes.set(0, replaced);
            org.junit.jupiter.api.Assertions.assertSame(
                    replaced, core.artMeshes("session", source, model).get(0).instance());
            source.artMeshSources.add(original.source);
            assertThrows(IllegalStateException.class, reader::get);
            source.artMeshSources.remove(source.artMeshSources.size() - 1);
            model.artMeshes.clear();
            assertThrows(IllegalStateException.class, reader::get);
        } else {
            var original = model.deformers.get(0);
            model.deformers.add(new Warp((WarpSource) source.deformerSources.get(0)));
            assertThrows(IllegalStateException.class, reader::get);
            model.deformers.remove(model.deformers.size() - 1);
            model.deformers.set(0, new Warp(new WarpSource(fixture.failures)));
            assertThrows(IllegalStateException.class, reader::get);
            model.deformers.set(0, original);
            var replaced = new Warp((WarpSource) source.deformerSources.get(0));
            model.deformers.set(0, replaced);
            org.junit.jupiter.api.Assertions.assertSame(
                    replaced, core.deformerRefs("session", source, model).get(0).instance());
            source.deformerSources.add(source.deformerSources.get(0));
            assertThrows(IllegalStateException.class, reader::get);
            source.deformerSources.remove(source.deformerSources.size() - 1);
            model.deformers.clear();
            assertThrows(IllegalStateException.class, reader::get);
        }
    }

    @Test
    void currentArtMeshChecksWholeBindingStructureButResolvesOnlyItsOwnId() {
        final Fixture fixture = new Fixture();
        for (int index = 0; index < 512; index++) {
            final ArtMeshSource source =
                    new ArtMeshSource("ArtMeshExtra" + index, "Extra Mesh " + index, false, fixture.failures);
            fixture.source.artMeshSources.add(source);
            fixture.source.model.artMeshes.add(new ArtMesh(source));
        }
        final var core = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        final var expected =
                core.artMeshes("session", fixture.source, fixture.source.model).get(0);
        fixture.resetIdReads();

        assertSame(expected, core.currentArtMesh("session", fixture.source, fixture.source.model, expected));
        assertEquals(1, fixture.idReads());
        assertEquals(1, ((ArtMeshSource) expected.source()).idReads);
    }

    @Test
    void currentDeformerChecksWholeBindingStructureButResolvesOnlyItsOwnId() {
        final Fixture fixture = new Fixture();
        for (int index = 0; index < 512; index++) {
            final WarpSource source = new WarpSource("WarpExtra" + index, "Extra Warp " + index, fixture.failures);
            fixture.source.deformerSources.add(source);
            fixture.source.model.deformers.add(new Warp(source));
        }
        final var core = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        final var expected = core.deformerRefs("session", fixture.source, fixture.source.model)
                .get(0);
        fixture.resetIdReads();

        assertSame(expected, core.currentDeformer("session", fixture.source, fixture.source.model, expected));
        assertEquals(1, fixture.idReads());
        assertEquals(1, ((WarpSource) expected.source()).idReads);
    }

    @Test
    void currentGlueChecksWholeSourceStructureButResolvesOnlyItsOwnId() {
        final Fixture fixture = new Fixture();
        for (int index = 0; index < 512; index++) {
            fixture.source.glueSources.add(new GlueSource(
                    "GlueExtra" + index,
                    "Extra Glue " + index,
                    fixture.meshSource(),
                    fixture.maskSource(),
                    fixture.failures));
        }
        final var core = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        final var expected =
                core.glueRefs("session", fixture.source, fixture.source.model).get(0);
        fixture.resetIdReads();

        assertSame(expected, core.currentGlue("session", fixture.source, fixture.source.model, expected));
        assertEquals(1, fixture.idReads());
        assertEquals(1, ((GlueSource) expected.source()).idReads);
    }

    @Test
    void sparseCurrentChecksStillRejectUnrelatedStructureDamage() {
        final Fixture meshFixture = new Fixture();
        final var meshCore = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        final var mesh = meshCore.artMeshes("session", meshFixture.source, meshFixture.source.model)
                .get(0);
        meshFixture.resetIdReads();
        meshFixture.source.model.artMeshes.add(
                new ArtMesh(new ArtMeshSource("ArtMeshUnbound", "Unbound Mesh", false, meshFixture.failures)));
        assertThrows(
                IllegalStateException.class,
                () -> meshCore.currentArtMesh("session", meshFixture.source, meshFixture.source.model, mesh));
        assertEquals(0, meshFixture.idReads());

        final Fixture deformerFixture = new Fixture();
        final var deformerCore = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        final var deformer = deformerCore
                .deformerRefs("session", deformerFixture.source, deformerFixture.source.model)
                .get(0);
        deformerFixture.resetIdReads();
        deformerFixture.source.model.deformers.add(
                new Warp(new WarpSource("WarpUnbound", "Unbound Warp", deformerFixture.failures)));
        assertThrows(
                IllegalStateException.class,
                () -> deformerCore.currentDeformer(
                        "session", deformerFixture.source, deformerFixture.source.model, deformer));
        assertEquals(0, deformerFixture.idReads());

        final Fixture glueFixture = new Fixture();
        final var glueCore = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        final var glue = glueCore.glueRefs("session", glueFixture.source, glueFixture.source.model)
                .get(0);
        glueFixture.resetIdReads();
        @SuppressWarnings("unchecked")
        final java.util.List<Object> glueSources =
                (java.util.List<Object>) (java.util.List<?>) glueFixture.source.glueSources;
        glueSources.add(new ObjectSource("GlueInvalid", "Invalid Glue", glueFixture.failures));
        assertThrows(
                IllegalStateException.class,
                () -> glueCore.currentGlue("session", glueFixture.source, glueFixture.source.model, glue));
        assertEquals(0, glueFixture.idReads());
    }

    @Test
    void fullObjectProjectionsStillRejectDuplicateIdsAcrossUnrelatedObjects() {
        final Fixture meshFixture = new Fixture();
        final var meshCore = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        final ArtMeshSource duplicateMesh =
                new ArtMeshSource("ArtMeshFace", "Duplicate Mesh", false, meshFixture.failures);
        meshFixture.source.artMeshSources.add(duplicateMesh);
        meshFixture.source.model.artMeshes.add(new ArtMesh(duplicateMesh));
        assertThrows(
                IllegalStateException.class,
                () -> meshCore.artMeshes("session", meshFixture.source, meshFixture.source.model));

        final Fixture deformerFixture = new Fixture();
        final var deformerCore = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        final WarpSource duplicateWarp = new WarpSource("WarpFace", "Duplicate Warp", deformerFixture.failures);
        deformerFixture.source.deformerSources.add(duplicateWarp);
        deformerFixture.source.model.deformers.add(new Warp(duplicateWarp));
        assertThrows(
                IllegalStateException.class,
                () -> deformerCore.deformerRefs("session", deformerFixture.source, deformerFixture.source.model));

        final Fixture glueFixture = new Fixture();
        final var glueCore = new EditorObjectReadCore(resolver("5.3.02"), (identity, model) -> {}, null);
        glueFixture.source.glueSources.add(new GlueSource(
                "GlueFace",
                "Duplicate Glue",
                glueFixture.meshSource(),
                glueFixture.maskSource(),
                glueFixture.failures));
        assertThrows(
                IllegalStateException.class,
                () -> glueCore.glueRefs("session", glueFixture.source, glueFixture.source.model));
    }

    @Test
    void replaySourceSurvivesRebuiltInstanceButRejectsReplacedSourceAndDocument() {
        final Fixture fixture = new Fixture();
        boolean[] active = {true};
        var core = new EditorObjectReadCore(
                resolver("5.3.02"),
                (identity, model) -> {
                    if (!active[0]) throw new IllegalStateException("stale document");
                },
                null);
        var ref = core.deformerRefs("session", fixture.source, fixture.source.model)
                .get(0);
        fixture.source.model.deformers.set(0, new Warp((WarpSource) ref.source()));
        assertThrows(
                IllegalStateException.class,
                () -> core.currentDeformer("session", fixture.source, fixture.source.model, ref));
        org.junit.jupiter.api.Assertions.assertSame(
                ref.source(), core.replayDeformerSource("session", fixture.source, fixture.source.model, ref));
        active[0] = false;
        assertThrows(
                IllegalStateException.class,
                () -> core.replayDeformerSource("session", fixture.source, fixture.source.model, ref));
        active[0] = true;
        fixture.source.deformerSources.set(0, new WarpSource(fixture.failures));
        assertThrows(
                IllegalStateException.class,
                () -> core.replayDeformerSource("session", fixture.source, fixture.source.model, ref));
        fixture.source.deformerSources.clear();
        assertThrows(
                IllegalStateException.class,
                () -> core.replayDeformerSource("session", fixture.source, fixture.source.model, ref));
    }

    @org.junit.jupiter.api.Test
    void warpGridChangesJoinOneRootAndCompensatePartialSetterFailure() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var aliases = new java.util.ArrayList<>(selectors());
        aliases.add(method(
                "cubism.editor-history.document.undo-manager",
                Document.class,
                "undoManager",
                desc(GridHistoryManager.class)));
        aliases.add(StaticSelector.classSelector(
                "cubism.editor-history.manager.class", internal(GridHistoryManager.class)));
        aliases.add(method(
                "cubism.editor-history.manager.entries", GridHistoryManager.class, "entries", "()Ljava/util/List;"));
        aliases.add(method("cubism.editor-history.manager.position", GridHistoryManager.class, "position", "()I"));
        aliases.add(method(
                "cubism.editor-history.manager.can-undo",
                GridHistoryManager.class,
                "canUndo",
                "()Ljava/lang/Boolean;"));
        aliases.add(method(
                "cubism.editor-history.manager.can-redo",
                GridHistoryManager.class,
                "canRedo",
                "()Ljava/lang/Boolean;"));
        aliases.add(
                StaticSelector.classSelector("cubism.editor-history.entry.class", internal(GridHistoryEntry.class)));
        aliases.add(method(
                "cubism.editor-history.entry.presentation-name",
                GridHistoryEntry.class,
                "label",
                "()Ljava/lang/String;"));
        aliases.add(method("cubism.editor-history.entry.significant", GridHistoryEntry.class, "significant", "()Z"));
        final var resolver = TestVerifiedResolvers.create(
                "5.3.02",
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(
                        EditorObjectReadSelectorContract.CAPABILITY_ID,
                        EditorObjectWriteSelectorContract.WARP_CAPABILITY_ID,
                        "cubism.editor-history.read"),
                aliases,
                Host.class.getClassLoader());
        final var binding = edtCall(
                () -> new dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding(
                        "probe", "doc", 1, "model", 1, Thread.currentThread()));
        final var host = new GridRootHost(fixture);
        final var coordinator =
                new dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator(host);
        final var access = new EditorObjectReadAccess(
                resolver,
                (identity, model) -> {},
                new EditorMorphTargetAccess(resolver, (identity, model) -> {}),
                null,
                null,
                null,
                coordinator,
                () -> binding);
        final var warp = access.warpDeformers("session-a", fixture.source, fixture.source.model)
                .find(new DeformerId("WarpFace"));
        final WarpGrid first = new WarpGrid(
                1, 1, true, List.of(new Point2(0, 0), new Point2(2, 0), new Point2(0, 2), new Point2(2, 2)));
        final WarpGrid second = new WarpGrid(
                1, 1, false, List.of(new Point2(3, 4), new Point2(5, 4), new Point2(3, 6), new Point2(5, 6)));
        final var committed = edtCall(() -> coordinator.execute(
                binding, dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions.of("Import root"), () -> {
                    warp.replaceGrid(first);
                    warp.replaceGrid(second);
                    return null;
                }));
        assertEquals(
                dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.COMMITTED,
                committed.outcome(),
                () -> String.valueOf(host.failure));
        assertEquals(second, warp.grid());
        assertEquals(1, host.begins);
        assertEquals(1, fixture.document.editMode.edits.size());
        assertEquals(2, fixture.document.editMode.edits.get(0).undoAddCount);
        final var before = host.history(binding);
        fixture.failures.failOn(4);
        final var failed = edtCall(() -> coordinator.execute(
                binding, dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions.of("Failed root"), () -> {
                    warp.replaceGrid(first);
                    return null;
                }));
        assertEquals(dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.ROLLED_BACK, failed.outcome());
        assertEquals(second, warp.grid());
        assertEquals(before, host.history(binding));
        assertEquals(1, fixture.document.editMode.edits.size());
    }

    @org.junit.jupiter.api.Test
    void rotationFormsJoinOneRootAndCompensatePartialSetterFailure() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var aliases = new java.util.ArrayList<>(selectors());
        aliases.add(method(
                "cubism.editor-history.document.undo-manager",
                Document.class,
                "undoManager",
                desc(GridHistoryManager.class)));
        aliases.add(StaticSelector.classSelector(
                "cubism.editor-history.manager.class", internal(GridHistoryManager.class)));
        aliases.add(method(
                "cubism.editor-history.manager.entries", GridHistoryManager.class, "entries", "()Ljava/util/List;"));
        aliases.add(method("cubism.editor-history.manager.position", GridHistoryManager.class, "position", "()I"));
        aliases.add(method(
                "cubism.editor-history.manager.can-undo",
                GridHistoryManager.class,
                "canUndo",
                "()Ljava/lang/Boolean;"));
        aliases.add(method(
                "cubism.editor-history.manager.can-redo",
                GridHistoryManager.class,
                "canRedo",
                "()Ljava/lang/Boolean;"));
        aliases.add(
                StaticSelector.classSelector("cubism.editor-history.entry.class", internal(GridHistoryEntry.class)));
        aliases.add(method(
                "cubism.editor-history.entry.presentation-name",
                GridHistoryEntry.class,
                "label",
                "()Ljava/lang/String;"));
        aliases.add(method("cubism.editor-history.entry.significant", GridHistoryEntry.class, "significant", "()Z"));
        final var resolver = TestVerifiedResolvers.create(
                "5.3.02",
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(
                        EditorObjectReadSelectorContract.CAPABILITY_ID,
                        EditorObjectWriteSelectorContract.ROTATION_CAPABILITY_ID,
                        "cubism.editor-history.read"),
                aliases,
                Host.class.getClassLoader());
        final var binding = edtCall(
                () -> new dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding(
                        "probe", "doc", 1, "model", 1, Thread.currentThread()));
        final var host = new GridRootHost(fixture);
        final var coordinator =
                new dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator(host);
        final var access = new EditorObjectReadAccess(
                resolver,
                (identity, model) -> {},
                new EditorMorphTargetAccess(resolver, (identity, model) -> {}),
                null,
                null,
                null,
                coordinator,
                () -> binding);
        final var rotation = access.rotationDeformers("session-a", fixture.source, fixture.source.model)
                .find(new DeformerId("RotationHead"));
        final var first = new RotationDeformerForm(-180, 20, 30, 1, false, false);
        final var second = new RotationDeformerForm(180, 20, 30, 1, false, false);
        final var committed = edtCall(() -> coordinator.execute(
                binding, dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions.of("Import root"), () -> {
                    rotation.replaceForm(first);
                    rotation.replaceForm(second);
                    return null;
                }));
        assertEquals(
                dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.COMMITTED,
                committed.outcome(),
                () -> String.valueOf(host.failure));
        assertEquals(second, rotation.form());
        assertEquals(1, host.begins);
        assertEquals(1, fixture.document.editMode.edits.size());
        assertEquals(2, fixture.document.editMode.edits.get(0).undoAddCount);
        final var before = host.history(binding);
        fixture.failures.failOn(4);
        final var failed = edtCall(() -> coordinator.execute(
                binding, dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions.of("Failed root"), () -> {
                    rotation.replaceForm(first);
                    return null;
                }));
        assertEquals(dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.ROLLED_BACK, failed.outcome());
        assertEquals(second, rotation.form());
        assertEquals(before, host.history(binding));
        assertEquals(1, fixture.document.editMode.edits.size());
    }

    private static final class GridRootHost
            implements dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Host {
        @Override
        public void undoEditGroup(
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding
                        expected,
                final Object edit) {}

        final Fixture fixture;
        int begins;
        Throwable failure;
        final java.util.ArrayList<dev.turboism.sdk.cubism.history.HistoryEntry> entries = new java.util.ArrayList<>();

        GridRootHost(Fixture fixture) {
            this.fixture = fixture;
        }

        @Override
        public boolean isCurrent(
                dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding b) {
            return b.hostThread() == Thread.currentThread();
        }

        @Override
        public dev.turboism.sdk.cubism.history.HistorySnapshot history(
                dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding b) {
            return new dev.turboism.sdk.cubism.history.HistorySnapshot(
                    dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE,
                    1,
                    entries.size(),
                    entries.size(),
                    List.copyOf(entries),
                    !entries.isEmpty(),
                    false,
                    "doc",
                    "manager");
        }

        @Override
        public Object beginEdit(
                dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding b,
                String label) {
            begins++;
            return fixture.document.editMode.begin(label);
        }

        @Override
        public void endEdit(
                dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding b,
                Object edit,
                boolean abort) {
            fixture.document.editMode.end(abort, null);
            if (!abort) entries.add(new dev.turboism.sdk.cubism.history.HistoryEntry(entries.size(), "root", true));
        }

        @Override
        public void refresh(
                dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding b,
                java.util.Set<dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement> requirements) {
            // Mirrors the verified host's coalesced refresh mapping: one native call per
            // requested requirement, in the host's fixed order.
            final var requested = java.util.EnumSet.copyOf(requirements);
            if (requested.contains(
                    dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.MODEL_INSTANCES)) {
                fixture.source.updateInstances();
            }
            if (requested.contains(
                            dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.PARAMETER_PALETTE)
                    || requested.contains(
                            dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement
                                    .PARAMETER_STRUCTURE)) {
                fixture.document.pack.updateParameter(true);
            }
            if (requested.contains(
                    dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.PART_PALETTE)) {
                fixture.document.pack.updateParts(true);
            }
            if (requested.contains(
                    dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.DEFORMER_PALETTE)) {
                fixture.document.pack.updateDeformers(true);
            }
            if (requested.contains(
                    dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.MARK_DIRTY)) {
                fixture.document.markDirty();
            }
            if (requested.contains(dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement.CANVAS)) {
                fixture.document.pack.repaint(true);
            }
        }

        @Override
        public java.util.Optional<String> committedHistoryEntryId(
                dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator.Binding b,
                dev.turboism.sdk.cubism.history.HistorySnapshot before,
                dev.turboism.sdk.cubism.history.HistorySnapshot after,
                String id,
                String label) {
            return after.position() == before.position() + 1
                    ? java.util.Optional.of("entry-" + after.position())
                    : java.util.Optional.empty();
        }

        @Override
        public String diagnosticId(String code, Throwable failure) {
            this.failure = failure;
            return code;
        }
    }

    @org.junit.jupiter.api.Test
    void storedSnapshotDispatchesCurrentCheckAndRejectsReplacedSourceBeforeDecoding() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var resolver = resolver("5.3.02"); // No N1 capability: decoder must fail closed.
        final boolean[] checkingSnapshot = {false};
        final var access = new EditorObjectReadAccess(
                resolver,
                (identity, model) -> {
                    if (checkingSnapshot[0]) assertTrue(javax.swing.SwingUtilities.isEventDispatchThread());
                },
                new EditorMorphTargetAccess(resolver, (identity, model) -> {}),
                null);
        final var mesh = access.drawables("session-a", fixture.source, fixture.source.model)
                .find(new ArtMeshId("ArtMeshFace"));
        checkingSnapshot[0] = true;
        assertThrows(UnsupportedOperationException.class, mesh::authoringSnapshot);
        assertThrows(UnsupportedOperationException.class, mesh::evaluationSnapshot);
        fixture.replaceAllWithSameIds();
        assertThrows(IllegalStateException.class, mesh::authoringSnapshot);
        assertThrows(IllegalStateException.class, mesh::evaluationSnapshot);
        assertTrue(fixture.document.editMode.edits.isEmpty());
        assertFalse(fixture.document.dirty);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void readsArtMeshWarpAndRotationAuthoringState(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version), "session-a").active();

        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
        assertEquals(0, mesh.index());
        assertEquals("Face Mesh", mesh.name());
        assertTrue(mesh.visible());
        assertEquals(false, mesh.locked());
        assertEquals(0.75F, mesh.getOpacity());
        assertEquals(7, mesh.drawOrder());
        assertEquals(new Point2(1.0F, 0.0F), mesh.geometry().positions().get(1));
        assertEquals(List.of(0, 1, 2), mesh.geometry().triangleIndices());
        assertEquals("face", mesh.userData());
        assertTrue(mesh.culling());
        assertFalse(mesh.doubleSided());
        assertTrue(mesh.invertedMask());
        assertEquals("PartFace", mesh.parentPartId().orElseThrow().value());
        assertEquals("WarpFace", mesh.parentDeformerId().orElseThrow().value());
        assertEquals(
                List.of("ParamAngleX"),
                mesh.parameterIds().stream().map(value -> value.value()).toList());
        assertEquals(
                List.of("ArtMeshMask"),
                mesh.maskIds().stream().map(value -> value.value()).toList());
        assertEquals("guid:ArtMeshFace", mesh.guid());
        assertEquals(0, mesh.parentPartIndex());
        assertEquals(0, mesh.parentDeformerIndex());
        assertEquals(0, mesh.parameters().get(0));
        assertEquals(1, mesh.masks().get(0));
        assertEquals(
                List.of("ArtMeshFace", "ArtMeshMask"),
                model.drawables().all().stream()
                        .map(value -> value.id().value())
                        .toList());
        assertTrue(model.drawables().find(new ArtMeshId("ArtMeshMask")).doubleSided());

        final var warp = model.warpDeformers().find(new DeformerId("WarpFace"));
        assertEquals(0, warp.index());
        assertEquals("Face Warp", warp.name());
        assertEquals(0.8F, warp.getOpacity());
        assertEquals(2, warp.grid().rows());
        assertEquals(3, warp.grid().columns());
        assertEquals(new Point2(4.0F, 4.5F), warp.grid().controlPoints().get(4));
        assertEquals("PartFace", warp.parentPartId().orElseThrow().value());
        assertEquals("RotationHead", warp.parentDeformerId().orElseThrow().value());
        assertEquals(
                List.of("ParamAngleX"),
                warp.parameterIds().stream().map(value -> value.value()).toList());
        assertEquals(0, warp.parentPartIndex());
        assertEquals(1, warp.parentDeformerIndex());
        assertEquals(0, warp.parameters().get(0));

        final var rotation = model.rotationDeformers().find(new DeformerId("RotationHead"));
        assertEquals(1, rotation.index());
        assertEquals("Head Rotation", rotation.name());
        assertEquals(0.9F, rotation.getOpacity());
        assertEquals(30.0F, rotation.baseAngle());
        assertEquals(15.0F, rotation.form().angle());
        assertEquals(new Point2(2.0F, 3.0F), rotation.form().origin());
        assertEquals(1.25F, rotation.form().scale());
        assertTrue(rotation.form().reflectedX());

        final var glue = model.glues().find(new GlueId("GlueFace"));
        assertEquals(0, glue.index());
        assertEquals("ArtMeshFace", glue.drawableAId().value());
        assertEquals("ArtMeshMask", glue.drawableBId().value());
        assertEquals(0, glue.drawableA());
        assertEquals(1, glue.drawableB());
        assertEquals(
                List.of("ParamAngleX"),
                glue.parameterIds().stream().map(value -> value.value()).toList());
        assertEquals(0, glue.parameters().get(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void replacesClipMasksAfterCompletePreflightInOneTransaction(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();
        final List<ClipMaskReplacement> replacements = List.of(
                new ClipMaskReplacement(
                        new ArtMeshId("ArtMeshFace"),
                        List.of(new ArtMeshId("ArtMeshMask")),
                        true,
                        List.of(new ArtMeshId("ArtMeshMask")),
                        false),
                new ClipMaskReplacement(
                        new ArtMeshId("ArtMeshMask"), List.of(), false, List.of(new ArtMeshId("ArtMeshFace")), true));

        model.replaceArtMeshClipMasks(replacements);

        assertEquals(List.of(fixture.maskSource().guid), fixture.meshSource().clipGuids());
        assertFalse(fixture.meshSource().invertedMask());
        assertEquals(List.of(fixture.meshSource().guid), fixture.maskSource().clipGuids());
        assertTrue(fixture.maskSource().invertedMask());
        assertEquals(
                List.of(
                        "clip:ArtMeshFace", "invert:ArtMeshFace",
                        "clip:ArtMeshMask", "invert:ArtMeshMask"),
                fixture.failures.setterEvents);
        assertEquals(1, fixture.document.editMode.edits.size());
        // One edit session admits one target-handler Undo snapshot per planned target in
        // plan order on both exact routes (host evidence: the handler snapshot is
        // target-scoped on 5.2 and 5.3.02); the single edit session still merges into
        // one Undo step.
        assertEquals(2, fixture.document.editMode.edits.get(0).undoAddCount);
        assertEquals(List.of("ArtMeshFace", "ArtMeshMask"), fixture.document.editMode.edits.get(0).undoTargets);
        assertEquals(1, fixture.source.updateCount);
        assertEquals(1, fixture.document.pack.partRefreshCount);
        assertEquals(1, fixture.document.pack.repaintCount);
        assertTrue(fixture.document.dirty);
    }

    @Test
    void replaceArtMeshClipMasksPublishesReplaceClipMasksLifecycleEventAndHonorsVeto() throws Exception {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner owner = broker.admit("test.clip-masks.e2e");
            owner.activate();
            final dev.turboism.core.event.PluginEventBus bus = new dev.turboism.core.event.PluginEventBus(
                    broker, owner.key(), dev.turboism.permissions.PermissionChecker.allowAll());

            final var shouldVeto = new java.util.concurrent.atomic.AtomicBoolean(true);
            final var recordedVetos = new java.util.concurrent.CopyOnWriteArrayList<
                    dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.BeforeVeto>();
            final var afterLatch = new java.util.concurrent.CountDownLatch(2);

            bus.subscribe(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.BeforeVeto.class, e -> {
                recordedVetos.add(e);
                if (shouldVeto.get()
                        && e.target()
                                .map(dev.turboism.sdk.cubism.model.ModelObjectReference::id)
                                .filter("ArtMeshMask"::equals)
                                .isPresent()) {
                    e.cancel("clip-mask-blocked");
                }
            });
            bus.subscribe(dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.After.class, e -> {
                afterLatch.countDown();
            });

            final var modelEvents = new dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents();
            modelEvents.attachEventBroker(broker);

            final var access = new EditorBackedCubismModelAccess(resolver("5.3.02", true), "session-a");
            access.bindModelObjectLifecycleEvents(modelEvents);
            final var model = access.active();

            final List<ClipMaskReplacement> replacements = List.of(
                    new ClipMaskReplacement(
                            new ArtMeshId("ArtMeshFace"),
                            List.of(new ArtMeshId("ArtMeshMask")),
                            true,
                            List.of(new ArtMeshId("ArtMeshMask")),
                            false),
                    new ClipMaskReplacement(
                            new ArtMeshId("ArtMeshMask"),
                            List.of(),
                            false,
                            List.of(new ArtMeshId("ArtMeshFace")),
                            true));

            // 1. Veto on second ArtMesh aborts entire batch with 0 host mutations and 0 Undo edits.
            assertThrows(
                    dev.turboism.sdk.cubism.model.ModelObjectOperationException.class,
                    () -> model.replaceArtMeshClipMasks(replacements));
            assertAbortedWithoutPublishedEffects(fixture);
            assertEquals(2, recordedVetos.size());
            assertTrue(recordedVetos.stream()
                    .allMatch(v -> v.operation()
                            == dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.Operation.REPLACE_CLIP_MASKS));

            // 2. Allowed path executes in 1 Undo edit and publishes After for both targets.
            shouldVeto.set(false);
            model.replaceArtMeshClipMasks(replacements);
            assertTrue(afterLatch.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, fixture.document.editMode.edits.size());
            assertFalse(fixture.meshSource().invertedMask());
            assertTrue(fixture.maskSource().invertedMask());
        } finally {
            scheduler.shutdown();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void clipMaskExpectedMismatchDoesNotOpenAnEdit(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();

        assertThrows(
                IllegalStateException.class,
                () -> model.replaceArtMeshClipMasks(List.of(new ClipMaskReplacement(
                        new ArtMeshId("ArtMeshFace"),
                        List.of(new ArtMeshId("ArtMeshMask")),
                        false,
                        List.of(new ArtMeshId("ArtMeshMask")),
                        false))));

        assertAbortedWithoutPublishedEffects(fixture);
        assertEquals(List.of(), fixture.failures.setterEvents);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void clipMaskSetterFailureRestoresTheWholeBatch(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();
        fixture.failures.failOn(4);

        assertThrows(
                RuntimeException.class,
                () -> model.replaceArtMeshClipMasks(List.of(
                        new ClipMaskReplacement(
                                new ArtMeshId("ArtMeshFace"),
                                List.of(new ArtMeshId("ArtMeshMask")),
                                true,
                                List.of(new ArtMeshId("ArtMeshMask")),
                                false),
                        new ClipMaskReplacement(
                                new ArtMeshId("ArtMeshMask"),
                                List.of(),
                                false,
                                List.of(new ArtMeshId("ArtMeshFace")),
                                true))));

        assertEquals(List.of(fixture.maskSource().guid), fixture.meshSource().clipGuids());
        assertTrue(fixture.meshSource().invertedMask());
        assertEquals(List.of(), fixture.maskSource().clipGuids());
        assertFalse(fixture.maskSource().invertedMask());
        assertAbortedWithoutPublishedEffects(fixture);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void clipMaskRejectedUndoAdmissionAbortsBeforeMutation(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();
        // Both routes admit one snapshot per target; rejection of any admission must
        // fail before any mutation and abort the single edit session.
        fixture.failures.rejectUndoAdmission(2);
        assertThrows(
                IllegalStateException.class,
                () -> model.replaceArtMeshClipMasks(List.of(
                        new ClipMaskReplacement(
                                new ArtMeshId("ArtMeshFace"),
                                List.of(new ArtMeshId("ArtMeshMask")),
                                true,
                                List.of(new ArtMeshId("ArtMeshMask")),
                                false),
                        new ClipMaskReplacement(
                                new ArtMeshId("ArtMeshMask"),
                                List.of(),
                                false,
                                List.of(new ArtMeshId("ArtMeshFace")),
                                true))));
        assertAbortedWithoutPublishedEffects(fixture);
        assertEquals(List.of(), fixture.failures.setterEvents);
    }

    @Test
    void clipMaskWriteFailsClosedWithoutDedicatedVerifiedCapability() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver("5.3.02"), "session-a").active();

        assertThrows(
                UnsupportedOperationException.class,
                () -> model.replaceArtMeshClipMasks(List.of(new ClipMaskReplacement(
                        new ArtMeshId("ArtMeshFace"),
                        List.of(new ArtMeshId("ArtMeshMask")),
                        true,
                        List.of(new ArtMeshId("ArtMeshMask")),
                        false))));

        assertAbortedWithoutPublishedEffects(fixture);
        assertEquals(List.of(), fixture.failures.setterEvents);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void readsOrderedKeyformBindingsForArtMeshWarpAndRotation(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version), "session-a").active();

        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
        final var warp = model.warpDeformers().find(new DeformerId("WarpFace"));
        final var rotation = model.rotationDeformers().find(new DeformerId("RotationHead"));

        assertBinding(mesh.getParameterBindings(), dev.turboism.sdk.cubism.model.ParameterBindingTargetType.ART_MESH);
        assertBinding(
                warp.getParameterBindings(), dev.turboism.sdk.cubism.model.ParameterBindingTargetType.WARP_DEFORMER);
        assertBinding(
                rotation.getParameterBindings(),
                dev.turboism.sdk.cubism.model.ParameterBindingTargetType.ROTATION_DEFORMER);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void mergesMorphTargetBindingsAfterKeyformForDrawableAndDeformer(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.addParameter("EyeParam");
        fixture.meshSource().morphTargetSet.targets.add(new HostMorphTarget("EyeParam", 1.0F));
        fixture.source.deformerSources.get(0).morphTargetSet.targets.add(new HostMorphTarget("EyeParam", 0.25F));
        final var model = new EditorBackedCubismModelAccess(resolver(version, false, true), "session-a").active();

        final var meshBindings =
                model.drawables().find(new ArtMeshId("ArtMeshFace")).getParameterBindings();
        assertEquals(2, meshBindings.size());
        final var keyform = meshBindings.get(0);
        assertEquals(dev.turboism.sdk.cubism.model.ParameterBindingFamily.KEYFORM_GRID, keyform.family());
        assertEquals("ParamAngleX", keyform.parameterId().value());
        final var morph = meshBindings.get(1);
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingTargetType.ART_MESH,
                morph.target().type());
        assertEquals(dev.turboism.sdk.cubism.model.ParameterBindingFamily.BLEND_SHAPE, morph.family());
        assertEquals("EyeParam", morph.parameterId().value());
        assertEquals(1, morph.points().size());
        assertEquals("EyeParam:morph:0", morph.points().get(0).id().value());
        assertEquals(1.0F, morph.points().get(0).value());

        final var warpBindings =
                model.warpDeformers().find(new DeformerId("WarpFace")).getParameterBindings();
        assertEquals(2, warpBindings.size());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingFamily.BLEND_SHAPE,
                warpBindings.get(1).family());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingTargetType.WARP_DEFORMER,
                warpBindings.get(1).target().type());

        // SDK derived projections filter the merged list by family
        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
        assertEquals(
                List.of("EyeParam"),
                mesh.getMorphParameterBindings().stream()
                        .map(value -> value.parameterId().value())
                        .toList());
        assertEquals(
                List.of("ParamAngleX"),
                mesh.getNormalParameterBindings().stream()
                        .map(value -> value.parameterId().value())
                        .toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void deduplicatesKeyformAndMorphBindingsByParameterPreferringMorph(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        // ParamAngleX appears TWICE in the same keyform grid: only the first row survives
        final KeyformBinding duplicateAngle = new KeyformBinding(List.of(10.0F, 20.0F));
        duplicateAngle.parameterId = new Id("ParamAngleX");
        fixture.meshSource().keyformGrid.bindings.add(duplicateAngle);
        fixture.addParameter("EyeParam");
        // EyeParam sits in BOTH containers: the keyform grid and the morph-target set
        final KeyformBinding eyeKeyform = new KeyformBinding();
        eyeKeyform.parameterId = new Id("EyeParam");
        fixture.meshSource().keyformGrid.bindings.add(eyeKeyform);
        fixture.meshSource().morphTargetSet.targets.add(new HostMorphTarget("EyeParam", 1.0F));
        fixture.meshSource().morphTargetSet.targets.add(new HostMorphTarget("EyeParam", 2.0F));
        final var model = new EditorBackedCubismModelAccess(resolver(version, false, true), "session-a").active();
        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));

        final var bindings = mesh.getParameterBindings();
        // one row per parameter: first keyform ParamAngleX kept (duplicate dropped),
        // duplicated EyeParam keyform row replaced by the morph row
        assertEquals(2, bindings.size());
        assertEquals(
                List.of(-30.0F, 0.0F, 30.0F),
                bindings.get(0).points().stream()
                        .map(dev.turboism.sdk.cubism.model.ParameterBindingPoint::value)
                        .toList());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingFamily.KEYFORM_GRID,
                bindings.get(0).family());
        assertEquals("ParamAngleX", bindings.get(0).parameterId().value());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingFamily.BLEND_SHAPE,
                bindings.get(1).family());
        assertEquals("EyeParam", bindings.get(1).parameterId().value());
        assertEquals(
                List.of(1.0F, 2.0F),
                bindings.get(1).points().stream()
                        .map(dev.turboism.sdk.cubism.model.ParameterBindingPoint::value)
                        .toList());

        // the parameter-side reverse scan is deduplicated the same way
        final var reverse = model.parameters()
                .find(new dev.turboism.sdk.cubism.id.ParameterId("EyeParam"))
                .getParameterBindings();
        assertEquals(1, reverse.size());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingFamily.BLEND_SHAPE,
                reverse.get(0).family());

        // other parameters are unaffected
        final var warp = model.warpDeformers().find(new DeformerId("WarpFace"));
        assertEquals(1, warp.getParameterBindings().size());
        assertEquals(
                List.of("ParamAngleX"),
                warp.getNormalParameterBindings().stream()
                        .map(value -> value.parameterId().value())
                        .toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void morphMergeFailsSoftWhenTheMorphCapabilityIsAbsent(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.meshSource().morphTargetSet.targets.add(new HostMorphTarget("EyeParam", 1.0F));
        final var model = new EditorBackedCubismModelAccess(resolver(version), "session-a").active();
        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));

        // keyform bindings keep their behavior; the morph portion is dropped
        assertEquals(1, mesh.getParameterBindings().size());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingFamily.KEYFORM_GRID,
                mesh.getParameterBindings().get(0).family());
        assertTrue(mesh.getMorphParameterBindings().isEmpty());
        // combined derivation fails soft (no combined evidence -> non-combined)
        assertTrue(mesh.getCombinedParameterBindings().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void parameterSideReverseScanIncludesMorphBindings(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.addParameter("EyeParam");
        fixture.meshSource().morphTargetSet.targets.add(new HostMorphTarget("EyeParam", 1.0F));
        final var model = new EditorBackedCubismModelAccess(resolver(version, false, true), "session-a").active();

        final var reverse = model.parameters()
                .find(new dev.turboism.sdk.cubism.id.ParameterId("EyeParam"))
                .getParameterBindings();
        assertEquals(1, reverse.size());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingTargetType.ART_MESH,
                reverse.get(0).target().type());
        assertEquals("ArtMeshFace", reverse.get(0).target().id());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingFamily.BLEND_SHAPE,
                reverse.get(0).family());
        assertEquals(
                List.of(1.0F),
                reverse.get(0).points().stream()
                        .map(dev.turboism.sdk.cubism.model.ParameterBindingPoint::value)
                        .toList());

        // keyform bindings still flow through the reverse scan for ArtMesh and Deformers
        final var keyformReverse = model.parameters()
                .find(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX"))
                .getParameterBindings();
        assertTrue(keyformReverse.stream()
                .allMatch(
                        value -> value.family() == dev.turboism.sdk.cubism.model.ParameterBindingFamily.KEYFORM_GRID));
        assertTrue(keyformReverse.stream()
                .anyMatch(value ->
                        value.target().type() == dev.turboism.sdk.cubism.model.ParameterBindingTargetType.ART_MESH));
        assertTrue(keyformReverse.stream()
                .anyMatch(value -> value.target().type()
                        == dev.turboism.sdk.cubism.model.ParameterBindingTargetType.WARP_DEFORMER));
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void combinedParameterBindingsDeriveFromTheParameterCombinedFlag(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.source.model.parameterSet.parameters.get(0).source.combined = true; // ParamAngleX
        final var model = new EditorBackedCubismModelAccess(resolver(version, false, true), "session-a").active();
        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));

        assertEquals(
                List.of("ParamAngleX"),
                mesh.getCombinedParameterBindings().stream()
                        .map(value -> value.parameterId().value())
                        .toList());
        assertEquals(
                dev.turboism.sdk.cubism.model.ParameterBindingFamily.KEYFORM_GRID,
                mesh.getCombinedParameterBindings().get(0).family());
        assertEquals(
                List.of("ParamAngleX"),
                model.warpDeformers().find(new DeformerId("WarpFace")).getCombinedParameterBindings().stream()
                        .map(value -> value.parameterId().value())
                        .toList());

        // normal = keyform-grid bindings whose parameter is neither morph nor combined
        assertTrue(mesh.getNormalParameterBindings().isEmpty(), "combined parameters are not normal");
        assertTrue(
                model.warpDeformers()
                        .find(new DeformerId("WarpFace"))
                        .getNormalParameterBindings()
                        .isEmpty(),
                "combined parameters are not normal on deformers");

        // morph bindings are never combined and never normal
        fixture.addParameter("EyeParam");
        fixture.meshSource().morphTargetSet.targets.add(new HostMorphTarget("EyeParam", 1.0F));
        assertEquals(
                List.of("ParamAngleX"),
                mesh.getCombinedParameterBindings().stream()
                        .map(value -> value.parameterId().value())
                        .toList());
        assertTrue(mesh.getNormalParameterBindings().isEmpty(), "morph bindings are not normal");
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void editsParameterBindingsWithStrictConflictsAndExplicitUnbind(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(bindingBatchResolver(version), "session-a").active();
        final var operations = model.parameterBindings(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX"));
        final var target = dev.turboism.sdk.cubism.model.ParameterBindingTarget.artMesh(new ArtMeshId("ArtMeshFace"));

        operations.unbind(target);
        operations.bind(target, List.of(point("new:0", -30.0F), point("new:1", 30.0F)));
        operations.createPoint(target, point("ignored", 0.0F));
        var binding = model.drawables()
                .find(new ArtMeshId("ArtMeshFace"))
                .getParameterBindings()
                .get(0);
        assertThrows(IllegalStateException.class, () -> operations.createPoint(target, point("conflict", 0.0F)));
        operations.movePoint(target, binding.points().get(1).id(), 5.0F);
        binding = model.drawables()
                .find(new ArtMeshId("ArtMeshFace"))
                .getParameterBindings()
                .get(0);
        assertEquals(
                List.of(-30.0F, 5.0F, 30.0F),
                binding.points().stream().map(point -> point.value()).toList());
        operations.deletePoint(target, binding.points().get(0).id());
        binding = model.drawables()
                .find(new ArtMeshId("ArtMeshFace"))
                .getParameterBindings()
                .get(0);
        operations.deletePoint(target, binding.points().get(0).id());
        final var last = model.drawables()
                .find(new ArtMeshId("ArtMeshFace"))
                .getParameterBindings()
                .get(0)
                .points()
                .get(0);
        assertThrows(IllegalStateException.class, () -> operations.deletePoint(target, last.id()));
        operations.unbind(target);
        operations.bind(target, List.of(point("batch:0", -30.0F), point("batch:1", 0.0F), point("batch:2", 30.0F)));

        assertTrue(fixture.document.dirty);
        assertEquals(8, fixture.document.editMode.edits.size());
        assertEquals(8, fixture.source.updateCount);
        assertEquals(8, fixture.document.pack.parameterRefreshCount);
        assertEquals(8, fixture.document.pack.partRefreshCount);
        assertEquals(0, fixture.document.pack.deformerRefreshCount);
        assertEquals(8, fixture.document.pack.repaintCount);

        final var warpTarget =
                dev.turboism.sdk.cubism.model.ParameterBindingTarget.warpDeformer(new DeformerId("WarpFace"));
        final var rotationTarget =
                dev.turboism.sdk.cubism.model.ParameterBindingTarget.rotationDeformer(new DeformerId("RotationHead"));
        operations.unbind(warpTarget);
        operations.bind(warpTarget, List.of(point("warp:0", -30.0F), point("warp:1", 0.0F), point("warp:2", 30.0F)));
        operations.unbind(rotationTarget);
        operations.bind(
                rotationTarget,
                List.of(point("rotation:0", -30.0F), point("rotation:1", 0.0F), point("rotation:2", 30.0F)));
        assertBinding(
                model.warpDeformers().find(new DeformerId("WarpFace")).getParameterBindings(),
                dev.turboism.sdk.cubism.model.ParameterBindingTargetType.WARP_DEFORMER);
        assertBinding(
                model.rotationDeformers().find(new DeformerId("RotationHead")).getParameterBindings(),
                dev.turboism.sdk.cubism.model.ParameterBindingTargetType.ROTATION_DEFORMER);
        assertEquals(4, fixture.document.pack.deformerRefreshCount);

        final var batch = model.parameterBindingBatch();
        batch.invert(List.of(target));
        assertEquals(
                List.of(30.0F, 0.0F, -30.0F),
                model.drawables().find(new ArtMeshId("ArtMeshFace")).getParameterBindings().get(0).points().stream()
                        .map(point -> point.value())
                        .toList());
        batch.transfer(new dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan(
                new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX"),
                new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleY"),
                List.of(target),
                true));
        final var transferred =
                model.drawables().find(new ArtMeshId("ArtMeshFace")).getParameterBindings();
        assertEquals("ParamAngleY", transferred.get(0).parameterId().value());
        assertEquals(
                List.of(-30.0F, 0.0F, 30.0F),
                transferred.get(0).points().stream().map(point -> point.value()).toList());
        assertEquals(14, fixture.document.editMode.edits.size());

        operations.unbind(rotationTarget);
        final int editsBeforeEmptyInversion = fixture.document.editMode.edits.size();
        batch.invert(List.of(rotationTarget));
        assertEquals(editsBeforeEmptyInversion, fixture.document.editMode.edits.size());
    }

    private static dev.turboism.sdk.cubism.model.ParameterBindingPoint point(final String id, final float value) {
        return new dev.turboism.sdk.cubism.model.ParameterBindingPoint(
                new dev.turboism.sdk.cubism.id.ParameterBindingPointId(id), value);
    }

    private static <T> T edtCall(final java.util.concurrent.Callable<T> task) {
        final java.util.concurrent.atomic.AtomicReference<T> ref = new java.util.concurrent.atomic.AtomicReference<>();
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                try {
                    ref.set(task.call());
                } catch (RuntimeException | Error failure) {
                    throw failure;
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            });
        } catch (java.lang.reflect.InvocationTargetException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException exception) throw exception;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure);
        }
        return ref.get();
    }

    private static void assertBinding(
            final List<dev.turboism.sdk.cubism.model.ParameterBinding> bindings,
            final dev.turboism.sdk.cubism.model.ParameterBindingTargetType targetType) {
        assertEquals(1, bindings.size());
        final var binding = bindings.get(0);
        assertEquals(targetType, binding.target().type());
        assertEquals("ParamAngleX", binding.parameterId().value());
        assertEquals(dev.turboism.sdk.cubism.model.ParameterBindingFamily.KEYFORM_GRID, binding.family());
        assertEquals(
                List.of(-30.0F, 0.0F, 30.0F),
                binding.points().stream().map(point -> point.value()).toList());
        assertEquals(
                List.of("ParamAngleX:0", "ParamAngleX:1", "ParamAngleX:2"),
                binding.points().stream().map(point -> point.id().value()).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void sameIdSourceReplacementMakesReferencesStale(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version), "session-a").active();
        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
        final var warp = model.warpDeformers().find(new DeformerId("WarpFace"));
        final var rotation = model.rotationDeformers().find(new DeformerId("RotationHead"));
        final var glue = model.glues().find(new GlueId("GlueFace"));

        fixture.replaceAllWithSameIds();

        assertThrows(IllegalStateException.class, mesh::name);
        assertThrows(IllegalStateException.class, warp::grid);
        assertThrows(IllegalStateException.class, rotation::form);
        assertThrows(IllegalStateException.class, glue::id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void staleParameterBindingBatchOperationsFailBeforeOpeningAnEdit(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();
        final var batch = model.parameterBindingBatch();
        final var target = dev.turboism.sdk.cubism.model.ParameterBindingTarget.artMesh(new ArtMeshId("ArtMeshFace"));

        fixture.replaceAllWithSameIds();

        assertThrows(IllegalStateException.class, () -> batch.invert(List.of(target)));
        assertEquals(0, fixture.document.editMode.edits.size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void writesScalarAuthoringStateWithOneUndoDirtyAndRefresh(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();
        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
        final var warp = model.warpDeformers().find(new DeformerId("WarpFace"));
        final var rotation = model.rotationDeformers().find(new DeformerId("RotationHead"));

        mesh.setOpacity(0.5F);
        mesh.setVisible(false);
        mesh.setLocked(true);
        warp.setOpacity(0.6F);
        rotation.setBaseAngle(45.0F);

        assertEquals(0.5F, fixture.mesh().form.opacity);
        assertFalse(fixture.meshSource().visible);
        assertTrue(fixture.meshSource().locked);
        assertEquals(0.6F, fixture.warp().form.opacity);
        assertEquals(45.0F, fixture.rotationSource().baseAngle);
        assertEquals(5, fixture.document.editMode.edits.size());
        assertEquals(5, fixture.source.updateCount);
        assertEquals(3, fixture.document.pack.partRefreshCount);
        assertEquals(2, fixture.document.pack.deformerRefreshCount);
        assertEquals(5, fixture.document.pack.repaintCount);
        assertTrue(fixture.document.dirty);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void writeCapabilityIsIndependentFromReadAndNoChangeSkipsMutation(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var readonlyModel = new EditorBackedCubismModelAccess(resolver(version, false), "session-a").active();
        final var readonlyMesh = readonlyModel.drawables().find(new ArtMeshId("ArtMeshFace"));
        assertThrows(UnsupportedOperationException.class, () -> readonlyMesh.setOpacity(0.5F));
        assertEquals(0, fixture.document.editMode.edits.size());

        final var writableModel = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();
        final var mesh = writableModel.drawables().find(new ArtMeshId("ArtMeshFace"));
        mesh.setOpacity(0.75F);
        assertEquals(0, fixture.document.editMode.edits.size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void replacesCompleteAuthoringSnapshotsAtomically(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();
        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
        final var warp = model.warpDeformers().find(new DeformerId("WarpFace"));
        final var rotation = model.rotationDeformers().find(new DeformerId("RotationHead"));

        final ArtMeshGeometry meshGeometry = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(2, 0), new Point2(0, 2)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1)),
                List.of(0, 2, 1));
        final WarpGrid warpGrid = new WarpGrid(
                1, 1, true, List.of(new Point2(0, 0), new Point2(2, 0), new Point2(0, 2), new Point2(2, 2)));
        final RotationDeformerForm rotationForm = new RotationDeformerForm(25.0F, 4.0F, 5.0F, 1.5F, false, true);

        mesh.replaceGeometry(meshGeometry);
        warp.replaceGrid(warpGrid);
        rotation.replaceForm(rotationForm);

        assertEquals(
                List.of(new Point2(0, 0), new Point2(2, 0), new Point2(0, 2)),
                mesh.geometry().positions());
        assertEquals(List.of(0, 2, 1), mesh.geometry().triangleIndices());
        assertEquals(warpGrid, warp.grid());
        assertEquals(rotationForm, rotation.form());
        assertEquals(3, fixture.document.editMode.edits.size());
        assertEquals(3, fixture.source.updateCount);

        mesh.replaceGeometry(meshGeometry);
        warp.replaceGrid(warpGrid);
        rotation.replaceForm(rotationForm);
        assertEquals(3, fixture.document.editMode.edits.size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void rollsBackCompleteSnapshotsWhenALaterHostSetterFails(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();
        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
        final var warp = model.warpDeformers().find(new DeformerId("WarpFace"));
        final var rotation = model.rotationDeformers().find(new DeformerId("RotationHead"));
        final ArtMeshGeometry originalMesh = mesh.geometry();
        final WarpGrid originalWarp = warp.grid();
        final RotationDeformerForm originalRotation = rotation.form();

        fixture.failures.failOn(4);
        final ArtMeshGeometry changedMesh = new ArtMeshGeometry(
                List.of(new Point2(4, 5), new Point2(2, 0), new Point2(0, 2)),
                List.of(new Point2(0.2F, 0.3F), new Point2(0.8F, 0.3F), new Point2(0.2F, 0.9F)),
                List.of(0, 2, 1));
        assertThrows(RuntimeException.class, () -> mesh.replaceGeometry(changedMesh));
        assertEquals(originalMesh, mesh.geometry());
        assertAbortedWithoutPublishedEffects(fixture);

        fixture.resetPublishedEffects();
        fixture.failures.failOn(4);
        final WarpGrid changedWarp = new WarpGrid(
                1,
                1,
                !originalWarp.quadTransform(),
                List.of(new Point2(0, 0), new Point2(2, 0), new Point2(0, 2), new Point2(2, 2)));
        assertThrows(RuntimeException.class, () -> warp.replaceGrid(changedWarp));
        assertEquals(originalWarp, warp.grid());
        assertCoordinatorRollbackRepublishesRestoredState(fixture);

        fixture.resetPublishedEffects();
        fixture.failures.failOn(4);
        assertThrows(
                RuntimeException.class,
                () -> rotation.replaceForm(new RotationDeformerForm(
                        22.0F, 8.0F, 9.0F, 1.5F, !originalRotation.reflectedX(), !originalRotation.reflectedY())));
        assertEquals(originalRotation, rotation.form());
        assertCoordinatorRollbackRepublishesRestoredState(fixture);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void pointInfoVertexMoveProjectsOntoGeometryReplacement(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version, true), "session-a").active();
        final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
        final ArtMeshSource source = fixture.meshSource();
        final ArtMeshForm form = fixture.mesh().form;

        // Absolute single-vertex move (PointInfo slider sets X/Y of the selected vertex).
        mesh.replaceGeometry(mesh.geometry().withVertexPosition(1, 2.0F, 3.0F));
        assertEquals(new Point2(2.0F, 3.0F), mesh.geometry().positions().get(1));
        assertArrayEquals(new float[] {0, 0, 2, 3, 0, 1}, form.positions());
        assertArrayEquals(new float[] {0, 0, 2, 3, 0, 1}, source.sourcePositions);
        assertArrayEquals(new float[] {0, 0, 1, 0, 0, 1}, source.sourceUvs);
        assertArrayEquals(new int[] {0, 1, 2}, source.sourceIndices);
        assertEquals(1, fixture.document.editMode.edits.size());
        assertTrue(fixture.document.dirty);

        // Relative move (PointInfo +/-delta buttons) — delta applied against the current position.
        final Point2 current = mesh.geometry().positions().get(1);
        mesh.replaceGeometry(mesh.geometry().withVertexPosition(1, current.x() + 0.5F, current.y() - 1.0F));
        assertEquals(new Point2(2.5F, 2.0F), mesh.geometry().positions().get(1));
        assertEquals(2, fixture.document.editMode.edits.size());

        // Multi-selection move (several selected vertices committed as one edit).
        mesh.replaceGeometry(mesh.geometry().withVertexPosition(0, 4.0F, 4.0F).withVertexPosition(2, 5.0F, 5.0F));
        assertEquals(new Point2(4.0F, 4.0F), mesh.geometry().positions().get(0));
        assertEquals(new Point2(5.0F, 5.0F), mesh.geometry().positions().get(2));
        assertEquals(3, fixture.document.editMode.edits.size());
        assertEquals(3, fixture.source.updateCount);

        // No-op when the geometry is unchanged (no edit, no instance update).
        mesh.replaceGeometry(mesh.geometry());
        assertEquals(3, fixture.document.editMode.edits.size());
        assertEquals(3, fixture.source.updateCount);
    }

    /**
     * A verified coordinator contribution re-publishes the state its compensation restored: one
     * instance re-evaluation plus the deformer palette and the canvas. It still commits no history
     * entry and no dirty mark, which is what the rollback contract requires.
     */
    private static void assertCoordinatorRollbackRepublishesRestoredState(final Fixture fixture) {
        assertEquals(0, fixture.document.editMode.edits.size());
        assertFalse(fixture.document.dirty);
        assertEquals(1, fixture.source.updateCount);
        assertEquals(1, fixture.document.pack.deformerRefreshCount);
        assertEquals(1, fixture.document.pack.repaintCount);
    }

    private static void assertAbortedWithoutPublishedEffects(final Fixture fixture) {
        assertEquals(0, fixture.document.editMode.edits.size());
        assertFalse(fixture.document.dirty);
        assertEquals(0, fixture.source.updateCount);
        assertEquals(0, fixture.document.pack.partRefreshCount);
        assertEquals(0, fixture.document.pack.deformerRefreshCount);
        assertEquals(0, fixture.document.pack.repaintCount);
    }

    private static VerifiedMemberResolver resolver(final String version) {
        return resolver(version, false);
    }

    private static VerifiedMemberResolver resolver(final String version, final boolean includeWrite) {
        return resolver(version, includeWrite, false);
    }

    private static VerifiedMemberResolver resolver(
            final String version, final boolean includeWrite, final boolean includeMorph) {
        final java.util.ArrayList<StaticSelector> aliases = new java.util.ArrayList<>(selectors());
        final java.util.Set<String> capabilities = capabilities(includeWrite, includeMorph);
        if (includeWrite) {
            // Every migrated write runs the authoring envelope, which verifies the native history
            // snapshot around the edit it opens.
            aliases.addAll(historySelectors());
            capabilities.add("cubism.editor-history.read");
        }
        return TestVerifiedResolvers.create(
                version,
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                aliases,
                Host.class.getClassLoader());
    }

    /**
     * Resolver for the migrated parameter-binding batch writes: the authoring envelope verifies the
     * native history snapshot, so these cases need the undo-manager projection in addition to the
     * batch capability row.
     */
    private static VerifiedMemberResolver bindingBatchResolver(final String version) {
        final java.util.ArrayList<StaticSelector> aliases = new java.util.ArrayList<>(selectors());
        aliases.addAll(historySelectors());
        // The folded parameter-binding write reads its postcondition back through the stored
        // authoring snapshot, so the resolver must carry the snapshot's semantic projection.
        aliases.addAll(authoringReadSelectors());
        // The folded parameter-binding write reads its postcondition back through the stored
        // authoring snapshot, so these cases need the detached authoring-read capability rows.
        final java.util.Set<String> readCapabilities = new java.util.HashSet<>(
                dev.turboism.mapping.verification.selector.EditorArtMeshAuthoringReadSelectorContract.CAPABILITY_IDS);
        readCapabilities.addAll(
                dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract.CAPABILITY_IDS);
        readCapabilities.addAll(
                dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract.CAPABILITY_IDS);
        final var capabilities = capabilities(true, false);
        capabilities.addAll(readCapabilities);
        capabilities.add(
                dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract.CAPABILITY_ID);
        return TestVerifiedResolvers.create(
                version,
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                aliases,
                Host.class.getClassLoader());
    }

    /**
     * The stored-authoring semantic projection the folded write's postcondition readback walks.
     * The fixture's grid emulation carries no per-form rows, so the row-level selectors are bound
     * to the fail-fast member: they are authorized (the reviewed contract requires them) but a
     * read that ever reaches one is a fixture bug.
     */
    private static List<StaticSelector> authoringReadSelectors() {
        return List.of(
                method(
                        "cubism.editor-model.art-mesh-source.keyforms",
                        EditorObjectReadTestFixtures.ArtMeshSource.class,
                        "keyforms",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.deformer-source.guid",
                        EditorObjectReadTestFixtures.ObjectSource.class,
                        "guid",
                        desc(EditorObjectReadTestFixtures.Id.class)),
                method(
                        "cubism.editor-model.warp-source.keyforms",
                        EditorObjectReadTestFixtures.WarpSource.class,
                        "keyforms",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.rotation-source.keyforms",
                        EditorObjectReadTestFixtures.RotationSource.class,
                        "keyforms",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.form.guid",
                        EditorObjectReadTestFixtures.Form.class,
                        "guid",
                        desc(EditorObjectReadTestFixtures.Id.class)),
                method(
                        "cubism.editor-history.semantic.keyform-binding.parameter",
                        EditorObjectReadTestFixtures.KeyformBinding.class,
                        "parameter",
                        desc(EditorObjectReadTestFixtures.ParameterSource.class)),
                method(
                        "cubism.editor-model.parameter-source.default",
                        EditorObjectReadTestFixtures.ParameterSource.class,
                        "defaultValue",
                        "()F"),
                method(
                        "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
                        EditorObjectReadTestFixtures.KeyformGrid.class,
                        "formsForGuid",
                        "(L" + internal(EditorObjectReadTestFixtures.Id.class) + ";)Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.keyform-on-grid.access-key",
                        EditorObjectReadTestFixtures.KeyformGrid.class,
                        "unexpected",
                        desc(EditorObjectReadTestFixtures.KeyformGrid.class)),
                method(
                        "cubism.editor-history.semantic.keyform-access-key.coordinates",
                        EditorObjectReadTestFixtures.KeyformGrid.class,
                        "unexpected",
                        desc(EditorObjectReadTestFixtures.KeyformGrid.class)),
                method(
                        "cubism.editor-history.semantic.key-on-parameter.binding",
                        EditorObjectReadTestFixtures.KeyformGrid.class,
                        "unexpected",
                        desc(EditorObjectReadTestFixtures.KeyformGrid.class)),
                method(
                        "cubism.editor-history.semantic.key-on-parameter.value",
                        EditorObjectReadTestFixtures.KeyformGrid.class,
                        "unexpected",
                        desc(EditorObjectReadTestFixtures.KeyformGrid.class)));
    }

    /** Native Undo-history projection shared by the authoring-envelope write paths. */
    private static List<StaticSelector> historySelectors() {
        return List.of(
                method(
                        "cubism.editor-history.document.undo-manager",
                        Document.class,
                        "undoManager",
                        desc(GridHistoryManager.class)),
                StaticSelector.classSelector("cubism.editor-history.manager.class", internal(GridHistoryManager.class)),
                method(
                        "cubism.editor-history.manager.entries",
                        GridHistoryManager.class,
                        "entries",
                        "()Ljava/util/List;"),
                method("cubism.editor-history.manager.position", GridHistoryManager.class, "position", "()I"),
                method(
                        "cubism.editor-history.manager.can-undo",
                        GridHistoryManager.class,
                        "canUndo",
                        "()Ljava/lang/Boolean;"),
                method(
                        "cubism.editor-history.manager.can-redo",
                        GridHistoryManager.class,
                        "canRedo",
                        "()Ljava/lang/Boolean;"),
                StaticSelector.classSelector("cubism.editor-history.entry.class", internal(GroupUndo.class)),
                method(
                        "cubism.editor-history.entry.presentation-name",
                        GroupUndo.class,
                        "presentationName",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-history.entry.significant",
                        GroupUndo.class,
                        "significant",
                        "()Ljava/lang/Boolean;"),
                // The authoring envelope's rollback rewinds the root edit through this member.
                method("cubism.editor-model.undo.group-undo", GroupUndo.class, "groupUndo", "()V"));
    }

    private static java.util.HashSet<String> capabilities(final boolean includeWrite, final boolean includeMorph) {
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        capabilities.add(EditorObjectReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorObjectReadSelectorContract.TEXTURE_PIXELS_CAPABILITY_ID);
        capabilities.add(EditorClipMaskReadSelectorContract.CAPABILITY_ID);
        capabilities.add(
                dev.turboism.mapping.verification.selector.EditorParameterBindingReadSelectorContract.CAPABILITY_ID);
        if (includeWrite) {
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract
                            .ART_MESH_CAPABILITY_ID);
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract.WARP_CAPABILITY_ID);
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract
                            .ROTATION_CAPABILITY_ID);
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorParameterBindingWriteSelectorContract
                            .ART_MESH_CAPABILITY_ID);
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorParameterBindingWriteSelectorContract
                            .WARP_CAPABILITY_ID);
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorParameterBindingWriteSelectorContract
                            .ROTATION_CAPABILITY_ID);
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorParameterBindingBatchWriteSelectorContract
                            .INVERT_CAPABILITY_ID);
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorParameterBindingBatchWriteSelectorContract
                            .TRANSFER_CAPABILITY_ID);
            capabilities.add(EditorObjectWriteSelectorContract.CLIP_MASK_CAPABILITY_ID);
            // The migrated parameter-binding batch writes run through the authoring envelope.
            capabilities.add("cubism.editor-history.read");
        }
        if (includeMorph) {
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorMorphTargetSelectorContract.READ_CAPABILITY_ID);
        }
        return capabilities;
    }

    @Test
    void calculatedSnapshotUsesLiveInstanceAndDispatchesWithoutEditingOrRefreshing() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var all = new java.util.ArrayList<>(selectors());
        all.addAll(List.of(
                method(
                        "cubism.editor-model.art-mesh.calculated-form",
                        ArtMesh.class,
                        "calculatedForm",
                        desc(ArtMeshForm.class)),
                method(
                        "cubism.editor-model.art-mesh.interpolated-form",
                        ArtMesh.class,
                        "calculatedForm",
                        desc(ArtMeshForm.class)),
                method("cubism.editor-model.drawable-form.coord-type", ArtMeshForm.class, "coordType", desc(Id.class)),
                method("cubism.editor-model.coord-type.label", Id.class, "value", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.model.last-updated-parameter-set",
                        Model.class,
                        "consumed",
                        desc(ParameterSet.class)),
                method("cubism.editor-model.model.last-updated-time", Model.class, "passTime", "()J"),
                method("cubism.editor-model.parameter-set.update-version", ParameterSet.class, "version", "()I"),
                method("cubism.editor-model.parameter.value", Parameter.class, "value", "()F")));
        final var resolver = TestVerifiedResolvers.create(
                "5.3.02",
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(
                        EditorObjectReadSelectorContract.CAPABILITY_ID,
                        dev.turboism.mapping.verification.selector.EditorArtMeshEvaluationReadSelectorContract
                                .CAPABILITY_ID),
                all,
                Host.class.getClassLoader());
        final boolean[] sampling = {false};
        final var access = new EditorObjectReadAccess(
                resolver,
                (identity, model) -> {
                    if (sampling[0]) assertTrue(javax.swing.SwingUtilities.isEventDispatchThread());
                },
                new EditorMorphTargetAccess(resolver, (identity, model) -> {}),
                null);
        final var mesh = access.drawables("session-a", fixture.source, fixture.source.model)
                .find(new ArtMeshId("ArtMeshFace"));
        fixture.mesh().calculated.positions = new float[] {12, 13, 14, 15, 16, 17};
        fixture.resetPublishedEffects();
        sampling[0] = true;
        final var result = mesh.evaluationSnapshot();
        assertEquals(
                12F, result.calculatedForm().orElseThrow().positions().get(0).x());
        assertEquals("Canvas", result.calculatedForm().orElseThrow().coordinateType());
        assertEquals(0F, fixture.mesh().form.positions[0], "stored current form unchanged");
        assertEquals(result, mesh.evaluationSnapshot());
        assertTrue(fixture.document.editMode.edits.isEmpty());
        assertFalse(fixture.document.dirty);
        assertEquals(0, fixture.source.updateCount);
        assertEquals(0, fixture.document.pack.repaintCount);
        fixture.source.model.artMeshes.clear();
        assertThrows(IllegalStateException.class, mesh::evaluationSnapshot);
        assertEquals(
                12F, result.calculatedForm().orElseThrow().positions().get(0).x());
    }

    @Test
    void textureIndexStaysOnTheEvaluatedJoinRatherThanReadingTheEditorTextureChain() {
        // The model-image table position is not the Core render texture index — verified
        // 5.3.02 classfiles expose a second (atlas-region) input kind, and no evidence
        // equates the authoring list order with render or export page order. The getter
        // must stay on the evaluated join and report unavailability instead of
        // silently substituting the editor binding chain.
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final TexImage image = new TexImage("image-a");
        fixture.source.textureManager.all.add(image);
        final TexExt extension = new TexExt();
        final TexInput input = new TexInput(image);
        extension.inputs.add(input);
        extension.current = input;
        fixture.meshSource().textureInputExtension = extension;
        final var resolver = textureResolver(true);
        final var access = new EditorObjectReadAccess(
                resolver,
                (identity, model) -> {},
                new EditorMorphTargetAccess(resolver, (identity, model) -> {}),
                null);
        final var mesh = access.drawables("session-a", fixture.source, fixture.source.model)
                .find(new ArtMeshId("ArtMeshFace"));
        final IllegalStateException failure = assertThrows(IllegalStateException.class, mesh::textureIndex);
        assertTrue(failure.getMessage().contains("Core evaluated data is unavailable"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.2.03", "5.3.02", "5.3.04"})
    void texturePixelsReadsTheCurrentInputRaster(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var mesh = texturePixelMesh(version, fixture);

        assertTrue(mesh.texturePixels().isEmpty(), "an ArtMesh without a texture input must degrade to empty");

        final int[] argb = {0xFF000000, 0x80FF0000, 0, 0, 0xFF00FF00, 0xFF0000FF, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        fixture.meshSource().textureInputExtension =
                new PixelTexExtension(new PixelTexInput(new PixelCachedImage(4, 4, argb)));

        final var pixels = mesh.texturePixels().orElseThrow();
        assertEquals(4, pixels.width());
        assertEquals(4, pixels.height());
        assertArrayEquals(argb, pixels.argb());
        assertArrayEquals(argb, mesh.textureThumbnail().orElseThrow().argb());
    }

    @Test
    void samplesOnlyTheVisibleUvRegionWithinTheThumbnailBudget() {
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var thumbnail = ObjectPackageTestBridge.sampleThumbnail(
                        8192, 8192, new float[] {0.5F, 0, 1, 0.25F}, new double[] {8192, 0, 0, 0, 8192, 0}, (x, y) -> {
                            assertTrue(x >= 4096 && y < 2048);
                            return reads.incrementAndGet();
                        })
                .orElseThrow();
        assertEquals(32, thumbnail.width());
        assertEquals(16, thumbnail.height());
        assertEquals(512, reads.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0.00", "5.2.03", "5.3.02", "5.3.04"})
    void texturePixelsInvertsTheRawToCachedTransform(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var mesh = texturePixelMesh(version, fixture);

        // The cached canvas is padded: content occupies the leading 0.75 x 0.5 of uv space, so a
        // uv must scale up by 4 / 0.75 and 4 / 0.5 to reach the same raster pixel.
        fixture.meshSource().textureInputExtension = new PixelTexExtension(
                new PixelTexInput(new PixelCachedImage(4, 4, new int[16], new PixelCAffine().scale(0.75F, 0.5F))));

        final var pixels = mesh.texturePixels().orElseThrow();
        final double[] point = new double[2];
        pixels.uvToPixel(0.75, 0.5, point);
        assertEquals(4.0, point[0], 1.0e-6);
        assertEquals(4.0, point[1], 1.0e-6);
        pixels.uvToPixel(0.0, 0.0, point);
        assertEquals(0.0, point[0], 1.0e-6);
        assertEquals(0.0, point[1], 1.0e-6);
        assertEquals(4.0 / 0.75, pixels.uvToPixel()[0], 1.0e-6);
        assertEquals(4.0 / 0.5, pixels.uvToPixel()[4], 1.0e-6);
    }

    @Test
    void texturePixelsRefusesAnOversizeRaster() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var mesh = texturePixelMesh("5.3.02", fixture);
        final int oversize = dev.turboism.sdk.cubism.model.CubismRenderedPixels.MAX_PIXELS + 1;
        fixture.meshSource().textureInputExtension =
                new PixelTexExtension(new PixelTexInput(new PixelCachedImage(oversize, 1, new int[0])));

        assertTrue(mesh.texturePixels().isEmpty(), "an oversize raster must be refused, not allocated");
    }

    @Test
    void texturePixelsDegradesWhenTheReviewedRecordOmitsTheCapability() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        fixture.meshSource().textureInputExtension =
                new PixelTexExtension(new PixelTexInput(new PixelCachedImage(2, 2, new int[4])));
        final var resolver = TestVerifiedResolvers.create(
                "5.3.02",
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(EditorObjectReadSelectorContract.CAPABILITY_ID),
                texturePixelResolvers(),
                Host.class.getClassLoader());
        final var access = new EditorObjectReadAccess(
                resolver,
                (identity, model) -> {},
                new EditorMorphTargetAccess(resolver, (identity, model) -> {}),
                null);
        final var mesh = access.drawables("session-a", fixture.source, fixture.source.model)
                .find(new ArtMeshId("ArtMeshFace"));

        assertTrue(mesh.texturePixels().isEmpty(), "an unadmitted capability must fail closed to empty");
    }

    @Test
    void readSnapshotScopeDropsDrawableArtPathAndGlueListScansToConstantCount() {
        final int meshCount = 200;
        final int deformerCount = 100;
        final int artPathCount = 200;
        final int glueCount = 50;
        final Fixture fixture = largeModelFixture(meshCount, deformerCount, artPathCount, glueCount);
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolverWithArtPaths("5.3.02"), "session-bench").active();

        // Baseline: outside any read-snapshot scope (mirrors pre-change behavior).
        fixture.resetCollectionCalls();
        final long unscopedDrawablesStart = System.nanoTime();
        final List<String> unscopedDrawables = projectAllDrawables(model);
        final long unscopedDrawablesNanos = System.nanoTime() - unscopedDrawablesStart;
        final int unscopedDrawableMeshScans = fixture.source.allArtMeshesCalls;
        final int unscopedDrawableDeformerScans = fixture.source.allDeformersCalls;

        fixture.resetCollectionCalls();
        final long unscopedArtPathsStart = System.nanoTime();
        final List<String> unscopedArtPaths = projectAllArtPaths(model);
        final long unscopedArtPathsNanos = System.nanoTime() - unscopedArtPathsStart;
        final int unscopedArtPathScans = fixture.source.allArtPathsCalls;
        final int unscopedArtPathDeformerScans = fixture.source.allDeformersCalls;

        fixture.resetCollectionCalls();
        final List<String> unscopedGlues = projectAllGlues(model);
        final int unscopedGlueScans = fixture.source.allGluesCalls;
        final int unscopedGlueMeshScans = fixture.source.allArtMeshesCalls;

        assertEquals(meshCount, unscopedDrawables.size());
        assertEquals(artPathCount, unscopedArtPaths.size());
        assertEquals(glueCount, unscopedGlues.size());
        assertTrue(unscopedDrawableMeshScans > meshCount, "unscoped drawable projection should scan per getter");
        assertTrue(unscopedArtPathScans > artPathCount, "unscoped ArtPath projection should scan per getter");
        assertTrue(unscopedGlueScans > glueCount, "unscoped Glue projection should scan per getter");

        // Scoped via HostReadEpoch (mirrors RuntimeUiScheduler / MCP UI-thread execution).
        final List<String> epochDrawables;
        final long scopedDrawablesNanos;
        fixture.resetCollectionCalls();
        HostReadEpoch.enter();
        try {
            final long start = System.nanoTime();
            epochDrawables = projectAllDrawables(model);
            scopedDrawablesNanos = System.nanoTime() - start;
        } finally {
            HostReadEpoch.exit();
        }
        assertEquals(1, fixture.source.allArtMeshesCalls);
        assertEquals(1, fixture.source.model.allArtMeshesCalls);
        assertEquals(1, fixture.source.allDeformersCalls);
        assertEquals(1, fixture.source.model.allDeformersCalls);
        assertEquals(unscopedDrawables, epochDrawables);

        final List<String> epochArtPaths;
        final long scopedArtPathsNanos;
        fixture.resetCollectionCalls();
        HostReadEpoch.enter();
        try {
            final long start = System.nanoTime();
            epochArtPaths = projectAllArtPaths(model);
            scopedArtPathsNanos = System.nanoTime() - start;
        } finally {
            HostReadEpoch.exit();
        }
        assertEquals(1, fixture.source.allArtPathsCalls);
        assertEquals(1, fixture.source.allDeformersCalls);
        assertEquals(1, fixture.source.model.allDeformersCalls);
        assertEquals(0, fixture.source.allArtMeshesCalls);
        assertEquals(unscopedArtPaths, epochArtPaths);

        final List<String> epochGlues;
        fixture.resetCollectionCalls();
        HostReadEpoch.enter();
        try {
            epochGlues = projectAllGlues(model);
        } finally {
            HostReadEpoch.exit();
        }
        assertEquals(1, fixture.source.allGluesCalls);
        assertEquals(1, fixture.source.allArtMeshesCalls);
        assertEquals(1, fixture.source.model.allArtMeshesCalls);
        assertEquals(unscopedGlues, epochGlues);

        // Explicit openReadSnapshotScope() provides the same O(1) scan guarantee.
        final var resolver = resolverWithArtPaths("5.3.02");
        final var readAccess = new EditorObjectReadAccess(
                resolver, (id, m) -> {}, new EditorMorphTargetAccess(resolver, (id, m) -> {}), null);
        fixture.resetCollectionCalls();
        final List<String> explicitDrawables;
        try (var ignored = readAccess.openReadSnapshotScope()) {
            explicitDrawables =
                    readAccess.drawables("session-explicit", fixture.source, fixture.source.model).all().stream()
                            .map(EditorObjectReadAccessTest::projectDrawable)
                            .toList();
        }
        assertEquals(1, fixture.source.allArtMeshesCalls);
        assertEquals(1, fixture.source.model.allArtMeshesCalls);
        assertEquals(1, fixture.source.allDeformersCalls);
        assertEquals(1, fixture.source.model.allDeformersCalls);
        assertEquals(unscopedDrawables, explicitDrawables);

        System.out.printf(
                "ReadSnapshotScope benchmark (M=%d, D=%d, A=%d, G=%d): "
                        + "drawables all-art-meshes %d->1, all-deformers %d->1 (%.2fms->%.2fms); "
                        + "artPaths all-art-paths %d->1, all-deformers %d->1 (%.2fms->%.2fms); "
                        + "glues all-glues %d->1, all-art-meshes %d->1%n",
                meshCount,
                deformerCount,
                artPathCount,
                glueCount,
                unscopedDrawableMeshScans,
                unscopedDrawableDeformerScans,
                unscopedDrawablesNanos / 1_000_000.0,
                scopedDrawablesNanos / 1_000_000.0,
                unscopedArtPathScans,
                unscopedArtPathDeformerScans,
                unscopedArtPathsNanos / 1_000_000.0,
                scopedArtPathsNanos / 1_000_000.0,
                unscopedGlueScans,
                unscopedGlueMeshScans);
    }

    @Test
    void maskIdsShortCircuitsEmptyClipGuidListWithoutScanningArtMeshes() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var resolver = resolver("5.3.02", false);
        final var core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);

        // Direct maskIds on an unmasked ArtMesh must return empty without scanning all-art-meshes.
        fixture.resetCollectionCalls();
        assertEquals(List.of(), core.maskIds("session-a", fixture.source, fixture.source.model, fixture.maskSource()));
        assertEquals(0, fixture.source.allArtMeshesCalls);
        assertEquals(0, fixture.source.model.allArtMeshesCalls);

        // Inside a HostReadEpoch, masked ArtMesh resolves mask IDs and reuses cached GUID map.
        fixture.resetCollectionCalls();
        HostReadEpoch.enter();
        try {
            assertEquals(
                    List.of(), core.maskIds("session-a", fixture.source, fixture.source.model, fixture.maskSource()));
            assertEquals(0, fixture.source.allArtMeshesCalls);
            assertEquals(
                    List.of(new ArtMeshId("ArtMeshMask")),
                    core.maskIds("session-a", fixture.source, fixture.source.model, fixture.meshSource()));
            assertEquals(1, fixture.source.allArtMeshesCalls);
            assertEquals(
                    List.of(new ArtMeshId("ArtMeshMask")),
                    core.maskIds("session-a", fixture.source, fixture.source.model, fixture.meshSource()));
            assertEquals(1, fixture.source.allArtMeshesCalls);
        } finally {
            HostReadEpoch.exit();
        }
    }

    @Test
    void writeMutationDuringOpenReadScopeInvalidatesSnapshotAndEnforcesStaleHandle() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver("5.3.02", true), "session-a").active();

        HostReadEpoch.enter();
        try {
            final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
            assertEquals("Face Mesh", mesh.name());
            assertTrue(mesh.visible());

            // Perform a write through the editor write path, then simulate structural removal
            // within the same open read scope.
            mesh.setVisible(false);
            assertFalse(mesh.visible());

            // Simulate a host-side update that removes ArtMeshFace while the scope stays open.
            fixture.source.evaluate = () -> {
                fixture.source.artMeshSources.remove(0);
                fixture.source.model.artMeshes.remove(0);
            };
            model.update();

            assertThrows(IllegalStateException.class, mesh::name);
        } finally {
            HostReadEpoch.exit();
        }
    }

    @Test
    void explicitReadSnapshotScopeInvalidatesOnHostWriteAndNeverLeaksAcrossBindings() {
        final Fixture first = new Fixture();
        final Fixture second = new Fixture();
        final var resolver = resolver("5.3.02", true);
        final var readAccess = new EditorObjectReadAccess(
                resolver, (id, m) -> {}, new EditorMorphTargetAccess(resolver, (id, m) -> {}), null);

        final var firstMesh = readAccess
                .drawables("session-a", first.source, first.source.model)
                .find(new ArtMeshId("ArtMeshFace"));
        final var secondMesh = readAccess
                .drawables("session-a", second.source, second.source.model)
                .find(new ArtMeshId("ArtMeshFace"));

        first.resetCollectionCalls();
        second.resetCollectionCalls();
        try (var ignored = readAccess.openReadSnapshotScope()) {
            assertEquals("Face Mesh", firstMesh.name());
            assertEquals(1, first.source.allArtMeshesCalls);

            // Reading a different model binding in the same scope must not reuse the first snapshot.
            assertEquals("Face Mesh", secondMesh.name());
            assertEquals(1, second.source.allArtMeshesCalls);

            // Host write invalidates the explicit scope immediately.
            first.source.artMeshSources.remove(0);
            first.source.model.artMeshes.remove(0);
            HostReadEpoch.noteHostWrite();
            assertThrows(IllegalStateException.class, firstMesh::name);
        }

        // After closing the scope, reads observe live collections without caching.
        second.resetCollectionCalls();
        assertEquals("Face Mesh", secondMesh.name());
        assertEquals("Face Mesh", secondMesh.name());
        assertEquals(2, second.source.allArtMeshesCalls);
    }

    @Test
    void publicModelOpenReadScopeReducesScansToOnePerFamilyAndSupportsNesting() {
        final int meshCount = 240;
        final int deformerCount = 80;
        final int artPathCount = 48;
        final int glueCount = 32;
        final Fixture fixture = largeModelFixture(meshCount, deformerCount, artPathCount, glueCount);
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolverWithArtPaths("5.3.02"), "session-scope").active();

        // Unscoped baseline.
        fixture.resetCollectionCalls();
        final long unscopedStart = System.nanoTime();
        final List<String> unscopedDrawables = projectAllDrawables(model);
        final List<String> unscopedArtPaths = projectAllArtPaths(model);
        final List<String> unscopedGlues = projectAllGlues(model);
        final long unscopedNanos = System.nanoTime() - unscopedStart;
        final int unscopedMeshScans = fixture.source.allArtMeshesCalls;
        final int unscopedDeformerScans = fixture.source.allDeformersCalls;
        final int unscopedArtPathScans = fixture.source.allArtPathsCalls;
        final int unscopedGlueScans = fixture.source.allGluesCalls;

        assertTrue(unscopedMeshScans > meshCount, "unscoped drawables should scan per getter");
        assertTrue(unscopedDeformerScans > meshCount, "unscoped deformers should scan per getter");
        assertTrue(unscopedArtPathScans > artPathCount, "unscoped ArtPaths should scan per getter");
        assertTrue(unscopedGlueScans > glueCount, "unscoped Glues should scan per getter");

        // Scoped via public CubismModel.openReadScope() — including nested try-with-resources.
        fixture.resetCollectionCalls();
        final List<String> scopedDrawables;
        final List<String> scopedArtPaths;
        final List<String> scopedGlues;
        final long scopedNanos;
        final long scopedStart = System.nanoTime();
        try (var outer = model.openReadScope()) {
            scopedDrawables = projectAllDrawables(model);
            try (var inner = model.openReadScope()) {
                scopedArtPaths = projectAllArtPaths(model);
            }
            // Outer scope remains active after inner closes.
            scopedGlues = projectAllGlues(model);
        }
        scopedNanos = System.nanoTime() - scopedStart;

        assertEquals(1, fixture.source.allArtMeshesCalls);
        assertEquals(1, fixture.source.model.allArtMeshesCalls);
        assertEquals(1, fixture.source.allArtPathsCalls);
        assertEquals(1, fixture.source.allGluesCalls);
        // Outer and inner scopes each cache their own frame cleanly without leaking ThreadLocal state:
        // outer scans deformers once for drawables, inner scans deformers once for artPaths.
        assertEquals(2, fixture.source.allDeformersCalls);
        assertEquals(unscopedDrawables, scopedDrawables);
        assertEquals(unscopedArtPaths, scopedArtPaths);
        assertEquals(unscopedGlues, scopedGlues);

        // Single public read scope across all families executes exactly 1 scan per family.
        fixture.resetCollectionCalls();
        final long singleScopeStart = System.nanoTime();
        try (var ignored = model.openReadScope()) {
            assertEquals(unscopedDrawables, projectAllDrawables(model));
            assertEquals(unscopedArtPaths, projectAllArtPaths(model));
            assertEquals(unscopedGlues, projectAllGlues(model));
        }
        final long singleScopeNanos = System.nanoTime() - singleScopeStart;
        assertEquals(1, fixture.source.allArtMeshesCalls);
        assertEquals(1, fixture.source.model.allArtMeshesCalls);
        assertEquals(1, fixture.source.allDeformersCalls);
        assertEquals(1, fixture.source.model.allDeformersCalls);
        assertEquals(1, fixture.source.allArtPathsCalls);
        assertEquals(1, fixture.source.allGluesCalls);

        // After closing the scope, ThreadLocal state is cleared and reads are unscoped again.
        fixture.resetCollectionCalls();
        final var firstMesh = model.drawables().all().get(0);
        firstMesh.name();
        firstMesh.name();
        assertEquals(3, fixture.source.allArtMeshesCalls);

        System.out.printf(
                "CubismModel.openReadScope benchmark (M=%d, D=%d, A=%d, G=%d): "
                        + "all-art-meshes %d->1, all-deformers %d->1, all-art-paths %d->1, all-glues %d->1 "
                        + "(unscoped %.2fms -> singleScope %.2fms, nested %.2fms)%n",
                meshCount,
                deformerCount,
                artPathCount,
                glueCount,
                unscopedMeshScans,
                unscopedDeformerScans,
                unscopedArtPathScans,
                unscopedGlueScans,
                unscopedNanos / 1_000_000.0,
                singleScopeNanos / 1_000_000.0,
                scopedNanos / 1_000_000.0);
    }

    @Test
    void writeMutationDuringPublicModelOpenReadScopeInvalidatesSnapshotImmediately() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver("5.3.02", true), "session-scope-write").active();

        try (var ignored = model.openReadScope()) {
            fixture.resetCollectionCalls();
            final var mesh = model.drawables().find(new ArtMeshId("ArtMeshFace"));
            assertEquals("Face Mesh", mesh.name());
            assertTrue(mesh.visible());
            assertEquals(1, fixture.source.allArtMeshesCalls);

            // A write inside the open scope invalidates the cached snapshot immediately.
            mesh.setVisible(false);
            assertFalse(mesh.visible());
            assertTrue(
                    fixture.source.allArtMeshesCalls >= 2,
                    "write during openReadScope must invalidate cached snapshot and force a fresh host read");

            // Structural removal during the same open scope is observed immediately as stale.
            fixture.source.evaluate = () -> {
                fixture.source.artMeshSources.remove(0);
                fixture.source.model.artMeshes.remove(0);
            };
            model.update();

            assertThrows(IllegalStateException.class, mesh::name);
        }
    }

    @Test
    void deformerAndRotationDeformerFindUseReadScopeHashIndexAndInvalidateOnWrite() {
        final int deformerCount = 60;
        final Fixture fixture = largeModelFixture(4, deformerCount, 0, 0);
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver("5.3.02", true), "session-deformer-idx").active();

        // largeModelFixture starts with WarpFace (warp) and RotationHead (rotation), plus extra deformers.
        final List<String> allDeformerIds = new java.util.ArrayList<>();
        final List<String> rotationIds = new java.util.ArrayList<>();
        for (int i = 0; i < fixture.source.deformerSources.size(); i++) {
            final ObjectSource src = fixture.source.deformerSources.get(i);
            allDeformerIds.add(src.id.value());
            if (src instanceof RotationSource) {
                rotationIds.add(src.id.value());
            }
        }
        assertTrue(rotationIds.size() >= 10, "Expected multiple rotation deformers in large fixture");

        try (var ignored = model.openReadScope()) {
            fixture.resetCollectionCalls();
            fixture.resetIdReads();

            // Repeated find(id) across both deformers() and rotationDeformers() must scan host once.
            final List<dev.turboism.sdk.cubism.model.Deformer> foundDeformers = new java.util.ArrayList<>();
            for (final String id : allDeformerIds) {
                foundDeformers.add(model.deformers().find(new DeformerId(id)));
            }
            final List<dev.turboism.sdk.cubism.model.RotationDeformer> foundRotations = new java.util.ArrayList<>();
            for (final String id : rotationIds) {
                foundRotations.add(model.rotationDeformers().find(new DeformerId(id)));
            }
            assertEquals(1, fixture.source.allDeformersCalls, "ReadScope must reuse a single deformer snapshot");
            assertEquals(
                    fixture.source.deformerSources.size(),
                    fixture.idReads(),
                    "ReadScope must resolve each deformer ID only once across all find() calls");
            for (int i = 0; i < allDeformerIds.size(); i++) {
                assertEquals(allDeformerIds.get(i), foundDeformers.get(i).id().value());
            }
            for (int i = 0; i < rotationIds.size(); i++) {
                assertEquals(rotationIds.get(i), foundRotations.get(i).id().value());
            }

            // Missing ID and wrong-kind ID must still throw NoSuchElementException.
            assertThrows(
                    java.util.NoSuchElementException.class,
                    () -> model.deformers().find(new DeformerId("DeformerAbsent")));
            assertThrows(
                    java.util.NoSuchElementException.class,
                    () -> model.rotationDeformers().find(new DeformerId("WarpFace")));
            assertEquals(1, fixture.source.allDeformersCalls);

            // A write inside the scope triggers invalidateReadSnapshot() and rebuilds the index on next find().
            final var mesh = model.drawables().all().get(0);
            mesh.setVisible(false);

            final RotationSource addedRotation = new RotationSource("RotationAdded", "Added", fixture.failures);
            fixture.source.deformerSources.add(addedRotation);
            fixture.source.model.deformers.add(new Rotation(addedRotation));

            assertEquals(
                    "RotationAdded",
                    model.rotationDeformers()
                            .find(new DeformerId("RotationAdded"))
                            .id()
                            .value());
            assertTrue(
                    fixture.source.allDeformersCalls >= 2,
                    "Write invalidation must clear cached deformerRefById index and force a fresh snapshot");
        }
    }

    @Test
    void drawablesFindAndSelectUseReadScopeHashIndexAndInvalidateOnWrite() {
        final int meshCount = 60;
        final Fixture fixture = largeModelFixture(meshCount, 4, 0, 0);
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver("5.3.02", true), "session-artmesh-idx").active();

        final List<String> allMeshIds = new java.util.ArrayList<>();
        for (final ArtMeshSource src : fixture.source.artMeshSources) {
            allMeshIds.add(src.id.value());
        }

        try (var ignored = model.openReadScope()) {
            fixture.resetCollectionCalls();
            fixture.resetIdReads();

            // Repeated drawables().find(id) inside ReadScope must build the snapshot and index once.
            final List<dev.turboism.sdk.cubism.model.Drawable> found = new java.util.ArrayList<>();
            for (final String id : allMeshIds) {
                found.add(model.drawables().find(new ArtMeshId(id)));
            }
            assertEquals(1, fixture.source.allArtMeshesCalls, "ReadScope must reuse a single ArtMesh snapshot");
            assertEquals(
                    fixture.source.artMeshSources.size(),
                    fixture.idReads(),
                    "ReadScope must resolve each ArtMesh ID only once across all find() calls");
            for (int i = 0; i < allMeshIds.size(); i++) {
                assertEquals(allMeshIds.get(i), found.get(i).id().value());
            }

            // Missing ID must still throw NoSuchElementException with exact message without rescanning.
            final var missingFind = assertThrows(
                    java.util.NoSuchElementException.class,
                    () -> model.drawables().find(new ArtMeshId("ArtMeshAbsent")));
            assertEquals("Cubism ArtMesh is absent: ArtMeshAbsent", missingFind.getMessage());
            assertEquals(1, fixture.source.allArtMeshesCalls);

            // Duplicate ID and missing ID in drawables().select(...) preserve exact error contracts.
            final var duplicateSelect = assertThrows(
                    IllegalArgumentException.class,
                    () -> model.drawables()
                            .select(List.of(new ArtMeshId(allMeshIds.get(0)), new ArtMeshId(allMeshIds.get(0)))));
            assertEquals("Duplicate ArtMesh selection ID.", duplicateSelect.getMessage());
            final var missingSelect = assertThrows(
                    java.util.NoSuchElementException.class,
                    () -> model.drawables()
                            .select(List.of(new ArtMeshId(allMeshIds.get(0)), new ArtMeshId("ArtMeshSelectAbsent"))));
            assertEquals("Cubism ArtMesh is absent: ArtMeshSelectAbsent", missingSelect.getMessage());
            assertEquals(1, fixture.source.allArtMeshesCalls);

            // A write inside the scope triggers invalidateReadSnapshot() and refreshes artMeshRefById.
            found.get(0).setVisible(false);

            final ArtMeshSource addedMesh = new ArtMeshSource("ArtMeshAdded", "Added Mesh", false, fixture.failures);
            fixture.source.artMeshSources.add(addedMesh);
            fixture.source.model.artMeshes.add(new ArtMesh(addedMesh));

            assertEquals(
                    "ArtMeshAdded",
                    model.drawables().find(new ArtMeshId("ArtMeshAdded")).id().value());
            assertTrue(
                    fixture.source.allArtMeshesCalls >= 2,
                    "Write invalidation must clear cached artMeshRefById index and force a fresh snapshot");
        }

        // Unscoped multi-ID select() builds a local map in a single scan and reports missing ID cleanly.
        fixture.resetCollectionCalls();
        final var unscopedMissingSelect = assertThrows(
                java.util.NoSuchElementException.class,
                () -> model.drawables()
                        .select(List.of(
                                new ArtMeshId(allMeshIds.get(allMeshIds.size() - 1)),
                                new ArtMeshId(allMeshIds.get(0)),
                                new ArtMeshId("ArtMeshUnscopedAbsent"))));
        assertEquals("Cubism ArtMesh is absent: ArtMeshUnscopedAbsent", unscopedMissingSelect.getMessage());
        assertEquals(1, fixture.source.allArtMeshesCalls, "Unscoped multi-ID select must scan ArtMeshes once");
    }

    @Test
    void requireCurrentSourceChecksReuseReadScopeIndexesAndInvalidateOnWrite() {
        final Fixture fixture = largeModelFixture(40, 20, 0, 0);
        for (int i = 0; i < 15; i++) {
            fixture.source.partSources.add(new PartSource("PartExtra" + i));
        }
        Host.document = fixture.document;
        final var resolver = resolver("5.3.02", true);
        final var core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);

        final ArtMeshSource staleMesh = new ArtMeshSource("ArtMeshStale", "Stale Mesh", false, fixture.failures);
        final WarpSource staleDeformer = new WarpSource("WarpStale", "Stale Warp", fixture.failures);
        final PartSource stalePart = new PartSource("PartStale");

        try (var ignored = core.openReadSnapshotScope()) {
            fixture.resetCollectionCalls();

            // Null sources are tolerated for Part and Deformer without scanning the host.
            core.requireCurrentPartSource("session-src", fixture.source, fixture.source.model, null);
            core.requireCurrentDeformerSource("session-src", fixture.source, fixture.source.model, null);
            assertEquals(0, fixture.source.allPartsCalls);
            assertEquals(0, fixture.source.allDeformersCalls);

            // Repeated liveness checks across all ArtMeshes, Deformers, and Parts trigger one scan each.
            for (final ArtMeshSource mesh : fixture.source.artMeshSources) {
                core.requireCurrentArtMeshSource("session-src", fixture.source, fixture.source.model, mesh);
            }
            for (final ObjectSource deformer : fixture.source.deformerSources) {
                core.requireCurrentDeformerSource("session-src", fixture.source, fixture.source.model, deformer);
            }
            for (final PartSource part : fixture.source.partSources) {
                core.requireCurrentPartSource("session-src", fixture.source, fixture.source.model, part);
            }
            assertEquals(1, fixture.source.allArtMeshesCalls);
            assertEquals(1, fixture.source.allDeformersCalls);
            assertEquals(1, fixture.source.allPartsCalls);

            // Stale references throw IllegalStateException with exact messages without rescanning.
            final var staleMeshEx = assertThrows(
                    IllegalStateException.class,
                    () -> core.requireCurrentArtMeshSource(
                            "session-src", fixture.source, fixture.source.model, staleMesh));
            assertEquals("ArtMesh reference is stale: ArtMeshStale", staleMeshEx.getMessage());

            final var staleDeformerEx = assertThrows(
                    IllegalStateException.class,
                    () -> core.requireCurrentDeformerSource(
                            "session-src", fixture.source, fixture.source.model, staleDeformer));
            assertEquals("Deformer reference is stale: WarpStale", staleDeformerEx.getMessage());

            final var stalePartEx = assertThrows(
                    IllegalStateException.class,
                    () -> core.requireCurrentPartSource(
                            "session-src", fixture.source, fixture.source.model, stalePart));
            assertEquals("Part reference is stale: PartStale", stalePartEx.getMessage());

            assertEquals(1, fixture.source.allArtMeshesCalls);
            assertEquals(1, fixture.source.allDeformersCalls);
            assertEquals(1, fixture.source.allPartsCalls);

            // Invalidate the read snapshot and remove one object from each family; stale checks must observe removal.
            final ArtMeshSource removedMesh = fixture.source.artMeshSources.remove(0);
            fixture.source.model.artMeshes.remove(0);
            final ObjectSource removedDeformer = fixture.source.deformerSources.remove(0);
            fixture.source.model.deformers.remove(0);
            final PartSource removedPart = fixture.source.partSources.remove(0);
            core.invalidateReadSnapshot();

            assertThrows(
                    IllegalStateException.class,
                    () -> core.requireCurrentArtMeshSource(
                            "session-src", fixture.source, fixture.source.model, removedMesh));
            assertThrows(
                    IllegalStateException.class,
                    () -> core.requireCurrentDeformerSource(
                            "session-src", fixture.source, fixture.source.model, removedDeformer));
            assertThrows(
                    IllegalStateException.class,
                    () -> core.requireCurrentPartSource(
                            "session-src", fixture.source, fixture.source.model, removedPart));
            assertEquals(2, fixture.source.allArtMeshesCalls);
            assertEquals(2, fixture.source.allDeformersCalls);
            assertEquals(2, fixture.source.allPartsCalls);
        }

        // Unscoped requireCurrentPartSource checks live list in place (without List.copyOf, so null entries do not
        // fail).
        fixture.source.partSources.add(null);
        final PartSource validPart = fixture.source.partSources.get(0);
        core.requireCurrentPartSource(fixture.source, validPart);
        core.requireCurrentPartSource("session-src", fixture.source, fixture.source.model, validPart);
        final var unscopedStalePart = assertThrows(
                IllegalStateException.class, () -> core.requireCurrentPartSource(fixture.source, stalePart));
        assertEquals("Part reference is stale: PartStale", unscopedStalePart.getMessage());
    }

    @Test
    void artPathIndexDoesNotDoubleScanCollectionWhenUnscoped() {
        final Fixture fixture = largeModelFixture(4, 2, 16, 0);
        Host.document = fixture.document;
        final var resolver = resolverWithArtPaths("5.3.02");
        final var core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);
        final var targetSource = fixture.source.artPathSources.get(7);

        fixture.resetCollectionCalls();
        assertEquals(7, core.artPathIndex("session-ap", fixture.source, fixture.source.model, targetSource));
        assertEquals(1, fixture.source.allArtPathsCalls);
    }

    @Test
    void runtimeModelObjectServiceListUsesSingleCollectionScanPerFamilyOutsideHostReadEpoch() {
        final int meshCount = 120;
        final int deformerCount = 40;
        final int artPathCount = 24;
        final int glueCount = 0;
        final Fixture fixture = largeModelFixture(meshCount, deformerCount, artPathCount, glueCount);
        Host.document = fixture.document;
        final var editorModel =
                new EditorBackedCubismModelAccess(resolverWithArtPaths("5.3.02"), "session-list").active();
        final dev.turboism.sdk.cubism.model.CubismModel model = new dev.turboism.sdk.cubism.model.CubismModel() {
            @Override
            public dev.turboism.sdk.cubism.id.ModelId id() {
                return editorModel.id();
            }

            @Override
            public ReadScope openReadScope() {
                return editorModel.openReadScope();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Parameters parameters() {
                return editorModel.parameters();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Parts parts() {
                return new dev.turboism.sdk.cubism.model.Parts() {
                    @Override
                    public List<dev.turboism.sdk.cubism.model.Part> all() {
                        return List.of();
                    }

                    @Override
                    public dev.turboism.sdk.cubism.model.Part find(final dev.turboism.sdk.cubism.model.PartId id) {
                        throw new java.util.NoSuchElementException(id.value());
                    }
                };
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawables drawables() {
                return editorModel.drawables();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Deformers deformers() {
                return editorModel.deformers();
            }

            @Override
            public dev.turboism.sdk.cubism.model.WarpDeformers warpDeformers() {
                return editorModel.warpDeformers();
            }

            @Override
            public dev.turboism.sdk.cubism.model.RotationDeformers rotationDeformers() {
                return editorModel.rotationDeformers();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glues glues() {
                return editorModel.glues();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPaths artPaths() {
                return editorModel.artPaths();
            }

            @Override
            public void update() {
                editorModel.update();
            }
        };
        final var service = new dev.turboism.adapter.cubism.model.RuntimeModelObjectService(
                () -> model, (permission, operation) -> {}, () -> true);

        fixture.resetCollectionCalls();
        final var listed = service.list();

        assertEquals(meshCount + deformerCount + artPathCount + glueCount, listed.size());
        assertEquals(1, fixture.source.allArtMeshesCalls);
        assertEquals(1, fixture.source.model.allArtMeshesCalls);
        assertEquals(1, fixture.source.allDeformersCalls);
        assertEquals(1, fixture.source.model.allDeformersCalls);
        assertEquals(1, fixture.source.allGluesCalls);
        assertEquals(1, fixture.source.allArtPathsCalls);
    }

    private static Fixture largeModelFixture(
            final int meshCount, final int deformerCount, final int artPathCount, final int glueCount) {
        final Fixture fixture = new Fixture();
        fixture.source.artMeshSources.clear();
        fixture.source.deformerSources.clear();
        fixture.source.glueSources.clear();
        fixture.source.artPathSources.clear();
        fixture.source.model.artMeshes.clear();
        fixture.source.model.deformers.clear();
        fixture.source.model.artPathsById.clear();

        final PartSource part = fixture.source.partSources.get(0);
        for (int i = 0; i < deformerCount; i++) {
            if (i % 2 == 0) {
                final WarpSource warpSource = new WarpSource("Warp" + i, "Warp Name " + i, fixture.failures);
                warpSource.parent = part;
                fixture.source.deformerSources.add(warpSource);
                fixture.source.model.deformers.add(new Warp(warpSource));
            } else {
                final RotationSource rotSource = new RotationSource("Rot" + i, "Rot Name " + i, fixture.failures);
                rotSource.parent = part;
                fixture.source.deformerSources.add(rotSource);
                fixture.source.model.deformers.add(new Rotation(rotSource));
            }
        }
        for (int i = 0; i < meshCount; i++) {
            final ArtMeshSource meshSource =
                    new ArtMeshSource("ArtMesh" + i, "Mesh Name " + i, i % 2 == 0, fixture.failures);
            meshSource.parent = part;
            meshSource.targetDeformer = fixture.source.deformerSources.get(i % deformerCount);
            if (i > 0 && i % 10 == 0) {
                meshSource.clipGuids.add(fixture.source.artMeshSources.get(0).guid);
            }
            fixture.source.artMeshSources.add(meshSource);
            fixture.source.model.artMeshes.add(new ArtMesh(meshSource));
        }
        for (int i = 0; i < artPathCount; i++) {
            final ArtPathSource artPathSource = new ArtPathSource(
                    "ArtPath" + i, "Path Name " + i, "brush-" + (i % 4), "BEZIER", 3, fixture.failures);
            artPathSource.parent = part;
            artPathSource.targetDeformer = fixture.source.deformerSources.get(i % deformerCount);
            fixture.source.artPathSources.add(artPathSource);
            fixture.source.model.artPathsById.put(artPathSource.id.value, new ArtPath(artPathSource));
        }
        for (int i = 0; i < glueCount; i++) {
            final ArtMeshSource a = fixture.source.artMeshSources.get(i % meshCount);
            final ArtMeshSource b = fixture.source.artMeshSources.get((i + 1) % meshCount);
            final GlueSource glueSource = new GlueSource("Glue" + i, "Glue Name " + i, a, b, fixture.failures);
            fixture.source.glueSources.add(glueSource);
        }
        return fixture;
    }

    private static List<String> projectAllDrawables(final dev.turboism.sdk.cubism.model.CubismModel model) {
        return model.drawables().all().stream()
                .map(EditorObjectReadAccessTest::projectDrawable)
                .toList();
    }

    private static String projectDrawable(final dev.turboism.sdk.cubism.model.Drawable drawable) {
        return drawable.id().value()
                + "|"
                + drawable.name()
                + "|"
                + drawable.index()
                + "|"
                + drawable.parentPartId().map(p -> p.value()).orElse("")
                + "|"
                + drawable.parentDeformerId().map(d -> d.value()).orElse("")
                + "|"
                + drawable.drawOrder()
                + "|"
                + drawable.getOpacity()
                + "|"
                + drawable.visible()
                + "|"
                + drawable.locked()
                + "|"
                + drawable.visibleInHierarchy()
                + "|"
                + drawable.lockedInHierarchy()
                + "|"
                + drawable.vertexPositions().size()
                + "|"
                + drawable.indices().size()
                + "|"
                + drawable.maskIds().size()
                + "|"
                + drawable.doubleSided()
                + "|"
                + drawable.userData();
    }

    private static List<String> projectAllArtPaths(final dev.turboism.sdk.cubism.model.CubismModel model) {
        return model.artPaths().all().stream()
                .map(artPath -> artPath.id().value()
                        + "|"
                        + artPath.name()
                        + "|"
                        + artPath.index()
                        + "|"
                        + artPath.parentPartId().map(p -> p.value()).orElse("")
                        + "|"
                        + artPath.parentDeformerId().map(d -> d.value()).orElse("")
                        + "|"
                        + artPath.drawOrder()
                        + "|"
                        + artPath.getOpacity()
                        + "|"
                        + artPath.visible()
                        + "|"
                        + artPath.locked()
                        + "|"
                        + artPath.visibleInHierarchy()
                        + "|"
                        + artPath.lockedInHierarchy()
                        + "|"
                        + artPath.brushGuid().orElse("")
                        + "|"
                        + artPath.curveType().orElse("")
                        + "|"
                        + artPath.controlPointCount())
                .toList();
    }

    private static List<String> projectAllGlues(final dev.turboism.sdk.cubism.model.CubismModel model) {
        return model.glues().all().stream()
                .map(glue -> glue.id().value()
                        + "|"
                        + glue.index()
                        + "|"
                        + glue.drawableA()
                        + "|"
                        + glue.drawableB()
                        + "|"
                        + glue.drawableAId().value()
                        + "|"
                        + glue.drawableBId().value())
                .toList();
    }

    private static VerifiedMemberResolver resolverWithArtPaths(final String version) {
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        capabilities.add(EditorObjectReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorClipMaskReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorArtPathSelectorContract.CAPABILITY_ID);
        final var all = new java.util.ArrayList<>(selectors());
        all.addAll(artPathReadSelectors());
        return TestVerifiedResolvers.create(
                version,
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                all,
                Host.class.getClassLoader());
    }

    private static List<StaticSelector> artPathReadSelectors() {
        return List.of(
                method(
                        "cubism.editor-model.model-source.all-art-paths",
                        ModelSource.class,
                        "allArtPaths",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-path-source.class", internal(ArtPathSource.class)),
                method(
                        "cubism.editor-model.art-path-source.brush-guid",
                        ArtPathSource.class,
                        "brushGuid",
                        desc(Id.class)),
                method(
                        "cubism.editor-model.art-path-source.line-algorithm",
                        ArtPathSource.class,
                        "lineAlgorithm",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.art-path-source.default-key-form",
                        ArtPathSource.class,
                        "defaultKeyForm",
                        desc(ArtPathForm.class)),
                method(
                        "cubism.editor-model.art-path-source.color-composition",
                        ArtPathSource.class,
                        "colorComposition",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.art-path-source.user-data",
                        ArtPathSource.class,
                        "userData",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.drawable-form.multiply-color",
                        Form.class,
                        "multiplyColor",
                        desc(FloatColor.class)),
                method(
                        "cubism.editor-model.drawable-form.screen-color",
                        Form.class,
                        "screenColor",
                        desc(FloatColor.class)),
                method("cubism.editor-model.float-color.red", FloatColor.class, "r", "()F"),
                method("cubism.editor-model.float-color.green", FloatColor.class, "g", "()F"),
                method("cubism.editor-model.float-color.blue", FloatColor.class, "b", "()F"),
                method("cubism.editor-model.float-color.alpha", FloatColor.class, "a", "()F"),
                StaticSelector.classSelector("cubism.editor-model.art-path.class", internal(ArtPath.class)),
                method(
                        "cubism.editor-model.art-path.current-keyform",
                        ArtPath.class,
                        "currentForm",
                        desc(ArtPathForm.class)),
                StaticSelector.classSelector("cubism.editor-model.art-path-form.class", internal(ArtPathForm.class)),
                method(
                        "cubism.editor-model.art-path-form.positions",
                        ArtPathForm.class,
                        "positions",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector("cubism.editor-model.art-path-point.class", internal(ArtPathPoint.class)),
                method(
                        "cubism.editor-model.model.get-object",
                        Model.class,
                        "getObject",
                        "(" + type(Id.class) + ")Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.target-deformer-id",
                        ObjectSource.class,
                        "id",
                        desc(Id.class)));
    }

    private static dev.turboism.sdk.cubism.model.Drawable texturePixelMesh(
            final String version, final Fixture fixture) {
        final var resolver = TestVerifiedResolvers.create(
                version,
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(
                        EditorObjectReadSelectorContract.CAPABILITY_ID,
                        EditorObjectReadSelectorContract.TEXTURE_PIXELS_CAPABILITY_ID),
                texturePixelResolvers(),
                Host.class.getClassLoader());
        final var access = new EditorObjectReadAccess(
                resolver,
                (identity, model) -> {},
                new EditorMorphTargetAccess(resolver, (identity, model) -> {}),
                null);
        return access.drawables("session-a", fixture.source, fixture.source.model)
                .find(new ArtMeshId("ArtMeshFace"));
    }

    /** Selector roster the texture-pixel read resolves, plus the model binding it depends on. */
    private static List<StaticSelector> texturePixelResolvers() {
        final var all = new java.util.ArrayList<>(selectors());
        all.addAll(texturePixelSelectors());
        return List.copyOf(all);
    }

    private static VerifiedMemberResolver textureResolver(final boolean textureRead) {
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        capabilities.add(EditorObjectReadSelectorContract.CAPABILITY_ID);
        if (textureRead) {
            capabilities.add(
                    dev.turboism.mapping.verification.selector.EditorTextureSelectorContract.READ_CAPABILITY_ID);
        }
        final var all = new java.util.ArrayList<>(selectors());
        all.addAll(textureSelectors());
        return TestVerifiedResolvers.create(
                "5.3.02",
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                all,
                Host.class.getClassLoader());
    }

    private static List<StaticSelector> textureSelectors() {
        return List.of(
                method(
                        "cubism.editor-model.model-source.texture-manager",
                        ModelSource.class,
                        "textureManager",
                        desc(TexManager.class)),
                method(
                        "cubism.editor-model.texture-manager.all-model-images",
                        TexManager.class,
                        "allModelImages",
                        "()Ljava/util/List;"),
                method("cubism.editor-model.model-image.guid", TexImage.class, "guid", desc(Id.class)),
                method(
                        "cubism.editor-model.art-mesh-source.texture-input-extension",
                        ArtMeshSource.class,
                        "textureInputExtension",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.texture-input-extension.current-input",
                        TexExt.class,
                        "current",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.texture-input-model-image.class", internal(TexInput.class)),
                method(
                        "cubism.editor-model.texture-input-model-image.model-image",
                        TexInput.class,
                        "modelImageOrNull",
                        desc(TexImage.class)));
    }

    /**
     * Selector roster of the texture-pixel read chain. The fake host keeps the host's own member
     * names so the resolver binds the exact aliases the reviewed records carry.
     */
    private static List<StaticSelector> texturePixelSelectors() {
        return List.of(
                method(
                        "cubism.editor-model.art-mesh-source.texture-input-extension",
                        ArtMeshSource.class,
                        "getTextureInputExtension",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.texture-input-extension.current-texture-input-data",
                        PixelTexExtension.class,
                        "getCurrentTextureInputData",
                        desc(Object.class)),
                method(
                        "cubism.editor-model.texture-input.cached-image",
                        PixelTexInput.class,
                        "getCachedImage",
                        "(" + type(PixelCachedImageParam.class) + ")" + type(PixelCachedImage.class)),
                StaticSelector.field(
                        "cubism.editor-model.cached-image-param.companion",
                        internal(PixelCachedImageParam.class),
                        "Companion",
                        type(PixelCachedImageParam.Companion.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                method(
                        "cubism.editor-model.cached-image-param.default",
                        PixelCachedImageParam.Companion.class,
                        "b",
                        desc(PixelCachedImageParam.class)),
                method("cubism.editor-model.cached-image.size", PixelCachedImage.class, "b", desc(PixelCSize.class)),
                method(
                        "cubism.editor-model.cached-image.resource",
                        PixelCachedImage.class,
                        "a",
                        desc(PixelImageResource.class)),
                method("cubism.editor-model.csize.width", PixelCSize.class, "getWidth", "()I"),
                method("cubism.editor-model.csize.height", PixelCSize.class, "getHeight", "()I"),
                method(
                        "cubism.editor-model.image-resource.image",
                        PixelImageResource.class,
                        "getImage",
                        desc(PixelWritableImage.class)),
                method(
                        "cubism.editor-model.cached-image.raw01-to-cached01",
                        PixelCachedImage.class,
                        "f",
                        desc(PixelCAffine.class)),
                method("cubism.editor-model.caffine.matrix", PixelCAffine.class, "getMatrix", "()[F"),
                method("cubism.editor-model.writable-image.width", PixelWritableImage.class, "getWidth", "()I"),
                method("cubism.editor-model.writable-image.height", PixelWritableImage.class, "getHeight", "()I"),
                method(
                        "cubism.editor-model.writable-image.int-buffer",
                        PixelWritableImage.class,
                        "getIntBuffer",
                        "()[I"),
                method(
                        "cubism.editor-model.writable-image.jbuffered",
                        PixelWritableImage.class,
                        "getJBufferedImage",
                        "()Ljava/awt/image/BufferedImage;"));
    }

    private static List<StaticSelector> selectors() {
        return List.of(
                StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)),
                StaticSelector.staticMethod(
                        "cubism.editor-model.app-controller.instance",
                        internal(Host.class),
                        "instance",
                        desc(Host.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                method(
                        "cubism.editor-model.app-controller.current-document",
                        Host.class,
                        "currentDocument",
                        desc(Document.class)),
                method(
                        "cubism.editor-model.app-controller.complete-pack",
                        Host.class,
                        "completePack",
                        desc(CompletePack.class)),
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)),
                method(
                        "cubism.editor-model.modeling-document.model-source",
                        Document.class,
                        "modelSource",
                        desc(ModelSource.class)),
                method(
                        "cubism.editor-model.modeling-document.edit-mode",
                        Document.class,
                        "editMode",
                        desc(EditMode.class)),
                method("cubism.editor-model.modeling-document.mark-dirty", Document.class, "markDirty", "()V"),
                method(
                        "cubism.editor-model.edit-mode.begin",
                        EditMode.class,
                        "begin",
                        "(Ljava/lang/String;)" + type(GroupUndo.class)),
                method("cubism.editor-model.edit-mode.end", EditMode.class, "end", "(ZLjava/lang/Object;)V"),
                method("cubism.editor-model.undo.add", GroupUndo.class, "add", "(" + type(Undo.class) + "Z)Z"),
                method(
                        "cubism.editor-model.undo.add-listener",
                        Undo.class,
                        "addListener",
                        "(" + type(Listener.class) + ")Z"),
                StaticSelector.classSelector("cubism.editor-model.undo-listener.class", internal(Listener.class)),
                method("cubism.editor-model.model-source.guid", ModelSource.class, "guid", desc(Id.class)),
                method(
                        "cubism.editor-model.model-source.current-instance",
                        ModelSource.class,
                        "currentInstance",
                        desc(Model.class)),
                method("cubism.editor-model.model-source.parts", ModelSource.class, "allParts", "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.model-source.all-glues",
                        ModelSource.class,
                        "allGlues",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector("cubism.editor-model.model.class", internal(Model.class)),
                method(
                        "cubism.editor-model.model.parameter-set",
                        Model.class,
                        "parameterSet",
                        desc(ParameterSet.class)),
                method("cubism.editor-model.parameter.source", Parameter.class, "source", desc(ParameterSource.class)),
                method("cubism.editor-model.parameter-source.guid", ParameterSource.class, "guid", desc(Id.class)),
                method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"),
                method("cubism.editor-model.id.value", Id.class, "value", "()Ljava/lang/String;"),
                method("cubism.editor-model.part-id.value", Id.class, "value", "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-model.parameter-set.class", internal(ParameterSet.class)),
                method(
                        "cubism.editor-model.parameter-set.parameters",
                        ParameterSet.class,
                        "parameters",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector("cubism.editor-model.parameter.class", internal(Parameter.class)),
                method("cubism.editor-model.parameter.id", Parameter.class, "id", desc(Id.class)),
                method(
                        "cubism.editor-model.model-source.all-art-meshes",
                        ModelSource.class,
                        "allArtMeshes",
                        "()Ljava/util/List;"),
                method("cubism.editor-model.model.all-art-meshes", Model.class, "allArtMeshes", "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSource.class)),
                StaticSelector.classSelector("cubism.editor-model.art-mesh.class", internal(ArtMesh.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        ObjectSource.class,
                        "id",
                        desc(Id.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        ObjectSource.class,
                        "localName",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.visible",
                        ObjectSource.class,
                        "visible",
                        "()Z"),
                method("cubism.editor-model.parameter-controllable-source.locked", ObjectSource.class, "locked", "()Z"),
                method(
                        "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                        ObjectSource.class,
                        "visibleInHierarchy",
                        "()Z"),
                method(
                        "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                        ObjectSource.class,
                        "lockedInHierarchy",
                        "()Z"),
                method("cubism.editor-model.part-source.parent", ObjectSource.class, "parent", desc(PartSource.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                        ObjectSource.class,
                        "targetDeformerSource",
                        desc(ObjectSource.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.handler",
                        ObjectSource.class,
                        "handler",
                        desc(Handler.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.set-visible",
                        ObjectSource.class,
                        "setVisible",
                        "(Z)V"),
                method(
                        "cubism.editor-model.parameter-controllable-source.set-locked",
                        ObjectSource.class,
                        "setLocked",
                        "(Z)V"),
                StaticSelector.classSelector(
                        "cubism.editor-model.parameter-controllable-handler.class", internal(Handler.class)),
                method(
                        "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                        Handler.class,
                        "undo",
                        "(Ljava/lang/String;)" + type(Undo.class)),
                StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartSource.class)),
                method("cubism.editor-model.part-source.id", PartSource.class, "id", desc(Id.class)),
                method("cubism.editor-model.art-mesh.source", ArtMesh.class, "source", desc(ArtMeshSource.class)),
                method("cubism.editor-model.art-mesh-source.guid", ArtMeshSource.class, "guid", desc(Id.class)),
                method(
                        "cubism.editor-model.art-mesh-source.clip-guid-list",
                        ArtMeshSource.class,
                        "clipGuids",
                        desc(ClipGuidList.class)),
                method(
                        "cubism.editor-model.art-mesh-source.set-clip-guid-list",
                        ArtMeshSource.class,
                        "setClipGuidList",
                        "(" + type(ClipGuidList.class) + ")V"),
                StaticSelector.classSelector("cubism.editor-model.c-array-list.class", internal(ClipGuidList.class)),
                StaticSelector.constructor(
                        "cubism.editor-model.c-array-list.create",
                        internal(ClipGuidList.class),
                        "(" + type(java.util.Collection.class) + ")V",
                        StaticSelector.ACCESS_PUBLIC),
                method(
                        "cubism.editor-model.art-mesh.current-keyform",
                        ArtMesh.class,
                        "currentForm",
                        desc(ArtMeshForm.class)),
                method("cubism.editor-model.drawable-form.opacity", Form.class, "opacity", "()F"),
                method("cubism.editor-model.drawable-form.set-opacity", Form.class, "setOpacity", "(F)V"),
                method("cubism.editor-model.drawable-form.draw-order", Form.class, "drawOrder", "()I"),
                method("cubism.editor-model.art-mesh-form.positions", ArtMeshForm.class, "positions", "()[F"),
                method("cubism.editor-model.art-mesh-form.set-positions", ArtMeshForm.class, "setPositions", "([F)V"),
                method("cubism.editor-model.art-mesh-source.positions", ArtMeshSource.class, "positions", "()[F"),
                method(
                        "cubism.editor-model.art-mesh-source.set-positions",
                        ArtMeshSource.class,
                        "setPositions",
                        "([F)V"),
                method("cubism.editor-model.art-mesh-source.uvs", ArtMeshSource.class, "uvs", "()[F"),
                method("cubism.editor-model.art-mesh-source.set-uvs", ArtMeshSource.class, "setUvs", "([F)V"),
                method("cubism.editor-model.art-mesh-source.indices", ArtMeshSource.class, "indices", "()[I"),
                method("cubism.editor-model.art-mesh-source.set-indices", ArtMeshSource.class, "setIndices", "([I)V"),
                method("cubism.editor-model.art-mesh-source.culling", ArtMeshSource.class, "culling", "()Z"),
                method(
                        "cubism.editor-model.art-mesh-source.user-data",
                        ArtMeshSource.class,
                        "userData",
                        "()Ljava/lang/String;"),
                method("cubism.editor-model.art-mesh-source.inverted-mask", ArtMeshSource.class, "invertedMask", "()Z"),
                method(
                        "cubism.editor-model.art-mesh-source.set-inverted-mask",
                        ArtMeshSource.class,
                        "setInvertClippingMask",
                        "(Z)V"),
                method(
                        "cubism.editor-model.model-source.all-deformers",
                        ModelSource.class,
                        "allDeformers",
                        "()Ljava/util/List;"),
                method("cubism.editor-model.model.all-deformers", Model.class, "allDeformers", "()Ljava/util/List;"),
                StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(GlueSource.class)),
                method(
                        "cubism.editor-model.glue-source.target-art-mesh-a",
                        GlueSource.class,
                        "targetA",
                        desc(ArtMeshSource.class)),
                method(
                        "cubism.editor-model.glue-source.target-art-mesh-b",
                        GlueSource.class,
                        "targetB",
                        desc(ArtMeshSource.class)),
                StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpSource.class)),
                StaticSelector.classSelector("cubism.editor-model.warp.class", internal(Warp.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.rotation-source.class", internal(RotationSource.class)),
                StaticSelector.classSelector("cubism.editor-model.rotation.class", internal(Rotation.class)),
                method("cubism.editor-model.deformer.source", Deformer.class, "source", desc(ObjectSource.class)),
                method("cubism.editor-model.deformer.current-keyform", Deformer.class, "currentForm", desc(Form.class)),
                method("cubism.editor-model.deformer-form.opacity", Form.class, "opacity", "()F"),
                method("cubism.editor-model.deformer-form.set-opacity", Form.class, "setOpacity", "(F)V"),
                method("cubism.editor-model.warp-source.row", WarpSource.class, "row", "()I"),
                method("cubism.editor-model.warp-source.set-row", WarpSource.class, "setRow", "(I)V"),
                method("cubism.editor-model.warp-source.col", WarpSource.class, "col", "()I"),
                method("cubism.editor-model.warp-source.set-col", WarpSource.class, "setCol", "(I)V"),
                method("cubism.editor-model.warp-source.quad-transform", WarpSource.class, "quadTransform", "()Z"),
                method(
                        "cubism.editor-model.warp-source.set-quad-transform",
                        WarpSource.class,
                        "setQuadTransform",
                        "(Z)V"),
                method("cubism.editor-model.warp-form.positions", WarpForm.class, "positions", "()[F"),
                method("cubism.editor-model.warp-form.set-positions", WarpForm.class, "setPositions", "([F)V"),
                method("cubism.editor-model.rotation-source.base-angle", RotationSource.class, "baseAngle", "()F"),
                method(
                        "cubism.editor-model.rotation-source.set-base-angle",
                        RotationSource.class,
                        "setBaseAngle",
                        "(F)V"),
                method("cubism.editor-model.rotation-form.angle", RotationForm.class, "angle", "()F"),
                method("cubism.editor-model.rotation-form.set-angle", RotationForm.class, "setAngle", "(F)V"),
                method("cubism.editor-model.rotation-form.origin-x", RotationForm.class, "originX", "()F"),
                method("cubism.editor-model.rotation-form.set-origin-x", RotationForm.class, "setOriginX", "(F)V"),
                method("cubism.editor-model.rotation-form.origin-y", RotationForm.class, "originY", "()F"),
                method("cubism.editor-model.rotation-form.set-origin-y", RotationForm.class, "setOriginY", "(F)V"),
                method("cubism.editor-model.rotation-form.scale", RotationForm.class, "scale", "()F"),
                method("cubism.editor-model.rotation-form.set-scale", RotationForm.class, "setScale", "(F)V"),
                method("cubism.editor-model.rotation-form.reflect-x", RotationForm.class, "reflectX", "()Z"),
                method("cubism.editor-model.rotation-form.set-reflect-x", RotationForm.class, "setReflectX", "(Z)V"),
                method("cubism.editor-model.rotation-form.reflect-y", RotationForm.class, "reflectY", "()Z"),
                method("cubism.editor-model.rotation-form.set-reflect-y", RotationForm.class, "setReflectY", "(Z)V"),
                StaticSelector.classSelector("cubism.editor-model.keyform-grid.class", internal(KeyformGrid.class)),
                method(
                        "cubism.editor-model.parameter-controllable.keyform-grid",
                        ObjectSource.class,
                        "keyformGrid",
                        desc(KeyformGrid.class)),
                method(
                        "cubism.editor-model.keyform-grid.bindings",
                        KeyformGrid.class,
                        "bindings",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.keyform-grid.add-key",
                        KeyformGrid.class,
                        "addKey",
                        "(F" + type(Id.class) + ")V"),
                method(
                        "cubism.editor-model.keyform-grid.remove-key",
                        KeyformGrid.class,
                        "removeKey",
                        "(F" + type(Id.class) + ")V"),
                method(
                        "cubism.editor-model.keyform-grid.remove-all-key",
                        KeyformGrid.class,
                        "removeAllKey",
                        "(" + type(ParameterSet.class) + type(Id.class) + ")V"),
                method(
                        "cubism.editor-model.keyform-grid.rearrange-keys",
                        KeyformGrid.class,
                        "rearrange",
                        "(" + type(Id.class) + "Ljava/util/List;Ljava/util/List;)V"),
                method(
                        "cubism.editor-model.keyform-grid.find-binding",
                        KeyformGrid.class,
                        "findBinding",
                        "(" + type(Id.class) + ")" + type(KeyformBinding.class)),
                method(
                        "cubism.editor-model.keyform-grid.reverse-parameter",
                        KeyformGrid.class,
                        "reverse",
                        "(" + type(Id.class) + ")V"),
                method(
                        "cubism.editor-model.keyform-grid.change-parameter",
                        KeyformGrid.class,
                        "change",
                        "(" + type(Id.class) + type(Id.class) + ")V"),
                StaticSelector.classSelector(
                        "cubism.editor-model.keyform-binding.class", internal(KeyformBinding.class)),
                method(
                        "cubism.editor-model.keyform-binding.parameter-id",
                        KeyformBinding.class,
                        "parameterId",
                        desc(Id.class)),
                method(
                        "cubism.editor-model.keyform-binding.parameter-guid",
                        KeyformBinding.class,
                        "parameterGuid",
                        desc(Id.class)),
                method("cubism.editor-model.id.guid", Id.class, "guid", desc(Id.class)),
                method("cubism.editor-model.keyform-binding.keys", KeyformBinding.class, "keys", "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.complete-pack.update-part-palette",
                        CompletePack.class,
                        "updateParts",
                        "(Z)V"),
                method(
                        "cubism.editor-model.complete-pack.update-deformer-palette",
                        CompletePack.class,
                        "updateDeformers",
                        "(Z)V"),
                method(
                        "cubism.editor-model.complete-pack.update-parameter",
                        CompletePack.class,
                        "updateParameter",
                        "(Z)V"),
                method("cubism.editor-model.complete-pack.repaint-canvas", CompletePack.class, "repaint", "(Z)V"),
                method(
                        "cubism.editor-model.model-source.update-instances",
                        ModelSource.class,
                        "updateInstances",
                        "()V"),
                method("cubism.editor-model.parameter-source.combined", ParameterSource.class, "combined", "()Z"),
                method("cubism.editor-model.parameter-source.minimum", ParameterSource.class, "minimum", "()F"),
                method("cubism.editor-model.parameter-source.maximum", ParameterSource.class, "maximum", "()F"),
                method(
                        "cubism.editor-model.parameter-controllable.morph-target-set",
                        ObjectSource.class,
                        "morphTargetSet",
                        desc(MorphTargetSet.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.morph-target-set.class", internal(MorphTargetSet.class)),
                method(
                        "cubism.editor-model.morph-target-set.morph-targets",
                        MorphTargetSet.class,
                        "morphTargets",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector("cubism.editor-model.morph-target.class", internal(HostMorphTarget.class)),
                method(
                        "cubism.editor-model.morph-target.parameter-guid",
                        HostMorphTarget.class,
                        "parameterGuid",
                        desc(Id.class)),
                method(
                        "cubism.editor-model.morph-target.key-value",
                        HostMorphTarget.class,
                        "keyValue",
                        "()Ljava/lang/Float;"),
                method(
                        "cubism.editor-model.morph-target.keyform-guid",
                        HostMorphTarget.class,
                        "keyformGuid",
                        desc(Id.class)),
                method(
                        "cubism.editor-model.model-source.parameter-source-set",
                        ModelSource.class,
                        "parameterSourceSet",
                        desc(ParameterSourceSet.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.parameter-source-set.class", internal(ParameterSourceSet.class)),
                method(
                        "cubism.editor-model.parameter-source-set.get",
                        ParameterSourceSet.class,
                        "get",
                        "(" + type(Id.class) + ")" + type(ParameterSource.class)),
                method(
                        "cubism.editor-model.parameter-source-set.get-by-id",
                        ParameterSourceSet.class,
                        "getById",
                        "(" + type(Id.class) + ")" + type(ParameterSource.class)),
                method("cubism.editor-model.parameter-source.id", ParameterSource.class, "id", desc(Id.class)),
                StaticSelector.constructor(
                        "cubism.editor-model.parameter-id.create",
                        internal(Id.class),
                        "(Ljava/lang/String;)V",
                        StaticSelector.ACCESS_PUBLIC),
                method("cubism.editor-model.form-guid.value", Id.class, "value", "()Ljava/lang/String;"));
    }
}
