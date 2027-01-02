package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link KeyFormGridUndoDecoder} across populated post-undo snapshots, live-target tip
 * reads, non-tip degradation, unresolved targets, and {@link GroupUndoDecoder} writer-scan
 * interactions (including the host {@code [KeyFormGridUndo, ListUndo]} companion sequence).
 */
class KeyFormGridUndoDecoderTest {

    @Test
    void populatedSnapshotAfterUndoDecodesFullWithoutReadingLiveTargetOrCallingEndEdit() {
        final AtomicInteger liveReads = new AtomicInteger();
        final ArtMeshDouble mesh = new ArtMeshDouble(
                "ArtMesh1", "Face", List.of("k1", "k2", "k3", "k4"), new GridDouble(List.of("b1", "b2")), liveReads);
        final KeyFormGridEntry entry = new KeyFormGridEntry(
                mesh,
                List.of("k1"),
                List.of("k1", "k2", "k3"),
                new GridDouble(List.of()),
                new GridDouble(List.of("b1")));

        // Even with livePostStateAllowed=false, a populated afterKeyformGridCopy decodes FULL from snapshot.
        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(), entry, "Bind parameter", false);

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertTrue(detail.degradationCode().isEmpty());
        assertEquals(0, liveReads.get(), "populated snapshot must not read live target");
        assertEquals(0, entry.endEditCalls(), "decoder must never call endEdit()");
        assertEquals(2, detail.changes().size());
        assertEquals(Optional.of("keyforms"), detail.changes().get(0).property());
        assertEquals(Optional.of("1"), detail.changes().get(0).before());
        assertEquals(Optional.of("3"), detail.changes().get(0).after());
        assertEquals(Optional.of("keyformBindings"), detail.changes().get(1).property());
        assertEquals(Optional.of("0"), detail.changes().get(1).before());
        assertEquals(Optional.of("1"), detail.changes().get(1).after());
        assertEquals(
                CubismOperation.BIND_PARAMETER,
                NativeHistoryOperations.resolve(detail).operation());
    }

    @Test
    void freshCommitWithNullAfterGridReadsLiveTargetReadOnlyWhenTipAllowed() {
        final AtomicInteger liveReads = new AtomicInteger();
        final ArtMeshDouble mesh = new ArtMeshDouble(
                "ArtMesh1", "Face", List.of("k1", "k2", "k3"), new GridDouble(List.of("b1")), liveReads);
        // Host initializes afterKeyformCopies as empty list and afterKeyformGridCopy as null until undo().
        final KeyFormGridEntry entry =
                new KeyFormGridEntry(mesh, List.of("k1"), List.of(), new GridDouble(List.of()), null);

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(), entry, "Bind parameter", true);

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertTrue(detail.degradationCode().isEmpty());
        assertTrue(liveReads.get() > 0, "fresh tip commit must read live target");
        assertEquals(0, entry.endEditCalls(), "decoder must never call endEdit()");
        assertEquals(2, detail.changes().size());
        assertEquals(Optional.of("keyforms"), detail.changes().get(0).property());
        assertEquals(Optional.of("1"), detail.changes().get(0).before());
        assertEquals(Optional.of("3"), detail.changes().get(0).after());
        assertEquals(Optional.of("keyformBindings"), detail.changes().get(1).property());
        assertEquals(Optional.of("0"), detail.changes().get(1).before());
        assertEquals(Optional.of("1"), detail.changes().get(1).after());
        assertEquals(
                CubismOperation.BIND_PARAMETER,
                NativeHistoryOperations.resolve(detail).operation());
    }

    @Test
    void freshCommitWithNullAfterGridDegradesToPartialWhenLiveReadDisallowed() {
        final AtomicInteger liveReads = new AtomicInteger();
        final ArtMeshDouble mesh = new ArtMeshDouble(
                "ArtMesh1", "Face", List.of("k1", "k2", "k3"), new GridDouble(List.of("b1")), liveReads);
        final KeyFormGridEntry entry =
                new KeyFormGridEntry(mesh, List.of("k1"), List.of(), new GridDouble(List.of()), null);

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(), entry, "Bind parameter", false);

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), detail.degradationCode());
        assertEquals(0, liveReads.get(), "non-tip decode must not read live target");
        assertEquals(0, entry.endEditCalls(), "decoder must never call endEdit()");
        assertEquals(2, detail.changes().size());
        assertEquals(Optional.of("keyforms"), detail.changes().get(0).property());
        assertEquals(Optional.of("1"), detail.changes().get(0).before());
        assertTrue(detail.changes().get(0).after().isEmpty(), "after must be omitted when post-state unavailable");
        assertEquals(Optional.of("keyformBindings"), detail.changes().get(1).property());
        assertEquals(Optional.of("0"), detail.changes().get(1).before());
        assertTrue(detail.changes().get(1).after().isEmpty(), "after must be omitted when post-state unavailable");
    }

    @Test
    void unresolvedTargetReturnsUnsupportedWithTargetUnresolvedDiagnostic() {
        final KeyFormGridEntry nullTarget =
                new KeyFormGridEntry(null, List.of("k1"), List.of("k1", "k2"), new GridDouble(List.of()), null);
        final NativeHistoryDecodeResult nullRes =
                new NativeHistoryDecoderRegistry().decode(resolver(), nullTarget, "Edit keyforms", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, nullRes.outcome());
        assertEquals("history.target-unresolved", nullRes.diagnosticId());

        final KeyFormGridEntry unknownTarget =
                new KeyFormGridEntry(new Object(), List.of("k1"), List.of("k1", "k2"), new GridDouble(List.of()), null);
        final NativeHistoryDecodeResult unknownRes =
                new NativeHistoryDecoderRegistry().decode(resolver(), unknownTarget, "Edit keyforms", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unknownRes.outcome());
        assertEquals("history.target-unresolved", unknownRes.diagnosticId());
    }

    @Test
    void groupWithAdjacentCompanionListUndoPreservesLiveReadOnKeyFormGridUndo() {
        final List<Object> liveKeyforms = new ArrayList<>(List.of("k1", "k2", "k3"));
        final ArtMeshDouble mesh =
                new ArtMeshDouble("ArtMesh1", "Face", liveKeyforms, new GridDouble(List.of("b1")), new AtomicInteger());
        final KeyFormGridEntry gridEntry =
                new KeyFormGridEntry(mesh, List.of("k1"), List.of(), new GridDouble(List.of()), null);
        // Host ACParameterControllableHandler.createUndo_forKeyformGridSourceEdit emits [KeyFormGridUndo, ListUndo]
        // targeting the same live keyforms list.
        final ListEntry companionList = new ListEntry("ListUndo", liveKeyforms, List.of("k1"), liveKeyforms);
        final GroupEntry group = new GroupEntry("Bind parameter", List.of(gridEntry, companionList));

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(), group, group.presentationName(), true);

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        final var gridChild = detail.group().orElseThrow().children().get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, gridChild.detailLevel());
        assertTrue(gridChild.degradationCode().isEmpty());
        assertEquals(Optional.of("3"), gridChild.changes().get(0).after());
        assertEquals(Optional.of("1"), gridChild.changes().get(1).after());
    }

    @Test
    void groupWriterScanDoesNotWithholdEarlierUnrelatedWriter() {
        final ArtMeshDouble meshA = new ArtMeshDouble(
                "ArtMeshA", "FaceA", List.of("k1", "k2"), new GridDouble(List.of("b1")), new AtomicInteger());
        final ArtMeshDouble meshB = new ArtMeshDouble(
                "ArtMeshB", "FaceB", List.of("k1", "k2", "k3"), new GridDouble(List.of("b1")), new AtomicInteger());
        final KeyFormGridEntry earlierA =
                new KeyFormGridEntry(meshA, List.of("k1"), List.of(), new GridDouble(List.of()), null);
        final KeyFormGridEntry laterB =
                new KeyFormGridEntry(meshB, List.of("k1"), List.of(), new GridDouble(List.of()), null);
        final GroupEntry group = new GroupEntry("Multi-object bind", List.of(earlierA, laterB));

        final NativeHistoryDecodeResult result =
                new NativeHistoryDecoderRegistry().decode(resolver(), group, group.presentationName(), true);

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var children = result.detail().orElseThrow().group().orElseThrow().children();
        assertEquals(HistoryAction.DetailLevel.FULL, children.get(0).detailLevel());
        assertEquals(HistoryAction.DetailLevel.FULL, children.get(1).detailLevel());
    }

    @Test
    void groupWriterScanWithholdsEarlierKeyFormGridUndoWhenLaterWriterTargetsSameObjectOrKeyformsList() {
        final List<Object> liveKeyforms = new ArrayList<>(List.of("k1", "k2", "k3"));
        final ArtMeshDouble mesh =
                new ArtMeshDouble("ArtMesh1", "Face", liveKeyforms, new GridDouble(List.of("b1")), new AtomicInteger());

        // Case 1: Two KeyFormGridUndo entries targeting the same mesh -> earlier is withheld, later is FULL.
        final KeyFormGridEntry firstGrid =
                new KeyFormGridEntry(mesh, List.of("k1"), List.of(), new GridDouble(List.of()), null);
        final KeyFormGridEntry secondGrid =
                new KeyFormGridEntry(mesh, List.of("k1", "k2"), List.of(), new GridDouble(List.of("b1")), null);
        final var twoGrids = new NativeHistoryDecoderRegistry()
                .decode(resolver(), new GroupEntry("Two grids", List.of(firstGrid, secondGrid)), "Two grids", true);
        final var twoGridsChildren =
                twoGrids.detail().orElseThrow().group().orElseThrow().children();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, twoGridsChildren.get(0).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                twoGridsChildren.get(0).degradationCode());
        assertEquals(HistoryAction.DetailLevel.FULL, twoGridsChildren.get(1).detailLevel());

        // Case 2: Later SimpleUndo targeting the same mesh -> earlier KeyFormGridUndo is withheld.
        final KeyFormGridEntry beforeSimple =
                new KeyFormGridEntry(mesh, List.of("k1"), List.of(), new GridDouble(List.of()), null);
        final SimpleEntry laterSimple = new SimpleEntry("Simple", mesh, new Object(), new Object());
        final var withSimple = new NativeHistoryDecoderRegistry()
                .decode(
                        resolver(),
                        new GroupEntry("Grid then simple", List.of(beforeSimple, laterSimple)),
                        "Grid then simple",
                        true);
        final var simpleChildren =
                withSimple.detail().orElseThrow().group().orElseThrow().children();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, simpleChildren.get(0).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                simpleChildren.get(0).degradationCode());

        // Case 3: Second ListUndo on the same keyforms list (not immediately adjacent) -> earlier KeyFormGridUndo
        // is withheld.
        final KeyFormGridEntry beforeTwoLists =
                new KeyFormGridEntry(mesh, List.of("k1"), List.of(), new GridDouble(List.of()), null);
        final ListEntry companionList = new ListEntry("List1", liveKeyforms, List.of("k1"), liveKeyforms);
        final ListEntry secondList = new ListEntry("List2", liveKeyforms, List.of("k1", "k2"), liveKeyforms);
        final var withTwoLists = new NativeHistoryDecoderRegistry()
                .decode(
                        resolver(),
                        new GroupEntry("Grid + 2 lists", List.of(beforeTwoLists, companionList, secondList)),
                        "Grid + 2 lists",
                        true);
        final var twoListChildren =
                withTwoLists.detail().orElseThrow().group().orElseThrow().children();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, twoListChildren.get(0).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                twoListChildren.get(0).degradationCode());

        // Case 4: Unknown leaf after KeyFormGridUndo -> earlier KeyFormGridUndo is withheld conservatively.
        final KeyFormGridEntry beforeUnknown =
                new KeyFormGridEntry(mesh, List.of("k1"), List.of(), new GridDouble(List.of()), null);
        final BaseEntry unknownLeaf = new BaseEntry("OpaqueHostUndo");
        final var withUnknown = new NativeHistoryDecoderRegistry()
                .decode(
                        resolver(),
                        new GroupEntry("Grid + unknown", List.of(beforeUnknown, unknownLeaf)),
                        "Grid + unknown",
                        true);
        final var unknownChildren =
                withUnknown.detail().orElseThrow().group().orElseThrow().children();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, unknownChildren.get(0).detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                unknownChildren.get(0).degradationCode());
        assertFalse(unknownChildren.get(0).changes().get(0).after().isPresent());
    }

    private static VerifiedMemberResolver resolver() {
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector("cubism.editor-history.semantic.group.class", internal(GroupEntry.class)),
                method("cubism.editor-history.semantic.group.edits", GroupEntry.class, "edits", "()Ljava/util/List;"),
                method("cubism.editor-history.semantic.group.count", GroupEntry.class, "count", "()I"),
                method(
                        "cubism.editor-history.entry.presentation-name",
                        BaseEntry.class,
                        "presentationName",
                        "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-history.semantic.list.class", internal(ListEntry.class)),
                method("cubism.editor-history.semantic.list.target", ListEntry.class, "target", "()Ljava/util/List;"),
                method("cubism.editor-history.semantic.list.undo", ListEntry.class, "undo", "()Ljava/util/List;"),
                method("cubism.editor-history.semantic.list.redo", ListEntry.class, "redo", "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.simple.class", internal(SimpleEntry.class)),
                method(
                        "cubism.editor-history.semantic.simple.target",
                        SimpleEntry.class,
                        "target",
                        "()Ljava/lang/Object;"),
                method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", "()Ljava/lang/Object;"),
                method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.keyform-grid-undo.class", internal(KeyFormGridEntry.class)),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.target",
                        KeyFormGridEntry.class,
                        "target",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.before",
                        KeyFormGridEntry.class,
                        "before",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.after",
                        KeyFormGridEntry.class,
                        "after",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.before-grid",
                        KeyFormGridEntry.class,
                        "beforeGrid",
                        desc(GridDouble.class)),
                method(
                        "cubism.editor-history.semantic.keyform-grid-undo.after-grid",
                        KeyFormGridEntry.class,
                        "afterGrid",
                        desc(GridDouble.class)),
                method(
                        "cubism.editor-model.parameter-controllable.keyforms",
                        ArtMeshDouble.class,
                        "keyforms",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.parameter-controllable.keyform-grid",
                        ArtMeshDouble.class,
                        "keyformGrid",
                        desc(GridDouble.class)),
                method("cubism.editor-model.keyform-grid.bindings", GridDouble.class, "bindings", "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-mesh-source.class", internal(ArtMeshDouble.class)),
                StaticSelector.classSelector("cubism.editor-model.art-path-source.class", internal(HostId.class)),
                StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(HostId.class)),
                StaticSelector.classSelector("cubism.editor-model.rotation-source.class", internal(HostId.class)),
                StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(HostId.class)),
                StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(HostId.class)),
                method("cubism.editor-model.part-source.id", HostId.class, "value", "()Ljava/lang/String;"),
                method("cubism.editor-model.part-id.value", HostId.class, "value", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        ArtMeshDouble.class,
                        "id",
                        desc(HostId.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        ArtMeshDouble.class,
                        "localName",
                        "()Ljava/lang/String;"),
                method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                KeyFormGridUndoDecoderTest.class.getClassLoader());
    }

    public record HostId(String value) {}

    public record GridDouble(List<Object> bindings) {}

    public static class BaseEntry {
        private final String label;

        BaseEntry(final String label) {
            this.label = label;
        }

        public String presentationName() {
            return label;
        }
    }

    public static final class GroupEntry extends BaseEntry {
        private final List<BaseEntry> children;

        GroupEntry(final String label, final List<BaseEntry> children) {
            super(label);
            this.children = children;
        }

        public List<BaseEntry> edits() {
            return children;
        }

        public int count() {
            return children.size();
        }
    }

    public static final class ListEntry extends BaseEntry {
        private final List<Object> target;
        private final List<Object> undo;
        private final List<Object> redo;

        ListEntry(final String label, final List<Object> target, final List<Object> undo, final List<Object> redo) {
            super(label);
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public List<Object> target() {
            return target;
        }

        public List<Object> undo() {
            return undo;
        }

        public List<Object> redo() {
            return redo;
        }
    }

    public static final class SimpleEntry extends BaseEntry {
        private final Object target;
        private final Object undo;
        private final Object redo;

        SimpleEntry(final String label, final Object target, final Object undo, final Object redo) {
            super(label);
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public Object target() {
            return target;
        }

        public Object undo() {
            return undo;
        }

        public Object redo() {
            return redo;
        }
    }

    public static final class ArtMeshDouble {
        private final HostId id;
        private final String localName;
        private final List<Object> keyforms;
        private final GridDouble keyformGrid;
        private final AtomicInteger liveReads;

        ArtMeshDouble(
                final String id,
                final String localName,
                final List<Object> keyforms,
                final GridDouble keyformGrid,
                final AtomicInteger liveReads) {
            this.id = new HostId(id);
            this.localName = localName;
            this.keyforms = keyforms;
            this.keyformGrid = keyformGrid;
            this.liveReads = liveReads;
        }

        public HostId id() {
            return id;
        }

        public String localName() {
            return localName;
        }

        public List<Object> keyforms() {
            liveReads.incrementAndGet();
            return keyforms;
        }

        public GridDouble keyformGrid() {
            liveReads.incrementAndGet();
            return keyformGrid;
        }
    }

    public static final class KeyFormGridEntry extends BaseEntry {
        private final Object target;
        private final List<Object> before;
        private final List<Object> after;
        private final GridDouble beforeGrid;
        private final GridDouble afterGrid;
        private final AtomicInteger endEditCalls = new AtomicInteger();

        KeyFormGridEntry(
                final Object target,
                final List<Object> before,
                final List<Object> after,
                final GridDouble beforeGrid,
                final GridDouble afterGrid) {
            super("KeyFormGridUndo");
            this.target = target;
            this.before = before;
            this.after = after;
            this.beforeGrid = beforeGrid;
            this.afterGrid = afterGrid;
        }

        public Object target() {
            return target;
        }

        public List<Object> before() {
            return before;
        }

        public List<Object> after() {
            return after;
        }

        public GridDouble beforeGrid() {
            return beforeGrid;
        }

        public GridDouble afterGrid() {
            return afterGrid;
        }

        @SuppressWarnings("unused")
        public void endEdit() {
            endEditCalls.incrementAndGet();
        }

        int endEditCalls() {
            return endEditCalls.get();
        }
    }
}
