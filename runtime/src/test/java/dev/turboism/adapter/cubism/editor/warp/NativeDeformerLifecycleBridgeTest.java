package dev.turboism.adapter.cubism.editor.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.DeformerLifecycleSliceLoader;
import dev.turboism.mapping.verification.DeformerLifecycleVerificationManifest;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoCreateDeformersResult;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Point2;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class NativeDeformerLifecycleBridgeTest {

    private static final String VERIFICATION_DIR_PROP = "turboism.test.verificationDir";
    private static String previousVerificationDir;

    @BeforeAll
    static void configureVerificationDir() {
        previousVerificationDir = System.getProperty(VERIFICATION_DIR_PROP);
        if (previousVerificationDir == null || previousVerificationDir.isBlank()) {
            Path dir = Path.of("build/generated/verification").toAbsolutePath().normalize();
            if (!Files.isDirectory(dir)) {
                dir = Path.of("../build/generated/verification")
                        .toAbsolutePath()
                        .normalize();
            }
            System.setProperty(VERIFICATION_DIR_PROP, dir.toString());
        }
    }

    @AfterAll
    static void restoreVerificationDir() {
        if (previousVerificationDir == null) {
            System.clearProperty(VERIFICATION_DIR_PROP);
        } else {
            System.setProperty(VERIFICATION_DIR_PROP, previousVerificationDir);
        }
    }

    private static final List<String> ALL_REVIEWED_VERSIONS = List.of(
            "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
            "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04",
            "5.3.05");

    @Test
    void sliceLoaderLoadsAllReviewedVersionsWithExpectedVersionGatedAliases() {
        final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
        for (final String version : ALL_REVIEWED_VERSIONS) {
            final Optional<VerifiedMemberResolver> loaded = DeformerLifecycleSliceLoader.loadForVersion(version, cl);
            assertTrue(loaded.isPresent(), "Expected deformer-lifecycle slice to load for " + version);
            final VerifiedMemberResolver resolver = loaded.get();

            for (final String alias : DeformerLifecycleVerificationManifest.REQUIRED_ALIASES) {
                assertTrue(resolver.hasAlias(alias), "Missing base alias " + alias + " for " + version);
            }

            final boolean is51OrLater = !version.startsWith("5.0.");
            final boolean is52OrLater = version.startsWith("5.2.") || version.startsWith("5.3.");
            final boolean is53OrLater = version.startsWith("5.3.");
            final boolean is5304OrLater = version.equals("5.3.04") || version.equals("5.3.05");

            assertAllAliases(resolver, DeformerLifecycleVerificationManifest.AUTO_CREATE_ALIASES, is51OrLater, version);
            assertAllAliases(
                    resolver, DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES, is52OrLater, version);
            assertAllAliases(
                    resolver, DeformerLifecycleVerificationManifest.SMART_EXPAND_ALIASES, is53OrLater, version);
            assertAllAliases(
                    resolver, DeformerLifecycleVerificationManifest.ROTATION_PARAM_V50_ALIASES, !is53OrLater, version);
            assertAllAliases(
                    resolver, DeformerLifecycleVerificationManifest.ROTATION_PARAM_V53_ALIASES, is53OrLater, version);
            assertAllAliases(resolver, DeformerLifecycleVerificationManifest.DELETE_AND_REFLECT_ALIASES, true, version);
            assertAllAliases(
                    resolver,
                    DeformerLifecycleVerificationManifest.DELETE_AND_REFLECT_KEYFORM_V50_ALIASES,
                    !is52OrLater,
                    version);
            assertAllAliases(
                    resolver,
                    DeformerLifecycleVerificationManifest.DELETE_AND_REFLECT_KEYFORM_V52_ALIASES,
                    is52OrLater,
                    version);
            assertAllAliases(
                    resolver,
                    DeformerLifecycleVerificationManifest.DELETE_AND_REFLECT_BLENDSHAPE_V5304_ALIASES,
                    is5304OrLater,
                    version);
            assertAllAliases(
                    resolver,
                    DeformerLifecycleVerificationManifest.DELETE_EMPTY_DEFORMER_V51_ALIASES,
                    is51OrLater,
                    version);
        }
    }

    @Test
    void unsupportedVersionsFailClosedBeforeOpeningTransaction() {
        final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
        final VerifiedMemberResolver editorResolver = dummyEditorResolver(cl);
        final VerifiedMemberResolver v50 =
                DeformerLifecycleSliceLoader.loadForVersion("5.0.00", cl).orElseThrow();
        final VerifiedMemberResolver v51 =
                DeformerLifecycleSliceLoader.loadForVersion("5.1.03", cl).orElseThrow();
        final VerifiedMemberResolver v52 =
                DeformerLifecycleSliceLoader.loadForVersion("5.2.03", cl).orElseThrow();

        // 5.0.00: autoCreate, originalShape (inspect/restore/update/delete), smartExpand all fail closed.
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.autoCreate(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        Map.of(new ArtMeshId("ArtMesh1"), AutoDeformerSlot.FACE)));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.hasOriginalShapeWithLifecycle(v50, new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.originalShapeWithLifecycle(v50, new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.setOriginalShapeAutoRefresh(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object(),
                        false));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.lockOriginalShapeAutoRefresh(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.restoreOriginalShape(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.updateOriginalShape(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.deleteOriginalShape(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.smartExpand(
                        editorResolver,
                        v50,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object()));

        // 5.1.03: originalShape and smartExpand fail closed.
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.hasOriginalShapeWithLifecycle(v51, new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.originalShapeWithLifecycle(v51, new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.setOriginalShapeAutoRefresh(
                        editorResolver,
                        v51,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object(),
                        false));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.lockOriginalShapeAutoRefresh(
                        editorResolver,
                        v51,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "D1",
                        new Object()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.smartExpand(
                        editorResolver,
                        v51,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object()));

        // 5.2.03: smartExpand fails closed.
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeDeformerLifecycleBridge.smartExpand(
                        editorResolver,
                        v52,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object()));
    }

    @Test
    void argumentValidationRejectsInvalidInputsBeforeHostDispatch() {
        final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
        final VerifiedMemberResolver editorResolver = dummyEditorResolver(cl);
        final VerifiedMemberResolver v53 =
                DeformerLifecycleSliceLoader.loadForVersion("5.3.05", cl).orElseThrow();

        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.autoCreate(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        Map.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.reshape(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object(),
                        0));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.reshape(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "W1",
                        new Object(),
                        4));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.addRotationParameter(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "R1",
                        new Object(),
                        "   ",
                        new ParameterId("ParamRot"),
                        30.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.addRotationParameter(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "R1",
                        new Object(),
                        "Rot",
                        new ParameterId("ParamRot"),
                        0.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.addRotationParameter(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "R1",
                        new Object(),
                        "Rot",
                        new ParameterId("ParamRot"),
                        Float.NaN));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                        editorResolver,
                        v53,
                        (id, m) -> {},
                        null,
                        null,
                        "model-1",
                        new Object(),
                        new Object(),
                        "   ",
                        new Object()));
    }

    @Test
    void deleteAndReflectFailsClosedOnMissingDeformerAndLockedHierarchyBeforeUndo() {
        final DeleteAndReflectFixture f = new DeleteAndReflectFixture();
        // Absent deformer fails closed with NoSuchElementException before opening Undo group.
        final FakeDeformer missing = new FakeWarp("WarpMissing", "guid-missing", null, false);
        assertThrows(
                NoSuchElementException.class,
                () -> NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                        f.editorResolver,
                        f.lifecycleResolver,
                        (id, m) -> {},
                        f.coordinator,
                        f::binding,
                        "model-1",
                        f.modelSource,
                        f.model,
                        "WarpMissing",
                        missing));
        assertEquals(0, f.beginEditCalls.get());
        assertEquals(0, f.modelHandler.deleteCalls.get());
        assertEquals(0, f.modelSource.updateInstancesCalls.get());

        // Locked-in-hierarchy deformer fails closed with IllegalStateException before opening Undo group.
        f.targetDeformer.lockedInHierarchy = true;
        assertThrows(
                IllegalStateException.class,
                () -> NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                        f.editorResolver,
                        f.lifecycleResolver,
                        (id, m) -> {},
                        f.coordinator,
                        f::binding,
                        "model-1",
                        f.modelSource,
                        f.model,
                        "WarpParent",
                        f.targetDeformer));
        assertEquals(0, f.beginEditCalls.get());
        assertEquals(0, f.modelHandler.deleteCalls.get());
        assertEquals(0, f.modelSource.updateInstancesCalls.get());
    }

    @Test
    void deleteAndReflectExecutesInSingleUndoGroupAndReturnsAffectedChildrenAndReflectedParameters() {
        final DeleteAndReflectFixture f = new DeleteAndReflectFixture(DeleteAndReflectTier.V5304);
        f.targetDeformer.keyformGrid.putKeys("guid-param-x", List.of(-30f, 0f, 30f));
        f.targetDeformer.keyformGrid.putKeys("guid-param-y", List.of(-10f, 10f));

        final DeformerDeleteAndReflectResult result = NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                f.editorResolver,
                f.lifecycleResolver,
                (id, m) -> {},
                f.coordinator,
                f::binding,
                "model-1",
                f.modelSource,
                f.model,
                "WarpParent",
                f.targetDeformer);

        assertEquals(new DeformerId("WarpParent"), result.deletedDeformerId());
        assertEquals(
                List.of(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshChild"),
                        new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "WarpChild"),
                        new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "RotChild")),
                result.affectedChildren());
        assertEquals(
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY")), result.reflectedParameters());
        assertEquals(1, f.beginEditCalls.get());
        assertEquals(1, f.endEditCommits.get());
        assertEquals(1, f.modelHandler.deleteCalls.get());
        assertEquals(1, f.modelSource.updateInstancesCalls.get());
        assertTrue(f.modelHandler.lastReflectFlag.get());
        // 3 child keyform-grid undos + 1 ModelHandler.a undo, all in the single edit group.
        assertEquals(4, f.edit.addedUndoables.size());
        assertFalse(f.modelSource.deformers.contains(f.targetDeformer));
        for (final FakeObject child : f.directChildren()) {
            assertEquals(List.of(-30f, 0f, 30f), child.keyformGrid.keysFor("guid-param-x"));
            assertEquals(List.of(-10f, 10f), child.keyformGrid.keysFor("guid-param-y"));
        }
    }

    @Test
    void deleteAndReflectV50TierPropagatesKeyformsViaAddKeyInSingleUndoGroup() {
        final DeleteAndReflectFixture f = new DeleteAndReflectFixture(DeleteAndReflectTier.V50);
        f.targetDeformer.keyformGrid.putKeys("guid-param-x", List.of(-30f, 0f, 30f));
        f.targetDeformer.keyformGrid.putKeys("guid-param-y", List.of(0f, 1f));

        final DeformerDeleteAndReflectResult result = NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                f.editorResolver,
                f.lifecycleResolver,
                (id, m) -> {},
                f.coordinator,
                f::binding,
                "model-1",
                f.modelSource,
                f.model,
                "WarpParent",
                f.targetDeformer);

        assertEquals(
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY")), result.reflectedParameters());
        assertEquals(1, f.beginEditCalls.get());
        assertEquals(1, f.endEditCommits.get());
        assertEquals(1, f.modelHandler.deleteCalls.get());
        assertEquals(1, f.modelSource.updateInstancesCalls.get());
        assertEquals(0, FakeKeyformUtils.INSTANCE.addKeysCalls.get());
        assertEquals(4, f.edit.addedUndoables.size());
        for (final FakeObject child : f.directChildren()) {
            assertEquals(List.of(-30f, 0f, 30f), child.keyformGrid.keysFor("guid-param-x"));
            assertEquals(List.of(0f, 1f), child.keyformGrid.keysFor("guid-param-y"));
        }
    }

    @Test
    void deleteAndReflectV52TierPropagatesKeyformsViaKeyformUtilsInSingleUndoGroup() {
        final DeleteAndReflectFixture f = new DeleteAndReflectFixture(DeleteAndReflectTier.V52);
        f.targetDeformer.keyformGrid.putKeys("guid-param-x", List.of(-30f, 30f));
        f.targetDeformer.keyformGrid.putKeys("guid-param-y", List.of(-1f, 0f, 1f));

        final DeformerDeleteAndReflectResult result = NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                f.editorResolver,
                f.lifecycleResolver,
                (id, m) -> {},
                f.coordinator,
                f::binding,
                "model-1",
                f.modelSource,
                f.model,
                "WarpParent",
                f.targetDeformer);

        assertEquals(
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY")), result.reflectedParameters());
        assertEquals(1, f.beginEditCalls.get());
        assertEquals(1, f.endEditCommits.get());
        assertEquals(3, FakeKeyformUtils.INSTANCE.addKeysCalls.get());
        assertEquals(1, f.modelSource.updateInstancesCalls.get());
        assertEquals(4, f.edit.addedUndoables.size());
        for (final FakeObject child : f.directChildren()) {
            assertEquals(List.of(-30f, 30f), child.keyformGrid.keysFor("guid-param-x"));
            assertEquals(List.of(-1f, 0f, 1f), child.keyformGrid.keysFor("guid-param-y"));
        }
    }

    @Test
    void deleteAndReflectV5304TierPropagatesKeyformsBlendShapesAndWeightConstraintsInSingleUndoGroup() {
        final DeleteAndReflectFixture f = new DeleteAndReflectFixture(DeleteAndReflectTier.V5304);
        f.targetDeformer.keyformGrid.putKeys("guid-param-x", List.of(-30f, 30f));
        f.targetDeformer.morphTargetSet.morphTargets.add(new FakeMorphTarget(new FakeGuid("guid-param-bs"), 1.0f));
        f.targetDeformer.morphTargetSet.constraints.entries.add("constraint:bs->x");

        final DeformerDeleteAndReflectResult result = NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                f.editorResolver,
                f.lifecycleResolver,
                (id, m) -> {},
                f.coordinator,
                f::binding,
                "model-1",
                f.modelSource,
                f.model,
                "WarpParent",
                f.targetDeformer);

        assertEquals(
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamBlendSmile")),
                result.reflectedParameters());
        assertEquals(1, f.beginEditCalls.get());
        assertEquals(1, f.endEditCommits.get());
        assertEquals(1, f.modelHandler.deleteCalls.get());
        assertEquals(1, f.modelSource.updateInstancesCalls.get());
        // Parent constraints were cleared while ModelHandler.a ran, then restored before migration.
        assertTrue(f.modelHandler.parentConstraintsEmptyDuringDelete.get());
        assertEquals(List.of("constraint:bs->x"), f.targetDeformer.morphTargetSet.constraints.entries);
        // 3 child keyform undos + 3 morph target undos + 1 ModelHandler.a undo + 3 constraint migration undos = 10.
        assertEquals(10, f.edit.addedUndoables.size());
        for (final FakeObject child : f.directChildren()) {
            assertEquals(List.of(-30f, 30f), child.keyformGrid.keysFor("guid-param-x"));
            assertEquals(1, child.morphTargetSet.morphTargets.size());
            assertEquals("guid-param-bs", child.morphTargetSet.morphTargets.get(0).parameterGuid.value);
            assertEquals(1.0f, child.morphTargetSet.morphTargets.get(0).keyValue);
            assertEquals(List.of("constraint:bs->x"), child.morphTargetSet.constraints.entries);
        }
    }

    @Test
    void deleteAndReflectProtectedByFormAnimationFailsBeforeOpeningTransaction() {
        final DeleteAndReflectFixture f = new DeleteAndReflectFixture(DeleteAndReflectTier.V5304);
        f.targetDeformer.keyformGrid.putKeys("guid-param-x", List.of(-30f, 30f));
        FakeFormAnimationGuard.INSTANCE.allowDelete.set(false);

        final IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                        f.editorResolver,
                        f.lifecycleResolver,
                        (id, m) -> {},
                        f.coordinator,
                        f::binding,
                        "model-1",
                        f.modelSource,
                        f.model,
                        "WarpParent",
                        f.targetDeformer));
        assertTrue(ex.getMessage().contains("form animation"));
        assertEquals(0, f.beginEditCalls.get());
        assertEquals(0, f.modelHandler.deleteCalls.get());
        assertEquals(0, f.modelSource.updateInstancesCalls.get());
        assertTrue(f.modelSource.deformers.contains(f.targetDeformer));
        for (final FakeObject child : f.directChildren()) {
            assertTrue(child.keyformGrid.keysFor("guid-param-x").isEmpty());
        }
    }

    @Test
    void deleteAndReflectWithNoChildrenOrNoParentBindingsReturnsEmptyReflectedParameters() {
        // Case 1: Parent has parameter bindings, but no direct children -> reflectedParameters must be empty.
        final DeleteAndReflectFixture emptyChildrenFixture = new DeleteAndReflectFixture(DeleteAndReflectTier.V5304);
        emptyChildrenFixture.targetDeformer.keyformGrid.putKeys("guid-param-x", List.of(-30f, 30f));
        emptyChildrenFixture.targetDeformer.directChildren.clear();
        emptyChildrenFixture.modelSource.allObjects.removeIf(
                o -> o.parentDeformer == emptyChildrenFixture.targetDeformer);
        emptyChildrenFixture.modelSource.deformers.removeIf(
                d -> d.parentDeformer == emptyChildrenFixture.targetDeformer);

        final DeformerDeleteAndReflectResult emptyChildrenResult =
                NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                        emptyChildrenFixture.editorResolver,
                        emptyChildrenFixture.lifecycleResolver,
                        (id, m) -> {},
                        emptyChildrenFixture.coordinator,
                        emptyChildrenFixture::binding,
                        "model-1",
                        emptyChildrenFixture.modelSource,
                        emptyChildrenFixture.model,
                        "WarpParent",
                        emptyChildrenFixture.targetDeformer);
        assertEquals(List.of(), emptyChildrenResult.affectedChildren());
        assertEquals(List.of(), emptyChildrenResult.reflectedParameters());
        assertEquals(1, emptyChildrenFixture.beginEditCalls.get());
        assertEquals(1, emptyChildrenFixture.modelHandler.deleteCalls.get());
        assertEquals(1, emptyChildrenFixture.modelSource.updateInstancesCalls.get());

        // Case 2: Parent has direct children, but no keyform bindings or morph targets -> reflectedParameters is empty.
        final DeleteAndReflectFixture noBindingsFixture = new DeleteAndReflectFixture(DeleteAndReflectTier.V5304);
        final DeformerDeleteAndReflectResult noBindingsResult =
                NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                        noBindingsFixture.editorResolver,
                        noBindingsFixture.lifecycleResolver,
                        (id, m) -> {},
                        noBindingsFixture.coordinator,
                        noBindingsFixture::binding,
                        "model-1",
                        noBindingsFixture.modelSource,
                        noBindingsFixture.model,
                        "WarpParent",
                        noBindingsFixture.targetDeformer);
        assertEquals(3, noBindingsResult.affectedChildren().size());
        assertEquals(List.of(), noBindingsResult.reflectedParameters());
        assertEquals(1, noBindingsFixture.modelSource.updateInstancesCalls.get());
    }

    @Test
    void deleteAndReflectV5304RestoresParentConstraintsInFinallyWhenModelHandlerThrows() {
        final DeleteAndReflectFixture f = new DeleteAndReflectFixture(DeleteAndReflectTier.V5304);
        f.targetDeformer.morphTargetSet.constraints.entries.add("constraint:bs->x");
        f.modelHandler.failOnDelete.set(true);

        assertThrows(
                RuntimeException.class,
                () -> NativeDeformerLifecycleBridge.deleteAndReflectToChildren(
                        f.editorResolver,
                        f.lifecycleResolver,
                        (id, m) -> {},
                        f.coordinator,
                        f::binding,
                        "model-1",
                        f.modelSource,
                        f.model,
                        "WarpParent",
                        f.targetDeformer));
        assertTrue(f.modelHandler.parentConstraintsEmptyDuringDelete.get());
        assertEquals(List.of("constraint:bs->x"), f.targetDeformer.morphTargetSet.constraints.entries);
        assertEquals(0, f.modelSource.updateInstancesCalls.get());
    }

    private enum DeleteAndReflectTier {
        V50("5.1.03"),
        V52("5.3.03"),
        V5304("5.3.05");

        final String version;

        DeleteAndReflectTier(final String version) {
            this.version = version;
        }
    }

    private static final class FakeGuid {
        final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    private static final class FakeId {
        final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    private static final class FakeEdit {
        final List<Object> addedUndoables = new ArrayList<>();

        public boolean addUndoable(final Object undoable, final boolean merge) {
            addedUndoables.add(undoable);
            return true;
        }
    }

    private static final class FakeKeyformBindingSource {
        final FakeGuid parameterGuid;
        final List<Float> keys;

        FakeKeyformBindingSource(final FakeGuid parameterGuid, final List<Float> keys) {
            this.parameterGuid = parameterGuid;
            this.keys = new ArrayList<>(keys);
        }

        public FakeGuid getParameterGuid() {
            return parameterGuid;
        }

        public List<Float> getKeys() {
            return List.copyOf(keys);
        }
    }

    private static final class FakeKeyformGridSource {
        final Map<String, FakeKeyformBindingSource> bindingsByGuid = new LinkedHashMap<>();

        void putKeys(final String paramGuid, final List<Float> keys) {
            bindingsByGuid.put(paramGuid, new FakeKeyformBindingSource(new FakeGuid(paramGuid), keys));
        }

        List<Float> keysFor(final String paramGuid) {
            final FakeKeyformBindingSource b = bindingsByGuid.get(paramGuid);
            return b == null ? List.of() : List.copyOf(b.keys);
        }

        public List<FakeKeyformBindingSource> getKeyformBindings() {
            return List.copyOf(bindingsByGuid.values());
        }

        public void addKey(final float key, final FakeGuid paramGuid) {
            final FakeKeyformBindingSource existing = bindingsByGuid.computeIfAbsent(
                    paramGuid.value, g -> new FakeKeyformBindingSource(new FakeGuid(g), List.of()));
            if (!existing.keys.contains(key)) {
                existing.keys.add(key);
            }
        }
    }

    private static final class FakeParameterControllableHandler {
        final AtomicInteger undoCalls = new AtomicInteger();

        public Object createUndoForKeyformGridEdit(final String label) {
            undoCalls.incrementAndGet();
            return "grid-undo:" + label;
        }
    }

    private static final class FakeMorphTarget {
        final FakeGuid parameterGuid;
        final Float keyValue;

        FakeMorphTarget(final FakeGuid parameterGuid, final Float keyValue) {
            this.parameterGuid = parameterGuid;
            this.keyValue = keyValue;
        }

        public FakeGuid getParameterGuid() {
            return parameterGuid;
        }

        public Float getKeyValue() {
            return keyValue;
        }
    }

    private static final class FakeConstraintSet {
        final List<String> entries = new ArrayList<>();

        public void clear() {
            entries.clear();
        }
    }

    private static final class FakeMorphTargetSet {
        final List<FakeMorphTarget> morphTargets = new ArrayList<>();
        final FakeConstraintSet constraints = new FakeConstraintSet();

        public List<FakeMorphTarget> getMorphTargets() {
            return List.copyOf(morphTargets);
        }

        public FakeConstraintSet getConstraints() {
            return constraints;
        }
    }

    private static final class FakeCopyHelper {
        public static Object copy(final Object source, final Object ctx, final int mask, final Object marker) {
            final FakeConstraintSet src = (FakeConstraintSet) source;
            final FakeConstraintSet copy = new FakeConstraintSet();
            copy.entries.addAll(src.entries);
            return copy;
        }

        public static void reinit(
                final Object target, final Object snapshot, final Object ctx, final int mask, final Object marker) {
            final FakeConstraintSet dst = (FakeConstraintSet) target;
            final FakeConstraintSet src = (FakeConstraintSet) snapshot;
            dst.entries.clear();
            dst.entries.addAll(src.entries);
        }
    }

    private static final class FakeFormAnimationGuard {
        public static final FakeFormAnimationGuard INSTANCE = new FakeFormAnimationGuard();
        final AtomicBoolean allowDelete = new AtomicBoolean(true);

        public boolean canDelete(final FakeModelSource modelSource, final List<?> sources) {
            return allowDelete.get();
        }
    }

    public static final class FakeKeyformParam {
        final FakeGuid paramGuid;
        final List<Float> keys;

        public FakeKeyformParam(final FakeGuid paramGuid, final List<Float> keys) {
            this.paramGuid = paramGuid;
            this.keys = List.copyOf(keys);
        }
    }

    private static final class FakeKeyformUtils {
        public static final FakeKeyformUtils INSTANCE = new FakeKeyformUtils();
        final AtomicInteger addKeysCalls = new AtomicInteger();

        public void addKeys(final FakeObject target, final List<?> keyParams) {
            addKeysCalls.incrementAndGet();
            for (final Object raw : keyParams) {
                final FakeKeyformParam param = (FakeKeyformParam) raw;
                for (final Float key : param.keys) {
                    target.keyformGrid.addKey(key, param.paramGuid);
                }
            }
        }
    }

    private static final class FakeMorphTargetUtils {
        public static final FakeMorphTargetUtils INSTANCE = new FakeMorphTargetUtils();

        public FakeMorphTarget addMorphTarget(
                final FakeModel model,
                final FakeObject target,
                final float keyValue,
                final FakeGuid paramGuid,
                final FakeEdit edit) {
            final FakeMorphTarget created = new FakeMorphTarget(paramGuid, keyValue);
            target.morphTargetSet.morphTargets.add(created);
            edit.addUndoable("morph-undo:" + target.id.value + ":" + paramGuid.value, true);
            return created;
        }
    }

    private static final class FakeConstraintMigrationHelper {
        public static final FakeConstraintMigrationHelper INSTANCE = new FakeConstraintMigrationHelper();

        public Map<FakeObject, List<FakeDeformer>> collectDescendants(final FakeModel model, final List<?> deformers) {
            final Map<FakeObject, List<FakeDeformer>> map = new LinkedHashMap<>();
            for (final Object raw : deformers) {
                final FakeDeformer deformer = (FakeDeformer) raw;
                for (final FakeObject child : deformer.directChildren) {
                    map.put(child, List.of(deformer));
                }
            }
            return map;
        }

        public void migrate(final Map<?, ?> descendantMap, final List<?> priorityList, final FakeEdit edit) {
            for (final Map.Entry<?, ?> entry : descendantMap.entrySet()) {
                final FakeObject descendant = (FakeObject) entry.getKey();
                final List<?> ancestors = (List<?>) entry.getValue();
                for (final Object rawAncestor : ancestors) {
                    final FakeDeformer ancestor = (FakeDeformer) rawAncestor;
                    if (!ancestor.morphTargetSet.constraints.entries.isEmpty()) {
                        descendant.morphTargetSet.constraints.entries.addAll(
                                ancestor.morphTargetSet.constraints.entries);
                        edit.addUndoable("constraint-undo:" + descendant.id.value, true);
                    }
                }
            }
        }
    }

    private static final class FakeParameterSource {
        final FakeGuid guid;
        final FakeId id;

        FakeParameterSource(final String guid, final String id) {
            this.guid = new FakeGuid(guid);
            this.id = new FakeId(id);
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public FakeId getId() {
            return id;
        }
    }

    private static final class FakeParameter {
        final FakeParameterSource source;

        FakeParameter(final String guid, final String id) {
            this.source = new FakeParameterSource(guid, id);
        }

        public FakeParameterSource getSource() {
            return source;
        }
    }

    private static final class FakeParameterSet {
        final List<FakeParameter> parameters = new ArrayList<>();

        public List<FakeParameter> getParameters() {
            return parameters;
        }
    }

    private static final class FakeModel {
        final FakeParameterSet parameterSet = new FakeParameterSet();

        public FakeParameterSet getParameterSet() {
            return parameterSet;
        }
    }

    private static class FakeObject {
        final FakeId id;
        final FakeGuid guid;
        final FakeObject parentDeformer;
        final FakeKeyformGridSource keyformGrid = new FakeKeyformGridSource();
        final FakeParameterControllableHandler handler = new FakeParameterControllableHandler();
        final FakeMorphTargetSet morphTargetSet = new FakeMorphTargetSet();

        FakeObject(final String id, final String guid, final FakeObject parentDeformer) {
            this.id = new FakeId(id);
            this.guid = new FakeGuid(guid);
            this.parentDeformer = parentDeformer;
        }

        public FakeId getId() {
            return id;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public FakeObject getTargetDeformerSource() {
            return parentDeformer;
        }

        public FakeKeyformGridSource getKeyformGridSource() {
            return keyformGrid;
        }

        public FakeParameterControllableHandler getHandler() {
            return handler;
        }

        public FakeMorphTargetSet getMorphTargetSet() {
            return morphTargetSet;
        }
    }

    private static final class FakeDrawable extends FakeObject {
        FakeDrawable(final String id, final String guid, final FakeObject parentDeformer) {
            super(id, guid, parentDeformer);
        }
    }

    private static final class FakeArtPath extends FakeObject {
        FakeArtPath(final String id, final String guid, final FakeObject parentDeformer) {
            super(id, guid, parentDeformer);
        }
    }

    private static class FakeDeformer extends FakeObject {
        boolean lockedInHierarchy;
        final List<FakeObject> directChildren = new ArrayList<>();

        FakeDeformer(
                final String id, final String guid, final FakeObject parentDeformer, final boolean lockedInHierarchy) {
            super(id, guid, parentDeformer);
            this.lockedInHierarchy = lockedInHierarchy;
        }

        public boolean isLockedInHierarchy() {
            return lockedInHierarchy;
        }

        public List<FakeObject> getDeformerChildren() {
            return List.copyOf(directChildren);
        }
    }

    private static final class FakeWarp extends FakeDeformer {
        FakeWarp(final String id, final String guid, final FakeObject parentDeformer, final boolean lockedInHierarchy) {
            super(id, guid, parentDeformer, lockedInHierarchy);
        }

        public int getRow() {
            return 3;
        }

        public int getCol() {
            return 3;
        }
    }

    private static final class FakeRotation extends FakeDeformer {
        FakeRotation(
                final String id, final String guid, final FakeObject parentDeformer, final boolean lockedInHierarchy) {
            super(id, guid, parentDeformer, lockedInHierarchy);
        }
    }

    private static final class FakeModelHandler {
        final FakeModelSource owner;
        final AtomicInteger deleteCalls = new AtomicInteger();
        final AtomicBoolean lastReflectFlag = new AtomicBoolean();
        final AtomicBoolean parentConstraintsEmptyDuringDelete = new AtomicBoolean();
        final AtomicBoolean failOnDelete = new AtomicBoolean();

        FakeModelHandler(final FakeModelSource owner) {
            this.owner = owner;
        }

        public Object deleteAndReflect(final List<?> sources, final Object model, final boolean reflect) {
            deleteCalls.incrementAndGet();
            lastReflectFlag.set(reflect);
            if (!sources.isEmpty() && sources.get(0) instanceof FakeDeformer deformer) {
                parentConstraintsEmptyDuringDelete.set(deformer.morphTargetSet.constraints.entries.isEmpty());
            }
            if (failOnDelete.get()) {
                throw new IllegalStateException("Simulated ModelHandler.a failure");
            }
            owner.deformers.removeAll(sources);
            owner.allObjects.removeAll(sources);
            return "model-handler-undo";
        }
    }

    private static final class FakeModelSource {
        final List<FakeDeformer> deformers = new ArrayList<>();
        final List<FakeObject> allObjects = new ArrayList<>();
        final FakeModelHandler handler = new FakeModelHandler(this);
        final AtomicInteger updateInstancesCalls = new AtomicInteger();

        public List<FakeDeformer> getAllDeformers() {
            return deformers;
        }

        public List<FakeObject> getAllObjects() {
            return allObjects;
        }

        public FakeModelHandler getModelHandler() {
            return handler;
        }

        public void updateInstances() {
            updateInstancesCalls.incrementAndGet();
        }
    }

    private static final class DeleteAndReflectFixture implements EditorAuthoringTransactionCoordinator.Host {
        final FakeModelSource modelSource = new FakeModelSource();
        final FakeModelHandler modelHandler = modelSource.handler;
        final FakeModel model = new FakeModel();
        final FakeDeformer targetDeformer = new FakeWarp("WarpParent", "guid-parent", null, false);
        final FakeDrawable meshChild = new FakeDrawable("ArtMeshChild", "guid-mesh-child", targetDeformer);
        final FakeWarp warpChild = new FakeWarp("WarpChild", "guid-warp-child", targetDeformer, false);
        final FakeRotation rotChild = new FakeRotation("RotChild", "guid-rot-child", targetDeformer, false);
        final FakeEdit edit = new FakeEdit();
        final AtomicInteger beginEditCalls = new AtomicInteger();
        final AtomicInteger endEditCommits = new AtomicInteger();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(this);
        final VerifiedMemberResolver editorResolver;
        final VerifiedMemberResolver lifecycleResolver;
        int historyRev = 1;

        DeleteAndReflectFixture() {
            this(DeleteAndReflectTier.V5304);
        }

        DeleteAndReflectFixture(final DeleteAndReflectTier tier) {
            FakeFormAnimationGuard.INSTANCE.allowDelete.set(true);
            FakeKeyformUtils.INSTANCE.addKeysCalls.set(0);

            final FakeWarp unrelated = new FakeWarp("Unrelated", "guid-other", null, false);
            final FakeDrawable meshOther = new FakeDrawable("ArtMeshOther", "guid-mesh-other", unrelated);

            targetDeformer.directChildren.addAll(List.of(meshChild, warpChild, rotChild));
            modelSource.deformers.addAll(List.of(targetDeformer, warpChild, rotChild, unrelated));
            modelSource.allObjects.addAll(
                    List.of(targetDeformer, meshChild, warpChild, rotChild, unrelated, meshOther));
            model.parameterSet.parameters.addAll(List.of(
                    new FakeParameter("guid-param-x", "ParamAngleX"),
                    new FakeParameter("guid-param-y", "ParamAngleY"),
                    new FakeParameter("guid-param-bs", "ParamBlendSmile")));

            final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
            final String guidDesc = "L" + EditorTestFixtures.internal(FakeGuid.class) + ";";
            final String idDesc = "L" + EditorTestFixtures.internal(FakeId.class) + ";";
            final String objDesc = "L" + EditorTestFixtures.internal(FakeObject.class) + ";";
            final String handlerDesc = "L" + EditorTestFixtures.internal(FakeParameterControllableHandler.class) + ";";
            final String gridDesc = "L" + EditorTestFixtures.internal(FakeKeyformGridSource.class) + ";";
            final String morphSetDesc = "L" + EditorTestFixtures.internal(FakeMorphTargetSet.class) + ";";
            final String constraintSetDesc = "L" + EditorTestFixtures.internal(FakeConstraintSet.class) + ";";
            final String paramSetDesc = "L" + EditorTestFixtures.internal(FakeParameterSet.class) + ";";
            final String paramSourceDesc = "L" + EditorTestFixtures.internal(FakeParameterSource.class) + ";";

            final List<StaticSelector> editorSelectors = List.of(
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.id",
                            FakeObject.class,
                            "getId",
                            "()" + idDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.id.value", FakeId.class, "getValue", "()Ljava/lang/String;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.guid",
                            FakeObject.class,
                            "getGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.guid.value", FakeGuid.class, "getValue", "()Ljava/lang/String;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                            FakeObject.class,
                            "getTargetDeformerSource",
                            "()" + objDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                            FakeDeformer.class,
                            "isLockedInHierarchy",
                            "()Z"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.handler",
                            FakeObject.class,
                            "getHandler",
                            "()" + handlerDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.keyform-grid.bindings",
                            FakeKeyformGridSource.class,
                            "getKeyformBindings",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.keyform-binding.parameter-guid",
                            FakeKeyformBindingSource.class,
                            "getParameterGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.morph-target-set.morph-targets",
                            FakeMorphTargetSet.class,
                            "getMorphTargets",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.morph-target-set.constraints",
                            FakeMorphTargetSet.class,
                            "getConstraints",
                            "()" + constraintSetDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.morph-target.parameter-guid",
                            FakeMorphTarget.class,
                            "getParameterGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.morph-target.key-value",
                            FakeMorphTarget.class,
                            "getKeyValue",
                            "()Ljava/lang/Float;"),
                    StaticSelector.staticMethod(
                            "cubism.editor-model.copy-helper.copy",
                            EditorTestFixtures.internal(FakeCopyHelper.class),
                            "copy",
                            "(Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)Ljava/lang/Object;",
                            StaticSelector.ACCESS_PUBLIC),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model.parameter-set",
                            FakeModel.class,
                            "getParameterSet",
                            "()" + paramSetDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-set.parameters",
                            FakeParameterSet.class,
                            "getParameters",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter.source",
                            FakeParameter.class,
                            "getSource",
                            "()" + paramSourceDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-source.guid",
                            FakeParameterSource.class,
                            "getGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-source.id",
                            FakeParameterSource.class,
                            "getId",
                            "()" + idDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model-source.all-deformers",
                            FakeModelSource.class,
                            "getAllDeformers",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model-source.all-objects",
                            FakeModelSource.class,
                            "getAllObjects",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model-source.handler",
                            FakeModelSource.class,
                            "getModelHandler",
                            "()L" + EditorTestFixtures.internal(FakeModelHandler.class) + ";"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model-source.update-instances",
                            FakeModelSource.class,
                            "updateInstances",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.undo.add", FakeEdit.class, "addUndoable", "(Ljava/lang/Object;Z)Z"),
                    StaticSelector.classSelector(
                            "cubism.editor-model.art-mesh-source.class",
                            EditorTestFixtures.internal(FakeDrawable.class)),
                    StaticSelector.classSelector(
                            "cubism.editor-model.warp-source.class", EditorTestFixtures.internal(FakeWarp.class)),
                    StaticSelector.classSelector(
                            "cubism.editor-model.rotation-source.class",
                            EditorTestFixtures.internal(FakeRotation.class)),
                    StaticSelector.classSelector(
                            "cubism.editor-model.art-path-source.class",
                            EditorTestFixtures.internal(FakeArtPath.class)));
            this.editorResolver = TestVerifiedResolvers.create(
                    tier.version,
                    "fixture-editor",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of(
                            "cubism.editor-model.objects.read",
                            editorSelectors.stream().map(StaticSelector::alias).toList()),
                    editorSelectors,
                    cl);

            final String guardInternal = EditorTestFixtures.internal(FakeFormAnimationGuard.class);
            final String modelSourceDesc = "L" + EditorTestFixtures.internal(FakeModelSource.class) + ";";
            final String modelDesc = "L" + EditorTestFixtures.internal(FakeModel.class) + ";";
            final String editDesc = "L" + EditorTestFixtures.internal(FakeEdit.class) + ";";

            final List<StaticSelector> lifecycleSelectors = new ArrayList<>(List.of(
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.model-handler.class",
                            EditorTestFixtures.internal(FakeModelHandler.class)),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.model-handler.delete-and-reflect",
                            FakeModelHandler.class,
                            "deleteAndReflect",
                            "(Ljava/util/List;Ljava/lang/Object;Z)Ljava/lang/Object;"),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.model-handler.undo-add-or-remove-deformer.class",
                            EditorTestFixtures.internal(Object.class)),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.deformer-helper.class",
                            EditorTestFixtures.internal(Object.class)),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.deformer-helper.instance",
                            EditorTestFixtures.internal(Object.class)),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.deformer-helper.delete-and-reflect",
                            EditorTestFixtures.internal(Object.class)),
                    StaticSelector.classSelector("cubism.deformer-lifecycle.form-animation-guard.class", guardInternal),
                    StaticSelector.field(
                            "cubism.deformer-lifecycle.form-animation-guard.instance",
                            guardInternal,
                            "INSTANCE",
                            "L" + guardInternal + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.form-animation-guard.can-delete",
                            FakeFormAnimationGuard.class,
                            "canDelete",
                            "(" + modelSourceDesc + "Ljava/util/List;)Z"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.deformer-source.deformer-children",
                            FakeDeformer.class,
                            "getDeformerChildren",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.parameter-controllable-source.keyform-grid-source",
                            FakeObject.class,
                            "getKeyformGridSource",
                            "()" + gridDesc),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.parameter-controllable-handler.create-undo-keyform-grid-edit",
                            FakeParameterControllableHandler.class,
                            "createUndoForKeyformGridEdit",
                            "(Ljava/lang/String;)Ljava/lang/Object;"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.keyform-binding-source.keys",
                            FakeKeyformBindingSource.class,
                            "getKeys",
                            "()Ljava/util/List;")));

            if (tier == DeleteAndReflectTier.V50) {
                lifecycleSelectors.add(EditorTestFixtures.method(
                        "cubism.deformer-lifecycle.keyform-grid-source.add-key",
                        FakeKeyformGridSource.class,
                        "addKey",
                        "(F" + guidDesc + ")V"));
            } else {
                final String kuInternal = EditorTestFixtures.internal(FakeKeyformUtils.class);
                final String kpInternal = EditorTestFixtures.internal(FakeKeyformParam.class);
                lifecycleSelectors.addAll(List.of(
                        StaticSelector.classSelector("cubism.deformer-lifecycle.keyform-utils.class", kuInternal),
                        StaticSelector.field(
                                "cubism.deformer-lifecycle.keyform-utils.instance",
                                kuInternal,
                                "INSTANCE",
                                "L" + kuInternal + ";",
                                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                        EditorTestFixtures.method(
                                "cubism.deformer-lifecycle.keyform-utils.add-keys",
                                FakeKeyformUtils.class,
                                "addKeys",
                                "(" + objDesc + "Ljava/util/List;)V"),
                        StaticSelector.classSelector(
                                "cubism.deformer-lifecycle.keyform-utils.key-param.class", kpInternal),
                        StaticSelector.constructor(
                                "cubism.deformer-lifecycle.keyform-utils.key-param.init",
                                kpInternal,
                                "(" + guidDesc + "Ljava/util/List;)V",
                                StaticSelector.ACCESS_PUBLIC)));
            }

            if (tier == DeleteAndReflectTier.V5304) {
                final String mtuInternal = EditorTestFixtures.internal(FakeMorphTargetUtils.class);
                final String mtDesc = "L" + EditorTestFixtures.internal(FakeMorphTarget.class) + ";";
                final String cmhInternal = EditorTestFixtures.internal(FakeConstraintMigrationHelper.class);
                lifecycleSelectors.addAll(List.of(
                        EditorTestFixtures.method(
                                "cubism.deformer-lifecycle.parameter-controllable-source.morph-target-set",
                                FakeObject.class,
                                "getMorphTargetSet",
                                "()" + morphSetDesc),
                        StaticSelector.classSelector("cubism.deformer-lifecycle.morph-target-utils.class", mtuInternal),
                        StaticSelector.field(
                                "cubism.deformer-lifecycle.morph-target-utils.instance",
                                mtuInternal,
                                "INSTANCE",
                                "L" + mtuInternal + ";",
                                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                        EditorTestFixtures.method(
                                "cubism.deformer-lifecycle.morph-target-utils.add-morph-target",
                                FakeMorphTargetUtils.class,
                                "addMorphTarget",
                                "(" + modelDesc + objDesc + "F" + guidDesc + editDesc + ")" + mtDesc),
                        StaticSelector.classSelector(
                                "cubism.deformer-lifecycle.morph-constraint-set.class",
                                EditorTestFixtures.internal(FakeConstraintSet.class)),
                        EditorTestFixtures.method(
                                "cubism.deformer-lifecycle.morph-constraint-set.clear",
                                FakeConstraintSet.class,
                                "clear",
                                "()V"),
                        StaticSelector.staticMethod(
                                "cubism.deformer-lifecycle.copyable-helper.reinit",
                                EditorTestFixtures.internal(FakeCopyHelper.class),
                                "reinit",
                                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.classSelector(
                                "cubism.deformer-lifecycle.constraint-migration-helper.class", cmhInternal),
                        StaticSelector.field(
                                "cubism.deformer-lifecycle.constraint-migration-helper.instance",
                                cmhInternal,
                                "INSTANCE",
                                "L" + cmhInternal + ";",
                                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                        EditorTestFixtures.method(
                                "cubism.deformer-lifecycle.constraint-migration-helper.collect-descendants",
                                FakeConstraintMigrationHelper.class,
                                "collectDescendants",
                                "(" + modelDesc + "Ljava/util/List;)Ljava/util/Map;"),
                        EditorTestFixtures.method(
                                "cubism.deformer-lifecycle.constraint-migration-helper.migrate",
                                FakeConstraintMigrationHelper.class,
                                "migrate",
                                "(Ljava/util/Map;Ljava/util/List;" + editDesc + ")V")));
            }

            this.lifecycleResolver = TestVerifiedResolvers.create(
                    tier.version,
                    "fixture-lifecycle",
                    Set.of("cubism.deformer.lifecycle.delete-and-reflect"),
                    Map.of(
                            "cubism.deformer.lifecycle.delete-and-reflect",
                            lifecycleSelectors.stream()
                                    .map(StaticSelector::alias)
                                    .toList()),
                    lifecycleSelectors,
                    cl);
        }

        List<FakeObject> directChildren() {
            return List.of(meshChild, warpChild, rotChild);
        }

        EditorAuthoringTransactionCoordinator.Binding binding() {
            return new EditorAuthoringTransactionCoordinator.Binding(
                    "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding b) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding b) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1L, historyRev, 0, List.of(), false, false);
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding b, final String label) {
            beginEditCalls.incrementAndGet();
            return edit;
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding b, final Object e, final boolean abort) {
            if (!abort) {
                endEditCommits.incrementAndGet();
                historyRev++;
            }
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding b, final Object e) {}

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding b,
                final Set<EditorRefreshRequirement> requirements) {}

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding b,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return Optional.of("entry-" + historyRev);
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return "diag-" + code;
        }
    }

    @Test
    void originalShapeReadHonorsIsAvailableAndMapsWarpAndRotationSnapshots() {
        final OriginalShapeFixture f = new OriginalShapeFixture();

        // Null original shape -> absent.
        f.deformer.originalShape = null;
        assertFalse(NativeDeformerLifecycleBridge.hasOriginalShapeWithLifecycle(f.lifecycleResolver, f.deformer));
        assertEquals(
                Optional.empty(),
                NativeDeformerLifecycleBridge.originalShapeWithLifecycle(f.lifecycleResolver, f.deformer));

        // Non-null shell with isAvailable() == false -> hasOriginalShape is false, snapshot reflects available=false.
        final ZonedDateTime ts = ZonedDateTime.parse("2026-04-01T12:30:00Z");
        final FakeWarpOriginalShape unavailable = new FakeWarpOriginalShape(
                FakeCreationMethod.NOT_INITIALIZED, true, null, false, 2, 3, new float[] {1.0f, 2.0f});
        f.deformer.originalShape = unavailable;
        assertFalse(NativeDeformerLifecycleBridge.hasOriginalShapeWithLifecycle(f.lifecycleResolver, f.deformer));
        final Deformer.OriginalShape unavailSnap = NativeDeformerLifecycleBridge.originalShapeWithLifecycle(
                        f.lifecycleResolver, f.deformer)
                .orElseThrow();
        assertFalse(unavailSnap.available());
        assertEquals(Deformer.OriginalShape.CreationMethod.NOT_INITIALIZED, unavailSnap.creationMethod());
        assertEquals(Optional.empty(), unavailSnap.lastUpdatedTime());

        // Available WarpDeformerOriginalShape snapshot.
        final FakeWarpOriginalShape warpShape = new FakeWarpOriginalShape(
                FakeCreationMethod.MANUAL, true, ts, true, 2, 3, new float[] {-10.5f, 20.25f, 30.0f, -40.5f});
        f.deformer.originalShape = warpShape;
        assertTrue(NativeDeformerLifecycleBridge.hasOriginalShapeWithLifecycle(f.lifecycleResolver, f.deformer));
        final Deformer.OriginalShape readWarp = NativeDeformerLifecycleBridge.originalShapeWithLifecycle(
                        f.lifecycleResolver, f.deformer)
                .orElseThrow();
        assertTrue(readWarp instanceof Deformer.OriginalShape.Warp);
        final Deformer.OriginalShape.Warp warp = (Deformer.OriginalShape.Warp) readWarp;
        assertEquals(Deformer.OriginalShape.CreationMethod.MANUAL, warp.creationMethod());
        assertTrue(warp.autoRefreshAvailable());
        assertTrue(warp.available());
        assertEquals(Optional.of(ts.toInstant()), warp.lastUpdatedTime());
        assertEquals(2, warp.col());
        assertEquals(3, warp.row());
        assertEquals(List.of(new Point2(-10.5f, 20.25f), new Point2(30.0f, -40.5f)), warp.positions());

        // Available RotationDeformerOriginalShape snapshot.
        final FakeRotationOriginalShape rotShape = new FakeRotationOriginalShape(
                FakeCreationMethod.AFTER_KEY_ADDED,
                false,
                ts,
                true,
                10.0f,
                45.0f,
                1.5f,
                12.5f,
                20.0f,
                true,
                false,
                new float[] {12.5f, -4.25f});
        f.deformer.originalShape = rotShape;
        assertTrue(NativeDeformerLifecycleBridge.hasOriginalShapeWithLifecycle(f.lifecycleResolver, f.deformer));
        final Deformer.OriginalShape readRot = NativeDeformerLifecycleBridge.originalShapeWithLifecycle(
                        f.lifecycleResolver, f.deformer)
                .orElseThrow();
        assertTrue(readRot instanceof Deformer.OriginalShape.Rotation);
        final Deformer.OriginalShape.Rotation rot = (Deformer.OriginalShape.Rotation) readRot;
        assertEquals(Deformer.OriginalShape.CreationMethod.AFTER_KEY_ADDED, rot.creationMethod());
        assertFalse(rot.autoRefreshAvailable());
        assertTrue(rot.available());
        assertEquals(Optional.of(ts.toInstant()), rot.lastUpdatedTime());
        assertEquals(10.0f, rot.baseAngle());
        assertEquals(45.0f, rot.globalAngle());
        assertEquals(1.5f, rot.globalScale());
        assertEquals(12.5f, rot.circleRadiusTimesScale());
        assertEquals(20.0f, rot.handleLength());
        assertTrue(rot.reflectX());
        assertFalse(rot.reflectY());
        assertEquals(List.of(new Point2(12.5f, -4.25f)), rot.positions());
    }

    @Test
    void setAndLockOriginalShapeAutoRefreshCapturePreMutationUndoAndSupportUndoRedo() {
        final OriginalShapeFixture f = new OriginalShapeFixture();
        final ZonedDateTime ts = ZonedDateTime.parse("2026-04-01T12:30:00Z");
        final FakeWarpOriginalShape warpShape = new FakeWarpOriginalShape(
                FakeCreationMethod.DEFORMER_CREATED, true, ts, true, 1, 1, new float[] {0.0f, 0.0f});
        f.deformer.originalShape = warpShape;

        // 1. Disable auto-refresh.
        NativeDeformerLifecycleBridge.setOriginalShapeAutoRefresh(
                f.editorResolver,
                f.lifecycleResolver,
                (id, m) -> {},
                f.coordinator,
                f::binding,
                "model-1",
                f.modelSource,
                f.model,
                "Warp1",
                f.deformer,
                false);
        assertFalse(warpShape.autoRefreshAvailable);
        assertEquals(1, f.beginEditCalls.get());
        assertEquals(1, f.endEditCommits.get());
        assertEquals(1, f.modelSource.updateInstancesCalls.get());
        assertEquals(1, f.edit.undoables.size());
        final FakeOriginalShapeUndo disableUndo = (FakeOriginalShapeUndo) f.edit.undoables.get(0);
        assertTrue(
                disableUndo.capturedAutoRefreshBeforeMutation,
                "DeformerOriginalShapeUndo must be constructed BEFORE mutating autoRefreshAvailable");

        // Undo restores true; redo restores false.
        disableUndo.undo();
        assertTrue(warpShape.autoRefreshAvailable);
        disableUndo.redo();
        assertFalse(warpShape.autoRefreshAvailable);

        // 2. Re-enable auto-refresh.
        NativeDeformerLifecycleBridge.setOriginalShapeAutoRefresh(
                f.editorResolver,
                f.lifecycleResolver,
                (id, m) -> {},
                f.coordinator,
                f::binding,
                "model-1",
                f.modelSource,
                f.model,
                "Warp1",
                f.deformer,
                true);
        assertTrue(warpShape.autoRefreshAvailable);
        assertEquals(2, f.beginEditCalls.get());
        assertEquals(2, f.endEditCommits.get());
        assertEquals(2, f.modelSource.updateInstancesCalls.get());
        assertEquals(2, f.edit.undoables.size());
        final FakeOriginalShapeUndo enableUndo = (FakeOriginalShapeUndo) f.edit.undoables.get(1);
        assertFalse(enableUndo.capturedAutoRefreshBeforeMutation);

        // 3. Lock auto-refresh.
        NativeDeformerLifecycleBridge.lockOriginalShapeAutoRefresh(
                f.editorResolver,
                f.lifecycleResolver,
                (id, m) -> {},
                f.coordinator,
                f::binding,
                "model-1",
                f.modelSource,
                f.model,
                "Warp1",
                f.deformer);
        assertFalse(warpShape.autoRefreshAvailable);
        assertTrue(warpShape.lockCalled);
        assertEquals(3, f.beginEditCalls.get());
        assertEquals(3, f.endEditCommits.get());
        assertEquals(3, f.modelSource.updateInstancesCalls.get());
        assertEquals(3, f.edit.undoables.size());
        final FakeOriginalShapeUndo lockUndo = (FakeOriginalShapeUndo) f.edit.undoables.get(2);
        assertTrue(lockUndo.capturedAutoRefreshBeforeMutation);
        lockUndo.undo();
        assertTrue(warpShape.autoRefreshAvailable);

        // 4. Fails closed with IllegalStateException before opening transaction when unavailable.
        warpShape.available = false;
        assertThrows(
                IllegalStateException.class,
                () -> NativeDeformerLifecycleBridge.setOriginalShapeAutoRefresh(
                        f.editorResolver,
                        f.lifecycleResolver,
                        (id, m) -> {},
                        f.coordinator,
                        f::binding,
                        "model-1",
                        f.modelSource,
                        f.model,
                        "Warp1",
                        f.deformer,
                        true));
        assertThrows(
                IllegalStateException.class,
                () -> NativeDeformerLifecycleBridge.lockOriginalShapeAutoRefresh(
                        f.editorResolver,
                        f.lifecycleResolver,
                        (id, m) -> {},
                        f.coordinator,
                        f::binding,
                        "model-1",
                        f.modelSource,
                        f.model,
                        "Warp1",
                        f.deformer));
        assertEquals(3, f.beginEditCalls.get());
        assertEquals(3, f.modelSource.updateInstancesCalls.get());
    }

    @Test
    void originalShapeRestoreUpdateDeleteRefreshModelOnceAndSkipRefreshOnFailure() {
        final ZonedDateTime ts = ZonedDateTime.parse("2026-04-01T12:30:00Z");

        // 1. restoreOriginalShape: single refresh on success, zero refresh when admit fails.
        final OriginalShapeFixture restoreFixture = new OriginalShapeFixture();
        restoreFixture.deformer.originalShape = new FakeWarpOriginalShape(
                FakeCreationMethod.MANUAL, true, ts, true, 2, 2, new float[] {0.0f, 0.0f});
        NativeDeformerLifecycleBridge.restoreOriginalShape(
                restoreFixture.editorResolver,
                restoreFixture.lifecycleResolver,
                (id, m) -> {},
                restoreFixture.coordinator,
                restoreFixture::binding,
                "model-1",
                restoreFixture.modelSource,
                restoreFixture.model,
                "Warp1",
                restoreFixture.deformer);
        assertEquals(1, FakeOriginalShapeHelper.INSTANCE.restoreCalls.get());
        assertEquals(1, restoreFixture.modelSource.updateInstancesCalls.get());

        final OriginalShapeFixture restoreFailFixture = new OriginalShapeFixture();
        restoreFailFixture.deformer.originalShape = new FakeWarpOriginalShape(
                FakeCreationMethod.MANUAL, true, ts, true, 2, 2, new float[] {0.0f, 0.0f});
        FakeOriginalShapeHelper.INSTANCE.failNext.set(true);
        assertThrows(
                RuntimeException.class,
                () -> NativeDeformerLifecycleBridge.restoreOriginalShape(
                        restoreFailFixture.editorResolver,
                        restoreFailFixture.lifecycleResolver,
                        (id, m) -> {},
                        restoreFailFixture.coordinator,
                        restoreFailFixture::binding,
                        "model-1",
                        restoreFailFixture.modelSource,
                        restoreFailFixture.model,
                        "Warp1",
                        restoreFailFixture.deformer));
        assertEquals(0, restoreFailFixture.modelSource.updateInstancesCalls.get());

        // 2. updateOriginalShape: single refresh on success, zero refresh when admit fails.
        final OriginalShapeFixture updateFixture = new OriginalShapeFixture();
        NativeDeformerLifecycleBridge.updateOriginalShape(
                updateFixture.editorResolver,
                updateFixture.lifecycleResolver,
                (id, m) -> {},
                updateFixture.coordinator,
                updateFixture::binding,
                "model-1",
                updateFixture.modelSource,
                updateFixture.model,
                "Warp1",
                updateFixture.deformerInstance);
        assertEquals(1, FakeOriginalShapeHelper.INSTANCE.updateCalls.get());
        assertEquals(1, updateFixture.modelSource.updateInstancesCalls.get());

        final OriginalShapeFixture updateFailFixture = new OriginalShapeFixture();
        FakeOriginalShapeHelper.INSTANCE.failNext.set(true);
        assertThrows(
                RuntimeException.class,
                () -> NativeDeformerLifecycleBridge.updateOriginalShape(
                        updateFailFixture.editorResolver,
                        updateFailFixture.lifecycleResolver,
                        (id, m) -> {},
                        updateFailFixture.coordinator,
                        updateFailFixture::binding,
                        "model-1",
                        updateFailFixture.modelSource,
                        updateFailFixture.model,
                        "Warp1",
                        updateFailFixture.deformerInstance));
        assertEquals(0, updateFailFixture.modelSource.updateInstancesCalls.get());

        // 3. deleteOriginalShape: single refresh on success, zero refresh when admit fails.
        final OriginalShapeFixture deleteFixture = new OriginalShapeFixture();
        deleteFixture.deformer.originalShape = new FakeWarpOriginalShape(
                FakeCreationMethod.MANUAL, true, ts, true, 2, 2, new float[] {0.0f, 0.0f});
        NativeDeformerLifecycleBridge.deleteOriginalShape(
                deleteFixture.editorResolver,
                deleteFixture.lifecycleResolver,
                (id, m) -> {},
                deleteFixture.coordinator,
                deleteFixture::binding,
                "model-1",
                deleteFixture.modelSource,
                deleteFixture.model,
                "Warp1",
                deleteFixture.deformer);
        assertEquals(1, FakeOriginalShapeHelper.INSTANCE.deleteCalls.get());
        assertEquals(1, deleteFixture.modelSource.updateInstancesCalls.get());

        final OriginalShapeFixture deleteFailFixture = new OriginalShapeFixture();
        deleteFailFixture.deformer.originalShape = new FakeWarpOriginalShape(
                FakeCreationMethod.MANUAL, true, ts, true, 2, 2, new float[] {0.0f, 0.0f});
        FakeOriginalShapeHelper.INSTANCE.failNext.set(true);
        assertThrows(
                RuntimeException.class,
                () -> NativeDeformerLifecycleBridge.deleteOriginalShape(
                        deleteFailFixture.editorResolver,
                        deleteFailFixture.lifecycleResolver,
                        (id, m) -> {},
                        deleteFailFixture.coordinator,
                        deleteFailFixture::binding,
                        "model-1",
                        deleteFailFixture.modelSource,
                        deleteFailFixture.model,
                        "Warp1",
                        deleteFailFixture.deformer));
        assertEquals(0, deleteFailFixture.modelSource.updateInstancesCalls.get());
    }

    @Test
    void autoCreateSmartExpandAndAddRotationParameterRefreshModelOnceAndSkipRefreshOnFailure() {
        // 1. autoCreate: single refresh on success, zero refresh when admit fails.
        final LifecycleWriteFixture autoCreateFixture = new LifecycleWriteFixture(true);
        final AutoCreateDeformersResult created = NativeDeformerLifecycleBridge.autoCreate(
                autoCreateFixture.editorResolver,
                autoCreateFixture.lifecycleResolver,
                (id, m) -> {},
                autoCreateFixture.coordinator,
                autoCreateFixture::binding,
                "model-1",
                autoCreateFixture.modelSource,
                autoCreateFixture.model,
                Map.of(new ArtMeshId("ArtMesh1"), AutoDeformerSlot.FACE));
        assertEquals(Map.of(AutoDeformerSlot.FACE, new DeformerId("WarpFace")), created.createdDeformers());
        assertEquals(1, autoCreateFixture.modelSource.updateInstancesCalls.get());

        final LifecycleWriteFixture autoCreateFailFixture = new LifecycleWriteFixture(true);
        FakeAutoCreateCreator.FAIL_NEXT.set(true);
        assertThrows(
                RuntimeException.class,
                () -> NativeDeformerLifecycleBridge.autoCreate(
                        autoCreateFailFixture.editorResolver,
                        autoCreateFailFixture.lifecycleResolver,
                        (id, m) -> {},
                        autoCreateFailFixture.coordinator,
                        autoCreateFailFixture::binding,
                        "model-1",
                        autoCreateFailFixture.modelSource,
                        autoCreateFailFixture.model,
                        Map.of(new ArtMeshId("ArtMesh1"), AutoDeformerSlot.FACE)));
        assertEquals(0, autoCreateFailFixture.modelSource.updateInstancesCalls.get());

        // 2. smartExpand: single refresh on success, zero refresh when admit fails.
        final LifecycleWriteFixture smartExpandFixture = new LifecycleWriteFixture(true);
        NativeDeformerLifecycleBridge.smartExpand(
                smartExpandFixture.editorResolver,
                smartExpandFixture.lifecycleResolver,
                (id, m) -> {},
                smartExpandFixture.coordinator,
                smartExpandFixture::binding,
                "model-1",
                smartExpandFixture.modelSource,
                smartExpandFixture.model,
                "WarpExpand",
                smartExpandFixture.warpSource);
        assertEquals(1, FakeSmartExpandHelper.INSTANCE.expandCalls.get());
        assertEquals(1, smartExpandFixture.modelSource.updateInstancesCalls.get());

        final LifecycleWriteFixture smartExpandFailFixture = new LifecycleWriteFixture(true);
        FakeSmartExpandHelper.INSTANCE.failNext.set(true);
        assertThrows(
                RuntimeException.class,
                () -> NativeDeformerLifecycleBridge.smartExpand(
                        smartExpandFailFixture.editorResolver,
                        smartExpandFailFixture.lifecycleResolver,
                        (id, m) -> {},
                        smartExpandFailFixture.coordinator,
                        smartExpandFailFixture::binding,
                        "model-1",
                        smartExpandFailFixture.modelSource,
                        smartExpandFailFixture.model,
                        "WarpExpand",
                        smartExpandFailFixture.warpSource));
        assertEquals(0, smartExpandFailFixture.modelSource.updateInstancesCalls.get());

        // 3. addRotationParameter (V53): single refresh on success, zero refresh when admit fails.
        final LifecycleWriteFixture rotV53Fixture = new LifecycleWriteFixture(true);
        final ParameterId addedV53 = NativeDeformerLifecycleBridge.addRotationParameter(
                rotV53Fixture.editorResolver,
                rotV53Fixture.lifecycleResolver,
                (id, m) -> {},
                rotV53Fixture.coordinator,
                rotV53Fixture::binding,
                "model-1",
                rotV53Fixture.modelSource,
                rotV53Fixture.model,
                "Rot1",
                new Object(),
                "RotParam",
                new ParameterId("ParamRotV53"),
                30.0f);
        assertEquals(new ParameterId("ParamRotV53"), addedV53);
        assertEquals(1, FakeParamUtils.INSTANCE.addV53Calls.get());
        assertEquals(1, rotV53Fixture.modelSource.updateInstancesCalls.get());

        final LifecycleWriteFixture rotV53FailFixture = new LifecycleWriteFixture(true);
        FakeParamUtils.INSTANCE.failNext.set(true);
        assertThrows(
                RuntimeException.class,
                () -> NativeDeformerLifecycleBridge.addRotationParameter(
                        rotV53FailFixture.editorResolver,
                        rotV53FailFixture.lifecycleResolver,
                        (id, m) -> {},
                        rotV53FailFixture.coordinator,
                        rotV53FailFixture::binding,
                        "model-1",
                        rotV53FailFixture.modelSource,
                        rotV53FailFixture.model,
                        "Rot1",
                        new Object(),
                        "RotParam",
                        new ParameterId("ParamRotFail"),
                        30.0f));
        assertEquals(0, rotV53FailFixture.modelSource.updateInstancesCalls.get());

        // 4. addRotationParameter (V50): single refresh on success.
        final LifecycleWriteFixture rotV50Fixture = new LifecycleWriteFixture(false);
        final ParameterId addedV50 = NativeDeformerLifecycleBridge.addRotationParameter(
                rotV50Fixture.editorResolver,
                rotV50Fixture.lifecycleResolver,
                (id, m) -> {},
                rotV50Fixture.coordinator,
                rotV50Fixture::binding,
                "model-1",
                rotV50Fixture.modelSource,
                rotV50Fixture.model,
                "Rot1",
                new Object(),
                "RotParam",
                new ParameterId("ParamRotV50"),
                30.0f);
        assertEquals(new ParameterId("ParamRotV50"), addedV50);
        assertEquals(1, FakeParamUtils.INSTANCE.addV50Calls.get());
        assertEquals(1, rotV50Fixture.modelSource.updateInstancesCalls.get());
    }

    private enum FakeCreationMethod {
        NOT_INITIALIZED,
        DEFORMER_CREATED,
        AFTER_KEY_ADDED,
        MANUAL
    }

    private static final class FakeOriginalShapeEdit {
        final List<Object> undoables = new ArrayList<>();

        public boolean addUndoable(final Object undo, final boolean flag) {
            undoables.add(undo);
            return true;
        }
    }

    private static final class FakeOriginalShapeHelper {
        public static final FakeOriginalShapeHelper INSTANCE = new FakeOriginalShapeHelper();
        final AtomicInteger restoreCalls = new AtomicInteger();
        final AtomicInteger updateCalls = new AtomicInteger();
        final AtomicInteger deleteCalls = new AtomicInteger();
        final AtomicBoolean failNext = new AtomicBoolean();

        void reset() {
            restoreCalls.set(0);
            updateCalls.set(0);
            deleteCalls.set(0);
            failNext.set(false);
        }

        public FakeOriginalShape find(final FakeOriginalShapeDeformer deformer) {
            return deformer.originalShape;
        }

        public void restore(final Object editMode, final List<?> deformerSources, final FakeOriginalShapeEdit edit) {
            if (failNext.getAndSet(false)) {
                throw new IllegalStateException("Simulated original-shape restore failure");
            }
            restoreCalls.incrementAndGet();
            edit.addUndoable("restore-undo", true);
        }

        public void update(
                final FakeOriginalShapeDeformerInstance deformerInstance,
                final FakeOriginalShapeEdit edit,
                final boolean flagA,
                final boolean flagB) {
            if (failNext.getAndSet(false)) {
                throw new IllegalStateException("Simulated original-shape update failure");
            }
            updateCalls.incrementAndGet();
            deformerInstance.source.originalShape = new FakeWarpOriginalShape(
                    FakeCreationMethod.MANUAL,
                    true,
                    ZonedDateTime.parse("2026-04-01T12:30:00Z"),
                    true,
                    2,
                    2,
                    new float[] {0.0f, 0.0f});
            edit.addUndoable("update-undo", true);
        }

        public void delete(final FakeOriginalShapeDeformer deformerSource, final FakeOriginalShapeEdit edit) {
            if (failNext.getAndSet(false)) {
                throw new IllegalStateException("Simulated original-shape delete failure");
            }
            deleteCalls.incrementAndGet();
            deformerSource.originalShape = null;
            edit.addUndoable("delete-undo", true);
        }

        public void noop() {}
    }

    private static final class FakeView {
        public Object getCompletePack() {
            return "complete-pack";
        }
    }

    private static final class FakeModelingDocument {
        final FakeView view = new FakeView();

        public Object getEditMode() {
            return "edit-mode";
        }

        public FakeView getLastActiveView() {
            return view;
        }
    }

    private static final class FakeAppController {
        public static final FakeAppController INSTANCE = new FakeAppController();
        final FakeModelingDocument document = new FakeModelingDocument();

        public static FakeAppController getInstance() {
            return INSTANCE;
        }

        public FakeModelingDocument getCurrentDocument() {
            return document;
        }
    }

    private abstract static class FakeOriginalShape {
        final FakeCreationMethod creationMethod;
        boolean autoRefreshAvailable;
        final ZonedDateTime lastUpdatedTime;
        boolean available;
        boolean lockCalled;
        final float[] positions;

        FakeOriginalShape(
                final FakeCreationMethod creationMethod,
                final boolean autoRefreshAvailable,
                final ZonedDateTime lastUpdatedTime,
                final boolean available,
                final float[] positions) {
            this.creationMethod = creationMethod;
            this.autoRefreshAvailable = autoRefreshAvailable;
            this.lastUpdatedTime = lastUpdatedTime;
            this.available = available;
            this.positions = positions;
        }

        public boolean isAvailable() {
            return available;
        }

        public FakeCreationMethod getCreationMethod() {
            return creationMethod;
        }

        public boolean getAutoRefreshIsAvailable() {
            return autoRefreshAvailable;
        }

        public void setAutoRefreshIsAvailable(final boolean value) {
            this.autoRefreshAvailable = value;
        }

        public void lockAutoRefresh() {
            this.lockCalled = true;
            this.autoRefreshAvailable = false;
        }

        public ZonedDateTime getLastUpdatedTime() {
            return lastUpdatedTime;
        }

        public float[] getPositions() {
            return positions;
        }
    }

    private static final class FakeWarpOriginalShape extends FakeOriginalShape {
        final int col;
        final int row;

        FakeWarpOriginalShape(
                final FakeCreationMethod creationMethod,
                final boolean autoRefreshAvailable,
                final ZonedDateTime lastUpdatedTime,
                final boolean available,
                final int col,
                final int row,
                final float[] positions) {
            super(creationMethod, autoRefreshAvailable, lastUpdatedTime, available, positions);
            this.col = col;
            this.row = row;
        }

        public int getCol() {
            return col;
        }

        public int getRow() {
            return row;
        }
    }

    private static final class FakeRotationOriginalShape extends FakeOriginalShape {
        final float baseAngle;
        final float globalAngle;
        final float globalScale;
        final float circleRadiusTimesScale;
        final float handleLength;
        final boolean reflectX;
        final boolean reflectY;

        FakeRotationOriginalShape(
                final FakeCreationMethod creationMethod,
                final boolean autoRefreshAvailable,
                final ZonedDateTime lastUpdatedTime,
                final boolean available,
                final float baseAngle,
                final float globalAngle,
                final float globalScale,
                final float circleRadiusTimesScale,
                final float handleLength,
                final boolean reflectX,
                final boolean reflectY,
                final float[] positions) {
            super(creationMethod, autoRefreshAvailable, lastUpdatedTime, available, positions);
            this.baseAngle = baseAngle;
            this.globalAngle = globalAngle;
            this.globalScale = globalScale;
            this.circleRadiusTimesScale = circleRadiusTimesScale;
            this.handleLength = handleLength;
            this.reflectX = reflectX;
            this.reflectY = reflectY;
        }

        public float getBaseAngle() {
            return baseAngle;
        }

        public float getGlobalAngle() {
            return globalAngle;
        }

        public float getGlobalScale() {
            return globalScale;
        }

        public float getCircleRadiusTimesScale() {
            return circleRadiusTimesScale;
        }

        public float getHandleLength() {
            return handleLength;
        }

        public boolean isReflectX() {
            return reflectX;
        }

        public boolean isReflectY() {
            return reflectY;
        }
    }

    public static final class FakeOriginalShapeDeformer {
        final FakeId id = new FakeId("Warp1");
        FakeOriginalShape originalShape;

        public FakeId getId() {
            return id;
        }
    }

    public static final class FakeOriginalShapeDeformerInstance {
        final FakeOriginalShapeDeformer source;

        FakeOriginalShapeDeformerInstance(final FakeOriginalShapeDeformer source) {
            this.source = source;
        }

        public FakeOriginalShapeDeformer getSource() {
            return source;
        }
    }

    public static final class FakeOriginalShapeUndo {
        final FakeOriginalShape target;
        final boolean capturedAutoRefreshBeforeMutation;
        boolean afterMutation;

        public FakeOriginalShapeUndo(final FakeOriginalShapeDeformer deformer) {
            this.target = deformer.originalShape;
            this.capturedAutoRefreshBeforeMutation = target.autoRefreshAvailable;
        }

        void undo() {
            afterMutation = target.autoRefreshAvailable;
            target.autoRefreshAvailable = capturedAutoRefreshBeforeMutation;
        }

        void redo() {
            target.autoRefreshAvailable = afterMutation;
        }
    }

    private static final class OriginalShapeFixture implements EditorAuthoringTransactionCoordinator.Host {
        final FakeModelSource modelSource = new FakeModelSource();
        final Object model = new Object();
        final FakeOriginalShapeDeformer deformer = new FakeOriginalShapeDeformer();
        final FakeOriginalShapeDeformerInstance deformerInstance = new FakeOriginalShapeDeformerInstance(deformer);
        final FakeOriginalShapeEdit edit = new FakeOriginalShapeEdit();
        final AtomicInteger beginEditCalls = new AtomicInteger();
        final AtomicInteger endEditCommits = new AtomicInteger();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(this);
        final VerifiedMemberResolver editorResolver;
        final VerifiedMemberResolver lifecycleResolver;
        int historyRev = 1;

        OriginalShapeFixture() {
            FakeOriginalShapeHelper.INSTANCE.reset();
            final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
            final String appCtrlDesc = "L" + EditorTestFixtures.internal(FakeAppController.class) + ";";
            final String docDesc = "L" + EditorTestFixtures.internal(FakeModelingDocument.class) + ";";
            final String viewDesc = "L" + EditorTestFixtures.internal(FakeView.class) + ";";
            final String idDesc = "L" + EditorTestFixtures.internal(FakeId.class) + ";";
            final String defDesc = "L" + EditorTestFixtures.internal(FakeOriginalShapeDeformer.class) + ";";
            final String defInstDesc = "L" + EditorTestFixtures.internal(FakeOriginalShapeDeformerInstance.class) + ";";
            final String editDesc = "L" + EditorTestFixtures.internal(FakeOriginalShapeEdit.class) + ";";
            final List<StaticSelector> editorSelectors = List.of(
                    EditorTestFixtures.method(
                            "cubism.editor-model.undo.add",
                            FakeOriginalShapeEdit.class,
                            "addUndoable",
                            "(Ljava/lang/Object;Z)Z"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model-source.update-instances",
                            FakeModelSource.class,
                            "updateInstances",
                            "()V"),
                    StaticSelector.staticMethod(
                            "cubism.editor-model.app-controller.instance",
                            EditorTestFixtures.internal(FakeAppController.class),
                            "getInstance",
                            "()" + appCtrlDesc,
                            StaticSelector.ACCESS_PUBLIC),
                    EditorTestFixtures.method(
                            "cubism.editor-model.app-controller.current-document",
                            FakeAppController.class,
                            "getCurrentDocument",
                            "()" + docDesc),
                    StaticSelector.classSelector(
                            "cubism.editor-model.modeling-document.class",
                            EditorTestFixtures.internal(FakeModelingDocument.class)),
                    EditorTestFixtures.method(
                            "cubism.editor-model.modeling-document.edit-mode",
                            FakeModelingDocument.class,
                            "getEditMode",
                            "()Ljava/lang/Object;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.modeling-document.last-active-view",
                            FakeModelingDocument.class,
                            "getLastActiveView",
                            "()" + viewDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.view.complete-pack",
                            FakeView.class,
                            "getCompletePack",
                            "()Ljava/lang/Object;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.id",
                            FakeOriginalShapeDeformer.class,
                            "getId",
                            "()" + idDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.id.value", FakeId.class, "getValue", "()Ljava/lang/String;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.deformer.source",
                            FakeOriginalShapeDeformerInstance.class,
                            "getSource",
                            "()" + defDesc));
            this.editorResolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "fixture-editor",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of(
                            "cubism.editor-model.objects.read",
                            editorSelectors.stream().map(StaticSelector::alias).toList()),
                    editorSelectors,
                    cl);

            final String helperInternal = EditorTestFixtures.internal(FakeOriginalShapeHelper.class);
            final String helperDesc = "L" + helperInternal + ";";
            final String shapeDesc = "L" + EditorTestFixtures.internal(FakeOriginalShape.class) + ";";
            final String methodDesc = "L" + EditorTestFixtures.internal(FakeCreationMethod.class) + ";";
            final List<StaticSelector> lifecycleSelectors = List.of(
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.original-shape.helper.class", helperInternal),
                    StaticSelector.field(
                            "cubism.deformer-lifecycle.original-shape.helper.instance",
                            helperInternal,
                            "INSTANCE",
                            helperDesc,
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.helper.find",
                            FakeOriginalShapeHelper.class,
                            "find",
                            "(" + defDesc + ")" + shapeDesc),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.helper.update",
                            FakeOriginalShapeHelper.class,
                            "update",
                            "(" + defInstDesc + editDesc + "ZZ)V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.helper.delete",
                            FakeOriginalShapeHelper.class,
                            "delete",
                            "(" + defDesc + editDesc + ")V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.helper.restore",
                            FakeOriginalShapeHelper.class,
                            "restore",
                            "(Ljava/lang/Object;Ljava/util/List;" + editDesc + ")V"),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.original-shape.base.class",
                            EditorTestFixtures.internal(FakeOriginalShape.class)),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.base.positions",
                            FakeOriginalShape.class,
                            "getPositions",
                            "()[F"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.base.last-updated-time",
                            FakeOriginalShape.class,
                            "getLastUpdatedTime",
                            "()Ljava/time/ZonedDateTime;"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.base.auto-refresh",
                            FakeOriginalShape.class,
                            "getAutoRefreshIsAvailable",
                            "()Z"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.base.set-auto-refresh",
                            FakeOriginalShape.class,
                            "setAutoRefreshIsAvailable",
                            "(Z)V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.base.lock-auto-refresh",
                            FakeOriginalShape.class,
                            "lockAutoRefresh",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.base.creation-method",
                            FakeOriginalShape.class,
                            "getCreationMethod",
                            "()" + methodDesc),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.base.is-available",
                            FakeOriginalShape.class,
                            "isAvailable",
                            "()Z"),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.original-shape.warp.class",
                            EditorTestFixtures.internal(FakeWarpOriginalShape.class)),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.warp.col",
                            FakeWarpOriginalShape.class,
                            "getCol",
                            "()I"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.warp.row",
                            FakeWarpOriginalShape.class,
                            "getRow",
                            "()I"),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.original-shape.rotation.class",
                            EditorTestFixtures.internal(FakeRotationOriginalShape.class)),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.rotation.base-angle",
                            FakeRotationOriginalShape.class,
                            "getBaseAngle",
                            "()F"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.rotation.global-angle",
                            FakeRotationOriginalShape.class,
                            "getGlobalAngle",
                            "()F"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.rotation.global-scale",
                            FakeRotationOriginalShape.class,
                            "getGlobalScale",
                            "()F"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.rotation.circle-radius-times-scale",
                            FakeRotationOriginalShape.class,
                            "getCircleRadiusTimesScale",
                            "()F"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.rotation.handle-length",
                            FakeRotationOriginalShape.class,
                            "getHandleLength",
                            "()F"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.rotation.reflect-x",
                            FakeRotationOriginalShape.class,
                            "isReflectX",
                            "()Z"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.rotation.reflect-y",
                            FakeRotationOriginalShape.class,
                            "isReflectY",
                            "()Z"),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.original-shape.undo.class",
                            EditorTestFixtures.internal(FakeOriginalShapeUndo.class)),
                    StaticSelector.constructor(
                            "cubism.deformer-lifecycle.original-shape.undo.init",
                            EditorTestFixtures.internal(FakeOriginalShapeUndo.class),
                            "(" + defDesc + ")V",
                            StaticSelector.ACCESS_PUBLIC),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.original-shape.extension.class",
                            EditorTestFixtures.internal(Object.class)),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.extension.get-original-shape",
                            FakeOriginalShapeHelper.class,
                            "noop",
                            "()V"));
            this.lifecycleResolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "fixture-lifecycle",
                    Set.of("cubism.deformer.lifecycle.original-shape"),
                    Map.of(
                            "cubism.deformer.lifecycle.original-shape",
                            lifecycleSelectors.stream()
                                    .map(StaticSelector::alias)
                                    .toList()),
                    lifecycleSelectors,
                    cl);
        }

        EditorAuthoringTransactionCoordinator.Binding binding() {
            return new EditorAuthoringTransactionCoordinator.Binding(
                    "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding b) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding b) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1L, historyRev, 0, List.of(), false, false);
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding b, final String label) {
            beginEditCalls.incrementAndGet();
            return edit;
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding b, final Object e, final boolean abort) {
            if (!abort) {
                endEditCommits.incrementAndGet();
                historyRev++;
            }
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding b, final Object e) {}

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding b,
                final Set<EditorRefreshRequirement> requirements) {}

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding b,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return Optional.of("entry-" + historyRev);
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return "diag-" + code;
        }
    }

    public enum FakeAutoDeformerSlot {
        FACE
    }

    private static final class FakeArtMeshInstance {
        final FakeDrawable source;

        FakeArtMeshInstance(final FakeDrawable source) {
            this.source = source;
        }

        public FakeDrawable getSource() {
            return source;
        }
    }

    private static final class FakeLifecycleModel {
        final FakeParameterSet parameterSet = new FakeParameterSet();
        final List<FakeArtMeshInstance> artMeshes = new ArrayList<>();

        public FakeParameterSet getParameterSet() {
            return parameterSet;
        }

        public List<FakeArtMeshInstance> getAllArtMeshes() {
            return artMeshes;
        }
    }

    public static final class FakeAutoCreateCreator {
        static final AtomicBoolean FAIL_NEXT = new AtomicBoolean();

        public FakeAutoCreateCreator(
                final FakeLifecycleModel model, final Object completePack, final Object editMode) {}

        public void execute(
                final Map<?, ?> assignments, final Map<Object, Object> createdBySlot, final FakeEdit edit) {
            if (FAIL_NEXT.getAndSet(false)) {
                throw new IllegalStateException("Simulated autoCreate failure");
            }
            createdBySlot.put(FakeAutoDeformerSlot.FACE, new FakeWarp("WarpFace", "guid-warp-face", null, false));
            edit.addUndoable("auto-create-undo", true);
        }
    }

    private static final class FakeSmartExpandHelper {
        public static final FakeSmartExpandHelper INSTANCE = new FakeSmartExpandHelper();
        final AtomicInteger expandCalls = new AtomicInteger();
        final AtomicBoolean failNext = new AtomicBoolean();

        public void expand(final List<?> sources, final FakeEdit edit) {
            if (failNext.getAndSet(false)) {
                throw new IllegalStateException("Simulated smartExpand failure");
            }
            expandCalls.incrementAndGet();
            edit.addUndoable("smart-expand-undo", true);
        }
    }

    private static final class FakeParamUtils {
        public static final FakeParamUtils INSTANCE = new FakeParamUtils();
        final AtomicInteger addV53Calls = new AtomicInteger();
        final AtomicInteger addV50Calls = new AtomicInteger();
        final AtomicBoolean failNext = new AtomicBoolean();

        public void addRotationParamV53(
                final FakeLifecycleModel model,
                final List<?> rotations,
                final String name,
                final String id,
                final float maxAngle,
                final FakeEdit edit,
                final int groupIndex) {
            if (failNext.getAndSet(false)) {
                throw new IllegalStateException("Simulated addRotationParamV53 failure");
            }
            addV53Calls.incrementAndGet();
            model.parameterSet.parameters.add(new FakeParameter("guid-" + id, id));
            edit.addUndoable("rot-param-v53-undo", true);
        }

        public void addRotationParamV50(
                final FakeLifecycleModel model,
                final List<?> rotations,
                final String name,
                final String id,
                final float maxAngle,
                final FakeEdit edit) {
            if (failNext.getAndSet(false)) {
                throw new IllegalStateException("Simulated addRotationParamV50 failure");
            }
            addV50Calls.incrementAndGet();
            model.parameterSet.parameters.add(new FakeParameter("guid-" + id, id));
            edit.addUndoable("rot-param-v50-undo", true);
        }
    }

    private static final class FakeLifecycleStub {
        public static final FakeLifecycleStub INSTANCE = new FakeLifecycleStub();

        public void noop() {}
    }

    private static final class LifecycleWriteFixture implements EditorAuthoringTransactionCoordinator.Host {
        final FakeModelSource modelSource = new FakeModelSource();
        final FakeLifecycleModel model = new FakeLifecycleModel();
        final FakeWarp warpSource = new FakeWarp("WarpExpand", "guid-warp-expand", null, false);
        final FakeEdit edit = new FakeEdit();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(this);
        final VerifiedMemberResolver editorResolver;
        final VerifiedMemberResolver lifecycleResolver;
        int historyRev = 1;

        LifecycleWriteFixture(final boolean useV53RotationParam) {
            FakeAutoCreateCreator.FAIL_NEXT.set(false);
            FakeSmartExpandHelper.INSTANCE.expandCalls.set(0);
            FakeSmartExpandHelper.INSTANCE.failNext.set(false);
            FakeParamUtils.INSTANCE.addV53Calls.set(0);
            FakeParamUtils.INSTANCE.addV50Calls.set(0);
            FakeParamUtils.INSTANCE.failNext.set(false);

            final FakeDrawable meshSource = new FakeDrawable("ArtMesh1", "guid-mesh-1", null);
            model.artMeshes.add(new FakeArtMeshInstance(meshSource));

            final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
            final String appCtrlDesc = "L" + EditorTestFixtures.internal(FakeAppController.class) + ";";
            final String docDesc = "L" + EditorTestFixtures.internal(FakeModelingDocument.class) + ";";
            final String viewDesc = "L" + EditorTestFixtures.internal(FakeView.class) + ";";
            final String idDesc = "L" + EditorTestFixtures.internal(FakeId.class) + ";";
            final String guidDesc = "L" + EditorTestFixtures.internal(FakeGuid.class) + ";";
            final String drawableDesc = "L" + EditorTestFixtures.internal(FakeDrawable.class) + ";";
            final String paramSetDesc = "L" + EditorTestFixtures.internal(FakeParameterSet.class) + ";";
            final String paramSourceDesc = "L" + EditorTestFixtures.internal(FakeParameterSource.class) + ";";
            final String modelDesc = "L" + EditorTestFixtures.internal(FakeLifecycleModel.class) + ";";
            final String editDesc = "L" + EditorTestFixtures.internal(FakeEdit.class) + ";";

            final List<StaticSelector> editorSelectors = List.of(
                    StaticSelector.staticMethod(
                            "cubism.editor-model.app-controller.instance",
                            EditorTestFixtures.internal(FakeAppController.class),
                            "getInstance",
                            "()" + appCtrlDesc,
                            StaticSelector.ACCESS_PUBLIC),
                    EditorTestFixtures.method(
                            "cubism.editor-model.app-controller.current-document",
                            FakeAppController.class,
                            "getCurrentDocument",
                            "()" + docDesc),
                    StaticSelector.classSelector(
                            "cubism.editor-model.modeling-document.class",
                            EditorTestFixtures.internal(FakeModelingDocument.class)),
                    EditorTestFixtures.method(
                            "cubism.editor-model.modeling-document.edit-mode",
                            FakeModelingDocument.class,
                            "getEditMode",
                            "()Ljava/lang/Object;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.modeling-document.last-active-view",
                            FakeModelingDocument.class,
                            "getLastActiveView",
                            "()" + viewDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.view.complete-pack",
                            FakeView.class,
                            "getCompletePack",
                            "()Ljava/lang/Object;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model.all-art-meshes",
                            FakeLifecycleModel.class,
                            "getAllArtMeshes",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.art-mesh.source",
                            FakeArtMeshInstance.class,
                            "getSource",
                            "()" + drawableDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.art-mesh-source.guid",
                            FakeObject.class,
                            "getGuid",
                            "()" + guidDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.id",
                            FakeObject.class,
                            "getId",
                            "()" + idDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.id.value", FakeId.class, "getValue", "()Ljava/lang/String;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.warp-source.row", FakeWarp.class, "getRow", "()I"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.warp-source.col", FakeWarp.class, "getCol", "()I"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model.parameter-set",
                            FakeLifecycleModel.class,
                            "getParameterSet",
                            "()" + paramSetDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-set.parameters",
                            FakeParameterSet.class,
                            "getParameters",
                            "()Ljava/util/List;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter.source",
                            FakeParameter.class,
                            "getSource",
                            "()" + paramSourceDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-source.id",
                            FakeParameterSource.class,
                            "getId",
                            "()" + idDesc),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model-source.update-instances",
                            FakeModelSource.class,
                            "updateInstances",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.undo.add", FakeEdit.class, "addUndoable", "(Ljava/lang/Object;Z)Z"));
            this.editorResolver = TestVerifiedResolvers.create(
                    useV53RotationParam ? "5.3.05" : "5.2.03",
                    "fixture-editor",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of(
                            "cubism.editor-model.objects.read",
                            editorSelectors.stream().map(StaticSelector::alias).toList()),
                    editorSelectors,
                    cl);

            final String creatorInternal = EditorTestFixtures.internal(FakeAutoCreateCreator.class);
            final String slotInternal = EditorTestFixtures.internal(FakeAutoDeformerSlot.class);
            final String smartInternal = EditorTestFixtures.internal(FakeSmartExpandHelper.class);
            final String paramUtilsInternal = EditorTestFixtures.internal(FakeParamUtils.class);
            final String stubInternal = EditorTestFixtures.internal(FakeLifecycleStub.class);
            final List<StaticSelector> lifecycleSelectors = new ArrayList<>(List.of(
                    // Auto-create
                    StaticSelector.classSelector("cubism.deformer-lifecycle.auto-create.creator.class", creatorInternal),
                    StaticSelector.constructor(
                            "cubism.deformer-lifecycle.auto-create.creator.init",
                            creatorInternal,
                            "(" + modelDesc + "Ljava/lang/Object;Ljava/lang/Object;)V",
                            StaticSelector.ACCESS_PUBLIC),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.auto-create.creator.execute",
                            FakeAutoCreateCreator.class,
                            "execute",
                            "(Ljava/util/Map;Ljava/util/Map;" + editDesc + ")V"),
                    StaticSelector.classSelector("cubism.deformer-lifecycle.auto-create.slot.class", slotInternal),
                    StaticSelector.staticMethod(
                            "cubism.deformer-lifecycle.auto-create.slot.value-of",
                            slotInternal,
                            "valueOf",
                            "(Ljava/lang/String;)L" + slotInternal + ";",
                            StaticSelector.ACCESS_PUBLIC),
                    // Smart-expand
                    StaticSelector.classSelector("cubism.deformer-lifecycle.smart-expand.helper.class", smartInternal),
                    StaticSelector.field(
                            "cubism.deformer-lifecycle.smart-expand.helper.instance",
                            smartInternal,
                            "INSTANCE",
                            "L" + smartInternal + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.smart-expand.helper.expand",
                            FakeSmartExpandHelper.class,
                            "expand",
                            "(Ljava/util/List;" + editDesc + ")V"),
                    // Param utils + REQUIRED_ALIASES stubs for addRotationParameter
                    StaticSelector.classSelector("cubism.deformer-lifecycle.param-utils.class", paramUtilsInternal),
                    StaticSelector.field(
                            "cubism.deformer-lifecycle.param-utils.instance",
                            paramUtilsInternal,
                            "INSTANCE",
                            "L" + paramUtilsInternal + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    StaticSelector.classSelector("cubism.deformer-lifecycle.warp-deformer.class", stubInternal),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.warp-deformer.current-keyform",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.warp-deformer.bezier-controller-cache",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.warp-deformer.handler", FakeLifecycleStub.class, "noop", "()V"),
                    StaticSelector.classSelector("cubism.deformer-lifecycle.warp-deformer-handler.class", stubInternal),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.warp-deformer-handler.create-undo-keyform",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V"),
                    StaticSelector.classSelector("cubism.deformer-lifecycle.warp-reshape.helper.class", stubInternal),
                    StaticSelector.field(
                            "cubism.deformer-lifecycle.warp-reshape.helper.instance",
                            stubInternal,
                            "INSTANCE",
                            "L" + stubInternal + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.warp-reshape.helper.reshape",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V"),
                    StaticSelector.classSelector("cubism.deformer-lifecycle.model-handler.class", stubInternal),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.model-handler.delete-and-reflect",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V"),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.model-handler.undo-add-or-remove-deformer.class", stubInternal),
                    StaticSelector.classSelector("cubism.deformer-lifecycle.deformer-helper.class", stubInternal),
                    StaticSelector.classSelector("cubism.deformer-lifecycle.deformer-helper.instance", stubInternal),
                    StaticSelector.classSelector(
                            "cubism.deformer-lifecycle.deformer-helper.delete-and-reflect", stubInternal),
                    StaticSelector.classSelector("cubism.deformer-lifecycle.form-animation-guard.class", stubInternal),
                    StaticSelector.field(
                            "cubism.deformer-lifecycle.form-animation-guard.instance",
                            stubInternal,
                            "INSTANCE",
                            "L" + stubInternal + ";",
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.form-animation-guard.can-delete",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.deformer-source.deformer-children",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.parameter-controllable-source.keyform-grid-source",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.parameter-controllable-handler.create-undo-keyform-grid-edit",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.keyform-binding-source.keys",
                            FakeLifecycleStub.class,
                            "noop",
                            "()V")));
            if (useV53RotationParam) {
                lifecycleSelectors.add(EditorTestFixtures.method(
                        "cubism.deformer-lifecycle.param-utils.add-rotation-param-v53",
                        FakeParamUtils.class,
                        "addRotationParamV53",
                        "(" + modelDesc + "Ljava/util/List;Ljava/lang/String;Ljava/lang/String;F" + editDesc + "I)V"));
            } else {
                lifecycleSelectors.add(EditorTestFixtures.method(
                        "cubism.deformer-lifecycle.param-utils.add-rotation-param-v50",
                        FakeParamUtils.class,
                        "addRotationParamV50",
                        "(" + modelDesc + "Ljava/util/List;Ljava/lang/String;Ljava/lang/String;F" + editDesc + ")V"));
            }
            this.lifecycleResolver = TestVerifiedResolvers.create(
                    useV53RotationParam ? "5.3.05" : "5.2.03",
                    "fixture-lifecycle",
                    Set.of("cubism.deformer.lifecycle.rotation-param"),
                    Map.of(
                            "cubism.deformer.lifecycle.rotation-param",
                            lifecycleSelectors.stream()
                                    .map(StaticSelector::alias)
                                    .toList()),
                    lifecycleSelectors,
                    cl);
        }

        EditorAuthoringTransactionCoordinator.Binding binding() {
            return new EditorAuthoringTransactionCoordinator.Binding(
                    "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding b) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding b) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1L, historyRev, 0, List.of(), false, false);
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding b, final String label) {
            return edit;
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding b, final Object e, final boolean abort) {
            if (!abort) {
                historyRev++;
            }
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding b, final Object e) {}

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding b,
                final Set<EditorRefreshRequirement> requirements) {}

        @Override
        public Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding b,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return Optional.of("entry-" + historyRev);
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return "diag-" + code;
        }
    }

    private static void assertAllAliases(
            final VerifiedMemberResolver resolver,
            final Set<String> aliases,
            final boolean expectedPresent,
            final String version) {
        for (final String alias : aliases) {
            if (expectedPresent) {
                assertTrue(resolver.hasAlias(alias), "Expected alias " + alias + " to be present for " + version);
            } else {
                assertFalse(resolver.hasAlias(alias), "Expected alias " + alias + " to be absent for " + version);
            }
        }
    }

    private static VerifiedMemberResolver dummyEditorResolver(final ClassLoader cl) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "fixture",
                Set.of("cubism.editor-model.objects.read"),
                Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                List.of(EditorTestFixtures.method(
                        "cubism.editor-model.objects.read.dummy", Object.class, "toString", "()Ljava/lang/String;")),
                cl);
    }
}
