package dev.turboism.ui.workspace.layout;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.mapping.verification.EmbeddedPanelVerificationManifest;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.ui.workspace.layout.DockComponent;
import dev.turboism.sdk.ui.workspace.layout.PaletteDock;
import dev.turboism.sdk.ui.workspace.layout.PaletteTab;
import dev.turboism.sdk.ui.workspace.layout.SplitDock;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutSnapshot;
import dev.turboism.ui.panel.DockTreeTraversal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Version-neutral read-only workspace dock-layout provider.
 *
 * <p>The whole host chain (app-controller instance to workspace root component) is resolved
 * on every read over the already-verified embedded-panel aliases; any null link or failed
 * mapping yields a typed {@code UNAVAILABLE} snapshot instead of a partial or guessed tree.
 * The dock tree itself is built with the shared {@link DockTreeTraversal} kernel, which
 * attests {@code split.class} / {@code palette-box.class} before expanding and skips unknown
 * component types (for example CPMContentsBox).</p>
 */
public final class VerifiedWorkspaceLayoutHostProvider implements WorkspaceLayoutHostProvider {
    private static final EditorCallSiteScope<GeneratedWorkspaceLayoutCallSites> CALL_SITE_SCOPE =
            new EditorCallSiteScope<>(
                    GeneratedWorkspaceLayoutCallSites::bind,
                    GeneratedWorkspaceLayoutCallSites::isClosed,
                    GeneratedWorkspaceLayoutCallSites::close);

    static final Set<String> REQUIRED_ALIASES = Set.of(
            UiEmbeddedPanelAliases.APP_CONTROLLER_INSTANCE,
            UiEmbeddedPanelAliases.APP_CONTROLLER_MAIN_FRAME,
            UiEmbeddedPanelAliases.MAIN_FRAME_DOCK_MANAGER,
            UiEmbeddedPanelAliases.DOCK_PALETTE_MANAGER,
            UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE,
            UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER,
            UiEmbeddedPanelAliases.ROOT_COMPONENT,
            UiEmbeddedPanelAliases.PALETTE_ID,
            UiEmbeddedPanelAliases.SPLIT_CLASS,
            UiEmbeddedPanelAliases.SPLIT_CONTENTS,
            UiEmbeddedPanelAliases.PALETTE_BOX_CLASS,
            UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES);

    private static final String MAPPING_FAILED = "workspace.layout.mapping.failed";

    private final VerifiedMemberResolver resolver;
    private final DockTreeTraversal traversal;

    /**
     * Creates a new {@code VerifiedWorkspaceLayoutHostProvider} instance.
     *
     * @param resolver the resolver
     */
    public VerifiedWorkspaceLayoutHostProvider(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        if (!supports(resolver)) {
            throw new IllegalArgumentException("resolver is not admitted for workspace layout reads");
        }
        this.traversal = new DockTreeTraversal(resolver);
    }

    /**
     * Checks whether the resolver can read all elements of the workspace layout.
     *
     * @param resolver the resolver
     * @return {@code true} if supports
     */
    public static boolean supports(final VerifiedMemberResolver resolver) {
        return resolver.authorizesFeature(
                EmbeddedPanelVerificationManifest.ADAPTER_SLICE_ID,
                EmbeddedPanelVerificationManifest.CAPABILITY_ID,
                REQUIRED_ALIASES);
    }

    @Override
    public WorkspaceLayoutSnapshot readLayout() {
        try {
            final Object app =
                    CALL_SITE_SCOPE.callStatic(resolver, GeneratedWorkspaceLayoutCallSites::appControllerInstance);
            if (app == null) {
                return mappingFailed();
            }
            final Object mainFrame =
                    CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceLayoutCallSites::appControllerMainFrame, app);
            if (mainFrame == null) {
                return mappingFailed();
            }
            final Object dockManager =
                    CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceLayoutCallSites::mainFrameDockManager, mainFrame);
            if (dockManager == null) {
                return mappingFailed();
            }
            final Object paletteManager =
                    CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceLayoutCallSites::dockPaletteManager, dockManager);
            if (paletteManager == null) {
                return mappingFailed();
            }
            final Object workspace = CALL_SITE_SCOPE.call(
                    resolver, GeneratedWorkspaceLayoutCallSites::paletteManagerCurrentWorkspace, paletteManager);
            if (workspace == null) {
                return mappingFailed();
            }
            final Object rootContainer = CALL_SITE_SCOPE.call(
                    resolver, GeneratedWorkspaceLayoutCallSites::workspaceRootContainer, workspace);
            if (rootContainer == null) {
                return mappingFailed();
            }
            final Object rootComponent =
                    CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceLayoutCallSites::rootComponent, rootContainer);
            if (rootComponent == null) {
                return mappingFailed();
            }
            return new WorkspaceLayoutSnapshot(
                    WorkspaceLayoutSnapshot.Availability.AVAILABLE, buildTree(rootComponent), Optional.empty());
        } catch (RuntimeException failure) {
            return mappingFailed();
        }
    }

    /**
     * Recursive snapshot construction over the shared traversal kernel: palette boxes are
     * leaves (ordered tabs), split containers keep child order, unknown components are
     * skipped, and a subtree without any dock component yields an empty branch.
     */
    private Optional<DockComponent> buildTree(final Object component) {
        if (component == null) {
            return Optional.empty();
        }
        if (traversal.isPaletteBox(component)) {
            return Optional.of(new PaletteDock(paletteTabs(component)));
        }
        if (!traversal.isSplitContainer(component)) {
            return Optional.empty();
        }
        final List<DockComponent> children = new ArrayList<>();
        for (Object child : traversal.splitContents(component)) {
            buildTree(child).ifPresent(children::add);
        }
        return Optional.of(new SplitDock(children));
    }

    private List<PaletteTab> paletteTabs(final Object paletteBox) {
        final Object rawPalettes =
                CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceLayoutCallSites::paletteBoxPalettes, paletteBox);
        if (!(rawPalettes instanceof List<?> palettes)) {
            throw new IllegalStateException("Cubism palette box palettes are not a list");
        }
        final List<PaletteTab> tabs = new ArrayList<>(palettes.size());
        for (Object palette : palettes) {
            tabs.add(new PaletteTab(String.valueOf(
                    CALL_SITE_SCOPE.call(resolver, GeneratedWorkspaceLayoutCallSites::paletteId, palette))));
        }
        return List.copyOf(tabs);
    }

    private static WorkspaceLayoutSnapshot mappingFailed() {
        return new WorkspaceLayoutSnapshot(
                WorkspaceLayoutSnapshot.Availability.UNAVAILABLE, Optional.empty(), Optional.of(MAPPING_FAILED));
    }
}
