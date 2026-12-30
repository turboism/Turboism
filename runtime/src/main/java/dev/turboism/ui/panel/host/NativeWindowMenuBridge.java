package dev.turboism.ui.panel.host;

import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import javax.swing.JLayeredPane;
import javax.swing.JMenu;
import javax.swing.JMenuItem;

/**
 * Installs, updates, and removes native Cubism Window-menu check items and dock-tab popup items
 * through verified member aliases.
 */
public final class NativeWindowMenuBridge {

    private static final Set<String> WINDOW_MENU_LABELS = Set.of("Window", "ウィンドウ", "视窗", "視窗", "窗口", "창");

    /** Functional callback for inserting into the host {@code paletteMenuMap}. */
    @FunctionalInterface
    public interface PaletteMenuMapPut {
        /**
         * Associates a native menu item with a palette identifier in the host map.
         *
         * @param paletteMenuMap host palette-menu map
         * @param paletteId native palette identifier key
         * @param item native menu item to register
         */
        void put(Object paletteMenuMap, Object paletteId, Object item);
    }

    private final VerifiedMemberResolver resolver;
    private final PaletteMenuMapPut paletteMenuMapPut;
    private final BiConsumer<Object, Object> paletteMenuMapRemove;

    /**
     * Creates a bridge for native Window-menu and dock-tab popup operations.
     *
     * @param resolver verified host member resolver
     * @param paletteMenuMapPut callback that inserts entries into the host palette-menu map
     * @param paletteMenuMapRemove callback that removes entries from the host palette-menu map
     */
    public NativeWindowMenuBridge(
            final VerifiedMemberResolver resolver,
            final PaletteMenuMapPut paletteMenuMapPut,
            final BiConsumer<Object, Object> paletteMenuMapRemove) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.paletteMenuMapPut = Objects.requireNonNull(paletteMenuMapPut, "paletteMenuMapPut");
        this.paletteMenuMapRemove = Objects.requireNonNull(paletteMenuMapRemove, "paletteMenuMapRemove");
    }

    /**
     * Installs a Window-menu check item and registers it in {@code paletteMenuMap}.
     *
     * @param dock active native dock handles
     * @param label localized menu item label
     * @param nativeItemId unique native widget name for idempotent lookup
     * @param paletteId native palette identifier
     * @param palette native palette instance
     * @param activate callback invoked when the item is toggled visible
     * @param dragGuardAttacher callback attaching the palette drag guard to the layered pane
     * @return handle to the installed Window-menu item
     */
    public NativeHostHandles.WindowMenuItem installWindowMenuItem(
            final NativeHostHandles.NativeDock dock,
            final String label,
            final String nativeItemId,
            final Object paletteId,
            final Object palette,
            final Runnable activate,
            final BiConsumer<JLayeredPane, Class<?>> dragGuardAttacher) {
        final Object window = resolver.invoke(UiEmbeddedPanelAliases.MAIN_FRAME_WINDOW, dock.mainFrame());
        final Object menuBar = resolver.invoke(UiEmbeddedPanelAliases.WINDOW_MENU_BAR, window);
        if (menuBar == null) {
            throw new IllegalStateException("Cubism menu bar is unavailable");
        }
        final Object rawMenus = resolver.invoke(UiEmbeddedPanelAliases.MENU_BAR_MENUS, menuBar);
        if (!(rawMenus instanceof List<?> menus)) {
            throw new IllegalStateException("Cubism top-menu collection is unavailable");
        }
        final Object windowMenu = menus.stream()
                .filter(menu -> {
                    final Object peer = resolver.invoke(UiEmbeddedPanelAliases.MENU_SWING, menu);
                    return peer instanceof JMenu swingMenu && WINDOW_MENU_LABELS.contains(swingMenu.getText());
                })
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Cubism Window menu is unavailable"));
        final Object menuPeer = resolver.invoke(UiEmbeddedPanelAliases.MENU_SWING, windowMenu);
        if (menuPeer instanceof JMenu menu && menu.getRootPane() != null) {
            dragGuardAttacher.accept(
                    menu.getRootPane().getLayeredPane(), dock.paletteManager().getClass());
        }
        final Object rawItems = resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEMS, windowMenu);
        if (!(rawItems instanceof List<?> items)) {
            throw new IllegalStateException("Cubism Window-menu items are unavailable");
        }
        // Idempotent materialization: a previous panel teardown may have failed
        // before detaching the menu item (e.g. the palette was already closed).
        // Detach any stale item with the same id instead of failing, so a rebuild
        // after a host-side panel close can always re-install cleanly.
        final List<?> staleItems = items.stream()
                .filter(item -> nativeItemId.equals(resolver.invoke(UiEmbeddedPanelAliases.WIDGET_NAME, item)))
                .toList();
        if (!staleItems.isEmpty()) {
            for (Object stale : staleItems) {
                items.remove(stale);
                final Object stalePeer = resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEM_SWING, stale);
                if (stalePeer instanceof JMenuItem staleItem) {
                    if (menuPeer instanceof JMenu menu) {
                        menu.remove(staleItem);
                    }
                }
            }
            refreshMenu(menuBar);
        }

        // CCheckMenuItem (Swing peer JCheckBoxMenuItem) carries the selected state that the
        // native updateWindowMenuItem derives from palette visibility; a plain CMenuItem has no
        // check mark. The functional callback is a constructor argument, so it must exist before
        // the item; the item is only observable at click time, hence the holder.
        final Object[] nativeItemRef = new Object[1];
        final Object callback = resolver.createFunctionalConstructorArgumentProxy(
                UiEmbeddedPanelAliases.MENU_ITEM_CHECK_CREATE, 1, ignored -> {
                    // Native toggle semantics (com.live2d.cubism.view.aa): the Swing peer already
                    // flipped its selected state on click, so isSelected is the target visibility —
                    // checked shows the palette, unchecked hides it. The hide path runs the native
                    // full route (removeTab/removePaletteUpdate and the trailing updateWindowMenuItem)
                    // through setPaletteVisible(false); the show path keeps the verified activation.
                    final boolean visible =
                            (Boolean) resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEM_IS_SELECTED, nativeItemRef[0]);
                    if (visible) {
                        activate.run();
                    } else {
                        resolver.invoke(
                                UiEmbeddedPanelAliases.DOCK_SET_PALETTE_VISIBLE, dock.dockManager(), palette, false);
                    }
                    return kotlinUnit();
                });
        final Object nativeItem = resolver.construct(UiEmbeddedPanelAliases.MENU_ITEM_CHECK_CREATE, label, callback);
        nativeItemRef[0] = nativeItem;
        resolver.invoke(UiEmbeddedPanelAliases.WIDGET_SET_NAME, nativeItem, nativeItemId);
        resolver.invoke(UiEmbeddedPanelAliases.MENU_ADD, windowMenu, nativeItem);
        // Register the palette in CEMainFrameCtrl.paletteMenuMap so the native
        // updateWindowMenuItem can maintain the check state (and does not raise
        // "Illegal state :_" in DEVELOPER_MODE builds).
        final Object mainFrameCtrl = resolver.invoke(UiEmbeddedPanelAliases.DOCK_MAIN_FRAME_CTRL, dock.dockManager());
        final Object paletteMenuMap =
                resolver.invoke(UiEmbeddedPanelAliases.MAIN_FRAME_PALETTE_MENU_MAP, mainFrameCtrl);
        paletteMenuMapPut.put(paletteMenuMap, paletteId, nativeItem);
        refreshMenu(menuBar);
        return new NativeHostHandles.WindowMenuItem(menuBar, windowMenu, nativeItem, paletteMenuMap, paletteId);
    }

    /**
     * Detaches a previously installed Window-menu check item and removes its map registration.
     *
     * @param installed handle to the installed Window-menu item, or {@code null}
     */
    // Verified host paletteMenuMap and menu list use erased host types.
    @SuppressWarnings("unchecked")
    public void removeWindowMenuItem(final NativeHostHandles.WindowMenuItem installed) {
        if (installed == null) {
            return;
        }
        // Drop the paletteMenuMap entry before detaching the menu item so the host can
        // never observe a map entry without a menu item.
        paletteMenuMapRemove.accept(installed.paletteMenuMap(), installed.paletteId());
        final Object rawItems = resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEMS, installed.menu());
        if (!(rawItems instanceof List<?>)) {
            throw new IllegalStateException("Cubism Window-menu items are unavailable during cleanup");
        }
        final List<Object> items = (List<Object>) rawItems;
        if (!items.remove(installed.item())) {
            throw new IllegalStateException("embedded-panel Window-menu item is no longer host-owned");
        }
        final Object menuPeer = resolver.invoke(UiEmbeddedPanelAliases.MENU_SWING, installed.menu());
        final Object itemPeer = resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEM_SWING, installed.item());
        if (!(menuPeer instanceof JMenu menu) || !(itemPeer instanceof JMenuItem item)) {
            throw new IllegalStateException("Cubism Window-menu Swing peers are unavailable");
        }
        if (menu.getPopupMenu().getComponentIndex(item) < 0) {
            throw new IllegalStateException("embedded-panel Window-menu item is no longer attached");
        }
        menu.remove(item);
        refreshMenu(installed.menuBar());
    }

    /**
     * Appends a single native menu item to a dock-tab popup menu.
     *
     * @param menu native dock-tab popup menu
     * @param label menu item display label
     * @param onAction callback invoked when the menu item is selected
     */
    public void appendTabPopupMenuItem(final Object menu, final String label, final Runnable onAction) {
        final Object callback = resolver.createFunctionalConstructorArgumentProxy(
                UiEmbeddedPanelAliases.MENU_ITEM_CREATE, 2, ignored -> {
                    onAction.run();
                    return kotlinUnit();
                });
        final Object nativeItem = resolver.construct(UiEmbeddedPanelAliases.MENU_ITEM_CREATE, label, null, callback);
        // The tab popup is a com.live2d.ui.menu.k container, not a CMenu;
        // items are appended through its k#c(CMenuItem) method.
        resolver.invoke(UiEmbeddedPanelAliases.DOCK_TAB_POPUP_MENU_APPEND, menu, nativeItem);
    }

    private void refreshMenu(final Object menuBar) {
        resolver.invoke(UiEmbeddedPanelAliases.WIDGET_REVALIDATE, menuBar);
        resolver.invoke(UiEmbeddedPanelAliases.WIDGET_REPAINT, menuBar);
    }

    private Object kotlinUnit() {
        return HostKotlinInterop.kotlinUnit(resolver.hostClassLoader(), "Window-menu callback");
    }
}
