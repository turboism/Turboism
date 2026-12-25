package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;

/**
 * Bounded base-class decoder for generic {@code ACUndoable} entries ({@code LambdaUndo},
 * {@code UUUndo$LocalSimpleUndoImpl}, {@code CustomObjectEmptyUndo}, and unrecognized future
 * {@code ACUndoable} subclasses).
 *
 * <p>Never invokes {@code undo}, {@code redo}, {@code getUndoFunc}, {@code getRedoFunc}, or any
 * closure callback. Reads only passive verified metadata and emits
 * {@link HistoryAction.DetailLevel#PARTIAL} with an explicit diagnostic code.</p>
 */
final class GenericUndoableDecoder implements NativeHistoryDecoder {

    static final String DIAGNOSTIC_LAMBDA_UNDO = "history.detail.lambda-undo-opaque";
    static final String DIAGNOSTIC_LOCAL_SIMPLE_UNDO = "history.detail.local-simple-undo-opaque";
    static final String DIAGNOSTIC_CUSTOM_EMPTY_UNDO = "history.detail.custom-empty-undo";
    static final String DIAGNOSTIC_BASE_FALLBACK = "history.detail.undoable-base-fallback";

    private static final String LAMBDA_CLASS = "cubism.editor-history.semantic.lambda-undo.class";
    private static final String LAMBDA_TARGET_DATA = "cubism.editor-history.semantic.lambda-undo.target-data";
    private static final String LOCAL_SIMPLE_CLASS = "cubism.editor-history.semantic.local-simple-undo.class";
    private static final String CUSTOM_EMPTY_CLASS = "cubism.editor-history.semantic.custom-empty-undo.class";
    private static final String CUSTOM_EMPTY_ID = "cubism.editor-history.semantic.custom-empty-undo.custom-id";
    private static final String UNDOABLE_BASE_CLASS = "cubism.editor-history.semantic.undoable.class";
    private static final String PRE_SELECTION = "cubism.editor-history.semantic.entry.pre-selection";
    private static final String POST_SELECTION = "cubism.editor-history.semantic.entry.post-selection";

    static java.util.Set<String> declaredDiagnosticCodes() {
        return java.util.Set.of(
                DIAGNOSTIC_LAMBDA_UNDO,
                DIAGNOSTIC_LOCAL_SIMPLE_UNDO,
                DIAGNOSTIC_CUSTOM_EMPTY_UNDO,
                DIAGNOSTIC_BASE_FALLBACK);
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return isLambda(resolver, entry)
                || isLocalSimple(resolver, entry)
                || isCustomEmpty(resolver, entry)
                || isGenericUndoable(resolver, entry);
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final String boundedLabel = context.boundedLabel(label);
        if (isLambda(resolver, entry)) {
            final Optional<HistoryTarget> projectedTarget = resolveLambdaTarget(resolver, entry);
            return decodeGeneric(
                    resolver, entry, boundedLabel, projectedTarget, Optional.empty(), DIAGNOSTIC_LAMBDA_UNDO);
        }
        if (isLocalSimple(resolver, entry)) {
            return decodeGeneric(
                    resolver, entry, boundedLabel, Optional.empty(), Optional.empty(), DIAGNOSTIC_LOCAL_SIMPLE_UNDO);
        }
        if (isCustomEmpty(resolver, entry)) {
            if (depth > 0) {
                return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_CUSTOM_EMPTY_UNDO);
            }
            final String customId = ModelTargetProjection.semanticString(safeInvoke(resolver, CUSTOM_EMPTY_ID, entry));
            final Optional<String> id = customId.isEmpty() ? Optional.empty() : Optional.of(customId);
            return decodeGeneric(resolver, entry, boundedLabel, Optional.empty(), id, DIAGNOSTIC_CUSTOM_EMPTY_UNDO);
        }
        return decodeGeneric(
                resolver, entry, boundedLabel, Optional.empty(), Optional.empty(), DIAGNOSTIC_BASE_FALLBACK);
    }

    private static Optional<HistoryTarget> resolveLambdaTarget(
            final VerifiedMemberResolver resolver, final Object entry) {
        final Object targetData = safeInvoke(resolver, LAMBDA_TARGET_DATA, entry);
        if (targetData == null) {
            return Optional.empty();
        }
        try {
            return ModelTargetProjection.resolve(resolver, targetData);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static NativeHistoryDecodeResult decodeGeneric(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final Optional<HistoryTarget> resolvedTarget,
            final Optional<String> customId,
            final String diagnosticCode) {
        final Optional<String> preCount = selectionCount(resolver, PRE_SELECTION, entry);
        final Optional<String> postCount = selectionCount(resolver, POST_SELECTION, entry);
        final boolean hasSelection = preCount.isPresent() || postCount.isPresent();
        final HistoryTarget target =
                resolvedTarget.orElseGet(() -> new HistoryTarget("DOCUMENT", customId, Optional.empty()));
        final HistoryChange change = hasSelection
                ? new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("selection"),
                        preCount,
                        postCount,
                        new HistoryEditContext(HistoryEditContext.Kind.DOCUMENT, Optional.empty(), List.of()))
                : new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("genericUndo"),
                        Optional.empty(),
                        customId.or(() -> Optional.of(label)),
                        new HistoryEditContext(HistoryEditContext.Kind.DOCUMENT, Optional.empty(), List.of()));
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                Optional.of(diagnosticCode)));
    }

    private static boolean isLambda(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.LAMBDA_UNDO_REQUIRED_ALIASES)
                && resolver.isExactInstance(LAMBDA_CLASS, entry);
    }

    private static boolean isLocalSimple(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.LOCAL_SIMPLE_UNDO_REQUIRED_ALIASES)
                && resolver.isExactInstance(LOCAL_SIMPLE_CLASS, entry);
    }

    private static boolean isCustomEmpty(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.CUSTOM_EMPTY_UNDO_REQUIRED_ALIASES)
                && resolver.isExactInstance(CUSTOM_EMPTY_CLASS, entry);
    }

    private static boolean isGenericUndoable(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.GENERIC_UNDOABLE_REQUIRED_ALIASES)
                && resolver.isInstance(UNDOABLE_BASE_CLASS, entry);
    }

    private static Optional<String> selectionCount(
            final VerifiedMemberResolver resolver, final String alias, final Object entry) {
        if (!NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.SELECTION_REQUIRED_ALIASES)) {
            return Optional.empty();
        }
        final Object raw = safeInvoke(resolver, alias, entry);
        return raw instanceof List<?> list ? Optional.of(Integer.toString(list.size())) : Optional.empty();
    }

    private static Object safeInvoke(final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        try {
            return resolver.invoke(alias, receiver);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
