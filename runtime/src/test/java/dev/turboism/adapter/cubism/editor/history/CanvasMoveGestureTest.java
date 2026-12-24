package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies canvas move target attribution for box, mesh-point, and rotation-point actions
 * exclusively through mocked {@link VerifiedMemberResolver} plans.
 */
class CanvasMoveGestureTest {

    @AfterEach
    void clearHostState() {
        AppDouble.current = null;
    }

    @Test
    void boxActionAttributesWarpDeformerMoveAndPreservesPartialContract() {
        final Object undoEntry = new Object();
        final WarpDouble warp = new WarpDouble("warp-body", "BodyWarp");
        final BoxActionDouble action = new BoxActionDouble(new HandleKindDouble(100), undoEntry);
        AppDouble.current = new AppDouble(
                new ViewDouble(new ActionManagerDouble(action)), new DocumentDouble(new SelectorDouble(List.of(warp))));

        final CanvasMoveGesture gesture = new CanvasMoveGesture(resolver(allMoveSelectors()));
        assertTrue(gesture.isAuthorized());
        gesture.observeCurrentMove();

        final HistoryEntryDetail detail = gesture.apply(undoEntry, "Move", HistoryEntryDetail.labelOnly("Move"));
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.of("history.detail.move-delta-unavailable"), detail.degradationCode());
        assertEquals(1, detail.targets().size());
        assertEquals("WARP_DEFORMER", detail.targets().get(0).type());
        assertEquals(Optional.of("warp-body"), detail.targets().get(0).id());
        assertEquals(Optional.of("BodyWarp"), detail.targets().get(0).displayName());
        assertEquals(1, detail.changes().size());
        assertEquals(HistoryChange.Operation.MOVE, detail.changes().get(0).operation());
        assertEquals(Optional.of("translation"), detail.changes().get(0).property());
    }

    @Test
    void boxActionRejectsNonMoveHandleCode() {
        final Object undoEntry = new Object();
        final WarpDouble warp = new WarpDouble("warp-body", "BodyWarp");
        final BoxActionDouble action = new BoxActionDouble(new HandleKindDouble(200), undoEntry);
        AppDouble.current = new AppDouble(
                new ViewDouble(new ActionManagerDouble(action)), new DocumentDouble(new SelectorDouble(List.of(warp))));

        final CanvasMoveGesture gesture = new CanvasMoveGesture(resolver(allMoveSelectors()));
        gesture.observeCurrentMove();

        final HistoryEntryDetail baseline = HistoryEntryDetail.labelOnly("Scale");
        assertSame(baseline, gesture.apply(undoEntry, "Scale", baseline));
    }

    @Test
    void meshPointActionAttributesArtMeshVertexMove() {
        final Object undoEntry = new Object();
        final ArtMeshDouble mesh = new ArtMeshDouble("mesh-face", "FaceMesh");
        final MeshPointActionDouble action =
                new MeshPointActionDouble(new PointHitDouble(new MeshPointDouble(mesh)), undoEntry);
        AppDouble.current = new AppDouble(new ViewDouble(new ActionManagerDouble(action)), null);

        final CanvasMoveGesture gesture = new CanvasMoveGesture(resolver(allMoveSelectors()));
        assertTrue(gesture.isAuthorized());
        gesture.observeCurrentMove();

        final HistoryEntryDetail detail = gesture.apply(undoEntry, "Move Vertex", HistoryEntryDetail.labelOnly("Move"));
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.of("history.detail.move-delta-unavailable"), detail.degradationCode());
        assertEquals(1, detail.targets().size());
        assertEquals("ART_MESH", detail.targets().get(0).type());
        assertEquals(Optional.of("mesh-face"), detail.targets().get(0).id());
        assertEquals(1, detail.changes().size());
        assertEquals(HistoryChange.Operation.SET, detail.changes().get(0).operation());
        assertEquals(Optional.of("vertexPositions"), detail.changes().get(0).property());
    }

    @Test
    void rotationPointActionAttributesRotationDeformerMove() {
        final Object undoEntry = new Object();
        final RotationDouble rotation = new RotationDouble("rot-head", "HeadRotation");
        final RotationPointActionDouble action =
                new RotationPointActionDouble(new PointHitDouble(new RotationPointDouble(rotation)), undoEntry);
        AppDouble.current = new AppDouble(new ViewDouble(new ActionManagerDouble(action)), null);

        final CanvasMoveGesture gesture = new CanvasMoveGesture(resolver(allMoveSelectors()));
        assertTrue(gesture.isAuthorized());
        gesture.observeCurrentMove();

        final HistoryEntryDetail detail =
                gesture.apply(undoEntry, "Move Rotation", HistoryEntryDetail.labelOnly("Move"));
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.of("history.detail.move-delta-unavailable"), detail.degradationCode());
        assertEquals(1, detail.targets().size());
        assertEquals("ROTATION_DEFORMER", detail.targets().get(0).type());
        assertEquals(Optional.of("rot-head"), detail.targets().get(0).id());
        assertEquals(1, detail.changes().size());
        assertEquals(HistoryChange.Operation.MOVE, detail.changes().get(0).operation());
        assertEquals(Optional.of("translation"), detail.changes().get(0).property());
    }

    @Test
    void unauthorizedResolverFailsClosedWithoutObserving() {
        final Object undoEntry = new Object();
        final WarpDouble warp = new WarpDouble("warp-body", "BodyWarp");
        final BoxActionDouble action = new BoxActionDouble(new HandleKindDouble(100), undoEntry);
        AppDouble.current = new AppDouble(
                new ViewDouble(new ActionManagerDouble(action)), new DocumentDouble(new SelectorDouble(List.of(warp))));

        final CanvasMoveGesture gesture = new CanvasMoveGesture(resolver(List.of(StaticSelector.classSelector(
                "cubism.editor-history.semantic.unrelated.class", internal(Object.class)))));
        assertFalse(gesture.isAuthorized());
        gesture.observeCurrentMove();

        final HistoryEntryDetail baseline = HistoryEntryDetail.labelOnly("Move");
        assertSame(baseline, gesture.apply(undoEntry, "Move", baseline));
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                CanvasMoveGestureTest.class.getClassLoader());
    }

    private static List<StaticSelector> allMoveSelectors() {
        final List<StaticSelector> all = new ArrayList<>();
        all.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(AppDouble.class),
                "getInstance",
                desc(AppDouble.class),
                StaticSelector.ACCESS_PUBLIC));
        all.add(method(
                "cubism.editor-model.app-controller.current-view",
                AppDouble.class,
                "getCurrentView",
                desc(ViewDouble.class)));
        all.add(method(
                "cubism.editor-model.app-controller.current-document",
                AppDouble.class,
                "getCurrentDocument",
                desc(DocumentDouble.class)));
        all.add(method(
                "cubism.editor-history.semantic.view.action-manager",
                ViewDouble.class,
                "getActionManager",
                desc(ActionManagerDouble.class)));
        all.add(method(
                "cubism.editor-history.semantic.action-manager.current-action",
                ActionManagerDouble.class,
                "getCurrentAction",
                "()Ljava/lang/Object;"));

        // Box action selectors
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.canvas-move.box-action.class", internal(BoxActionDouble.class)));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.canvas-move.box-action.kind",
                internal(BoxActionDouble.class),
                "b",
                type(HandleKindDouble.class),
                StaticSelector.ACCESS_PRIVATE));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.canvas-move.box-action.undo",
                internal(BoxActionDouble.class),
                "q",
                "Ljava/lang/Object;",
                StaticSelector.ACCESS_PRIVATE));
        all.add(method(
                "cubism.editor-history.semantic.canvas-move.action-kind.code",
                HandleKindDouble.class,
                "getCode",
                "()I"));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.modeling-document.class", internal(DocumentDouble.class)));
        all.add(method(
                "cubism.editor-model.modeling-document.selector",
                DocumentDouble.class,
                "getSelector",
                desc(SelectorDouble.class)));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.modeling-selector.class", internal(SelectorDouble.class)));
        all.add(method(
                "cubism.editor-model.modeling-selector.selected-objects",
                SelectorDouble.class,
                "getSelectedObjects",
                "()Ljava/util/List;"));

        // Point hit and point action selectors
        all.add(method(
                "cubism.editor-history.semantic.canvas-move.point-hit.point",
                PointHitDouble.class,
                "getPoint",
                desc(PointBase.class)));
        all.add(method(
                "cubism.editor-model.modeling-point.source", PointBase.class, "getSource", desc(SourceBase.class)));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.canvas-move.mesh-point-action.class",
                internal(MeshPointActionDouble.class)));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.canvas-move.mesh-point-action.hit",
                internal(MeshPointActionDouble.class),
                "a",
                type(PointHitDouble.class),
                StaticSelector.ACCESS_PRIVATE));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.canvas-move.mesh-point-action.undo",
                internal(MeshPointActionDouble.class),
                "d",
                "Ljava/lang/Object;",
                StaticSelector.ACCESS_PRIVATE));
        all.add(StaticSelector.classSelector(
                "cubism.editor-model.modeling-mesh-point.class", internal(MeshPointDouble.class)));

        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.canvas-move.rotation-point-action.class",
                internal(RotationPointActionDouble.class)));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.canvas-move.rotation-point-action.hit",
                internal(RotationPointActionDouble.class),
                "a",
                type(PointHitDouble.class),
                StaticSelector.ACCESS_PRIVATE));
        all.add(StaticSelector.field(
                "cubism.editor-history.semantic.canvas-move.rotation-point-action.undo",
                internal(RotationPointActionDouble.class),
                "e",
                "Ljava/lang/Object;",
                StaticSelector.ACCESS_PRIVATE));
        all.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.canvas-move.rotation-point.class",
                internal(RotationPointDouble.class)));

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

    public static final class AppDouble {
        static AppDouble current;
        private final ViewDouble view;
        private final DocumentDouble document;

        AppDouble(final ViewDouble view, final DocumentDouble document) {
            this.view = view;
            this.document = document;
        }

        public static AppDouble getInstance() {
            return current;
        }

        public ViewDouble getCurrentView() {
            return view;
        }

        public DocumentDouble getCurrentDocument() {
            return document;
        }
    }

    public static final class ViewDouble {
        private final ActionManagerDouble manager;

        ViewDouble(final ActionManagerDouble manager) {
            this.manager = manager;
        }

        public ActionManagerDouble getActionManager() {
            return manager;
        }
    }

    public static final class ActionManagerDouble {
        private final Object currentAction;

        ActionManagerDouble(final Object currentAction) {
            this.currentAction = currentAction;
        }

        public Object getCurrentAction() {
            return currentAction;
        }
    }

    public static final class DocumentDouble {
        private final SelectorDouble selector;

        DocumentDouble(final SelectorDouble selector) {
            this.selector = selector;
        }

        public SelectorDouble getSelector() {
            return selector;
        }
    }

    public static final class SelectorDouble {
        private final List<Object> selected;

        SelectorDouble(final List<Object> selected) {
            this.selected = selected;
        }

        public List<Object> getSelectedObjects() {
            return selected;
        }
    }

    public static final class HandleKindDouble {
        private final int code;

        HandleKindDouble(final int code) {
            this.code = code;
        }

        public int getCode() {
            return code;
        }
    }

    public static final class BoxActionDouble {
        @SuppressWarnings("unused")
        private final HandleKindDouble b;

        @SuppressWarnings("unused")
        private final Object q;

        BoxActionDouble(final HandleKindDouble kind, final Object undo) {
            this.b = kind;
            this.q = undo;
        }
    }

    public static final class MeshPointActionDouble {
        @SuppressWarnings("unused")
        private final PointHitDouble a;

        @SuppressWarnings("unused")
        private final Object d;

        MeshPointActionDouble(final PointHitDouble hit, final Object undo) {
            this.a = hit;
            this.d = undo;
        }
    }

    public static final class RotationPointActionDouble {
        @SuppressWarnings("unused")
        private final PointHitDouble a;

        @SuppressWarnings("unused")
        private final Object e;

        RotationPointActionDouble(final PointHitDouble hit, final Object undo) {
            this.a = hit;
            this.e = undo;
        }
    }

    public static final class PointHitDouble {
        private final PointBase point;

        PointHitDouble(final PointBase point) {
            this.point = point;
        }

        public PointBase getPoint() {
            return point;
        }
    }

    public static class PointBase {
        private final SourceBase source;

        PointBase(final SourceBase source) {
            this.source = source;
        }

        public SourceBase getSource() {
            return source;
        }
    }

    public static final class MeshPointDouble extends PointBase {
        MeshPointDouble(final ArtMeshDouble source) {
            super(source);
        }
    }

    public static final class RotationPointDouble extends PointBase {
        RotationPointDouble(final RotationDouble source) {
            super(source);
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
