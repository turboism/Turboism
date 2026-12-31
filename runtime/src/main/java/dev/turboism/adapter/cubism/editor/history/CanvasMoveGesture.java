package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.ModelTargetProjection;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.lang.ref.WeakReference;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Associates native canvas move gestures with the Undo entry that owns the gesture. */
final class CanvasMoveGesture {

    private static final String CANVAS = "com.jogamp.opengl.awt.GLJPanel";

    private static final String APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String CURRENT_VIEW = "cubism.editor-model.app-controller.current-view";
    private static final String CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    private static final String VIEW_ACTION_MANAGER = "cubism.editor-history.gesture.view.action-manager";
    private static final String CURRENT_ACTION = "cubism.editor-history.gesture.action-manager.current-action";
    private static final String DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";
    private static final String DOCUMENT_SELECTOR = "cubism.editor-model.modeling-document.selector";
    private static final String SELECTOR_CLASS = "cubism.editor-history.gesture.modeling-selector.class";
    private static final String SELECTED_OBJECTS = "cubism.editor-model.modeling-selector.selected-objects";
    private static final String BOX_ACTION_CLASS = "cubism.editor-history.gesture.box-action.class";
    private static final String BOX_ACTION_KIND = "cubism.editor-history.gesture.box-action.kind";
    private static final String BOX_ACTION_UNDO = "cubism.editor-history.gesture.box-action.undo";
    private static final String ACTION_CODE = "cubism.editor-history.gesture.box-action-kind.code";
    private static final String MESH_POINT_ACTION_CLASS = "cubism.editor-history.gesture.mesh-point-action.class";
    private static final String MESH_POINT_ACTION_HIT = "cubism.editor-history.gesture.mesh-point-action.hit";
    private static final String MESH_POINT_ACTION_UNDO = "cubism.editor-history.gesture.mesh-point-action.undo";
    private static final String ROTATION_POINT_ACTION_CLASS =
            "cubism.editor-history.gesture.rotation-point-action.class";
    private static final String ROTATION_POINT_ACTION_HIT = "cubism.editor-history.gesture.rotation-point-action.hit";
    private static final String ROTATION_POINT_ACTION_UNDO = "cubism.editor-history.gesture.rotation-point-action.undo";
    private static final String POINT_HIT_POINT = "cubism.editor-history.gesture.point-hit.point";
    private static final String MESH_POINT_CLASS = "cubism.editor-model.modeling-mesh-point.class";
    private static final String MESH_POINT_SOURCE = "cubism.editor-history.gesture.mesh-point.source";
    private static final String ROTATION_POINT_CLASS = "cubism.editor-history.gesture.rotation-point.class";
    private static final String ROTATION_POINT_SOURCE = "cubism.editor-history.gesture.rotation-point.source";

    private static final int MOVE_HANDLE_CODE = 100;
    private static final int FIRST_TARGET = 0;
    private static final String WARP = "WARP_DEFORMER";
    private static final String ROTATION = "ROTATION_DEFORMER";
    private static final String MESH = "ART_MESH";
    private static final String TRANSLATION = "translation";
    private static final String VERTEX_POSITIONS = "vertexPositions";
    private static final String MOVE_DELTA_UNAVAILABLE = "history.detail.move-delta-unavailable";

    private final Access access;
    private final VerifiedMemberResolver resolver;
    private final AWTEventListener listener = this::observeRelease;
    private volatile Gesture gesture;
    private Toolkit toolkit;

    CanvasMoveGesture(final VerifiedMemberResolver resolver) {
        this.resolver = resolver;
        access = Access.forReviewedHost(resolver);
    }

    boolean isEnabled() {
        return access != null;
    }

    synchronized void attach() {
        if (access == null || toolkit != null) {
            return;
        }
        try {
            final Toolkit active = Toolkit.getDefaultToolkit();
            active.addAWTEventListener(listener, AWTEvent.MOUSE_EVENT_MASK);
            toolkit = active;
        } catch (SecurityException ignored) {
            // History still decodes coordinate snapshots when the host denies input observation.
        }
    }

    synchronized void detach() {
        if (toolkit != null) {
            toolkit.removeAWTEventListener(listener);
            toolkit = null;
        }
        gesture = null;
    }

    synchronized boolean isAttached() {
        return toolkit != null;
    }

    void close() {
        detach();
    }

