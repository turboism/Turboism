package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Decodes verified form-animation undo entries ({@code FormAnimationUndo}, {@code FormAnimationUndoAllFrames}). */
final class FormAnimationUndoDecoder implements NativeHistoryDecoder {

    private static final String FRAME_CLASS = "cubism.editor-history.semantic.form-animation.class";
    private static final String FRAME_POS = "cubism.editor-history.semantic.form-animation.frame-pos";
    private static final String FRAME_LOCAL = "cubism.editor-history.semantic.form-animation.is-local";
    private static final String FRAME_SELECTED_OBJECTS =
            "cubism.editor-history.semantic.form-animation.selected-objects";
    private static final String FRAME_SELECTED_GUIDS = "cubism.editor-history.semantic.form-animation.selected-guids";
    private static final String FRAME_PREV_FRAMES = "cubism.editor-history.semantic.form-animation.prev-frames";
    private static final String FRAME_POST_FRAMES = "cubism.editor-history.semantic.form-animation.post-frames";
    private static final String CONTROLLABLE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String ALL_FRAMES_CLASS = "cubism.editor-history.semantic.form-animation-all.class";
    private static final String ALL_FRAMES_PREV = "cubism.editor-history.semantic.form-animation-all.prev-frames";
    private static final String ALL_FRAMES_POST = "cubism.editor-history.semantic.form-animation-all.post-frames";
    private static final String ALL_FRAMES_PREV_LOCAL =
            "cubism.editor-history.semantic.form-animation-all.prev-local-frames";
    private static final String ALL_FRAMES_POST_LOCAL =
            "cubism.editor-history.semantic.form-animation-all.post-local-frames";

