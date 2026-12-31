package dev.turboism.ui.workspace;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.WorkspaceControlAliases;
import dev.turboism.sdk.ui.workspace.WorkspaceId;
import dev.turboism.sdk.ui.workspace.WorkspaceInfo;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

final class WorkspaceReflectionEngine {
    private static final EditorCallSiteScope<GeneratedWorkspaceReflectionCallSites> CALL_SITE_SCOPE =
            new EditorCallSiteScope<>(
                    GeneratedWorkspaceReflectionCallSites::bind,
                    GeneratedWorkspaceReflectionCallSites::isClosed,
                    GeneratedWorkspaceReflectionCallSites::close);

    // ponytail: 64-entry ceiling; introduce pagination only if exact-host evidence exceeds it.
    static final int MAX_AVAILABLE_WORKSPACES = 64;

    static final int MAX_DEFAULT_LAYOUT_BYTES = 16 * 1024 * 1024;

    static final Set<String> REQUIRED_ALIASES = Set.of(
            WorkspaceControlAliases.CLASS,
            WorkspaceControlAliases.INSTANCE,
            WorkspaceControlAliases.MAIN_FRAME,
            WorkspaceControlAliases.DOCK,
            WorkspaceControlAliases.PALETTE_MANAGER,
            WorkspaceControlAliases.CURRENT,
            WorkspaceControlAliases.PRESET,
            WorkspaceControlAliases.CUSTOM,
            WorkspaceControlAliases.ID,
            WorkspaceControlAliases.NAME,
            WorkspaceControlAliases.VALUE,
            WorkspaceControlAliases.CHANGE,
            WorkspaceControlAliases.UPDATE_DEFAULT,
            WorkspaceControlAliases.RESET_DEFAULT,
            WorkspaceControlAliases.DEFAULT_LAYOUT);

    private final VerifiedMemberResolver resolver;
    private final Runnable onFailure;

    WorkspaceReflectionEngine(final VerifiedMemberResolver resolver) {
        this(resolver, () -> {});
    }

