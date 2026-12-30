package dev.turboism.ui.panel.host;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.ui.PaletteTabInfo;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Insets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;

/**
 * Verified-alias Cubism workspace and dock-tree operations shared by embedded-panel host workflows.
 */
public final class NativeWorkspaceDockOperations {

    private static final String CUSTOM_PALETTE_PREFIX = "turboism:";
    private static final int FLYOUT_HEADER_GAP = 4;

    /** Read-only traversal contract over the Cubism workspace split tree. */
    public interface DockTreeAccess {
        /**
         * Reports whether the component is a native palette box.
         *
         * @param component native workspace component
         * @return {@code true} if the component is a palette box
         */
        boolean isPaletteBox(Object component);

        /**
         * Reports whether the component is a native split container.
         *
         * @param component native workspace component
         * @return {@code true} if the component is a split container
         */
        boolean isSplitContainer(Object component);

        /**
         * Returns the child components held by a split container.
         *
         * @param splitContainer native split container
         * @return child components of the split container
         */
        List<?> splitContents(Object splitContainer);

        /**
         * Returns the number of tabs currently docked in a palette box.
         *
         * @param paletteBox native palette box
         * @return docked tab count
         */
        int paletteTabCount(Object paletteBox);

        /**
         * Reports whether the subtree rooted at {@code component} contains {@code target}.
         *
         * @param component root workspace component
         * @param target target component identity to search for
         * @return {@code true} if {@code target} is present in the subtree
         */
        boolean containsComponent(Object component, Object target);

        /**
         * Visits every palette box reachable from {@code component}.
         *
         * @param component root workspace component
         * @param visitor callback invoked for each discovered palette box
         */
        void walkComponents(Object component, Consumer<Object> visitor);
    }

    /**
     * Root container and body panel for a vertical-toolbar flyout shell.
     *
     * @param root outer shell panel including the header and body
     * @param body body container hosting the flyout content
     */
    public record FlyoutShell(JPanel root, JPanel body) {}

    /**
     * Source dock reselection fallback for a borrowed palette.
     *
     * @param cardKey card identifier used for portal restoration
     * @param reselectSource callback that reselects the source tab, or {@code null}
     */
    public record BorrowSource(String cardKey, Runnable reselectSource) {}

    private final VerifiedMemberResolver resolver;
    private final DockTreeAccess traversal;
    private final BiFunction<Object, String, String> paletteTitleReader;

