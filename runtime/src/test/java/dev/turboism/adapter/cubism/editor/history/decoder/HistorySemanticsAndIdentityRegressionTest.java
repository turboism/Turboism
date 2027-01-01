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
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for GroupUndo truncation & WriterScan non-writer handling,
 * CustomObjectEmptyUndo depth-aware NO_CHANGE filtering, and AddOrRemoveDecoder CArtPathSource refinement.
 */
class HistorySemanticsAndIdentityRegressionTest {

    @Test
    void groupUndoSkippingNoChangeChildrenDoesNotSetTruncatedAndPreservesWriterScanPostState() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtPathBrushDouble liveBrush =
                new ArtPathBrushDouble("Brush1", "guid-brush-1", "NewBrush", "BEZIER", 1.5f);
        final BrushUndoDataDouble undoData = new BrushUndoDataDouble(liveBrush, "OldBrush", "BEZIER", 1.5f);

        final ArtPathBrushDouble unchangedBrush =
                new ArtPathBrushDouble("Brush2", "guid-brush-2", "SameBrush", "BEZIER", 1.0f);
        final BrushUndoDataDouble unchangedUndoData =
                new BrushUndoDataDouble(unchangedBrush, "SameBrush", "BEZIER", 1.0f);

        final GroupEntry group = new GroupEntry("Rename brush");
        // Live post-state read required (redo == null)
        group.children.add(new SimpleEntry(undoData, undoData, null));
        // Followed by NO_CHANGE children: SelectionUndo, unchanged SimpleUndo, and nested CustomObjectEmptyUndo
        group.children.add(new SelectionEntry());
        group.children.add(new SimpleEntry(unchangedUndoData, unchangedUndoData, unchangedUndoData));
        group.children.add(new CustomEmptyEntry("host.noop.marker"));

        final NativeHistoryDecodeResult result = registry.decode(resolver, group, group.presentationName(), true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());

        final HistoryEntryDetail detail = result.detail().orElseThrow();
        final HistoryGroup historyGroup = detail.group().orElseThrow();

        // Must NOT mark truncated when only NO_CHANGE children were skipped
        assertFalse(historyGroup.truncated(), "Skipping NO_CHANGE children must not set truncated=true");
        assertEquals(1, historyGroup.children().size());
        assertEquals(1, historyGroup.observedChildCount());

