package dev.turboism.ui.panel;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.SharedViewStateAdapter;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;

/**
 * Coordinates multiple Swing view wrappers around one underlying {@link JComponent}.
 *
 * <p>Replaces the wrapped component in its original parent with a dock view while secondary views
 * mirror the same component in real time. Each view keeps its own layout size and optional scroll
 * position while pointer or focus interaction transfers live ownership without duplicating
 * internal widget state.</p>
 */
final class SharedComponentPortal {

    private static final System.Logger LOG = System.getLogger(SharedComponentPortal.class.getName());
    static final String PORTAL_VIEW_CLIENT_PROPERTY = "turboism.sharedPortal.view";

    private static final String DOCK_VIEW_NAME_PREFIX = "turboism.sharedPortal.dock.";
    private static final String SECONDARY_VIEW_NAME_PREFIX = "turboism.sharedPortal.view.";
    private static final String FALLBACK_CARD_KEY_PREFIX = "turboism.sharedPortal.restored.";
    private static final double MIN_SNAPSHOT_SCALE = 1.0;

    private final JComponent target;
    private final Container originalParent;
    private final Object originalConstraints;
    private final int originalIndex;
    private final boolean originalVisible;
    private final String cardKey;
    private final Runnable reselectSource;
    private final Runnable onDisposed;
    private final SharedViewStateAdapter viewStateAdapter;
    private final SharedComponentExpansionState.FolderVisualCache folderVisualCache =
            new SharedComponentExpansionState.FolderVisualCache();
    private final ReentrantLock stateLock = new ReentrantLock();
    private final List<SharedComponentView> views = new ArrayList<>();
    private final List<Runnable> externalReclaimCallbacks = new ArrayList<>();
    private final AtomicBoolean mirrorRepaintQueued = new AtomicBoolean();
    private final HierarchyListener externalReclaimListener;
    private final SharedComponentView dockView;
    private SharedComponentView activeView;
    private boolean reparenting;
    private boolean paintingMirror;
    private boolean closed;
    private volatile boolean scrollSyncPosition = false;
    private volatile boolean syncSelection = true;
    private volatile boolean syncExpandState = true;

    private SharedComponentPortal(
            final JComponent target,
            final Container originalParent,
            final Object originalConstraints,
            final int originalIndex,
            final boolean originalVisible,
            final String cardKey,
            final Runnable reselectSource,
            final Runnable onDisposed,
            final SharedViewStateAdapter viewStateAdapter) {
        this.target = target;
        this.originalParent = originalParent;
        this.originalConstraints = originalConstraints;
        this.originalIndex = originalIndex;
        this.originalVisible = originalVisible;
        this.cardKey = cardKey;
        this.reselectSource = reselectSource;
        this.onDisposed = onDisposed;
        this.viewStateAdapter = viewStateAdapter;
        this.externalReclaimListener = this::onTargetHierarchyChanged;
        this.dockView = originalParent != null
                ? new SharedComponentView(this, DOCK_VIEW_NAME_PREFIX + System.identityHashCode(target), true)
                : null;
        if (this.dockView != null) {
            this.views.add(this.dockView);
        }
    }

    /** Wraps {@code target} in its current parent container and returns the shared portal. */
    static SharedComponentPortal attach(
            final JComponent target, final String cardKey, final Runnable reselectSource, final Runnable onDisposed) {
        return attach(target, cardKey, reselectSource, onDisposed, false, null);
    }

    /** Wraps {@code target} with an explicit scroll-position synchronization setting. */
    static SharedComponentPortal attach(
            final JComponent target,
            final String cardKey,
            final Runnable reselectSource,
            final Runnable onDisposed,
            final boolean scrollSyncPosition) {
        return attach(target, cardKey, reselectSource, onDisposed, scrollSyncPosition, null);
    }

    /** Wraps {@code target} with explicit scroll synchronization and view-state isolation. */
    static SharedComponentPortal attach(
            final JComponent target,
            final String cardKey,
            final Runnable reselectSource,
            final Runnable onDisposed,
            final boolean scrollSyncPosition,
            final SharedViewStateAdapter viewStateAdapter) {
        return attach(target, cardKey, reselectSource, onDisposed, scrollSyncPosition, true, viewStateAdapter);
    }

    /** Wraps {@code target} with explicit scroll, selection, and view-state isolation controls. */
    static SharedComponentPortal attach(
            final JComponent target,
            final String cardKey,
            final Runnable reselectSource,
            final Runnable onDisposed,
            final boolean scrollSyncPosition,
            final boolean syncSelection,
            final SharedViewStateAdapter viewStateAdapter) {
        return attach(
                target, cardKey, reselectSource, onDisposed, scrollSyncPosition, syncSelection, true, viewStateAdapter);
    }

    /** Wraps {@code target} with explicit scroll, selection, expansion, and view-state isolation controls. */
    static SharedComponentPortal attach(
            final JComponent target,
            final String cardKey,
            final Runnable reselectSource,
            final Runnable onDisposed,
            final boolean scrollSyncPosition,
            final boolean syncSelection,
            final boolean syncExpandState,
            final SharedViewStateAdapter viewStateAdapter) {
        Objects.requireNonNull(target, "target");
        requireEdt();
        final Container parent = target.getParent();
        final Object constraints = parent != null && parent.getLayout() instanceof BorderLayout layout
                ? layout.getConstraints(target)
                : null;
        final int index = indexOfChild(parent, target);
        final boolean visible = target.isVisible();
        final SharedComponentPortal portal = new SharedComponentPortal(
                target, parent, constraints, index, visible, cardKey, reselectSource, onDisposed, viewStateAdapter);
        portal.scrollSyncPosition = scrollSyncPosition;
        portal.syncSelection = syncSelection;
        portal.syncExpandState = syncExpandState;
        portal.installDockWrapper();
        return portal;
    }

    JComponent target() {
        return target;
    }

    SharedComponentView dockView() {
        return dockView;
    }

    SharedComponentView activeView() {
        stateLock.lock();
        try {
            return activeView;
        } finally {
            stateLock.unlock();
        }
    }

    boolean isClosed() {
        stateLock.lock();
        try {
            return closed;
        } finally {
            stateLock.unlock();
        }
    }

    boolean isScrollSyncPosition() {
        return scrollSyncPosition;
    }

    void setScrollSyncPosition(final boolean enabled) {
        scrollSyncPosition = enabled;
    }

    boolean isSyncSelection() {
        return syncSelection;
    }

    void setSyncSelection(final boolean enabled) {
        syncSelection = enabled;
    }