    WorkspaceReflectionEngine(final VerifiedMemberResolver resolver, final Runnable onFailure) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.onFailure = Objects.requireNonNull(onFailure, "onFailure");
    }

    WorkspaceStatus readStatus() {
        try {
            final State state = state();
            if (state == null) return unavailable("workspace.host.unavailable");
            if (state.incomplete) return unavailable("workspace.enumeration.incomplete");
            return new WorkspaceStatus(
                    WorkspaceStatus.Availability.AVAILABLE,
                    Optional.of(state.current.info),
                    state.available.stream().map(value -> value.info).toList(),
                    Optional.empty());
        } catch (RuntimeException ignored) {
            onFailure.run();
            return unavailable("workspace.mapping.failed");
        }
    }

    WorkspaceOperationResult.Outcome switchTo(final WorkspaceId requested) {
        try {
            final State before = state();
            if (before == null) return WorkspaceOperationResult.Outcome.UNAVAILABLE;
            // An incompletely enumerated workspace list must never produce a false NOT_FOUND or a
            // partial AVAILABLE view; fail closed without mutating.
            if (before.incomplete) return WorkspaceOperationResult.Outcome.FAILED;
            if (before.current.info.id().equals(requested)) return WorkspaceOperationResult.Outcome.NO_CHANGE;
            final HostWorkspace target = before.available.stream()
                    .filter(workspace -> workspace.info.id().equals(requested))
                    .findFirst()
                    .orElse(null);
            if (target == null) return WorkspaceOperationResult.Outcome.NOT_FOUND;
            CALL_SITE_SCOPE.call(
                    resolver, GeneratedWorkspaceReflectionCallSites::workspaceDockChange, before.dock, target.hostId);
            final State after = state();
            return after != null && !after.incomplete && after.current.info.id().equals(requested)
                    ? WorkspaceOperationResult.Outcome.CHANGED
                    : WorkspaceOperationResult.Outcome.FAILED;
        } catch (RuntimeException ignored) {
            onFailure.run();
            return WorkspaceOperationResult.Outcome.FAILED;
        }
    }

    WorkspaceOperationResult.Outcome updateDefault() {
        return command(true);
    }

    WorkspaceOperationResult.Outcome resetToDefault() {
        return command(false);
    }

    private WorkspaceOperationResult.Outcome command(final boolean updateDefault) {
        try {
            final State before = state();
            if (before == null) return WorkspaceOperationResult.Outcome.UNAVAILABLE;
            if (before.incomplete) return WorkspaceOperationResult.Outcome.FAILED;
            if (updateDefault && !before.currentCustom) {
                return WorkspaceOperationResult.Outcome.FAILED;
            }
            final byte[] savedBefore = updateDefault ? defaultLayout(before.current) : null;
            if (updateDefault) {
                CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceReflectionCallSites::dockUpdateDefault, before.dock);
            } else {
                CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceReflectionCallSites::dockResetDefault, before.dock);
            }
            final State after = state();
            if (updateDefault) {
                if (after == null
                        || after.incomplete
                        || !after.currentCustom
                        || after.current.hostWorkspace != before.current.hostWorkspace
                        || !after.current.info.id().equals(before.current.info.id())) {
                    return WorkspaceOperationResult.Outcome.FAILED;
                }
                final byte[] savedAfter = defaultLayout(after.current);
                if (savedAfter == null && savedBefore != null) return WorkspaceOperationResult.Outcome.FAILED;
                return java.util.Arrays.equals(savedBefore, savedAfter)
                        ? WorkspaceOperationResult.Outcome.NO_CHANGE
                        : WorkspaceOperationResult.Outcome.CHANGED;
            }
            return after != null && !after.incomplete && after.current.info.id().equals(before.current.info.id())
                    ? WorkspaceOperationResult.Outcome.CHANGED
                    : WorkspaceOperationResult.Outcome.FAILED;
        } catch (RuntimeException ignored) {
            onFailure.run();
            return WorkspaceOperationResult.Outcome.FAILED;
        }
    }

    private State state() {
        final Object app =
                CALL_SITE_SCOPE.callStatic(resolver, GeneratedWorkspaceReflectionCallSites::workspaceAppInstance);
        if (app == null) return null;
        final Object frame =
                CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceReflectionCallSites::workspaceAppMainFrame, app);
        if (frame == null) return null;
        final Object dock =
                CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceReflectionCallSites::workspaceMainFrameDock, frame);
        if (dock == null) return null;
        final Object paletteManager = CALL_SITE_SCOPE.call(
                resolver, GeneratedWorkspaceReflectionCallSites::workspaceDockPaletteManager, dock);
        if (paletteManager == null) return null;
        final HostWorkspace current = workspace(CALL_SITE_SCOPE.call(
                resolver, GeneratedWorkspaceReflectionCallSites::workspacePaletteManagerCurrent, paletteManager));
        if (current == null) return null;

        final LinkedHashMap<WorkspaceId, HostWorkspace> available = new LinkedHashMap<>();
        final int[] traversalBudget = {MAX_AVAILABLE_WORKSPACES - 1};
        boolean incomplete = add(
                available,
                CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceReflectionCallSites::workspaceDockPreset, dock),
                traversalBudget);
        final LinkedHashMap<WorkspaceId, HostWorkspace> custom = new LinkedHashMap<>();
        if (!incomplete) {
            incomplete = add(
                    custom,
                    CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceReflectionCallSites::workspaceDockCustom, dock),
                    traversalBudget);
        }
        final boolean currentCustom =
                custom.containsKey(current.info.id()) && !available.containsKey(current.info.id());
        custom.forEach(available::putIfAbsent);
        available.putIfAbsent(current.info.id(), current);
        return new State(dock, current, List.copyOf(available.values()), incomplete, currentCustom);
    }

    /**
     * Bounded traversal of one host workspace iterable. Returns true when enumeration is
     * incomplete: the iterable still has items after the traversal budget was exhausted, the list
     * itself is missing (null/non-Iterable), or an item has no resolvable workspace identity. Any
     * of these must fail closed instead of producing a partial AVAILABLE view. Detection uses the
     * iterator so no item is consumed after the budget runs out.
     */
    private boolean add(
            final LinkedHashMap<WorkspaceId, HostWorkspace> target, final Object value, final int[] traversalBudget) {
        if (!(value instanceof Iterable<?> values)) return true;
        final java.util.Iterator<?> iterator = values.iterator();
        while (iterator.hasNext() && traversalBudget[0] > 0) {
            traversalBudget[0]--;
            final HostWorkspace workspace = workspace(iterator.next());
            if (workspace == null) return true;
            target.putIfAbsent(workspace.info.id(), workspace);
        }
        return iterator.hasNext();
    }

    private byte[] defaultLayout(final HostWorkspace workspace) {
        final Object value = CALL_SITE_SCOPE.call(
                resolver,
                GeneratedWorkspaceReflectionCallSites::workspaceWorkspaceDefaultLayout,
                workspace.hostWorkspace);
        if (value == null) return null;
        if (!(value instanceof byte[] bytes) || bytes.length > MAX_DEFAULT_LAYOUT_BYTES) {
            throw new IllegalStateException("Workspace default layout is invalid or exceeds the copy limit.");
        }
        return bytes.clone();
    }

    private HostWorkspace workspace(final Object hostWorkspace) {
        if (hostWorkspace == null) return null;
        final Object hostId = CALL_SITE_SCOPE.call(
                resolver, GeneratedWorkspaceReflectionCallSites::workspaceWorkspaceId, hostWorkspace);
        if (hostId == null) return null;
        final Object rawId =
                CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceReflectionCallSites::workspaceIdValue, hostId);
        if (!(rawId instanceof String id) || id.isBlank()) return null;
        final Object rawName = CALL_SITE_SCOPE.call(
                resolver, GeneratedWorkspaceReflectionCallSites::workspaceWorkspaceName, hostWorkspace);
        final String name = rawName instanceof String text && !text.isBlank() ? text : id;
        return new HostWorkspace(hostWorkspace, hostId, new WorkspaceInfo(new WorkspaceId(id), name));
    }

    private static WorkspaceStatus unavailable(final String diagnostic) {
        return new WorkspaceStatus(
                WorkspaceStatus.Availability.UNAVAILABLE, Optional.empty(), List.of(), Optional.of(diagnostic));
    }

    private record HostWorkspace(Object hostWorkspace, Object hostId, WorkspaceInfo info) {}

    private record State(
            Object dock,
            HostWorkspace current,
            List<HostWorkspace> available,
            boolean incomplete,
            boolean currentCustom) {}
}
