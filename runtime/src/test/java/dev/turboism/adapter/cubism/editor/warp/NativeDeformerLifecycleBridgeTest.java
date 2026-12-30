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
                        new Object(),
                        List.of()));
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
                        missing,
                        List.of(new ParameterId("ParamAngleX"))));
        assertEquals(0, f.beginEditCalls.get());
        assertEquals(0, f.modelHandler.deleteCalls.get());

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
                        f.targetDeformer,
                        List.of(new ParameterId("ParamAngleX"))));
        assertEquals(0, f.beginEditCalls.get());
        assertEquals(0, f.modelHandler.deleteCalls.get());
    }

    @Test
    void deleteAndReflectExecutesInSingleUndoGroupAndReturnsAffectedChildrenAndReflectedParameters() {
        final DeleteAndReflectFixture f = new DeleteAndReflectFixture();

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
                f.targetDeformer,
                List.of(
                        new ParameterId("ParamAngleX"),
                        new ParameterId("ParamAngleX"),
                        new ParameterId("ParamAngleY")));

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
        assertTrue(f.modelHandler.lastReflectFlag.get());
        assertEquals(1, f.edit.addedUndoables.size());
        assertFalse(f.modelSource.deformers.contains(f.targetDeformer));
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

        public void addUndoable(final Object undoable) {
            addedUndoables.add(undoable);
        }
    }

    private static class FakeObject {
        final FakeId id;
        final FakeGuid guid;
        final FakeObject parentDeformer;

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

        FakeDeformer(
                final String id, final String guid, final FakeObject parentDeformer, final boolean lockedInHierarchy) {
            super(id, guid, parentDeformer);
            this.lockedInHierarchy = lockedInHierarchy;
        }

        public boolean isLockedInHierarchy() {
            return lockedInHierarchy;
        }
    }

    private static final class FakeWarp extends FakeDeformer {
        FakeWarp(final String id, final String guid, final FakeObject parentDeformer, final boolean lockedInHierarchy) {
            super(id, guid, parentDeformer, lockedInHierarchy);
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

        FakeModelHandler(final FakeModelSource owner) {
            this.owner = owner;
        }

        public Object deleteAndReflect(final List<?> sources, final Object model, final boolean reflect) {
            deleteCalls.incrementAndGet();
            lastReflectFlag.set(reflect);
            owner.deformers.removeAll(sources);
            owner.allObjects.removeAll(sources);
            return new Object();
        }
    }

    private static final class FakeModelSource {
        final List<FakeDeformer> deformers = new ArrayList<>();
        final List<FakeObject> allObjects = new ArrayList<>();
        final FakeModelHandler handler = new FakeModelHandler(this);

        public List<FakeDeformer> getAllDeformers() {
            return deformers;
        }

        public List<FakeObject> getAllObjects() {
            return allObjects;
        }

        public FakeModelHandler getModelHandler() {
            return handler;
        }

        public void updateInstances() {}
    }

    private static final class DeleteAndReflectFixture implements EditorAuthoringTransactionCoordinator.Host {
        final FakeModelSource modelSource = new FakeModelSource();
        final FakeModelHandler modelHandler = modelSource.handler;
        final Object model = new Object();
        final FakeDeformer targetDeformer = new FakeWarp("WarpParent", "guid-parent", null, false);
        final FakeEdit edit = new FakeEdit();
        final AtomicInteger beginEditCalls = new AtomicInteger();
        final AtomicInteger endEditCommits = new AtomicInteger();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(this);
        final VerifiedMemberResolver editorResolver;
        final VerifiedMemberResolver lifecycleResolver;
        int historyRev = 1;

        DeleteAndReflectFixture() {
            final FakeWarp warpChild = new FakeWarp("WarpChild", "guid-warp-child", targetDeformer, false);
            final FakeRotation rotChild = new FakeRotation("RotChild", "guid-rot-child", targetDeformer, false);
            final FakeWarp unrelated = new FakeWarp("Unrelated", "guid-other", null, false);
            final FakeDrawable meshChild = new FakeDrawable("ArtMeshChild", "guid-mesh-child", targetDeformer);
            final FakeDrawable meshOther = new FakeDrawable("ArtMeshOther", "guid-mesh-other", unrelated);

            modelSource.deformers.addAll(List.of(targetDeformer, warpChild, rotChild, unrelated));
            modelSource.allObjects.addAll(
                    List.of(targetDeformer, meshChild, warpChild, rotChild, unrelated, meshOther));

            final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
            final List<StaticSelector> editorSelectors = List.of(
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.id",
                            FakeObject.class,
                            "getId",
                            "()L" + FakeId.class.getName().replace('.', '/') + ";"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.id.value", FakeId.class, "getValue", "()Ljava/lang/String;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.guid",
                            FakeObject.class,
                            "getGuid",
                            "()L" + FakeGuid.class.getName().replace('.', '/') + ";"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.guid.value", FakeGuid.class, "getValue", "()Ljava/lang/String;"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                            FakeObject.class,
                            "getTargetDeformerSource",
                            "()L" + FakeObject.class.getName().replace('.', '/') + ";"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                            FakeDeformer.class,
                            "isLockedInHierarchy",
                            "()Z"),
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
                            "()L" + FakeModelHandler.class.getName().replace('.', '/') + ";"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.model-source.update-instances",
                            FakeModelSource.class,
                            "updateInstances",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.editor-model.undo.add", FakeEdit.class, "addUndoable", "(Ljava/lang/Object;)V"),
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
                    "5.3.05",
                    "fixture-editor",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of(
                            "cubism.editor-model.objects.read",
                            editorSelectors.stream().map(StaticSelector::alias).toList()),
                    editorSelectors,
                    cl);

            final List<StaticSelector> lifecycleSelectors = List.of(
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
                            EditorTestFixtures.internal(Object.class)));
            this.lifecycleResolver = TestVerifiedResolvers.create(
                    "5.3.05",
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

        public FakeOriginalShape find(final FakeOriginalShapeDeformer deformer) {
            return deformer.originalShape;
        }

        public void noop() {}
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
        FakeOriginalShape originalShape;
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
        final FakeOriginalShapeEdit edit = new FakeOriginalShapeEdit();
        final AtomicInteger beginEditCalls = new AtomicInteger();
        final AtomicInteger endEditCommits = new AtomicInteger();
        final EditorAuthoringTransactionCoordinator coordinator = new EditorAuthoringTransactionCoordinator(this);
        final VerifiedMemberResolver editorResolver;
        final VerifiedMemberResolver lifecycleResolver;
        int historyRev = 1;

        OriginalShapeFixture() {
            final ClassLoader cl = NativeDeformerLifecycleBridgeTest.class.getClassLoader();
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
                            "()V"));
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
            final String defDesc = "L" + EditorTestFixtures.internal(FakeOriginalShapeDeformer.class) + ";";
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
                            "noop",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.helper.delete",
                            FakeOriginalShapeHelper.class,
                            "noop",
                            "()V"),
                    EditorTestFixtures.method(
                            "cubism.deformer-lifecycle.original-shape.helper.restore",
                            FakeOriginalShapeHelper.class,
                            "noop",
                            "()V"),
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
