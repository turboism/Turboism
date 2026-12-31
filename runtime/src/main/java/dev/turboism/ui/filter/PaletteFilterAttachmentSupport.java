package dev.turboism.ui.filter;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.runtime.CubismLogService;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.ui.host.LogPaletteHostStructure;
import java.awt.Container;
import java.awt.Window;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.text.Document;

/**
 * Package-private collaborator for {@link PaletteFilterHostOperations} handling palette
 * attachment, binding validation/reset, controller resolution, deformer node-source verification,
 * and teardown.
 */
final class PaletteFilterAttachmentSupport {
    private static final EditorCallSiteScope<GeneratedPaletteFilterCallSites> CALL_SITE_SCOPE =
            new EditorCallSiteScope<>(
                    GeneratedPaletteFilterCallSites::bind,
                    GeneratedPaletteFilterCallSites::isClosed,
                    GeneratedPaletteFilterCallSites::close);

    /** Verified Editor-model aliases of the deformer id/name search-text chain. */
    private static final List<String> DEFORMER_ID_NAME_ALIASES = List.of(
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value",
            "cubism.editor-model.parameter-controllable-source.local-name");

    private PaletteFilterAttachmentSupport() {}

    static boolean attach(
            final PaletteFilterHostOperations host,
            final PaletteFilterState state,
            final PaletteFilterRegistry.PaletteFilterContribution contribution,
            final long contributionVersion,
            final boolean allowWindowDiscovery,
            final boolean allowLocalDiscovery,
            final Object localCandidate) {
        if (!bindingIsCurrent(state)) {
            resetBinding(state, true);
        }
        if (state.controller == null) {
            if (!allowWindowDiscovery && !allowLocalDiscovery) {
                return false;
            }
            final Object resolved;
            if (host.controllerResolver != null) {
                resolved = host.controllerResolver.resolve(state.kind);
            } else if (localCandidate != null) {
                resolved = localCandidate;
            } else {
                resolved = resolvePaletteController(host, state.kind, allowWindowDiscovery);
            }
            if (resolved == null) {
                host.lastAttachStatus.put(state.kind, "root-not-found");
                return false;
            }
            state.controller = resolved;
            state.root = resolved instanceof JComponent component ? component : null;
            if (state.root == null) {
                host.lastAttachStatus.put(
                        state.kind, "root-not-swing:" + resolved.getClass().getName());
                resetBinding(state, true);
                return false;
            }
        }
        final boolean installed;
        host.attachCounts[state.kind.ordinal()]++;
        try {
            installed = switch (state.kind) {
                case SCENE -> attachScene(host, state, contribution);
                case LOG -> attachLog(host, state, contribution);
                case PARAMETER -> attachParameter(host, state, contribution);
                case DEFORMER -> attachDeformer(host, state, contribution);
            };
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            host.lastAttachStatus.put(
                    state.kind, "attach-failed:" + failure.getClass().getSimpleName() + ":" + failure.getMessage());
            resetBinding(state, true);
            return false;
        }
        if (!installed) {
            resetBinding(state, true);
        } else {
            state.attached = true;
            state.appliedContributionVersion = contributionVersion;
        }
        return installed;
    }

