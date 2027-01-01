package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link HierarchyRelationCapture} supports {@code ART_PATH} under {@code PART_MEMBERSHIP}
 * while failing closed on {@code DEFORMER_PARENT} and un-admitted ArtPath aliases.
 */
class HierarchyRelationCaptureTest {

    @Test
    void capturesArtPathPartMembershipMoveAndCompensatesToOriginalIndex() {
        final PartDouble partA = new PartDouble("part-a", "Part A");
        final PartDouble partB = new PartDouble("part-b", "Part B");
        final ArtMeshDouble mesh = new ArtMeshDouble("mesh-1", "Mesh");
        final ArtPathDouble artPath = new ArtPathDouble("art-path-1", "Outline");
        partA.addChild(mesh, 0);
        partA.addChild(artPath, 1);

        final ModelDouble model = new ModelDouble(List.of(partA, partB), List.of(mesh), List.of(artPath), List.of());
        final VerifiedMemberResolver resolver = resolver(true, true);
        final EditorAuthoringTransactionCoordinator.Binding binding = binding();

        final HierarchyRelationCapture.Plan plan = HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, artPath, partB, false, -1, "ArtPath")
                .orElseThrow();

        assertEquals(HierarchyRelationCapture.Decision.CAPTURE, plan.decision());
        assertTrue(plan.attachesThroughPartHandler());
        assertEquals(partB, plan.requestedMembershipParent().orElseThrow());

        final EditorUndoContribution contribution = plan.contribution((edit, label) -> {}, plan.nativeMutation());
        assertEquals("model-1:hierarchy:ART_PATH:art-path-1", contribution.targetIdentity());
        assertFalse(contribution.applied().getAsBoolean());

        contribution.mutation().run();
        assertTrue(contribution.applied().getAsBoolean());

        final HistoryEntryDetail after = contribution.captureAfter().get();
        assertEquals(HistoryAction.DetailLevel.FULL, after.detailLevel());
        assertTrue(after.degradationCode().isEmpty());
        assertEquals("ART_PATH", after.targets().get(0).type());
        assertEquals("art-path-1", after.targets().get(0).id().orElseThrow());
        assertEquals("Outline", after.targets().get(0).displayName().orElseThrow());

        final HistoryRelationChange relation = after.changes().get(0).relation().orElseThrow();
        assertEquals(HistoryRelationChange.Kind.PART_MEMBERSHIP, relation.kind());
        assertEquals("part-a", relation.before().target().orElseThrow().id().orElseThrow());
        assertEquals("part-b", relation.after().target().orElseThrow().id().orElseThrow());

