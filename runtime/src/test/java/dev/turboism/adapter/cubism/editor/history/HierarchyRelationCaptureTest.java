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
 * Verifies {@link HierarchyRelationCapture} supports {@code ART_PATH} under both
 * {@code PART_MEMBERSHIP} and {@code DEFORMER_PARENT}, supports {@code GLUE} and version-gated
 * {@code ALIAS} under {@code PART_MEMBERSHIP}, and fails closed on illegal parentings or
 * un-admitted aliases.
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

        final ModelDouble model = new ModelDouble(
                List.of(partA, partB), List.of(mesh), List.of(artPath), List.of(), List.of(), List.of());
        final VerifiedMemberResolver resolver = resolver(true, true, true, true, true, true);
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
    void capturesArtPathDeformerParentMoveAndCompensatesToPreviousDeformer() {
        final PartDouble partA = new PartDouble("part-a", "Part A");
        final WarpDeformerDouble warpA = new WarpDeformerDouble("warp-a", "Warp A");
        final RotationDeformerDouble rotationB = new RotationDeformerDouble("rot-b", "Rotation B");
        final ArtPathDouble artPath = new ArtPathDouble("art-path-1", "Outline");
        partA.addChild(artPath, 0);
        artPath.setTargetDeformer(warpA);

        final ModelDouble model = new ModelDouble(
                List.of(partA), List.of(), List.of(artPath), List.of(warpA, rotationB), List.of(), List.of());
        final VerifiedMemberResolver resolver = resolver(true, true, true, true, true, true);
        final EditorAuthoringTransactionCoordinator.Binding binding = binding();

        final HierarchyRelationCapture.Plan plan = HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, artPath, rotationB, true, -1, "ArtPath")
                .orElseThrow();

        assertEquals(HierarchyRelationCapture.Decision.CAPTURE, plan.decision());
        assertFalse(plan.attachesThroughPartHandler());

        final EditorUndoContribution contribution = plan.contribution((edit, label) -> {}, plan.nativeMutation());
        assertEquals("model-1:hierarchy:ART_PATH:art-path-1", contribution.targetIdentity());
        assertFalse(contribution.applied().getAsBoolean());

        contribution.mutation().run();
        assertTrue(contribution.applied().getAsBoolean());

        final HistoryEntryDetail after = contribution.captureAfter().get();
        assertEquals(HistoryAction.DetailLevel.FULL, after.detailLevel());
        assertTrue(after.degradationCode().isEmpty());
        assertEquals("ART_PATH", after.targets().get(0).type());
        final HistoryRelationChange relation = after.changes().get(0).relation().orElseThrow();
        assertEquals(HistoryRelationChange.Kind.DEFORMER_PARENT, relation.kind());
        assertEquals("warp-a", relation.before().target().orElseThrow().id().orElseThrow());
        assertEquals("rot-b", relation.after().target().orElseThrow().id().orElseThrow());

        contribution.compensation().run();
        assertTrue(contribution.restored().getAsBoolean());
        assertEquals(warpA, artPath.getTargetDeformerSource());
    }

    @Test
    void capturesGlueAndAliasPartMembershipAndRejectsDeformerParenting() {
        final PartDouble partA = new PartDouble("part-a", "Part A");
        final PartDouble partB = new PartDouble("part-b", "Part B");
        final WarpDeformerDouble warp = new WarpDeformerDouble("warp-1", "Warp");
        final GlueDouble glue = new GlueDouble("glue-1", "Eye Glue");
        final AliasDouble alias = new AliasDouble("alias-1", "Hair Alias");
        partA.addChild(glue, 0);
        partA.addChild(alias, 1);

        final ModelDouble model = new ModelDouble(
                List.of(partA, partB), List.of(), List.of(), List.of(warp), List.of(glue), List.of(alias));
        final VerifiedMemberResolver resolver = resolver(true, true, true, true, true, true);
        final EditorAuthoringTransactionCoordinator.Binding binding = binding();

        final HierarchyRelationCapture.Plan gluePlan = HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, glue, partB, false, -1, "Glue")
                .orElseThrow();
        final EditorUndoContribution glueContribution =
                gluePlan.contribution((edit, label) -> {}, gluePlan.nativeMutation());
        glueContribution.mutation().run();
        final HistoryEntryDetail glueAfter = glueContribution.captureAfter().get();
        assertEquals(HistoryAction.DetailLevel.FULL, glueAfter.detailLevel());
        assertEquals("GLUE", glueAfter.targets().get(0).type());
        assertEquals(
                "part-b",
                glueAfter
                        .changes()
                        .get(0)
                        .relation()
                        .orElseThrow()
                        .after()
                        .target()
                        .orElseThrow()
                        .id()
                        .orElseThrow());
        glueContribution.compensation().run();
        assertTrue(glueContribution.restored().getAsBoolean());

        final HierarchyRelationCapture.Plan aliasPlan = HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, alias, partB, false, -1, "Alias")
                .orElseThrow();
        final EditorUndoContribution aliasContribution =
                aliasPlan.contribution((edit, label) -> {}, aliasPlan.nativeMutation());
        aliasContribution.mutation().run();
        final HistoryEntryDetail aliasAfter = aliasContribution.captureAfter().get();
        assertEquals(HistoryAction.DetailLevel.FULL, aliasAfter.detailLevel());
        assertEquals("ALIAS", aliasAfter.targets().get(0).type());
        assertEquals(
                "part-b",
                aliasAfter
                        .changes()
                        .get(0)
                        .relation()
                        .orElseThrow()
                        .after()
                        .target()
                        .orElseThrow()
                        .id()
                        .orElseThrow());
        aliasContribution.compensation().run();
        assertTrue(aliasContribution.restored().getAsBoolean());

        assertThrows(
                IllegalArgumentException.class,
                () -> HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, glue, warp, true, -1, "Glue"));
        assertThrows(
                IllegalArgumentException.class,
                () -> HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, alias, warp, true, -1, "Alias"));
    }

    @Test
    void rejectsArtPathGlueAndAliasAsParents() {
        final PartDouble partA = new PartDouble("part-a", "Part A");
        final ArtMeshDouble mesh = new ArtMeshDouble("mesh-1", "Mesh");
        final ArtPathDouble artPath = new ArtPathDouble("art-path-1", "Outline");
        final GlueDouble glue = new GlueDouble("glue-1", "Eye Glue");
        final AliasDouble alias = new AliasDouble("alias-1", "Hair Alias");
        partA.addChild(artPath, 0);
        partA.addChild(mesh, 1);
        partA.addChild(glue, 2);
        partA.addChild(alias, 3);

        final ModelDouble model = new ModelDouble(
                List.of(partA), List.of(mesh), List.of(artPath), List.of(), List.of(glue), List.of(alias));
        final VerifiedMemberResolver resolver = resolver(true, true, true, true, true, true);
        final EditorAuthoringTransactionCoordinator.Binding binding = binding();

        assertThrows(
                IllegalArgumentException.class,
                () -> HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, mesh, artPath, false, -1, "ArtMesh"));
        assertThrows(
                IllegalArgumentException.class,
                () -> HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, mesh, artPath, true, -1, "ArtMesh"));
        assertThrows(
                IllegalArgumentException.class,
                () -> HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, mesh, glue, false, -1, "ArtMesh"));
        assertThrows(
                IllegalArgumentException.class,
                () -> HierarchyRelationCapture.prepare(
                        resolver, binding, () -> binding, model, mesh, alias, false, -1, "ArtMesh"));
    }

    @Test
    void failsClosedWhenOptionalObjectAliasesAreNotAdmittedWithoutBlockingOtherTypes() {
        final PartDouble partA = new PartDouble("part-a", "Part A");
        final PartDouble partB = new PartDouble("part-b", "Part B");
        final ArtPathDouble artPath = new ArtPathDouble("art-path-1", "Outline");
        final GlueDouble glue = new GlueDouble("glue-1", "Eye Glue");
        final AliasDouble alias = new AliasDouble("alias-1", "Hair Alias");
        partA.addChild(artPath, 0);
        partA.addChild(glue, 1);
        partA.addChild(alias, 2);

        final ModelDouble model = new ModelDouble(
                List.of(partA, partB), List.of(), List.of(artPath), List.of(), List.of(glue), List.of(alias));
        final EditorAuthoringTransactionCoordinator.Binding binding = binding();

        final VerifiedMemberResolver missingArtPathClass = resolver(false, true, true, true, true, true);
        assertThrows(
                IllegalStateException.class,
                () -> HierarchyRelationCapture.prepare(
                        missingArtPathClass, binding, () -> binding, model, artPath, partB, false, -1, "ArtPath"));

        final VerifiedMemberResolver missingAllArtPaths = resolver(true, false, true, true, true, true);
        assertThrows(
                IllegalStateException.class,
                () -> HierarchyRelationCapture.prepare(
                        missingAllArtPaths, binding, () -> binding, model, artPath, partB, false, -1, "ArtPath"));

        final VerifiedMemberResolver missingGlueClass = resolver(true, true, false, true, true, true);
        assertThrows(
                IllegalStateException.class,
                () -> HierarchyRelationCapture.prepare(
                        missingGlueClass, binding, () -> binding, model, glue, partB, false, -1, "Glue"));

        final VerifiedMemberResolver missingAllGlues = resolver(true, true, true, false, true, true);
        assertThrows(
                IllegalStateException.class,
                () -> HierarchyRelationCapture.prepare(
                        missingAllGlues, binding, () -> binding, model, glue, partB, false, -1, "Glue"));

        // Simulates Cubism 5.0.00-5.2.xx where Alias aliases are absent: Alias fails closed, Glue & ArtPath still work.
        final VerifiedMemberResolver legacyNoAlias = resolver(true, true, true, true, false, false);
        assertThrows(
                IllegalStateException.class,
                () -> HierarchyRelationCapture.prepare(
                        legacyNoAlias, binding, () -> binding, model, alias, partB, false, -1, "Alias"));
        assertTrue(HierarchyRelationCapture.prepare(
                        legacyNoAlias, binding, () -> binding, model, glue, partB, false, -1, "Glue")
                .isPresent());
        assertTrue(HierarchyRelationCapture.prepare(
                        legacyNoAlias, binding, () -> binding, model, artPath, partB, false, -1, "ArtPath")
                .isPresent());

        final VerifiedMemberResolver missingAllAliases = resolver(true, true, true, true, true, false);
        assertThrows(
                IllegalStateException.class,
                () -> HierarchyRelationCapture.prepare(
                        missingAllAliases, binding, () -> binding, model, alias, partB, false, -1, "Alias"));
    }

    private static EditorAuthoringTransactionCoordinator.Binding binding() {
        return new EditorAuthoringTransactionCoordinator.Binding(
                "plugin.test", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
    }

    private static VerifiedMemberResolver resolver(
            final boolean includeArtPathClass,
            final boolean includeAllArtPaths,
            final boolean includeGlueClass,
            final boolean includeAllGlues,
            final boolean includeAliasClass,
            final boolean includeAllAliases) {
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
                        desc(String.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.guid",
                        SourceBase.class,
                        "getGuid",
                        desc(SourceBase.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                        SourceBase.class,
                        "getTargetDeformerSource",
                        desc(SourceBase.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid",
                        SourceBase.class,
                        "setTargetDeformerGuid",
                        "(" + type(SourceBase.class) + ")V")));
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
        if (includeGlueClass) {
            selectors.add(
                    StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(GlueDouble.class)));
        }
        if (includeAllGlues) {
            selectors.add(method(
                    "cubism.editor-model.model-source.all-glues", ModelDouble.class, "getAllGlues", desc(List.class)));
        }
        if (includeAliasClass) {
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.alias-source.class", internal(AliasDouble.class)));
        }
        if (includeAllAliases) {
            selectors.add(method(
                    "cubism.editor-model.model-source.all-aliases",
                    ModelDouble.class,
                    "getAllAliases",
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
        private SourceBase targetDeformer;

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

        public SourceBase getGuid() {
            return this;
        }

        public SourceBase getTargetDeformerSource() {
            return targetDeformer;
        }

        public void setTargetDeformerGuid(final SourceBase deformer) {
            this.targetDeformer = deformer;
        }

        void setTargetDeformer(final SourceBase deformer) {
            this.targetDeformer = deformer;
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

    public static final class GlueDouble extends SourceBase {
        GlueDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class AliasDouble extends SourceBase {
        AliasDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class ModelDouble {
        private final List<PartDouble> parts;
        private final List<ArtMeshDouble> artMeshes;
        private final List<ArtPathDouble> artPaths;
        private final List<SourceBase> deformers;
        private final List<GlueDouble> glues;
        private final List<AliasDouble> aliases;

        ModelDouble(
                final List<PartDouble> parts,
                final List<ArtMeshDouble> artMeshes,
                final List<ArtPathDouble> artPaths,
                final List<SourceBase> deformers,
                final List<GlueDouble> glues,
                final List<AliasDouble> aliases) {
            this.parts = parts;
            this.artMeshes = artMeshes;
            this.artPaths = artPaths;
            this.deformers = deformers;
            this.glues = glues;
            this.aliases = aliases;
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

        public List<GlueDouble> getAllGlues() {
            return glues;
        }

        public List<AliasDouble> getAllAliases() {
            return aliases;
        }
    }
}
