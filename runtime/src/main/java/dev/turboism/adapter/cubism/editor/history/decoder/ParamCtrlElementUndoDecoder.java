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

/** Decodes verified {@code ParamCtrlGroupSet$Undo_AddOrRemoveElement} subclasses (marker and point). */
final class ParamCtrlElementUndoDecoder implements NativeHistoryDecoder {

    private static final String MARKER_CLASS = "cubism.editor-history.semantic.param-ctrl-marker.class";
    private static final String POINT_CLASS = "cubism.editor-history.semantic.param-ctrl-point.class";
    private static final String IS_ADD = "cubism.editor-history.semantic.param-ctrl-element.is-add";

    static java.util.Set<String> declaredTargetTypes() {
        return java.util.Set.of("PARAM_CTRL_MARKER", "PARAM_CTRL_POINT");
    }

    static java.util.Set<String> declaredDiagnosticCodes() {
        return java.util.Set.of("history.detail.param-ctrl-shape-invalid", "history.detail.native-target-unavailable");
    }

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                MARKER_CLASS,
                EditorHistorySemanticSelectorContract.PARAM_CTRL_MARKER_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeElement(context.resolver(), entry, context.boundedLabel(label), "PARAM_CTRL_MARKER"));
        registrar.register(
                POINT_CLASS,
                EditorHistorySemanticSelectorContract.PARAM_CTRL_POINT_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeElement(context.resolver(), entry, context.boundedLabel(label), "PARAM_CTRL_POINT"));
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return isMarker(resolver, entry) || isPoint(resolver, entry);
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final String targetType = isMarker(resolver, entry) ? "PARAM_CTRL_MARKER" : "PARAM_CTRL_POINT";
        return decodeElement(resolver, entry, context.boundedLabel(label), targetType);
    }

    private static NativeHistoryDecodeResult decodeElement(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String boundedLabel,
            final String targetType) {
        final Object rawAdd = resolver.invoke(IS_ADD, entry);
        if (!(rawAdd instanceof Boolean isAdd)) {
            return NativeHistoryDecodeResult.failed("history.detail.param-ctrl-shape-invalid");
        }
        final HistoryTarget target = new HistoryTarget(targetType, Optional.empty(), Optional.empty());
        final HistoryChange change = new HistoryChange(
                isAdd ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                boundedLabel,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                Optional.of("history.detail.native-target-unavailable")));
    }

    private static boolean isMarker(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.PARAM_CTRL_MARKER_REQUIRED_ALIASES)
                && resolver.isExactInstance(MARKER_CLASS, entry);
    }

    private static boolean isPoint(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.PARAM_CTRL_POINT_REQUIRED_ALIASES)
                && resolver.isExactInstance(POINT_CLASS, entry);
    }
}