        contribution.compensation().run();
        assertTrue(contribution.restored().getAsBoolean());
        assertEquals(partA, artPath.getParent());
        assertEquals(1, partA.getChildren().indexOf(artPath));
    }

    @Test
    void rejectsArtPathForDeformerParentAndAsPartParent() {
        final PartDouble partA = new PartDouble("part-a", "Part A");
        final WarpDeformerDouble warp = new WarpDeformerDouble("warp-1", "Warp");
        final ArtMeshDouble mesh = new ArtMeshDouble("mesh-1", "Mesh");
        final ArtPathDouble artPath = new ArtPathDouble("art-path-1", "Outline");
        partA.addChild(artPath, 0);
        partA.addChild(mesh, 1);

        final ModelDouble model = new ModelDouble(List.of(partA), List.of(mesh), List.of(artPath), List.of(warp));
        final VerifiedMemberResolver resolver = resolver(true, true);
        final EditorAuthoringTransactionCoordinator.Binding binding = binding();

        assertThrows(
                IllegalArgumentException.class,
                () -> HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, artPath, warp, true, -1, "ArtPath"));
        assertThrows(
                IllegalArgumentException.class,
                () -> HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, mesh, artPath, false, -1, "ArtMesh"));
    }

    @Test
    void failsClosedWhenArtPathAliasesAreNotAdmitted() {
        final PartDouble partA = new PartDouble("part-a", "Part A");
        final PartDouble partB = new PartDouble("part-b", "Part B");
        final ArtPathDouble artPath = new ArtPathDouble("art-path-1", "Outline");
        partA.addChild(artPath, 0);

        final ModelDouble model = new ModelDouble(List.of(partA, partB), List.of(), List.of(artPath), List.of());
        final EditorAuthoringTransactionCoordinator.Binding binding = binding();

        final VerifiedMemberResolver missingClassAlias = resolver(false, true);
        assertThrows(
                IllegalStateException.class,
                () -> HierarchyRelationCapture.prepare(
                        missingClassAlias, binding, () -> binding, model, artPath, partB, false, -1, "ArtPath"));

        final VerifiedMemberResolver missingCollectionAlias = resolver(true, false);
        assertThrows(
                IllegalStateException.class,
                () -> HierarchyRelationCapture.prepare(
                        missingCollectionAlias, binding, () -> binding, model, artPath, partB, false, -1, "ArtPath"));
    }

    private static EditorAuthoringTransactionCoordinator.Binding binding() {
        return new EditorAuthoringTransactionCoordinator.Binding(
                "plugin.test", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
    }

    private static VerifiedMemberResolver resolver(
            final boolean includeArtPathClass, final boolean includeAllArtPaths) {
        final List<StaticSelector> selectors = new ArrayList<>(List.of(
                StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-mesh-source.class", internal(ArtMeshDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.warp-source.class", internal(WarpDeformerDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.rotation-source.class", internal(RotationDeformerDouble.class)),
                method("cubism.editor-model.model-source.parts", ModelDouble.class, "getParts", desc(List.class)),
                method(
                        "cubism.editor-model.model-source.all-art-meshes",
                        ModelDouble.class,
                        "getAllArtMeshes",
                        desc(List.class)),
                method(
                        "cubism.editor-model.model-source.all-deformers",
                        ModelDouble.class,
                        "getAllDeformers",
                        desc(List.class)),
                method("cubism.editor-model.part-source.parent", SourceBase.class, "getParent", desc(PartDouble.class)),
                method("cubism.editor-model.part-source.children", PartDouble.class, "getChildren", desc(List.class)),
                method(
                        "cubism.editor-model.part-source.add-child",
                        PartDouble.class,
                        "addChild",
                        "(" + type(SourceBase.class) + "I)V"),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        SourceBase.class,
                        "getId",
                        desc(IdDouble.class)),
                method("cubism.editor-model.id.value", IdDouble.class, "getValue", desc(String.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        SourceBase.class,
                        "getLocalName",
                        desc(String.class))));
        if (includeArtPathClass) {
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.art-path-source.class", internal(ArtPathDouble.class)));
        }
        if (includeAllArtPaths) {
            selectors.add(method(
                    "cubism.editor-model.model-source.all-art-paths",
                    ModelDouble.class,
                    "getAllArtPaths",
                    desc(List.class)));
        }
        return TestVerifiedResolvers.create(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID),
                selectors,
                HierarchyRelationCaptureTest.class.getClassLoader());
    }

    public static final class IdDouble {
        private final String value;

        IdDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public abstract static class SourceBase {
        private final IdDouble id;
        private final String localName;
        private PartDouble parent;

        SourceBase(final String id, final String localName) {
            this.id = new IdDouble(id);
            this.localName = localName;
        }

        public IdDouble getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public PartDouble getParent() {
            return parent;
        }

        void setParent(final PartDouble parent) {
            this.parent = parent;
        }
    }

    public static final class PartDouble extends SourceBase {
        private final List<SourceBase> children = new ArrayList<>();

        PartDouble(final String id, final String localName) {
            super(id, localName);
        }

        public List<SourceBase> getChildren() {
            return children;
        }

        public void addChild(final SourceBase child, final int index) {
            if (child.getParent() != null) {
                child.getParent().children.remove(child);
            }
            if (index < 0 || index >= children.size()) {
                children.add(child);
            } else {
                children.add(index, child);
            }
            child.setParent(this);
        }
    }

    public static final class ArtMeshDouble extends SourceBase {
        ArtMeshDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class ArtPathDouble extends SourceBase {
        ArtPathDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class WarpDeformerDouble extends SourceBase {
        WarpDeformerDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class RotationDeformerDouble extends SourceBase {
        RotationDeformerDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class ModelDouble {
        private final List<PartDouble> parts;
        private final List<ArtMeshDouble> artMeshes;
        private final List<ArtPathDouble> artPaths;
        private final List<SourceBase> deformers;

        ModelDouble(
                final List<PartDouble> parts,
                final List<ArtMeshDouble> artMeshes,
                final List<ArtPathDouble> artPaths,
                final List<SourceBase> deformers) {
            this.parts = parts;
            this.artMeshes = artMeshes;
            this.artPaths = artPaths;
            this.deformers = deformers;
        }

        public List<PartDouble> getParts() {
            return parts;
        }

        public List<ArtMeshDouble> getAllArtMeshes() {
            return artMeshes;
        }

        public List<ArtPathDouble> getAllArtPaths() {
            return artPaths;
        }

        public List<SourceBase> getAllDeformers() {
            return deformers;
        }
    }
}
