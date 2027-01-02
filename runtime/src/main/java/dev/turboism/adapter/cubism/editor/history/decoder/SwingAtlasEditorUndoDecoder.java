package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.DOCUMENT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only Tier-2 decoder for Texture Atlas sub-editor Swing undo edits (item add/remove,
 * layer reorder, canvas resize, and tab selection edits).
 */
final class SwingAtlasEditorUndoDecoder {

    private static final Set<String> ADD_ITEM_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.ATLAS_ADD_ITEM_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_ADD_ITEM_EDIT_INDEX_ALIAS);

    private static final Set<String> REMOVE_ITEM_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.ATLAS_REMOVE_ITEM_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_REMOVE_ITEM_EDIT_INDEX_ALIAS);

    private static final Set<String> LAYER_ORDER_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.ATLAS_LAYER_ORDER_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_LAYER_ORDER_EDIT_BEFORE_INDEX_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_LAYER_ORDER_EDIT_AFTER_INDEX_ALIAS);

    private static final Set<String> RESIZE_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_BEFORE_WIDTH_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_BEFORE_HEIGHT_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_AFTER_WIDTH_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_AFTER_HEIGHT_ALIAS);

    private static final Set<String> TAB_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.ATLAS_TAB_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_TAB_EDIT_BEFORE_INDEX_ALIAS,
            EditorSwingHistorySliceLoader.ATLAS_TAB_EDIT_AFTER_INDEX_ALIAS);

    static Set<String> declaredTargetTypes() {
        return Set.of("ATLAS_ITEM", "ATLAS_LAYER", "ATLAS_CANVAS", "ATLAS_TAB");
    }

    static Set<String> declaredProperties() {
        return Set.of("atlasIndex", "layerIndex", "atlasSize", "tabIndex");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(
                "history.swing.atlas.item-partial",
                "history.swing.atlas.layer-order-partial",
                "history.swing.atlas.resize-partial",
                "history.swing.atlas.tab-partial");
    }

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.register(
                EditorSwingHistorySliceLoader.ATLAS_ADD_ITEM_EDIT_CLASS_ALIAS,
                ADD_ITEM_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeItemAddOrRemove(
                        resolver,
                        edit,
                        label,
                        EditorSwingHistorySliceLoader.ATLAS_ADD_ITEM_EDIT_INDEX_ALIAS,
                        HistoryChange.Operation.ADD)));
        registrar.register(
                EditorSwingHistorySliceLoader.ATLAS_REMOVE_ITEM_EDIT_CLASS_ALIAS,
                REMOVE_ITEM_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeItemAddOrRemove(
                        resolver,
                        edit,
                        label,
                        EditorSwingHistorySliceLoader.ATLAS_REMOVE_ITEM_EDIT_INDEX_ALIAS,
                        HistoryChange.Operation.REMOVE)));
        registrar.register(
                EditorSwingHistorySliceLoader.ATLAS_LAYER_ORDER_EDIT_CLASS_ALIAS,
                LAYER_ORDER_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeIndexTransition(
                        resolver,
                        edit,
                        label,
                        "ATLAS_LAYER",
                        "layerIndex",
                        EditorSwingHistorySliceLoader.ATLAS_LAYER_ORDER_EDIT_BEFORE_INDEX_ALIAS,
                        EditorSwingHistorySliceLoader.ATLAS_LAYER_ORDER_EDIT_AFTER_INDEX_ALIAS,
                        HistoryChange.Operation.MOVE,
                        "history.swing.atlas.layer-order-partial")));
        registrar.register(
                EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_CLASS_ALIAS,
                RESIZE_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeResize(resolver, edit, label)));
        registrar.register(
                EditorSwingHistorySliceLoader.ATLAS_TAB_EDIT_CLASS_ALIAS,
                TAB_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeIndexTransition(
                        resolver,
                        edit,
                        label,
                        "ATLAS_TAB",
                        "tabIndex",
                        EditorSwingHistorySliceLoader.ATLAS_TAB_EDIT_BEFORE_INDEX_ALIAS,
                        EditorSwingHistorySliceLoader.ATLAS_TAB_EDIT_AFTER_INDEX_ALIAS,
                        HistoryChange.Operation.SET,
                        "history.swing.atlas.tab-partial")));
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (authorized(resolver, ADD_ITEM_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.ATLAS_ADD_ITEM_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeItemAddOrRemove(
                    resolver,
                    edit,
                    label,
                    EditorSwingHistorySliceLoader.ATLAS_ADD_ITEM_EDIT_INDEX_ALIAS,
                    HistoryChange.Operation.ADD));
        }
        if (authorized(resolver, REMOVE_ITEM_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.ATLAS_REMOVE_ITEM_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeItemAddOrRemove(
                    resolver,
                    edit,
                    label,
                    EditorSwingHistorySliceLoader.ATLAS_REMOVE_ITEM_EDIT_INDEX_ALIAS,
                    HistoryChange.Operation.REMOVE));
        }
        if (authorized(resolver, LAYER_ORDER_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.ATLAS_LAYER_ORDER_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeIndexTransition(
                    resolver,
                    edit,
                    label,
                    "ATLAS_LAYER",
                    "layerIndex",
                    EditorSwingHistorySliceLoader.ATLAS_LAYER_ORDER_EDIT_BEFORE_INDEX_ALIAS,
                    EditorSwingHistorySliceLoader.ATLAS_LAYER_ORDER_EDIT_AFTER_INDEX_ALIAS,
                    HistoryChange.Operation.MOVE,
                    "history.swing.atlas.layer-order-partial"));
        }
        if (authorized(resolver, RESIZE_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeResize(resolver, edit, label));
        }
        if (authorized(resolver, TAB_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.ATLAS_TAB_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeIndexTransition(
                    resolver,
                    edit,
                    label,
                    "ATLAS_TAB",
                    "tabIndex",
                    EditorSwingHistorySliceLoader.ATLAS_TAB_EDIT_BEFORE_INDEX_ALIAS,
                    EditorSwingHistorySliceLoader.ATLAS_TAB_EDIT_AFTER_INDEX_ALIAS,
                    HistoryChange.Operation.SET,
                    "history.swing.atlas.tab-partial"));
        }
        return Optional.empty();
    }

    private HistoryEntryDetail decodeItemAddOrRemove(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final String indexAlias,
            final HistoryChange.Operation operation) {
        final Optional<String> index =
                readField(resolver, indexAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final HistoryTarget target = new HistoryTarget("ATLAS_ITEM", index, Optional.empty());
        final Optional<String> before = operation == HistoryChange.Operation.REMOVE ? index : Optional.empty();
        final Optional<String> after = operation == HistoryChange.Operation.ADD ? index : Optional.empty();
        final HistoryChange change =
                new HistoryChange(operation, Optional.of(0), Optional.of("atlasIndex"), before, after, OBJECT_CONTEXT);
        return new HistoryEntryDetail(
                summary(label),
                index.isPresent() ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                index.isPresent() ? Optional.empty() : Optional.of("history.swing.atlas.item-partial"));
    }

    private HistoryEntryDetail decodeIndexTransition(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final String targetKind,
            final String property,
            final String beforeAlias,
            final String afterAlias,
            final HistoryChange.Operation operation,
            final String partialReason) {
        final Optional<String> before =
                readField(resolver, beforeAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> after =
                readField(resolver, afterAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final HistoryTarget target = new HistoryTarget(targetKind, after.or(() -> before), Optional.empty());
        final HistoryChange change =
                new HistoryChange(operation, Optional.of(0), Optional.of(property), before, after, OBJECT_CONTEXT);
        final boolean full = before.isPresent() && after.isPresent();
        return new HistoryEntryDetail(
                summary(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of(partialReason));
    }

    private HistoryEntryDetail decodeResize(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        final Optional<String> before = formatDimensions(
                resolver,
                edit,
                EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_BEFORE_WIDTH_ALIAS,
                EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_BEFORE_HEIGHT_ALIAS);
        final Optional<String> after = formatDimensions(
                resolver,
                edit,
                EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_AFTER_WIDTH_ALIAS,
                EditorSwingHistorySliceLoader.ATLAS_RESIZE_EDIT_AFTER_HEIGHT_ALIAS);
        final HistoryTarget target = new HistoryTarget("ATLAS_CANVAS", Optional.empty(), Optional.empty());
        if (before.isPresent() && after.isPresent()) {
            final HistoryChange change = HistoryChange.set(0, "atlasSize", before.orElseThrow(), after.orElseThrow());
            return new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(change),
                    Optional.empty(),
                    Optional.empty());
        }
        final HistoryChange partialChange = new HistoryChange(
                HistoryChange.Operation.SET, Optional.of(0), Optional.of("atlasSize"), before, after, DOCUMENT_CONTEXT);
        return new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(partialChange),
                Optional.empty(),
                Optional.of("history.swing.atlas.resize-partial"));
    }

    private static Optional<String> formatDimensions(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String widthAlias,
            final String heightAlias) {
        final Optional<String> width =
                readField(resolver, widthAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> height =
                readField(resolver, heightAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        if (width.isEmpty() || height.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(width.orElseThrow() + "x" + height.orElseThrow());
    }
}
