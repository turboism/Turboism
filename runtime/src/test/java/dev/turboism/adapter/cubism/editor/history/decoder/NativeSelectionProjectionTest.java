package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link NativeSelectionProjection} resolves stored object and vertex selection changes
 * exclusively through mocked {@link VerifiedMemberResolver} plans and fails closed otherwise.
 */
class NativeSelectionProjectionTest {

    @Test
    void projectsArtMeshObjectSelectionChange() {
        final ArtMeshDouble mesh = new ArtMeshDouble("mesh-eye", "EyeMesh");
        final SelectionEntryDouble entry = new SelectionEntryDouble(
                List.of(new SnapshotDouble(List.of())),
                List.of(new SnapshotDouble(
                        List.of(new ArtMeshSelectionDouble(mesh, new PointSelectorDouble(List.of()))))));

        final Optional<HistoryEntryDetail> decoded =
                NativeSelectionProjection.decode(resolver(allSelectionSelectors()), entry, "Select Object");

        final HistoryEntryDetail detail = decoded.orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("Select Object", detail.summary());
        assertEquals(1, detail.targets().size());
        assertEquals("ART_MESH", detail.targets().get(0).type());
        assertEquals(Optional.of("mesh-eye"), detail.targets().get(0).id());
        assertEquals(Optional.of("EyeMesh"), detail.targets().get(0).displayName());
        assertEquals(1, detail.changes().size());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.SET, change.operation());
        assertEquals(Optional.of("selection"), change.property());
        assertEquals(Optional.of("false"), change.before());
        assertEquals(Optional.of("true"), change.after());
    }

    @Test
    void projectsArtMeshVertexSelectionChange() {
        final ArtMeshDouble mesh = new ArtMeshDouble("mesh-eye", "EyeMesh");
        final SelectionEntryDouble entry = new SelectionEntryDouble(
                List.of(new SnapshotDouble(List.of(
                        new ArtMeshSelectionDouble(mesh, new PointSelectorDouble(List.of(new MeshPointDouble(0))))))),
                List.of(new SnapshotDouble(List.of(new ArtMeshSelectionDouble(
                        mesh,
                        new PointSelectorDouble(
                                List.of(new MeshPointDouble(0), new MeshPointDouble(3), new MeshPointDouble(5))))))));

        final Optional<HistoryEntryDetail> decoded =
                NativeSelectionProjection.decode(resolver(allSelectionSelectors()), entry, "Select Vertices");

        final HistoryEntryDetail detail = decoded.orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals(1, detail.targets().size());
        assertEquals(Optional.of("mesh-eye"), detail.targets().get(0).id());
        assertEquals(1, detail.changes().size());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.SET, change.operation());
        assertEquals(Optional.of("vertexSelection"), change.property());
        assertEquals(Optional.of("1"), change.before());
        assertEquals(Optional.of("3"), change.after());
    }

    @Test
    void unauthorizedResolverFailsClosed() {
        final ArtMeshDouble mesh = new ArtMeshDouble("mesh-eye", "EyeMesh");
        final SelectionEntryDouble entry = new SelectionEntryDouble(
                List.of(new SnapshotDouble(List.of())),
                List.of(new SnapshotDouble(
                        List.of(new ArtMeshSelectionDouble(mesh, new PointSelectorDouble(List.of()))))));

        final Optional<HistoryEntryDetail> decoded = NativeSelectionProjection.decode(
                resolver(List.of(StaticSelector.classSelector(
                        "cubism.editor-history.semantic.unrelated.class", internal(Object.class)))),
                entry,
                "Select Object");

        assertTrue(decoded.isEmpty());
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                NativeSelectionProjectionTest.class.getClassLoader());
    }

    private static List<StaticSelector> allSelectionSelectors() {
        final List<StaticSelector> all = new ArrayList<>();
        all.add(method(
                "cubism.editor-history.semantic.entry.pre-selection",
                SelectionEntryDouble.class,
                "getPreSelection",
                "()Ljava/util/List;"));
        all.add(method(
                "cubism.editor-history.semantic.entry.post-selection",
                SelectionEntryDouble.class,
                "getPostSelection",
                "()Ljava/util/List;"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.selection-snapshot.class", internal(SnapshotDouble.class)));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.selection-snapshot.copy",
                internal(SnapshotDouble.class),
                "a",
                "Ljava/util/List;",
                StaticSelector.ACCESS_PRIVATE));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-mesh-selection.class", internal(ArtMeshSelectionDouble.class)));
        all.add(method(
                "cubism.editor-model.parameter-selection.source",
                ArtMeshSelectionDouble.class,
                "getSource",
                desc(ArtMeshDouble.class)));
        all.add(method(
                "cubism.editor-model.parameter-selection.point-selector",
                ArtMeshSelectionDouble.class,
                "getPointSelector",
                desc(PointSelectorDouble.class)));
        all.add(method(
                "cubism.editor-model.point-selector.selected-points",
                PointSelectorDouble.class,
                "getSelectedPoints",
                "()Ljava/util/List;"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.modeling-mesh-point.class", internal(MeshPointDouble.class)));
        all.add(method("cubism.editor-model.modeling-mesh-point.index", MeshPointDouble.class, "getIndex", "()I"));

        // Model target projection selectors
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshDouble.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpDouble.class)));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(RotationDouble.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartDouble.class)));
        all.add(StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(GlueDouble.class)));
        all.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                SourceBase.class,
                "getId",
                desc(IdDouble.class)));
        all.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                SourceBase.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        all.add(method("cubism.editor-model.part-source.id", PartDouble.class, "getPartId", desc(IdDouble.class)));
        all.add(method("cubism.editor-model.id.value", IdDouble.class, "value", "()Ljava/lang/String;"));
        all.add(method("cubism.editor-model.part-id.value", IdDouble.class, "value", "()Ljava/lang/String;"));
        return List.copyOf(all);
    }

    public static final class SelectionEntryDouble {
        private final List<SnapshotDouble> pre;
        private final List<SnapshotDouble> post;

        SelectionEntryDouble(final List<SnapshotDouble> pre, final List<SnapshotDouble> post) {
            this.pre = pre;
            this.post = post;
        }

        public List<SnapshotDouble> getPreSelection() {
            return pre;
        }

        public List<SnapshotDouble> getPostSelection() {
            return post;
        }
    }

    public static final class SnapshotDouble {
        @SuppressWarnings("unused")
        private final List<Object> a;

        SnapshotDouble(final List<Object> copy) {
            this.a = copy;
        }
    }

    public static final class ArtMeshSelectionDouble {
        private final ArtMeshDouble source;
        private final PointSelectorDouble pointSelector;

        ArtMeshSelectionDouble(final ArtMeshDouble source, final PointSelectorDouble pointSelector) {
            this.source = source;
            this.pointSelector = pointSelector;
        }

        public ArtMeshDouble getSource() {
            return source;
        }

        public PointSelectorDouble getPointSelector() {
            return pointSelector;
        }
    }

    public static final class PointSelectorDouble {
        private final List<MeshPointDouble> points;

        PointSelectorDouble(final List<MeshPointDouble> points) {
            this.points = points;
        }

        public List<MeshPointDouble> getSelectedPoints() {
            return points;
        }
    }

    public static final class MeshPointDouble {
        private final int index;

        MeshPointDouble(final int index) {
            this.index = index;
        }

        public int getIndex() {
            return index;
        }
    }

    public record IdDouble(String value) {}

    public static class SourceBase {
        private final String id;
        private final String localName;

        SourceBase(final String id, final String localName) {
            this.id = id;
            this.localName = localName;
        }

        public IdDouble getId() {
            return new IdDouble(id);
        }

        public String getLocalName() {
            return localName;
        }
    }

    public static final class ArtMeshDouble extends SourceBase {
        ArtMeshDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class WarpDouble extends SourceBase {
        WarpDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class RotationDouble extends SourceBase {
        RotationDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class PartDouble extends SourceBase {
        PartDouble(final String id, final String localName) {
            super(id, localName);
        }

        public IdDouble getPartId() {
            return getId();
        }
    }

    public static final class GlueDouble extends SourceBase {
        GlueDouble(final String id, final String localName) {
            super(id, localName);
        }
    }
}
