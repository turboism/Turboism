package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry.WriterFootprint;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Decodes verified form-animation undo entries ({@code FormAnimationUndo}, {@code FormAnimationUndoAllFrames}). */
final class FormAnimationUndoDecoder implements NativeHistoryDecoder {

    private static final String FRAME_CLASS = "cubism.editor-history.semantic.form-animation.class";
    private static final String FRAME_POS = "cubism.editor-history.semantic.form-animation.frame-pos";
    private static final String FRAME_LOCAL = "cubism.editor-history.semantic.form-animation.is-local";
    private static final String FRAME_FORM_ANIMATION_SET =
            "cubism.editor-history.semantic.form-animation.form-animation-set";
    private static final String FRAME_SELECTED_OBJECTS =
            "cubism.editor-history.semantic.form-animation.selected-objects";
    private static final String FRAME_SELECTED_GUIDS = "cubism.editor-history.semantic.form-animation.selected-guids";
    private static final String FRAME_PREV_FRAMES = "cubism.editor-history.semantic.form-animation.prev-frames";
    private static final String FRAME_POST_FRAMES = "cubism.editor-history.semantic.form-animation.post-frames";
    private static final String CONTROLLABLE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String ALL_FRAMES_CLASS = "cubism.editor-history.semantic.form-animation-all.class";
    private static final String ALL_FRAMES_FORM_ANIMATION_SET =
            "cubism.editor-history.semantic.form-animation-all.form-animation-set";
    private static final String ALL_FRAMES_PREV = "cubism.editor-history.semantic.form-animation-all.prev-frames";
    private static final String ALL_FRAMES_POST = "cubism.editor-history.semantic.form-animation-all.post-frames";
    private static final String ALL_FRAMES_PREV_LOCAL =
            "cubism.editor-history.semantic.form-animation-all.prev-local-frames";
    private static final String ALL_FRAMES_POST_LOCAL =
            "cubism.editor-history.semantic.form-animation-all.post-local-frames";
    private static final String UNDOABLE_CAN_REDO = "cubism.editor-history.semantic.undoable.can-redo";
    private static final String FORM_ANIM_SET_MAP = "cubism.editor-model.form-animation-set.form-map";
    private static final String FORM_KEY_FORMS_KEYFRAMES = "cubism.editor-model.form-key-forms.keyframes";
    private static final String FORM_FRAME_POS = "cubism.editor-model.form-frame.pos";
    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    private static final String TYPE_FORM_ANIMATION = "FORM_ANIMATION";
    private static final int MAX_KEY_SAMPLE = 8;
    private static final int MAX_MAP_SCAN = 256;

    private record LiveSingleFrameSummary(int matchedCount, String summary) {}

    private record SingleFrameSnapshotSummary(int keyframeCount, List<String> sampledKeys) {}

    private record FormScopeSummary(int targets, int keyframes, boolean truncated) {}

    void registerExactRoutes(final NativeHistoryDecoderRegistry.ExactRouteRegistrar registrar) {
        registrar.register(
                FRAME_CLASS,
                EditorHistorySemanticSelectorContract.FORM_ANIMATION_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeSingleFrame(context, entry, context.boundedLabel(label)),
                WriterFootprint.writer((resolver, handles, entry, collector) ->
                        collectFormAnimationTarget(handles, entry, FRAME_FORM_ANIMATION_SET, collector)));
        registrar.register(
                ALL_FRAMES_CLASS,
                EditorHistorySemanticSelectorContract.FORM_ANIMATION_ALL_REQUIRED_ALIASES,
                (entry, label, context, depth, registry) ->
                        decodeAllFrames(context, entry, context.boundedLabel(label)),
                WriterFootprint.writer((resolver, handles, entry, collector) ->
                        collectFormAnimationTarget(handles, entry, ALL_FRAMES_FORM_ANIMATION_SET, collector)));
    }

