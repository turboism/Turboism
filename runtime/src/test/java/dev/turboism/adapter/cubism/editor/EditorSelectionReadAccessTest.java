package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.HostSnapshotSource.HostSelection;
import dev.turboism.adapter.cubism.editor.object.EditorSelectionReadAccess;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorSelectionReadSelectorContract;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Live Editor selection reads: GUID list projected onto SDK object ids in host order,
 * with honest empty results only when the host has nothing to project.
 */
class EditorSelectionReadAccessTest {

    @AfterEach
    void resetHost() {
        Host.document = null;
        Host.updateManager = new UpdateManager();
        Host.updateManagerFails = false;
    }

    @Test
    void projectsSingleWarpSelection() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid);

        final HostSelection selection = access(true).currentSelection();

        assertEquals(List.of("WarpA"), selection.selectedObjectIds());
        assertTrue(selection.activeParameterId().isEmpty());
        assertTrue(selection.activeArtMeshId().isEmpty());
        assertTrue(selection.activeDeformerId().isEmpty());
    }

    @Test
    void sparseSelectionReadsOnlySelectedObjectIdsWhileCheckingEveryGuid() {
        final Fixture fixture = new Fixture();
        for (int i = 0; i < 4_096; i++) {
            fixture.source.objects.add(new ObjectSource(new Id("guid-extra-" + i), new Id("Extra" + i)));
        }
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid);

        assertEquals(List.of("WarpA"), access(true).currentSelection().selectedObjectIds());
        assertEquals(
                1,
                fixture.source.objects.stream()
                        .mapToInt(source -> source.idReads)
                        .sum());
        assertEquals(
                fixture.source.objects.size(),
                fixture.source.objects.stream()
                        .mapToInt(source -> source.guidReads)
                        .sum());
    }

    @Test
    void paletteOnlySelectionDoesNotEnumerateModelObjects() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final EditorSelectionReadAccess access =
                new EditorSelectionReadAccess(resolver(true), () -> List.of(fixture.parameter));

        assertEquals(List.of("ParamA"), access.currentSelection().selectedObjectIds());
        assertEquals(0, fixture.source.objectReads);
        assertEquals(1, fixture.source.parameterReads);
    }

    @Test
    void parameterProjectionAndPaletteShareOneEnumerationAndOnlyReadSelectedIds() {
        final Fixture fixture = new Fixture();
        final ParameterSource other = new ParameterSource(new Id("guid-other"), new Id("Other"));
        fixture.source.parameters.add(other);
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.parameter.guid);
        final EditorSelectionReadAccess access =
                new EditorSelectionReadAccess(resolver(true), () -> List.of(fixture.parameter));

        assertEquals(List.of("ParamA"), access.currentSelection().selectedObjectIds());
        assertEquals(1, fixture.source.parameterReads);
        assertEquals(0, other.idReads);
    }

    @Test
    void duplicateUnselectedGuidsStillFailClosed() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid);
        fixture.source.objects.add(new ObjectSource(fixture.mesh.guid, new Id("Duplicate")));
        assertThrows(IllegalStateException.class, () -> access(true).currentSelection());

        fixture.source.objects.remove(fixture.source.objects.size() - 1);
        Host.updateManager.selection = List.of(new Id("guid-unknown"));
        fixture.source.parameters.add(new ParameterSource(fixture.parameter.guid, new Id("Duplicate")));
        assertThrows(IllegalStateException.class, () -> access(true).currentSelection());
    }

    @Test
    void repeatedReadsFollowReplacementDeletionAndDocumentSwitchWithoutStaleIds() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid);
        final EditorSelectionReadAccess access = access(true);
        assertEquals(List.of("WarpA"), access.currentSelection().selectedObjectIds());

        fixture.source.objects.set(0, new ObjectSource(fixture.warp.guid, new Id("RenamedWarp")));
        assertEquals(List.of("RenamedWarp"), access.currentSelection().selectedObjectIds());
        fixture.source.objects.remove(0);
        assertEquals(List.of(), access.currentSelection().selectedObjectIds());
        Host.document = new Fixture().document;
        assertEquals(List.of("WarpA"), access.currentSelection().selectedObjectIds());
    }

    @Test
    void repeatedReadsOnUnchangedLargeModelReuseGuidCacheWithoutRescanningGuids() {
        final Fixture fixture = new Fixture();
        for (int i = 0; i < 2_000; i++) {
            fixture.source.objects.add(new ObjectSource(new Id("guid-large-" + i), new Id("Obj" + i)));
        }
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid);
        final EditorSelectionReadAccess access = access(true);

        assertEquals(List.of("WarpA"), access.currentSelection().selectedObjectIds());
        final int initialGuidReads = fixture.source.objects.stream()
                .mapToInt(source -> source.guidReads)
                .sum();
        assertEquals(fixture.source.objects.size(), initialGuidReads);

        // Subsequent reads on the same unchanged object list must hit the GUID cache (0 additional guid() reads)
        // while still reading id() live on the matched source.
        Host.updateManager.selection = List.of(fixture.mesh.guid);
        assertEquals(List.of("MeshA"), access.currentSelection().selectedObjectIds());
        Host.updateManager.selection = List.of(fixture.source.objects.get(1_500).guid);
        assertEquals(List.of("Obj1497"), access.currentSelection().selectedObjectIds());

        final int afterCachedGuidReads = fixture.source.objects.stream()
                .mapToInt(source -> source.guidReads)
                .sum();
        assertEquals(
                initialGuidReads,
                afterCachedGuidReads,
                "repeated reads on an unchanged model must not rescan O(N) object GUIDs");
    }

    @Test
    void projectsMixedMultiSelectionInHostOrder() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.mesh.guid, fixture.warp.guid, fixture.part.guid);

        final HostSelection selection = access(true).currentSelection();

        assertEquals(List.of("MeshA", "WarpA", "PartA"), selection.selectedObjectIds());
    }

    @Test
    void resolvesParameterSelectionThroughLazyParameterMap() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid, fixture.parameter.guid);

        final HostSelection selection = access(true).currentSelection();

        assertEquals(List.of("WarpA", "ParamA"), selection.selectedObjectIds());
    }

    @Test
    void projectsIndependentParameterPaletteSelectionAndRejectsCopiedModelSources() {
        final Fixture active = new Fixture();
        final Fixture copied = new Fixture();
        Host.document = active.document;
        final EditorSelectionReadAccess access =
                new EditorSelectionReadAccess(resolver(true), () -> List.of(active.parameter, copied.parameter));
        assertEquals(List.of("ParamA"), access.currentSelection().selectedObjectIds());
        assertTrue(access.currentSelection().activeParameterId().isEmpty());

        Host.document = copied.document;
        final EditorSelectionReadAccess stale =
                new EditorSelectionReadAccess(resolver(true), () -> List.of(active.parameter));
        assertEquals(HostSelection.empty(), stale.currentSelection());
        Host.document = null;
        assertEquals(HostSelection.empty(), stale.currentSelection());
    }

    @Test
    void mergesPaletteSelectionWithoutDuplicatingGlobalSelection() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.mesh.guid, fixture.parameter.guid);
        final EditorSelectionReadAccess access =
                new EditorSelectionReadAccess(resolver(true), () -> List.of(fixture.parameter));
        assertEquals(List.of("MeshA", "ParamA"), access.currentSelection().selectedObjectIds());
    }

    @Test
    void dropsUnknownGuidsInsteadOfMisattributingThem() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid, new Id("guid-deleted-object"));

        final HostSelection selection = access(true).currentSelection();

        assertEquals(List.of("WarpA"), selection.selectedObjectIds());
    }

    @Test
    void emptyHostSelectionIsHonestEmpty() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of();

        assertEquals(HostSelection.empty(), access(true).currentSelection());
    }

    @Test
    void absentDocumentWithEmptySelectionIsHonestEmpty() {
        Host.document = null;
        Host.updateManager.selection = List.of();

        assertEquals(HostSelection.empty(), access(true).currentSelection());
    }

    @Test
    void nonEmptySelectionWithoutModelingDocumentSurfaces() {
        Host.document = null;
        Host.updateManager.selection = List.of(new Id("guid-anything"));

        assertThrows(IllegalStateException.class, () -> access(true).currentSelection());
    }

    @Test
    void liveReadFailurePropagatesInsteadOfMaskingAsEmpty() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManagerFails = true;

        assertThrows(RuntimeException.class, () -> access(true).currentSelection());
    }

    @Test
    void unauthorizedEvidenceKeepsTheSeamClosed() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(false), "session-a");

        assertFalse(access.selectionReadAuthorized());
        assertThrows(UnsupportedOperationException.class, access::readHostSelection);
    }

    @Test
    void readHostSelectionProjectsThroughEditorAccess() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.mesh.guid);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");

        assertTrue(access.selectionReadAuthorized());
        assertEquals(List.of("MeshA"), access.readHostSelection().selectedObjectIds());
    }

    @Test
    void weakReferenceCacheAllowsModelSourceCollectionWithoutFurtherReadsOrClose() {
        final EditorSelectionReadAccess access = access(true);
        final List<WeakReference<?>> retainedTargets = populateCacheAndReleaseFixture(access);

        boolean allCollected = false;
        for (int attempt = 0; attempt < 40; attempt++) {
            System.gc();
            if (retainedTargets.stream().allMatch(ref -> ref.get() == null)) {
                allCollected = true;
                break;
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertTrue(
                allCollected,
                "cached ModelSource, ObjectSource and ParameterSource must be GC-collectible without further reads");
    }

    private static List<WeakReference<?>> populateCacheAndReleaseFixture(final EditorSelectionReadAccess access) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid, fixture.parameter.guid);
        assertEquals(List.of("WarpA", "ParamA"), access.currentSelection().selectedObjectIds());

        final WeakReference<ModelSource> modelSourceRef = new WeakReference<>(fixture.source);
        final WeakReference<ObjectSource> objectSourceRef = new WeakReference<>(fixture.warp);
        final WeakReference<ParameterSource> parameterSourceRef = new WeakReference<>(fixture.parameter);

        Host.document = null;
        Host.updateManager.selection = List.of();
        return List.of(modelSourceRef, objectSourceRef, parameterSourceRef);
    }

    @Test
    void emptySelectionClearsCacheAfterDocumentCloseOrSwitchWhilePreservingHotCacheInSameDocument() {
        final Fixture first = new Fixture();
        final Fixture second = new Fixture();
        Host.document = first.document;
        Host.updateManager.selection = List.of(first.warp.guid);
        final EditorSelectionReadAccess access = access(true);

        assertEquals(List.of("WarpA"), access.currentSelection().selectedObjectIds());
        final int initialGuidReads = first.source.objects.stream()
                .mapToInt(source -> source.guidReads)
                .sum();
        assertEquals(first.source.objects.size(), initialGuidReads);

        // Clearing selection in the same open document must preserve the hot GUID cache.
        Host.updateManager.selection = List.of();
        assertEquals(HostSelection.empty(), access.currentSelection());
        Host.updateManager.selection = List.of(first.mesh.guid);
        assertEquals(List.of("MeshA"), access.currentSelection().selectedObjectIds());
        assertEquals(
                initialGuidReads,
                first.source.objects.stream()
                        .mapToInt(source -> source.guidReads)
                        .sum(),
                "empty selection within the same document must keep hot GUID cache");

        // Closing the document and reading an empty selection must clear the cache cleanly without throwing.
        Host.document = null;
        Host.updateManager.selection = List.of();
        assertEquals(HostSelection.empty(), access.currentSelection());

        // Re-activating the first document must rebuild the cache (causing a fresh GUID scan).
        Host.document = first.document;
        Host.updateManager.selection = List.of(first.warp.guid);
        assertEquals(List.of("WarpA"), access.currentSelection().selectedObjectIds());
        final int afterCloseRescanReads = first.source.objects.stream()
                .mapToInt(source -> source.guidReads)
                .sum();
        assertEquals(
                initialGuidReads + first.source.objects.size(),
                afterCloseRescanReads,
                "closing document with empty selection must clear previous model cache");

        // Switching to a different document with an empty selection must also clear the old cache.
        Host.document = second.document;
        Host.updateManager.selection = List.of();
        assertEquals(HostSelection.empty(), access.currentSelection());

        Host.document = first.document;
        Host.updateManager.selection = List.of(first.part.guid);
        assertEquals(List.of("PartA"), access.currentSelection().selectedObjectIds());
        assertEquals(
                afterCloseRescanReads + first.source.objects.size(),
                first.source.objects.stream()
                        .mapToInt(source -> source.guidReads)
                        .sum(),
                "switching document with empty selection must clear previous model cache");
    }

    @Test
    void releaseUnboundBorrowedModelClearsSelectionCache() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid);
        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver(true), "session-a");

        assertEquals(List.of("WarpA"), access.readHostSelection().selectedObjectIds());
        final int initialGuidReads = fixture.source.objects.stream()
                .mapToInt(source -> source.guidReads)
                .sum();
        assertEquals(fixture.source.objects.size(), initialGuidReads);

        // Repeated read reuses hot cache.
        Host.updateManager.selection = List.of(fixture.mesh.guid);
        assertEquals(List.of("MeshA"), access.readHostSelection().selectedObjectIds());
        assertEquals(
                initialGuidReads,
                fixture.source.objects.stream()
                        .mapToInt(source -> source.guidReads)
                        .sum());

        // Document close / rebind release clears the selection cache immediately.
        access.releaseUnboundBorrowedModel();

        Host.updateManager.selection = List.of(fixture.part.guid);
        assertEquals(List.of("PartA"), access.readHostSelection().selectedObjectIds());
        assertEquals(
                initialGuidReads + fixture.source.objects.size(),
                fixture.source.objects.stream()
                        .mapToInt(source -> source.guidReads)
                        .sum(),
                "releaseUnboundBorrowedModel must clear EditorSelectionReadAccess cache");
    }

    @Test
    void concurrentClearCacheAndCurrentSelectionStayConsistentWithoutErrors() throws Exception {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        Host.updateManager.selection = List.of(fixture.warp.guid, fixture.parameter.guid);
        final EditorSelectionReadAccess access = access(true);

        final CountDownLatch start = new CountDownLatch(1);
        final AtomicBoolean running = new AtomicBoolean(true);
        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final Future<?> reader = executor.submit(() -> {
                start.await();
                for (int i = 0; i < 400; i++) {
                    final HostSelection selection = access.currentSelection();
                    assertEquals(List.of("WarpA", "ParamA"), selection.selectedObjectIds());
                }
                running.set(false);
                return null;
            });
            final Future<?> clearer = executor.submit(() -> {
                start.await();
                while (running.get()) {
                    access.clearCache();
                }
                return null;
            });
            start.countDown();
            reader.get(10, TimeUnit.SECONDS);
            clearer.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    private static EditorSelectionReadAccess access(final boolean authorized) {
        return new EditorSelectionReadAccess(resolver(authorized));
    }

    private static VerifiedMemberResolver resolver(final boolean includeSelectionRead) {
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        if (includeSelectionRead) {
            capabilities.add(EditorSelectionReadSelectorContract.CAPABILITY_ID);
        } else {
            capabilities.add(EditorObjectReadSelectorContract.CAPABILITY_ID);
        }
        return TestVerifiedResolvers.create(
                "5.3.03",
                EditorSelectionReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors(),
                Host.class.getClassLoader());
    }

    private static List<StaticSelector> selectors() {
        final List<StaticSelector> values = new ArrayList<>();
        values.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(Host.class),
                "instance",
                "()L" + internal(Host.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(method(
                "cubism.editor-model.app-controller.current-document",
                Host.class,
                "currentDocument",
                "()L" + internal(Document.class) + ";"));
        values.add(method(
                "cubism.editor-model.app-controller.update-manager",
                Host.class,
                "updateManager",
                "()L" + internal(UpdateManager.class) + ";"));
        values.add(method(
                "cubism.editor-model.update-manager.selection-guid-list",
                UpdateManager.class,
                "selectionGuidList",
                "()Ljava/util/List;"));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)));
        values.add(method(
                "cubism.editor-model.modeling-document.model-source",
                Document.class,
                "modelSource",
                "()L" + internal(ModelSource.class) + ";"));
        values.add(method(
                "cubism.editor-model.model-source.all-objects", ModelSource.class, "allObjects", "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.model-source.all-parameters",
                ModelSource.class,
                "allParameters",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.parameter-controllable-source.guid",
                ObjectSource.class,
                "guid",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ObjectSource.class,
                "id",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-source.guid",
                ParameterSource.class,
                "guid",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-source.id",
                ParameterSource.class,
                "id",
                "()L" + internal(Id.class) + ";"));
        values.add(method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"));
        values.add(method("cubism.editor-model.id.value", Id.class, "value", "()Ljava/lang/String;"));
        return List.copyOf(values);
    }

    private static final class Fixture {
        final Document document = new Document();
        final ModelSource source = document.source;
        final ObjectSource warp = new ObjectSource(new Id("guid-warp-a"), new Id("WarpA"));
        final ObjectSource mesh = new ObjectSource(new Id("guid-mesh-a"), new Id("MeshA"));
        final ObjectSource part = new ObjectSource(new Id("guid-part-a"), new Id("PartA"));
        final ParameterSource parameter = new ParameterSource(new Id("guid-param-a"), new Id("ParamA"));

        Fixture() {
            source.objects.addAll(List.of(warp, mesh, part));
            source.parameters.add(parameter);
        }
    }

    public static final class Host {
        private static final Host INSTANCE = new Host();
        static Document document;
        static UpdateManager updateManager = new UpdateManager();
        static boolean updateManagerFails;

        public static Host instance() {
            return INSTANCE;
        }

        public Document currentDocument() {
            return document;
        }

        public UpdateManager updateManager() {
            if (updateManagerFails) {
                throw new IllegalStateException("simulated update manager failure");
            }
            return updateManager;
        }
    }

    public static final class UpdateManager {
        List<Id> selection = List.of();

        public List<Id> selectionGuidList() {
            return selection;
        }
    }

    public static final class Document {
        final ModelSource source = new ModelSource();

        public ModelSource modelSource() {
            return source;
        }
    }

    public static final class ModelSource {
        final List<ObjectSource> objects = new ArrayList<>();
        final List<ParameterSource> parameters = new ArrayList<>();
        int objectReads;
        int parameterReads;

        public List<ObjectSource> allObjects() {
            objectReads++;
            return objects;
        }

        public List<ParameterSource> allParameters() {
            parameterReads++;
            return parameters;
        }
    }

    public static class ObjectSource {
        private final Id guid;
        private final Id id;
        int guidReads;
        int idReads;

        ObjectSource(final Id guid, final Id id) {
            this.guid = guid;
            this.id = id;
        }

        public Id guid() {
            guidReads++;
            return guid;
        }

        public Id id() {
            idReads++;
            return id;
        }
    }

    public static final class ParameterSource {
        private final Id guid;
        private final Id id;
        int idReads;

        ParameterSource(final Id guid, final Id id) {
            this.guid = guid;
            this.id = id;
        }

        public Id guid() {
            return guid;
        }

        public Id id() {
            idReads++;
            return id;
        }
    }

    public static final class Id {
        private final String value;

        Id(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
