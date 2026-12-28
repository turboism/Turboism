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
 * <p>Never invokes {@code undo}, {@code redo}, {@code invoke}, or any closure callback. Reads only
 * verified read-only getters ({@code getTargetData}, {@code getUndoFunc}, {@code getRedoFunc},
 * {@code getOnUndo}, {@code getOnRedo}), closure class metadata, and at most one whitelisted
 * capture field per rule, emitting {@link HistoryAction.DetailLevel#PARTIAL} with an explicit
 * diagnostic code.</p>
 */
final class GenericUndoableDecoder implements NativeHistoryDecoder {

    static final String DIAGNOSTIC_LAMBDA_UNDO = "history.detail.lambda-undo-opaque";
    static final String DIAGNOSTIC_LAMBDA_UNDO_PROJECTED = "history.detail.lambda-undo-projected";
    static final String DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED = "history.detail.lambda-undo-classified";
    static final String DIAGNOSTIC_LOCAL_SIMPLE_UNDO = "history.detail.local-simple-undo-opaque";
    static final String DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLASSIFIED = "history.detail.local-simple-undo-classified";
    static final String DIAGNOSTIC_CUSTOM_EMPTY_UNDO = "history.detail.custom-empty-undo";
    static final String DIAGNOSTIC_BASE_FALLBACK = "history.detail.undoable-base-fallback";

    private static final String LAMBDA_CLASS = "cubism.editor-history.semantic.lambda-undo.class";
    private static final String LAMBDA_TARGET_DATA = "cubism.editor-history.semantic.lambda-undo.target-data";
    private static final String LAMBDA_UNDO_FUNC = "cubism.editor-history.semantic.lambda-undo.undo-func";
    private static final String LAMBDA_REDO_FUNC = "cubism.editor-history.semantic.lambda-undo.redo-func";
    private static final String LOCAL_SIMPLE_CLASS = "cubism.editor-history.semantic.local-simple-undo.class";
    private static final String LOCAL_SIMPLE_ON_UNDO = "cubism.editor-history.semantic.local-simple-undo.on-undo";
    private static final String LOCAL_SIMPLE_ON_REDO = "cubism.editor-history.semantic.local-simple-undo.on-redo";
    private static final String CUSTOM_EMPTY_CLASS = "cubism.editor-history.semantic.custom-empty-undo.class";
    private static final String CUSTOM_EMPTY_ID = "cubism.editor-history.semantic.custom-empty-undo.custom-id";
    private static final String UNDOABLE_BASE_CLASS = "cubism.editor-history.semantic.undoable.class";
    private static final String PRE_SELECTION = "cubism.editor-history.semantic.entry.pre-selection";
    private static final String POST_SELECTION = "cubism.editor-history.semantic.entry.post-selection";

    private final NativeHistoryClosureRuleCatalog closureRules;

    GenericUndoableDecoder() {
        this(NativeHistoryClosureRuleCatalog.instance());
    }

    GenericUndoableDecoder(final NativeHistoryClosureRuleCatalog closureRules) {
        this.closureRules = closureRules;
    }

    static java.util.Set<String> declaredDiagnosticCodes() {
        return java.util.Set.of(
                DIAGNOSTIC_LAMBDA_UNDO,
                DIAGNOSTIC_LAMBDA_UNDO_PROJECTED,
                DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED,
                DIAGNOSTIC_LOCAL_SIMPLE_UNDO,
                DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLASSIFIED,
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
            return decodeLambda(resolver, entry, boundedLabel);
        }
        if (isLocalSimple(resolver, entry)) {
            return decodeLocalSimple(resolver, entry, boundedLabel);
        }
        if (isCustomEmpty(resolver, entry)) {
            if (depth > 0) {
                return NativeHistoryDecodeResult.noChange(DIAGNOSTIC_CUSTOM_EMPTY_UNDO);
            }
            final String customId = ModelTargetProjection.semanticString(safeInvoke(resolver, CUSTOM_EMPTY_ID, entry));
            final Optional<String> id = customId.isEmpty() ? Optional.empty() : Optional.of(customId);
            return decodeGeneric(
                    resolver,
                    entry,
                    boundedLabel,
                    Optional.empty(),
                    Optional.empty(),
                    id,
                    DIAGNOSTIC_CUSTOM_EMPTY_UNDO);
        }
        return decodeGeneric(
                resolver,
                entry,
                boundedLabel,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                DIAGNOSTIC_BASE_FALLBACK);
    }

    private NativeHistoryDecodeResult decodeLambda(
            final VerifiedMemberResolver resolver, final Object entry, final String boundedLabel) {
        final Object targetData = safeInvoke(resolver, LAMBDA_TARGET_DATA, entry);
        // Stage 1: declarative domain targetData projection (AUTO_YURE + 6 texture/PSD wrappers).
        if (targetData != null) {
            try {
                final Optional<ModelTargetProjection.DomainProjection> domainProjection =
                        ModelTargetProjection.resolveDomainWithProperty(resolver, targetData);
                if (domainProjection.isPresent()) {
                    final ModelTargetProjection.DomainProjection projection = domainProjection.orElseThrow();
                    return decodeGeneric(
                            resolver,
                            entry,
                            boundedLabel,
                            Optional.of(projection.target()),
                            Optional.of(projection.defaultProperty()),
                            Optional.empty(),
                            DIAGNOSTIC_LAMBDA_UNDO_PROJECTED);
                }
            } catch (RuntimeException unavailable) {
                // Fall through to stage 2 or conservative fallback.
            }
        }
        // Stage 2: passive read-only closure metadata classification (zero closure invocation).
        if (NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.LAMBDA_UNDO_CLOSURE_ALIASES)) {
            final Object redoFunc = safeInvoke(resolver, LAMBDA_REDO_FUNC, entry);
            final Object undoFunc = safeInvoke(resolver, LAMBDA_UNDO_FUNC, entry);
            final Optional<NativeHistoryClosureRuleCatalog.ClosureClassification> classified = closureRules.classify(
                    NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO, resolver, redoFunc, undoFunc);
            if (classified.isPresent()) {
                final NativeHistoryClosureRuleCatalog.ClosureClassification match = classified.orElseThrow();
                return decodeGeneric(
                        resolver,
                        entry,
                        boundedLabel,
                        Optional.of(match.target()),
                        Optional.of(match.property()),
                        Optional.empty(),
                        DIAGNOSTIC_LAMBDA_UNDO_CLASSIFIED);
            }
        }
        // Conservative fallback: preserve core model target projection when available.
        final Optional<HistoryTarget> coreTarget = resolveCoreTarget(resolver, targetData);
        return decodeGeneric(
                resolver, entry, boundedLabel, coreTarget, Optional.empty(), Optional.empty(), DIAGNOSTIC_LAMBDA_UNDO);
    }

    private NativeHistoryDecodeResult decodeLocalSimple(
            final VerifiedMemberResolver resolver, final Object entry, final String boundedLabel) {
        if (NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.LOCAL_SIMPLE_UNDO_CLOSURE_ALIASES)) {
            final Object onRedo = safeInvoke(resolver, LOCAL_SIMPLE_ON_REDO, entry);
            final Object onUndo = safeInvoke(resolver, LOCAL_SIMPLE_ON_UNDO, entry);
            final Optional<NativeHistoryClosureRuleCatalog.ClosureClassification> classified = closureRules.classify(
                    NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO, resolver, onRedo, onUndo);
            if (classified.isPresent()) {
                final NativeHistoryClosureRuleCatalog.ClosureClassification match = classified.orElseThrow();
                return decodeGeneric(
                        resolver,
                        entry,
                        boundedLabel,
                        Optional.of(match.target()),
                        Optional.of(match.property()),
                        Optional.empty(),
                        DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLASSIFIED);
            }
        }
        return decodeGeneric(
                resolver,
                entry,
                boundedLabel,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                DIAGNOSTIC_LOCAL_SIMPLE_UNDO);
    }

    private static Optional<HistoryTarget> resolveCoreTarget(
            final VerifiedMemberResolver resolver, final Object targetData) {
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
            final Optional<String> semanticProperty,
            final Optional<String> customId,
            final String diagnosticCode) {
        final HistoryTarget target =
                resolvedTarget.orElseGet(() -> new HistoryTarget("DOCUMENT", customId, Optional.empty()));
        final HistoryChange change;
        if (resolvedTarget.isPresent() && semanticProperty.isPresent()) {
            change = new HistoryChange(
                    HistoryChange.Operation.SET,
                    Optional.of(0),
                    semanticProperty,
                    Optional.empty(),
                    customId,
                    new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        } else if (resolvedTarget.isEmpty()) {
            final Optional<List<?>> preSelection = selectionList(resolver, PRE_SELECTION, entry);
            final Optional<List<?>> postSelection = selectionList(resolver, POST_SELECTION, entry);
            if (hasEffectiveSelectionChange(preSelection, postSelection)) {
                change = new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("selection"),
                        selectionCount(preSelection),
                        selectionCount(postSelection),
                        new HistoryEditContext(HistoryEditContext.Kind.DOCUMENT, Optional.empty(), List.of()));
            } else {
                change = new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("genericUndo"),
                        Optional.empty(),
                        customId,
                        new HistoryEditContext(HistoryEditContext.Kind.DOCUMENT, Optional.empty(), List.of()));
            }
        } else {
            change = new HistoryChange(
                    HistoryChange.Operation.SET,
                    Optional.of(0),
                    Optional.of("genericUndo"),
                    Optional.empty(),
                    customId,
                    new HistoryEditContext(HistoryEditContext.Kind.DOCUMENT, Optional.empty(), List.of()));
        }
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
                && HistoryDecoderCallSites.withHandles(
                        resolver, handles -> handles.isExactInstance(LAMBDA_CLASS, entry));
    }

    private static boolean isLocalSimple(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.LOCAL_SIMPLE_UNDO_REQUIRED_ALIASES)
                && HistoryDecoderCallSites.withHandles(
                        resolver, handles -> handles.isExactInstance(LOCAL_SIMPLE_CLASS, entry));
    }

    private static boolean isCustomEmpty(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.CUSTOM_EMPTY_UNDO_REQUIRED_ALIASES)
                && HistoryDecoderCallSites.withHandles(
                        resolver, handles -> handles.isExactInstance(CUSTOM_EMPTY_CLASS, entry));
    }

    private static boolean isGenericUndoable(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.GENERIC_UNDOABLE_REQUIRED_ALIASES)
                && HistoryDecoderCallSites.withHandles(
                        resolver, handles -> handles.isInstance(UNDOABLE_BASE_CLASS, entry));
    }

    private static Optional<List<?>> selectionList(
            final VerifiedMemberResolver resolver, final String alias, final Object entry) {
        if (!NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.SELECTION_REQUIRED_ALIASES)) {
            return Optional.empty();
        }
        final Object raw = safeInvoke(resolver, alias, entry);
        return raw instanceof List<?> list ? Optional.of(list) : Optional.empty();
    }

    private static boolean hasEffectiveSelectionChange(
            final Optional<List<?>> preSelection, final Optional<List<?>> postSelection) {
        if (preSelection.isEmpty() && postSelection.isEmpty()) {
            return false;
        }
        try {
            if (preSelection.isPresent() && postSelection.isPresent()) {
                final List<?> pre = preSelection.orElseThrow();
                final List<?> post = postSelection.orElseThrow();
                return !(pre.isEmpty() && post.isEmpty()) && !pre.equals(post);
            }
            final List<?> present = preSelection.orElseGet(postSelection::orElseThrow);
            return !present.isEmpty();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static Optional<String> selectionCount(final Optional<List<?>> selection) {
        if (selection.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Integer.toString(selection.orElseThrow().size()));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Object safeInvoke(final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        try {
            return HistoryDecoderCallSites.withHandles(resolver, handles -> handles.invoke(alias, receiver));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
