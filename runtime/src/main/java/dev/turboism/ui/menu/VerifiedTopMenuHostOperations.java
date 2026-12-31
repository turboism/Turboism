package dev.turboism.ui.menu;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.JMenu;
import javax.swing.JMenuBar;

/** Exact-version top-menu operations restricted to pinned verified aliases. */
public final class VerifiedTopMenuHostOperations implements TopMenuHostOperations {
    private static final EditorCallSiteScope<GeneratedTopMenuCallSites> CALL_SITE_SCOPE = new EditorCallSiteScope<>(
            GeneratedTopMenuCallSites::bind, GeneratedTopMenuCallSites::isClosed, GeneratedTopMenuCallSites::close);

    private static final String APP_INSTANCE = "cubism.ui-top-menu.app-controller.instance";
    private static final String APP_MAIN_FRAME = "cubism.ui-top-menu.app-controller.main-frame";
    private static final String MAIN_FRAME_WINDOW = "cubism.ui-top-menu.main-frame.window";
    private static final String WINDOW_MENU_BAR = "cubism.ui-top-menu.window.menu-bar";
    private static final String MENU_BAR_MENUS = "cubism.ui-top-menu.menu-bar.menus";
    private static final String MENU_BAR_ADD = "cubism.ui-top-menu.menu-bar.add";
    private static final String MENU_BAR_SWING = "cubism.ui-top-menu.menu-bar.swing";
    private static final String WIDGET_NAME = "cubism.ui-top-menu.widget.name";
    private static final String WIDGET_SET_NAME = "cubism.ui-top-menu.widget.set-name";
    private static final String WIDGET_REVALIDATE = "cubism.ui-top-menu.widget.revalidate";
    private static final String WIDGET_REPAINT = "cubism.ui-top-menu.widget.repaint";
    private static final String MENU_CREATE = "cubism.ui-top-menu.menu.create";
    private static final String MENU_ADD = "cubism.ui-top-menu.menu.add";
    private static final String MENU_SWING = "cubism.ui-top-menu.menu.swing";
    private static final String MENU_ITEM_CREATE = "cubism.ui-top-menu.menu-item.create";

    private final VerifiedMemberResolver resolver;

    /**
     * Creates a new {@code VerifiedTopMenuHostOperations} instance.
     *
     * @param resolver the resolver
     */
    public VerifiedTopMenuHostOperations(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    @Override
    public Registration addMenu(final TopMenuDescriptor descriptor, final Consumer<TopMenuItemDescriptor> action) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(action, "action");
        return onEdt(() -> installMenu(descriptor, action));
    }

    @Override
    public Registration onRebuild(final Runnable reconcile) {
        Objects.requireNonNull(reconcile, "reconcile");
        return () -> {};
    }

    private Registration installMenu(final TopMenuDescriptor descriptor, final Consumer<TopMenuItemDescriptor> action) {
        final Object menuBar = resolveMenuBar();
        final List<?> menus = menus(menuBar);
        if (menus.stream()
                .anyMatch(menu -> descriptor
                        .menuId()
                        .equals(CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::widgetName, menu)))) {
            throw new IllegalStateException("plugin-owned top menu is already materialized");
        }

