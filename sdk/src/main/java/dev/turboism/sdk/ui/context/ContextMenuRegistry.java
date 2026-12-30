package dev.turboism.sdk.ui.context;

import dev.turboism.sdk.permission.RequiresPermission;
import dev.turboism.sdk.plugin.Registration;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Registry for plugin-contributed Cubism context-menu entries.
 *
 * <p>Contributions are declarative: a plugin describes where an entry belongs and which action it
 * invokes, and the runtime owns attachment, ordering, reconciliation and removal. Plugins never
 * touch host menu widgets.</p>
 *
 * <p>A contribution is validated when it is constructed, not when the menu opens, so an entry that
 * is impossible for its location fails at registration rather than silently never appearing.</p>
 */
@RequiresPermission("turboism.ui.context-menu.contribute")
public interface ContextMenuRegistry {

    /**
     * Contributes one context-menu entry.
     *
     * @param contribution the entry to attach
     * @return a registration whose closure removes the entry; closing it is the only supported
     *     way to withdraw a contribution, and plugin disable closes it automatically
     */
    Registration contribute(ContextMenuContribution contribution);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static ContextMenuRegistry unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: unsupported calls throw a stable {@link UnsupportedOperationException}. */
    enum Unavailable implements ContextMenuRegistry {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration contribute(final ContextMenuContribution contribution) {
            Objects.requireNonNull(contribution, "contribution");
            throw new UnsupportedOperationException("contextMenu registry is not available");
        }
    }

    /** Host menu a contribution attaches to, and the object kinds that menu can carry. */
    enum Location {
        /** Deformer tab option. */
        DEFORMER_TAB(EnumSet.of(ObjectKind.WARP_DEFORMER, ObjectKind.ROTATION_DEFORMER, ObjectKind.ART_MESH)),
        /** Parameter tab option. */
        PARAMETER_TAB(EnumSet.of(ObjectKind.PARAMETER, ObjectKind.PARAMETER_FOLDER)),
        /** Part tab option. */
        PART_TAB(EnumSet.of(
                ObjectKind.PART,
                ObjectKind.PART_FOLDER,
                ObjectKind.GLUE,
                ObjectKind.WARP_DEFORMER,
                ObjectKind.ROTATION_DEFORMER,
                ObjectKind.ART_MESH)),
        /** Workspace object option. */
        WORKSPACE_OBJECT(EnumSet.allOf(ObjectKind.class)),
        /** Physics Settings pendulum table option. */
        PHYSICS_PENDULUM_TABLE(EnumSet.of(ObjectKind.PHYSICS_PENDULUM_ROW)),
        /** Physics Settings output table option. */
        PHYSICS_OUTPUT_TABLE(EnumSet.of(ObjectKind.PHYSICS_OUTPUT_ROW));

        private final Set<ObjectKind> supportedKinds;

        Location(final Set<ObjectKind> supportedKinds) {
            this.supportedKinds = Set.copyOf(supportedKinds);
        }

        /**
         * Returns the object kinds this location's menu can select.
         *
         * @return an immutable set; a selection contribution naming any other kind is rejected
         */
        public Set<ObjectKind> supportedKinds() {
            return supportedKinds;
        }

        static Location legacy(final String context) {
            return switch (Objects.requireNonNull(context, "context").trim().toLowerCase()) {
                case "deformer" -> DEFORMER_TAB;
                case "parameter" -> PARAMETER_TAB;
                case "part", "parts" -> PART_TAB;
                case "workspace" -> WORKSPACE_OBJECT;
                case "physics-pendulum-table", "physics_pendulum_table" -> PHYSICS_PENDULUM_TABLE;
                case "physics-output-table", "physics_output_table" -> PHYSICS_OUTPUT_TABLE;
                default -> throw new IllegalArgumentException("unsupported context-menu location: " + context);
            };
        }

        String context() {
            return switch (this) {
                case DEFORMER_TAB -> "deformer";
                case PARAMETER_TAB -> "parameter";
                case PART_TAB -> "part";
                case WORKSPACE_OBJECT -> "workspace";
                case PHYSICS_PENDULUM_TABLE -> "physics-pendulum-table";
                case PHYSICS_OUTPUT_TABLE -> "physics-output-table";
            };
        }
    }

    /** Category of model object a context-menu selection can contain. */
    enum ObjectKind {
        /** Warp deformer option. */
        WARP_DEFORMER,
        /** Rotation deformer option. */
        ROTATION_DEFORMER,
        /** Art mesh option. */
        ART_MESH,
        /** Part option. */
        PART,
        /** Part folder option. */
        PART_FOLDER,
        /** Glue option. */
        GLUE,
        /** Parameter option. */
        PARAMETER,
        /** Parameter folder option. */
        PARAMETER_FOLDER,
        /** Physics Settings pendulum table row option. */
        PHYSICS_PENDULUM_ROW,
        /** Physics Settings output table row option. */
        PHYSICS_OUTPUT_ROW
    }