    /** Validates that the cached binding still refers to live, visible, connected components. */
    static boolean bindingIsCurrent(final PaletteFilterState state) {
        final JComponent root = state.root;
        if (root != null) {
            if (!root.isDisplayable()) {
                return false;
            }
            if (!PaletteComponentFinder.isInVisibleCubismWindow(root)) {
                return false;
            }
        }
        final Container toolbar = state.toolbar;
        if (toolbar != null && (!toolbar.isDisplayable() || !PaletteComponentFinder.isInVisibleCubismWindow(toolbar))) {
            return false;
        }
        final JTable table = state.table;
        if (table != null && (!table.isDisplayable() || !PaletteComponentFinder.isInVisibleCubismWindow(table))) {
            return false;
        }
        final JTextPane textPane = state.sourceTextPane;
        if (textPane != null
                && state.kind != PaletteFilterHostOperations.PaletteKind.LOG
                && (!textPane.isDisplayable() || !PaletteComponentFinder.isInVisibleCubismWindow(textPane))) {
            return false;
        }
        if (state.kind == PaletteFilterHostOperations.PaletteKind.LOG && state.sourceDoc != null) {
            final Document expectedDoc = PaletteLogFilter.isFilterActive(state) ? state.filteredDoc : state.sourceDoc;
            if (state.sourceTextPane == null
                    || expectedDoc == null
                    || state.sourceTextPane.getDocument() != expectedDoc) {
                return false;
            }
            if (!state.sourceTextPane.isDisplayable()
                    || !PaletteComponentFinder.isInVisibleCubismWindow(state.sourceTextPane)) {
                return false;
            }
        }
        if (state.filterBox != null) {
            if (state.kind == PaletteFilterHostOperations.PaletteKind.LOG) {
                if (state.scrollShell != null && state.filterBox.panel.getParent() != state.toolbarPanel) {
                    return false;
                }
            } else if (state.toolbarPlacement == null || !state.toolbarPlacement.isCurrent()) {
                return false;
            }
        }
        for (JButton button : state.toolbarButtons.values()) {
            if (button.getParent() == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Removes injected UI and clears the cached binding. When {@code preserveFilterText} is true
     * the user's keyword survives a re-location; plugin removal/close passes false.
     */
    static void resetBinding(final PaletteFilterState state, final boolean preserveFilterText) {
        PaletteParameterRows.restoreParameterRows(state);
        PaletteToolbarSupport.detachToolbarButtons(state);
        final String filterText = preserveFilterText ? state.filterText : "";
        PaletteToolbarSupport.detachFilterBox(state);
        if (state.sourceDocumentListener != null && state.sourceDoc != null) {
            state.sourceDoc.removeDocumentListener(state.sourceDocumentListener);
        }
        if (state.sourceTextPane != null
                && state.filteredDoc != null
                && state.sourceTextPane.getDocument() == state.filteredDoc) {
            state.sourceTextPane.setDocument(state.sourceDoc);
        }
        if (state.wrapper != null && state.scrollShell != null) {
            final Container parent = state.wrapper.getParent();
            if (parent != null) {
                LogPaletteHostStructure.replaceComponent(parent, state.wrapper, state.scrollShell);
            }
        }
        // Advance generation first so any queued coalesced tree-filter EDT callback becomes a no-op
        // and cannot re-install a FilteredTreeModel onto a detached or re-bound JTree.
        state.treeFilterGeneration++;
        state.treeFilterScheduled = false;
        if (state.filteredTreeModel != null) {
            if (state.tree != null && state.treeModel != null && state.tree.getModel() == state.filteredTreeModel) {
                state.tree.setModel(state.treeModel);
                PaletteComponentFinder.refreshTableModel(state.table);
            }
            state.filteredTreeModel.dispose();
            state.filteredTreeModel = null;
        }
        state.controller = null;
        state.scenePalette = null;
        state.root = null;
        state.table = null;
        state.sourceTextPane = null;
        state.sourceDoc = null;
        state.filteredDoc = null;
        state.sourceDocumentListener = null;
        state.mirroringToSource = false;
        state.viewport = null;
        state.scrollShell = null;
        state.wrapper = null;
        state.toolbarPanel = null;
        state.toolbar = null;
        state.filterBox = null;
        state.levelPanel = null;
        state.infoButton = null;
        state.warnButton = null;
        state.errorButton = null;
        // Level toggles survive re-binding: they are user preferences, not binding state.
        // (kept out of reset so the log filter state persists across reconciles)
        state.tree = null;
        state.treeModel = null;
        state.unfilteredExpandedPaths = List.of();
        state.tableModel = null;
        state.rows = List.of();
        state.parameterFilterStamp = null;
        state.originalRowVisibility.clear();
        state.lastKeyword = "";
        PaletteLogFilter.resetLogSyncState(state);
        state.filterText = filterText;
        state.attached = false;
        state.appliedContributionVersion = -1L;
    }

    /**
     * Resolves the palette root per kind using 5.3.02 structural anchors rather than a uniform
     * class-name substring scan.
     */
    private static Object resolvePaletteController(
            final PaletteFilterHostOperations host,
            final PaletteFilterHostOperations.PaletteKind kind,
            final boolean allowFallbackScan) {
        if (kind == PaletteFilterHostOperations.PaletteKind.PARAMETER) {
            final JComponent root = PaletteParameterRows.findParameterRowsRoot(host);
            if (root != null) {
                return root;
            }
        }
        if (!allowFallbackScan) {
            return null;
        }
        switch (kind) {
            case SCENE -> {
                final JTable remembered = PaletteComponentFinder.findRememberedSceneTable();
                if (remembered != null) {
                    return remembered;
                }
            }
            case DEFORMER -> {
                final JTable table =
                        PaletteComponentFinder.findTreeTable(CubismPaletteHostProfile.DEFORMER_TABLE_PREFIX);
                if (table != null) {
                    return table;
                }
            }
            case PARAMETER -> {
                // Already attempted above without scanning Window.getWindows().
            }
            case LOG -> {
                final JTextPane pane = LogPaletteHostStructure.findLogTextPane();
                if (pane != null) {
                    return pane;
                }
            }
        }
        // Fallback: class-path hint scan (kept for unknown shapes; fails closed otherwise).
        host.incrementWindowFallbackScans();
        for (Window window : Window.getWindows()) {
            // A window that is not showing cannot display a palette; skipping it
            // prunes the host's cached hidden dialogs from the idle poll.
            if (!window.isShowing()) continue;
            final Object root = PaletteComponentFinder.findPaletteRoot(window, kind, null);
            if (root != null) {
                return root;
            }
        }
        return null;
    }

    private static boolean attachScene(
            final PaletteFilterHostOperations host,
            final PaletteFilterState state,
            final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        final JComponent component = state.root;
        if (component == null) return false;
        final JTable table =
                component instanceof JTable tableValue ? tableValue : PaletteComponentFinder.findTable(component);
        if (table == null) {
            host.lastAttachStatus.put(
                    state.kind,
                    "scene-table-not-found root=" + component.getClass().getName());
            return false;
        }
        final Container toolbar = PaletteComponentFinder.findToolbarContainer(table);
        if (toolbar == null) {
            host.lastAttachStatus.put(
                    state.kind,
                    "scene-toolbar-not-found table=" + table.getClass().getName());
            return false;
        }
        state.table = table;
        state.root = table;
        state.toolbar = toolbar;
        if (contribution != null) {
            final Object palette = PaletteSceneFilter.reverseResolvePalette(table);
            if (palette == null) {
                host.lastAttachStatus.put(
                        state.kind,
                        "scene-palette-not-found table=" + table.getClass().getName());
                return false;
            }
            state.scenePalette = palette;
            PaletteToolbarSupport.ensureFilterBox(host, state, toolbar, contribution, text -> {
                if (host.isApplyingViewState()) return;
                state.filterText = PaletteFilterHostOperations.normalize(text);
                state.lastKeyword = state.filterText;
                if (host.sceneFilterSink != null) host.sceneFilterSink.setSceneFilter(state.filterText);
            });
            if (host.sceneFilterSink != null && !Objects.equals(state.lastKeyword, state.filterText)) {
                state.lastKeyword = state.filterText;
                host.sceneFilterSink.setSceneFilter(state.filterText);
            }
        } else {
            PaletteToolbarSupport.detachFilterBox(state);
        }
        PaletteToolbarSupport.syncToolbarButtons(host, state, toolbar);
        host.lastAttachStatus.put(
                state.kind,
                "attached table=" + table.getClass().getName() + " toolbar="
                        + toolbar.getClass().getName());
        return true;
    }

    private static boolean attachDeformer(
            final PaletteFilterHostOperations host,
            final PaletteFilterState state,
            final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        final JComponent component = state.root;
        if (component == null) return false;
        final JTable table =
                component instanceof JTable tableValue ? tableValue : PaletteComponentFinder.findTable(component);
        if (table == null) {
            host.lastAttachStatus.put(
                    state.kind,
                    "deformer-table-not-found root=" + component.getClass().getName());
            return false;
        }
        final Container toolbar = PaletteComponentFinder.findToolbarContainer(table);
        if (toolbar == null) {
            host.lastAttachStatus.put(
                    state.kind,
                    "deformer-toolbar-not-found table=" + table.getClass().getName());
            return false;
        }
        state.table = table;
        state.toolbar = toolbar;
        if (contribution != null) {
            final JTree tree = PaletteComponentFinder.extractTree(table);
            if (tree == null) {
                host.lastAttachStatus.put(
                        state.kind,
                        "deformer-tree-not-found table=" + table.getClass().getName());
                return false;
            }
            state.tree = tree;
            if (state.treeModel == null) state.treeModel = tree.getModel();
            final String nodeSourceUnavailable = nodeSourceUnavailableDiagnostic(host);
            if (nodeSourceUnavailable != null) {
                host.lastAttachStatus.put(state.kind, nodeSourceUnavailable);
                return false;
            }
            PaletteToolbarSupport.ensureFilterBox(host, state, toolbar, contribution, text -> {
                if (host.isApplyingViewState()) return;
                state.filterText = PaletteFilterHostOperations.normalize(text);
                PaletteTreeFilter.scheduleTreeFilter(host, state, text);
            });
            PaletteTreeFilter.applyTreeFilter(host, state, tree, state.filterText);
        } else {
            if (state.tree != null) PaletteTreeFilter.restoreOriginalDeformerTree(state, state.tree);
            PaletteToolbarSupport.detachFilterBox(state);
        }
        PaletteToolbarSupport.syncToolbarButtons(host, state, toolbar);
        host.lastAttachStatus.put(
                state.kind,
                "attached table=" + table.getClass().getName() + " toolbar="
                        + toolbar.getClass().getName());
        return true;
    }

    private static boolean attachParameter(
            final PaletteFilterHostOperations host,
            final PaletteFilterState state,
            final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        final JComponent component = state.root;
        if (component == null) return false;
        final Container toolbar = PaletteComponentFinder.findParameterToolbar(component);
        if (toolbar == null) {
            host.lastAttachStatus.put(
                    state.kind,
                    "parameter-toolbar-not-found root=" + component.getClass().getName());
            return false;
        }
        state.toolbar = toolbar;
        if (contribution != null) {
            if (!PaletteParameterRows.captureRows(host, state, component)) {
                host.lastAttachStatus.put(
                        state.kind,
                        "parameter-rows-not-found root=" + component.getClass().getName());
                return false;
            }
            final Container filterAnchor = PaletteComponentFinder.findParameterFilterAnchor(component, toolbar);
            PaletteToolbarSupport.ensureFilterBox(host, state, filterAnchor, contribution, text -> {
                if (host.isApplyingViewState()) return;
                PaletteParameterRows.refreshAndApplyParameterFilter(host, state, text);
            });
            PaletteParameterRows.applyParameterFilter(state, state.filterText);
        } else {
            PaletteParameterRows.restoreParameterRows(state);
            PaletteToolbarSupport.detachFilterBox(state);
        }
        PaletteToolbarSupport.syncToolbarButtons(host, state, toolbar);
        host.lastAttachStatus.put(
                state.kind,
                "attached root=" + component.getClass().getName() + " toolbar="
                        + toolbar.getClass().getName());
        return true;
    }

    private static boolean attachLog(
            final PaletteFilterHostOperations host,
            final PaletteFilterState state,
            final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        if (contribution == null && (state.sourceDoc != null || state.filteredDoc != null)) {
            resetBinding(state, true);
            return false;
        }
        if (contribution != null
                && state.sourceDoc != null
                && state.sourceTextPane != null
                && state.sourceTextPane.isDisplayable()) {
            final Document expectedDoc = PaletteLogFilter.isFilterActive(state) ? state.filteredDoc : state.sourceDoc;
            if (expectedDoc != null && state.sourceTextPane.getDocument() == expectedDoc) {
                PaletteToolbarSupport.syncToolbarButtons(host, state, state.toolbarPanel);
                if (PaletteLogFilter.isFilterActive(state)) {
                    PaletteLogFilter.refreshFilteredLogText(state);
                }
                return true;
            }
        }
        final JComponent component = state.root;
        if (component == null) return false;
        final JTextPane textPane =
                component instanceof JTextPane pane ? pane : PaletteComponentFinder.findTextPane(component);
        if (textPane == null) {
            host.lastAttachStatus.put(
                    state.kind,
                    "log-textpane-not-found root=" + component.getClass().getName());
            return false;
        }
        final JViewport viewport = LogPaletteHostStructure.findAncestorViewport(textPane);
        if (viewport == null || viewport.getParent() == null) {
            host.lastAttachStatus.put(state.kind, "log-scrollshell-not-found");
            return false;
        }
        final Container scrollShell = viewport.getParent();
        state.sourceTextPane = textPane;
        state.viewport = viewport;
        state.scrollShell = scrollShell;
        PaletteLogFilter.ensureLogToolbar(host, state, scrollShell, contribution);
        PaletteToolbarSupport.syncToolbarButtons(host, state, state.toolbarPanel);
        if (contribution != null) {
            state.sourceDoc = textPane.getDocument();
            PaletteLogFilter.installFilteredDocument(state);
            PaletteLogFilter.refreshFilteredLogText(state);
        }
        host.lastAttachStatus.put(
                state.kind,
                "attached pane=" + textPane.getClass().getName()
                        + " scrollShell=" + scrollShell.getClass().getName()
                        + " filter=" + (contribution != null));
        return true;
    }

    /**
     * Search text for one deformer-tree node. The node->source accessor comes from the bound
     * ui-control-appearance record (alias {@code cubism.ui-control-appearance.part.node-source}),
     * so the accessor member name follows the verified release instead of a version map in this
     * layer.
     */
    static String deformerNodeSearchText(final PaletteFilterHostOperations host, final Object node) {
        final VerifiedMemberResolver resolver = host.parameterRowsResolver;
        if (resolver == null) {
            return "";
        }
        final VerifiedMemberResolver appearance = host.controlAppearanceResolver;
        final Optional<DeformerNodeSourceProfile> profile = DeformerNodeSourceProfile.forResolver(appearance);
        if (appearance == null || profile.isEmpty()) {
            return "";
        }
        final Object source;
        try {
            source = CALL_SITE_SCOPE.call(appearance, GeneratedPaletteFilterCallSites::partNodeSource, node);
        } catch (VerifiedAccessException unreadableNode) {
            // Per-node fail closed: an unresolvable node simply does not match the keyword.
            return "";
        }
        if (source == null || source == node) {
            return "";
        }
        final StringBuilder builder = new StringBuilder();
        try {
            final Object id = CALL_SITE_SCOPE.call(
                    resolver, GeneratedPaletteFilterCallSites::parameterControllableSourceId, source);
            if (id == null) {
                return "";
            }
            PaletteFilterHostOperations.appendToken(
                    builder,
                    PaletteFilterHostOperations.text(
                            CALL_SITE_SCOPE.call(resolver, GeneratedPaletteFilterCallSites::idValue, id)));
            PaletteFilterHostOperations.appendToken(
                    builder,
                    PaletteFilterHostOperations.text(CALL_SITE_SCOPE.call(
                            resolver, GeneratedPaletteFilterCallSites::parameterControllableSourceLocalName, source)));
        } catch (VerifiedAccessException perNodeFailure) {
            // Per-node fail closed: an unresolvable node simply does not match the keyword.
            return "";
        }
        return builder.toString();
    }

    /**
     * Binding-period guard for deformer tree filtering. Returns a fail-closed diagnostic when
     * filtering must not run, {@code null} when the exact-version node->source accessor binding
     * and the whole id/name chain are available.
     */
    static String nodeSourceUnavailableDiagnostic(final PaletteFilterHostOperations host) {
        final VerifiedMemberResolver resolver = host.parameterRowsResolver;
        if (resolver == null) {
            return "tree-filter:node-source-unavailable resolver=unbound";
        }
        final VerifiedMemberResolver appearance = host.controlAppearanceResolver;
        if (appearance == null) {
            return "tree-filter:node-source-unavailable control-appearance=unbound";
        }
        final Optional<DeformerNodeSourceProfile> profile = DeformerNodeSourceProfile.forResolver(appearance);
        if (profile.isEmpty()) {
            return "tree-filter:node-source-unavailable version=" + appearance.admittedCubismVersion();
        }
        if (!nodeSourceAccessorResolvable(appearance, profile.get())) {
            return "tree-filter:node-source-unavailable accessor="
                    + profile.get().accessorName() + " class=" + profile.get().ownerBinaryName();
        }
        // The whole id/name chain must be present in the verified plan; a missing alias would
        // make every node search text empty and silently collapse the tree.
        for (String alias : DEFORMER_ID_NAME_ALIASES) {
            try {
                resolver.verifiedSelector(alias);
            } catch (VerifiedAccessException missingAlias) {
                return "tree-filter:node-source-unavailable alias=" + alias;
            }
        }
        return null;
    }

    /**
     * Binding-period validation in the attested host class loader: the record-pinned owner class
     * must load, declare the exact accessor name with no parameters, return {@code Object} (pinned
     * descriptor {@code ()Ljava/lang/Object;}), and be accessible.
     */
    private static boolean nodeSourceAccessorResolvable(
            final VerifiedMemberResolver appearance, final DeformerNodeSourceProfile profile) {
        try {
            final Class<?> owner = HostClassCache.load(appearance.hostClassLoader(), profile.ownerBinaryName(), false);
            final Method accessor = HostHandleBinder.declaredMethodMember(owner, profile.accessorName());
            if (accessor.getParameterCount() != 0
                    || accessor.getReturnType() != Object.class
                    || !accessor.getDeclaringClass().equals(owner)) {
                return false;
            }
            // HostHandleBinder.declaredMethod already opened reflective access; reaching here
            // confirms the no-arg instance accessor is resolvable and accessible.
            return true;
        } catch (ClassNotFoundException
                | NoSuchMethodException
                | InaccessibleObjectException
                | LinkageError
                | SecurityException unavailable) {
            return false;
        }
    }

    static void detach(final PaletteFilterHostOperations host, final PaletteFilterState state) {
        if (state == null) {
            return;
        }
        resetBinding(state, false);
        if (state.kind == PaletteFilterHostOperations.PaletteKind.LOG && host.cubismLogService != null) {
            host.cubismLogService.setFilter(CubismLogService.LogFilter.all());
        }
    }
}
