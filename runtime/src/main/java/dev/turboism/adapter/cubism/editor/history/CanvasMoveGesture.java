package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;
import static dev.turboism.mapping.verification.ReviewedResourceTable.optionalHostSymbol;

import dev.turboism.adapter.cubism.editor.history.decoder.ModelTargetProjection;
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
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Associates native canvas move gestures with the Undo entry that owns the gesture. */
final class CanvasMoveGesture {

    private static final String CANVAS = "com.jogamp.opengl.awt.GLJPanel";

    private static final String APP = "com.live2d.cubism.CEAppCtrl";
    private static final String VIEW = "com.live2d.cubism.view.context.CEViewContext";
    private static final String ACTION_MANAGER = "com.live2d.cubism.view.context.actionManager.CEActionManager";
    private static final String POINT_HIT = hostSymbol("pointHit");
    private static final String ROTATION_POINT =
            "com.live2d.cubism.doc.model.deformer.rotation.RotationDeformerPointRef";
    private static final String MESH_POINT = "com.live2d.cubism.doc.model.drawable.artMesh.MeshPointRef";
    private static final String DOCUMENT = "com.live2d.cubism.doc.modeling.CModelingDocument";
    private static final String SELECTOR = "com.live2d.cubism.doc.modeling.CModelingSelector_Main";
    private static final String ACTION_KIND = hostSymbol("actionKind");
    private static final String UNDO = "com.live2d.undo.ACUndoable";
    private static final String APP_INSTANCE = "access$get_instance$cp";
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String VIEW_ACTION_MANAGER = "getActionManager";
    private static final String CURRENT_ACTION = "getCurAction";
    private static final String CURRENT_DOCUMENT = "getCurrentDoc";
    private static final String DOCUMENT_SELECTOR = "getSelector";
    private static final String SELECTED_OBJECTS = "getSelectedObjects";
    private static final String ACTION_KIND_FIELD = hostSymbol("actionKindField");
    private static final String ACTION_UNDO_FIELD = hostSymbol("actionUndoField");
    private static final String POINT_HIT_FIELD = hostSymbol("pointHitField");
    private static final String POINT_GETTER = hostSymbol("pointGetter");
    private static final String POINT_SOURCE = "getSource";
    private static final String ROTATION_UNDO_FIELD = hostSymbol("rotationUndoField");
    private static final String MESH_UNDO_FIELD = hostSymbol("meshUndoField");
    private static final String ACTION_CODE = hostSymbol("actionCode");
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
                if (loader == null) {
                    return null;
                }
                final Class<?> app = hostType(loader, APP);
                final Class<?> view = hostType(loader, VIEW);
                final Class<?> manager = hostType(loader, ACTION_MANAGER);
                final Method instance = app.getMethod(APP_INSTANCE);
                if (!Modifier.isStatic(instance.getModifiers()) || !app.isAssignableFrom(instance.getReturnType())) {
                    return null;
                }
                final Method currentView = app.getMethod(CURRENT_VIEW);
                final Method actionManager = view.getMethod(VIEW_ACTION_MANAGER);
                final Method currentAction = manager.getMethod(CURRENT_ACTION);
                if (currentView.getReturnType() == void.class
                        || actionManager.getReturnType() == void.class
                        || currentAction.getReturnType() == void.class) {
                    return null;
                }
                final String version = resolver.admittedCubismVersion();
                final String boxAction =
                        optionalHostSymbol(version, "boxAction").orElse(null);
                final String meshPointAction =
                        optionalHostSymbol(version, "meshPointAction").orElse(null);
                final String rotationPointAction =
                        optionalHostSymbol(version, "rotationPointAction").orElse(null);
                final BoxAccess box = boxAction == null ? null : tryBoxAccess(loader, app, boxAction);
                final PointAccess mesh = meshPointAction == null
                        ? null
                        : tryPointAccess(loader, meshPointAction, MESH_UNDO_FIELD, MESH_POINT, true);
                final PointAccess rotation = rotationPointAction == null
                        ? null
                        : tryPointAccess(loader, rotationPointAction, ROTATION_UNDO_FIELD, ROTATION_POINT, false);
                if (box == null && mesh == null && rotation == null) {
                    return null;
                }
                return new Access(instance, currentView, actionManager, currentAction, box, mesh, rotation);
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }

        private static BoxAccess tryBoxAccess(final ClassLoader loader, final Class<?> app, final String boxAction) {
            try {
                return BoxAccess.create(loader, app, boxAction);
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }

        private static PointAccess tryPointAccess(
                final ClassLoader loader,
                final String action,
                final String undoField,
                final String referenceType,
                final boolean vertex) {
            try {
                return PointAccess.create(loader, action, undoField, referenceType, vertex);
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return null;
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

        static BoxAccess create(final ClassLoader loader, final Class<?> app, final String boxAction)
                throws ReflectiveOperationException {
            final Class<?> type = hostType(loader, boxAction);
            final Class<?> kind = hostType(loader, ACTION_KIND);
            final Class<?> document = hostType(loader, DOCUMENT);
            final Class<?> selector = hostType(loader, SELECTOR);
            final Class<?> undoType = hostType(loader, UNDO);
            final Method code = kind.getMethod(ACTION_CODE);
            if (code.getReturnType() != int.class && code.getReturnType() != Integer.class) {
                throw new NoSuchMethodException(ACTION_CODE);
            }
            final Method selected = selector.getMethod(SELECTED_OBJECTS);
            if (!List.class.isAssignableFrom(selected.getReturnType())) {
                throw new NoSuchMethodException(SELECTED_OBJECTS);
            }
            return new BoxAccess(
                    type,
                    field(type, ACTION_KIND_FIELD, kind),
                    code,
                    field(type, ACTION_UNDO_FIELD, undoType),
                    document,
                    app.getMethod(CURRENT_DOCUMENT),
                    selector,
                    document.getMethod(DOCUMENT_SELECTOR),
                    selected);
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
            final Class<?> type = hostType(loader, action);
            final Class<?> hit = hostType(loader, POINT_HIT);
            final Class<?> reference = hostType(loader, referenceType);
            final Class<?> undoType = hostType(loader, UNDO);
            final Method point = hit.getMethod(POINT_GETTER);
            final Method source = reference.getMethod(POINT_SOURCE);
            if (point.getReturnType() == void.class || source.getReturnType() == void.class) {
                throw new NoSuchMethodException(POINT_GETTER);
            }
            return new PointAccess(
                    type,
                    field(type, POINT_HIT_FIELD, hit),
                    field(type, undoField, undoType),
                    point,
                    reference,
                    source,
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

    private static Class<?> hostType(final ClassLoader loader, final String name) throws ClassNotFoundException {
        final Class<?> type = loader.loadClass(name);
        if (type.getClassLoader() != loader) {
            throw new ClassNotFoundException(name);
        }
        return type;
    }

    private static Field field(final Class<?> owner, final String name, final Class<?> type)
            throws ReflectiveOperationException {
        final Field field = owner.getDeclaredField(name);
        if (field.getType() != type) throw new NoSuchFieldException(name);
        return ReflectAccess.open(field);
    }
}
