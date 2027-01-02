package dev.turboism.ui.filter;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.JTable;

/** Scene-palette keyword filtering against the scene document list. */
final class PaletteSceneFilter {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_REVERSE_RESOLVE_PALETTE_PALETTE = hostSymbol("reverseResolvePalette.palette");

    private static final String HOST_SCENE_DOCS_VALUE = hostSymbol("sceneDocs.value");
    private static final String HOST_TABLE_DATA_VALUE = hostSymbol("tableData.value");

    private PaletteSceneFilter() {}

    static void applySceneFilter(
            final PaletteFilterHostOperations host, final PaletteFilterState state, final String text) {
        // Scene filtering now belongs to the scene table host (single owner).
        // This path is retained only for evidence when no sink is bound.
        if (host.sceneFilterSink == null) {
            host.lastAttachStatus.put(state.kind, "scene-filter:no-sink");
        }
    }

    static void applySceneFilterUnsafe(
            final PaletteFilterHostOperations host, final PaletteFilterState state, final String text) {
        final JTable table = state.table;
        final Object palette = state.scenePalette;
        if (table == null || palette == null) {
            host.lastAttachStatus.put(state.kind, "scene-filter:no-binding");
            return;
        }
        final List<Object> documents = sceneDocs(palette);
        final List<Object> rows = tableData(palette);
        if (documents.isEmpty() && rows != null && !rows.isEmpty()) {
            host.lastAttachStatus.put(state.kind, "scene-filter:no-docs cells=" + rows.size());
            return;
        }
        final String keyword = PaletteFilterHostOperations.normalize(text);
        final List<Object> visibleDocs = new ArrayList<>();
        for (Object document : documents) {
            if (matchesSceneDocument(document, keyword)) {
                visibleDocs.add(document);
            }
        }
        final int totalDocs = documents.size();
        if (rows != null) {
            rewriteTableRows(rows, visibleDocs);
        }
        PaletteComponentFinder.fireTableChanged(table);
        final int cells = rows == null ? -1 : rows.size();
        host.lastAttachStatus.put(
                state.kind,
                "scene-filter keyword=" + keyword
                        + " totalDocs=" + totalDocs + " visibleDocs=" + visibleDocs.size()
                        + " cells=" + cells
                        + " model=" + table.getModel().getClass().getName());
    }

    static boolean matchesSceneDocument(final Object document, final String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            return true;
        }
        final Object source = PaletteFilterHostOperations.invoke(document, "getSceneSource");
        final Object movieInfo = source == null ? null : PaletteFilterHostOperations.invoke(source, "getMovieInfo");
        final String haystack = (PaletteFilterHostOperations.text(
                                PaletteFilterHostOperations.invoke(source, "getSceneName"))
                        + "\n"
                        + PaletteFilterHostOperations.text(
                                PaletteFilterHostOperations.invoke(movieInfo, "getDisplayDuration"))
                        + "\n"
                        + PaletteFilterHostOperations.text(PaletteFilterHostOperations.invoke(source, "getTag")))
                .toLowerCase(Locale.ROOT);
        return haystack.contains(keyword);
    }

    // instanceof List<?> verifies the host scene-docs list before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    static List<Object> sceneDocs(final Object palette) {
        final Object value = PaletteFilterHostOperations.invoke(
                PaletteFilterHostOperations.invoke(palette, HOST_SCENE_DOCS_VALUE), "getSceneDocs");
        return value instanceof List<?> list ? (List<Object>) list : List.of();
    }

    // instanceof List<?> verifies the host table-data list before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    static List<Object> tableData(final Object palette) {
        final Object value = PaletteFilterHostOperations.field(palette, HOST_TABLE_DATA_VALUE);
        return value instanceof List<?> list ? (List<Object>) list : null;
    }

    /** Rewrites the scene display cells (name/duration/tag per document) matching the validated host path. */
    static void rewriteTableRows(final List<Object> rows, final List<Object> documents) {
        rows.clear();
        for (Object document : documents) {
            final Object source = PaletteFilterHostOperations.invoke(document, "getSceneSource");
            rows.add(PaletteFilterHostOperations.text(PaletteFilterHostOperations.invoke(source, "getSceneName")));
            final Object movieInfo = PaletteFilterHostOperations.invoke(source, "getMovieInfo");
            final Object duration = PaletteFilterHostOperations.invoke(movieInfo, "getDisplayDuration");
            rows.add(duration instanceof Number ? String.valueOf(((Number) duration).intValue()) : "0");
            rows.add(PaletteFilterHostOperations.text(PaletteFilterHostOperations.invoke(source, "getTag")));
        }
    }

    /** Reverses a Scene palette controller from its table (scene-table host property or native listener field "a"). */
    static Object reverseResolvePalette(final JTable table) {
        final Object remembered = table.getClientProperty(PaletteComponentFinder.SCENE_PALETTE_PROPERTY);
        if (remembered instanceof java.lang.ref.WeakReference<?> reference && reference.get() != null) {
            return reference.get();
        }
        for (java.awt.event.MouseListener listener : table.getMouseListeners()) {
            if (listener != null
                    && listener.getClass().getName().equals(CubismPaletteHostProfile.SCENE_LISTENER_CLASS)) {
                final Object palette =
                        PaletteFilterHostOperations.field(listener, HOST_REVERSE_RESOLVE_PALETTE_PALETTE);
                if (palette != null) {
                    return palette;
                }
            }
        }
        return null;
    }
}
