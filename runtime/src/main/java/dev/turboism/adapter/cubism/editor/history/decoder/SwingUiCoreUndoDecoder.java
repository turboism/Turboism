package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_VALUE_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.formatValue;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isLazyPrimitiveAfterPopulated;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.swing.JTable;
import javax.swing.undo.UndoableEdit;

/**
 * Read-only Tier-2 decoder for Swing UI table edits and Swing Core state-snapshot edits.
 */
final class SwingUiCoreUndoDecoder {

    private static final String TABLE_CELL_CLASS =
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.class";
    private static final String TABLE_CELL_ROW =
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.row";
    private static final String TABLE_CELL_COL =
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.column";
    private static final String TABLE_CELL_BEFORE =
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.before";
    private static final String TABLE_CELL_AFTER =
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.after";

    private static final String TABLE_BATCH_CLASS =
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-e.class";
    private static final String TABLE_BATCH_EDITS =
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-e.edits";

    private static final String CORE_STATE_CLASS =
            "cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.class";
    private static final String CORE_STATE_TARGET =
            "cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.target";
    private static final String CORE_STATE_BEFORE =
            "cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.before";
    private static final String CORE_STATE_AFTER =
            "cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.after";

    private static final Set<String> TABLE_CELL_ALIASES =
            Set.of(TABLE_CELL_CLASS, TABLE_CELL_ROW, TABLE_CELL_COL, TABLE_CELL_BEFORE, TABLE_CELL_AFTER);
    private static final Set<String> TABLE_CELL_LIVE_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.SWING_UI_CELL_EDIT_TABLE_ALIAS);
    private static final Set<String> TABLE_BATCH_ALIASES = Set.of(TABLE_BATCH_CLASS, TABLE_BATCH_EDITS);
    private static final Set<String> CORE_STATE_ALIASES =
            Set.of(CORE_STATE_CLASS, CORE_STATE_TARGET, CORE_STATE_BEFORE, CORE_STATE_AFTER);
    private static final String UNSET_VALUE = HistoryVocabulary.encodeValueToken("UNSET");

    static Set<String> declaredTargetTypes() {
        return Set.of("SWING_TABLE_CELL", "SWING_TABLE", "SWING_STATE");
    }

    static Set<String> declaredProperties() {
        return Set.of("tableCell", "tableEdits", "state");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(
                "history.swing.swing-ui.cell-partial",
                "history.swing.swing-ui.batch-partial",
                "history.swing.swing-core.state-partial");
    }

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.registerContextual(
                TABLE_CELL_CLASS, TABLE_CELL_ALIASES, this::decodeTableCell, this::extractTableCellTarget);
        registrar.register(TABLE_BATCH_CLASS, TABLE_BATCH_ALIASES, this::decodeTableBatch);
        registrar.registerContextual(
                CORE_STATE_CLASS,
                CORE_STATE_ALIASES,
                this::decodeCoreState,
                (resolver, edit, collector) ->
                        readField(resolver, CORE_STATE_TARGET, edit).ifPresent(collector::recordIdentity));
    }

    private void extractTableCellTarget(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final SwingUndoDecoderRegistry.LiveTargetCollector collector) {
        if (!authorized(resolver, TABLE_CELL_LIVE_ALIASES)) {
            return;
        }
        final Optional<Object> rawTable =
                readField(resolver, EditorSwingHistorySliceLoader.SWING_UI_CELL_EDIT_TABLE_ALIAS, edit);
        final Optional<Object> row = readField(resolver, TABLE_CELL_ROW, edit);
        final Optional<Object> col = readField(resolver, TABLE_CELL_COL, edit);
        if (rawTable.isPresent()
                && row.isPresent()
                && col.isPresent()
                && row.orElseThrow() instanceof Integer rowIndex
                && col.orElseThrow() instanceof Integer colIndex) {
            collector.recordTableCell(rawTable.orElseThrow(), rowIndex, colIndex);
        }
    }

    Optional<List<?>> readTableBatchEdits(final VerifiedMemberResolver resolver, final Object edit) {
        if (!authorized(resolver, TABLE_BATCH_ALIASES) || !isExactInstance(resolver, TABLE_BATCH_CLASS, edit)) {
            return Optional.empty();
        }
        final Optional<Object> edits = readField(resolver, TABLE_BATCH_EDITS, edit);
        if (edits.isPresent() && edits.orElseThrow() instanceof List<?> list && !list.isEmpty()) {
            return Optional.of(list);
        }
        return Optional.empty();
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        return decode(resolver, edit, label, SwingUndoDecodeContext.SNAPSHOT_PROJECTION)
                .map(SwingUndoDecoderRegistry.Tier2Decode::detail);
    }

    Optional<SwingUndoDecoderRegistry.Tier2Decode> decode(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (isExactInstance(resolver, TABLE_CELL_CLASS, edit)) {
            return decodeTableCell(resolver, edit, label, context);
        }
        if (isExactInstance(resolver, TABLE_BATCH_CLASS, edit)) {
            return decodeTableBatch(resolver, edit, label).map(SwingUndoDecoderRegistry.Tier2Decode::of);
        }
        if (isExactInstance(resolver, CORE_STATE_CLASS, edit)) {
            return decodeCoreState(resolver, edit, label, context);
        }
        return Optional.empty();
    }

    private Optional<SwingUndoDecoderRegistry.Tier2Decode> decodeTableCell(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (!authorized(resolver, TABLE_CELL_ALIASES)) {
            return Optional.empty();
        }
        final Optional<Object> row = readField(resolver, TABLE_CELL_ROW, edit);
        final Optional<Object> col = readField(resolver, TABLE_CELL_COL, edit);
        final Optional<String> cellId = row.isPresent() && col.isPresent()
                ? Optional.of(row.orElseThrow() + ":" + col.orElseThrow())
                : Optional.empty();
        final HistoryTarget target = new HistoryTarget("SWING_TABLE_CELL", cellId, Optional.empty());
        if (!isUndoableEditAlive(edit)) {
            return Optional.of(partialTableCellDecode(label, target, Optional.empty(), Optional.empty(), false));
        }
        final FieldRead beforeRead = readNullableField(resolver, TABLE_CELL_BEFORE, edit);
        final Optional<String> before =
                beforeRead.readable() ? formatTableCellValue(resolver, beforeRead.value()) : Optional.empty();
        final FieldRead afterFieldRead = readNullableField(resolver, TABLE_CELL_AFTER, edit);
        final boolean afterFieldPopulated =
                afterFieldRead.readable() && (afterFieldRead.value() != null || isLazyPrimitiveAfterPopulated(edit));
        final FieldRead resolvedAfter = afterFieldPopulated
                ? afterFieldRead
                : (context == SwingUndoDecodeContext.ADD_EDIT_TIP
                        ? readLiveTableCellValue(resolver, edit, row, col)
                        : FieldRead.unreadable());
        final Optional<String> after =
                resolvedAfter.readable() ? formatTableCellValue(resolver, resolvedAfter.value()) : Optional.empty();
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(SwingUndoDecoderRegistry.Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(HistoryChange.set(0, "tableCell", before.orElseThrow(), after.orElseThrow())),
                    Optional.empty(),
                    Optional.empty())));
        }
        final boolean lazyPending = !resolvedAfter.readable() && before.isPresent();
        return Optional.of(partialTableCellDecode(label, target, before, after, lazyPending));
    }

    private static SwingUndoDecoderRegistry.Tier2Decode partialTableCellDecode(
            final String label,
            final HistoryTarget target,
            final Optional<String> before,
            final Optional<String> after,
            final boolean lazyPending) {
        return new SwingUndoDecoderRegistry.Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("tableCell"),
                                before,
                                after,
                                OBJECT_CONTEXT)),
                        Optional.empty(),
                        Optional.of("history.swing.swing-ui.cell-partial")),
                lazyPending);
    }

    private static Optional<String> formatTableCellValue(final VerifiedMemberResolver resolver, final Object value) {
        if (value == null) {
            return Optional.of(UNSET_VALUE);
        }
        if (value instanceof CharSequence) {
            final Optional<String> text = optionalText(value, MAX_VALUE_LENGTH);
            return text.isPresent() ? text : Optional.of(UNSET_VALUE);
        }
        return formatValue(resolver, value);
    }

    private static FieldRead readLiveTableCellValue(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Optional<Object> row,
            final Optional<Object> col) {
        if (!authorized(resolver, TABLE_CELL_LIVE_ALIASES)
                || row.isEmpty()
                || col.isEmpty()
                || !(row.orElseThrow() instanceof Integer rowIndex)
                || !(col.orElseThrow() instanceof Integer colIndex)) {
            return FieldRead.unreadable();
        }
        final Optional<Object> rawTable =
                readField(resolver, EditorSwingHistorySliceLoader.SWING_UI_CELL_EDIT_TABLE_ALIAS, edit);
        if (rawTable.isEmpty() || !(rawTable.orElseThrow() instanceof JTable table)) {
            return FieldRead.unreadable();
        }
        try {
            if (rowIndex < 0 || colIndex < 0 || rowIndex >= table.getRowCount() || colIndex >= table.getColumnCount()) {
                return FieldRead.unreadable();
            }
            return FieldRead.of(table.getValueAt(rowIndex, colIndex));
        } catch (final RuntimeException ignored) {
            return FieldRead.unreadable();
        }
    }

    private record FieldRead(boolean readable, Object value) {
        private static final FieldRead UNREADABLE = new FieldRead(false, null);

        private static FieldRead unreadable() {
            return UNREADABLE;
        }

        private static FieldRead of(final Object value) {
            return new FieldRead(true, value);
        }
    }

    private static FieldRead readNullableField(
            final VerifiedMemberResolver resolver, final String alias, final Object target) {
        if (resolver == null || target == null || !resolver.hasAlias(alias)) {
            return FieldRead.unreadable();
        }
        try {
            final Object value = HistoryDecoderRuntime.withHandles(
                    resolver, handles -> handles.catalogField(alias).read(target));
            return FieldRead.of(value);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return FieldRead.unreadable();
        }
    }

    private static boolean isUndoableEditAlive(final Object edit) {
        if (!(edit instanceof UndoableEdit undoable)) {
            return false;
        }
        try {
            return undoable.canUndo() || undoable.canRedo();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private Optional<HistoryEntryDetail> decodeTableBatch(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, TABLE_BATCH_ALIASES)) {
            return Optional.empty();
        }
        final HistoryTarget target = new HistoryTarget("SWING_TABLE", Optional.empty(), Optional.empty());
        return Optional.of(new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("tableEdits"),
                        Optional.empty(),
                        Optional.empty(),
                        OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of("history.swing.swing-ui.batch-partial")));
    }

    private Optional<SwingUndoDecoderRegistry.Tier2Decode> decodeCoreState(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (!authorized(resolver, CORE_STATE_ALIASES)) {
            return Optional.empty();
        }
        final Optional<Object> targetObj = readField(resolver, CORE_STATE_TARGET, edit);
        final Optional<String> id = targetObj
                .flatMap(value -> formatValue(resolver, value))
                .flatMap(value -> optionalText(value, MAX_ID_LENGTH));
        final HistoryTarget target = new HistoryTarget("SWING_STATE", id, Optional.empty());
        final Optional<String> before =
                readField(resolver, CORE_STATE_BEFORE, edit).flatMap(value -> formatValue(resolver, value));
        final Optional<Object> afterField = readField(resolver, CORE_STATE_AFTER, edit);
        final Optional<Object> resolvedAfter = afterField.isPresent()
                ? afterField
                : (context == SwingUndoDecodeContext.ADD_EDIT_TIP ? targetObj : Optional.empty());
        final Optional<String> after = resolvedAfter.flatMap(value -> formatValue(resolver, value));
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(SwingUndoDecoderRegistry.Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(HistoryChange.set(0, "state", before.orElseThrow(), after.orElseThrow())),
                    Optional.empty(),
                    Optional.empty())));
        }
        final boolean lazyPending = before.isPresent() ^ after.isPresent();
        return Optional.of(new SwingUndoDecoderRegistry.Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("state"),
                                before,
                                after,
                                OBJECT_CONTEXT)),
                        Optional.empty(),
                        Optional.of("history.swing.swing-core.state-partial")),
                lazyPending));
    }
}