    private static void collectFormAnimationTarget(
            final HistoryDecoderRuntime handles,
            final Object entry,
            final String targetAlias,
            final WriterFootprint.TargetCollector collector) {
        final Object target = handles.catalogMethod(targetAlias).invoke(entry);
        if (target == null) {
            collector.abortScan();
            return;
        }
        collector.recordTarget(target, WriterFootprint.TargetScope.DEFAULT);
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
            return decodeSingleFrame(context, entry, boundedLabel);
        }
        return decodeAllFrames(context, entry, boundedLabel);
    }

    private static NativeHistoryDecodeResult decodeSingleFrame(
            final NativeHistoryDecodeContext context, final Object entry, final String boundedLabel) {
        final VerifiedMemberResolver resolver = context.resolver();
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
        final Collection<?> selectedGuids = asCollection(safeInvoke(resolver, FRAME_SELECTED_GUIDS, entry));
        final Boolean canRedo = readCanRedo(resolver, entry);

        final SingleFrameSnapshotSummary prevSummary =
                prevMap == null ? null : summarizeSingleFrameSnapshot(resolver, prevMap);
        final boolean postUncaptured = isSingleFramePostUncaptured(prevMap, postMap, selectedGuids, canRedo);
        if (postUncaptured) {
            final Optional<String> before = prevSummary == null
                    ? Optional.empty()
                    : Optional.of(formatSingleFrameSummary(framePos, isLocal, prevSummary));
            if (context.mayReadLiveTarget(entry)) {
                final Optional<LiveSingleFrameSummary> liveAfter =
                        reconstructLiveSingleFrame(resolver, entry, rawPos, rawLocal, framePos, isLocal, selectedGuids);
                if (liveAfter.isPresent()) {
                    final LiveSingleFrameSummary reconstructed = liveAfter.orElseThrow();
                    final boolean bothEmpty = prevSummary != null
                            && prevSummary.keyframeCount() == 0
                            && reconstructed.matchedCount() == 0;
                    final Optional<String> resolvedBefore = bothEmpty ? Optional.empty() : before;
                    final Optional<String> resolvedAfter =
                            bothEmpty ? Optional.empty() : Optional.of(reconstructed.summary());
                    return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                            boundedLabel,
                            HistoryOrigin.hostUnattributed(),
                            target,
                            "frame",
                            resolvedBefore,
                            resolvedAfter,
                            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
                }
            }
            return NativeHistoryDecodeResult.decoded(postStateUnavailable(boundedLabel, target, "frame", before));
        }

        final SingleFrameSnapshotSummary postSummary =
                postMap == null ? null : summarizeSingleFrameSnapshot(resolver, postMap);
        final boolean bothEmpty = prevSummary != null
                && postSummary != null
                && prevSummary.keyframeCount() == 0
                && postSummary.keyframeCount() == 0;
        final Optional<String> before = prevSummary == null || bothEmpty
                ? Optional.empty()
                : Optional.of(formatSingleFrameSummary(framePos, isLocal, prevSummary));
        final Optional<String> after = postSummary == null || bothEmpty
                ? Optional.empty()
                : Optional.of(formatSingleFrameSummary(framePos, isLocal, postSummary));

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
            final NativeHistoryDecodeContext context, final Object entry, final String boundedLabel) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryTarget target = new HistoryTarget(TYPE_FORM_ANIMATION, Optional.empty(), Optional.empty());
        final Map<?, ?> prevGlobal = asMap(safeReadField(resolver, ALL_FRAMES_PREV, entry));
        final Map<?, ?> postGlobal = asMap(safeReadField(resolver, ALL_FRAMES_POST, entry));
        final Map<?, ?> prevLocal = asMap(safeReadField(resolver, ALL_FRAMES_PREV_LOCAL, entry));
        final Map<?, ?> postLocal = asMap(safeReadField(resolver, ALL_FRAMES_POST_LOCAL, entry));

        final boolean prevPresent = prevGlobal != null || prevLocal != null;
        final boolean postPresent = postGlobal != null || postLocal != null;
        final int prevTotal = totalMapSize(prevGlobal, prevLocal);
        final int postTotal = totalMapSize(postGlobal, postLocal);
        final Boolean canRedo = readCanRedo(resolver, entry);

        final boolean postUncaptured = postPresent && postTotal == 0 && Boolean.FALSE.equals(canRedo);
        if (postUncaptured) {
            final Optional<String> before =
                    !prevPresent ? Optional.empty() : Optional.of(formatAllFramesSummary(prevGlobal, prevLocal));
            if (context.mayReadLiveTarget(entry)) {
                final Optional<LiveSingleFrameSummary> liveAfter = reconstructLiveAllFrames(resolver, entry);
                if (liveAfter.isPresent()) {
                    final LiveSingleFrameSummary reconstructed = liveAfter.orElseThrow();
                    final boolean bothEmpty = prevPresent && prevTotal == 0 && reconstructed.matchedCount() == 0;
                    final Optional<String> resolvedBefore = bothEmpty ? Optional.empty() : before;
                    final Optional<String> resolvedAfter =
                            bothEmpty ? Optional.empty() : Optional.of(reconstructed.summary());
                    return NativeHistoryDecodeResult.decoded(SemanticHistoryDetailFactory.set(
                            boundedLabel,
                            HistoryOrigin.hostUnattributed(),
                            target,
                            "frames",
                            resolvedBefore,
                            resolvedAfter,
                            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
                }
            }
            return NativeHistoryDecodeResult.decoded(postStateUnavailable(boundedLabel, target, "frames", before));
        }

        final boolean bothEmpty = prevPresent && postPresent && prevTotal == 0 && postTotal == 0;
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

    private static boolean isSingleFramePostUncaptured(
            final Map<?, ?> prevMap,
            final Map<?, ?> postMap,
            final Collection<?> selectedGuids,
            final Boolean canRedo) {
        if (postMap == null || !postMap.isEmpty() || !Boolean.FALSE.equals(canRedo)) {
            return false;
        }
        final boolean hasPrev = prevMap != null && !prevMap.isEmpty();
        final boolean hasSelectedGuids = selectedGuids != null && !selectedGuids.isEmpty();
        return hasPrev || hasSelectedGuids;
    }

    private static Optional<LiveSingleFrameSummary> reconstructLiveSingleFrame(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final Object rawPos,
            final Object rawLocal,
            final Optional<String> framePos,
            final Optional<Boolean> isLocal,
            final Collection<?> selectedGuids) {
        if (!(rawPos instanceof Integer targetFramePos)
                || !(rawLocal instanceof Boolean local)
                || selectedGuids == null
                || !resolver.hasAlias(FRAME_FORM_ANIMATION_SET)
                || !resolver.hasAlias(FORM_ANIM_SET_MAP)
                || !resolver.hasAlias(FORM_KEY_FORMS_KEYFRAMES)
                || !resolver.hasAlias(FORM_FRAME_POS)) {
            return Optional.empty();
        }
        try {
            return HistoryDecoderRuntime.withHandles(resolver, handles -> {
                final Object formAnimationSet =
                        handles.group().formAnimationFormAnimationSet().invoke(entry);
                if (formAnimationSet == null) {
                    return Optional.empty();
                }
                final Map<?, ?> formMap =
                        asMap(handles.basicData().formAnimationSetFormMap().invoke(formAnimationSet, local));
                if (formMap == null) {
                    return Optional.empty();
                }
                final Set<Object> seenGuids = new LinkedHashSet<>();
                final List<String> sampledKeys = new ArrayList<>(MAX_KEY_SAMPLE);
                int scannedObjects = 0;
                int matchedCount = 0;
                for (final Object guid : selectedGuids) {
                    if (scannedObjects >= NativeHistoryDecodeContext.MAX_NODES) {
                        break;
                    }
                    if (guid == null || !seenGuids.add(guid)) {
                        continue;
                    }
                    scannedObjects++;
                    final Object keyForms = formMap.get(guid);
                    if (keyForms == null) {
                        continue;
                    }
                    if (hasKeyframeAtFrame(handles, keyForms, targetFramePos)) {
                        matchedCount++;
                        if (sampledKeys.size() < MAX_KEY_SAMPLE) {
                            final String resolved = resolveKeyString(resolver, guid);
                            if (!resolved.isEmpty()) {
                                sampledKeys.add(resolved);
                            }
                        }
                    }
                }
                return Optional.of(new LiveSingleFrameSummary(
                        matchedCount, formatSingleFrameCounts(framePos, isLocal, matchedCount, sampledKeys)));
            });
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static boolean hasKeyframeAtFrame(
            final HistoryDecoderRuntime handles, final Object keyForms, final int targetFramePos) {
        final Object rawKeyframes = keyForms instanceof Collection<?>
                ? keyForms
                : handles.basicData().formKeyFormsKeyframes().invoke(keyForms);
        if (!(rawKeyframes instanceof Collection<?> keyframes)) {
            return false;
        }
        int scanned = 0;
        for (final Object keyframe : keyframes) {
            if (scanned >= MAX_MAP_SCAN) {
                break;
            }
            scanned++;
            if (keyframe == null) {
                continue;
            }
            final Object pos = handles.structure().formFramePos().invoke(keyframe);
            if (pos instanceof Integer frame && frame == targetFramePos) {
                return true;
            }
        }
        return false;
    }

    private static Optional<LiveSingleFrameSummary> reconstructLiveAllFrames(
            final VerifiedMemberResolver resolver, final Object entry) {
        if (!resolver.hasAlias(ALL_FRAMES_FORM_ANIMATION_SET) || !resolver.hasAlias(FORM_ANIM_SET_MAP)) {
            return Optional.empty();
        }
        try {
            return HistoryDecoderRuntime.withHandles(resolver, handles -> {
                final Object formAnimationSet =
                        handles.group().formAnimationAllFormAnimationSet().invoke(entry);
                if (formAnimationSet == null) {
                    return Optional.empty();
                }
                final FormScopeSummary global =
                        summarizeLiveFormScope(resolver, handles, formAnimationSet, Boolean.FALSE);
                final FormScopeSummary local =
                        summarizeLiveFormScope(resolver, handles, formAnimationSet, Boolean.TRUE);
                if (global == null && local == null) {
                    return Optional.empty();
                }
                final FormScopeSummary resolvedGlobal = global != null ? global : new FormScopeSummary(0, 0, false);
                final FormScopeSummary resolvedLocal = local != null ? local : new FormScopeSummary(0, 0, false);
                final String summary = HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_ALL_FRAMES",
                        Integer.toString(resolvedGlobal.targets()),
                        resolvedGlobal.keyframes() + (resolvedGlobal.truncated() ? "+" : ""),
                        Integer.toString(resolvedLocal.targets()),
                        resolvedLocal.keyframes() + (resolvedLocal.truncated() ? "+" : ""));
                return Optional.of(
                        new LiveSingleFrameSummary(resolvedGlobal.targets() + resolvedLocal.targets(), summary));
            });
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static FormScopeSummary summarizeLiveFormScope(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object formAnimationSet,
            final Boolean isLocal) {
        final Map<?, ?> formMap =
                asMap(handles.basicData().formAnimationSetFormMap().invoke(formAnimationSet, isLocal));
        if (formMap == null) {
            return null;
        }
        int targets = 0;
        int keyframes = 0;
        boolean truncated = false;
        for (final Object value : formMap.values()) {
            if (targets >= NativeHistoryDecodeContext.MAX_NODES) {
                truncated = true;
                break;
            }
            targets++;
            if (value instanceof Map<?, ?> nestedMap) {
                keyframes += nestedMap.size();
            } else if (value instanceof Collection<?> nestedCollection) {
                keyframes += nestedCollection.size();
            } else if (value != null && resolver.hasAlias(FORM_KEY_FORMS_KEYFRAMES)) {
                final Object rawList =
                        handles.basicData().formKeyFormsKeyframes().invoke(value);
                if (rawList instanceof Collection<?> keyformList) {
                    keyframes += keyformList.size();
                }
            }
        }
        return new FormScopeSummary(formMap.size(), keyframes, truncated);
    }

    private static HistoryEntryDetail postStateUnavailable(
            final String boundedLabel,
            final HistoryTarget target,
            final String property,
            final Optional<String> before) {
        return new HistoryEntryDetail(
                boundedLabel,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        before,
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.of(POST_STATE_UNAVAILABLE));
    }

    private static Boolean readCanRedo(final VerifiedMemberResolver resolver, final Object entry) {
        final Object raw = safeInvoke(resolver, UNDOABLE_CAN_REDO, entry);
        return raw instanceof Boolean value ? value : null;
    }

    private static Collection<?> asCollection(final Object value) {
        return value instanceof Collection<?> collection ? collection : null;
    }

    private static String formatSingleFrameSummary(
            final Optional<String> framePos,
            final Optional<Boolean> isLocal,
            final SingleFrameSnapshotSummary summary) {
        return formatSingleFrameCounts(framePos, isLocal, summary.keyframeCount(), summary.sampledKeys());
    }

    private static String formatSingleFrameCounts(
            final Optional<String> framePos,
            final Optional<Boolean> isLocal,
            final int objectCountValue,
            final List<String> sampledKeys) {
        final String frameToken = framePos.orElseGet(() -> HistoryVocabulary.encodeValueToken("UNKNOWN"));
        final String scopeToken = isLocal.map(local -> HistoryVocabulary.encodeValueToken(
                        local ? "FORM_ANIMATION_SCOPE_LOCAL" : "FORM_ANIMATION_SCOPE_GLOBAL"))
                .orElseGet(() -> HistoryVocabulary.encodeValueToken("UNKNOWN"));
        final String objectCount = Integer.toString(objectCountValue);
        if (!sampledKeys.isEmpty()) {
            final String keysText = objectCountValue > sampledKeys.size()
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

    private static SingleFrameSnapshotSummary summarizeSingleFrameSnapshot(
            final VerifiedMemberResolver resolver, final Map<?, ?> snapshot) {
        if (snapshot.isEmpty()) {
            return new SingleFrameSnapshotSummary(0, List.of());
        }
        final List<String> keys = new ArrayList<>(Math.min(snapshot.size(), MAX_KEY_SAMPLE));
        int keyframeCount = 0;
        int scanned = 0;
        for (final Map.Entry<?, ?> entry : snapshot.entrySet()) {
            if (scanned >= MAX_MAP_SCAN) {
                break;
            }
            scanned++;
            if (entry.getValue() == null) {
                continue;
            }
            keyframeCount++;
            if (keys.size() < MAX_KEY_SAMPLE) {
                final String resolved = resolveKeyString(resolver, entry.getKey());
                if (!resolved.isEmpty()) {
                    keys.add(resolved);
                }
            }
        }
        return new SingleFrameSnapshotSummary(keyframeCount, keys);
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
            return HistoryDecoderRuntime.withHandles(resolver, handles -> {
                final Object selected =
                        handles.structure().formAnimationSelectedObjects().invoke(entry);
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
                    final Object rawId = handles.core().controllableSourceId().invoke(obj);
                    if (rawId == null) {
                        continue;
                    }
                    final String id = ModelTargetProjection.semanticString(
                            handles.core().idValue().invoke(rawId));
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
            return HistoryDecoderRuntime.withHandles(resolver, handles -> {
                final Object selected =
                        handles.structure().formAnimationSelectedGuids().invoke(entry);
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
                            handles.core().guidValue().invoke(guidObj));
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
            return HistoryDecoderRuntime.withHandles(
                    resolver, handles -> handles.catalogMethod(alias).invoke(receiver));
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
            return HistoryDecoderRuntime.withHandles(
                    resolver, handles -> handles.catalogField(alias).read(receiver));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static boolean isSingleFrame(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.FORM_ANIMATION_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(resolver, handles -> handles.isExactClass(FRAME_CLASS, entry));
    }

    private static boolean isAllFrames(final VerifiedMemberResolver resolver, final Object entry) {
        return NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.FORM_ANIMATION_ALL_REQUIRED_ALIASES)
                && HistoryDecoderRuntime.withHandles(
                        resolver, handles -> handles.isExactClass(ALL_FRAMES_CLASS, entry));
    }
}
