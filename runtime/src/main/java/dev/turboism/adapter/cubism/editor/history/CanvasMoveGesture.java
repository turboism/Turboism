package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.ModelTargetProjection;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Associates native canvas move gestures with the Undo entry that owns the gesture. */
final class CanvasMoveGesture {
    private static final String CANVAS = "com.jogamp.opengl.awt.GLJPanel";
    private static final String BOX_ACTION_SHA256 = "2910bdfac1e8de9a4b5dcdb4b46e0cdd5c6908fe63fe0688abd77cd10f26980c";
    private static final int MAX_ACTION_CLASS_BYTES = 64 * 1024;
    private static final String APP = "com.live2d.cubism.CEAppCtrl";
    private static final String VIEW = "com.live2d.cubism.view.context.CEViewContext";
    private static final String ACTION_MANAGER = "com.live2d.cubism.view.context.actionManager.CEActionManager";
    private static final String BOX_ACTION = "com.live2d.cubism.view.context.action.h$a";
    private static final String ROTATION_POINT_ACTION = "com.live2d.cubism.view.context.action.U$b";
    private static final String MESH_POINT_ACTION = "com.live2d.cubism.view.context.action.T$e";
    private static final String ROTATION_POINT_SHA256 =
            "15ae46f8d70e85b459a9fd37cc073f2624652065e5bdb7ac0fbcb4bf7b9335a4";
    private static final String MESH_POINT_SHA256 = "b2da5f9aeaf000abd207530d58bec4e1a9666a1e3265bbaee0127586dae66368";
    private static final String POINT_HIT = "com.live2d.doc.selection.m";
    private static final String ROTATION_POINT =
            "com.live2d.cubism.doc.model.deformer.rotation.RotationDeformerPointRef";
    private static final String MESH_POINT = "com.live2d.cubism.doc.model.drawable.artMesh.MeshPointRef";
    private static final String DOCUMENT = "com.live2d.cubism.doc.modeling.CModelingDocument";
    private static final String SELECTOR = "com.live2d.cubism.doc.modeling.CModelingSelector_Main";
    private static final String ACTION_KIND = "com.live2d.cubism.view.context.boundingBox.ACBoundingBox$a";
    private static final String UNDO = "com.live2d.undo.ACUndoable";
    private static final String APP_INSTANCE = "access$get_instance$cp";
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String VIEW_ACTION_MANAGER = "getActionManager";
    private static final String CURRENT_ACTION = "getCurAction";
    private static final String CURRENT_DOCUMENT = "getCurrentDoc";
    private static final String DOCUMENT_SELECTOR = "getSelector";
    private static final String SELECTED_OBJECTS = "getSelectedObjects";
    private static final String ACTION_KIND_FIELD = "b";
    private static final String ACTION_UNDO_FIELD = "q";
    private static final String POINT_HIT_FIELD = "a";
    private static final String POINT_GETTER = "a";
    private static final String POINT_SOURCE = "getSource";
    private static final String ROTATION_UNDO_FIELD = "e";
    private static final String MESH_UNDO_FIELD = "d";
    private static final String ACTION_CODE = "a";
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

    void attach() {
        if (access != null) {
            try {
                final Toolkit active = Toolkit.getDefaultToolkit();
                active.addAWTEventListener(listener, AWTEvent.MOUSE_EVENT_MASK);
                toolkit = active;
            } catch (SecurityException ignored) {
                // History still decodes coordinate snapshots when the host denies input observation.
            }
        }
    }