    /** Reads the active handle before Cubism commits the Undo entry during mouse release. */
    private void observeRelease(final AWTEvent event) {
        if (!(event instanceof MouseEvent mouse)
                || mouse.getID() != MouseEvent.MOUSE_RELEASED
                || mouse.getButton() != MouseEvent.BUTTON1
                || !CANVAS.equals(mouse.getSource().getClass().getName())) {
            return;
        }
        try {
            gesture = access.currentMove(resolver);
        } catch (RuntimeException ignored) {
            // The undo decoder remains authoritative when the live gesture is unavailable.
        }
    }

    HistoryEntryDetail apply(final Object entry, final String label, final HistoryEntryDetail detail) {
        final Gesture observed = gesture;
        if (observed == null || observed.entry().get() != entry) {
            return detail;
        }
        gesture = null;
        return project(observed.target(), observed.vertex(), label, detail);
    }

    static HistoryEntryDetail project(
            final HistoryTarget subject, final boolean vertex, final String label, final HistoryEntryDetail detail) {
        final Set<HistoryTarget> targets = new LinkedHashSet<>();
        if (subject != null) {
            targets.add(subject);
        }
        if (detail != null && (targets.isEmpty() || vertex)) {
            collectTargets(detail, targets);
        }
        if (vertex) {
            targets.removeIf(target -> !MESH.equals(target.type()));
        }
        if (targets.isEmpty()
                || !vertex
                        && (targets.size() != 1
                                || !isDeformer(targets.iterator().next()))) {
            return detail;
        }
        if (detail != null
                && detail.targets().equals(List.copyOf(targets))
                && !detail.changes().isEmpty()
                && detail.changes().stream()
                        .allMatch(change -> vertex
                                ? change.property()
                                        .filter(VERTEX_POSITIONS::equals)
                                        .isPresent()
                                : change.operation() == HistoryChange.Operation.MOVE)) {
            return detail;
        }
        final HistoryChange change = new HistoryChange(
                vertex ? HistoryChange.Operation.SET : HistoryChange.Operation.MOVE,
                Optional.of(FIRST_TARGET),
                Optional.of(vertex ? VERTEX_POSITIONS : TRANSLATION),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        return new HistoryEntryDetail(
                detail == null ? HistoryEntryDetail.labelOnly(label).summary() : detail.summary(),
                HistoryAction.DetailLevel.PARTIAL,
                detail == null ? HistoryOrigin.hostUnattributed() : detail.origin(),
                List.copyOf(targets),
                List.of(change),
                detail == null ? Optional.empty() : detail.group().filter(group -> !group.truncated()),
                Optional.of(MOVE_DELTA_UNAVAILABLE));
    }

    private static boolean isDeformer(final HistoryTarget target) {
        return WARP.equals(target.type()) || ROTATION.equals(target.type());
    }

    private static void collectTargets(final HistoryEntryDetail detail, final Set<HistoryTarget> targets) {
        targets.addAll(detail.targets());
        detail.group().ifPresent(group -> group.children().forEach(child -> collectTargets(child, targets)));
    }

    private static boolean hasAllAliases(final VerifiedMemberResolver resolver, final Set<String> aliases) {
        for (final String alias : aliases) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    private record Gesture(WeakReference<Object> entry, HistoryTarget target, boolean vertex) {}

    private record Access(boolean boxEnabled, boolean meshEnabled, boolean rotationEnabled) {

        static Access forReviewedHost(final VerifiedMemberResolver resolver) {
            if (resolver == null
                    || !hasAllAliases(resolver, EditorHistorySemanticSelectorContract.GESTURE_BASE_REQUIRED_ALIASES)) {
                return null;
            }
            final boolean box =
                    hasAllAliases(resolver, EditorHistorySemanticSelectorContract.GESTURE_BOX_ACTION_ALIASES);
            final boolean mesh =
                    hasAllAliases(resolver, EditorHistorySemanticSelectorContract.GESTURE_MESH_POINT_ACTION_ALIASES);
            final boolean rotation = hasAllAliases(
                    resolver, EditorHistorySemanticSelectorContract.GESTURE_ROTATION_POINT_ACTION_ALIASES);
            if (!box && !mesh && !rotation) {
                return null;
            }
            return new Access(box, mesh, rotation);
        }

        Gesture currentMove(final VerifiedMemberResolver resolver) {
            try (GeneratedEditorHistoryRuntimeCallSites handles =
                    GeneratedEditorHistoryRuntimeCallSites.bind(resolver)) {
                final Object app = handles.editorModelAppControllerInstance().invokeStatic();
                if (app == null) return null;
                final Object view =
                        handles.editorModelAppControllerCurrentView().invoke(app);
                if (view == null) return null;
                final Object manager =
                        handles.editorHistoryGestureViewActionManager().invoke(view);
                if (manager == null) return null;
                final Object action =
                        handles.editorHistoryGestureActionManagerCurrentAction().invoke(manager);
                if (action == null) return null;
                if (boxEnabled && handles.editorHistoryGestureBoxActionClass().isExactInstance(action)) {
                    return boxGesture(app, action, resolver, handles);
                }
                if (meshEnabled
                        && handles.editorHistoryGestureMeshPointActionClass().isExactInstance(action)) {
                    return pointGesture(
                            action,
                            handles.editorHistoryGestureMeshPointActionHit(),
                            handles.editorHistoryGestureMeshPointActionUndo(),
                            handles.editorModelModelingMeshPointClass(),
                            handles.editorHistoryGestureMeshPointSource(),
                            true,
                            resolver,
                            handles);
                }
                if (rotationEnabled
                        && handles.editorHistoryGestureRotationPointActionClass()
                                .isExactInstance(action)) {
                    return pointGesture(
                            action,
                            handles.editorHistoryGestureRotationPointActionHit(),
                            handles.editorHistoryGestureRotationPointActionUndo(),
                            handles.editorHistoryGestureRotationPointClass(),
                            handles.editorHistoryGestureRotationPointSource(),
                            false,
                            resolver,
                            handles);
                }
                return null;
            }
        }

        private static Gesture boxGesture(
                final Object app,
                final Object action,
                final VerifiedMemberResolver resolver,
                final GeneratedEditorHistoryRuntimeCallSites handles) {
            final Object entry = handles.editorHistoryGestureBoxActionUndo().read(action);
            if (entry == null) return null;
            final Object kind = handles.editorHistoryGestureBoxActionKind().read(action);
            if (kind == null
                    || !Integer.valueOf(MOVE_HANDLE_CODE)
                            .equals(handles.editorHistoryGestureBoxActionKindCode()
                                    .invoke(kind))) {
                return null;
            }
            final Object currentDocument =
                    handles.editorModelAppControllerCurrentDocument().invoke(app);
            final Object currentSelector =
                    handles.editorModelModelingDocumentClass().isInstance(currentDocument)
                            ? handles.editorModelModelingDocumentSelector().invoke(currentDocument)
                            : null;
            final Object sources = handles.editorHistoryGestureModelingSelectorClass()
                            .isInstance(currentSelector)
                    ? handles.editorModelModelingSelectorSelectedObjects().invoke(currentSelector)
                    : null;
            if (!(sources instanceof List<?> values) || values.size() != 1) return null;
            return ModelTargetProjection.resolve(resolver, values.get(FIRST_TARGET))
                    .filter(target -> target.id().isPresent())
                    .filter(CanvasMoveGesture::isDeformer)
                    .map(target -> new Gesture(new WeakReference<>(entry), target, false))
                    .orElse(null);
        }

        private static Gesture pointGesture(
                final Object action,
                final dev.turboism.mapping.verification.VerifiedFieldHandle hitField,
                final dev.turboism.mapping.verification.VerifiedFieldHandle undoField,
                final dev.turboism.mapping.verification.VerifiedClassCheck referenceClass,
                final dev.turboism.mapping.verification.VerifiedMethodCallSite sourceMethod,
                final boolean vertex,
                final VerifiedMemberResolver resolver,
                final GeneratedEditorHistoryRuntimeCallSites handles) {
            final Object entry = undoField.read(action);
            final Object hitResult = hitField.read(action);
            final Object pointRef = hitResult == null
                    ? null
                    : handles.editorHistoryGesturePointHitPoint().invoke(hitResult);
            if (entry == null || !referenceClass.isInstance(pointRef)) return null;
            return ModelTargetProjection.resolve(resolver, sourceMethod.invoke(pointRef))
                    .filter(target -> target.id().isPresent())
                    .map(target -> new Gesture(new WeakReference<>(entry), target, vertex))
                    .orElse(null);
        }
    }
}
