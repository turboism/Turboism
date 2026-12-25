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
 * Decodes verified auto-face, auto-yure, and deformer original-shape undo entries using passive
 * getters only.
 */
final class DeformerToolUndoDecoder implements NativeHistoryDecoder {

    private static final String AUTO_FACE_CLASS = "cubism.editor-history.semantic.auto-face-slider.class";
    private static final String AUTO_FACE_BEFORE = "cubism.editor-history.semantic.auto-face-slider.before";
    private static final String AUTO_FACE_AFTER = "cubism.editor-history.semantic.auto-face-slider.after";

    private static final String AUTO_YURE_MANAGER_CLASS = "cubism.editor-history.semantic.auto-yure-manager.class";
    private static final String AUTO_YURE_MANAGER_DEFORMER =
            "cubism.editor-history.semantic.auto-yure-manager.deformer";
    private static final String WARP_DEFORMER_SOURCE = "cubism.editor-history.semantic.warp-deformer.source";

    private static final String AUTO_YURE_STATUS_CLASS = "cubism.editor-history.semantic.auto-yure-status.class";
    private static final String AUTO_YURE_STATUS_PARAM = "cubism.editor-history.semantic.auto-yure-status.parameter";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private static final String ORIGINAL_SHAPE_CLASS = "cubism.editor-history.semantic.deformer-original-shape.class";
    private static final String ORIGINAL_SHAPE_DEFORMER =
            "cubism.editor-history.semantic.deformer-original-shape.deformer";

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                AUTO_FACE_CLASS,
                EditorHistorySemanticSelectorContract.AUTO_FACE_SLIDER_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeAutoFace(context.resolver(), entry, context.boundedLabel(label)));
        registrar.register(
                AUTO_YURE_MANAGER_CLASS,
                EditorHistorySemanticSelectorContract.AUTO_YURE_MANAGER_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeAutoYureManager(context.resolver(), entry, context.boundedLabel(label)));
        registrar.register(
                AUTO_YURE_STATUS_CLASS,
                EditorHistorySemanticSelectorContract.AUTO_YURE_STATUS_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeAutoYureStatus(context.resolver(), entry, context.boundedLabel(label)));
        registrar.register(
                ORIGINAL_SHAPE_CLASS,
                EditorHistorySemanticSelectorContract.DEFORMER_ORIGINAL_SHAPE_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeOriginalShape(context.resolver(), entry, context.boundedLabel(label)));
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return isAutoFace(resolver, entry)
                || isAutoYureManager(resolver, entry)
                || isAutoYureStatus(resolver, entry)
                || isOriginalShape(resolver, entry);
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
        if (isAutoFace(resolver, entry)) {
            return decodeAutoFace(resolver, entry, boundedLabel);
        }
        if (isAutoYureManager(resolver, entry)) {
            return decodeAutoYureManager(resolver, entry, boundedLabel);
        }
        if (isAutoYureStatus(resolver, entry)) {
            return decodeAutoYureStatus(resolver, entry, boundedLabel);
        }
        return decodeOriginalShape(resolver, entry, boundedLabel);
    }

    private static NativeHistoryDecodeResult decodeAutoFace(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        final Object rawBefore = resolver.invoke(AUTO_FACE_BEFORE, entry);
        final Object rawAfter = resolver.invoke(AUTO_FACE_AFTER, entry);
        final Optional<String> before =
                rawBefore instanceof Integer value ? Optional.of(Integer.toString(value)) : Optional.empty();
        final Optional<String> after =
                rawAfter instanceof Integer value ? Optional.of(Integer.toString(value)) : Optional.empty();
        final HistoryTarget target = new HistoryTarget("AUTO_FACE_DEFORMER", Optional.empty(), Optional.empty());
        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                label,
                HistoryOrigin.hostUnattributed(),
                target,
                "sliderValue",
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
    }

    private static NativeHistoryDecodeResult decodeAutoYureManager(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        final Object rawDeformer = resolver.invoke(AUTO_YURE_MANAGER_DEFORMER, entry);
        final Object rawSource = rawDeformer == null ? null : safeInvoke(resolver, WARP_DEFORMER_SOURCE, rawDeformer);
        final Optional<HistoryTarget> resolved = safeResolveModelTarget(resolver, rawSource);
        final HistoryTarget target =
                resolved.orElseGet(() -> new HistoryTarget("AUTO_YURE", Optional.empty(), Optional.empty()));
        final String property = resolved.isPresent() ? "autoYureConfig" : "config";
        return partialSet(label, target, property);
    }

    private static NativeHistoryDecodeResult decodeAutoYureStatus(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        final Object rawParamGuid = resolver.invoke(AUTO_YURE_STATUS_PARAM, entry);
        final String guid = rawParamGuid == null
                ? ""
                : ModelTargetProjection.semanticString(safeInvoke(resolver, GUID_VALUE, rawParamGuid));
        final HistoryTarget target =
                new HistoryTarget("AUTO_YURE", guid.isEmpty() ? Optional.empty() : Optional.of(guid), Optional.empty());
        return partialSet(label, target, "config");
    }

    private static NativeHistoryDecodeResult decodeOriginalShape(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        final Object rawDeformerSource = resolver.invoke(ORIGINAL_SHAPE_DEFORMER, entry);
        final Optional<HistoryTarget> resolved = safeResolveModelTarget(resolver, rawDeformerSource);
        final HistoryTarget target =
                resolved.orElseGet(() -> new HistoryTarget("DEFORMER", Optional.empty(), Optional.empty()));
        return partialSet(label, target, "originalShape");
    }

    private static NativeHistoryDecodeResult partialSet(
            final String label, final HistoryTarget target, final String property) {
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                Optional.of("history.before-value-unavailable")));
    }

    private static boolean isAutoFace(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.AUTO_FACE_SLIDER_REQUIRED_ALIASES)
                && resolver.isExactInstance(AUTO_FACE_CLASS, entry);
    }

    private static boolean isAutoYureManager(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.AUTO_YURE_MANAGER_REQUIRED_ALIASES)
                && resolver.isExactInstance(AUTO_YURE_MANAGER_CLASS, entry);
    }

    private static boolean isAutoYureStatus(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.AUTO_YURE_STATUS_REQUIRED_ALIASES)
                && resolver.isExactInstance(AUTO_YURE_STATUS_CLASS, entry);
    }

    private static boolean isOriginalShape(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.DEFORMER_ORIGINAL_SHAPE_REQUIRED_ALIASES)
                && resolver.isExactInstance(ORIGINAL_SHAPE_CLASS, entry);
    }

    private static Object safeInvoke(final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        try {
            return resolver.invoke(alias, receiver);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static Optional<HistoryTarget> safeResolveModelTarget(
            final VerifiedMemberResolver resolver, final Object source) {
        if (source == null) {
            return Optional.empty();
        }
        try {
            return ModelTargetProjection.resolve(resolver, source);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }
}
