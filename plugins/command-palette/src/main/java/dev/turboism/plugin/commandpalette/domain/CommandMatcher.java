package dev.turboism.plugin.commandpalette.domain;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.ui.workspace.WorkspaceId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Fuzzy query matching for the command palette.
 *
 * <p>The query and each candidate are normalized before comparison: case is folded with
 * {@link Locale#ROOT}, separator characters ({@code . _ -} and whitespace) are dropped, and
 * full-width ASCII letters are folded to their ASCII form, so {@code "newmodel"},
 * {@code "New Model"} and {@code "new.model"} all resolve to the same normalized text.
 * A candidate matches when the normalized query is a subsequence of the normalized field;
 * hits are reported as indices into the original (un-normalized) field text so the renderer
 * can highlight the characters the user actually sees.
 *
 * <p>Model-entity prefix filters ({@code @}, {@code @mesh}, {@code @def}, {@code @part},
 * {@code @param}) restrict matching to {@link Kind#MODEL_ENTITY} entries of the corresponding
 * {@link EntityKind}.
 */
public final class CommandMatcher {

    private CommandMatcher() {}

    /** The execution path a palette row dispatches to. */
    public enum Kind {
        /** A parameterless host menu command executed via {@code EditorCommandService}. */
        COMMAND,
        /** A plugin-registered action invoked via {@code ActionCatalogService}. */
        ACTION,
        /** A recently opened Cubism project opened via {@code RecentFileService}. */
        PROJECT,
        /** An active model entity selected via {@code ModelSelectionService}. */
        MODEL_ENTITY,
        /** A Cubism workspace switch or default-layout action via {@code WorkspaceService}. */
        WORKSPACE
    }

    /** Sub-category of a {@link Kind#WORKSPACE} palette row. */
    public enum WorkspaceActionKind {
        /** Switches to a named workspace layout. */
        SWITCH,
        /** Saves the current layout as the default for the active workspace. */
        UPDATE_DEFAULT,
        /** Restores the active workspace to its stored default layout. */
        RESET_DEFAULT
    }

    /** Sub-category of a {@link Kind#MODEL_ENTITY} palette row. */
    public enum EntityKind {
        /** An ArtMesh object in the active model. */
        ART_MESH,
        /** A WarpDeformer object in the active model. */
        WARP_DEFORMER,
        /** A RotationDeformer object in the active model. */
        ROTATION_DEFORMER,
        /** A Part container in the active model. */
        PART,
        /** A Parameter in the active model. */
        PARAMETER;

        static EntityKind fromModelObjectKind(final ModelObjectKind kind) {
            return switch (kind) {
                case ART_MESH -> ART_MESH;
                case WARP_DEFORMER -> WARP_DEFORMER;
                case ROTATION_DEFORMER -> ROTATION_DEFORMER;
                case PART -> PART;
                case GLUE, ART_PATH, ALIAS -> null;
            };
        }
    }

    /** Prefix used for {@link Kind#PROJECT} entry identifiers to prevent collisions with commands and actions. */
    public static final String PROJECT_ID_PREFIX = "project:";

    /** Prefix used for {@link Kind#MODEL_ENTITY} entry identifiers to prevent collisions with other entry kinds. */
    public static final String ENTITY_ID_PREFIX = "entity:";

    /** Prefix used for {@link Kind#WORKSPACE} entry identifiers to prevent collisions with other entry kinds. */
    public static final String WORKSPACE_ID_PREFIX = "workspace:";

    private static final Set<EntityKind> ALL_ENTITY_KINDS = EnumSet.allOf(EntityKind.class);

    /** Shared empty hit-index array to avoid per-match allocations. */
    private static final int[] NO_HITS = new int[0];

    /**
     * Precomputed normalized characters and original-index mapping for one searchable text field.
     * Computed once at {@link Entry} construction so per-keystroke matching performs zero
     * allocations on non-matching entries.
     */
    public static final class NormalizedText {
        private static final char[] EMPTY_CHARS = new char[0];
        private static final int[] EMPTY_INTS = new int[0];
        static final NormalizedText EMPTY = new NormalizedText(EMPTY_CHARS, EMPTY_INTS, 0);

        private final char[] chars;
        private final int[] originMap;
        private final int originalLength;

        private NormalizedText(final char[] chars, final int[] originMap, final int originalLength) {
            this.chars = chars;
            this.originMap = originMap;
            this.originalLength = originalLength;
        }

        static NormalizedText of(final String text) {
            if (text == null || text.isEmpty()) {
                return EMPTY;
            }
            final int length = text.length();
            final char[] normalized = new char[length];
            final int[] origin = new int[length];
            int kept = 0;
            for (int index = 0; index < length; index++) {
                final char character = text.charAt(index);
                if (!CommandQueryParser.isSeparator(character)) {
                    normalized[kept] = CommandQueryParser.normalizeChar(character);
                    origin[kept] = index;
                    kept++;
                }
            }
            if (kept == 0) {
                return new NormalizedText(EMPTY_CHARS, EMPTY_INTS, length);
            }
            if (kept == length) {
                return new NormalizedText(normalized, origin, length);
            }
            return new NormalizedText(
                    java.util.Arrays.copyOf(normalized, kept), java.util.Arrays.copyOf(origin, kept), length);
        }

        char[] chars() {
            return chars;
        }

        int[] originMap() {
            return originMap;
        }

        int originalLength() {
            return originalLength;
        }
    }

    /**
     * One palette row: its stable identifier and display name, plus the dispatch payload
     * implied by {@link #kind()} — {@link #command()} for a {@link Kind#COMMAND} row,
     * {@link #pluginId()} for the owner of a {@link Kind#ACTION} row (whose {@link #id()}
     * is the action id), {@link #recentFileId()} and optional {@link #path()} for a
     * {@link Kind#PROJECT} row, or {@link #entityKind()} + {@link #objectReference()} /
     * {@link #parameterId()} for a {@link Kind#MODEL_ENTITY} row — and an optional declared
     * keyboard {@link #shortcut()} or badge. Unused payload slots are {@code null}.
     */
    public static final class Entry {

        private final Kind kind;
        private final String id;
        private final String name;
        private final EditorCommand command;
        private final String pluginId;
        private final String shortcut;
        private final RecentFileId recentFileId;
        private final String path;
        private final EntityKind entityKind;
        private final ModelObjectReference objectReference;
        private final ParameterId parameterId;
        private final String entityRawId;
        private final WorkspaceActionKind workspaceActionKind;
        private final WorkspaceId workspaceId;
        private final boolean activeWorkspace;
        private final String secondaryText;
        private final NormalizedText indexedName;
        private final NormalizedText indexedSecondary;

        /**
         * Creates a new {@code Entry} instance.
         *
         * @param kind the kind
         * @param id the id
         * @param name the name
         * @param command the command
         * @param pluginId the plugin id
         * @param shortcut the shortcut
         * @param recentFileId the recent file id
         * @param path the path
         * @param entityKind the entity kind
         * @param objectReference the object reference
         * @param parameterId the parameter id
         * @param entityRawId the entity raw id
         * @param workspaceActionKind the workspace action kind when {@code kind == WORKSPACE}
         * @param workspaceId the target workspace id when {@code workspaceActionKind == SWITCH}
         * @param activeWorkspace whether this workspace row represents the currently active workspace
         */
        public Entry(
                final Kind kind,
                final String id,
                final String name,
                final EditorCommand command,
                final String pluginId,
                final String shortcut,
                final RecentFileId recentFileId,
                final String path,
                final EntityKind entityKind,
                final ModelObjectReference objectReference,
                final ParameterId parameterId,
                final String entityRawId,
                final WorkspaceActionKind workspaceActionKind,
                final WorkspaceId workspaceId,
                final boolean activeWorkspace) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.id = Objects.requireNonNull(id, "id");
            this.name = Objects.requireNonNull(name, "name");
            switch (kind) {
                case COMMAND -> Objects.requireNonNull(command, "command");
                case ACTION -> Objects.requireNonNull(pluginId, "pluginId");
                case PROJECT -> Objects.requireNonNull(recentFileId, "recentFileId");
                case MODEL_ENTITY -> {
                    Objects.requireNonNull(entityKind, "entityKind");
                    if (entityKind == EntityKind.PARAMETER) {
                        Objects.requireNonNull(parameterId, "parameterId");
                    } else {
                        Objects.requireNonNull(objectReference, "objectReference");
                    }
                }
                case WORKSPACE -> {
                    Objects.requireNonNull(workspaceActionKind, "workspaceActionKind");
                    if (workspaceActionKind == WorkspaceActionKind.SWITCH) {
                        Objects.requireNonNull(workspaceId, "workspaceId");
                    }
                }
            }
            this.command = command;
            this.pluginId = pluginId;
            this.shortcut = shortcut == null || shortcut.isBlank() ? null : shortcut.trim();
            this.recentFileId = recentFileId;
            this.path = path == null || path.isBlank() ? null : path.trim();
            this.entityKind = entityKind;
            this.objectReference = objectReference;
            this.parameterId = parameterId;
            this.entityRawId = entityRawId == null || entityRawId.isBlank() ? null : entityRawId.trim();
            this.workspaceActionKind = workspaceActionKind;
            this.workspaceId = workspaceId;
            this.activeWorkspace =
                    kind == Kind.WORKSPACE && workspaceActionKind == WorkspaceActionKind.SWITCH && activeWorkspace;
            if (kind == Kind.PROJECT && this.path != null) {
                this.secondaryText = this.path;
            } else if (kind == Kind.MODEL_ENTITY && this.entityRawId != null) {
                this.secondaryText = this.entityRawId;
            } else {
                this.secondaryText = this.id;
            }
            this.indexedName = NormalizedText.of(this.name);
            this.indexedSecondary = NormalizedText.of(this.secondaryText);
        }

        /**
         * Creates a new {@code Entry} instance.
         *
         * @param kind the kind
         * @param id the id
         * @param name the name
         * @param command the command
         * @param pluginId the plugin id
         * @param shortcut the shortcut
         * @param recentFileId the recent file id
         * @param path the path
         * @param entityKind the entity kind
         * @param objectReference the object reference
         * @param parameterId the parameter id
         * @param entityRawId the entity raw id
         */
        public Entry(
                final Kind kind,
                final String id,
                final String name,
                final EditorCommand command,
                final String pluginId,
                final String shortcut,
                final RecentFileId recentFileId,
                final String path,
                final EntityKind entityKind,
                final ModelObjectReference objectReference,
                final ParameterId parameterId,
                final String entityRawId) {
            this(
                    kind,
                    id,
                    name,
                    command,
                    pluginId,
                    shortcut,
                    recentFileId,
                    path,
                    entityKind,
                    objectReference,
                    parameterId,
                    entityRawId,
                    null,
                    null,
                    false);
        }

        /**
         * Backwards-compatible constructor for command and action entries.
         *
         * @param kind entry kind
         * @param id stable entry identifier
         * @param name localized display name
         * @param command host command payload when {@code kind == COMMAND}
         * @param pluginId owning plugin identifier when {@code kind == ACTION}
         * @param shortcut optional keyboard shortcut or badge
         */
        public Entry(
                final Kind kind,
                final String id,
                final String name,
                final EditorCommand command,
                final String pluginId,
                final String shortcut) {
            this(kind, id, name, command, pluginId, shortcut, null, null, null, null, null, null);
        }

        /**
         * Backwards-compatible constructor for command, action, and project entries.
         *
         * @param kind entry kind
         * @param id stable entry identifier
         * @param name localized display name
         * @param command host command payload when {@code kind == COMMAND}
         * @param pluginId owning plugin identifier when {@code kind == ACTION}
         * @param shortcut optional keyboard shortcut or badge
         * @param recentFileId recent file identifier when {@code kind == PROJECT}
         * @param path optional file path when {@code kind == PROJECT}
         */
        public Entry(
                final Kind kind,
                final String id,
                final String name,
                final EditorCommand command,
                final String pluginId,
                final String shortcut,
                final RecentFileId recentFileId,
                final String path) {
            this(kind, id, name, command, pluginId, shortcut, recentFileId, path, null, null, null, null);
        }

        /**
         * Returns the entry kind.
         *
         * @return the kind
         */
        public Kind kind() {
            return kind;
        }

        /**
         * Returns the stable entry identifier.
         *
         * @return the id
         */
        public String id() {
            return id;
        }

        /**
         * Returns the display name.
         *
         * @return the name
         */
        public String name() {
            return name;
        }

        /**
         * Returns the host command when {@code kind == COMMAND}.
         *
         * @return the command, or {@code null}
         */
        public EditorCommand command() {
            return command;
        }

        /**
         * Returns the owning plugin identifier when {@code kind == ACTION}.
         *
         * @return the plugin id, or {@code null}
         */
        public String pluginId() {
            return pluginId;
        }

        /**
         * Returns the optional keyboard shortcut or type badge.
         *
         * @return the shortcut or badge, or {@code null}
         */
        public String shortcut() {
            return shortcut;
        }

        /**
         * Returns the recent file identifier when {@code kind == PROJECT}.
         *
         * @return the recent file id, or {@code null}
         */
        public RecentFileId recentFileId() {
            return recentFileId;
        }

        /**
         * Returns the optional project file path when {@code kind == PROJECT}.
         *
         * @return the path, or {@code null}
         */
        public String path() {
            return path;
        }

        /**
         * Returns the model entity kind when {@code kind == MODEL_ENTITY}.
         *
         * @return the entity kind, or {@code null}
         */
        public EntityKind entityKind() {
            return entityKind;
        }

        /**
         * Returns the model object reference for non-parameter model entities.
         *
         * @return the object reference, or {@code null}
         */
        public ModelObjectReference objectReference() {
            return objectReference;
        }

        /**
         * Returns the parameter identifier for parameter model entities.
         *
         * @return the parameter id, or {@code null}
         */
        public ParameterId parameterId() {
            return parameterId;
        }

        /**
         * Returns the raw Cubism entity identifier when {@code kind == MODEL_ENTITY}.
         *
         * @return the raw entity id, or {@code null}
         */
        public String entityRawId() {
            return entityRawId;
        }

        /**
         * Returns the workspace sub-action kind when {@code kind == WORKSPACE}.
         *
         * @return the workspace action kind, or {@code null}
         */
        public WorkspaceActionKind workspaceActionKind() {
            return workspaceActionKind;
        }

        /**
         * Returns the target workspace identifier when {@code workspaceActionKind == SWITCH}.
         *
         * @return the workspace id, or {@code null}
         */
        public WorkspaceId workspaceId() {
            return workspaceId;
        }

        /**
         * Reports whether this row represents the currently active workspace.
         *
         * @return {@code true} when {@code kind == WORKSPACE}, {@code workspaceActionKind == SWITCH},
         *     and this workspace is currently active
         */
        public boolean activeWorkspace() {
            return activeWorkspace;
        }

        /**
         * Secondary text searched and rendered alongside {@link #name()}: file path for projects,
         * raw Cubism entity id for model entities, id otherwise.
         *
         * @return the secondary display and search text
         */
        public String secondaryText() {
            return secondaryText;
        }

        NormalizedText indexedName() {
            return indexedName;
        }

        NormalizedText indexedSecondary() {
            return indexedSecondary;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Entry that)) {
                return false;
            }
            return kind == that.kind
                    && Objects.equals(id, that.id)
                    && Objects.equals(name, that.name)
                    && command == that.command
                    && Objects.equals(pluginId, that.pluginId)
                    && Objects.equals(shortcut, that.shortcut)
                    && Objects.equals(recentFileId, that.recentFileId)
                    && Objects.equals(path, that.path)
                    && entityKind == that.entityKind
                    && Objects.equals(objectReference, that.objectReference)
                    && Objects.equals(parameterId, that.parameterId)
                    && Objects.equals(entityRawId, that.entityRawId)
                    && workspaceActionKind == that.workspaceActionKind
                    && Objects.equals(workspaceId, that.workspaceId)
                    && activeWorkspace == that.activeWorkspace;
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    kind,
                    id,
                    name,
                    command,
                    pluginId,
                    shortcut,
                    recentFileId,
                    path,
                    entityKind,
                    objectReference,
                    parameterId,
                    entityRawId,
                    workspaceActionKind,
                    workspaceId,
                    activeWorkspace);
        }

        @Override
        public String toString() {
            return "Entry[kind=" + kind
                    + ", id=" + id
                    + ", name=" + name
                    + ", command=" + command
                    + ", pluginId=" + pluginId
                    + ", shortcut=" + shortcut
                    + ", recentFileId=" + recentFileId
                    + ", path=" + path
                    + ", entityKind=" + entityKind
                    + ", objectReference=" + objectReference
                    + ", parameterId=" + parameterId
                    + ", entityRawId=" + entityRawId
                    + ", workspaceActionKind=" + workspaceActionKind
                    + ", workspaceId=" + workspaceId
                    + ", activeWorkspace=" + activeWorkspace
                    + "]";
        }

        /**
         * A host-command row without a declared shortcut.
         *
         * @param command the command
         * @param id the id
         * @param name the name
         * @return the command
         */
        public static Entry command(final EditorCommand command, final String id, final String name) {
            return command(command, id, name, null);
        }

        /**
         * A host-command row with an optional keyboard shortcut.
         *
         * @param command the command
         * @param id the id
         * @param name the name
         * @param shortcut the shortcut
         * @return the command
         */
        public static Entry command(
                final EditorCommand command, final String id, final String name, final String shortcut) {
            return new Entry(Kind.COMMAND, id, name, command, null, shortcut, null, null, null, null, null, null);
        }

        /**
         * A plugin-action row owned by {@code pluginId}; {@code id} is the action id.
         *
         * @param pluginId the plugin id
         * @param actionId the action id
         * @param name the name
         * @return the action
         */
        public static Entry action(final String pluginId, final String actionId, final String name) {
            return action(pluginId, actionId, name, null);
        }

        /**
         * A plugin-action row owned by {@code pluginId} with an optional keyboard shortcut.
         *
         * @param pluginId the plugin id
         * @param actionId the action id
         * @param name the name
         * @param shortcut the shortcut
         * @return the action
         */
        public static Entry action(
                final String pluginId, final String actionId, final String name, final String shortcut) {
            return new Entry(Kind.ACTION, actionId, name, null, pluginId, shortcut, null, null, null, null, null, null);
        }

        /**
         * A recent Cubism project row with optional absolute path and type badge.
         *
         * @param recentFileId recent file identifier
         * @param name display name
         * @param path optional absolute file path
         * @param typeBadge optional localized type badge
         * @return a new {@link Kind#PROJECT} entry
         */
        public static Entry project(
                final RecentFileId recentFileId, final String name, final String path, final String typeBadge) {
            Objects.requireNonNull(recentFileId, "recentFileId");
            return new Entry(
                    Kind.PROJECT,
                    PROJECT_ID_PREFIX + recentFileId.value(),
                    name,
                    null,
                    null,
                    typeBadge,
                    recentFileId,
                    path,
                    null,
                    null,
                    null,
                    null);
        }

        /**
         * A model-object entity row (ArtMesh, WarpDeformer, RotationDeformer, or Part).
         *
         * @param reference target model object reference
         * @param displayName display name shown in the palette
         * @param typeBadge localized entity type badge
         * @return a new {@link Kind#MODEL_ENTITY} entry
         */
        public static Entry modelObject(
                final ModelObjectReference reference, final String displayName, final String typeBadge) {
            Objects.requireNonNull(reference, "reference");
            final EntityKind entityKind = EntityKind.fromModelObjectKind(reference.kind());
            if (entityKind == null) {
                throw new IllegalArgumentException("Unsupported model object kind: " + reference.kind());
            }
            final String name = displayName == null || displayName.isBlank() ? reference.id() : displayName;
            final String id = ENTITY_ID_PREFIX + entityKind.name().toLowerCase(Locale.ROOT) + ":" + reference.id();
            return new Entry(
                    Kind.MODEL_ENTITY,
                    id,
                    name,
                    null,
                    null,
                    typeBadge,
                    null,
                    null,
                    entityKind,
                    reference,
                    null,
                    reference.id());
        }

        /**
         * A model parameter entity row.
         *
         * @param parameterId target parameter identifier
         * @param displayName display name shown in the palette
         * @param typeBadge localized parameter type badge
         * @return a new {@link Kind#MODEL_ENTITY} entry for the parameter
         */
        public static Entry parameter(final ParameterId parameterId, final String displayName, final String typeBadge) {
            Objects.requireNonNull(parameterId, "parameterId");
            final String name = displayName == null || displayName.isBlank() ? parameterId.value() : displayName;
            final String id = ENTITY_ID_PREFIX + "parameter:" + parameterId.value();
            return new Entry(
                    Kind.MODEL_ENTITY,
                    id,
                    name,
                    null,
                    null,
                    typeBadge,
                    null,
                    null,
                    EntityKind.PARAMETER,
                    null,
                    parameterId,
                    parameterId.value());
        }

        /**
         * A workspace-switch row targeting {@code workspaceId}.
         *
         * @param workspaceId host workspace identifier
         * @param displayName localized or host-provided workspace label
         * @param badge badge label (e.g. {@code Active} or {@code Workspace})
         * @param active whether this workspace is currently active
         * @return a new {@link Kind#WORKSPACE} switch entry
         */
        public static Entry workspaceSwitch(
                final WorkspaceId workspaceId, final String displayName, final String badge, final boolean active) {
            Objects.requireNonNull(workspaceId, "workspaceId");
            final String name = displayName == null || displayName.isBlank() ? workspaceId.value() : displayName;
            return new Entry(
                    Kind.WORKSPACE,
                    WORKSPACE_ID_PREFIX + "switch:" + workspaceId.value(),
                    name,
                    null,
                    null,
                    badge,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    WorkspaceActionKind.SWITCH,
                    workspaceId,
                    active);
        }

        /**
         * A workspace action row that saves the current layout as the active workspace's default.
         *
         * @param displayName localized display name
         * @param badge localized workspace badge
         * @return a new {@link Kind#WORKSPACE} update-default entry
         */
        public static Entry workspaceUpdateDefault(final String displayName, final String badge) {
            return new Entry(
                    Kind.WORKSPACE,
                    WORKSPACE_ID_PREFIX + "update-default",
                    displayName,
                    null,
                    null,
                    badge,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    WorkspaceActionKind.UPDATE_DEFAULT,
                    null,
                    false);
        }

        /**
         * A workspace action row that resets the active workspace to its stored default layout.
         *
         * @param displayName localized display name
         * @param badge localized workspace badge
         * @return a new {@link Kind#WORKSPACE} reset-default entry
         */
        public static Entry workspaceResetDefault(final String displayName, final String badge) {
            return new Entry(
                    Kind.WORKSPACE,
                    WORKSPACE_ID_PREFIX + "reset-default",
                    displayName,
                    null,
                    null,
                    badge,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    WorkspaceActionKind.RESET_DEFAULT,
                    null,
                    false);
        }
    }

    /**
     * A matched row. {@code nameHits} / {@code idHits} hold ascending indices into
     * {@code entry.name()} / {@code entry.id()} for the characters the query matched;
     * the array is empty when that field did not match.
     *
     * @param entry the entry
     * @param score the score
     * @param nameHits the name hits
     * @param idHits the id hits
     */
    public record Match(Entry entry, int score, int[] nameHits, int[] idHits) {

        /**
         * Returns the matched indices for the field the row is best described by.
         *
         * @return the hits
         */
        public int[] hits() {
            return nameHits.length > 0 ? nameHits : idHits;
        }
    }

    /** Parsed query representation capturing optional {@code @}-prefixed entity filters. */
    public record ParsedQuery(boolean entityOnly, Set<EntityKind> allowedKinds, String rawPrefix, String remainder) {}

    /**
     * Reports whether {@code query} starts with a model-entity {@code @} prefix filter.
     *
     * @param query raw search input
     * @return {@code true} if entity-prefixed
     */
    public static boolean isEntityPrefixed(final String query) {
        return parseQuery(query).entityOnly();
    }

    /**
     * Reports whether {@code query} should produce search results rather than the blank default view.
     *
     * @param query raw search input
     * @return {@code true} if the query triggers search filtering
     */
    public static boolean isSearchQuery(final String query) {
        final ParsedQuery parsed = parseQuery(query);
        return parsed.entityOnly() || !normalize(parsed.remainder()).isEmpty();
    }

    /**
     * Parses optional {@code @}-prefixed entity filters and remaining search terms from {@code query}.
     *
     * @param query raw search input
     * @return parsed query descriptor
     */
    public static ParsedQuery parseQuery(final String query) {
        return CommandQueryParser.parseQuery(query, ALL_ENTITY_KINDS);
    }

    /**
     * Returns the entries matching {@code query}, best first. A blank query matches
     * nothing — the dropdown only opens on real input. An {@code @}-prefixed query restricts
     * matching to {@link Kind#MODEL_ENTITY} entries and lists all matching entities even when
     * the remainder after the prefix is blank.
     *
     * @param query the query
     * @param entries the entries
     * @return the match
     */
    public static List<Match> match(final String query, final List<Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        final ParsedQuery parsed = parseQuery(query);
        final String normalizedQuery = normalize(parsed.remainder());
        if (!parsed.entityOnly() && normalizedQuery.isEmpty()) {
            return List.of();
        }
        final List<Match> matches = new ArrayList<>();
        for (final Entry entry : entries) {
            if (parsed.entityOnly()) {
                if (entry.kind() != Kind.MODEL_ENTITY || !parsed.allowedKinds().contains(entry.entityKind())) {
                    continue;
                }
                if (normalizedQuery.isEmpty()) {
                    matches.add(new Match(entry, 0, NO_HITS, NO_HITS));
                    continue;
                }
            }
            final NormalizedText indexedName = entry.indexedName();
            final NormalizedText indexedSecondary = entry.indexedSecondary();
            final int[] nameHits = matchIndexed(normalizedQuery, indexedName);
            final int[] idHits = matchIndexed(normalizedQuery, indexedSecondary);
            if (nameHits == null && idHits == null) {
                continue;
            }
            final int score = Math.min(
                    CommandQueryParser.fieldScore(nameHits, indexedName.originalLength()),
                    CommandQueryParser.fieldScore(idHits, indexedSecondary.originalLength()));
            matches.add(
                    new Match(entry, score, nameHits == null ? NO_HITS : nameHits, idHits == null ? NO_HITS : idHits));
        }
        matches.sort(Comparator.comparingInt(Match::score)
                .thenComparing(match -> match.entry().name(), String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(matches);
    }

    /**
     * Returns the best completion text for the current input: for an incomplete {@code @}
     * entity prefix (such as {@code @}, {@code @m}, {@code @d}, {@code @p}, {@code @pa}, or
     * {@code @para}), completes to the canonical {@code @<prefix> } filter even when
     * {@code match} is {@code null}; otherwise returns the field (name preferred, then id) of
     * {@code match} whose raw text starts with {@code query} ignoring case, or {@code null}
     * when neither field prefix-matches. Preserves any {@code @}-entity prefix.
     *
     * @param query the query
     * @param match the match, may be {@code null}
     * @return the completion
     */
    public static String completion(final String query, final Match match) {
        if (query == null || query.isEmpty()) {
            return null;
        }
        final String prefixCompletion = entityPrefixCompletion(query);
        if (prefixCompletion != null) {
            return prefixCompletion;
        }
        if (match == null) {
            return null;
        }
        final ParsedQuery parsed = parseQuery(query);
        final String prefix = parsed.entityOnly() ? parsed.rawPrefix() : "";
        final String term = parsed.entityOnly() ? parsed.remainder() : query;
        if (term.isEmpty()) {
            return null;
        }
        if (startsWithIgnoreCase(match.entry().name(), term)) {
            return prefix + match.entry().name();
        }
        final String secondary = match.entry().secondaryText();
        if (startsWithIgnoreCase(secondary, term)) {
            return prefix + secondary;
        }
        return null;
    }

    /**
     * Returns an inline completion for an unfinished {@code @} entity-filter prefix, or {@code null} if none applies.
     *
     * @param query raw search input
     * @return completed prefix string ending with a space, or {@code null}
     */
    public static String entityPrefixCompletion(final String query) {
        return CommandQueryParser.entityPrefixCompletion(query);
    }

    private static boolean startsWithIgnoreCase(final String text, final String prefix) {
        return text.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    /**
     * Zero-allocation subsequence check over a precomputed {@link NormalizedText}, allocating the
     * hit-index array only when all characters of {@code normalizedQuery} match.
     *
     * @param normalizedQuery normalized query string
     * @param field precomputed normalized candidate field
     * @return original-text match indices, or {@code null} when not a subsequence
     */
    public static int[] matchIndexed(final String normalizedQuery, final NormalizedText field) {
        return CommandQueryParser.matchIndexed(normalizedQuery, field);
    }

    /**
     * Greedy subsequence scan of the normalized query over the normalized candidate.
     * Earliest-possible indices keep contiguous runs contiguous; returns {@code null}
     * when the query is not a subsequence.
     *
     * @param normalizedQuery normalized query string
     * @param text raw candidate text
     * @return original-text match indices, or {@code null} when not a subsequence
     */
    public static int[] hits(final String normalizedQuery, final String text) {
        return matchIndexed(normalizedQuery, NormalizedText.of(text));
    }

    /**
     * Normalizes {@code text} for comparison; never {@code null}.
     *
     * @param text raw input string
     * @return normalized lowercase comparison string
     */
    public static String normalize(final String text) {
        return CommandQueryParser.normalize(text);
    }
}
