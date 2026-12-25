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

/** Decodes verified form-animation undo entries ({@code FormAnimationUndo}, {@code FormAnimationUndoAllFrames}). */
final class FormAnimationUndoDecoder implements NativeHistoryDecoder {

    private static final String FRAME_CLASS = "cubism.editor-history.semantic.form-animation.class";
    private static final String FRAME_POS = "cubism.editor-history.semantic.form-animation.frame-pos";
    private static final String FRAME_LOCAL = "cubism.editor-history.semantic.form-animation.is-local";
    private static final String FRAME_SELECTED_OBJECTS =
            "cubism.editor-history.semantic.form-animation.selected-objects";
    private static final String CONTROLLABLE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String ALL_FRAMES_CLASS = "cubism.editor-history.semantic.form-animation-all.class";

    private static final String TYPE_FORM_ANIMATION = "FORM_ANIMATION";

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                FRAME_CLASS,
                EditorHistorySemanticSelectorContract.FORM_ANIMATION_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeSingleFrame(context.resolver(), entry, context.boundedLabel(label)));
        registrar.register(
                ALL_FRAMES_CLASS,
                EditorHistorySemanticSelectorContract.FORM_ANIMATION_ALL_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) -> decodeAllFrames(context.boundedLabel(label)));
    }

    boolean supports(final VerifiedMemberResolver resolver, final Object entry) {
        return isSingleFrame(resolver, entry) || isAllFrames(resolver, entry);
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
        if (isSingleFrame(resolver, entry)) {
            return decodeSingleFrame(resolver, entry, boundedLabel);
        }
        return decodeAllFrames(boundedLabel);
    }

    private static NativeHistoryDecodeResult decodeSingleFrame(
            final VerifiedMemberResolver resolver, final Object entry, final String boundedLabel) {
        final Object rawPos = resolver.invoke(FRAME_POS, entry);
        final Object rawLocal = resolver.invoke(FRAME_LOCAL, entry);
        final Optional<String> framePos =
                rawPos instanceof Integer pos ? Optional.of(Integer.toString(pos)) : Optional.empty();
        final Optional<String> displayName =
                rawLocal instanceof Boolean local ? Optional.of(local ? "local" : "global") : Optional.empty();
        final Optional<String> targetId = resolveSelectedObjectId(resolver, entry);
        final HistoryTarget target = new HistoryTarget(TYPE_FORM_ANIMATION, targetId, displayName);
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("frame"),
                Optional.empty(),
                framePos,
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                boundedLabel,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                Optional.of("history.before-value-unavailable")));
    }

    private static NativeHistoryDecodeResult decodeAllFrames(final String boundedLabel) {
        final HistoryTarget target = new HistoryTarget(TYPE_FORM_ANIMATION, Optional.empty(), Optional.of("allFrames"));
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("frames"),
                Optional.empty(),
                Optional.of("all"),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                boundedLabel,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                Optional.of("history.before-value-unavailable")));
    }

    private static Optional<String> resolveSelectedObjectId(final VerifiedMemberResolver resolver, final Object entry) {
        if (!resolver.hasAlias(FRAME_SELECTED_OBJECTS)
                || !resolver.hasAlias(CONTROLLABLE_ID)
                || !resolver.hasAlias(ID_VALUE)) {
            return Optional.empty();
        }
        try {
            final Object selected = resolver.invoke(FRAME_SELECTED_OBJECTS, entry);
            if (!(selected instanceof List<?> list)) {
                return Optional.empty();
            }
            for (final Object obj : list) {
                if (obj == null) {
                    continue;
                }
                final Object rawId = resolver.invoke(CONTROLLABLE_ID, obj);
                if (rawId == null) {
                    continue;
                }
                final String id = ModelTargetProjection.semanticString(resolver.invoke(ID_VALUE, rawId));
                if (!id.isEmpty()) {
                    return Optional.of(id);
                }
            }
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    private static boolean isSingleFrame(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.FORM_ANIMATION_REQUIRED_ALIASES)
                && resolver.isExactInstance(FRAME_CLASS, entry);
    }

    private static boolean isAllFrames(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.FORM_ANIMATION_ALL_REQUIRED_ALIASES)
                && resolver.isExactInstance(ALL_FRAMES_CLASS, entry);
    }
}