    /**
     * Creates workspace dock operations backed by verified host member aliases.
     *
     * @param resolver verified host member resolver
     * @param traversal read-only workspace dock-tree traversal collaborator
     * @param paletteTitleReader function resolving a display title for a native palette
     */
    public NativeWorkspaceDockOperations(
            final VerifiedMemberResolver resolver,
            final DockTreeAccess traversal,
            final BiFunction<Object, String, String> paletteTitleReader) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.traversal = Objects.requireNonNull(traversal, "traversal");
        this.paletteTitleReader = Objects.requireNonNull(paletteTitleReader, "paletteTitleReader");
    }

    /**
     * Resolves the active Cubism application, main frame, dock manager, and palette manager.
     *
     * @return verified handles to the active native dock
     */
    public NativeHostHandles.NativeDock resolveDock() {
        final Object app = resolver.invokeStatic(UiEmbeddedPanelAliases.APP_CONTROLLER_INSTANCE);
        final Object mainFrame = resolver.invoke(UiEmbeddedPanelAliases.APP_CONTROLLER_MAIN_FRAME, app);
        if (mainFrame == null) {
            throw new IllegalStateException("Cubism main frame is not ready");
        }
        final Object dockManager = resolver.invoke(UiEmbeddedPanelAliases.MAIN_FRAME_DOCK_MANAGER, mainFrame);
        if (dockManager == null) {
            throw new IllegalStateException("Cubism dock manager is not ready");
        }
        final Object paletteManager = resolver.invoke(UiEmbeddedPanelAliases.DOCK_PALETTE_MANAGER, dockManager);
        if (paletteManager == null) {
            throw new IllegalStateException("Cubism palette manager is not ready");
        }
        return new NativeHostHandles.NativeDock(app, mainFrame, dockManager, paletteManager);
    }

    /**
     * Returns the current Cubism workspace or throws if unavailable.
     *
     * @param dock active native dock handles
     * @return current native workspace object
     */
    public Object currentWorkspace(final NativeHostHandles.NativeDock dock) {
        final Object workspace =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE, dock.paletteManager());
        if (workspace == null) {
            throw new IllegalStateException("Cubism current workspace is unavailable");
        }
        return workspace;
    }

    /**
     * Refreshes the native Window menu and triggers an application repaint.
     *
     * @param dock active native dock handles
     */
    public void refresh(final NativeHostHandles.NativeDock dock) {
        resolver.invoke(UiEmbeddedPanelAliases.DOCK_UPDATE_WINDOW_MENU, dock.dockManager());
        resolver.invoke(UiEmbeddedPanelAliases.APP_CONTROLLER_REPAINT, dock.app());
    }

    /**
     * Wraps a single native palette in a 1-element typed array for host varargs/array APIs.
     *
     * @param palette native palette instance
     * @return 1-element array of the palette's runtime class
     */
    public Object paletteArray(final Object palette) {
        final Object array = java.lang.reflect.Array.newInstance(palette.getClass(), 1);
        java.lang.reflect.Array.set(array, 0, palette);
        return array;
    }

    /**
     * Reports whether the given palette box already holds the exact palette identity.
     *
     * @param box native palette box, or {@code null}
     * @param palette native palette instance, or {@code null}
     * @return {@code true} if {@code box} contains {@code palette} by identity
     */
    public boolean paletteBoxContains(final Object box, final Object palette) {
        if (box == null || palette == null) {
            return false;
        }
        final Object rawPalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, box);
        if (!(rawPalettes instanceof List<?> palettes)) {
            return false;
        }
        for (Object candidate : palettes) {
            if (candidate == palette) {
                return true;
            }
        }
        return false;
    }

    /**
     * Discovers all docked, closed-native, and registered custom palette tabs in the current workspace.
     *
     * @param dock active native dock handles
     * @param observedNativePaletteIds mutable set recording observed native palette identifiers
     * @param registeredPanels currently registered custom native panels
     * @return immutable list of discovered palette tabs
     */
    public List<PaletteTabInfo> listPaletteTabs(
            final NativeHostHandles.NativeDock dock,
            final Set<String> observedNativePaletteIds,
            final Collection<NativeHostHandles.NativePanel> registeredPanels) {
        final Object workspace = currentWorkspace(dock);
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            return List.of();
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            return List.of();
        }
        final Map<String, PaletteTabInfo> discovered = new LinkedHashMap<>();
        traversal.walkComponents(rootComponent, paletteBox -> {
            final Object rawPalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, paletteBox);
            if (!(rawPalettes instanceof List<?> palettes)) {
                return;
            }
            for (final Object palette : palettes) {
                if (palette == null) {
                    continue;
                }
                final Object rawId = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, palette);
                if (rawId == null) {
                    continue;
                }
                final String id = String.valueOf(rawId).trim();
                if (id.isEmpty() || discovered.containsKey(id)) {
                    continue;
                }
                final boolean custom = id.startsWith(CUSTOM_PALETTE_PREFIX);
                if (!custom) {
                    observedNativePaletteIds.add(id);
                }
                addDiscoveredPalette(discovered, id, palette, custom);
            }
        });
        // Keep closed native and active custom palettes discoverable via the palette manager
        // so closing docked tabs never removes them from the vertical flyout strip.
        for (final String candidateId : CubismPaletteHostProfile.knownNativePaletteIds()) {
            probePaletteManagerForTab(dock, discovered, candidateId, false);
        }
        for (final String candidateId : observedNativePaletteIds) {
            probePaletteManagerForTab(dock, discovered, candidateId, false);
        }
        for (final NativeHostHandles.NativePanel panel : registeredPanels) {
            if (panel == null || panel.paletteId() == null) {
                continue;
            }
            final String id = String.valueOf(panel.paletteId()).trim();
            if (id.isEmpty() || discovered.containsKey(id)) {
                continue;
            }
            if (panel.palette() != null) {
                addDiscoveredPalette(discovered, id, panel.palette(), true);
            } else {
                probePaletteManagerForTab(dock, discovered, id, true);
            }
        }
        return List.copyOf(discovered.values());
    }

    private void probePaletteManagerForTab(
            final NativeHostHandles.NativeDock dock,
            final Map<String, PaletteTabInfo> discovered,
            final String paletteId,
            final boolean custom) {
        if (paletteId == null || paletteId.isEmpty() || discovered.containsKey(paletteId)) {
            return;
        }
        try {
            final Object nativeId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, paletteId);
            final Object palette =
                    resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), nativeId);
            if (palette != null) {
                addDiscoveredPalette(discovered, paletteId, palette, custom);
            }
        } catch (RuntimeException ignored) {
            // Skip unavailable palettes when probing closed entries.
        }
    }

    private void addDiscoveredPalette(
            final Map<String, PaletteTabInfo> discovered, final String id, final Object palette, final boolean custom) {
        final String title = paletteTitleReader.apply(palette, id);
        discovered.put(
                id, new PaletteTabInfo(id, title, custom, CubismPaletteHostProfile.classifyPaletteKind(id, custom)));
    }

    /**
     * Resolves a native palette by string identifier, falling back to a workspace tree walk.
     *
     * @param dock active native dock handles
     * @param paletteId palette identifier string
     * @return matching native palette instance, or {@code null} if not found
     */
    public Object resolvePaletteById(final NativeHostHandles.NativeDock dock, final String paletteId) {
        final Object nativeId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, paletteId);
        final Object direct =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), nativeId);
        if (direct != null) {
            return direct;
        }
        final Object workspace = currentWorkspace(dock);
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            return null;
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            return null;
        }
        final Object[] found = new Object[1];
        traversal.walkComponents(rootComponent, paletteBox -> {
            if (found[0] != null) {
                return;
            }
            final Object rawPalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, paletteBox);
            if (!(rawPalettes instanceof List<?> palettes)) {
                return;
            }
            for (final Object candidate : palettes) {
                if (candidate == null) {
                    continue;
                }
                final Object id = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, candidate);
                if (id != null && paletteId.equals(String.valueOf(id))) {
                    found[0] = candidate;
                    return;
                }
            }
        });
        return found[0];
    }

    /**
     * Prefers the palette's original dock box (where it lived before floating),
     * falling back to the sibling anchor box, then the first palette box.
     *
     * @param workspace current native workspace
     * @param siblingAnchor sibling palette anchor from the original box, or {@code null}
     * @param originalBox original dock palette box, or {@code null}
     * @return resolved target palette box, or {@code null} if none is available
     */
    public Object resolveDockTargetBox(final Object workspace, final Object siblingAnchor, final Object originalBox) {
        if (originalBox != null && isDockBoxInWorkspaceTree(workspace, originalBox)) {
            return originalBox;
        }
        if (siblingAnchor != null) {
            final Object siblingBox =
                    resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, workspace, siblingAnchor);
            if (siblingBox != null) {
                return siblingBox;
            }
        }
        return resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_FIRST_PALETTE_BOX, workspace);
    }

    /**
     * Returns whether the exact box identity is still attached to the current workspace tree.
     *
     * @param workspace current native workspace, or {@code null}
     * @param box palette box identity to verify, or {@code null}
     * @return {@code true} if {@code box} is attached to {@code workspace}
     */
    public boolean isDockBoxInWorkspaceTree(final Object workspace, final Object box) {
        if (workspace == null || box == null) {
            return false;
        }
        try {
            final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
            if (rootContainer == null) {
                return false;
            }
            return traversal.containsComponent(
                    resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer), box);
        } catch (RuntimeException failure) {
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "floating-panels", "Original dock box tree validation failed safely", failure);
            return false;
        }
    }

    /**
     * Returns the workspace palette box holding the fewest docked tabs, or null when
     * the workspace has no palette box at all.
     *
     * @param workspace current native workspace
     * @return sparsest palette box, or {@code null} if the workspace has no palette box
     */
    public Object findSparsestPaletteBox(final Object workspace) {
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            return null;
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            return null;
        }
        return sparsestBoxInTree(rootComponent);
    }

    private Object sparsestBoxInTree(final Object component) {
        if (component == null || traversal.isPaletteBox(component)) {
            return component;
        }
        if (!traversal.isSplitContainer(component)) {
            // Non-split components (e.g. CPMContentsBox) are never palette-box
            // containers and cannot be expanded.
            return null;
        }
        Object sparsest = null;
        int sparsestTabs = Integer.MAX_VALUE;
        for (Object child : traversal.splitContents(component)) {
            final Object candidate = sparsestBoxInTree(child);
            if (candidate == null) {
                continue;
            }
            final int tabs = traversal.paletteTabCount(candidate);
            if (tabs < sparsestTabs) {
                sparsest = candidate;
                sparsestTabs = tabs;
            }
        }
        return sparsest;
    }

    /**
     * Shows the palette by docking it into the workspace palette box with the fewest docked tabs,
     * falling back to the native new-column path when the workspace has no palette box at all.
     *
     * @param dock active native dock handles
     * @param palette native palette instance
     * @param paletteId native palette identifier
     */
    public void showPaletteInWorkspace(
            final NativeHostHandles.NativeDock dock, final Object palette, final Object paletteId) {
        final Object workspace =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE, dock.paletteManager());
        if (workspace == null) {
            throw new IllegalStateException("Cubism current workspace is unavailable");
        }
        final Object targetBox = findSparsestPaletteBox(workspace);
        if (targetBox != null) {
            // The palette is now attached to the workspace tree; the following native
            // updateWindowMenuItem visibility derivation checks the menu item.
            resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_ADD_TAB, targetBox, palette);
            resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, targetBox, paletteId);
            return;
        }
        resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ACTIVATE, workspace, palette);
        resolver.invoke(UiEmbeddedPanelAliases.DOCK_SET_PALETTE_VISIBLE, dock.dockManager(), palette, true);
    }

    /**
     * Removes a docked palette from its current workspace palette box and runs cleanup.
     *
     * @param dock active native dock handles
     * @param palette native palette instance
     */
    public void removePaletteFromWorkspace(final NativeHostHandles.NativeDock dock, final Object palette) {
        final Object workspace =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE, dock.paletteManager());
        if (workspace == null) {
            throw new IllegalStateException("Cubism current workspace is unavailable during cleanup");
        }
        final Object paletteBox = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, workspace, palette);
        if (paletteBox == null) {
            return;
        }
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_REMOVE_TAB, paletteBox, palette);
        final Object paletteArray = paletteArray(palette);
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_REMOVE_UPDATE,
                dock.paletteManager(),
                workspace,
                paletteBox,
                paletteArray);
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_VERIFY_CLEANUP, dock.paletteManager());
    }

    /**
     * Resolves the current workspace's root component or throws if unavailable.
     *
     * @param dock active native dock handles
     * @return current workspace root component
     */
    public Object requireWorkspaceRootComponent(final NativeHostHandles.NativeDock dock) {
        final Object workspace = currentWorkspace(dock);
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            throw new IllegalStateException("Cubism workspace root container is unavailable");
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            throw new IllegalStateException("Cubism workspace root component is unavailable");
        }
        return rootComponent;
    }

    /**
     * Builds the dock reselection fallback for a borrowed native palette.
     *
     * @param dock active native dock handles
     * @param palette native palette instance
     * @param fallbackId fallback card key when the palette ID cannot be read
     * @return borrow-source descriptor for portal restoration
     */
    public BorrowSource buildBorrowSource(
            final NativeHostHandles.NativeDock dock, final Object palette, final String fallbackId) {
        final Object workspace = currentWorkspace(dock);
        final Object sourceBox = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, workspace, palette);
        final Object paletteId = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, palette);
        final Runnable reselectSource = (sourceBox != null && paletteId != null)
                ? () -> resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, sourceBox, paletteId)
                : null;
        final String cardKey = paletteId != null ? String.valueOf(paletteId) : fallbackId;
        return new BorrowSource(cardKey, reselectSource);
    }

    /**
     * Creates or reuses the native palette handle for the given identifier and title.
     *
     * @param dock active native dock handles
     * @param nativeId native palette identifier string
     * @param title palette display title
     * @return native panel handle
     */
    public NativeHostHandles.NativePanel resolveOrCreatePalette(
            final NativeHostHandles.NativeDock dock, final String nativeId, final String title) {
        final Object paletteId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, nativeId);
        final Object existingPalette =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), paletteId);
        final Object palette = existingPalette == null
                ? resolver.construct(UiEmbeddedPanelAliases.PALETTE_CREATE, paletteId, title)
                : existingPalette;
        return new NativeHostHandles.NativePanel(dock, palette, paletteId);
    }

    /**
     * Reports whether the palette is already registered in the host palette manager.
     *
     * @param dock active native dock handles
     * @param paletteId native palette identifier
     * @return {@code true} if the palette manager already holds the palette
     */
    public boolean isPaletteRegistered(final NativeHostHandles.NativeDock dock, final Object paletteId) {
        return resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), paletteId) != null;
    }

    /**
     * Attaches the Swing content root, registers the palette, and shows it in the workspace.
     *
     * @param panel native panel handle
     * @param stableContentRoot stable Swing content root panel
     * @param alreadyRegistered whether the palette is already registered in the palette manager
     * @param installWindowMenuAndRegister callback installing the Window-menu item before showing
     */
    public void attachAndShowPalette(
            final NativeHostHandles.NativePanel panel,
            final JPanel stableContentRoot,
            final boolean alreadyRegistered,
            final Runnable installWindowMenuAndRegister) {
        final Object content = resolver.construct(UiEmbeddedPanelAliases.SWING_CONTAINER_CREATE, stableContentRoot);
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_SET_PANEL, panel.palette(), content, 340, 300);
        installWindowMenuAndRegister.run();
        if (!alreadyRegistered) {
            resolver.invoke(
                    UiEmbeddedPanelAliases.PALETTE_MANAGER_ADD, panel.dock().paletteManager(), panel.palette());
        }
        showPaletteInWorkspace(panel.dock(), panel.palette(), panel.paletteId());
    }

    /**
     * Cleans up a native palette from floating state, workspace, palette manager, and Window menu.
     *
     * @param panel native panel handle
     * @param dockFloating callback docking the floating frame if active
     * @param removeWindowMenu callback detaching the Window-menu check item
     * @param menuFirst whether to detach the Window-menu item before removing from the workspace
     */
    public void cleanupPalette(
            final NativeHostHandles.NativePanel panel,
            final Runnable dockFloating,
            final Runnable removeWindowMenu,
            final boolean menuFirst) {
        if (menuFirst) {
            closePanel(
                    dockFloating,
                    removeWindowMenu,
                    () -> removePaletteFromWorkspace(panel.dock(), panel.palette()),
                    () -> resolver.invoke(
                            UiEmbeddedPanelAliases.PALETTE_MANAGER_CLOSE,
                            panel.dock().paletteManager(),
                            panel.paletteId()),
                    () -> refresh(panel.dock()));
        } else {
            closePanel(
                    dockFloating,
                    () -> removePaletteFromWorkspace(panel.dock(), panel.palette()),
                    () -> resolver.invoke(
                            UiEmbeddedPanelAliases.PALETTE_MANAGER_CLOSE,
                            panel.dock().paletteManager(),
                            panel.paletteId()),
                    removeWindowMenu,
                    () -> refresh(panel.dock()));
        }
    }

    /**
     * Executes all close steps in order, merging failures with fatal errors prioritized.
     *
     * @param operations ordered cleanup steps to run
     */
    public static void closePanel(final Runnable... operations) {
        Objects.requireNonNull(operations, "operations");
        Throwable accumulated = null;
        for (Runnable operation : operations) {
            try {
                Objects.requireNonNull(operation, "operation").run();
            } catch (Throwable failure) {
                // @containment-exempt: all close operations attempted before rethrow with fatal prioritized
                accumulated = FatalErrors.mergeForCleanup(accumulated, failure);
            }
        }
        if (accumulated != null) {
            throw FatalErrors.propagate(accumulated);
        }
    }

    /**
     * Resolves a {@link NativeHostHandles.NativePanel} for an existing native palette instance.
     *
     * @param palette native palette instance
     * @return native panel handle pairing the active dock, palette, and palette identifier
     */
    public NativeHostHandles.NativePanel resolveNativePanel(final Object palette) {
        final Object paletteId = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, palette);
        if (paletteId == null) {
            throw new IllegalStateException("Cubism palette identity is unavailable");
        }
        return new NativeHostHandles.NativePanel(resolveDock(), palette, paletteId);
    }

    /**
     * Wraps a child component in a {@link BorderLayout} {@link JPanel} at {@link BorderLayout#CENTER}.
     *
     * @param child component to wrap
     * @return new border-layout container holding {@code child}
     */
    public static JPanel wrapInBorderPanel(final JComponent child) {
        final JPanel panel = new JPanel(new BorderLayout());
        panel.add(child, BorderLayout.CENTER);
        return panel;
    }

    /**
     * Refreshes presentation state across retained content roots, containing non-fatal failures.
     *
     * @param roots retained content root panels
     * @param refreshRoot callback refreshing inline presentation state for one root
     */
    public static void refreshPresentationRoots(final List<JPanel> roots, final Consumer<JPanel> refreshRoot) {
        for (JPanel root : roots) {
            try {
                refreshRoot.accept(root);
                root.revalidate();
                root.repaint();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "embedded-panels", "Embedded-panel presentation refresh failed safely", failure);
            }
        }
    }

    /**
     * Runs a rollback cleanup action after an installation failure and rethrows with fatal errors prioritized.
     *
     * @param failure original installation failure
     * @param cleanup rollback cleanup action to execute before rethrowing
     * @return never returns normally
     */
    public static RuntimeException rethrowAfterCleanup(final Throwable failure, final Runnable cleanup) {
        Throwable toThrow = failure;
        try {
            cleanup.run();
        } catch (Throwable cleanupFailure) {
            // @containment-exempt: closePanel failures merged with fatal prioritized
            toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
        }
        throw FatalErrors.propagate(toThrow);
    }

    /**
     * Replaces the single center child component of a {@link BorderLayout} panel and repaints.
     *
     * @param root parent panel hosting a single center component
     * @param previous previous child component to remove
     * @param next replacement child component
     */
    public static void replaceCenterContent(
            final JPanel root, final java.awt.Component previous, final JComponent next) {
        root.add(next, BorderLayout.CENTER);
        root.remove(previous);
        root.revalidate();
        root.repaint();
    }

    /**
     * Builds the shared flyout header, collapse button, and content body.
     *
     * @param title flyout header title
     * @param content body component hosted inside the flyout
     * @param collapseGlyph button glyph for collapsing the flyout
     * @param headerPropertyKey client property key marking the header panel
     * @param toggleDockForAnchor callback toggling the anchor dock tab; returns {@code true} if handled
     * @param closeFlyout fallback callback closing the flyout when no dock tab handled the toggle
     * @return constructed flyout shell pairing the root container and body panel
     */
    public static FlyoutShell createFlyoutShell(
            final String title,
            final JComponent content,
            final String collapseGlyph,
            final String headerPropertyKey,
            final BooleanSupplier toggleDockForAnchor,
            final Runnable closeFlyout) {
        final JButton collapseButton = new JButton(collapseGlyph);
        collapseButton.setFocusable(false);
        collapseButton.setBorderPainted(false);
        collapseButton.setContentAreaFilled(false);
        collapseButton.setOpaque(false);
        collapseButton.setMargin(new Insets(0, 4, 0, 4));
        collapseButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        collapseButton.addActionListener(ignored -> {
            if (!toggleDockForAnchor.getAsBoolean()) {
                closeFlyout.run();
            }
        });

        final JPanel header = new JPanel(new BorderLayout(FLYOUT_HEADER_GAP, FLYOUT_HEADER_GAP));
        header.putClientProperty(headerPropertyKey, Boolean.TRUE);
        header.setOpaque(false);
        header.add(new JLabel(title), BorderLayout.WEST);
        header.add(collapseButton, BorderLayout.EAST);
        header.add(new JSeparator(), BorderLayout.SOUTH);
        header.setBorder(BorderFactory.createEmptyBorder(0, 0, FLYOUT_HEADER_GAP, 0));

        final JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        body.add(content, BorderLayout.CENTER);
        content.setVisible(true);

        final JPanel shell = new JPanel(new BorderLayout());
        shell.setOpaque(false);
        shell.add(header, BorderLayout.NORTH);
        shell.add(body, BorderLayout.CENTER);
        return new FlyoutShell(shell, body);
    }
}
