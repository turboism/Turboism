package dev.turboism.adapter.cubism.workspace;

import dev.turboism.mapping.verification.RecentPreviewAliases;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.awt.Component;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import javax.swing.JMenu;
import javax.swing.JMenuItem;

/**
 * Shared verified selector chain for the Recent Files menu: app controller → main
 * frame → window → menu bar → menus → Swing peer. Used by the recent-file list,
 * preview capture, and hover-popup host operations so all three agree on the same
 * reviewed host roots.
 */
final class RecentMenuChain {

    static final Set<String> PROJECT_ALIASES = Set.of(
            RecentPreviewAliases.APP_CONTROLLER_INSTANCE,
            RecentPreviewAliases.APP_CONTROLLER_CURRENT_DOCUMENT,
            RecentPreviewAliases.APP_CONTROLLER_VIEW_CONTEXT_HISTORY,
            RecentPreviewAliases.VIEW_CONTEXT_DOCUMENT,
            RecentPreviewAliases.DOCUMENT_FILE_CONTENT,
            RecentPreviewAliases.FILE_CONTENT_FILE);

    static final Set<String> PANEL_ALIASES = Set.of(
            RecentPreviewAliases.UI_PANEL_APP_CONTROLLER_INSTANCE,
            RecentPreviewAliases.UI_PANEL_APP_CONTROLLER_MAIN_FRAME,
            RecentPreviewAliases.UI_PANEL_MAIN_FRAME_WINDOW,
            RecentPreviewAliases.UI_PANEL_WINDOW_MENU_BAR,
            RecentPreviewAliases.UI_PANEL_MENU_BAR_MENUS,
            RecentPreviewAliases.UI_PANEL_MENU_SWING);

    static final Set<String> FILE_LABELS = Set.of("file", "ファイル", "文件", "파일");
    static final Set<String> RECENT_LABELS =
            Set.of("recent", "recent files", "open recent", "最近使用したファイル", "最近的文件", "最近使用的文件", "최근 파일");
    static final String MODEL_PROJECT_EXTENSION = ".cmo3";
    static final String ANIMATION_PROJECT_EXTENSION = ".can3";

    private RecentMenuChain() {}

    /** Verified window root of the main frame; null when the chain is unavailable. */
    static Object resolveWindow(final VerifiedMemberResolver panelResolver) {
        final Object app = VerifiedProjectWorkspaceHostOperations.PANEL_CALL_SITES.callStatic(
                panelResolver, GeneratedWorkspacePanelCallSites::appControllerInstance);
        final Object mainFrame = VerifiedProjectWorkspaceHostOperations.PANEL_CALL_SITES.call(
                panelResolver, GeneratedWorkspacePanelCallSites::appControllerMainFrame, app);
        return VerifiedProjectWorkspaceHostOperations.PANEL_CALL_SITES.call(
                panelResolver, GeneratedWorkspacePanelCallSites::mainFrameWindow, mainFrame);
    }