    private static final String TYPE_FORM_ANIMATION = "FORM_ANIMATION";
    private static final int MAX_KEY_SAMPLE = 8;
    private static final int MAX_MAP_SCAN = 256;

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                FRAME_CLASS,
                EditorHistorySemanticSelectorContract.FORM_ANIMATION_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeSingleFrame(context.resolver(), entry, context.boundedLabel(label)));
        registrar.register(
                ALL_FRAMES_CLASS,
                EditorHistorySemanticSelectorContract.FORM_ANIMATION_ALL_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeAllFrames(context.resolver(), entry, context.boundedLabel(label)));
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
        return decodeAllFrames(resolver, entry, boundedLabel);
    }

    private static NativeHistoryDecodeResult decodeSingleFrame(
            final VerifiedMemberResolver resolver, final Object entry, final String boundedLabel) {
        final Object rawPos = safeInvoke(resolver, FRAME_POS, entry);
        final Object rawLocal = safeInvoke(resolver, FRAME_LOCAL, entry);
        final Optional<String> framePos =
                rawPos instanceof Integer pos ? Optional.of(Integer.toString(pos)) : Optional.empty();
        final Optional<Boolean> isLocal = rawLocal instanceof Boolean local ? Optional.of(local) : Optional.empty();
        final Optional<String> targetId =
                resolveSelectedObjectId(resolver, entry).or(() -> resolveSelectedGuid(resolver, entry));
        final HistoryTarget target = new HistoryTarget(TYPE_FORM_ANIMATION, targetId, Optional.empty());

        final Map<?, ?> prevMap = asMap(safeInvoke(resolver, FRAME_PREV_FRAMES, entry));
        final Map<?, ?> postMap = asMap(safeInvoke(resolver, FRAME_POST_FRAMES, entry));
        final boolean bothEmpty = prevMap != null && postMap != null && prevMap.isEmpty() && postMap.isEmpty();
        final Optional<String> before = prevMap == null || bothEmpty
                ? Optional.empty()
                : Optional.of(formatSingleFrameSummary(resolver, framePos, isLocal, prevMap));
        final Optional<String> after = postMap == null || bothEmpty
                ? Optional.empty()
                : Optional.of(formatSingleFrameSummary(resolver, framePos, isLocal, postMap));

        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                boundedLabel,
                HistoryOrigin.hostUnattributed(),
                target,
                "frame",
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
    }

    private static NativeHistoryDecodeResult decodeAllFrames(
            final VerifiedMemberResolver resolver, final Object entry, final String boundedLabel) {
        final HistoryTarget target = new HistoryTarget(TYPE_FORM_ANIMATION, Optional.empty(), Optional.empty());
        final Map<?, ?> prevGlobal = asMap(safeReadField(resolver, ALL_FRAMES_PREV, entry));
        final Map<?, ?> postGlobal = asMap(safeReadField(resolver, ALL_FRAMES_POST, entry));
        final Map<?, ?> prevLocal = asMap(safeReadField(resolver, ALL_FRAMES_PREV_LOCAL, entry));
        final Map<?, ?> postLocal = asMap(safeReadField(resolver, ALL_FRAMES_POST_LOCAL, entry));

        final boolean prevPresent = prevGlobal != null || prevLocal != null;
        final boolean postPresent = postGlobal != null || postLocal != null;
        final boolean bothEmpty = prevPresent
                && postPresent
                && totalMapSize(prevGlobal, prevLocal) == 0
                && totalMapSize(postGlobal, postLocal) == 0;

        final Optional<String> before = !prevPresent || bothEmpty
                ? Optional.empty()
                : Optional.of(formatAllFramesSummary(prevGlobal, prevLocal));
        final Optional<String> after = !postPresent || bothEmpty
                ? Optional.empty()
                : Optional.of(formatAllFramesSummary(postGlobal, postLocal));

        return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                boundedLabel,
                HistoryOrigin.hostUnattributed(),
                target,
                "frames",
                before,
                after,
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
    }

    private static String formatSingleFrameSummary(
            final VerifiedMemberResolver resolver,
            final Optional<String> framePos,
            final Optional<Boolean> isLocal,
            final Map<?, ?> snapshot) {
        final String frameToken = framePos.orElseGet(() -> HistoryVocabulary.encodeValueToken("UNKNOWN"));
        final String scopeToken = isLocal.map(local -> HistoryVocabulary.encodeValueToken(
                        local ? "FORM_ANIMATION_SCOPE_LOCAL" : "FORM_ANIMATION_SCOPE_GLOBAL"))
                .orElseGet(() -> HistoryVocabulary.encodeValueToken("UNKNOWN"));
        final String objectCount = Integer.toString(snapshot.size());
        final List<String> sampledKeys = sampleKeys(resolver, snapshot);
        if (!sampledKeys.isEmpty()) {
            final String keysText = snapshot.size() > sampledKeys.size()
                    ? String.join(", ", sampledKeys) + ", ..."
                    : String.join(", ", sampledKeys);
            return HistoryVocabulary.encodeValueToken(
                    "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS", frameToken, scopeToken, objectCount, keysText);
        }
        return HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SINGLE_FRAME", frameToken, scopeToken, objectCount);
    }

    private static String formatAllFramesSummary(final Map<?, ?> globalMap, final Map<?, ?> localMap) {
        final int globalObjects = globalMap == null ? 0 : globalMap.size();
        final int localObjects = localMap == null ? 0 : localMap.size();
        final String globalFrames = countBoundedFrames(globalMap);
        final String localFrames = countBoundedFrames(localMap);
        return HistoryVocabulary.encodeValueToken(
                "FORM_ANIMATION_ALL_FRAMES",
                Integer.toString(globalObjects),
                globalFrames,
                Integer.toString(localObjects),
                localFrames);
    }

    private static String countBoundedFrames(final Map<?, ?> map) {
        if (map == null || map.isEmpty()) {
            return "0";
        }
        int totalFrames = 0;
        int scanned = 0;
        for (final Object value : map.values()) {
            if (scanned >= MAX_MAP_SCAN) {
                return totalFrames + "+";
            }
            scanned++;
            if (value instanceof Collection<?> frames) {
                totalFrames += frames.size();
            } else if (value != null) {
                totalFrames++;
            }
        }
        return Integer.toString(totalFrames);
    }

    private static int totalMapSize(final Map<?, ?> first, final Map<?, ?> second) {
        return (first == null ? 0 : first.size()) + (second == null ? 0 : second.size());
    }

    private static List<String> sampleKeys(final VerifiedMemberResolver resolver, final Map<?, ?> map) {
        if (map.isEmpty()) {
            return List.of();
        }
        final List<String> keys = new ArrayList<>(Math.min(map.size(), MAX_KEY_SAMPLE));
        int inspected = 0;
        for (final Object key : map.keySet()) {
            if (keys.size() >= MAX_KEY_SAMPLE || inspected >= MAX_MAP_SCAN) {
                break;
            }
            inspected++;
            final String resolved = resolveKeyString(resolver, key);
            if (!resolved.isEmpty()) {
                keys.add(resolved);
            }
        }
        return keys;
    }

    private static String resolveKeyString(final VerifiedMemberResolver resolver, final Object key) {
        if (key == null) {
            return "";
        }
        if (key instanceof String text) {
            return ModelTargetProjection.semanticString(text);
        }
        if (resolver.hasAlias(GUID_VALUE)) {
            return ModelTargetProjection.semanticString(safeInvoke(resolver, GUID_VALUE, key));
        }
        return "";
    }

    private static Optional<String> resolveSelectedObjectId(final VerifiedMemberResolver resolver, final Object entry) {
        if (!resolver.hasAlias(FRAME_SELECTED_OBJECTS)
                || !resolver.hasAlias(CONTROLLABLE_ID)
                || !resolver.hasAlias(ID_VALUE)) {
            return Optional.empty();
        }
        try {
            return HistoryDecoderCallSites.withHandles(resolver, handles -> {
                final Object selected = handles.formAnimationSelectedObjects().invoke(entry);
                if (!(selected instanceof List<?> list)) {
                    return Optional.empty();
                }
                int scanned = 0;
                for (final Object obj : list) {
                    if (scanned >= MAX_MAP_SCAN) {
                        break;
                    }
                    scanned++;
                    if (obj == null) {
                        continue;
                    }
                    final Object rawId = handles.controllableSourceId().invoke(obj);
                    if (rawId == null) {
                        continue;
                    }
                    final String id = ModelTargetProjection.semanticString(
                            handles.idValue().invoke(rawId));
                    if (!id.isEmpty()) {
                        return Optional.of(id);
                    }
                }
                return Optional.empty();
            });
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Optional<String> resolveSelectedGuid(final VerifiedMemberResolver resolver, final Object entry) {
        if (!resolver.hasAlias(FRAME_SELECTED_GUIDS) || !resolver.hasAlias(GUID_VALUE)) {
            return Optional.empty();
        }
        try {
            return HistoryDecoderCallSites.withHandles(resolver, handles -> {
                final Object selected = handles.formAnimationSelectedGuids().invoke(entry);
                if (!(selected instanceof List<?> list)) {
                    return Optional.empty();
                }
                int scanned = 0;
                for (final Object guidObj : list) {
                    if (scanned >= MAX_MAP_SCAN) {
                        break;
                    }
                    scanned++;
                    if (guidObj == null) {
                        continue;
                    }
                    final String guid = ModelTargetProjection.semanticString(
                            handles.guidValue().invoke(guidObj));
                    if (!guid.isEmpty()) {
                        return Optional.of(guid);
                    }
                }
                return Optional.empty();
            });
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Map<?, ?> asMap(final Object value) {
        return value instanceof Map<?, ?> map ? map : null;
    }

    private static Object safeInvoke(final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        if (receiver == null || !resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return HistoryDecoderCallSites.withHandles(
                    resolver, handles -> handles.methodByAlias(alias).invoke(receiver));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static Object safeReadField(
            final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        if (receiver == null || !resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return HistoryDecoderCallSites.withHandles(
                    resolver, handles -> handles.fieldByAlias(alias).read(receiver));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static boolean isSingleFrame(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.FORM_ANIMATION_REQUIRED_ALIASES)
                && HistoryDecoderCallSites.withHandles(resolver, handles -> handles.isExactClass(FRAME_CLASS, entry));
    }

    private static boolean isAllFrames(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.FORM_ANIMATION_ALL_REQUIRED_ALIASES)
                && HistoryDecoderCallSites.withHandles(
                        resolver, handles -> handles.isExactClass(ALL_FRAMES_CLASS, entry));
    }
}
