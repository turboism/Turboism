package dev.turboism.ui.panel.host;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.LongSupplier;
import javax.swing.SwingUtilities;

/**
 * Manages native Cubism floating palette frames, dock-back transitions, and frame-disposal merge
 * suppression.
 */
public final class NativeFloatingPanelBridge {

    private static final long FLOAT_RESET_SUPPRESS_MILLIS = 1_500L;

    /** Lifecycle tracker hooks for native floating frames. */
    public interface FrameLifecycleHooks {
        void remember(Object frame, Object palette, Object siblingAnchor, Object originalBox);

        List<NativeHostHandles.FloatingEntry> beginClose(Object frame);

        void forget(Object palette);
    }

    private final VerifiedMemberResolver resolver;
    private final NativeWorkspaceDockOperations dockOps;
    private final FrameLifecycleHooks lifecycleHooks;
    private final Map<Object, NativeHostHandles.FloatingPanel> floatingPanels = new IdentityHashMap<>();
    // Cleared from invalidateHost() off the EDT, so unlike floatingPanels this map is
    // synchronized; every read/iteration must hold its monitor.
    private final Map<Object, Long> lastFloatMillis = Collections.synchronizedMap(new IdentityHashMap<>());

    public NativeFloatingPanelBridge(
            final VerifiedMemberResolver resolver,
            final NativeWorkspaceDockOperations dockOps,
            final FrameLifecycleHooks lifecycleHooks) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.dockOps = Objects.requireNonNull(dockOps, "dockOps");
        this.lifecycleHooks = Objects.requireNonNull(lifecycleHooks, "lifecycleHooks");
    }

    public boolean isFloating(final Object palette) {
        return floatingPanels.containsKey(palette);
    }

    public NativeHostHandles.FloatingPanel removeFloating(final Object palette) {
        final NativeHostHandles.FloatingPanel removed = floatingPanels.remove(palette);
        lastFloatMillis.remove(palette);
        return removed;
    }

    public void clearFloatTimestamps() {
        lastFloatMillis.clear();
    }

    public Long lastFloatMillisForTest(final Object palette) {
        return lastFloatMillis.get(palette);
    }

    public void noteFloatForTest(final Object palette, final long atMillis) {
        lastFloatMillis.put(palette, atMillis);
    }

    /** Detaches a docked native palette into a new floating Cubism palette frame. */
    public void floatPanel(final NativeHostHandles.NativePanel panel) {
        final Object sourceBox = resolver.invoke(
                UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR,
                dockOps.currentWorkspace(panel.dock()),
                panel.palette());
        if (sourceBox == null) {
            throw new IllegalStateException("Cubism panel is not docked");
        }
        final Object rawSourcePalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, sourceBox);
        if (!(rawSourcePalettes instanceof List<?> sourcePalettes)) {
            throw new IllegalStateException("Cubism source palette list is unavailable");
        }
        final Object siblingAnchor = sourcePalettes.stream()
                .filter(value -> value != panel.palette())
                .findFirst()
                .orElse(null);
        final Object workspace = dockOps.currentWorkspace(panel.dock());
        final Object paletteArray = dockOps.paletteArray(panel.palette());
        final Object ownerWindow = resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_MAIN_FRAME_WINDOW,
                panel.dock().paletteManager());
        final Object floatingBox = resolver.construct(
                UiEmbeddedPanelAliases.PALETTE_BOX_CREATE, panel.dock().paletteManager(), paletteArray);
        final Object frame = resolver.construct(
                UiEmbeddedPanelAliases.PALETTE_FRAME_CREATE, panel.dock().paletteManager(), ownerWindow);
        resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ADD_PALETTE_FRAME, workspace, frame);
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_REMOVE_TAB, sourceBox, panel.palette());
        resolver.invoke(
                UiEmbeddedPanelAliases.ROOT_SET_COMPONENT,
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_FRAME_ROOT, frame),
                floatingBox);
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_REMOVE_UPDATE,
                panel.dock().paletteManager(),
                workspace,
                sourceBox,
                paletteArray);
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_VERIFY_CLEANUP,
                panel.dock().paletteManager());
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_FIRE_STATE, panel.dock().paletteManager(), panel.palette());
        resolver.invoke(
                UiEmbeddedPanelAliases.WINDOW_SET_VISIBLE,
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_FRAME_WINDOW, frame),
                true);
        floatingPanels.put(
                panel.palette(),
                new NativeHostHandles.FloatingPanel(panel, siblingAnchor, sourceBox, frame, floatingBox));
        lastFloatMillis.put(panel.palette(), System.currentTimeMillis());
        lifecycleHooks.remember(frame, panel.palette(), siblingAnchor, sourceBox);
    }

    /** Docks a floating palette back into its preferred workspace box. */
    public void dockFloatingPanel(final NativeHostHandles.FloatingPanel floating) {
        if (floating == null) {
            return;
        }
        // Consume the lifecycle entries before the frame is disposed: the verified
        // dispose transformer fires afterDispose for this same frame, and the entries
        // must already be gone so the callback does not dock the palette a second time.
        lifecycleHooks.beginClose(floating.frame());
        final NativeHostHandles.NativePanel panel = floating.panel();
        final Object workspace = dockOps.currentWorkspace(panel.dock());
        final Object targetBox =
                dockOps.resolveDockTargetBox(workspace, floating.siblingAnchor(), floating.originalBox());
        if (targetBox == null) {
            throw new IllegalStateException("Cubism dock target is unavailable");
        }
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_REMOVE_TAB, floating.floatingBox(), panel.palette());
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_ADD_TAB, targetBox, panel.palette());
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, targetBox, panel.paletteId());
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_REMOVE_UPDATE,
                panel.dock().paletteManager(),
                workspace,
                floating.floatingBox(),
                dockOps.paletteArray(panel.palette()));
    }

    /** Toggles floating state for a native panel and refreshes the dock. */
    public void toggleFloating(final NativeHostHandles.NativePanel panel) {
        if (floatingPanels.containsKey(panel.palette())) {
            dockFloatingPanel(removeFloating(panel.palette()));
        } else {
            floatPanel(panel);
        }
        dockOps.refresh(panel.dock());
    }

    /** Handles native floating-frame disposal, merging palettes back after the reset-suppression check. */
    public void onFloatingFrameDisposed(
            final Object frame, final BooleanSupplier hostActive, final LongSupplier hostGeneration) {
        if (frame == null) {
            return;
        }
        final long disposedGeneration = hostGeneration.getAsLong();
        // The host resets (dispose + rebuild) the floating frame while creating a
        // new floating window for the same palette. Within a short window after
        // floatPanel this dispose is that reset, not a user close; merging the
        // panel back into the dock then would drop the floating window right
        // after it appeared. Only merge when the dispose happens outside the
        // window (a real user close). The suppression is scoped to the palettes
        // carried by this frame: an unrelated palette's recent float must not
        // swallow a genuine user close.
        final List<NativeHostHandles.FloatingEntry> entries = lifecycleHooks.beginClose(frame);
        if (entries.isEmpty() || !hostActive.getAsBoolean()) {
            return;
        }
        if (recentFloatSuppressesMerge(lastFloatMillis, entries, System.currentTimeMillis())) {
            return;
        }
        // The dispose transformer fires before the host method returns. Defer the
        // merge with two EDT hops (matching the approved legacy sequence) so the
        // host's own post-dispose cleanup cannot overwrite our docking result.
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> {
            if (!hostActive.getAsBoolean() || hostGeneration.getAsLong() != disposedGeneration) {
                return;
            }
            try {
                mergeDisposedFrameEntries(frame, entries);
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "floating-panels", "Floating-frame merge failed safely", failure);
            }
        }));
    }

    /** Handles the floating-tab close button callback on the EDT. */
    public boolean dockClosedFloatingTab(
            final Object palette, final Function<Object, NativeHostHandles.NativePanel> nativePanelResolver) {
        final NativeHostHandles.FloatingPanel floating = floatingPanels.get(palette);
        if (floating == null) {
            return false;
        }
        final NativeHostHandles.NativePanel panel = nativePanelResolver.apply(palette);
        final Object workspace = dockOps.currentWorkspace(panel.dock());
        dev.turboism.runtime.log.RuntimeDiagnostics.debug("floating-panels", "Docking one closed floating panel");
        dockEntry(workspace, floating.floatingBox(), panel, floating.siblingAnchor(), floating.originalBox());
        floatingPanels.remove(palette);
        lastFloatMillis.remove(palette);
        lifecycleHooks.forget(palette);
        dockOps.refresh(panel.dock());
        return true;
    }

    /**
     * Suppression window check scoped to the disposed frame's own palettes: a palette that
     * was floated moments ago suppresses the merge for its own frame's reset dispose — an
     * unrelated palette's recent float must not swallow this frame's genuine user close.
     */
    public static boolean recentFloatSuppressesMerge(
            final Map<Object, Long> floatMillis,
            final List<NativeHostHandles.FloatingEntry> entries,
            final long nowMillis) {
        synchronized (floatMillis) {
            return entries.stream()
                    .map(entry -> floatMillis.get(entry.palette()))
                    .filter(Objects::nonNull)
                    .anyMatch(at -> nowMillis - at < FLOAT_RESET_SUPPRESS_MILLIS);
        }
    }

    private void mergeDisposedFrameEntries(
            final Object disposedFrame, final List<NativeHostHandles.FloatingEntry> entries) {
        final NativeHostHandles.FloatingPanel template = entries.stream()
                .map(entry -> floatingPanels.get(entry.palette()))
                .filter(Objects::nonNull)
                .filter(floating -> floating.frame() == disposedFrame)
                .findFirst()
                .orElse(null);
        if (template == null) {
            return;
        }
        final Object workspace = dockOps.currentWorkspace(template.panel().dock());
        for (NativeHostHandles.FloatingEntry entry : entries) {
            // Any palette can be floating; the FloatingPanel carries the NativePanel.
            final NativeHostHandles.FloatingPanel floating = floatingPanels.get(entry.palette());
            if (floating == null || floating.frame() != disposedFrame) {
                continue;
            }
            // The palette lives in the floating palette box, not in any workspace box.
            final Object sourceBox = floating.floatingBox();
            if (sourceBox != null) {
                dockEntry(workspace, sourceBox, floating.panel(), entry.siblingAnchor(), entry.originalBox());
            }
            floatingPanels.remove(entry.palette());
            lastFloatMillis.remove(entry.palette());
        }
        dockOps.refresh(template.panel().dock());
    }

    private void dockEntry(
            final Object workspace,
            final Object sourceBox,
            final NativeHostHandles.NativePanel panel,
            final Object siblingAnchor,
            final Object originalBox) {
        final Object targetBox = dockOps.resolveDockTargetBox(workspace, siblingAnchor, originalBox);
        if (targetBox == null) {
            throw new IllegalStateException("Cubism dock target is unavailable");
        }
        // Idempotent docking: skip when the palette is already in the target box,
        // which can happen when the tab close and the frame dispose both fire.
        if (dockOps.paletteBoxContains(targetBox, panel.palette())) {
            dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                    "floating-panels", "Dock entry skipped because the panel is already docked");
            return;
        }
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_REMOVE_TAB, sourceBox, panel.palette());
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_ADD_TAB, targetBox, panel.palette());
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, targetBox, panel.paletteId());
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_REMOVE_UPDATE,
                panel.dock().paletteManager(),
                workspace,
                sourceBox,
                dockOps.paletteArray(panel.palette()));
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_VERIFY_CLEANUP,
                panel.dock().paletteManager());
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_FIRE_STATE, panel.dock().paletteManager(), panel.palette());
        // Restore palette visibility in the dock wrapper, matching the legacy merge path.
        resolver.invoke(
                UiEmbeddedPanelAliases.DOCK_SET_PALETTE_VISIBLE, panel.dock().dockManager(), panel.palette(), true);
    }
}