        // WriterScan must treat CustomObjectEmptyUndo as a known non-writer so live post-state read succeeds
        final HistoryEntryDetail child = historyGroup.children().get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, child.detailLevel());
        assertEquals("ART_PATH_BRUSH", child.targets().get(0).type());
        assertEquals(Optional.of("Brush1"), child.targets().get(0).id());
        assertEquals(Optional.of("name"), child.changes().get(0).property());
        assertEquals(Optional.of("OldBrush"), child.changes().get(0).before());
        assertEquals(Optional.of("NewBrush"), child.changes().get(0).after());

        // NativeHistoryOperations must resolve to exact CubismOperation (not EXECUTE_EDITOR_COMMAND)
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(CubismOperation.UPDATE_ART_PATH_BRUSH, resolution.operation());
        assertEquals(Optional.of("Brush1"), resolution.subjectId());
    }

    @Test
    void groupUndoExceedingChildLimitSetsTruncatedTrueAndResolvesToExecuteEditorCommand() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtPathBrushDouble brush = new ArtPathBrushDouble("Brush1", "guid-brush-1", "NewBrush", "BEZIER", 1.5f);
        final BrushUndoDataDouble before = new BrushUndoDataDouble(brush, "OldBrush", "BEZIER", 1.5f);
        final BrushUndoDataDouble after = new BrushUndoDataDouble(brush, "NewBrush", "BEZIER", 1.5f);

        final GroupEntry group = new GroupEntry("Bulk edit");
        for (int i = 0; i < 65; i++) {
            group.children.add(new SimpleEntry(before, before, after));
        }

        final NativeHistoryDecodeResult result = registry.decode(resolver, group, group.presentationName(), true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());

        final HistoryEntryDetail detail = result.detail().orElseThrow();
        final HistoryGroup historyGroup = detail.group().orElseThrow();
        assertTrue(historyGroup.truncated(), "Exceeding 64 children must set truncated=true");
        assertEquals(64, historyGroup.children().size());
        assertEquals(65, historyGroup.observedChildCount());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(detail).operation());
    }

    @Test
    void customObjectEmptyUndoDecodesAtRootAndReturnsNoChangeWhenNested() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // Top-level (depth == 0): decodes to PARTIAL with customId
        final NativeHistoryDecodeResult rootResult =
                registry.decode(resolver, new CustomEmptyEntry("plugin.custom.action"), "Custom action");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rootResult.outcome());
        final HistoryEntryDetail rootDetail = rootResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, rootDetail.detailLevel());
        assertEquals("DOCUMENT", rootDetail.targets().get(0).type());
        assertEquals("plugin.custom.action", rootDetail.targets().get(0).id().orElseThrow());
        assertEquals(
                "history.detail.custom-empty-undo", rootDetail.degradationCode().orElseThrow());

        // Nested (depth > 0) inside a GroupUndo with only CustomObjectEmptyUndo: whole group is NO_CHANGE
        final GroupEntry group = new GroupEntry("Empty marker group");
        group.children.add(new CustomEmptyEntry("plugin.custom.action"));
        final NativeHistoryDecodeResult groupResult = registry.decode(resolver, group, group.presentationName());
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, groupResult.outcome());
    }

    @Test
    void addOrRemoveDecoderRefinesArtPathSourceToArtPathAndResolvesCreateAndDeleteArtPath() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ArtPathSourceDouble artPath = new ArtPathSourceDouble(new IdDouble("ArtPath7"), "OutlinePath");

        final NativeHistoryDecodeResult addResult =
                registry.decode(resolver, new DrawableAddOrRemove(true, artPath), "Add ArtPath");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, addResult.outcome(), addResult.diagnosticId());
        final HistoryEntryDetail addDetail = addResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, addDetail.detailLevel());
        assertEquals("ART_PATH", addDetail.targets().get(0).type());
        assertEquals("ArtPath7", addDetail.targets().get(0).id().orElseThrow());
        assertEquals("OutlinePath", addDetail.targets().get(0).displayName().orElseThrow());
        assertEquals(HistoryChange.Operation.ADD, addDetail.changes().get(0).operation());
        assertEquals(
                CubismOperation.CREATE_ART_PATH,
                NativeHistoryOperations.resolve(addDetail).operation());

        final NativeHistoryDecodeResult removeResult =
                registry.decode(resolver, new DrawableAddOrRemove(false, artPath), "Delete ArtPath");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, removeResult.outcome(), removeResult.diagnosticId());
        final HistoryEntryDetail removeDetail = removeResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, removeDetail.detailLevel());
        assertEquals("ART_PATH", removeDetail.targets().get(0).type());
        assertEquals("ArtPath7", removeDetail.targets().get(0).id().orElseThrow());
        assertEquals("OutlinePath", removeDetail.targets().get(0).displayName().orElseThrow());
        assertEquals(
                HistoryChange.Operation.REMOVE, removeDetail.changes().get(0).operation());
        assertEquals(
                CubismOperation.DELETE_ART_PATH,
                NativeHistoryOperations.resolve(removeDetail).operation());
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                HistorySemanticsAndIdentityRegressionTest.class.getClassLoader());
    }

    private static List<StaticSelector> allSelectors() {
        final List<StaticSelector> s = new ArrayList<>();
        // GroupUndo
        s.add(StaticSelector.classSelector("cubism.editor-history.semantic.group.class", internal(GroupEntry.class)));
        s.add(method("cubism.editor-history.semantic.group.edits", GroupEntry.class, "children", "()Ljava/util/List;"));
        s.add(method("cubism.editor-history.semantic.group.count", GroupEntry.class, "count", "()I"));
        s.add(method(
                "cubism.editor-history.entry.presentation-name",
                BaseUndoable.class,
                "presentationName",
                "()Ljava/lang/String;"));

        // SimpleUndo
        s.add(StaticSelector.classSelector("cubism.editor-history.semantic.simple.class", internal(SimpleEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", "()Ljava/lang/Object;"));

        // ArtPathBrush undo data (BasicDataUndoDecoder)
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-path-brush-undo.class", internal(BrushUndoDataDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.original",
                BrushUndoDataDouble.class,
                "getOriginal",
                desc(ArtPathBrushDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.name",
                BrushUndoDataDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type",
                BrushUndoDataDouble.class,
                "getDrawingCurveType",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient",
                BrushUndoDataDouble.class,
                "getWidthCoefficient",
                "()F"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-brush.class", internal(ArtPathBrushDouble.class)));
        s.add(method("cubism.editor-model.art-path-brush.id", ArtPathBrushDouble.class, "id", desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.guid", ArtPathBrushDouble.class, "guid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.name",
                ArtPathBrushDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.art-path-brush.drawing-curve-type",
                ArtPathBrushDouble.class,
                "getDrawingCurveType",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.art-path-brush.width-coefficient",
                ArtPathBrushDouble.class,
                "getWidthCoefficient",
                "()F"));
        s.add(method("cubism.editor-model.guid.value", GuidDouble.class, "value", "()Ljava/lang/String;"));

        // SelectionUndo & CustomObjectEmptyUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.selection.class", internal(SelectionEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.entry.pre-selection",
                BaseUndoable.class,
                "preSelection",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.entry.post-selection",
                BaseUndoable.class,
                "postSelection",
                "()Ljava/lang/Object;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.custom-empty-undo.class", internal(CustomEmptyEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.custom-empty-undo.custom-id",
                CustomEmptyEntry.class,
                "getCustomID",
                "()Ljava/lang/String;"));

        // AddOrRemove (Drawable -> ArtMesh / ArtPath)
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.class", internal(BaseAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.owner",
                BaseAddOrRemove.class,
                "getOwner",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.index", BaseAddOrRemove.class, "getInsertIndex", "()I"));
        s.add(method("cubism.editor-history.semantic.add-remove.is-add", BaseAddOrRemove.class, "isAdd", "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.drawable.class", internal(DrawableAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.drawable.item",
                DrawableAddOrRemove.class,
                "getItem",
                desc(ControllableBase.class)));

        // Model targets
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-source.class", internal(ArtPathSourceDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ControllableBase.class,
                "id",
                desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                ControllableBase.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.id.value", IdDouble.class, "value", "()Ljava/lang/String;"));

        return List.copyOf(s);
    }

    // ---- Test doubles ----

    public static class BaseUndoable {
        private final String name;

        BaseUndoable(final String name) {
            this.name = name;
        }

        public String presentationName() {
            return name;
        }

        public Object preSelection() {
            return null;
        }

        public Object postSelection() {
            return null;
        }
    }

    public static final class GroupEntry extends BaseUndoable {
        final List<Object> children = new ArrayList<>();

        GroupEntry(final String name) {
            super(name);
        }

        public List<Object> children() {
            return children;
        }

        public int count() {
            return children.size();
        }
    }

    public static final class SimpleEntry extends BaseUndoable {
        private final Object target;
        private final Object undo;
        private final Object redo;

        SimpleEntry(final Object target, final Object undo, final Object redo) {
            super("Simple edit");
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

    public record GuidDouble(String value) {}

    public record IdDouble(String value) {}

    public static final class ArtPathBrushDouble {
        private final IdDouble id;
        private final GuidDouble guid;
        private final String name;
        private final String drawingCurveType;
        private final float widthCoefficient;

        ArtPathBrushDouble(
                final String id,
                final String guid,
                final String name,
                final String drawingCurveType,
                final float widthCoefficient) {
            this.id = new IdDouble(id);
            this.guid = new GuidDouble(guid);
            this.name = name;
            this.drawingCurveType = drawingCurveType;
            this.widthCoefficient = widthCoefficient;
        }

        public IdDouble id() {
            return id;
        }

        public GuidDouble guid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public String getDrawingCurveType() {
            return drawingCurveType;
        }

        public float getWidthCoefficient() {
            return widthCoefficient;
        }
    }

    public static final class BrushUndoDataDouble {
        private final ArtPathBrushDouble original;
        private final String name;
        private final String drawingCurveType;
        private final float widthCoefficient;

        BrushUndoDataDouble(
                final ArtPathBrushDouble original,
                final String name,
                final String drawingCurveType,
                final float widthCoefficient) {
            this.original = original;
            this.name = name;
            this.drawingCurveType = drawingCurveType;
            this.widthCoefficient = widthCoefficient;
        }

        public ArtPathBrushDouble getOriginal() {
            return original;
        }

        public String getName() {
            return name;
        }

        public String getDrawingCurveType() {
            return drawingCurveType;
        }

        public float getWidthCoefficient() {
            return widthCoefficient;
        }
    }

    public static final class SelectionEntry extends BaseUndoable {
        SelectionEntry() {
            super("Selection");
        }
    }

    public static final class CustomEmptyEntry extends BaseUndoable {
        private final String customId;

        CustomEmptyEntry(final String customId) {
            super("Custom empty");
            this.customId = customId;
        }

        public String getCustomID() {
            return customId;
        }
    }

    public static class BaseAddOrRemove extends BaseUndoable {
        private final boolean add;
        private final int index;
        private final Object owner;

        BaseAddOrRemove(final boolean add, final int index, final Object owner) {
            super("AddOrRemove");
            this.add = add;
            this.index = index;
            this.owner = owner;
        }

        public boolean isAdd() {
            return add;
        }

        public int getInsertIndex() {
            return index;
        }

        public Object getOwner() {
            return owner;
        }
    }

    public static final class DrawableAddOrRemove extends BaseAddOrRemove {
        private final ControllableBase item;

        DrawableAddOrRemove(final boolean add, final ControllableBase item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public ControllableBase getItem() {
            return item;
        }
    }

    public static class ControllableBase {
        private final IdDouble id;
        private final String localName;

        ControllableBase(final IdDouble id, final String localName) {
            this.id = id;
            this.localName = localName;
        }

        public IdDouble id() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }
    }

    public static final class ArtPathSourceDouble extends ControllableBase {
        ArtPathSourceDouble(final IdDouble id, final String localName) {
            super(id, localName);
        }
    }
}