        final Object menu =
                CALL_SITE_SCOPE.instantiate(resolver, GeneratedTopMenuCallSites::menuCreate, descriptor.label());
        CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::widgetSetName, menu, descriptor.menuId());
        final Map<List<String>, Object> submenus = new LinkedHashMap<>();
        for (TopMenuItemDescriptor item : descriptor.items()) {
            Object parent = menu;
            final List<String> prefix = new ArrayList<>();
            for (String segment : item.submenuPath()) {
                prefix.add(segment);
                final List<String> key = List.copyOf(prefix);
                Object submenu = submenus.get(key);
                if (submenu == null) {
                    submenu = CALL_SITE_SCOPE.instantiate(resolver, GeneratedTopMenuCallSites::menuCreate, segment);
                    CALL_SITE_SCOPE.call(
                            resolver,
                            GeneratedTopMenuCallSites::widgetSetName,
                            submenu,
                            submenuId(descriptor.menuId(), key));
                    CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::menuAdd, parent, submenu);
                    submenus.put(key, submenu);
                }
                parent = submenu;
            }
            final Object callback = resolver.createFunctionalConstructorArgumentProxy(MENU_ITEM_CREATE, 2, ignored -> {
                action.accept(item);
                return kotlinUnit();
            });
            final Object nativeItem = CALL_SITE_SCOPE.instantiate(
                    resolver, GeneratedTopMenuCallSites::menuItemCreate, item.label(), null, callback);
            CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::widgetSetName, nativeItem, item.nativeItemId());
            CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::menuAdd, parent, nativeItem);
        }

        boolean added = false;
        try {
            CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::menuBarAdd, menuBar, menu);
            added = true;
            refresh(menuBar);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback removes menu before rethrow with fatal prioritized
            Throwable toThrow = failure;
            if (added) {
                try {
                    removeMenu(menuBar, menu);
                } catch (RuntimeException | Error cleanupFailure) {
                    // @containment-exempt: cleanup failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
                }
            }
            throw FatalErrors.propagate(toThrow);
        }

        final AtomicBoolean closed = new AtomicBoolean();
        return () -> {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            onEdtEventually(() -> removeMenu(menuBar, menu));
        };
    }

    private Object resolveMenuBar() {
        final Object app = CALL_SITE_SCOPE.callStatic(resolver, GeneratedTopMenuCallSites::appControllerInstance);
        final Object mainFrame = CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::appControllerMainFrame, app);
        if (mainFrame == null) {
            throw new IllegalStateException("Cubism main-frame controller is not ready");
        }
        final Object window = CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::mainFrameWindow, mainFrame);
        if (window == null) {
            throw new IllegalStateException("Cubism main window is not ready");
        }
        final Object menuBar = CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::windowMenuBar, window);
        if (menuBar == null) {
            throw new IllegalStateException("Cubism top menu bar is not ready");
        }
        return menuBar;
    }

    private List<?> menus(final Object menuBar) {
        final Object value = CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::menuBarMenus, menuBar);
        if (!(value instanceof List<?> list)) {
            throw new IllegalStateException("Cubism top menu collection is unavailable");
        }
        return list;
    }

    private void removeMenu(final Object menuBar, final Object menu) {
        cleanupMenu(
                () -> removeFromHostList(menuBar, menu),
                () -> removeFromSwingMenuBar(menuBar, menu),
                () -> refresh(menuBar));
    }

    // Verified host menu bar list is narrowed to mutable List<Object> for removal.
    @SuppressWarnings("unchecked")
    private void removeFromHostList(final Object menuBar, final Object menu) {
        final List<Object> mutable = (List<Object>) menus(menuBar);
        if (!mutable.remove(menu)) {
            throw new IllegalStateException("plugin-owned top menu is no longer owned by its host list");
        }
    }

    private void removeFromSwingMenuBar(final Object menuBar, final Object menu) {
        final Object swingBar = CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::menuBarSwing, menuBar);
        final Object swingMenu = CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::menuSwing, menu);
        if (!(swingBar instanceof JMenuBar bar) || !(swingMenu instanceof JMenu item)) {
            throw new IllegalStateException("Cubism Swing top-menu peers are unavailable");
        }
        if (bar.getComponentZOrder(item) < 0) {
            throw new IllegalStateException("Turboism Swing top menu is no longer attached");
        }
        bar.remove(item);
    }

    private Object kotlinUnit() {
        return HostKotlinInterop.kotlinUnit(resolver.hostClassLoader(), "top-menu callback");
    }

    private static String submenuId(final String menuId, final List<String> path) {
        final String encodedPath = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(String.join("\u0000", path).getBytes(StandardCharsets.UTF_8));
        return menuId + ".submenu." + encodedPath;
    }

    private void refresh(final Object menuBar) {
        CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::widgetRevalidate, menuBar);
        CALL_SITE_SCOPE.call(resolver, GeneratedTopMenuCallSites::widgetRepaint, menuBar);
    }

    static void cleanupMenu(final Runnable removeHostEntry, final Runnable removeSwingEntry, final Runnable refresh) {
        final Runnable[] operations = {
            Objects.requireNonNull(removeHostEntry, "removeHostEntry"),
            Objects.requireNonNull(removeSwingEntry, "removeSwingEntry"),
            Objects.requireNonNull(refresh, "refresh")
        };
        RuntimeException first = null;
        for (Runnable operation : operations) {
            try {
                operation.run();
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static <T> T onEdt(final Operation<T> operation) {
        return EdtDispatch.call("top-menu EDT operation", operation::run);
    }

    /**
     * Idempotent removal work: on acceptance timeout the task stays queued and still runs
     * exactly once when the EDT drains, so a closed menu is never orphaned.
     */
    private static void onEdtEventually(final Runnable operation) {
        EdtDispatch.runEventually("top-menu EDT removal", operation);
    }

    @FunctionalInterface
    private interface Operation<T> {
        T run();
    }
}