    /** Kind of a single menu entry. */
    enum EntryKind {
        /** A clickable entry bound to an action. */
        ITEM,
        /** A visual divider carrying no label or action. */
        SEPARATOR,
        /** A nested menu carrying children and no action of its own. */
        SUBMENU
    }

    /** How an entry is positioned relative to the host menu's existing entries. */
    enum PlacementKind {
        /** Before every existing entry. */
        FIRST,
        /** After every existing entry. */
        LAST,
        /** Immediately before the anchor entry. */
        BEFORE,
        /** Immediately after the anchor entry. */
        AFTER
    }

    /**
     * Where an entry sits in its host menu.
     *
     * @param kind absolute or anchor-relative placement
     * @param anchorId the entry to anchor against, empty for absolute placement
     */
    record Placement(PlacementKind kind, String anchorId) {
        /**
         * Validates that the anchor matches the placement kind.
         *
         * @throws IllegalArgumentException when a relative placement has no anchor, or an
         *     absolute placement supplies one
         * @param kind the kind
         * @param anchorId the anchor ID
         */
        public Placement {
            kind = Objects.requireNonNull(kind, "kind");
            anchorId = anchorId == null ? "" : anchorId.trim();
            if ((kind == PlacementKind.BEFORE || kind == PlacementKind.AFTER) && anchorId.isEmpty()) {
                throw new IllegalArgumentException("anchorId is required for relative placement");
            }
            if ((kind == PlacementKind.FIRST || kind == PlacementKind.LAST) && !anchorId.isEmpty()) {
                throw new IllegalArgumentException("anchorId is not valid for absolute placement");
            }
        }

        /**
         * Places the entry before every existing entry.
         *
         * @return an absolute first placement
         */
        public static Placement first() {
            return new Placement(PlacementKind.FIRST, "");
        }

        /**
         * Places the entry after every existing entry.
         *
         * @return an absolute last placement
         */
        public static Placement last() {
            return new Placement(PlacementKind.LAST, "");
        }

        /**
         * Places the entry immediately before an anchor.
         *
         * @param anchorId the entry to anchor against
         * @return a relative placement
         */
        public static Placement before(final String anchorId) {
            return new Placement(PlacementKind.BEFORE, anchorId);
        }

        /**
         * Places the entry immediately after an anchor.
         *
         * @param anchorId the entry to anchor against
         * @return a relative placement
         */
        public static Placement after(final String anchorId) {
            return new Placement(PlacementKind.AFTER, anchorId);
        }
    }

    /**
     * One entry in a contributed context menu.
     *
     * @param kind item, separator or submenu
     * @param id plugin-scoped entry identity
     * @param label display text, empty for separators
     * @param actionId action invoked on click, empty for separators and submenus
     * @param children nested entries, non-empty only for submenus
     * @param placement position within the host menu
     */
    record ContextMenuEntry(
            EntryKind kind,
            String id,
            String label,
            String actionId,
            List<ContextMenuEntry> children,
            Placement placement) {
        /**
         * Creates a new {@code ContextMenuEntry} instance.
         *
         * @param kind the kind
         * @param id the ID
         * @param label the label
         * @param actionId the action ID
         * @param children the children
         * @param placement the placement
         */
        public ContextMenuEntry {
            kind = Objects.requireNonNull(kind, "kind");
            id = ContextMenuContracts.requireText(id, "id");
            label = label == null ? "" : label;
            actionId = actionId == null ? "" : actionId;
            children = List.copyOf(Objects.requireNonNull(children, "children"));
            placement = Objects.requireNonNull(placement, "placement");
            switch (kind) {
                case ITEM -> {
                    ContextMenuContracts.requireText(label, "label");
                    ContextMenuContracts.requireText(actionId, "actionId");
                    if (!children.isEmpty()) throw new IllegalArgumentException("items cannot have children");
                }
                case SEPARATOR -> {
                    if (!label.isEmpty() || !actionId.isEmpty() || !children.isEmpty()) {
                        throw new IllegalArgumentException("separators cannot have content");
                    }
                }
                case SUBMENU -> {
                    ContextMenuContracts.requireText(label, "label");
                    if (!actionId.isEmpty()) throw new IllegalArgumentException("submenus cannot have actions");
                    if (children.isEmpty()) throw new IllegalArgumentException("submenus must have children");
                }
            }
        }

        /**
         * Creates a clickable entry placed last.
         *
         * @param id plugin-scoped entry identity
         * @param label display text
         * @param actionId action invoked on click
         * @return the entry
         */
        public static ContextMenuEntry item(final String id, final String label, final String actionId) {
            return item(id, label, actionId, Placement.last());
        }

        /**
         * Creates a clickable entry at an explicit position.
         *
         * @param id plugin-scoped entry identity
         * @param label display text
         * @param actionId action invoked on click
         * @param placement position within the host menu
         * @return the entry
         */
        public static ContextMenuEntry item(
                final String id, final String label, final String actionId, final Placement placement) {
            return new ContextMenuEntry(EntryKind.ITEM, id, label, actionId, List.of(), placement);
        }

        /**
         * Creates a divider placed last.
         *
         * @param id plugin-scoped entry identity
         * @return the separator
         */
        public static ContextMenuEntry separator(final String id) {
            return separator(id, Placement.last());
        }

        /**
         * Creates a divider at an explicit position.
         *
         * @param id plugin-scoped entry identity
         * @param placement position within the host menu
         * @return the separator
         */
        public static ContextMenuEntry separator(final String id, final Placement placement) {
            return new ContextMenuEntry(EntryKind.SEPARATOR, id, "", "", List.of(), placement);
        }

        /**
         * Creates a nested menu placed last.
         *
         * @param id plugin-scoped entry identity
         * @param label display text
         * @param children nested entries, must not be empty
         * @return the submenu
         */
        public static ContextMenuEntry submenu(
                final String id, final String label, final List<ContextMenuEntry> children) {
            return submenu(id, label, children, Placement.last());
        }

        /**
         * Creates a nested menu at an explicit position.
         *
         * @param id plugin-scoped entry identity
         * @param label display text
         * @param children nested entries, must not be empty
         * @param placement position within the host menu
         * @return the submenu
         */
        public static ContextMenuEntry submenu(
                final String id, final String label, final List<ContextMenuEntry> children, final Placement placement) {
            return new ContextMenuEntry(EntryKind.SUBMENU, id, label, "", children, placement);
        }
    }

