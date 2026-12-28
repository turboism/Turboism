package dev.turboism.ui.context;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import java.util.Comparator;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Shared fail-closed host implementation; exact-version reflection is supplied by narrow adapters. */
public final class VerifiedObjectContextMenuHostOperations
        implements ContextMenuHostOperations, NativeObjectContextMenuBridge.Handler {

    private final SelectionResolver selectionResolver;
    private final NativeAppender appender;
    private final CopyOnWriteArrayList<Entry> entries = new CopyOnWriteArrayList<>();
    private final PersistentAppender persistentAppender;
    private final Consumer<Location> onMenuOpened;

    /**
     * Creates host operations with a transient appender and no menu-open observer.
     *
     * @param selectionResolver the selection resolver
     * @param appender the appender
     */
    public VerifiedObjectContextMenuHostOperations(
            final SelectionResolver selectionResolver, final NativeAppender appender) {
        this(
                selectionResolver,
                appender,
                (menu, contribution, action) -> {
                    appender.append(menu, contribution, action);
                    return () -> {};
                },
                location -> {});
    }

    /**
     * Creates host operations with transient and persistent appenders and no menu-open observer.
     *
     * @param selectionResolver the selection resolver
     * @param appender the appender
     * @param persistentAppender the persistent appender
     */
    public VerifiedObjectContextMenuHostOperations(
            final SelectionResolver selectionResolver,
            final NativeAppender appender,
            final PersistentAppender persistentAppender) {
        this(selectionResolver, appender, persistentAppender, location -> {});
    }

    /**
     * Creates host operations with transient and persistent appenders plus a menu-open observer.
     *
     * @param selectionResolver resolves the SDK selection for a native menu source
     * @param appender appends contributed items to transient menus
     * @param persistentAppender appends contributed items to persistent menus
     * @param onMenuOpened invoked safely whenever a native object context menu opens
     */
    public VerifiedObjectContextMenuHostOperations(
            final SelectionResolver selectionResolver,
            final NativeAppender appender,
            final PersistentAppender persistentAppender,
            final Consumer<Location> onMenuOpened) {
        this.selectionResolver = Objects.requireNonNull(selectionResolver, "selectionResolver");
        this.appender = Objects.requireNonNull(appender, "appender");
        this.persistentAppender = Objects.requireNonNull(persistentAppender, "persistentAppender");
        this.onMenuOpened = Objects.requireNonNull(onMenuOpened, "onMenuOpened");
    }

    @Override
    public Registration addItem(final ContextMenuContributionDescriptor contribution, final MenuAction action) {
        final Entry entry = new Entry(
                Objects.requireNonNull(contribution, "contribution"), Objects.requireNonNull(action, "action"));
        entries.add(entry);
        entries.sort(Comparator.comparingInt(value -> value.contribution().priority()));
        final AtomicBoolean closed = new AtomicBoolean();
        return () -> {
            if (closed.compareAndSet(false, true) && entries.remove(entry)) entry.close();
        };
    }

    @Override
    public Object augment(final Object menu, final Location location, final Object source) {
        if (menu == null || location == null || source == null) return menu;
        dev.turboism.runtime.log.RuntimeDiagnostics.info(
                "context-menu",
                "augment invoked location=" + location
                        + " source=" + source.getClass().getName()
                        + " entries=" + entries.size());
        try {
            onMenuOpened.accept(location);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "context-menu", "Object context-menu open observation failed safely", failure);
        }
        if (entries.isEmpty()) return menu;
        try {
            final ContextMenuSelection selection = selectionResolver.resolve(location, source);
            if (selection == null
                    || selection.location() != location
                    || selection.items().isEmpty()) {
                dev.turboism.runtime.log.RuntimeDiagnostics.info(
                        "context-menu",
                        "augment skipped: selection="
                                + (selection == null
                                        ? "null"
                                        : "location=" + selection.location() + " items="
                                                + selection.items().size()));
                return menu;
            }
            boolean firstMatch = true;
            for (Entry entry : entries) {
                final boolean matches = entry.contribution().matches(selection);
                dev.turboism.runtime.log.RuntimeDiagnostics.info(
                        "context-menu",
                        "contribution " + entry.contribution().contributionId()
                                + " matches=" + matches
                                + " kinds=" + selection.items());
                if (matches) {
                    if (firstMatch) {
                        appender.begin(menu, location);
                        firstMatch = false;
                    }
                    appender.append(
                            menu,
                            entry.contribution(),
                            actionId -> entry.action().run(selection, actionId));
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Host UI callbacks must fail closed and preserve Cubism's original menu.
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "context-menu", "Object context-menu augmentation failed safely", failure);
        }
        return menu;
    }

    /**
     * Installs entries once into a persistent native menu while resolving selection at click time.
     *
     * @param menu the menu
     * @param location the location
     * @param selection the selection
     */
    public void installPersistent(
            final Object menu,
            final Location location,
            final java.util.function.Supplier<ContextMenuSelection> selection) {
        if (menu == null || location == null || selection == null || entries.isEmpty()) return;
        for (Entry entry : entries) {
            if (entry.contribution().location() != location || entry.isInstalled(menu)) continue;
            try {
                final ContextMenuSelection current = selection.get();
                if (current == null
                        || current.location() != location
                        || !entry.contribution().matches(current)) continue;
                entry.install(menu, persistentAppender.append(menu, entry.contribution(), actionId -> {
                    final ContextMenuSelection latest = selection.get();
                    if (latest != null
                            && latest.location() == location
                            && entry.contribution().matches(latest))
                        entry.action().run(latest, actionId);
                }));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                // Persistent native menus must preserve Cubism behavior when unavailable.
            }
        }
    }

    /**
     * Adapts these host operations into a parameter-point menu handler, when the configured
     * selection resolver is one that can read native parameter points.
     *
     * @return a handler for {@link NativeParameterPointContextMenuBridge#install}, or null when
     *         the selection resolver has no native access and parameter-point menus therefore
     *         cannot be contributed to
     */
    public NativeParameterPointContextMenuBridge.Handler parameterPointHandler() {
        if (!(selectionResolver instanceof VerifiedObjectContextMenuNativeAccess nativeAccess)) return null;
        return NativeParameterPointContextMenuBridge.handler(this, nativeAccess);
    }

    /** Resolves the SDK-facing selection for one native menu source. */
    @FunctionalInterface
    public interface SelectionResolver {
        /**
         * @param location the menu location the host reported
         * @param source the native selection source object
         * @return the resolved selection, never null
         */
        ContextMenuSelection resolve(Location location, Object source);
    }

    /** Appends one contributed item to a transient (per-show) native menu. */
    @FunctionalInterface
    public interface NativeAppender {
        /**
         * Prepares the native menu when a contribution matches the selection.
         *
         * @param menu the menu
         * @param location the location
         */
        default void begin(final Object menu, final Location location) {}

        /**
         * @param menu the native menu being built
         * @param contribution the contribution to append
         * @param action receives the contribution's action id on activation
         */
        void append(
                Object menu,
                ContextMenuContributionDescriptor contribution,
                java.util.function.Consumer<String> action);
    }

    /** Appends one contributed item to a persistent host menu. */
    @FunctionalInterface
    public interface PersistentAppender {
        /**
         * @param menu the native menu to mutate
         * @param contribution the contribution to append
         * @param action receives the contribution's action id on activation
         * @return a registration that removes the item when disposed
         */
        Registration append(
                Object menu,
                ContextMenuContributionDescriptor contribution,
                java.util.function.Consumer<String> action);
    }

    private static final class Entry {
        private final ContextMenuContributionDescriptor contribution;
        private final MenuAction action;
        private final java.util.Map<Object, Registration> installations =
                java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());

        private Entry(final ContextMenuContributionDescriptor contribution, final MenuAction action) {
            this.contribution = contribution;
            this.action = action;
        }

        private ContextMenuContributionDescriptor contribution() {
            return contribution;
        }

        private MenuAction action() {
            return action;
        }

        private boolean isInstalled(final Object menu) {
            return installations.containsKey(menu);
        }

        private void install(final Object menu, final Registration registration) {
            final Registration previous = installations.putIfAbsent(menu, registration);
            if (previous != null) registration.close();
        }

        private void close() {
            synchronized (installations) {
                installations.values().forEach(Registration::close);
                installations.clear();
            }
        }
    }
}