    /**
     * Current project file path via the verified project chain; null when unsaved/unavailable.
     *
     * <p>The current-document member reads the focused view context, which reviewed 5.2
     * hosts clear once focus leaves the document view (e.g. a title-bar click before
     * File→Recent). In that case the verified view-context history still names the most
     * recently activated document view, so its document is used instead — the same
     * document the host considers current once focus returns. The fallback stays
     * fail-closed: an empty history or an unresolvable document still yields null.</p>
     */
    static Path currentProjectPath(final VerifiedMemberResolver projectResolver) {
        final Object app = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.callStatic(
                projectResolver, GeneratedProjectWorkspaceCallSites::instance);
        Object document = app == null
                ? null
                : VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                        projectResolver, GeneratedProjectWorkspaceCallSites::currentDocument, app);
        if (document == null) document = lastActiveDocument(projectResolver, app);
        if (document == null) return null;
        final Object content = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                projectResolver, GeneratedProjectWorkspaceCallSites::fileContent, document);
        if (content == null) return null;
        final Object raw = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                projectResolver, GeneratedProjectWorkspaceCallSites::file, content);
        if (!(raw instanceof File file)) return null;
        return normalizeExistingProject(file.toPath());
    }

    /**
     * Document of the most recently activated view context. The host moves each
     * activated context to the tail of its view-context history and removes closed
     * documents' contexts, so the last element is the document the user last worked
     * in even while no view holds focus. Null when the history is empty, is not the
     * verified list shape, or its tail context is null.
     */
    private static Object lastActiveDocument(final VerifiedMemberResolver projectResolver, final Object app) {
        if (app == null) return null;
        final Object history = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.readField(
                projectResolver, GeneratedProjectWorkspaceCallSites::viewContextHistory, app);
        if (!(history instanceof List<?> contexts) || contexts.isEmpty()) return null;
        final Object context = contexts.get(contexts.size() - 1);
        return context == null
                ? null
                : VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                        projectResolver, GeneratedProjectWorkspaceCallSites::document, context);
    }

    /** Paths of the existing files listed in the Recent menu, in menu order. */
    static List<Path> recentPaths(final VerifiedMemberResolver panelResolver, final Object window) {
        final JMenu recent = recentMenu(panelResolver, window);
        return recent == null ? List.of() : pathsFrom(recent);
    }

    /** The Recent submenu (Swing peer) of the host File menu, or null. */
    static JMenu recentMenu(final VerifiedMemberResolver panelResolver, final Object window) {
        final Object menuBar = VerifiedProjectWorkspaceHostOperations.PANEL_CALL_SITES.call(
                panelResolver, GeneratedWorkspacePanelCallSites::windowMenuBar, window);
        final Object rawMenus = VerifiedProjectWorkspaceHostOperations.PANEL_CALL_SITES.call(
                panelResolver, GeneratedWorkspacePanelCallSites::menuBarMenus, menuBar);
        if (!(rawMenus instanceof Iterable<?> menus)) return null;
        for (Object menu : menus) {
            final Object peer = VerifiedProjectWorkspaceHostOperations.PANEL_CALL_SITES.call(
                    panelResolver, GeneratedWorkspacePanelCallSites::menuSwing, menu);
            if (peer instanceof JMenu swing && isFileLabel(swing.getText())) {
                final JMenu recent = findRecentMenu(swing);
                if (recent != null) return recent;
            }
        }
        return null;
    }

    /** The Recent submenu of a File menu, or null. */
    static JMenu findRecentMenu(final JMenu fileMenu) {
        for (Component component : fileMenu.getMenuComponents()) {
            if (component instanceof JMenu menu && isRecentLabel(menu.getText())) return menu;
        }
        return null;
    }

    /** Existing-file paths of the Recent menu items, deduplicated, in menu order. */
    static List<Path> pathsFrom(final JMenu recentMenu) {
        final LinkedHashMap<String, Path> unique = new LinkedHashMap<>();
        for (Component component : recentMenu.getMenuComponents()) {
            if (!(component instanceof JMenuItem item)) continue;
            final Path path = firstExistingPath(item.getActionCommand(), item.getToolTipText(), item.getText());
            if (path != null) unique.putIfAbsent(pathKey(path), path);
        }
        return List.copyOf(unique.values());
    }

    /** Legacy-compatible, fail-closed extraction from action command, tooltip, or label text. */
    static Path firstExistingPath(final String... candidates) {
        Path relativeFallback = null;
        boolean hasAbsoluteCandidate = false;
        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) continue;
            for (String value : pathCandidates(candidate)) {
                final boolean absolute;
                try {
                    absolute = Path.of(sanitizeCandidate(value)).isAbsolute();
                } catch (RuntimeException invalid) {
                    continue;
                }
                final Path path = existingProjectPath(value);
                if (absolute) {
                    hasAbsoluteCandidate = true;
                    if (path != null) return path;
                } else if (relativeFallback == null) {
                    relativeFallback = path;
                }
            }
        }
        return hasAbsoluteCandidate ? null : relativeFallback;
    }

    private static List<String> pathCandidates(final String value) {
        final ArrayList<String> candidates = new ArrayList<>(5);
        candidates.add(value);
        final int close = value.lastIndexOf(']');
        final int open = close < 0 ? -1 : value.lastIndexOf('[', close);
        if (open >= 0 && close > open + 1) candidates.add(value.substring(open + 1, close));
        addSuffix(candidates, value, '\t');
        addSuffix(candidates, value, '|');
        addSuffix(candidates, value, '\n');
        return candidates;
    }

    private static void addSuffix(final List<String> candidates, final String value, final char separator) {
        final int index = value.lastIndexOf(separator);
        if (index >= 0 && index + 1 < value.length()) candidates.add(value.substring(index + 1));
    }

    static Path existingProjectPath(final String value) {
        final String candidate = sanitizeCandidate(value);
        if (candidate.isEmpty()) return null;
        try {
            return normalizeExistingProject(Path.of(candidate));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String sanitizeCandidate(final String value) {
        String path = Objects.toString(value, "").replace('\u0000', ' ').trim();
        if (path.isEmpty()) return "";
        while (path.length() >= 2
                && (path.startsWith("\"") && path.endsWith("\"") || path.startsWith("'") && path.endsWith("'"))) {
            path = path.substring(1, path.length() - 1).trim();
        }
        if (path.startsWith("\\\\?\\")) path = path.substring(4);
        return path;
    }

    private static Path normalizeExistingProject(final Path path) {
        final Path normalized = path.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) return null;
        final String name = Objects.toString(normalized.getFileName(), "").toLowerCase(Locale.ROOT);
        return name.endsWith(MODEL_PROJECT_EXTENSION) || name.endsWith(ANIMATION_PROJECT_EXTENSION) ? normalized : null;
    }

    /** Returns whether {@code path} points to a Cubism animation project file ({@code .can3}). */
    static boolean isAnimationProject(final Path path) {
        if (path == null) {
            return false;
        }
        final String name = Objects.toString(path.getFileName(), "").toLowerCase(Locale.ROOT);
        return name.endsWith(ANIMATION_PROJECT_EXTENSION);
    }

    static String pathKey(final Path path) {
        return path.toAbsolutePath().normalize().toString().replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    static String normalizeLabel(final String value) {
        return Objects.toString(value, "")
                .trim()
                .toLowerCase(Locale.ROOT)
                .replace("…", "")
                .replace("...", "")
                .replaceAll("\\(&.\\)$", "")
                .replace("&", "")
                .trim();
    }

    private static boolean isFileLabel(final String value) {
        return FILE_LABELS.contains(normalizeLabel(value));
    }

    static boolean isRecentLabel(final String value) {
        final String label = normalizeLabel(value);
        return RECENT_LABELS.contains(label)
                || label.contains("recent")
                || label.contains("最近")
                || label.contains("최근");
    }
}