    /**
     * One validated context-menu entry descriptor.
     *
     * @param id the ID
     * @param actionId the action ID
     * @param label the label
     * @param icon the icon
     * @param context the context
     * @param location the location
     * @param objectKinds the object kinds
     * @param priority the priority
     * @param target the target
     * @param operation the operation
     * @param entry the entry
     * @param placement the placement
     * @param visibleWhen the visible when
     */
    record ContextMenuContribution(
            String id,
            String actionId,
            String label,
            String icon,
            String context,
            Location location,
            Set<ObjectKind> objectKinds,
            int priority,
            Target target,
            Operation operation,
            ContextMenuEntry entry,
            Placement placement,
            Predicate<ContextMenuSelection> visibleWhen) {
        /**
         * Creates a new {@code ContextMenuContribution} instance.
         *
         * @param id the ID
         * @param actionId the action ID
         * @param label the label
         * @param icon the icon
         * @param context the context
         * @param location the location
         * @param objectKinds the object kinds
         * @param priority the priority
         * @param target the target
         * @param operation the operation
         * @param entry the entry
         * @param placement the placement
         * @param visibleWhen the visible when
         */
        public ContextMenuContribution {
            id = ContextMenuContracts.requireText(id, "id");
            actionId = ContextMenuContracts.requireText(actionId, "actionId");
            label = ContextMenuContracts.requireText(label, "label");
            context = ContextMenuContracts.requireText(context, "context");
            location = Objects.requireNonNull(location, "location");
            objectKinds = Set.copyOf(Objects.requireNonNull(objectKinds, "objectKinds"));
            target = Objects.requireNonNull(target, "target");
            operation = Objects.requireNonNull(operation, "operation");
            entry = Objects.requireNonNull(entry, "entry");
            placement = Objects.requireNonNull(placement, "placement");
            if (target == Target.SELECTION) {
                if (operation != Operation.ACTION) {
                    throw new IllegalArgumentException("selection context menus require ACTION");
                }
                if (objectKinds.isEmpty()) {
                    throw new IllegalArgumentException("objectKinds must not be empty");
                }
                if (!location.supportedKinds().containsAll(objectKinds)) {
                    throw new IllegalArgumentException("objectKinds are not valid for " + location);
                }
            }
        }

        /**
         * Creates a new {@code ContextMenuContribution} instance.
         *
         * @param id the ID
         * @param actionId the action ID
         * @param label the label
         * @param icon the icon
         * @param location the location
         * @param objectKinds the object kinds
         * @param priority the priority
         */
        public ContextMenuContribution(
                final String id,
                final String actionId,
                final String label,
                final String icon,
                final Location location,
                final Set<ObjectKind> objectKinds,
                final int priority) {
            this(
                    id,
                    actionId,
                    label,
                    icon,
                    location.context(),
                    location,
                    objectKinds,
                    priority,
                    Target.SELECTION,
                    Operation.ACTION,
                    ContextMenuEntry.item(id, label, actionId),
                    Placement.last(),
                    null);
        }

        /**
         * Creates a new {@code ContextMenuContribution} instance.
         *
         * @param id the ID
         * @param actionId the action ID
         * @param label the label
         * @param icon the icon
         * @param location the location
         * @param objectKinds the object kinds
         * @param priority the priority
         * @param visibleWhen the visible when
         */
        public ContextMenuContribution(
                final String id,
                final String actionId,
                final String label,
                final String icon,
                final Location location,
                final Set<ObjectKind> objectKinds,
                final int priority,
                final Predicate<ContextMenuSelection> visibleWhen) {
            this(
                    id,
                    actionId,
                    label,
                    icon,
                    location.context(),
                    location,
                    objectKinds,
                    priority,
                    Target.SELECTION,
                    Operation.ACTION,
                    ContextMenuEntry.item(id, label, actionId),
                    Placement.last(),
                    visibleWhen);
        }

        /**
         * Creates a new {@code ContextMenuContribution} instance.
         *
         * @param id the ID
         * @param location the location
         * @param objectKinds the object kinds
         * @param priority the priority
         * @param entry the entry
         */
        public ContextMenuContribution(
                final String id,
                final Location location,
                final Set<ObjectKind> objectKinds,
                final int priority,
                final ContextMenuEntry entry) {
            this(
                    id,
                    firstActionId(entry),
                    entry.label().isBlank() ? id : entry.label(),
                    null,
                    location.context(),
                    location,
                    objectKinds,
                    priority,
                    Target.SELECTION,
                    Operation.ACTION,
                    entry,
                    entry.placement(),
                    null);
        }

        /**
         * Creates a new {@code ContextMenuContribution} instance.
         *
         * @param id the ID
         * @param actionId the action ID
         * @param label the label
         * @param icon the icon
         * @param context the context
         * @param location the location
         * @param objectKinds the object kinds
         * @param priority the priority
         * @param target the target
         * @param operation the operation
         * @param entry the entry
         * @param placement the placement
         */
        public ContextMenuContribution(
                final String id,
                final String actionId,
                final String label,
                final String icon,
                final String context,
                final Location location,
                final Set<ObjectKind> objectKinds,
                final int priority,
                final Target target,
                final Operation operation,
                final ContextMenuEntry entry,
                final Placement placement) {
            this(
                    id,
                    actionId,
                    label,
                    icon,
                    context,
                    location,
                    objectKinds,
                    priority,
                    target,
                    operation,
                    entry,
                    placement,
                    null);
        }

        /**
         * Compatibility constructor for the earlier context-string Preview shape.
         *
         * @param id the ID
         * @param label the label
         * @param icon the icon
         * @param context the context
         * @param priority the priority
         */
        public ContextMenuContribution(
                final String id, final String label, final String icon, final String context, final int priority) {
            this(id, label, icon, context, priority, Target.SELECTION, Operation.ACTION);
        }

        /**
         * Compatibility constructor retained for panel-tab host contributions.
         *
         * @param id the ID
         * @param label the label
         * @param icon the icon
         * @param context the context
         * @param priority the priority
         * @param target the target
         * @param operation the operation
         */
        public ContextMenuContribution(
                final String id,
                final String label,
                final String icon,
                final String context,
                final int priority,
                final Target target,
                final Operation operation) {
            this(
                    id,
                    id,
                    label,
                    icon,
                    context,
                    target == Target.SELECTION ? Location.legacy(context) : Location.WORKSPACE_OBJECT,
                    target == Target.SELECTION ? Location.legacy(context).supportedKinds() : Set.of(),
                    priority,
                    target,
                    operation,
                    ContextMenuEntry.item(id, label, id),
                    Placement.last(),
                    null);
        }

        private static String firstActionId(final ContextMenuEntry entry) {
            Objects.requireNonNull(entry, "entry");
            if (entry.kind() == EntryKind.ITEM) return entry.actionId();
            for (ContextMenuEntry child : entry.children()) {
                final String actionId = firstActionId(child);
                if (!actionId.startsWith(ContextMenuContracts.SYNTHETIC_ACTION_PREFIX)) return actionId;
            }
            return ContextMenuContracts.SYNTHETIC_ACTION_PREFIX + entry.id();
        }
    }

    /** What a contributed entry operates on: the current selection or the panel tab itself. */
    enum Target {
        /** Selection option. */
        SELECTION,
        /** Panel tab option. */
        PANEL_TAB
    }

    /** What a contributed entry does: invoke a registered action or toggle the panel's floating state. */
    enum Operation {
        /** Action option. */
        ACTION,
        /** Toggle panel floating option. */
        TOGGLE_PANEL_FLOATING
    }
}
