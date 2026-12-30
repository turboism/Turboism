package dev.turboism.plugin.commandpalette.domain;

import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.action.ActionDescriptor;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.ModelHierarchy;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.workspace.WorkspaceId;
import dev.turboism.sdk.ui.workspace.WorkspaceInfo;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Builds the palette's row set: every {@link EditorCommand} the host currently admits
 * (the runtime filters {@link EditorCommandService#available()} by host state and this
 * plugin's granted permissions), paired with its stable id and the localized display
 * name resolved from the plugin's {@code command.<id>} catalog keys — plus every action
 * registered by other plugins, exposed through {@link ActionCatalogService} under the
 * owner's own label.
 */
public final class CommandCatalog {

    /** Reserved identity of the runtime shell. */
    public static final String SHELL_PLUGIN_ID = "turboism.core";

    /**
     * Explicit allowlist of parameterless, user-facing {@code turboism.core} shell actions
     * safe to invoke from the Command Palette. Internal {@code settings.*}, panel-tab, and
     * per-plugin lifecycle actions remain excluded.
     */
    public static final Set<String> SHELL_ACTION_ALLOWLIST = Set.of(
            "turboism.core.settings.open",
            "turboism.core.market.open",
            "turboism.core.plugins.open",
            "turboism.core.plugin-settings.open",
            "turboism.core.keybindings.open",
            "turboism.core.logs.open",
            "turboism.core.about.open",
            "turboism.core.guide.open",
            "turboism.core.plugins.install",
            "turboism.core.plugins.update.check");

    /** Extension identifying Cubism animation project files. */
    private static final String ANIMATION_PROJECT_EXTENSION = ".can3";

    private static final Comparator<CommandMatcher.Entry> NAME_ORDER =
            Comparator.comparing(CommandMatcher.Entry::name, String.CASE_INSENSITIVE_ORDER);

    private CommandCatalog() {}

    /**
     * Returns all palette entries — host commands, plugin actions, and recent projects — ordered
     * by display name. Never throws: absent or failing services contribute nothing.
     *
     * @param context plugin context used to query host services
     * @return immutable sorted list of palette entries
     */
    public static List<CommandMatcher.Entry> entries(final PluginContext context) {
        return baseEntries(context);
    }

    /**
     * Returns sorted base palette entries (host commands, plugin actions, and recent projects)
     * without querying model entities.
     *
     * @param context plugin context used to query host services
     * @return immutable sorted list of base palette entries
     */
    public static List<CommandMatcher.Entry> baseEntries(final PluginContext context) {
        return baseEntries(context, List.of());
    }

    /**
     * Returns sorted base palette entries (host commands, plugin actions, recent projects, and
     * asynchronously loaded workspace entries) without querying model entities.
     *
     * @param context plugin context used to query host services
     * @param workspaceEntries asynchronously loaded workspace entries, may be {@code null} or empty
     * @return immutable sorted list of base palette entries
     */
    public static List<CommandMatcher.Entry> baseEntries(
            final PluginContext context, final List<CommandMatcher.Entry> workspaceEntries) {
        final ActionCatalogService.ShortcutSnapshot shortcuts = shortcuts(context);
        final List<CommandMatcher.Entry> entries = new ArrayList<>(commands(context, shortcuts));
        entries.addAll(actions(context, shortcuts));
        entries.addAll(projects(context));
        if (workspaceEntries != null && !workspaceEntries.isEmpty()) {
            entries.addAll(workspaceEntries);
        }
        entries.sort(NAME_ORDER);
        return List.copyOf(entries);
    }

    /**
     * Returns all palette entries — host commands, plugin actions, recent projects, and cached
     * model entities from {@code entityIndex} — ordered by display name.
     *
     * @param context plugin context used to query host services
     * @param entityIndex cached model entity index
     * @return immutable sorted list of palette entries
     */
    public static List<CommandMatcher.Entry> entries(final PluginContext context, final ModelEntityIndex entityIndex) {
        return entries(context, entityIndex, List.of());
    }

    /**
     * Returns all palette entries — host commands, plugin actions, recent projects, cached
     * model entities from {@code entityIndex}, and asynchronously loaded workspace entries —
     * ordered by display name.
     *
     * @param context plugin context used to query host services
     * @param entityIndex cached model entity index
     * @param workspaceEntries asynchronously loaded workspace entries, may be {@code null} or empty
     * @return immutable sorted list of palette entries
     */
    public static List<CommandMatcher.Entry> entries(
            final PluginContext context,
            final ModelEntityIndex entityIndex,
            final List<CommandMatcher.Entry> workspaceEntries) {
        Objects.requireNonNull(entityIndex, "entityIndex");
        return entries(context, entityIndex.snapshot(context), workspaceEntries);
    }

    /**
     * Returns all palette entries — host commands, plugin actions, recent projects, and model
     * entities from {@code modelSnapshot} — ordered by display name using linear merge.
     *
     * @param context plugin context used to query host services
     * @param modelSnapshot pre-sorted model entity snapshot
     * @return immutable sorted list of palette entries
     */
    public static List<CommandMatcher.Entry> entries(
            final PluginContext context, final ModelEntitySnapshot modelSnapshot) {
        return entries(context, modelSnapshot, List.of());
    }

    /**
     * Returns all palette entries — host commands, plugin actions, recent projects, model
     * entities from {@code modelSnapshot}, and asynchronously loaded workspace entries — ordered
     * by display name using linear merge.
     *
     * @param context plugin context used to query host services
     * @param modelSnapshot pre-sorted model entity snapshot
     * @param workspaceEntries asynchronously loaded workspace entries, may be {@code null} or empty
     * @return immutable sorted list of palette entries
     */
    public static List<CommandMatcher.Entry> entries(
            final PluginContext context,
            final ModelEntitySnapshot modelSnapshot,
            final List<CommandMatcher.Entry> workspaceEntries) {
        Objects.requireNonNull(modelSnapshot, "modelSnapshot");
        return mergeEntries(baseEntries(context, workspaceEntries), modelSnapshot.entries());
    }

    /**
     * Merges two entry lists already sorted by {@link String#CASE_INSENSITIVE_ORDER} on display
     * name in {@code O(M + N)} time, preserving base-before-entity tie order and returning
     * {@code baseEntries} directly when {@code modelEntries} is empty.
     *
     * @param baseEntries sorted base palette entries
     * @param modelEntries sorted model entity entries
     * @return immutable merged list ordered by display name
     */
    public static List<CommandMatcher.Entry> mergeEntries(
            final List<CommandMatcher.Entry> baseEntries, final List<CommandMatcher.Entry> modelEntries) {
        Objects.requireNonNull(baseEntries, "baseEntries");
        Objects.requireNonNull(modelEntries, "modelEntries");
        if (modelEntries.isEmpty()) {
            return List.copyOf(baseEntries);
        }
        if (baseEntries.isEmpty()) {
            return List.copyOf(modelEntries);
        }
        final int baseSize = baseEntries.size();
        final int modelSize = modelEntries.size();
        final List<CommandMatcher.Entry> merged = new ArrayList<>(baseSize + modelSize);
        int baseIndex = 0;
        int modelIndex = 0;
        while (baseIndex < baseSize && modelIndex < modelSize) {
            final CommandMatcher.Entry base = baseEntries.get(baseIndex);
            final CommandMatcher.Entry model = modelEntries.get(modelIndex);
            if (NAME_ORDER.compare(base, model) <= 0) {
                merged.add(base);
                baseIndex++;
            } else {
                merged.add(model);
                modelIndex++;
            }
        }
        while (baseIndex < baseSize) {
            merged.add(baseEntries.get(baseIndex++));
        }
        while (modelIndex < modelSize) {
            merged.add(modelEntries.get(modelIndex++));
        }
        return List.copyOf(merged);
    }

    /**
     * Queries {@link WorkspaceService#current()} asynchronously and maps the returned snapshot
     * into workspace switch, save-default, and reset-default palette entries. Fails closed:
     * absent services, {@link WorkspaceService#isAvailable()} returning {@code false}, denied
     * permissions, or async failures yield an empty list without blocking or throwing.
     *
     * @param context plugin context used to query host services
     * @return completion stage yielding immutable workspace entries
     */
    public static CompletionStage<List<CommandMatcher.Entry>> workspacesAsync(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        final WorkspaceService service = workspaceService(context);
        if (service == null) {
            return CompletableFuture.completedFuture(List.of());
        }
        final CompletionStage<WorkspaceStatus> stage;
        try {
            stage = service.current();
        } catch (RuntimeException failure) {
            return CompletableFuture.completedFuture(List.of());
        }
        if (stage == null) {
            return CompletableFuture.completedFuture(List.of());
        }
        final PluginLocalization localization = context.localization();
        return stage.handle((status, failure) -> {
            if (failure != null) {
                return List.of();
            }
            return workspaceEntries(status, localization);
        });
    }

    /**
     * Maps one {@link WorkspaceStatus} snapshot into palette entries (all host-offered workspaces
     * with an active badge on the currently applied workspace, plus save-default and reset-default
     * actions). Returns an empty list when {@code status} is {@code null} or unavailable.
     *
     * @param status workspace status snapshot, may be {@code null}
     * @param localization plugin localization bundle
     * @return immutable list of workspace palette entries
     */
    public static List<CommandMatcher.Entry> workspaceEntries(
            final WorkspaceStatus status, final PluginLocalization localization) {
        if (status == null || status.availability() != WorkspaceStatus.Availability.AVAILABLE) {
            return List.of();
        }
        final String workspaceBadge = localization.text("palette.badge.workspace", "Workspace");
        final String activeBadge = localization.text("palette.badge.workspace.active", "Active");
        final Optional<WorkspaceId> activeId = status.current().map(WorkspaceInfo::id);
        final List<CommandMatcher.Entry> entries =
                new ArrayList<>(status.available().size() + 2);
        final Set<String> seenIds = new HashSet<>();
        for (final WorkspaceInfo info : status.available()) {
            if (info == null) {
                continue;
            }
            final boolean active = activeId.isPresent() && activeId.get().equals(info.id());
            final CommandMatcher.Entry entry = CommandMatcher.Entry.workspaceSwitch(
                    info.id(), info.displayName(), active ? activeBadge : workspaceBadge, active);
            if (seenIds.add(entry.id())) {
                entries.add(entry);
            }
        }
        entries.add(CommandMatcher.Entry.workspaceUpdateDefault(
                localization.text("palette.workspace.update-default", "Save Default Workspace Layout"),
                workspaceBadge));
        entries.add(CommandMatcher.Entry.workspaceResetDefault(
                localization.text("palette.workspace.reset-default", "Reset Default Workspace Layout"),
                workspaceBadge));
        return List.copyOf(entries);
    }

    /** Availability of model entity data for the active modeling document. */
    public enum ModelEntityStatus {
        /** An active modeling document is open and model entity queries succeeded. */
        AVAILABLE,
        /** No active modeling document is open or model query services are unavailable. */
        NO_ACTIVE_MODEL
    }

    /**
     * Immutable snapshot of indexed model entities paired with active-model availability.
     *
     * @param entries indexed model entity entries
     * @param status active-model availability status
     */
    public record ModelEntitySnapshot(List<CommandMatcher.Entry> entries, ModelEntityStatus status) {
        static final ModelEntitySnapshot NO_MODEL =
                new ModelEntitySnapshot(List.of(), ModelEntityStatus.NO_ACTIVE_MODEL);

        /**
         * Defensively copies {@code entries} and validates {@code status}.
         *
         * @param entries indexed model entity entries
         * @param status active-model availability status
         */
        public ModelEntitySnapshot {
            entries = entries == null ? List.of() : List.copyOf(entries);
            status = Objects.requireNonNull(status, "status");
        }

        boolean hasActiveModel() {
            return status == ModelEntityStatus.AVAILABLE;
        }
    }

    /**
     * Reads a detached point-in-time shortcut snapshot from {@link ActionCatalogService}. Never
     * throws: absent, unavailable, or failing services yield {@link ActionCatalogService.ShortcutSnapshot#EMPTY}.
     *
     * @param context plugin context
     * @return shortcut snapshot
     */
    public static ActionCatalogService.ShortcutSnapshot shortcuts(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        final ActionCatalogService service = catalogService(context);
        if (service == null) {
            return ActionCatalogService.ShortcutSnapshot.EMPTY;
        }
        try {
            final ActionCatalogService.ShortcutSnapshot snapshot = service.shortcuts();
            return snapshot != null ? snapshot : ActionCatalogService.ShortcutSnapshot.EMPTY;
        } catch (RuntimeException failure) {
            return ActionCatalogService.ShortcutSnapshot.EMPTY;
        }
    }

    /**
     * Reports whether {@code entry} supports jumping to the Keybindings window.
     *
     * @param entry candidate palette entry
     * @return {@code true} if keybinding configuration is supported
     */
    public static boolean supportsKeybindingConfig(final CommandMatcher.Entry entry) {
        return entry != null
                && (entry.kind() == CommandMatcher.Kind.COMMAND || entry.kind() == CommandMatcher.Kind.ACTION);
    }

    /**
     * Resolves the backing keybinding table row id for {@code entry} from {@code snapshot}, if known.
     *
     * @param snapshot shortcut snapshot
     * @param entry palette entry
     * @return keybinding row id when present
     */
    public static Optional<String> keybindingRowId(
            final ActionCatalogService.ShortcutSnapshot snapshot, final CommandMatcher.Entry entry) {
        if (snapshot == null || entry == null) {
            return Optional.empty();
        }
        if (entry.kind() == CommandMatcher.Kind.ACTION) {
            return snapshot.forAction(entry.pluginId(), entry.id())
                    .flatMap(ActionCatalogService.ShortcutInfo::keybindingRowId);
        }
        if (entry.kind() == CommandMatcher.Kind.COMMAND) {
            return snapshot.forCommand(entry.command()).flatMap(ActionCatalogService.ShortcutInfo::keybindingRowId);
        }
        return Optional.empty();
    }

    /**
     * Returns searchable entities from the active modeling document (ArtMesh, WarpDeformer,
     * RotationDeformer, Part, and Parameter). Uses a single pass over
     * {@link ModelHierarchyQueryService#currentHierarchy()} when available, falling back to
     * {@link ModelObjectService#list()} only when the hierarchy service is unavailable or fails.
     * Fails closed: absent services, denied permissions, or no active modeling document yield an
     * empty list without affecting other entries.
     */
    static List<CommandMatcher.Entry> modelEntities(final PluginContext context) {
        return modelEntitySnapshot(context).entries();
    }

    /**
     * Returns searchable entities from the active modeling document together with whether an
     * active modeling document was available during the query.
     *
     * @param context plugin context
     * @return model entity snapshot
     */
    public static ModelEntitySnapshot modelEntitySnapshot(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        final PluginLocalization localization = context.localization();
        final List<CommandMatcher.Entry> entries = new ArrayList<>();
        final Set<String> seenIds = new HashSet<>();

        final ModelHierarchyQueryService hierarchyService = modelHierarchyService(context);
        if (hierarchyService != null) {
            try {
                final Optional<ModelHierarchy> hierarchy = hierarchyService.currentHierarchy();
                if (hierarchy != null) {
                    if (hierarchy.isPresent()) {
                        collectFromHierarchy(hierarchy.get(), localization, seenIds, entries);
                        entries.sort(NAME_ORDER);
                        return new ModelEntitySnapshot(entries, ModelEntityStatus.AVAILABLE);
                    }
                    return ModelEntitySnapshot.NO_MODEL;
                }
            } catch (CubismServiceException | RuntimeException ignored) {
                // Fall back to ModelObjectService when hierarchy query is unavailable or fails.
            }
        }

        boolean objectQuerySucceeded = false;
        final ModelObjectService objectService = modelObjectService(context);
        if (objectService != null) {
            try {
                final List<ModelObjectDescriptor> descriptors = objectService.list();
                if (descriptors != null) {
                    objectQuerySucceeded = true;
                    final String artMeshBadge = entityBadge(ModelObjectKind.ART_MESH, localization);
                    final String warpBadge = entityBadge(ModelObjectKind.WARP_DEFORMER, localization);
                    final String rotationBadge = entityBadge(ModelObjectKind.ROTATION_DEFORMER, localization);
                    final String partBadge = entityBadge(ModelObjectKind.PART, localization);
                    for (final ModelObjectDescriptor descriptor : descriptors) {
                        if (descriptor == null) {
                            continue;
                        }
                        final ModelObjectKind kind = descriptor.reference().kind();
                        if (CommandMatcher.EntityKind.fromModelObjectKind(kind) == null) {
                            continue;
                        }
                        final String badge =
                                switch (kind) {
                                    case ART_MESH -> artMeshBadge;
                                    case WARP_DEFORMER -> warpBadge;
                                    case ROTATION_DEFORMER -> rotationBadge;
                                    case PART -> partBadge;
                                    case GLUE, ART_PATH, ALIAS -> "";
                                };
                        final CommandMatcher.Entry entry =
                                CommandMatcher.Entry.modelObject(descriptor.reference(), descriptor.name(), badge);
                        if (seenIds.add(entry.id())) {
                            entries.add(entry);
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // Fail closed when no document is open or permissions/host routes are unavailable.
            }
        }

        entries.sort(NAME_ORDER);
        final ModelEntityStatus status = objectQuerySucceeded || !entries.isEmpty()
                ? ModelEntityStatus.AVAILABLE
                : ModelEntityStatus.NO_ACTIVE_MODEL;
        return new ModelEntitySnapshot(entries, status);
    }

    private static void collectFromHierarchy(
            final ModelHierarchy hierarchy,
            final PluginLocalization localization,
            final Set<String> seenIds,
            final List<CommandMatcher.Entry> entries) {
        final String artMeshBadge = entityBadge(ModelObjectKind.ART_MESH, localization);
        final String deformerBadge = entityBadge(ModelObjectKind.WARP_DEFORMER, localization);
        final String partBadge = entityBadge(ModelObjectKind.PART, localization);
        final String paramBadge = localization.text("palette.badge.parameter", "Param");
        for (final HierarchyNode node : hierarchy.nodes()) {
            if (node == null) {
                continue;
            }
            final String rawId = node.id().value();
            final String displayName = node.name().isBlank() ? rawId : node.name();
            final CommandMatcher.Entry entry =
                    switch (node.kind()) {
                        case ART_MESH ->
                            CommandMatcher.Entry.modelObject(
                                    new dev.turboism.sdk.cubism.model.ModelObjectReference(
                                            ModelObjectKind.ART_MESH, rawId),
                                    displayName,
                                    artMeshBadge);
                        case DEFORMER ->
                            CommandMatcher.Entry.modelObject(
                                    new dev.turboism.sdk.cubism.model.ModelObjectReference(
                                            ModelObjectKind.WARP_DEFORMER, rawId),
                                    displayName,
                                    deformerBadge);
                        case PART ->
                            CommandMatcher.Entry.modelObject(
                                    new dev.turboism.sdk.cubism.model.ModelObjectReference(ModelObjectKind.PART, rawId),
                                    displayName,
                                    partBadge);
                        case PARAMETER ->
                            CommandMatcher.Entry.parameter(new ParameterId(rawId), displayName, paramBadge);
                        case MODEL, GROUP, UNKNOWN -> null;
                    };
            if (entry != null && seenIds.add(entry.id())) {
                entries.add(entry);
            }
        }
    }

    private static String entityBadge(final ModelObjectKind kind, final PluginLocalization localization) {
        return switch (kind) {
            case ART_MESH -> localization.text("palette.badge.art-mesh", "ArtMesh");
            case WARP_DEFORMER -> localization.text("palette.badge.warp-deformer", "Warp");
            case ROTATION_DEFORMER -> localization.text("palette.badge.rotation-deformer", "Rotation");
            case PART -> localization.text("palette.badge.part", "Part");
            case GLUE, ART_PATH, ALIAS -> "";
        };
    }

    /**
     * Returns the currently executable commands as palette entries, ordered by localized
     * name for stable presentation. Never throws: an absent or failing command service
     * yields an empty list.
     */
    static List<CommandMatcher.Entry> commands(final PluginContext context) {
        return commands(context, shortcuts(context));
    }

    private static List<CommandMatcher.Entry> commands(
            final PluginContext context, final ActionCatalogService.ShortcutSnapshot shortcuts) {
        Objects.requireNonNull(context, "context");
        final EditorCommandService service = service(context);
        if (service == null) {
            return List.of();
        }
        final Set<EditorCommand> available;
        try {
            available = service.available();
        } catch (RuntimeException failure) {
            return List.of();
        }
        if (available == null || available.isEmpty()) {
            return List.of();
        }
        final PluginLocalization localization = context.localization();
        final List<CommandMatcher.Entry> entries = new ArrayList<>();
        for (final EditorCommand command : EditorCommand.values()) {
            if (available.contains(command)) {
                final String shortcut = shortcuts
                        .forCommand(command)
                        .filter(info -> !info.disabled())
                        .flatMap(ActionCatalogService.ShortcutInfo::effectiveShortcut)
                        .orElse(null);
                entries.add(CommandMatcher.Entry.command(command, command.id(), name(command, localization), shortcut));
            }
        }
        return List.copyOf(entries);
    }

    /**
     * Returns the actions registered by other plugins — plus the allowlisted user-facing
     * {@code turboism.core} shell window actions — as palette entries. Actions registered by
     * this plugin and non-allowlisted {@code turboism.core} internals are filtered out. Never
     * throws: an absent catalog service or a plugin lacking {@code turboism.action.invoke}
     * yields an empty list.
     */
    static List<CommandMatcher.Entry> actions(final PluginContext context) {
        return actions(context, shortcuts(context));
    }

    private static List<CommandMatcher.Entry> actions(
            final PluginContext context, final ActionCatalogService.ShortcutSnapshot shortcuts) {
        Objects.requireNonNull(context, "context");
        final ActionCatalogService service = catalogService(context);
        if (service == null) {
            return List.of();
        }
        final List<ActionDescriptor> descriptors;
        try {
            descriptors = service.actions();
        } catch (RuntimeException failure) {
            return List.of();
        }
        if (descriptors == null || descriptors.isEmpty()) {
            return List.of();
        }
        final String self = context.descriptor().id();
        final List<CommandMatcher.Entry> entries = new ArrayList<>(descriptors.size());
        for (final ActionDescriptor descriptor : descriptors) {
            if (descriptor.scope() != ActionScope.GLOBAL_COMMAND) {
                continue;
            }
            final String owner = descriptor.pluginId();
            if (self.equals(owner)) {
                continue;
            }
            if (SHELL_PLUGIN_ID.equals(owner) && !SHELL_ACTION_ALLOWLIST.contains(descriptor.actionId())) {
                continue;
            }
            final String label =
                    descriptor.label() == null || descriptor.label().isBlank()
                            ? descriptor.actionId()
                            : descriptor.label();
            final Optional<ActionCatalogService.ShortcutInfo> shortcutInfo =
                    shortcuts.forAction(owner, descriptor.actionId());
            final String shortcut = shortcutInfo.isPresent()
                    ? (shortcutInfo.get().disabled()
                            ? null
                            : shortcutInfo.get().effectiveShortcut().orElse(null))
                    : descriptor.defaultShortcut().orElse(null);
            entries.add(CommandMatcher.Entry.action(owner, descriptor.actionId(), label, shortcut));
        }
        return List.copyOf(entries);
    }

    /**
     * Returns recently opened Cubism projects ({@code .cmo3} and {@code .can3}) from
     * {@link RecentFileService}. Fails closed: an absent service, denied permission, or runtime
     * exception yields an empty list without affecting commands or actions.
     */
    static List<CommandMatcher.Entry> projects(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        final RecentFileService service = recentFileService(context);
        if (service == null) {
            return List.of();
        }
        final List<RecentFileSummary> files;
        try {
            files = service.list();
        } catch (RuntimeException failure) {
            return List.of();
        }
        if (files == null || files.isEmpty()) {
            return List.of();
        }
        final List<CommandMatcher.Entry> entries = new ArrayList<>(files.size());
        for (final RecentFileSummary file : files) {
            if (file == null) {
                continue;
            }
            final String badge = isAnimationProject(file) ? ".can3" : ".cmo3";
            entries.add(CommandMatcher.Entry.project(
                    file.id(), file.displayName(), file.path().orElse(null), badge));
        }
        return List.copyOf(entries);
    }

    /**
     * Reports whether {@code file} refers to a {@code .can3} animation project.
     *
     * @param file recent file summary
     * @return {@code true} if the file name or path ends with {@code .can3}
     */
    public static boolean isAnimationProject(final RecentFileSummary file) {
        if (file == null) {
            return false;
        }
        if (file.displayName().toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION)) {
            return true;
        }
        return file.path()
                .map(path -> path.toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION))
                .orElse(false);
    }

    /**
     * Reports whether {@code entry} represents a {@code .can3} animation project.
     *
     * @param entry palette entry
     * @return {@code true} if {@code entry} is a project ending with {@code .can3}
     */
    public static boolean isAnimationProject(final CommandMatcher.Entry entry) {
        if (entry == null || entry.kind() != CommandMatcher.Kind.PROJECT) {
            return false;
        }
        if (entry.name().toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION)) {
            return true;
        }
        return entry.path() != null && entry.path().toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION);
    }

    /**
     * Catalog key for one command: {@code command.<id>} with a digit-led segment folded
     * into the previous one ({@code edit.level.1} becomes {@code command.edit.level1})
     * because catalog keys require every dot segment to start with a letter.
     *
     * @param command editor command
     * @return localization catalog key
     */
    public static String key(final EditorCommand command) {
        return "command." + command.id().replaceAll("\\.(\\d)", "$1");
    }

    /**
     * Localized display name for one command: the {@code command.<id>} catalog value when
     * present, else a humanized English rendering of the enum constant so a missing
     * translation degrades to readable text instead of a raw id.
     *
     * @param command editor command
     * @param localization plugin localization bundle
     * @return localized command display name
     */
    public static String name(final EditorCommand command, final PluginLocalization localization) {
        return localization.text(key(command), humanize(command.name()));
    }

    /**
     * Splits {@code UNDO_LAST_STEP}-style constants into {@code "Undo Last Step"} words.
     *
     * @param constant uppercase underscore-separated constant name
     * @return title-cased human-readable phrase
     */
    public static String humanize(final String constant) {
        final String[] words = constant.toLowerCase(Locale.ROOT).split("_");
        final StringBuilder text = new StringBuilder(constant.length());
        for (final String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) {
                text.append(word, 1, word.length());
            }
        }
        return text.toString();
    }

    private static EditorCommandService service(final PluginContext context) {
        return context.services()
                .find(EditorCommandService.class)
                .filter(EditorCommandService::isAvailable)
                .orElse(null);
    }

    private static ActionCatalogService catalogService(final PluginContext context) {
        return context.services()
                .find(ActionCatalogService.class)
                .filter(ActionCatalogService::isAvailable)
                .orElse(null);
    }

    private static RecentFileService recentFileService(final PluginContext context) {
        return context.services()
                .find(RecentFileService.class)
                .filter(RecentFileService::isAvailable)
                .orElse(null);
    }

    private static ModelObjectService modelObjectService(final PluginContext context) {
        return context.services()
                .find(ModelObjectService.class)
                .filter(ModelObjectService::isAvailable)
                .orElse(null);
    }

    private static ModelHierarchyQueryService modelHierarchyService(final PluginContext context) {
        return context.services()
                .find(ModelHierarchyQueryService.class)
                .filter(ModelHierarchyQueryService::isAvailable)
                .orElse(null);
    }

    private static WorkspaceService workspaceService(final PluginContext context) {
        return context.services()
                .find(WorkspaceService.class)
                .filter(WorkspaceService::isAvailable)
                .orElse(null);
    }
}
