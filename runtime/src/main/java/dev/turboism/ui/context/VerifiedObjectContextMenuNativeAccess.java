package dev.turboism.ui.context;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.PlacementKind;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.ui.menu.TopMenuText;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingConstants;

/** Exact-selector adapter from Cubism menu callbacks to typed selection snapshots and native items. */
public final class VerifiedObjectContextMenuNativeAccess
        implements VerifiedObjectContextMenuHostOperations.SelectionResolver,
                VerifiedObjectContextMenuHostOperations.NativeAppender {
    private static final EditorCallSiteScope<GeneratedObjectContextMenuCallSites> CALL_SITE_SCOPE =
            new EditorCallSiteScope<>(
                    GeneratedObjectContextMenuCallSites::bind,
                    GeneratedObjectContextMenuCallSites::isClosed,
                    GeneratedObjectContextMenuCallSites::close);

    private static final String PARAMETER_GROUP_ROW = "object-context-menu.parameter.group-row.class";
    private static final String PARAMETER_GROUP_SOURCE = "object-context-menu.parameter.group-row.source";
    private static final String PARAMETER_ROW_PARAMETERS = "object-context-menu.parameter.row-parameters";
    private static final String WORKSPACE_SELECTOR = "object-context-menu.workspace.selector";
    private static final String WORKSPACE_SELECTED = "object-context-menu.workspace.selected";
    private static final String WORKSPACE_SELECTION = "object-context-menu.workspace.selection.class";
    private static final String WORKSPACE_SELECTION_SOURCE = "object-context-menu.workspace.selection-source";
    private static final String OBJECT_ID = "object-context-menu.object-id";
    private static final String PARAMETER_ID = "object-context-menu.parameter-id";
    private static final String PARAMETER_GROUP_ID = "object-context-menu.parameter-group-id";
    private static final String ID_VALUE = "object-context-menu.id-value";
    private static final String MENU_ITEM_CREATE = "object-context-menu.menu-item.create";
    private static final String MENU_APPEND = "object-context-menu.menu.append";
    private static final String WORKSPACE_MENU_APPEND = "object-context-menu.workspace.menu.append";
    private static final String SUBMENU_APPEND = "object-context-menu.submenu.append";
    private static final String MENU_SEPARATOR_CREATE = "object-context-menu.menu-separator.create";
    private static final String SUBMENU_CREATE = "object-context-menu.submenu.create";
    private static final String MENU_ITEMS = "object-context-menu.menu.items";
    private static final String MENU_ITEM_LABEL = "object-context-menu.menu-item.label";
    private static final String PARAMETER_POINT_GUID_VALUE = "object-context-menu.parameter-point.guid-value";
    private static final String MENU_COMPONENT = "object-context-menu.menu.component";
    // The native header spans six grid cells.
    private static final int WORKSPACE_PLUGIN_COLUMN = 6;
    private static final int WORKSPACE_PLUGIN_COLUMN_GAP = 8;
    private static final double WORKSPACE_PLUGIN_COLUMN_WEIGHT = 1.0;
    private static final String WORKSPACE_HEADING_UNAVAILABLE = "Workspace menu heading is unavailable.";

    private final VerifiedMemberResolver resolver;
    private final long hostGeneration;
    private final Supplier<String> documentIdentity;
    private final Supplier<Locale> locale;

    /**
     * Creates the adapter. {@code documentIdentity} is queried once per resolved selection so a
     * captured menu always carries the binding live at menu build time; a later action invoke can
     * then detect a document or model switch by comparing it against the executing binding.
     *
     * @param resolver the resolver
     * @param hostGeneration the host generation
     * @param documentIdentity the document identity
     * @param locale the locale
     */
    public VerifiedObjectContextMenuNativeAccess(
            final VerifiedMemberResolver resolver,
            final long hostGeneration,
            final Supplier<String> documentIdentity,
            final Supplier<Locale> locale) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        if (hostGeneration <= 0) throw new IllegalArgumentException("hostGeneration must be positive");
        this.hostGeneration = hostGeneration;
        this.documentIdentity = Objects.requireNonNull(documentIdentity, "documentIdentity");
        this.locale = Objects.requireNonNull(locale, "locale");
    }

    @Override
    public void begin(final Object menu, final Location location) {
        if (menu instanceof JPopupMenu popupMenu
                && (location == Location.PHYSICS_PENDULUM_TABLE || location == Location.PHYSICS_OUTPUT_TABLE)) {
            if (popupMenu.getComponentCount() > 0) {
                final JPopupMenu.Separator separator = new JPopupMenu.Separator();
                separator.putClientProperty(PhysicsTableContextMenuHook.CONTRIBUTED_ENTRY_MARKER, Boolean.TRUE);
                popupMenu.add(separator);
            }
            return;
        }
        if (location != Location.WORKSPACE_OBJECT || menu instanceof List<?>) return;
        final String title = TopMenuText.pluginOptionsLabel(locale.get());
        final Object heading = CALL_SITE_SCOPE.instantiate(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuMenuItemCreate, title, null, null);
        final Object separator = CALL_SITE_SCOPE.instantiate(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuMenuSeparatorCreate);
        appendWorkspaceHeading(menu, heading, title);
        appendWorkspaceRow(menu, separator);
    }

    @Override
    public ContextMenuSelection resolve(final Location location, final Object source) {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(source, "source");
        if (location == Location.PHYSICS_PENDULUM_TABLE || location == Location.PHYSICS_OUTPUT_TABLE) {
            if (!(source instanceof PhysicsTableMenuSource physicsSource)) {
                throw new IllegalStateException("physics table context-menu source is unsupported");
            }
            return ContextMenuSelection.forPhysicsTable(
                    hostGeneration,
                    documentIdentity.get(),
                    location,
                    physicsSource.physicsGroupId(),
                    physicsSource.selectedRowIndices());
        }
        final List<?> selected =
                switch (location) {
                    case DEFORMER_TAB, PART_TAB -> list(source, "palette selection");
                    case PARAMETER_TAB -> parameterSources(source);
                    case WORKSPACE_OBJECT -> workspaceSources(source);
                    case PHYSICS_PENDULUM_TABLE, PHYSICS_OUTPUT_TABLE ->
                        throw new IllegalStateException("unreachable physics table location");
                };
        final List<ContextMenuSelection.Item> items = new ArrayList<>(selected.size());
        for (Object value : selected) items.add(item(value));
        return new ContextMenuSelection(hostGeneration, documentIdentity.get(), location, items);
    }

    /**
     * Builds the typed parameter selection carried by a persistent parameter-point Q context.
     *
     * @param context the context
     * @return the resolved parameter point
     */
    public ContextMenuSelection resolveParameterPoint(final Object context) {
        Objects.requireNonNull(context, "context");
        final Object value = CALL_SITE_SCOPE.call(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuParameterPointGuidValue, context);
        final Object id = CALL_SITE_SCOPE.call(resolver, GeneratedObjectContextMenuCallSites::guidValue, value);
        if (!(id instanceof String text) || text.isBlank()) {
            throw new IllegalStateException("parameter-point GUID is unavailable");
        }
        return new ContextMenuSelection(
                hostGeneration,
                documentIdentity.get(),
                Location.PARAMETER_TAB,
                List.of(new ContextMenuSelection.Item(ObjectKind.PARAMETER, text)));
    }

    @Override
    public void append(
            final Object menu,
            final ContextMenuContributionDescriptor contribution,
            final java.util.function.Consumer<String> action) {
        Objects.requireNonNull(menu, "menu");
        Objects.requireNonNull(contribution, "contribution");
        Objects.requireNonNull(action, "action");
        if (menu instanceof JPopupMenu popupMenu) {
            appendSwingPopupEntry(popupMenu, contribution.entry(), contribution.placement(), action);
            return;
        }
        final Object item = nativeEntry(contribution.entry(), action);
        final PlacementKind placementKind = contribution.placement().kind();
        if (contribution.location() == Location.WORKSPACE_OBJECT
                && !(menu instanceof List<?>)
                && (placementKind == PlacementKind.FIRST || placementKind == PlacementKind.LAST)) {
            appendWorkspaceRow(menu, item);
        } else {
            place(menu, item, contribution.placement());
        }
        dev.turboism.runtime.log.RuntimeDiagnostics.info(
                "context-menu",
                "appended " + contribution.contributionId()
                        + " menu=" + menu.getClass().getName()
                        + " item=" + item.getClass().getName()
                        + " attachment=" + attachment(item));
    }

    private void appendWorkspaceRow(final Object menu, final Object item) {
        CALL_SITE_SCOPE.call(
                resolver,
                GeneratedObjectContextMenuCallSites::objectContextMenuWorkspaceMenuAppend,
                menu,
                item,
                workspaceRowConstraints());
    }

    private void appendWorkspaceHeading(final Object menu, final Object item, final String title) {
        if (!(CALL_SITE_SCOPE.call(resolver, GeneratedObjectContextMenuCallSites::objectContextMenuMenuComponent, item)
                instanceof Component component)) {
            throw new IllegalStateException(WORKSPACE_HEADING_UNAVAILABLE);
        }
        final JLabel label = new JLabel(title, SwingConstants.CENTER);
        label.setVerticalAlignment(SwingConstants.CENTER);
        label.setForeground(Color.BLACK);
        final Font font = component.getFont();
        if (font != null) label.setFont(font.deriveFont(Font.BOLD));
        final GridBagConstraints row = workspaceRowConstraints();
        row.fill = GridBagConstraints.BOTH;
        CALL_SITE_SCOPE.call(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuWorkspaceMenuAppend, menu, item, row);
        final Container popup = component.getParent();
        if (popup == null) throw new IllegalStateException(WORKSPACE_HEADING_UNAVAILABLE);
        final int index = popup.getComponentZOrder(component);
        // A label keeps the heading out of the popup's menu selection path.
        popup.remove(index);
        popup.add(label, row, index);
    }

    private static GridBagConstraints workspaceRowConstraints() {
        final GridBagConstraints row = new GridBagConstraints();
        row.gridx = WORKSPACE_PLUGIN_COLUMN;
        row.anchor = GridBagConstraints.SOUTHWEST;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.insets = new Insets(0, WORKSPACE_PLUGIN_COLUMN_GAP, 0, 0);
        row.weightx = WORKSPACE_PLUGIN_COLUMN_WEIGHT;
        return row;
    }

    /**
     * Appends to a persistent native Q menu and returns reversible Swing removal.
     *
     * @param menu the menu
     * @param contribution the contribution
     * @param action the action
     * @return the append persistent
     */
    public dev.turboism.sdk.plugin.Registration appendPersistent(
            final Object menu,
            final ContextMenuContributionDescriptor contribution,
            final java.util.function.Consumer<String> action) {
        final Object item = nativeEntry(contribution.entry(), action);
        place(menu, item, contribution.placement());
        final Object component = CALL_SITE_SCOPE.call(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuMenuComponent, item);
        if (!(component instanceof java.awt.Component awt)) {
            throw new IllegalStateException("persistent context-menu component is unavailable");
        }
        final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
        return () -> {
            if (!closed.compareAndSet(false, true)) return;
            final java.awt.Container parent = awt.getParent();
            if (parent != null) {
                parent.remove(awt);
                parent.revalidate();
                parent.repaint();
            }
        };
    }

    private String attachment(final Object item) {
        try {
            final Object component = CALL_SITE_SCOPE.call(
                    resolver, GeneratedObjectContextMenuCallSites::objectContextMenuMenuComponent, item);
            final java.awt.Container parent = component instanceof java.awt.Component awt ? awt.getParent() : null;
            return "component="
                    + (component == null ? "null" : component.getClass().getName())
                    + " parent=" + (parent == null ? "null" : parent.getClass().getName())
                    + " popupComponents=" + (parent == null ? -1 : parent.getComponentCount());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return "unavailable:" + failure.getClass().getSimpleName();
        }
    }

    private static void appendSwingPopupEntry(
            final JPopupMenu popupMenu,
            final dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuEntry entry,
            final dev.turboism.sdk.ui.context.ContextMenuRegistry.Placement placement,
            final java.util.function.Consumer<String> action) {
        final JComponent swingEntry = swingEntry(entry, action);
        swingEntry.putClientProperty(PhysicsTableContextMenuHook.CONTRIBUTED_ENTRY_MARKER, Boolean.TRUE);
        switch (placement.kind()) {
            case FIRST -> popupMenu.insert(swingEntry, 0);
            case LAST -> popupMenu.add(swingEntry);
            case BEFORE, AFTER -> {
                final int anchor = swingAnchorIndex(popupMenu, placement.anchorId());
                if (anchor < 0) {
                    popupMenu.add(swingEntry);
                } else {
                    final int targetIndex = placement.kind() == PlacementKind.BEFORE ? anchor : anchor + 1;
                    popupMenu.insert(swingEntry, targetIndex);
                }
            }
        }
    }

    private static JComponent swingEntry(
            final dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuEntry entry,
            final java.util.function.Consumer<String> action) {
        return switch (entry.kind()) {
            case ITEM -> {
                final JMenuItem menuItem = new JMenuItem(entry.label());
                menuItem.addActionListener(ignored -> action.accept(entry.actionId()));
                yield menuItem;
            }
            case SEPARATOR -> new JPopupMenu.Separator();
            case SUBMENU -> {
                final JMenu submenu = new JMenu(entry.label());
                for (final var child : entry.children()) {
                    submenu.add(swingEntry(child, action));
                }
                yield submenu;
            }
        };
    }

    private static int swingAnchorIndex(final JPopupMenu popupMenu, final String anchorId) {
        for (int index = 0; index < popupMenu.getComponentCount(); index++) {
            final Component child = popupMenu.getComponent(index);
            if (child instanceof JMenuItem item && anchorId.equals(item.getText())) {
                return index;
            }
        }
        return -1;
    }

    private Object nativeEntry(
            final dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuEntry entry,
            final java.util.function.Consumer<String> action) {
        return switch (entry.kind()) {
            case ITEM -> {
                final Object callback =
                        resolver.createFunctionalConstructorArgumentProxy(MENU_ITEM_CREATE, 2, ignored -> {
                            action.accept(entry.actionId());
                            return kotlinUnit();
                        });
                yield CALL_SITE_SCOPE.instantiate(
                        resolver,
                        GeneratedObjectContextMenuCallSites::objectContextMenuMenuItemCreate,
                        entry.label(),
                        null,
                        callback);
            }
            case SEPARATOR ->
                CALL_SITE_SCOPE.instantiate(
                        resolver, GeneratedObjectContextMenuCallSites::objectContextMenuMenuSeparatorCreate);
            case SUBMENU -> {
                final Object submenu = CALL_SITE_SCOPE.instantiate(
                        resolver, GeneratedObjectContextMenuCallSites::objectContextMenuSubmenuCreate, entry.label());
                final List<Object> children = new ArrayList<>();
                for (var child : entry.children()) {
                    placeInList(children, nativeEntry(child, action), child.placement());
                }
                for (Object child : children)
                    CALL_SITE_SCOPE.call(
                            resolver,
                            GeneratedObjectContextMenuCallSites::objectContextMenuSubmenuAppend,
                            submenu,
                            child);
                yield submenu;
            }
        };
    }

    private void place(
            final Object menu,
            final Object item,
            final dev.turboism.sdk.ui.context.ContextMenuRegistry.Placement placement) {
        if (menu instanceof List<?> raw) {
            // instanceof List<?> verifies the host menu list before inserting the item.
            @SuppressWarnings("unchecked")
            final List<Object> items = (List<Object>) raw;
            placeInList(items, item, placement);
            return;
        }
        if (placement.kind() == dev.turboism.sdk.ui.context.ContextMenuRegistry.PlacementKind.FIRST
                || placement.kind() == dev.turboism.sdk.ui.context.ContextMenuRegistry.PlacementKind.LAST) {
            CALL_SITE_SCOPE.call(
                    resolver, GeneratedObjectContextMenuCallSites::objectContextMenuMenuAppend, menu, item);
            return;
        }
        final Object value =
                CALL_SITE_SCOPE.call(resolver, GeneratedObjectContextMenuCallSites::objectContextMenuMenuItems, menu);
        if (!(value instanceof List<?> raw)) {
            throw new IllegalStateException("context-menu items are unavailable");
        }
        // Verified host menu backing list is narrowed to mutable List<Object>.
        @SuppressWarnings("unchecked")
        final List<Object> items = (List<Object>) raw;
        placeInList(items, item, placement);
    }

    private void placeInList(
            final List<Object> items,
            final Object item,
            final dev.turboism.sdk.ui.context.ContextMenuRegistry.Placement placement) {
        switch (placement.kind()) {
            case FIRST -> items.add(0, item);
            case LAST -> items.add(item);
            case BEFORE, AFTER -> {
                final int anchor = anchorIndex(items, placement.anchorId());
                if (anchor < 0) {
                    throw new IllegalStateException("context-menu placement anchor is unavailable");
                }
                items.add(
                        placement.kind() == dev.turboism.sdk.ui.context.ContextMenuRegistry.PlacementKind.BEFORE
                                ? anchor
                                : anchor + 1,
                        item);
            }
        }
    }

    private int anchorIndex(final List<Object> items, final String anchorId) {
        for (int index = 0; index < items.size(); index++) {
            final Object label = CALL_SITE_SCOPE.call(
                    resolver, GeneratedObjectContextMenuCallSites::objectContextMenuMenuItemLabel, items.get(index));
            if (anchorId.equals(label)) return index;
        }
        return -1;
    }

    private List<?> parameterSources(final Object row) {
        if (CALL_SITE_SCOPE.matchesType(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuParameterGroupRowClass, row)) {
            return List.of(Objects.requireNonNull(
                    CALL_SITE_SCOPE.call(
                            resolver,
                            GeneratedObjectContextMenuCallSites::objectContextMenuParameterGroupRowSource,
                            row),
                    "parameter group"));
        }
        return list(
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedObjectContextMenuCallSites::objectContextMenuParameterRowParameters, row),
                "parameter row sources");
    }

    private List<?> workspaceSources(final Object source) {
        final Object selector = CALL_SITE_SCOPE.call(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuWorkspaceSelector, source);
        final List<?> selected = list(
                CALL_SITE_SCOPE.call(
                        resolver, GeneratedObjectContextMenuCallSites::objectContextMenuWorkspaceSelected, selector),
                "workspace selections");
        final List<Object> values = new ArrayList<>(selected.size());
        for (Object selection : selected) {
            if (!CALL_SITE_SCOPE.matchesType(
                    resolver,
                    GeneratedObjectContextMenuCallSites::objectContextMenuWorkspaceSelectionClass,
                    selection)) {
                throw new IllegalStateException("workspace selection type is unsupported");
            }
            values.add(Objects.requireNonNull(
                    CALL_SITE_SCOPE.call(
                            resolver,
                            GeneratedObjectContextMenuCallSites::objectContextMenuWorkspaceSelectionSource,
                            selection),
                    "workspace selection source"));
        }
        return values;
    }

    private ContextMenuSelection.Item item(final Object source) {
        final ObjectKind kind;
        final Object id;
        if (CALL_SITE_SCOPE.matchesType(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuWarpClass, source)) {
            kind = ObjectKind.WARP_DEFORMER;
            id = CALL_SITE_SCOPE.call(resolver, GeneratedObjectContextMenuCallSites::objectContextMenuObjectId, source);
        } else if (CALL_SITE_SCOPE.matchesType(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuRotationClass, source)) {
            kind = ObjectKind.ROTATION_DEFORMER;
            id = CALL_SITE_SCOPE.call(resolver, GeneratedObjectContextMenuCallSites::objectContextMenuObjectId, source);
        } else if (CALL_SITE_SCOPE.matchesType(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuArtMeshClass, source)) {
            kind = ObjectKind.ART_MESH;
            id = CALL_SITE_SCOPE.call(resolver, GeneratedObjectContextMenuCallSites::objectContextMenuObjectId, source);
        } else if (CALL_SITE_SCOPE.matchesType(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuPartClass, source)) {
            kind = ObjectKind.PART;
            id = CALL_SITE_SCOPE.call(resolver, GeneratedObjectContextMenuCallSites::objectContextMenuObjectId, source);
        } else if (CALL_SITE_SCOPE.matchesType(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuGlueClass, source)) {
            kind = ObjectKind.GLUE;
            id = CALL_SITE_SCOPE.call(resolver, GeneratedObjectContextMenuCallSites::objectContextMenuObjectId, source);
        } else if (CALL_SITE_SCOPE.matchesType(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuParameterClass, source)) {
            kind = ObjectKind.PARAMETER;
            id = CALL_SITE_SCOPE.call(
                    resolver, GeneratedObjectContextMenuCallSites::objectContextMenuParameterId, source);
        } else if (CALL_SITE_SCOPE.matchesType(
                resolver, GeneratedObjectContextMenuCallSites::objectContextMenuParameterGroupClass, source)) {
            kind = ObjectKind.PARAMETER_FOLDER;
            id = CALL_SITE_SCOPE.call(
                    resolver, GeneratedObjectContextMenuCallSites::objectContextMenuParameterGroupId, source);
        } else {
            throw new IllegalStateException("context-menu object type is unsupported");
        }
        final Object value =
                CALL_SITE_SCOPE.call(resolver, GeneratedObjectContextMenuCallSites::objectContextMenuIdValue, id);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalStateException("context-menu object ID is unavailable");
        }
        return new ContextMenuSelection.Item(kind, text);
    }

    private Object kotlinUnit() {
        return HostKotlinInterop.kotlinUnitOrNull(resolver.hostClassLoader());
    }

    private static List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> list)) throw new IllegalStateException(label + " are unavailable");
        return List.copyOf(list);
    }
}