    boolean isSyncExpandState() {
        return syncExpandState;
    }

    void setSyncExpandState(final boolean enabled) {
        syncExpandState = enabled;
    }

    /** Opens a secondary view bound to the same underlying component and activates it. */
    SharedComponentView openSecondaryView() {
        return openSecondaryView(null);
    }

    /** Opens a secondary view with an optional callback invoked on external reclaim. */
    SharedComponentView openSecondaryView(final Runnable onExternalReclaim) {
        return openSecondaryView(scrollSyncPosition, syncSelection, syncExpandState, onExternalReclaim);
    }

    /** Opens a secondary view with an explicit scroll-position sync setting. */
    SharedComponentView openSecondaryView(final boolean syncScrollPosition, final Runnable onExternalReclaim) {
        return openSecondaryView(syncScrollPosition, syncSelection, syncExpandState, onExternalReclaim);
    }

    /** Opens a secondary view with explicit scroll and selection synchronization settings. */
    SharedComponentView openSecondaryView(
            final boolean syncScrollPosition, final boolean syncSelectionState, final Runnable onExternalReclaim) {
        return openSecondaryView(syncScrollPosition, syncSelectionState, syncExpandState, onExternalReclaim);
    }

    /** Opens a secondary view with explicit scroll, selection, and expansion synchronization settings. */
    SharedComponentView openSecondaryView(
            final boolean syncScrollPosition,
            final boolean syncSelectionState,
            final boolean syncExpand,
            final Runnable onExternalReclaim) {
        requireEdt();
        scrollSyncPosition = syncScrollPosition;
        syncSelection = syncSelectionState;
        syncExpandState = syncExpand;
        final SharedComponentView view;
        stateLock.lock();
        try {
            if (closed) {
                throw new IllegalStateException("SharedComponentPortal is closed");
            }
            view = new SharedComponentView(this, SECONDARY_VIEW_NAME_PREFIX + views.size(), false);
            view.savedScrollState = captureScrollState(target);
            view.savedSelectionState = SharedComponentSelectionState.capture(target);
            view.savedExtraSelectionState = captureExtraSelectionState();
            view.savedExpansionState = SharedComponentExpansionState.capture(target, folderVisualCache);
            view.viewState = captureViewState();
            installViewChrome(view);
            views.add(view);
            if (onExternalReclaim != null) {
                externalReclaimCallbacks.add(onExternalReclaim);
            }
        } finally {
            stateLock.unlock();
        }
        activate(view);
        return view;
    }

    /** Detaches a secondary view and restores the original hierarchy when no secondary views remain. */
    void closeSecondaryView(final SharedComponentView view) {
        Objects.requireNonNull(view, "view");
        EdtDispatch.post("shared portal close secondary view", () -> closeSecondaryViewOnEdt(view));
    }

    private void closeSecondaryViewOnEdt(final SharedComponentView view) {
        final boolean shouldRestore;
        final SharedComponentView fallback;
        stateLock.lock();
        try {
            if (closed || !views.remove(view)) {
                return;
            }
            final boolean hasSecondary = hasSecondaryViewsLocked();
            shouldRestore = !hasSecondary;
            fallback = !shouldRestore && activeView == view ? pickFallbackViewLocked(view) : null;
        } finally {
            stateLock.unlock();
        }
        if (shouldRestore) {
            restoreAndClose();
            return;
        }
        if (fallback != null) {
            activate(fallback);
        }
    }

    /** Restores {@code target} into its original parent container and closes all portal views. */
    void restoreAndClose() {
        EdtDispatch.post("shared portal restore and close", this::restoreAndCloseOnEdt);
    }

