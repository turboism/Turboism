package dev.turboism.shell.keybindings;

import dev.turboism.internal.core.KeybindingService;
import java.util.function.Function;
import java.util.function.IntFunction;
import javax.swing.JTable;
import javax.swing.JTextField;

/**
 * Applies targeted-row selection and fallback query filtering when the Keybindings window is
 * opened from an external jump (such as the Command Palette).
 */
public final class KeybindingsTargetSelector {

    private KeybindingsTargetSelector() {}

    /**
     * Selects and scrolls to {@code targetRowId} when present in the Keybindings table, or falls
     * back to filtering by {@code fallbackQuery} with an idle feedback hint when no exact row
     * matches.
     *
     * @param targetRowId keybinding row identifier to select, or {@code null}/blank to fall back
     * @param fallbackQuery query text used to filter the table if {@code targetRowId} is absent
     * @param rowCount total number of rows in the underlying table model
     * @param rowAt accessor returning the {@link KeybindingService.Row} at a given model index
     * @param filterField optional filter text field to pre-populate
     * @param table keybindings table to select and scroll
     * @param applyFilter callback applying the current filter to {@code table}
     * @param updateButtons callback updating action button enabled states after selection
     * @param showFeedback whether to emit an idle status feedback message
     * @param text localized message lookup function
     * @param format localized parameterized message formatting function
     * @param showIdleFeedback sink receiving the resulting idle status message
     * @return {@code true} if {@code targetRowId} was found and targeted, {@code false} if fallback
     *     filtering was applied
     */
    public static boolean selectOrFallback(
            final String targetRowId,
            final String fallbackQuery,
            final int rowCount,
            final IntFunction<KeybindingService.Row> rowAt,
            final JTextField filterField,
            final JTable table,
            final Runnable applyFilter,
            final Runnable updateButtons,
            final boolean showFeedback,
            final Function<String, String> text,
            final java.util.function.BiFunction<String, Object[], String> format,
            final java.util.function.Consumer<String> showIdleFeedback) {
        final int modelIndex = findRowIndex(targetRowId, rowCount, rowAt);
        if (modelIndex >= 0) {
            final KeybindingService.Row targetRow = rowAt.apply(modelIndex);
            final String filterText = targetRow.label().isBlank() ? "" : targetRow.label();
            if (filterField != null) {
                filterField.setText(filterText);
            }
            applyFilter.run();
            int viewIndex = table.convertRowIndexToView(modelIndex);
            if (viewIndex < 0 && filterField != null && !filterField.getText().isEmpty()) {
                filterField.setText("");
                applyFilter.run();
                viewIndex = table.convertRowIndexToView(modelIndex);
            }
            if (viewIndex >= 0) {
                table.setRowSelectionInterval(viewIndex, viewIndex);
                table.scrollRectToVisible(table.getCellRect(viewIndex, 0, true));
                updateButtons.run();
            }
            if (showFeedback) {
                showIdleFeedback.accept(text.apply("keybindings.table.hint"));
            }
            return true;
        }
        final String query = fallbackQuery == null ? "" : fallbackQuery.trim();
        if (filterField != null) {
            filterField.setText(query);
        }
        applyFilter.run();
        if (table != null && table.getRowCount() > 0) {
            table.setRowSelectionInterval(0, 0);
            table.scrollRectToVisible(table.getCellRect(0, 0, true));
            updateButtons.run();
        }
        if (showFeedback) {
            final String hint = query.isEmpty()
                    ? text.apply("keybindings.target.not-found")
                    : format.apply("keybindings.target.not-found.query", new Object[] {query});
            showIdleFeedback.accept(hint);
        }
        return false;
    }

    private static int findRowIndex(
            final String targetRowId, final int rowCount, final IntFunction<KeybindingService.Row> rowAt) {
        if (targetRowId == null || targetRowId.isBlank()) {
            return -1;
        }
        for (int i = 0; i < rowCount; i++) {
            if (targetRowId.equals(rowAt.apply(i).id())) {
                return i;
            }
        }
        return -1;
    }
}