    void close() {
        if (toolkit != null) {
            toolkit.removeAWTEventListener(listener);
            toolkit = null;
        }
        gesture = null;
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
        } catch (ReflectiveOperationException | RuntimeException ignored) {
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

    private record Gesture(WeakReference<Object> entry, HistoryTarget target, boolean vertex) {}

    private record Access(
            Method instance,
            Method currentView,
            Method actionManager,
            Method currentAction,
            BoxAccess box,
            PointAccess mesh,
            PointAccess rotation) {

        static Access forReviewedHost(final VerifiedMemberResolver resolver) {
            try {
                final ClassLoader loader = resolver.hostClassLoader();
                final boolean boxReviewed = matchesReviewedAction(loader, BOX_ACTION, BOX_ACTION_SHA256);
                final boolean meshReviewed = matchesReviewedAction(loader, MESH_POINT_ACTION, MESH_POINT_SHA256);
                final boolean rotationReviewed =
                        matchesReviewedAction(loader, ROTATION_POINT_ACTION, ROTATION_POINT_SHA256);
                if (!boxReviewed && !meshReviewed && !rotationReviewed) {
                    return null;
                }
                final Class<?> app = loader.loadClass(APP);
                return new Access(
                        app.getMethod(APP_INSTANCE),
                        app.getMethod(CURRENT_VIEW),
                        loader.loadClass(VIEW).getMethod(VIEW_ACTION_MANAGER),
                        loader.loadClass(ACTION_MANAGER).getMethod(CURRENT_ACTION),
                        boxReviewed ? BoxAccess.create(loader, app) : null,
                        meshReviewed
                                ? PointAccess.create(loader, MESH_POINT_ACTION, MESH_UNDO_FIELD, MESH_POINT, true)
                                : null,
                        rotationReviewed
                                ? PointAccess.create(
                                        loader, ROTATION_POINT_ACTION, ROTATION_UNDO_FIELD, ROTATION_POINT, false)
                                : null);
            } catch (IOException | ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }

        private static boolean matchesReviewedAction(final ClassLoader loader, final String type, final String digest)
                throws IOException {
            try (var bytes = loader.getResourceAsStream(type.replace('.', '/') + ".class")) {
                return bytes != null && digest.equals(Sha256.hex(bytes.readNBytes(MAX_ACTION_CLASS_BYTES)));
            }
        }

        Gesture currentMove(final VerifiedMemberResolver resolver) throws ReflectiveOperationException {
            final Object app = instance.invoke(null);
            if (app == null) return null;
            final Object view = currentView.invoke(app);
            if (view == null) return null;
            final Object action = currentAction.invoke(actionManager.invoke(view));
            if (action == null) return null;
            if (box != null && action.getClass() == box.type()) return box.gesture(app, action, resolver);
            if (mesh != null && action.getClass() == mesh.type()) return mesh.gesture(action, resolver);
            if (rotation != null && action.getClass() == rotation.type()) return rotation.gesture(action, resolver);
            return null;
        }
    }

    private record BoxAccess(
            Class<?> type,
            Field kind,
            Method code,
            Field undo,
            Class<?> documentType,
            Method document,
            Class<?> selectorType,
            Method selector,
            Method selected) {

        static BoxAccess create(final ClassLoader loader, final Class<?> app) throws ReflectiveOperationException {
            final Class<?> type = loader.loadClass(BOX_ACTION);
            final Class<?> kind = loader.loadClass(ACTION_KIND);
            final Class<?> document = loader.loadClass(DOCUMENT);
            final Class<?> selector = loader.loadClass(SELECTOR);
            return new BoxAccess(
                    type,
                    field(type, ACTION_KIND_FIELD, kind),
                    kind.getMethod(ACTION_CODE),
                    field(type, ACTION_UNDO_FIELD, loader.loadClass(UNDO)),
                    document,
                    app.getMethod(CURRENT_DOCUMENT),
                    selector,
                    document.getMethod(DOCUMENT_SELECTOR),
                    selector.getMethod(SELECTED_OBJECTS));
        }

        Gesture gesture(final Object app, final Object action, final VerifiedMemberResolver resolver)
                throws ReflectiveOperationException {
            final Object entry = undo.get(action);
            if (entry == null || !Integer.valueOf(MOVE_HANDLE_CODE).equals(code.invoke(kind.get(action)))) return null;
            final Object currentDocument = document.invoke(app);
            final Object currentSelector =
                    documentType.isInstance(currentDocument) ? selector.invoke(currentDocument) : null;
            final Object sources = selectorType.isInstance(currentSelector) ? selected.invoke(currentSelector) : null;
            if (!(sources instanceof List<?> values) || values.size() != 1) return null;
            return ModelTargetProjection.resolve(resolver, values.get(FIRST_TARGET))
                    .filter(target -> target.id().isPresent())
                    .filter(CanvasMoveGesture::isDeformer)
                    .map(target -> new Gesture(new WeakReference<>(entry), target, false))
                    .orElse(null);
        }
    }

    private record PointAccess(
            Class<?> type, Field hit, Field undo, Method point, Class<?> reference, Method source, boolean vertex) {

        static PointAccess create(
                final ClassLoader loader,
                final String action,
                final String undoField,
                final String referenceType,
                final boolean vertex)
                throws ReflectiveOperationException {
            final Class<?> type = loader.loadClass(action);
            final Class<?> hit = loader.loadClass(POINT_HIT);
            final Class<?> reference = loader.loadClass(referenceType);
            return new PointAccess(
                    type,
                    field(type, POINT_HIT_FIELD, hit),
                    field(type, undoField, loader.loadClass(UNDO)),
                    hit.getMethod(POINT_GETTER),
                    reference,
                    reference.getMethod(POINT_SOURCE),
                    vertex);
        }

        Gesture gesture(final Object action, final VerifiedMemberResolver resolver)
                throws ReflectiveOperationException {
            final Object entry = undo.get(action);
            final Object hitResult = hit.get(action);
            final Object pointRef = hitResult == null ? null : point.invoke(hitResult);
            if (entry == null || !reference.isInstance(pointRef)) return null;
            return ModelTargetProjection.resolve(resolver, source.invoke(pointRef))
                    .filter(target -> target.id().isPresent())
                    .map(target -> new Gesture(new WeakReference<>(entry), target, vertex))
                    .orElse(null);
        }
    }

    private static Field field(final Class<?> owner, final String name, final Class<?> type)
            throws ReflectiveOperationException {
        final Field field = owner.getDeclaredField(name);
        if (field.getType() != type) throw new NoSuchFieldException(name);
        return ReflectAccess.open(field);
    }
}
