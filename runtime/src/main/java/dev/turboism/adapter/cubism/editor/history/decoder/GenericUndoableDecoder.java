package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Bounded base-class decoder for generic {@code ACUndoable} entries ({@code LambdaUndo},
 * {@code UUUndo$LocalSimpleUndoImpl}, {@code CustomObjectEmptyUndo}, and unrecognized future
 * {@code ACUndoable} subclasses).
 *
 * <p>Never invokes {@code undo}, {@code redo}, {@code invoke}, or any closure callback. Uses a
 * two-stage read-only pipeline: Stage 1 projects verified {@code targetData} domain objects via
 * {@link ModelTargetProjection}, and Stage 2 passively inspects verified closure class metadata
 * and 1-hop whitelisted captured fields declared in {@code editor-history-closure-rules.json}.
 * Always emits {@link HistoryAction.DetailLevel#PARTIAL} with an explicit diagnostic code and
 * fails closed to {@code DOCUMENT} / {@code genericUndo} on unmatched or unauthorized entries.</p>
 */
final class GenericUndoableDecoder implements NativeHistoryDecoder {

    static final String DIAGNOSTIC_LAMBDA_UNDO = "history.detail.lambda-undo-opaque";
    static final String DIAGNOSTIC_LAMBDA_UNDO_TARGET_PROJECTED = "history.detail.lambda-undo-target-projected";
    static final String DIAGNOSTIC_LAMBDA_UNDO_CLOSURE_CLASSIFIED = "history.detail.lambda-undo-closure-classified";
    static final String DIAGNOSTIC_LOCAL_SIMPLE_UNDO = "history.detail.local-simple-undo-opaque";
    static final String DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLOSURE_CLASSIFIED =
            "history.detail.local-simple-undo-closure-classified";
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

    private final NativeHistoryClosureRuleCatalog closureCatalog;

    GenericUndoableDecoder() {
        this(NativeHistoryClosureRuleCatalog.instance());
    }

    GenericUndoableDecoder(final NativeHistoryClosureRuleCatalog closureCatalog) {
        this.closureCatalog = Objects.requireNonNull(closureCatalog, "closureCatalog");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(
                DIAGNOSTIC_LAMBDA_UNDO,
                DIAGNOSTIC_LAMBDA_UNDO_TARGET_PROJECTED,
                DIAGNOSTIC_LAMBDA_UNDO_CLOSURE_CLASSIFIED,
                DIAGNOSTIC_LOCAL_SIMPLE_UNDO,
                DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLOSURE_CLASSIFIED,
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
            final Optional<ModelTargetProjection.ProjectedTarget> projected = resolveLambdaTarget(resolver, entry);
            if (projected.isPresent()
                    && projected.orElseThrow().defaultProperty().isPresent()) {
                return decodeGeneric(
                        resolver,
                        entry,
                        boundedLabel,
                        Optional.of(projected.orElseThrow().target()),
                        projected.orElseThrow().defaultProperty(),
                        Optional.empty(),
                        DIAGNOSTIC_LAMBDA_UNDO_TARGET_PROJECTED);
            }
            final Optional<ClosureClassification> classified = classifyClosure(
                    resolver,
                    entry,
                    NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                    EditorHistorySemanticSelectorContract.LAMBDA_UNDO_CLOSURE_REQUIRED_ALIASES,
                    LAMBDA_UNDO_FUNC,
                    LAMBDA_REDO_FUNC);
            if (classified.isPresent()) {
                return decodeGeneric(
                        resolver,
                        entry,
                        boundedLabel,
                        Optional.of(classified.orElseThrow().target()),
                        Optional.of(classified.orElseThrow().property()),
                        Optional.empty(),
                        DIAGNOSTIC_LAMBDA_UNDO_CLOSURE_CLASSIFIED);
            }
            return decodeGeneric(
                    resolver,
                    entry,
                    boundedLabel,
                    projected.map(ModelTargetProjection.ProjectedTarget::target),
                    Optional.empty(),
                    Optional.empty(),
                    DIAGNOSTIC_LAMBDA_UNDO);
        }
        if (isLocalSimple(resolver, entry)) {
            final Optional<ClosureClassification> classified = classifyClosure(
                    resolver,
                    entry,
                    NativeHistoryClosureRuleCatalog.EntryKind.LOCAL_SIMPLE_UNDO,
                    EditorHistorySemanticSelectorContract.LOCAL_SIMPLE_UNDO_CLOSURE_REQUIRED_ALIASES,
                    LOCAL_SIMPLE_ON_UNDO,
                    LOCAL_SIMPLE_ON_REDO);
            if (classified.isPresent()) {
                return decodeGeneric(
                        resolver,
                        entry,
                        boundedLabel,
                        Optional.of(classified.orElseThrow().target()),
                        Optional.of(classified.orElseThrow().property()),
                        Optional.empty(),
                        DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLOSURE_CLASSIFIED);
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

    private static Optional<ModelTargetProjection.ProjectedTarget> resolveLambdaTarget(
            final VerifiedMemberResolver resolver, final Object entry) {
        final Object targetData = safeInvoke(resolver, LAMBDA_TARGET_DATA, entry);
        if (targetData == null) {
            return Optional.empty();
        }
        try {
            return ModelTargetProjection.resolveWithDefaultProperty(resolver, targetData);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private Optional<ClosureClassification> classifyClosure(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final NativeHistoryClosureRuleCatalog.EntryKind entryKind,
            final Set<String> requiredClosureAliases,
            final String primaryGetterAlias,
            final String secondaryGetterAlias) {
        if (!closureCatalog.isLoaded() || !NativeHistoryDecoderRegistry.authorized(resolver, requiredClosureAliases)) {
            return Optional.empty();
        }
        final Object primaryClosure = safeInvoke(resolver, primaryGetterAlias, entry);
        final Optional<ClosureClassification> primary = classifyClosureObject(resolver, entryKind, primaryClosure);
        if (primary.isPresent()) {
            return primary;
        }
        final Object secondaryClosure = safeInvoke(resolver, secondaryGetterAlias, entry);
        if (secondaryClosure == primaryClosure) {
            return Optional.empty();
        }
        return classifyClosureObject(resolver, entryKind, secondaryClosure);
    }

    private Optional<ClosureClassification> classifyClosureObject(
            final VerifiedMemberResolver resolver,
            final NativeHistoryClosureRuleCatalog.EntryKind entryKind,
            final Object closure) {
        if (closure == null) {
            return Optional.empty();
        }
        final Class<?> closureClass = closure.getClass();
        if (closureClass.getClassLoader() != resolver.hostClassLoader()) {
            return Optional.empty();
        }
        final String internalName = closureClass.getName().replace('.', '/');
        final Optional<NativeHistoryClosureRuleCatalog.ClosureRule> matched =
                closureCatalog.match(entryKind, resolver.admittedCubismVersion(), internalName);
        if (matched.isEmpty()) {
            return Optional.empty();
        }
        final NativeHistoryClosureRuleCatalog.ClosureRule rule = matched.orElseThrow();
        final HistoryTarget target = extractCapturedTarget(resolver, closure, rule)
                .orElseGet(
                        () -> new HistoryTarget(rule.targetType(), Optional.of(rule.fallbackId()), Optional.empty()));
        return Optional.of(new ClosureClassification(target, rule.property()));
    }

    /**
     * Reads at most 1 hop of whitelisted captured fields on the closure object and projects only
     * verified model/domain instances matching the rule's target type. Never recurses.
     */
    private static Optional<HistoryTarget> extractCapturedTarget(
            final VerifiedMemberResolver resolver,
            final Object closure,
            final NativeHistoryClosureRuleCatalog.ClosureRule rule) {
        if (rule.capturedTargetFields().isEmpty()) {
            return Optional.empty();
        }
        final Class<?> closureClass = closure.getClass();
        for (final String fieldName : rule.capturedTargetFields()) {
            final Object fieldValue = readDeclaredField(closureClass, closure, fieldName);
            if (fieldValue == null) {
                continue;
            }
            try {
                final Optional<HistoryTarget> projected = ModelTargetProjection.resolve(resolver, fieldValue);
                if (projected.isPresent()
                        && rule.targetType().equals(projected.orElseThrow().type())) {
                    return projected;
                }
            } catch (RuntimeException unavailable) {
                // Fail closed to rule fallback target.
            }
        }
        return Optional.empty();
    }

    private static Object readDeclaredField(final Class<?> closureClass, final Object closure, final String fieldName) {
        try {
            final Field field = closureClass.getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(closure);
        } catch (ReflectiveOperationException | SecurityException unavailable) {
            return null;
        }
    }

    private static NativeHistoryDecodeResult decodeGeneric(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final Optional<HistoryTarget> resolvedTarget,
            final Optional<String> resolvedProperty,
            final Optional<String> customId,
            final String diagnosticCode) {
        final Optional<String> preCount = selectionCount(resolver, PRE_SELECTION, entry);
        final Optional<String> postCount = selectionCount(resolver, POST_SELECTION, entry);
        final boolean hasSelection = preCount.isPresent() || postCount.isPresent();
        final HistoryTarget target =
                resolvedTarget.orElseGet(() -> new HistoryTarget("DOCUMENT", customId, Optional.empty()));
        final HistoryChange change;
        if (hasSelection) {
            change = new HistoryChange(
                    HistoryChange.Operation.SET,
                    Optional.of(0),
                    Optional.of("selection"),
                    preCount,
                    postCount,
                    new HistoryEditContext(HistoryEditContext.Kind.DOCUMENT, Optional.empty(), List.of()));
        } else if (resolvedTarget.isPresent() && resolvedProperty.isPresent()) {
            change = new HistoryChange(
                    HistoryChange.Operation.SET,
                    Optional.of(0),
                    resolvedProperty,
                    Optional.empty(),
                    customId,
                    new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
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

    private record ClosureClassification(HistoryTarget target, String property) {}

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
