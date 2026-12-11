package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.io.Sha256;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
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

/** Associates the native move handle with the Undo entry that owns the gesture. */
final class WarpMoveGesture {
    private static final String CANVAS = "com.jogamp.opengl.awt.GLJPanel";
    private static final String BOX_ACTION_SHA256 = "2910bdfac1e8de9a4b5dcdb4b46e0cdd5c6908fe63fe0688abd77cd10f26980c";
    private static final int MAX_ACTION_CLASS_BYTES = 64 * 1024;
    private static final String APP = "com.live2d.cubism.CEAppCtrl";
    private static final String VIEW = "com.live2d.cubism.view.context.CEViewContext";
    private static final String ACTION_MANAGER = "com.live2d.cubism.view.context.actionManager.CEActionManager";
    private static final String BOX_ACTION = "com.live2d.cubism.view.context.action.h$a";
    private static final String ACTION_KIND = "com.live2d.cubism.view.context.boundingBox.ACBoundingBox$a";
    private static final String UNDO = "com.live2d.undo.ACUndoable";
    private static final String APP_INSTANCE = "access$get_instance$cp";
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String VIEW_ACTION_MANAGER = "getActionManager";
    private static final String CURRENT_ACTION = "getCurAction";
    private static final String ACTION_KIND_FIELD = "b";
    private static final String ACTION_UNDO_FIELD = "q";
    private static final String ACTION_CODE = "a";
    private static final int MOVE_HANDLE_CODE = 100;
    private static final int FIRST_TARGET = 0;
    private static final String WARP = "WARP_DEFORMER";
    private static final String TRANSLATION = "translation";
    private static final String MOVE_DELTA_UNAVAILABLE = "history.detail.move-delta-unavailable";

    private final Access access;
    private final AWTEventListener listener = this::observeRelease;
    private volatile WeakReference<Object> moveEntry = new WeakReference<>(null);
    private Toolkit toolkit;

    WarpMoveGesture(final VerifiedMemberResolver resolver) {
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
        moveEntry.clear();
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
            final Object move = access.currentMoveEntry();
            if (move != null) {
                moveEntry = new WeakReference<>(move);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // The undo decoder remains authoritative when the live gesture is unavailable.
        }
    }

    HistoryEntryDetail apply(final Object entry, final HistoryEntryDetail detail) {
        if (moveEntry.get() != entry || detail == null) {
            return detail;
        }
        moveEntry.clear();
        final Set<HistoryTarget> targets = new LinkedHashSet<>();
        collectTargets(detail, targets);
        if (targets.size() != 1 || !targets.iterator().next().type().equals(WARP)) {
            return detail;
        }
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.MOVE,
                Optional.of(FIRST_TARGET),
                Optional.of(TRANSLATION),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.UNKNOWN, Optional.empty(), List.of()));
        return new HistoryEntryDetail(
                detail.summary(),
                HistoryAction.DetailLevel.PARTIAL,
                detail.origin(),
                List.copyOf(targets),
                List.of(change),
                detail.group().filter(group -> !group.truncated()),
                Optional.of(MOVE_DELTA_UNAVAILABLE));
    }

    private static void collectTargets(final HistoryEntryDetail detail, final Set<HistoryTarget> targets) {
        targets.addAll(detail.targets());
        detail.group().ifPresent(group -> group.children().forEach(child -> collectTargets(child, targets)));
    }

    private record Access(
            Method instance,
            Method currentView,
            Method actionManager,
            Method currentAction,
            Class<?> boxAction,
            Field actionKind,
            Method actionCode,
            Field actionUndo) {

        static Access forReviewedHost(final VerifiedMemberResolver resolver) {
            try {
                final ClassLoader loader = resolver.hostClassLoader();
                if (!matchesReviewedAction(loader)) {
                    return null;
                }
                final Class<?> box = loader.loadClass(BOX_ACTION);
                final Field kind = box.getDeclaredField(ACTION_KIND_FIELD);
                final Field undo = box.getDeclaredField(ACTION_UNDO_FIELD);
                if (kind.getType() != loader.loadClass(ACTION_KIND) || undo.getType() != loader.loadClass(UNDO)) {
                    return null;
                }
                ReflectAccess.open(kind);
                ReflectAccess.open(undo);
                final Class<?> app = loader.loadClass(APP);
                return new Access(
                        app.getMethod(APP_INSTANCE),
                        app.getMethod(CURRENT_VIEW),
                        loader.loadClass(VIEW).getMethod(VIEW_ACTION_MANAGER),
                        loader.loadClass(ACTION_MANAGER).getMethod(CURRENT_ACTION),
                        box,
                        kind,
                        kind.getType().getMethod(ACTION_CODE),
                        undo);
            } catch (IOException | ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }

        private static boolean matchesReviewedAction(final ClassLoader loader) throws IOException {
            try (var bytes = loader.getResourceAsStream(BOX_ACTION.replace('.', '/') + ".class")) {
                return bytes != null && BOX_ACTION_SHA256.equals(Sha256.hex(bytes.readNBytes(MAX_ACTION_CLASS_BYTES)));
            }
        }

        Object currentMoveEntry() throws ReflectiveOperationException {
            final Object app = instance.invoke(null);
            if (app == null) return null;
            final Object view = currentView.invoke(app);
            if (view == null) return null;
            final Object action = currentAction.invoke(actionManager.invoke(view));
            return action != null
                            && action.getClass() == boxAction
                            && Integer.valueOf(MOVE_HANDLE_CODE).equals(actionCode.invoke(actionKind.get(action)))
                    ? actionUndo.get(action)
                    : null;
        }
    }
}
