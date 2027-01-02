package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CanvasMoveGestureTest {

    @Test
    void disabledWhenOptionalGestureActionAliasesAreAbsent() {
        final VerifiedMemberResolver resolver = buildResolver(false);
        final CanvasMoveGesture gesture = new CanvasMoveGesture(resolver);
        assertFalse(gesture.isEnabled(), "resolvers without gesture action aliases must disable gestures");
    }

    @Test
    void enabledWhenVerifiedGestureAliasesArePresent() {
        final VerifiedMemberResolver resolver = buildResolver(true);
        final CanvasMoveGesture gesture = new CanvasMoveGesture(resolver);
        assertTrue(gesture.isEnabled(), "reviewed hosts with verified gesture action aliases must enable gestures");
    }

    @Test
    void attachAndDetachAreIdempotentAndLazy() {
        final CanvasMoveGesture gesture = new CanvasMoveGesture(buildResolver(true));
        try {
            assertFalse(gesture.isAttached());
            gesture.attach();
            assertTrue(gesture.isAttached());
            gesture.attach();
            assertTrue(gesture.isAttached());
            gesture.detach();
            assertFalse(gesture.isAttached());
            gesture.detach();
            assertFalse(gesture.isAttached());
            gesture.attach();
            assertTrue(gesture.isAttached());
        } finally {
            gesture.close();
        }
        assertFalse(gesture.isAttached());
    }

    @Test
    void nativeEditIngressAttachesAndDetachesCanvasMoveGestureWithDemand() {
        final NativeUndoIngressObserverTest.Manager manager = new NativeUndoIngressObserverTest.Manager();
        final NativeEditIngress ingress =
                new NativeEditIngress(buildResolverWithUndoManager(), manager, (o, r, s, l) -> {});
        try {
            ingress.setDemandEnabled(false);
            ingress.attach();
            assertFalse(
                    ingress.isCanvasMoveGestureAttached(),
                    "dormant attach must not register global AWT mouse listener");

            ingress.setDemandEnabled(true);
            assertTrue(
                    ingress.isCanvasMoveGestureAttached(),
                    "enabling demand on an attached ingress must attach CanvasMoveGesture");

            ingress.setDemandEnabled(false);
            assertFalse(ingress.isCanvasMoveGestureAttached(), "disabling demand must detach CanvasMoveGesture");

            ingress.setDemandEnabled(true);
            assertTrue(ingress.isCanvasMoveGestureAttached());

            ingress.setDemand(true, false);
            assertTrue(
                    ingress.isCanvasMoveGestureAttached(),
                    "commit-capture demand must keep CanvasMoveGesture attached without event subscribers");

            ingress.setDemand(false, false);
            assertFalse(
                    ingress.isCanvasMoveGestureAttached(),
                    "disabling both commit-capture and event-publication demand must detach CanvasMoveGesture");
        } finally {
            ingress.close();
        }
        assertFalse(ingress.isCanvasMoveGestureAttached(), "closing ingress must detach CanvasMoveGesture");
    }

    private static VerifiedMemberResolver buildResolverWithUndoManager() {
        final List<StaticSelector> selectors = new ArrayList<>(gestureSelectors(true));
        selectors.add(method(
                "cubism.editor-history.manager.entries",
                NativeUndoIngressObserverTest.Manager.class,
                "entries",
                "()Ljava/util/List;"));
        selectors.add(method(
                "cubism.editor-history.manager.position",
                NativeUndoIngressObserverTest.Manager.class,
                "position",
                "()I"));
        selectors.add(method(
                "cubism.editor-history.entry.presentation-name",
                NativeUndoIngressObserverTest.Entry.class,
                "presentationName",
                "()Ljava/lang/String;"));
        selectors.add(StaticSelector.classSelector(
                NativeUndoIngressObserver.LISTENER_CLASS_ALIAS,
                internal(NativeUndoIngressObserverTest.Listener.class)));
        selectors.add(method(
                NativeUndoIngressObserver.LISTENER_ADD_ALIAS,
                NativeUndoIngressObserverTest.Manager.class,
                "addUndoStateChangeListener",
                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"));
        selectors.add(method(
                NativeUndoIngressObserver.LISTENER_REMOVE_ALIAS,
                NativeUndoIngressObserverTest.Manager.class,
                "removeUndoStateChangeListener",
                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                selectors,
                CanvasMoveGestureTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver buildResolver(final boolean includeOptionalActions) {
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                gestureSelectors(includeOptionalActions),
                CanvasMoveGestureTest.class.getClassLoader());
    }

    private static List<StaticSelector> gestureSelectors(final boolean includeOptionalActions) {
        final List<StaticSelector> selectors = new ArrayList<>(List.of(
                StaticSelector.staticMethod(
                        "cubism.editor-model.app-controller.instance",
                        internal(FakeApp.class),
                        "getInstance",
                        desc(FakeApp.class),
                        0),
                method(
                        "cubism.editor-model.app-controller.current-view",
                        FakeApp.class,
                        "getCurrentView",
                        desc(FakeView.class)),
                method(
                        "cubism.editor-model.app-controller.current-document",
                        FakeApp.class,
                        "getCurrentDocument",
                        desc(FakeDocument.class)),
                method(
                        "cubism.editor-history.gesture.view.action-manager",
                        FakeView.class,
                        "getActionManager",
                        desc(FakeActionManager.class)),
                method(
                        "cubism.editor-history.gesture.action-manager.current-action",
                        FakeActionManager.class,
                        "getCurrentAction",
                        desc(Object.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.modeling-document.class", internal(FakeDocument.class)),
                method(
                        "cubism.editor-model.modeling-document.selector",
                        FakeDocument.class,
                        "getSelector",
                        desc(FakeSelector.class)),
                StaticSelector.classSelector(
                        "cubism.editor-history.gesture.modeling-selector.class", internal(FakeSelector.class)),
                method(
                        "cubism.editor-model.modeling-selector.selected-objects",
                        FakeSelector.class,
                        "getSelectedObjects",
                        desc(List.class)),
                method("cubism.editor-history.gesture.box-action-kind.code", FakeActionKind.class, "a", "()I"),
                method("cubism.editor-history.gesture.point-hit.point", FakePointHit.class, "a", desc(Object.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.modeling-mesh-point.class", internal(FakeMeshPoint.class)),
                method(
                        "cubism.editor-history.gesture.mesh-point.source",
                        FakeMeshPoint.class,
                        "getSource",
                        desc(Object.class)),
                StaticSelector.classSelector(
                        "cubism.editor-history.gesture.rotation-point.class", internal(FakeRotationPoint.class)),
                method(
                        "cubism.editor-history.gesture.rotation-point.source",
                        FakeRotationPoint.class,
                        "getSource",
                        desc(Object.class))));
        if (includeOptionalActions) {
            selectors.addAll(List.of(
                    StaticSelector.classSelector(
                            "cubism.editor-history.gesture.box-action.class", internal(FakeBoxAction.class)),
                    StaticSelector.field(
                            "cubism.editor-history.gesture.box-action.kind",
                            internal(FakeBoxAction.class),
                            "b",
                            type(FakeActionKind.class),
                            0),
                    StaticSelector.field(
                            "cubism.editor-history.gesture.box-action.undo",
                            internal(FakeBoxAction.class),
                            "q",
                            type(Object.class),
                            0),
                    StaticSelector.classSelector(
                            "cubism.editor-history.gesture.mesh-point-action.class",
                            internal(FakeMeshPointAction.class)),
                    StaticSelector.field(
                            "cubism.editor-history.gesture.mesh-point-action.hit",
                            internal(FakeMeshPointAction.class),
                            "a",
                            type(FakePointHit.class),
                            0),
                    StaticSelector.field(
                            "cubism.editor-history.gesture.mesh-point-action.undo",
                            internal(FakeMeshPointAction.class),
                            "d",
                            type(Object.class),
                            0),
                    StaticSelector.classSelector(
                            "cubism.editor-history.gesture.rotation-point-action.class",
                            internal(FakeRotationPointAction.class)),
                    StaticSelector.field(
                            "cubism.editor-history.gesture.rotation-point-action.hit",
                            internal(FakeRotationPointAction.class),
                            "a",
                            type(FakePointHit.class),
                            0),
                    StaticSelector.field(
                            "cubism.editor-history.gesture.rotation-point-action.undo",
                            internal(FakeRotationPointAction.class),
                            "e",
                            type(Object.class),
                            0)));
        }
        return selectors;
    }

    public static final class FakeApp {
        public static FakeApp getInstance() {
            return new FakeApp();
        }

        public FakeView getCurrentView() {
            return new FakeView();
        }

        public FakeDocument getCurrentDocument() {
            return new FakeDocument();
        }
    }

    public static final class FakeView {
        public FakeActionManager getActionManager() {
            return new FakeActionManager();
        }
    }

    public static final class FakeActionManager {
        public Object getCurrentAction() {
            return null;
        }
    }

    public static final class FakeDocument {
        public FakeSelector getSelector() {
            return new FakeSelector();
        }
    }

    public static final class FakeSelector {
        public List<Object> getSelectedObjects() {
            return List.of();
        }
    }

    public static final class FakeActionKind {
        public int a() {
            return 100;
        }
    }

    public static final class FakePointHit {
        public Object a() {
            return null;
        }
    }

    public static final class FakeMeshPoint {
        public Object getSource() {
            return null;
        }
    }

    public static final class FakeRotationPoint {
        public Object getSource() {
            return null;
        }
    }

    public static final class FakeBoxAction {
        private FakeActionKind b;
        private Object q;
    }

    public static final class FakeMeshPointAction {
        private FakePointHit a;
        private Object d;
    }

    public static final class FakeRotationPointAction {
        private FakePointHit a;
        private Object e;
    }
}