    private void restoreAndCloseOnEdt() {
        final SharedComponentView previousActive;
        final boolean dockVisible;
        final boolean syncScroll;
        final boolean syncSel;
        final boolean syncExpand;
        stateLock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            reparenting = true;
            previousActive = activeView;
            activeView = null;
            views.clear();
            externalReclaimCallbacks.clear();
            dockVisible = dockView != null && dockView.isVisible();
            syncScroll = scrollSyncPosition;
            syncSel = syncSelection;
            syncExpand = syncExpandState;
        } finally {
            stateLock.unlock();
        }
        try {
            target.removeHierarchyListener(externalReclaimListener);
            final ScrollState liveScroll = captureScrollState(target);
            final SharedComponentSelectionState liveSelection = SharedComponentSelectionState.capture(target);
            final Object liveExtraSelection = captureExtraSelectionState();
            final SharedComponentExpansionState liveExpansion =
                    SharedComponentExpansionState.capture(target, folderVisualCache);
            if (previousActive != null && target.getParent() == previousActive) {
                previousActive.remove(target);
                previousActive.revalidate();
                previousActive.repaint();
            }
            if (originalParent != null && dockView != null) {
                final boolean restoreVisible =
                        dockVisible || (dockView.getParent() != originalParent && originalVisible);
                restoreTargetToOriginalParent(restoreVisible);
                if (dockView.viewState != null) {
                    applyViewState(dockView.viewState);
                }
                validateSubtree(target);
                if (!syncExpand) {
                    final SharedComponentExpansionState desiredExpansion =
                            dockView.savedExpansionState != null ? dockView.savedExpansionState : liveExpansion;
                    if (SharedComponentExpansionState.apply(
                            target, desiredExpansion, folderVisualCache, isFilterActive(dockView.viewState))) {
                        validateSubtree(target);
                    }
                }
                if (!syncSel) {
                    final SharedComponentSelectionState desiredSelection =
                            dockView.savedSelectionState != null ? dockView.savedSelectionState : liveSelection;
                    SharedComponentSelectionState.apply(target, desiredSelection, false);
                    final Object desiredExtraSelection = dockView.savedExtraSelectionState != null
                            ? dockView.savedExtraSelectionState
                            : liveExtraSelection;
                    applyExtraSelectionState(desiredExtraSelection);
                }
                final ScrollState desiredScroll =
                        !syncScroll && dockView.savedScrollState != null ? dockView.savedScrollState : liveScroll;
                applyScrollState(target, desiredScroll);
            }
        } finally {
            closeViewStateAdapter();
            stateLock.lock();
            try {
                reparenting = false;
            } finally {
                stateLock.unlock();
            }
            if (onDisposed != null) {
                onDisposed.run();
            }
        }
    }

    /** Transfers live Swing ownership of {@code target} to {@code view} on the EDT. */
    void activate(final SharedComponentView view) {
        Objects.requireNonNull(view, "view");
        requireEdt();
        final SharedComponentView previous;
        final List<SharedComponentView> peers;
        final boolean syncScroll;
        final boolean syncSel;
        final boolean syncExpand;
        final ScrollState liveScroll;
        final SharedComponentSelectionState liveSelection;
        final Object liveExtraSelection;
        final SharedComponentExpansionState liveExpansion;
        final Object liveViewState;
        stateLock.lock();
        try {
            if (closed || !views.contains(view)) {
                return;
            }
            if (activeView == view && target.getParent() == view) {
                return;
            }
            previous = activeView;
            activeView = view;
            reparenting = true;
            peers = List.copyOf(views);
            syncScroll = scrollSyncPosition;
            syncSel = syncSelection;
            syncExpand = syncExpandState;
            liveScroll = captureScrollState(target);
            liveSelection = SharedComponentSelectionState.capture(target);
            liveExtraSelection = captureExtraSelectionState();
            liveExpansion = SharedComponentExpansionState.capture(target, folderVisualCache);
            liveViewState = captureViewState();
            if (previous != null) {
                previous.savedScrollState = liveScroll;
                previous.savedSelectionState = liveSelection;
                previous.savedExtraSelectionState = liveExtraSelection;
                previous.savedExpansionState = liveExpansion;
                previous.viewState = liveViewState;
            }
        } finally {
            stateLock.unlock();
        }
        try {
            if (previous != null && !supportsTransientMirror()) {
                captureOffscreenSnapshot(previous);
            }
            if (previous != null && target.getParent() == previous) {
                previous.remove(target);
            }
            if (target.getParent() != view) {
                view.add(target, BorderLayout.CENTER);
            }
            target.setVisible(true);
            final Object desiredViewState = view.viewState != null ? view.viewState : liveViewState;
            final boolean viewStateDiffers = !Objects.equals(desiredViewState, liveViewState);
            applyViewState(desiredViewState);
            view.revalidate();
            view.validate();
            validateSubtree(target);
            boolean expansionChanged = false;
            if (!syncExpand) {
                final SharedComponentExpansionState desiredExpansion =
                        view.savedExpansionState != null ? view.savedExpansionState : liveExpansion;
                expansionChanged = SharedComponentExpansionState.apply(
                        target, desiredExpansion, folderVisualCache, isFilterActive(desiredViewState));
                if (expansionChanged) {
                    validateSubtree(target);
                }
            }
            if (!syncSel) {
                final SharedComponentSelectionState desiredSelection =
                        view.savedSelectionState != null ? view.savedSelectionState : liveSelection;
                SharedComponentSelectionState.apply(target, desiredSelection, false);
                final Object desiredExtraSelection =
                        view.savedExtraSelectionState != null ? view.savedExtraSelectionState : liveExtraSelection;
                applyExtraSelectionState(desiredExtraSelection);
            } else if ((viewStateAdapter != null && viewStateDiffers) || expansionChanged) {
                SharedComponentSelectionState.projectTreeSelectionToTables(target, liveSelection);
            }
            final ScrollState desiredScroll;
            if (syncScroll) {
                desiredScroll = liveScroll;
            } else {
                desiredScroll = view.savedScrollState != null ? view.savedScrollState : liveScroll;
            }
            applyScrollState(target, desiredScroll);
            view.viewState = captureViewState();
            view.savedScrollState = captureScrollState(target);
            view.savedSelectionState = SharedComponentSelectionState.capture(target);
            view.savedExtraSelectionState = captureExtraSelectionState();
            view.savedExpansionState = SharedComponentExpansionState.capture(target, folderVisualCache);
            view.revalidate();
            view.repaint();
            for (final SharedComponentView peer : peers) {
                if (peer != view) {
                    peer.revalidate();
                    peer.repaint();
                }
            }
        } finally {
            stateLock.lock();
            try {
                reparenting = false;
            } finally {
                stateLock.unlock();
            }
        }
    }

    private void activateIfShowing(final SharedComponentView view) {
        if (!view.isShowing()) {
            return;
        }
        stateLock.lock();
        final boolean shouldActivate;
        try {
            shouldActivate = !closed && views.contains(view) && (activeView == null || !activeView.isShowing());
        } finally {
            stateLock.unlock();
        }
        if (shouldActivate) {
            activate(view);
        }
    }

    private void onViewShowingChanged(final SharedComponentView view) {
        if (view.isShowing()) {
            activateIfShowing(view);
            return;
        }
        final SharedComponentView replacement;
        stateLock.lock();
        try {
            if (closed || activeView != view) {
                return;
            }
            replacement = pickShowingViewLocked(view);
        } finally {
            stateLock.unlock();
        }
        if (replacement != null) {
            activate(replacement);
        }
    }

    private void installDockWrapper() {
        stateLock.lock();
        try {
            reparenting = true;
        } finally {
            stateLock.unlock();
        }
        try {
            if (originalParent != null && dockView != null) {
                replaceTargetWithDockView();
                dockView.add(target, BorderLayout.CENTER);
                target.setVisible(true);
                dockView.savedScrollState = captureScrollState(target);
                dockView.savedSelectionState = SharedComponentSelectionState.capture(target);
                dockView.savedExtraSelectionState = captureExtraSelectionState();
                dockView.savedExpansionState = SharedComponentExpansionState.capture(target, folderVisualCache);
                dockView.viewState = captureViewState();
                installViewChrome(dockView);
                stateLock.lock();
                try {
                    activeView = dockView;
                } finally {
                    stateLock.unlock();
                }
                originalParent.revalidate();
                originalParent.repaint();
            }
            target.addHierarchyListener(externalReclaimListener);
        } finally {
            stateLock.lock();
            try {
                reparenting = false;
            } finally {
                stateLock.unlock();
            }
        }
    }

    private void replaceTargetWithDockView() {
        if (originalParent.getLayout() instanceof CardLayout cardLayout) {
            final String resolvedKey = resolveCardKey();
            originalParent.remove(target);
            originalParent.add(dockView, resolvedKey);
            if (originalVisible) {
                cardLayout.show(originalParent, resolvedKey);
            } else {
                dockView.setVisible(false);
            }
            return;
        }
        originalParent.remove(target);
        if (originalParent.getLayout() instanceof BorderLayout) {
            originalParent.add(dockView, originalConstraints != null ? originalConstraints : BorderLayout.CENTER);
        } else if (originalIndex >= 0 && originalIndex <= originalParent.getComponentCount()) {
            originalParent.add(dockView, originalIndex);
        } else {
            originalParent.add(dockView);
        }
        dockView.setVisible(originalVisible);
    }

    private void restoreTargetToOriginalParent(final boolean restoreVisible) {
        if (originalParent.getLayout() instanceof CardLayout cardLayout) {
            final String resolvedKey = resolveCardKey();
            if (dockView.getParent() == originalParent) {
                originalParent.remove(dockView);
            }
            if (target.getParent() != originalParent) {
                originalParent.add(target, resolvedKey);
            }
            if (restoreVisible) {
                cardLayout.show(originalParent, resolvedKey);
                invokeReselectBestEffort();
            } else {
                target.setVisible(false);
            }
        } else {
            final int dockIndex = indexOfChild(originalParent, dockView);
            if (dockView.getParent() == originalParent) {
                originalParent.remove(dockView);
            }
            if (target.getParent() != originalParent) {
                if (originalParent.getLayout() instanceof BorderLayout) {
                    originalParent.add(target, originalConstraints != null ? originalConstraints : BorderLayout.CENTER);
                } else if (dockIndex >= 0 && dockIndex <= originalParent.getComponentCount()) {
                    originalParent.add(target, dockIndex);
                } else if (originalIndex >= 0 && originalIndex <= originalParent.getComponentCount()) {
                    originalParent.add(target, originalIndex);
                } else {
                    originalParent.add(target);
                }
            }
            target.setVisible(restoreVisible);
        }
        originalParent.revalidate();
        originalParent.repaint();
    }

    private void invokeReselectBestEffort() {
        if (reselectSource == null) {
            return;
        }
        try {
            reselectSource.run();
        } catch (RuntimeException ignored) {
            // Host dock may already have switched tabs before restoration completed.
        }
    }

    private String resolveCardKey() {
        if (cardKey != null && !cardKey.isBlank()) {
            return cardKey;
        }
        return FALLBACK_CARD_KEY_PREFIX + System.identityHashCode(target);
    }

    private void onTargetHierarchyChanged(final HierarchyEvent event) {
        if ((event.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) == 0) {
            return;
        }
        final Container newParent = target.getParent();
        final boolean externallyReclaimed;
        final List<Runnable> callbacks;
        stateLock.lock();
        try {
            if (closed || reparenting) {
                return;
            }
            externallyReclaimed = !isOwnedViewLocked(newParent);
            if (externallyReclaimed) {
                closed = true;
                activeView = null;
                views.clear();
                callbacks = List.copyOf(externalReclaimCallbacks);
                externalReclaimCallbacks.clear();
            } else {
                callbacks = List.of();
            }
        } finally {
            stateLock.unlock();
        }
        if (!externallyReclaimed) {
            return;
        }
        target.removeHierarchyListener(externalReclaimListener);
        Throwable fatalFailure =
                runReclaimActionMergingFatal("closeViewStateAdapter", this::closeViewStateAdapter, null);
        if (originalParent != null && dockView != null && dockView.getParent() == originalParent) {
            originalParent.remove(dockView);
            originalParent.revalidate();
            originalParent.repaint();
        }
        for (final Runnable callback : callbacks) {
            fatalFailure = runReclaimActionMergingFatal("externalReclaimCallback", callback, fatalFailure);
        }
        if (onDisposed != null) {
            fatalFailure = runReclaimActionMergingFatal("onDisposed", onDisposed, fatalFailure);
        }
        if (fatalFailure != null) {
            throw FatalErrors.propagate(fatalFailure);
        }
    }

    private static Throwable runReclaimActionMergingFatal(
            final String actionName, final Runnable action, final Throwable accumulatedFatal) {
        try {
            action.run();
            return accumulatedFatal;
        } catch (final Throwable failure) {
            // @containment-exempt: defer fatal error via FatalErrors.mergeForCleanup until all reclaim callbacks and
            // onDisposed run
            if (FatalErrors.isFatal(failure)) {
                return FatalErrors.mergeForCleanup(accumulatedFatal, failure);
            }
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            LOG.log(System.Logger.Level.WARNING, "SharedComponentPortal " + actionName + " failed", failure);
            return accumulatedFatal;
        }
    }

    private boolean isOwnedViewLocked(final Container parent) {
        for (final SharedComponentView view : views) {
            if (view == parent) {
                return true;
            }
        }
        return false;
    }

    private boolean hasSecondaryViewsLocked() {
        for (final SharedComponentView view : views) {
            if (!view.isDockView()) {
                return true;
            }
        }
        return false;
    }

    private SharedComponentView pickFallbackViewLocked(final SharedComponentView excluded) {
        final SharedComponentView showing = pickShowingViewLocked(excluded);
        if (showing != null) {
            return showing;
        }
        if (dockView != null && dockView != excluded && views.contains(dockView)) {
            return dockView;
        }
        for (final SharedComponentView view : views) {
            if (view != excluded) {
                return view;
            }
        }
        return null;
    }

    private SharedComponentView pickShowingViewLocked(final SharedComponentView excluded) {
        for (final SharedComponentView view : views) {
            if (view != excluded && view.isShowing()) {
                return view;
            }
        }
        return null;
    }

    private boolean hasShowingMirror(final SharedComponentView source) {
        if (!stateLock.tryLock()) {
            return false;
        }
        try {
            if (closed || activeView != source) {
                return false;
            }
            for (final SharedComponentView view : views) {
                if (view != source && view.isShowing()) {
                    return true;
                }
            }
            return false;
        } finally {
            stateLock.unlock();
        }
    }

    private void scheduleMirrorRepaint(final SharedComponentView source) {
        if (!hasShowingMirror(source)) {
            return;
        }
        if (!mirrorRepaintQueued.compareAndSet(false, true)) {
            return;
        }
        EdtDispatch.postDeferred("shared-component-portal", () -> {
            mirrorRepaintQueued.set(false);
            final List<SharedComponentView> mirrors;
            stateLock.lock();
            try {
                if (closed || activeView == null) {
                    return;
                }
                mirrors = new ArrayList<>(views.size());
                for (final SharedComponentView view : views) {
                    if (view != activeView && view.isShowing()) {
                        mirrors.add(view);
                    }
                }
            } finally {
                stateLock.unlock();
            }
            for (final SharedComponentView mirror : mirrors) {
                mirror.repaint();
            }
        });
    }

    private void paintMirror(final SharedComponentView passiveView, final Graphics graphics) {
        if (!stateLock.tryLock()) {
            return;
        }
        final boolean shouldActivateHiddenOwner;
        final boolean syncScroll;
        final boolean syncSel;
        final boolean syncExpand;
        final SharedComponentView ownerView;
        try {
            if (closed || paintingMirror || activeView == passiveView) {
                return;
            }
            paintingMirror = true;
            shouldActivateHiddenOwner = passiveView.isShowing() && (activeView == null || !activeView.isShowing());
            syncScroll = scrollSyncPosition;
            syncSel = syncSelection;
            syncExpand = syncExpandState;
            ownerView = activeView;
        } finally {
            stateLock.unlock();
        }
        try {
            final int width = passiveView.getWidth();
            final int top = passiveView.chrome != null ? Math.max(0, passiveView.chrome.getHeight()) : 0;
            final int height = passiveView.getHeight() - top;
            if (width <= 0 || height <= 0) {
                return;
            }
            final Object liveViewState = captureViewState();
            final Object passiveViewState = passiveView.viewState != null ? passiveView.viewState : liveViewState;
            final boolean viewStateDiffers = !Objects.equals(passiveViewState, liveViewState);
            if (viewStateDiffers && !supportsTransientMirror() && passiveView.cachedSnapshot != null) {
                paintCachedSnapshot(passiveView, graphics, width, height, top);
                return;
            }
            final RepaintManager repaintManager = RepaintManager.currentManager(target);
            final DirtyState dirtyState = DirtyState.capture(target, ownerView, repaintManager);
            final Rectangle savedBounds = target.getBounds();
            final ScrollState liveScroll = captureScrollState(target);
            final SharedComponentSelectionState liveSelection = SharedComponentSelectionState.capture(target);
            final Object liveExtraSelection = captureExtraSelectionState();
            final SharedComponentExpansionState liveExpansion =
                    SharedComponentExpansionState.capture(target, folderVisualCache);
            final ScrollState passiveScroll =
                    !syncScroll && passiveView.savedScrollState != null ? passiveView.savedScrollState : null;
            final SharedComponentSelectionState passiveSelection =
                    !syncSel && passiveView.savedSelectionState != null ? passiveView.savedSelectionState : null;
            final Object passiveExtraSelection = !syncSel ? passiveView.savedExtraSelectionState : null;
            final SharedComponentExpansionState passiveExpansion =
                    !syncExpand && passiveView.savedExpansionState != null ? passiveView.savedExpansionState : null;
            final Object transientToken = captureTransientState();
            final boolean[] expansionSwapped = {false};
            final boolean cursorFrozen = ownerView != null && ownerView.freezeCursorIfPointerInside();
            if (ownerView != null) {
                ownerView.suppressInvalidation = true;
            }
            try {
                if (viewStateDiffers && supportsTransientMirror()) {
                    SharedComponentSelectionState.runWithSuppressedListeners(
                            target, () -> applyTransientViewState(passiveViewState));
                }
                if (passiveExpansion != null) {
                    expansionSwapped[0] = SharedComponentExpansionState.apply(
                            target, passiveExpansion, folderVisualCache, isFilterActive(passiveViewState));
                }
                resizeAndValidateTarget(width, height);
                if (!syncSel) {
                    SharedComponentSelectionState.apply(target, passiveSelection, viewStateDiffers);
                    applyExtraSelectionState(passiveExtraSelection);
                } else if (viewStateDiffers || expansionSwapped[0]) {
                    SharedComponentSelectionState.projectTreeSelectionToTables(target, liveSelection);
                }
                applyScrollState(target, passiveScroll != null ? passiveScroll : liveScroll);
                if (!supportsTransientMirror()) {
                    paintTargetIntoSnapshotAndBlit(passiveView, graphics, repaintManager, width, height, top);
                } else {
                    paintTargetToPassive(passiveView, graphics, repaintManager, width, height, top);
                }
            } finally {
                SharedComponentSelectionState.runWithSuppressedListeners(target, () -> {
                    if (viewStateDiffers && supportsTransientMirror()) {
                        applyTransientViewState(liveViewState);
                    }
                    restoreTransientState(transientToken);
                    if (expansionSwapped[0] || (!syncExpand && viewStateDiffers)) {
                        SharedComponentExpansionState.apply(target, liveExpansion, folderVisualCache, false);
                    }
                });
                target.setBounds(savedBounds);
                validateSubtree(target);
                if (!syncSel || viewStateDiffers || expansionSwapped[0]) {
                    SharedComponentSelectionState.apply(target, liveSelection, false);
                }
                if (!syncSel) {
                    applyExtraSelectionState(liveExtraSelection);
                }
                applyScrollState(target, liveScroll);
                if (ownerView != null) {
                    ownerView.suppressInvalidation = false;
                }
                if (cursorFrozen) {
                    ownerView.unfreezeCursor();
                }
            }
            dirtyState.restore(repaintManager);
        } finally {
            stateLock.lock();
            try {
                paintingMirror = false;
            } finally {
                stateLock.unlock();
            }
        }
        if (shouldActivateHiddenOwner) {
            EdtDispatch.postDeferred("shared-component-portal", () -> activateIfShowing(passiveView));
        }
    }

    private boolean supportsTransientMirror() {
        return viewStateAdapter == null || viewStateAdapter.supportsTransientMirror();
    }

    private boolean isFilterActive(final Object state) {
        return viewStateAdapter != null && state != null && viewStateAdapter.isFilterActive(state);
    }

    private void captureOffscreenSnapshot(final SharedComponentView view) {
        final int width = target.getWidth();
        final int height = target.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        final SnapshotSurface surface = allocateSnapshotSurface(view, width, height);
        final Graphics2D g2 = surface.image().createGraphics();
        final RepaintManager repaintManager = RepaintManager.currentManager(target);
        final boolean wasDoubleBuffered = repaintManager.isDoubleBufferingEnabled();
        try {
            g2.scale(surface.scaleX(), surface.scaleY());
            final Color fill = target.getBackground() != null ? target.getBackground() : view.getBackground();
            if (fill != null) {
                g2.setColor(fill);
                g2.fillRect(0, 0, width, height);
            }
            repaintManager.setDoubleBufferingEnabled(false);
            validateSubtree(target);
            target.paint(g2);
        } finally {
            repaintManager.setDoubleBufferingEnabled(wasDoubleBuffered);
            g2.dispose();
        }
        storeSnapshot(view, surface.image(), width, height);
    }

    private void paintTargetIntoSnapshotAndBlit(
            final SharedComponentView passiveView,
            final Graphics graphics,
            final RepaintManager repaintManager,
            final int width,
            final int height,
            final int top) {
        final SnapshotSurface surface = allocateSnapshotSurface(passiveView, width, height);
        final Graphics2D bufferGraphics = surface.image().createGraphics();
        try {
            bufferGraphics.scale(surface.scaleX(), surface.scaleY());
            paintTargetToPassive(passiveView, bufferGraphics, repaintManager, width, height, 0);
        } finally {
            bufferGraphics.dispose();
        }
        storeSnapshot(passiveView, surface.image(), width, height);
        paintCachedSnapshot(passiveView, graphics, width, height, top);
    }

    private static SnapshotSurface allocateSnapshotSurface(
            final SharedComponentView view, final int width, final int height) {
        final GraphicsConfiguration configuration = view.getGraphicsConfiguration();
        final AffineTransform transform = configuration != null ? configuration.getDefaultTransform() : null;
        final double scaleX =
                transform != null ? Math.max(MIN_SNAPSHOT_SCALE, transform.getScaleX()) : MIN_SNAPSHOT_SCALE;
        final double scaleY =
                transform != null ? Math.max(MIN_SNAPSHOT_SCALE, transform.getScaleY()) : MIN_SNAPSHOT_SCALE;
        final int pixelWidth = Math.max(1, (int) Math.round(width * scaleX));
        final int pixelHeight = Math.max(1, (int) Math.round(height * scaleY));
        return new SnapshotSurface(
                new BufferedImage(pixelWidth, pixelHeight, BufferedImage.TYPE_INT_ARGB), scaleX, scaleY);
    }

    private static void storeSnapshot(
            final SharedComponentView view, final BufferedImage image, final int width, final int height) {
        view.cachedSnapshot = image;
        view.cachedSnapshotLogicalWidth = width;
        view.cachedSnapshotLogicalHeight = height;
    }

    private record SnapshotSurface(BufferedImage image, double scaleX, double scaleY) {}

    private void paintCachedSnapshot(
            final SharedComponentView passiveView,
            final Graphics graphics,
            final int width,
            final int height,
            final int top) {
        final Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            final Color fill = target.getBackground() != null ? target.getBackground() : passiveView.getBackground();
            if (fill != null) {
                g2.setColor(fill);
                g2.fillRect(0, top, width, height);
            }
            g2.clipRect(0, top, width, height);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            final int drawWidth =
                    passiveView.cachedSnapshotLogicalWidth > 0 ? passiveView.cachedSnapshotLogicalWidth : width;
            final int drawHeight =
                    passiveView.cachedSnapshotLogicalHeight > 0 ? passiveView.cachedSnapshotLogicalHeight : height;
            g2.drawImage(passiveView.cachedSnapshot, 0, top, drawWidth, drawHeight, null);
        } finally {
            g2.dispose();
        }
    }

    private Object captureViewState() {
        return viewStateAdapter == null ? null : viewStateAdapter.captureViewState(target);
    }

    private void applyViewState(final Object state) {
        if (viewStateAdapter != null && state != null) {
            viewStateAdapter.applyViewState(target, state);
        }
    }

    private void applyTransientViewState(final Object state) {
        if (viewStateAdapter != null && state != null) {
            viewStateAdapter.applyTransientViewState(target, state);
        }
    }

    private Object captureTransientState() {
        return viewStateAdapter == null ? null : viewStateAdapter.captureTransientState(target);
    }

    private void restoreTransientState(final Object token) {
        if (viewStateAdapter != null && token != null) {
            viewStateAdapter.restoreTransientState(target, token);
        }
    }

    private Object captureExtraSelectionState() {
        return viewStateAdapter == null ? null : viewStateAdapter.captureSelectionState(target);
    }

    private void applyExtraSelectionState(final Object selectionState) {
        if (viewStateAdapter != null && selectionState != null) {
            viewStateAdapter.applySelectionState(target, selectionState);
        }
    }

    private void closeViewStateAdapter() {
        if (viewStateAdapter != null) {
            viewStateAdapter.closeViewStateAdapter(target);
        }
    }

    private void installViewChrome(final SharedComponentView view) {
        if (viewStateAdapter == null || view.chrome != null) {
            return;
        }
        final Object state = view.viewState != null ? view.viewState : captureViewState();
        final JComponent chrome =
                viewStateAdapter.createViewChrome(target, state, updated -> onViewChromeStateChanged(view, updated));
        if (chrome == null) {
            return;
        }
        view.chrome = chrome;
        view.add(chrome, BorderLayout.NORTH);
        installActivationListeners(view, chrome);
    }

    private void installActivationListeners(final SharedComponentView view, final Component component) {
        component.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                if (activeView() != view) {
                    activate(view);
                }
            }
        });
        component.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(final FocusEvent event) {
                if (activeView() != view) {
                    activate(view);
                }
            }
        });
        if (component instanceof Container container) {
            for (int index = 0; index < container.getComponentCount(); index++) {
                installActivationListeners(view, container.getComponent(index));
            }
        }
    }

    private void onViewChromeStateChanged(final SharedComponentView view, final Object updatedState) {
        if (updatedState == null) {
            return;
        }
        final boolean active;
        final List<SharedComponentView> peers;
        stateLock.lock();
        try {
            if (closed || !views.contains(view)) {
                return;
            }
            view.viewState = updatedState;
            active = activeView == view;
            peers = active ? List.copyOf(views) : List.of();
        } finally {
            stateLock.unlock();
        }
        if (active) {
            applyViewState(updatedState);
            target.revalidate();
            view.validate();
            validateSubtree(target);
            view.repaint();
            for (final SharedComponentView peer : peers) {
                if (peer != view) {
                    peer.repaint();
                }
            }
        } else {
            view.repaint();
        }
    }

    private void resizeAndValidateTarget(final int width, final int height) {
        if (target.getWidth() != width || target.getHeight() != height) {
            target.setBounds(0, 0, width, height);
        }
        validateSubtree(target);
    }

    /** Validates nested validate-root containers (such as {@link JScrollPane}) synchronously before mirror paints. */
    private static void validateSubtree(final Component component) {
        if (!(component instanceof Container container)) {
            return;
        }
        if (!container.isValid()) {
            container.validate();
        }
        for (int index = 0; index < container.getComponentCount(); index++) {
            validateSubtree(container.getComponent(index));
        }
    }

    private void paintTargetToPassive(
            final SharedComponentView passiveView,
            final Graphics graphics,
            final RepaintManager repaintManager,
            final int width,
            final int height,
            final int top) {
        final Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            final Color fill = target.getBackground() != null ? target.getBackground() : passiveView.getBackground();
            if (fill != null) {
                g2.setColor(fill);
                g2.fillRect(0, 0, width, height);
            }
            g2.translate(0, top);
            g2.clipRect(0, 0, width, height);
            final boolean wasDoubleBuffered = repaintManager.isDoubleBufferingEnabled();
            repaintManager.setDoubleBufferingEnabled(false);
            try {
                target.paint(g2);
            } finally {
                repaintManager.setDoubleBufferingEnabled(wasDoubleBuffered);
            }
        } finally {
            g2.dispose();
        }
    }

    private enum ScrollKind {
        VIEWPORT,
        SCROLL_BAR
    }

    private record ScrollEntry(ScrollKind kind, int x, int y, int value) {}

    private static final class ScrollState {
        final List<ScrollEntry> entries;

        ScrollState(final List<ScrollEntry> entries) {
            this.entries = entries;
        }
    }

    private static ScrollState captureScrollState(final Component root) {
        final List<Component> components = new ArrayList<>();
        collectScrollComponents(root, components);
        final List<ScrollEntry> entries = new ArrayList<>(components.size());
        for (final Component component : components) {
            if (component instanceof JViewport viewport) {
                final Point position = viewport.getViewPosition();
                entries.add(new ScrollEntry(ScrollKind.VIEWPORT, position.x, position.y, 0));
            } else if (component instanceof JScrollBar scrollBar) {
                entries.add(new ScrollEntry(ScrollKind.SCROLL_BAR, 0, 0, scrollBar.getValue()));
            }
        }
        return new ScrollState(List.copyOf(entries));
    }

    private static void applyScrollState(final Component root, final ScrollState state) {
        if (state == null || state.entries.isEmpty()) {
            return;
        }
        final List<Component> components = new ArrayList<>();
        collectScrollComponents(root, components);
        final int count = Math.min(state.entries.size(), components.size());
        for (int index = 0; index < count; index++) {
            final ScrollEntry desired = state.entries.get(index);
            final Component component = components.get(index);
            if (desired.kind == ScrollKind.VIEWPORT && component instanceof JViewport viewport) {
                final Point next = new Point(desired.x, desired.y);
                if (!next.equals(viewport.getViewPosition())) {
                    viewport.setViewPosition(next);
                }
            } else if (desired.kind == ScrollKind.SCROLL_BAR && component instanceof JScrollBar scrollBar) {
                if (scrollBar.getValue() != desired.value) {
                    scrollBar.setValue(desired.value);
                }
            }
        }
    }

    private static void collectScrollComponents(final Component component, final List<Component> components) {
        if (component instanceof JScrollPane scrollPane) {
            final JViewport viewport = scrollPane.getViewport();
            if (viewport != null) {
                components.add(viewport);
                final Component view = viewport.getView();
                if (view != null) {
                    collectScrollComponents(view, components);
                }
            }
            return;
        }
        if (component instanceof JViewport viewport) {
            components.add(viewport);
        } else if (component instanceof JScrollBar scrollBar) {
            components.add(scrollBar);
        }
        if (component instanceof Container container) {
            for (int index = 0; index < container.getComponentCount(); index++) {
                collectScrollComponents(container.getComponent(index), components);
            }
        }
    }

    private static final class DirtyState {
        private final Map<JComponent, Rectangle> preExisting = new IdentityHashMap<>();
        private final List<JComponent> tracked = new ArrayList<>();

        static DirtyState capture(
                final Component root, final SharedComponentView ownerView, final RepaintManager repaintManager) {
            final DirtyState state = new DirtyState();
            state.collect(root, repaintManager);
            if (ownerView != null && !state.tracked.contains(ownerView)) {
                state.tracked.add(ownerView);
                state.record(ownerView, repaintManager);
            }
            return state;
        }

        private void collect(final Component component, final RepaintManager repaintManager) {
            if (component instanceof JComponent swing) {
                tracked.add(swing);
                record(swing, repaintManager);
            }
            if (component instanceof Container container) {
                for (int index = 0; index < container.getComponentCount(); index++) {
                    collect(container.getComponent(index), repaintManager);
                }
            }
        }

        private void record(final JComponent component, final RepaintManager repaintManager) {
            final Rectangle dirty = repaintManager.getDirtyRegion(component);
            if (dirty.width > 0 && dirty.height > 0) {
                preExisting.put(component, dirty);
            }
        }

        void restore(final RepaintManager repaintManager) {
            for (final JComponent component : tracked) {
                repaintManager.markCompletelyClean(component);
            }
            if (preExisting.isEmpty()) {
                return;
            }
            for (final Map.Entry<JComponent, Rectangle> entry : preExisting.entrySet()) {
                final Rectangle dirty = entry.getValue();
                repaintManager.addDirtyRegion(entry.getKey(), dirty.x, dirty.y, dirty.width, dirty.height);
            }
        }
    }

    private static int indexOfChild(final Container parent, final Component child) {
        if (parent == null) {
            return -1;
        }
        final Component[] children = parent.getComponents();
        for (int index = 0; index < children.length; index++) {
            if (children[index] == child) {
                return index;
            }
        }
        return -1;
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("SharedComponentPortal must be accessed on the EDT");
        }
    }

    /**
     * Swing container that either hosts the shared {@link JComponent} directly or mirrors it live.
     */
    static final class SharedComponentView extends JPanel {

        private final SharedComponentPortal portal;
        private final boolean dockView;
        private final CursorShield cursorShield = new CursorShield();
        private ScrollState savedScrollState;
        private SharedComponentSelectionState savedSelectionState;
        private Object savedExtraSelectionState;
        private SharedComponentExpansionState savedExpansionState;
        private Object viewState;
        private BufferedImage cachedSnapshot;
        private int cachedSnapshotLogicalWidth;
        private int cachedSnapshotLogicalHeight;
        private JComponent chrome;
        private boolean suppressInvalidation;
        private Component forwardedPressTarget;
        private Component forwardedClickTarget;
        private boolean forwardingEvent;

        private SharedComponentView(final SharedComponentPortal portal, final String name, final boolean dockView) {
            super(null);
            this.portal = portal;
            this.dockView = dockView;
            setName(name);
            setOpaque(true);
            setFocusable(true);
            putClientProperty(PORTAL_VIEW_CLIENT_PROPERTY, Boolean.TRUE);
            add(cursorShield);
            installInteractionBridge();
        }

        @Override
        protected void addImpl(final Component comp, final Object constraints, final int index) {
            super.addImpl(comp, constraints, index);
            if (comp != cursorShield && cursorShield.getParent() == this) {
                setComponentZOrder(cursorShield, 0);
            }
        }

        @Override
        public void doLayout() {
            final int width = getWidth();
            final int height = getHeight();
            cursorShield.setBounds(0, 0, width, height);
            int top = 0;
            if (chrome != null && chrome.getParent() == this) {
                final int chromeHeight = Math.min(height, Math.max(0, chrome.getPreferredSize().height));
                chrome.setBounds(0, 0, width, chromeHeight);
                top = chromeHeight;
            }
            final JComponent target = portal.target();
            if (target.getParent() == this) {
                target.setBounds(0, top, width, Math.max(0, height - top));
            }
        }

        private boolean freezeCursorIfPointerInside() {
            if (!isShowing() || GraphicsEnvironment.isHeadless()) {
                return false;
            }
            final PointerInfo pointerInfo;
            try {
                pointerInfo = MouseInfo.getPointerInfo();
            } catch (HeadlessException | SecurityException ignored) {
                return false;
            }
            if (pointerInfo == null) {
                return false;
            }
            final Point localPoint = new Point(pointerInfo.getLocation());
            SwingUtilities.convertPointFromScreen(localPoint, this);
            return freezeCursorAt(localPoint.x, localPoint.y);
        }

        /** Freezes cursor resolution at a view-local coordinate during transient mirror relayout. */
        boolean freezeCursorAt(final int localX, final int localY) {
            if (!contains(localX, localY)) {
                return false;
            }
            if (cursorShield.getWidth() != getWidth() || cursorShield.getHeight() != getHeight()) {
                cursorShield.setBounds(0, 0, getWidth(), getHeight());
            }
            final Component underPointer = SwingUtilities.getDeepestComponentAt(this, localX, localY);
            final Cursor frozen = underPointer != null ? underPointer.getCursor() : getCursor();
            if (!Objects.equals(cursorShield.getCursor(), frozen)) {
                cursorShield.setCursor(frozen);
            }
            cursorShield.setActive(true);
            return true;
        }

        void unfreezeCursor() {
            cursorShield.setActive(false);
        }

        boolean isDockView() {
            return dockView;
        }

        boolean isActiveOwner() {
            return portal.activeView() == this;
        }

        JComponent underlyingTarget() {
            return portal.target();
        }

        @Override
        public void invalidate() {
            if (suppressInvalidation) {
                return;
            }
            super.invalidate();
        }

        @Override
        public boolean isPaintingOrigin() {
            return portal.hasShowingMirror(this);
        }

        @Override
        public void paint(final Graphics graphics) {
            super.paint(graphics);
            if (portal.activeView() == this) {
                portal.scheduleMirrorRepaint(this);
            }
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            if (portal.activeView() != this) {
                portal.paintMirror(this, graphics);
            }
        }

        @Override
        public Dimension getPreferredSize() {
            if (isPreferredSizeSet()) {
                return super.getPreferredSize();
            }
            return preferredWithChrome(portal.target().getPreferredSize());
        }

        @Override
        public Dimension getMinimumSize() {
            if (isMinimumSizeSet()) {
                return super.getMinimumSize();
            }
            return preferredWithChrome(portal.target().getMinimumSize());
        }

        @Override
        public Dimension getMaximumSize() {
            if (isMaximumSizeSet()) {
                return super.getMaximumSize();
            }
            return preferredWithChrome(portal.target().getMaximumSize());
        }

        private Dimension preferredWithChrome(final Dimension base) {
            if (chrome == null) {
                return base;
            }
            final Dimension chromeSize = chrome.getPreferredSize();
            return new Dimension(Math.max(base.width, chromeSize.width), base.height + chromeSize.height);
        }

        private void installInteractionBridge() {
            final MouseAdapter mouseBridge = new MouseAdapter() {
                @Override
                public void mousePressed(final MouseEvent event) {
                    forwardedClickTarget = null;
                    if (!isActiveOwner()) {
                        portal.activate(SharedComponentView.this);
                        forwardedPressTarget = resolveDeepestTarget(event.getX(), event.getY());
                        forwardMouseEvent(forwardedPressTarget, event);
                    }
                }

                @Override
                public void mouseDragged(final MouseEvent event) {
                    if (forwardedPressTarget != null) {
                        forwardMouseEvent(forwardedPressTarget, event);
                    }
                }

                @Override
                public void mouseReleased(final MouseEvent event) {
                    if (forwardedPressTarget != null) {
                        final Component pressTarget = forwardedPressTarget;
                        forwardedPressTarget = null;
                        forwardedClickTarget = pressTarget;
                        forwardMouseEvent(pressTarget, event);
                    }
                }

                @Override
                public void mouseClicked(final MouseEvent event) {
                    if (forwardedClickTarget != null) {
                        final Component clickTarget = forwardedClickTarget;
                        forwardedClickTarget = null;
                        forwardMouseEvent(clickTarget, event);
                    }
                }

                @Override
                public void mouseWheelMoved(final MouseWheelEvent event) {
                    if (!isActiveOwner()) {
                        portal.activate(SharedComponentView.this);
                        final Component wheelTarget = resolveDeepestTarget(event.getX(), event.getY());
                        forwardMouseEvent(wheelTarget, event);
                    }
                }
            };
            addMouseListener(mouseBridge);
            addMouseMotionListener(mouseBridge);
            addMouseWheelListener(mouseBridge);
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(final FocusEvent event) {
                    if (!isActiveOwner()) {
                        portal.activate(SharedComponentView.this);
                    }
                }
            });
            addHierarchyListener(event -> {
                if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                    portal.onViewShowingChanged(SharedComponentView.this);
                }
            });
        }

        private Component resolveDeepestTarget(final int x, final int y) {
            final JComponent target = portal.target();
            final int top = chrome != null ? Math.max(0, chrome.getHeight()) : 0;
            final Component deep = SwingUtilities.getDeepestComponentAt(target, x, Math.max(0, y - top));
            return deep != null && deep != this ? deep : target;
        }

        private void forwardMouseEvent(final Component destination, final MouseEvent event) {
            if (destination == null || destination == this || forwardingEvent) {
                return;
            }
            forwardingEvent = true;
            try {
                final MouseEvent converted = SwingUtilities.convertMouseEvent(this, event, destination);
                destination.dispatchEvent(converted);
            } finally {
                forwardingEvent = false;
            }
        }
    }

    /**
     * Shields AWT cursor queries from transient relayout or visibility changes inside the active
     * view while painting a passive mirror.
     */
    private static final class CursorShield extends JComponent {
        private boolean active;

        CursorShield() {
            setOpaque(false);
            setFocusable(false);
        }

        void setActive(final boolean active) {
            this.active = active;
        }

        @Override
        public boolean contains(final int x, final int y) {
            return active && super.contains(x, y);
        }

        @Override
        public void paint(final Graphics graphics) {
            // Shield intercepts hit-testing only and must never paint over hosted content.
        }
    }
}
