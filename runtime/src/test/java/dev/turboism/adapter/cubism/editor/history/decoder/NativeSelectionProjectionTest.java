package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NativeSelectionProjectionTest {

    @Test
    void returnsEmptyWhenSelectionProjectionAliasesAreNotAuthorized() {
        final VerifiedMemberResolver unauthorized = TestVerifiedResolvers.create(
                "5.3.05",
                EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                List.of(StaticSelector.classSelector(
                        "cubism.editor-history.semantic.selection-snapshot.class", internal(FakeSnapshot.class))),
                NativeSelectionProjectionTest.class.getClassLoader());
        final FakeUndoEntry entry = new FakeUndoEntry(List.of(), List.of());

        assertTrue(
                NativeSelectionProjection.decode(unauthorized, entry, "Select").isEmpty());
    }

    @Test
    void decodesVertexSelectionChangesThroughVerifiedMemberResolver() {
        final FakeArtMeshSource mesh = new FakeArtMeshSource(new FakeId("ArtMesh1"), "Face");
        final FakeSelection beforeSel = new FakeSelection(mesh, new FakePointSelector(List.of(new FakeMeshPoint(0))));
        final FakeSelection afterSel = new FakeSelection(
                mesh, new FakePointSelector(List.of(new FakeMeshPoint(0), new FakeMeshPoint(1), new FakeMeshPoint(2))));
        final FakeUndoEntry entry = new FakeUndoEntry(
                List.of(new FakeSnapshot(List.of(beforeSel))), List.of(new FakeSnapshot(List.of(afterSel))));

        final VerifiedMemberResolver resolver = authorizedResolver();
        assertTrue(
                NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.SELECTION_PROJECTION_REQUIRED_ALIASES),
                "selection projection aliases must be authorized");
        assertTrue(ModelTargetProjection.resolve(resolver, mesh).isPresent(), "ArtMesh target must resolve");

        final Optional<HistoryEntryDetail> decoded =
                NativeSelectionProjection.decode(resolver, entry, "Select Vertices");

        assertTrue(decoded.isPresent());
        final HistoryEntryDetail detail = decoded.get();
        assertEquals("Select Vertices", detail.summary());
        assertEquals(1, detail.targets().size());
        assertEquals(Optional.of("ArtMesh1"), detail.targets().get(0).id());
        assertEquals(1, detail.changes().size());
        assertEquals(Optional.of("vertexSelection"), detail.changes().get(0).property());
        assertEquals(Optional.of("1"), detail.changes().get(0).before());
        assertEquals(Optional.of("3"), detail.changes().get(0).after());

        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(CubismOperation.CHANGE_SELECTION, resolution.operation());
        assertEquals(Optional.of("ArtMesh1"), resolution.subjectId());
    }

    @Test
    void decodesObjectSelectionAndMixedSelectionAndResolvesToChangeSelection() {
        final VerifiedMemberResolver resolver = authorizedResolver();
        final FakeArtMeshSource meshA = new FakeArtMeshSource(new FakeId("ArtMesh1"), "Face");
        final FakeArtMeshSource meshB = new FakeArtMeshSource(new FakeId("ArtMesh2"), "Hair");

        // Single ArtMesh object selection change -> (ART_MESH, SET, selection) -> CHANGE_SELECTION
        final FakeSelection meshASelected = new FakeSelection(meshA, new FakePointSelector(List.of()));
        final FakeUndoEntry objectSelectEntry = new FakeUndoEntry(
                List.of(new FakeSnapshot(List.of())), List.of(new FakeSnapshot(List.of(meshASelected))));
        final HistoryEntryDetail objectDetail = NativeSelectionProjection.decode(
                        resolver, objectSelectEntry, "Select ArtMesh")
                .orElseThrow();
        assertEquals(1, objectDetail.changes().size());
        assertEquals(Optional.of("selection"), objectDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                objectDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                objectDetail.changes().get(0).after());
        final NativeHistoryOperations.Resolution objectResolution = NativeHistoryOperations.resolve(objectDetail);
        assertEquals(CubismOperation.CHANGE_SELECTION, objectResolution.operation());
        assertEquals(Optional.of("ArtMesh1"), objectResolution.subjectId());

        // Same-leaf mixed selection + vertexSelection across two ArtMeshes -> CHANGE_SELECTION
        final FakeSelection meshBPointsBefore =
                new FakeSelection(meshB, new FakePointSelector(List.of(new FakeMeshPoint(0))));
        final FakeSelection meshBPointsAfter =
                new FakeSelection(meshB, new FakePointSelector(List.of(new FakeMeshPoint(0), new FakeMeshPoint(1))));
        final FakeUndoEntry mixedEntry = new FakeUndoEntry(
                List.of(new FakeSnapshot(List.of(meshBPointsBefore))),
                List.of(new FakeSnapshot(List.of(meshASelected, meshBPointsAfter))));
        final HistoryEntryDetail mixedDetail = NativeSelectionProjection.decode(
                        resolver, mixedEntry, "Select Mesh and Vertices")
                .orElseThrow();
        assertEquals(2, mixedDetail.changes().size());
        final NativeHistoryOperations.Resolution mixedResolution = NativeHistoryOperations.resolve(mixedDetail);
        assertEquals(CubismOperation.CHANGE_SELECTION, mixedResolution.operation());
        assertTrue(mixedResolution.subjectId().isEmpty());
    }

    private static VerifiedMemberResolver authorizedResolver() {
        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                List.of(
                        method(
                                "cubism.editor-history.semantic.entry.pre-selection",
                                FakeUndoEntry.class,
                                "getPreSelection",
                                desc(List.class)),
                        method(
                                "cubism.editor-history.semantic.entry.post-selection",
                                FakeUndoEntry.class,
                                "getPostSelection",
                                desc(List.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.selection-snapshot.class",
                                internal(FakeSnapshot.class)),
                        new StaticSelector(
                                "cubism.editor-history.semantic.selection-snapshot.copy",
                                "cubism.editor-history.semantic.selection-snapshot.copy",
                                StaticSelector.Kind.FIELD,
                                internal(FakeSnapshot.class),
                                "c",
                                type(List.class),
                                0,
                                java.lang.reflect.Modifier.STATIC),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.art-mesh-selection.class",
                                internal(FakeSelection.class)),
                        method(
                                "cubism.editor-history.semantic.art-mesh-selection.source",
                                FakeSelection.class,
                                "getSource",
                                desc(Object.class)),
                        method(
                                "cubism.editor-history.semantic.art-mesh-selection.point-selector",
                                FakeSelection.class,
                                "getPointSelector",
                                desc(FakePointSelector.class)),
                        method(
                                "cubism.editor-model.point-selector.selected-points",
                                FakePointSelector.class,
                                "getSelectedObjects",
                                desc(List.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-model.modeling-mesh-point.class", internal(FakeMeshPoint.class)),
                        method("cubism.editor-model.modeling-mesh-point.index", FakeMeshPoint.class, "a", "()I"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.part-source.class", internal(FakePartSource.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-model.art-mesh-source.class", internal(FakeArtMeshSource.class)),
                        method(
                                "cubism.editor-model.parameter-controllable-source.id",
                                FakeArtMeshSource.class,
                                "getId",
                                desc(FakeId.class)),
                        method(
                                "cubism.editor-model.parameter-controllable-source.local-name",
                                FakeArtMeshSource.class,
                                "getName",
                                desc(String.class)),
                        method("cubism.editor-model.id.value", FakeId.class, "getIdString", desc(String.class))),
                NativeSelectionProjectionTest.class.getClassLoader());
    }

    public static final class FakePartSource {}

    public static final class FakeUndoEntry {
        private final List<FakeSnapshot> pre;
        private final List<FakeSnapshot> post;

        FakeUndoEntry(final List<FakeSnapshot> pre, final List<FakeSnapshot> post) {
            this.pre = pre;
            this.post = post;
        }

        public List<FakeSnapshot> getPreSelection() {
            return pre;
        }

        public List<FakeSnapshot> getPostSelection() {
            return post;
        }
    }

    public static final class FakeSnapshot {
        private final List<Object> c;

        FakeSnapshot(final List<Object> c) {
            this.c = c;
        }
    }

    public static final class FakeSelection {
        private final Object source;
        private final FakePointSelector pointSelector;

        FakeSelection(final Object source, final FakePointSelector pointSelector) {
            this.source = source;
            this.pointSelector = pointSelector;
        }

        public Object getSource() {
            return source;
        }

        public FakePointSelector getPointSelector() {
            return pointSelector;
        }
    }

    public static final class FakePointSelector {
        private final List<FakeMeshPoint> selected;

        FakePointSelector(final List<FakeMeshPoint> selected) {
            this.selected = selected;
        }

        public List<FakeMeshPoint> getSelectedObjects() {
            return selected;
        }
    }

    public static final class FakeMeshPoint {
        private final int index;

        FakeMeshPoint(final int index) {
            this.index = index;
        }

        public int a() {
            return index;
        }
    }

    public static final class FakeArtMeshSource {
        private final FakeId id;
        private final String name;

        FakeArtMeshSource(final FakeId id, final String name) {
            this.id = id;
            this.name = name;
        }

        public FakeId getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public static final class FakeId {
        private final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String getIdString() {
            return value;
        }
    }
}
