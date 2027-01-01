package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Decodes {@code SimpleUndo} snapshots targeting {@code ParameterBookmarkLabelSet} or
 * {@code ParameterBookmarkLabelCarrierTrackSet} via pure structural diffing of verified host
 * selectors.
 *
 * <p>Reuses {@link NativeHistoryDecodeContext#mayReadLiveTarget(Object)} when {@code redoData} is
 * absent on freshly committed entries, and degrades to {@link HistoryAction.DetailLevel#PARTIAL}
 * with {@code history.detail.post-state-unavailable} when live target reads are withheld. Never
 * invokes {@link Object#toString()} on host objects or reads localizable display labels.</p>
 */
final class ParameterBookmarkUndoDecoder {

    private static final String TARGET_BOOKMARK = "ANIMATION_PARAMETER_BOOKMARK";
    private static final String TARGET_BOOKMARK_TRACK = "ANIMATION_PARAMETER_BOOKMARK_TRACK";
    private static final String PROP_TITLE = "bookmarkTitle";
    private static final String PROP_PARAMETERS = "bookmarkParameters";
    private static final String PROP_POSITION = "bookmarkPosition";
    private static final String PROP_ORDER = "bookmarkOrder";
    private static final String PROP_COPY = "bookmarkCopy";
    private static final String PROP_TRACK_ORDER = "bookmarkTrackOrder";

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";
    private static final String VALUE_UNSUPPORTED = "history.detail.value-unsupported";
    private static final String VALUE_CODEC_UNAVAILABLE = "history.value-codec-unavailable";
    private static final String UNCHANGED_BASIC_DATA = "history.detail.unchanged-basic-data";
    private static final String NODE_OR_DEPTH_LIMIT = "history.detail.node-or-depth-limit";
    private static final String UNMAPPED = "history.semantic-operation-unmapped";

    private static final HistoryEditContext OBJECT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

    private ParameterBookmarkUndoDecoder() {}

    static Optional<NativeHistoryDecodeResult> tryDecode(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        if (target == null || undo == null) {
            return Optional.empty();
        }
        final VerifiedMemberResolver resolver = context.resolver();
        if (!NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.ANIMATION_PARAMETER_BOOKMARK_REQUIRED_ALIASES)) {
            return Optional.empty();
        }
        final HistoryDecoderRuntime handles = context.handles();
        if (isExactInstance(
                        (handles.core().hasParameterBookmarkLabelSetClass()
                                ? handles.core().parameterBookmarkLabelSetClass()
                                : null),
                        target)
                && isExactInstance(
                        (handles.core().hasParameterBookmarkLabelSetClass()
                                ? handles.core().parameterBookmarkLabelSetClass()
                                : null),
                        undo)) {
            return Optional.of(decodeLabelSet(entry, context.boundedLabel(label), target, undo, redo, context));
        }
        if (isExactInstance(
                        (handles.core().hasParameterBookmarkCarrierTrackSetClass()
                                ? handles.core().parameterBookmarkCarrierTrackSetClass()
                                : null),
                        target)
                && isExactInstance(
                        (handles.core().hasParameterBookmarkCarrierTrackSetClass()
                                ? handles.core().parameterBookmarkCarrierTrackSetClass()
                                : null),
                        undo)) {
            return Optional.of(decodeCarrierTrackSet(entry, context.boundedLabel(label), target, undo, redo, context));
        }
        return Optional.empty();
    }

    private static NativeHistoryDecodeResult decodeLabelSet(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final HistoryDecoderRuntime handles = context.handles();
        final Optional<String> ownerTrackGuid = readLabelSetOwnerGuid(handles, target);
        final Object post = resolvePostState(entry, target, redo, context);
        if (post == null) {
            return targetWithoutPostState(label, new HistoryTarget(TARGET_BOOKMARK, ownerTrackGuid, Optional.empty()));
        }
        if (!isExactInstance(
                (handles.core().hasParameterBookmarkLabelSetClass()
                        ? handles.core().parameterBookmarkLabelSetClass()
                        : null),
                post)) {
            return NativeHistoryDecodeResult.unsupported(VALUE_UNSUPPORTED);
        }
        final BookmarkListResult before = readLabelCollection(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkLabelSetLabels()
                                ? handles.core().parameterBookmarkLabelSetLabels()
                                : null),
                        "cubism.editor-model.parameter-bookmark-label-set.labels",
                        undo));
        final BookmarkListResult after = readLabelCollection(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkLabelSetLabels()
                                ? handles.core().parameterBookmarkLabelSetLabels()
                                : null),
                        "cubism.editor-model.parameter-bookmark-label-set.labels",
                        post));
        if (before.invalid() || after.invalid()) {
            return NativeHistoryDecodeResult.unsupported(VALUE_CODEC_UNAVAILABLE);
        }
        final boolean truncated = before.truncated() || after.truncated();
        final Optional<String> resolvedTrackId =
                ownerTrackGuid.isPresent() ? ownerTrackGuid : singleTrackGuid(before.items(), after.items());
        return diffBookmarkLists(label, before.items(), after.items(), resolvedTrackId, false, truncated);
    }

    private static NativeHistoryDecodeResult decodeCarrierTrackSet(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final HistoryDecoderRuntime handles = context.handles();
        final Object post = resolvePostState(entry, target, redo, context);
        if (post == null) {
            final GuidListResult liveTracks = readGuidList(
                    handles,
                    invokeRequired(
                            (handles.core().hasParameterBookmarkCarrierTrackSetSortedTrack()
                                    ? handles.core().parameterBookmarkCarrierTrackSetSortedTrack()
                                    : null),
                            "cubism.editor-model.parameter-bookmark-carrier-track-set.sorted-track",
                            undo));
            final Optional<String> targetId =
                    liveTracks.invalid() || liveTracks.values().size() != 1
                            ? Optional.empty()
                            : Optional.of(liveTracks.values().get(0));
            return targetWithoutPostState(label, new HistoryTarget(TARGET_BOOKMARK_TRACK, targetId, Optional.empty()));
        }
        if (!isExactInstance(
                (handles.core().hasParameterBookmarkCarrierTrackSetClass()
                        ? handles.core().parameterBookmarkCarrierTrackSetClass()
                        : null),
                post)) {
            return NativeHistoryDecodeResult.unsupported(VALUE_UNSUPPORTED);
        }
        final GuidListResult beforeTracks = readGuidList(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkCarrierTrackSetSortedTrack()
                                ? handles.core().parameterBookmarkCarrierTrackSetSortedTrack()
                                : null),
                        "cubism.editor-model.parameter-bookmark-carrier-track-set.sorted-track",
                        undo));
        final GuidListResult afterTracks = readGuidList(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkCarrierTrackSetSortedTrack()
                                ? handles.core().parameterBookmarkCarrierTrackSetSortedTrack()
                                : null),
                        "cubism.editor-model.parameter-bookmark-carrier-track-set.sorted-track",
                        post));
        final BookmarkListResult beforeLabels = readLabelCollection(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkCarrierTrackSetAllKeyObjects()
                                ? handles.core().parameterBookmarkCarrierTrackSetAllKeyObjects()
                                : null),
                        "cubism.editor-model.parameter-bookmark-carrier-track-set.all-key-objects",
                        undo));
        final BookmarkListResult afterLabels = readLabelCollection(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkCarrierTrackSetAllKeyObjects()
                                ? handles.core().parameterBookmarkCarrierTrackSetAllKeyObjects()
                                : null),
                        "cubism.editor-model.parameter-bookmark-carrier-track-set.all-key-objects",
                        post));
        if (beforeTracks.invalid() || afterTracks.invalid() || beforeLabels.invalid() || afterLabels.invalid()) {
            return NativeHistoryDecodeResult.unsupported(VALUE_CODEC_UNAVAILABLE);
        }
        final boolean truncated = beforeTracks.truncated()
                || afterTracks.truncated()
                || beforeLabels.truncated()
                || afterLabels.truncated();
        if (beforeLabels.items().equals(afterLabels.items())) {
            if (beforeTracks.values().equals(afterTracks.values())) {
                return truncated
                        ? partialLimitResult(
                                label, new HistoryTarget(TARGET_BOOKMARK_TRACK, Optional.empty(), Optional.empty()))
                        : NativeHistoryDecodeResult.noChange(UNCHANGED_BASIC_DATA);
            }
            final Optional<String> movedTrackId = detectMovedTrackGuid(beforeTracks.values(), afterTracks.values());
            final HistoryTarget historyTarget =
                    new HistoryTarget(TARGET_BOOKMARK_TRACK, movedTrackId, Optional.empty());
            final String beforeValue = boundJoined(beforeTracks.values());
            final String afterValue = boundJoined(afterTracks.values());
            final HistoryChange change = setChange(PROP_TRACK_ORDER, beforeValue, afterValue);
            return finalizeResult(label, historyTarget, change, truncated);
        }
        return diffBookmarkLists(label, beforeLabels.items(), afterLabels.items(), Optional.empty(), true, truncated);
    }

    private static NativeHistoryDecodeResult diffBookmarkLists(
            final String label,
            final List<BookmarkItem> before,
            final List<BookmarkItem> after,
            final Optional<String> defaultTrackId,
            final boolean allowCrossTrackCopyDetection,
            final boolean truncated) {
        if (before.equals(after)) {
            return truncated
                    ? partialLimitResult(label, new HistoryTarget(TARGET_BOOKMARK, defaultTrackId, Optional.empty()))
                    : NativeHistoryDecodeResult.noChange(UNCHANGED_BASIC_DATA);
        }
        final MatchResult match = matchUnchanged(before, after);
        final List<BookmarkItem> removed = match.removed();
        final List<BookmarkItem> added = match.added();

        // Pure additions
        if (removed.isEmpty() && !added.isEmpty()) {
            final Optional<String> targetId = resolveAffectedTrackId(defaultTrackId, added);
            final Optional<String> targetName =
                    added.size() == 1 ? nonEmpty(added.get(0).title()) : Optional.empty();
            final HistoryTarget historyTarget = new HistoryTarget(TARGET_BOOKMARK, targetId, targetName);
            final boolean crossTrackCopy =
                    allowCrossTrackCopyDetection && added.size() == 1 && isCrossTrackCopy(added.get(0), before);
            if (added.size() > 1 || crossTrackCopy) {
                final HistoryChange change = setChange(
                        PROP_COPY,
                        HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(before.size())),
                        HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(after.size())));
                return finalizeResult(label, historyTarget, change, truncated);
            }
            final BookmarkItem created = added.get(0);
            final HistoryChange change = new HistoryChange(
                    HistoryChange.Operation.ADD,
                    Optional.of(0),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(bookmarkSummary(created)),
                    OBJECT_CONTEXT);
            return finalizeResult(label, historyTarget, change, truncated);
        }

        // Pure removals
        if (added.isEmpty() && !removed.isEmpty()) {
            final Optional<String> targetId = resolveAffectedTrackId(defaultTrackId, removed);
            final Optional<String> targetName =
                    removed.size() == 1 ? nonEmpty(removed.get(0).title()) : Optional.empty();
            final HistoryTarget historyTarget = new HistoryTarget(TARGET_BOOKMARK, targetId, targetName);
            final HistoryChange change = new HistoryChange(
                    HistoryChange.Operation.REMOVE,
                    Optional.of(0),
                    Optional.empty(),
                    Optional.of(bookmarkSummary(removed.get(0))),
                    Optional.empty(),
                    OBJECT_CONTEXT);
            return finalizeResult(label, historyTarget, change, truncated);
        }

        // Pure reorder (same multiset of items, different order)
        if (added.isEmpty() && removed.isEmpty()) {
            final List<BookmarkItem> movedItems = collectOrderChangedItems(before, after);
            final Optional<String> targetId = resolveAffectedTrackId(defaultTrackId, movedItems);
            final HistoryTarget historyTarget = new HistoryTarget(TARGET_BOOKMARK, targetId, Optional.empty());
            final HistoryChange change = setChange(PROP_ORDER, titleSequence(before), titleSequence(after));
            return finalizeResult(label, historyTarget, change, truncated);
        }

        // Same-size in-place edits (rename, parameter list update, position update, or owner track move)
        if (before.size() == after.size()) {
            final List<Integer> diffIndices = new ArrayList<>();
            for (int i = 0; i < before.size(); i++) {
                if (!before.get(i).equals(after.get(i))) {
                    diffIndices.add(i);
                }
            }
            if (!diffIndices.isEmpty()) {
                boolean titleChanged = false;
                boolean paramsChanged = false;
                boolean positionChanged = false;
                boolean ownerTrackChanged = false;
                final List<BookmarkItem> affectedAfter = new ArrayList<>(diffIndices.size());
                for (final int idx : diffIndices) {
                    final BookmarkItem left = before.get(idx);
                    final BookmarkItem right = after.get(idx);
                    affectedAfter.add(right);
                    if (!left.title().equals(right.title())) {
                        titleChanged = true;
                    }
                    if (!left.paramIds().equals(right.paramIds())) {
                        paramsChanged = true;
                    }
                    if (!left.position().equals(right.position())) {
                        positionChanged = true;
                    }
                    if (!left.ownerTrackGuid().equals(right.ownerTrackGuid())) {
                        ownerTrackChanged = true;
                    }
                }
                final int distinctChannels = (titleChanged ? 1 : 0)
                        + (paramsChanged ? 1 : 0)
                        + (positionChanged ? 1 : 0)
                        + (ownerTrackChanged ? 1 : 0);
                if (distinctChannels == 1) {
                    final Optional<String> targetId = resolveAffectedTrackId(defaultTrackId, affectedAfter);
                    final BookmarkItem firstBefore = before.get(diffIndices.get(0));
                    final BookmarkItem firstAfter = after.get(diffIndices.get(0));
                    final Optional<String> targetName =
                            diffIndices.size() == 1 ? nonEmpty(firstAfter.title()) : Optional.empty();
                    final HistoryTarget historyTarget = new HistoryTarget(TARGET_BOOKMARK, targetId, targetName);
                    if (titleChanged) {
                        return finalizeResult(
                                label,
                                historyTarget,
                                setChange(PROP_TITLE, firstBefore.title(), firstAfter.title()),
                                truncated);
                    }
                    if (paramsChanged) {
                        return finalizeResult(
                                label,
                                historyTarget,
                                setChange(
                                        PROP_PARAMETERS,
                                        boundJoined(firstBefore.paramIds()),
                                        boundJoined(firstAfter.paramIds())),
                                truncated);
                    }
                    if (positionChanged) {
                        return finalizeResult(
                                label,
                                historyTarget,
                                setChange(PROP_POSITION, firstBefore.position(), firstAfter.position()),
                                truncated);
                    }
                    if (ownerTrackChanged) {
                        return finalizeResult(
                                label,
                                historyTarget,
                                setChange(PROP_ORDER, firstBefore.ownerTrackGuid(), firstAfter.ownerTrackGuid()),
                                truncated);
                    }
                }
            }
        }

        // Cross-track move where item also changed position in allKeyObjectList
        if (removed.size() == 1 && added.size() == 1) {
            final BookmarkItem left = removed.get(0);
            final BookmarkItem right = added.get(0);
            if (!left.ownerTrackGuid().equals(right.ownerTrackGuid())
                    && left.title().equals(right.title())
                    && left.paramIds().equals(right.paramIds())
                    && left.position().equals(right.position())) {
                final Optional<String> targetId =
                        nonEmpty(right.ownerTrackGuid()).or(() -> defaultTrackId);
                final HistoryTarget historyTarget =
                        new HistoryTarget(TARGET_BOOKMARK, targetId, nonEmpty(right.title()));
                return finalizeResult(
                        label,
                        historyTarget,
                        setChange(PROP_ORDER, left.ownerTrackGuid(), right.ownerTrackGuid()),
                        truncated);
            }
        }

        return NativeHistoryDecodeResult.unsupported(UNMAPPED);
    }

    private static boolean isCrossTrackCopy(final BookmarkItem added, final List<BookmarkItem> before) {
        if (added.ownerTrackGuid().isEmpty()) {
            return false;
        }
        for (final BookmarkItem existing : before) {
            if (!existing.ownerTrackGuid().isEmpty()
                    && !existing.ownerTrackGuid().equals(added.ownerTrackGuid())
                    && existing.title().equals(added.title())
                    && isParameterSubset(added.paramIds(), existing.paramIds())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isParameterSubset(final List<String> candidate, final List<String> source) {
        if (candidate.isEmpty()) {
            return true;
        }
        final Set<String> sourceSet = new LinkedHashSet<>(source);
        return sourceSet.containsAll(candidate);
    }

    private static MatchResult matchUnchanged(final List<BookmarkItem> before, final List<BookmarkItem> after) {
        final Map<BookmarkItem, Integer> beforeCounts = new HashMap<>();
        for (final BookmarkItem item : before) {
            beforeCounts.merge(item, 1, Integer::sum);
        }
        final List<BookmarkItem> added = new ArrayList<>();
        for (final BookmarkItem item : after) {
            final Integer count = beforeCounts.get(item);
            if (count != null && count > 0) {
                if (count == 1) {
                    beforeCounts.remove(item);
                } else {
                    beforeCounts.put(item, count - 1);
                }
            } else {
                added.add(item);
            }
        }
        final List<BookmarkItem> removed = new ArrayList<>();
        for (final BookmarkItem item : before) {
            final Integer remaining = beforeCounts.get(item);
            if (remaining != null && remaining > 0) {
                removed.add(item);
                if (remaining == 1) {
                    beforeCounts.remove(item);
                } else {
                    beforeCounts.put(item, remaining - 1);
                }
            }
        }
        return new MatchResult(removed, added);
    }

    private static List<BookmarkItem> collectOrderChangedItems(
            final List<BookmarkItem> before, final List<BookmarkItem> after) {
        final List<BookmarkItem> changed = new ArrayList<>();
        final int size = Math.min(before.size(), after.size());
        for (int i = 0; i < size; i++) {
            if (!before.get(i).equals(after.get(i))) {
                changed.add(after.get(i));
            }
        }
        return changed;
    }

    private static Optional<String> detectMovedTrackGuid(final List<String> before, final List<String> after) {
        final List<String> differing = new ArrayList<>();
        final int size = Math.min(before.size(), after.size());
        for (int i = 0; i < size; i++) {
            if (!before.get(i).equals(after.get(i))) {
                differing.add(after.get(i));
            }
        }
        if (differing.size() == 1) {
            return nonEmpty(differing.get(0));
        }
        for (final String track : after) {
            if (!before.contains(track)) {
                return nonEmpty(track);
            }
        }
        for (final String track : before) {
            if (!after.contains(track)) {
                return nonEmpty(track);
            }
        }
        if (!differing.isEmpty()) {
            return nonEmpty(differing.get(0));
        }
        return Optional.empty();
    }

    private static Optional<String> resolveAffectedTrackId(
            final Optional<String> defaultTrackId, final List<BookmarkItem> affected) {
        final Set<String> distinct = new LinkedHashSet<>();
        for (final BookmarkItem item : affected) {
            if (!item.ownerTrackGuid().isEmpty()) {
                distinct.add(item.ownerTrackGuid());
            }
        }
        if (distinct.size() == 1) {
            return Optional.of(distinct.iterator().next());
        }
        return defaultTrackId;
    }

    private static Optional<String> singleTrackGuid(final List<BookmarkItem> before, final List<BookmarkItem> after) {
        final Set<String> distinct = new LinkedHashSet<>();
        for (final BookmarkItem item : before) {
            if (!item.ownerTrackGuid().isEmpty()) {
                distinct.add(item.ownerTrackGuid());
            }
        }
        for (final BookmarkItem item : after) {
            if (!item.ownerTrackGuid().isEmpty()) {
                distinct.add(item.ownerTrackGuid());
            }
        }
        return distinct.size() == 1 ? Optional.of(distinct.iterator().next()) : Optional.empty();
    }

    private static Optional<String> readLabelSetOwnerGuid(final HistoryDecoderRuntime handles, final Object labelSet) {
        final Object owner = invokeRequired(
                (handles.core().hasParameterBookmarkLabelSetOwner()
                        ? handles.core().parameterBookmarkLabelSetOwner()
                        : null),
                "cubism.editor-model.parameter-bookmark-label-set.owner",
                labelSet);
        if (owner == null) {
            return Optional.empty();
        }
        final Object guid = invokeRequired(
                (handles.core().hasTrackSourceGuid() ? handles.core().trackSourceGuid() : null),
                "cubism.editor-model.track-source.guid",
                owner);
        if (guid == null) {
            return Optional.empty();
        }
        final Object raw = invokeRequired(
                (handles.core().hasGuidValue() ? handles.core().guidValue() : null),
                "cubism.editor-model.guid.value",
                guid);
        return raw instanceof String text ? nonEmpty(boundText(text).value()) : Optional.empty();
    }

    private static BookmarkListResult readLabelCollection(
            final HistoryDecoderRuntime handles, final Object rawCollection) {
        if (rawCollection == null) {
            return new BookmarkListResult(List.of(), false, false);
        }
        if (!(rawCollection instanceof Collection<?> items)) {
            return BookmarkListResult.INVALID;
        }
        final List<BookmarkItem> result = new ArrayList<>();
        boolean truncated = false;
        int visited = 0;
        for (final Object item : items) {
            if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                truncated = true;
                break;
            }
            visited++;
            if (item == null) {
                continue;
            }
            if (!isExactInstance(
                    (handles.core().hasParameterBookmarkLabelClass()
                            ? handles.core().parameterBookmarkLabelClass()
                            : null),
                    item)) {
                return BookmarkListResult.INVALID;
            }
            final BookmarkItemResult parsed = readBookmarkItem(handles, item);
            if (parsed.invalid()) {
                return BookmarkListResult.INVALID;
            }
            truncated |= parsed.truncated();
            result.add(parsed.item());
        }
        return new BookmarkListResult(List.copyOf(result), truncated, false);
    }

    private static BookmarkItemResult readBookmarkItem(final HistoryDecoderRuntime handles, final Object bookmark) {
        final BoundedString title = readBoundedString(invokeRequired(
                (handles.core().hasParameterBookmarkLabelTitle()
                        ? handles.core().parameterBookmarkLabelTitle()
                        : null),
                "cubism.editor-model.parameter-bookmark-label.title",
                bookmark));
        if (title.invalid()) {
            return BookmarkItemResult.INVALID;
        }
        final Object rawOwnerGuid = invokeRequired(
                (handles.core().hasParameterBookmarkLabelOwnerTrackGuid()
                        ? handles.core().parameterBookmarkLabelOwnerTrackGuid()
                        : null),
                "cubism.editor-model.parameter-bookmark-label.owner-track-guid",
                bookmark);
        final BoundedString ownerGuid = readGuid(handles, rawOwnerGuid);
        if (ownerGuid.invalid()) {
            return BookmarkItemResult.INVALID;
        }
        final IdListResult paramIds = readParamIdList(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkLabelParamIds()
                                ? handles.core().parameterBookmarkLabelParamIds()
                                : null),
                        "cubism.editor-model.parameter-bookmark-label.param-ids",
                        bookmark));
        if (paramIds.invalid()) {
            return BookmarkItemResult.INVALID;
        }
        final BoundedString trackPos = readVector2(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkLabelTrackPosition()
                                ? handles.core().parameterBookmarkLabelTrackPosition()
                                : null),
                        "cubism.editor-model.parameter-bookmark-label.track-position",
                        bookmark));
        final BoundedString canvasPos = readVector2(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkLabelCanvasPosition()
                                ? handles.core().parameterBookmarkLabelCanvasPosition()
                                : null),
                        "cubism.editor-model.parameter-bookmark-label.canvas-position",
                        bookmark));
        final BoundedString viewPos = readVector2(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkLabelViewPosition()
                                ? handles.core().parameterBookmarkLabelViewPosition()
                                : null),
                        "cubism.editor-model.parameter-bookmark-label.view-position",
                        bookmark));
        final BoundedString windowPos = readPoint(
                handles,
                invokeRequired(
                        (handles.core().hasParameterBookmarkLabelWindowPosition()
                                ? handles.core().parameterBookmarkLabelWindowPosition()
                                : null),
                        "cubism.editor-model.parameter-bookmark-label.window-position",
                        bookmark));
        if (trackPos.invalid() || canvasPos.invalid() || viewPos.invalid() || windowPos.invalid()) {
            return BookmarkItemResult.INVALID;
        }
        final BoundedString position =
                boundText(trackPos.value() + "|" + canvasPos.value() + "|" + viewPos.value() + "|" + windowPos.value());
        final boolean truncated =
                title.truncated() || ownerGuid.truncated() || paramIds.truncated() || position.truncated();
        return new BookmarkItemResult(
                new BookmarkItem(ownerGuid.value(), title.value(), paramIds.values(), position.value()),
                truncated,
                false);
    }

    private static IdListResult readParamIdList(final HistoryDecoderRuntime handles, final Object rawList) {
        if (rawList == null) {
            return new IdListResult(List.of(), false, false);
        }
        if (!(rawList instanceof Collection<?> items)) {
            return IdListResult.INVALID;
        }
        final List<String> ids = new ArrayList<>();
        boolean truncated = false;
        int visited = 0;
        for (final Object item : items) {
            if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                truncated = true;
                break;
            }
            visited++;
            if (item == null) {
                continue;
            }
            final Object raw = invokeRequired(
                    (handles.core().hasIdValue() ? handles.core().idValue() : null),
                    "cubism.editor-model.id.value",
                    item);
            if (!(raw instanceof String text)) {
                return IdListResult.INVALID;
            }
            final BoundedString bounded = boundText(text);
            truncated |= bounded.truncated();
            if (!bounded.value().isEmpty()) {
                ids.add(bounded.value());
            }
        }
        return new IdListResult(List.copyOf(ids), truncated, false);
    }

    private static GuidListResult readGuidList(final HistoryDecoderRuntime handles, final Object rawList) {
        if (rawList == null) {
            return new GuidListResult(List.of(), false, false);
        }
        if (!(rawList instanceof Collection<?> items)) {
            return GuidListResult.INVALID;
        }
        final List<String> guids = new ArrayList<>();
        boolean truncated = false;
        int visited = 0;
        for (final Object item : items) {
            if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                truncated = true;
                break;
            }
            visited++;
            if (item == null) {
                continue;
            }
            final BoundedString bounded = readGuid(handles, item);
            if (bounded.invalid()) {
                return GuidListResult.INVALID;
            }
            truncated |= bounded.truncated();
            if (!bounded.value().isEmpty()) {
                guids.add(bounded.value());
            }
        }
        return new GuidListResult(List.copyOf(guids), truncated, false);
    }

    private static BoundedString readGuid(final HistoryDecoderRuntime handles, final Object guid) {
        if (guid == null) {
            return BoundedString.EMPTY;
        }
        final Object raw = invokeRequired(
                (handles.core().hasGuidValue() ? handles.core().guidValue() : null),
                "cubism.editor-model.guid.value",
                guid);
        if (!(raw instanceof String text)) {
            return BoundedString.INVALID;
        }
        return boundText(text);
    }

    private static BoundedString readVector2(final HistoryDecoderRuntime handles, final Object vector) {
        if (vector == null) {
            return new BoundedString("(0.0,0.0)", false, false);
        }
        final Object rawX = invokeRequired(
                (handles.core().hasVectorX() ? handles.core().vectorX() : null),
                "cubism.editor-model.vector.x",
                vector);
        final Object rawY = invokeRequired(
                (handles.core().hasVectorY() ? handles.core().vectorY() : null),
                "cubism.editor-model.vector.y",
                vector);
        if (!(rawX instanceof Number x)
                || !(rawY instanceof Number y)
                || !Float.isFinite(x.floatValue())
                || !Float.isFinite(y.floatValue())) {
            return BoundedString.INVALID;
        }
        return new BoundedString(
                "(" + Float.toString(x.floatValue()) + "," + Float.toString(y.floatValue()) + ")", false, false);
    }

    private static BoundedString readPoint(final HistoryDecoderRuntime handles, final Object point) {
        if (point == null) {
            return new BoundedString("(0,0)", false, false);
        }
        final Object rawX = invokeRequired(
                (handles.core().hasPointX() ? handles.core().pointX() : null), "cubism.editor-model.point.x", point);
        final Object rawY = invokeRequired(
                (handles.core().hasPointY() ? handles.core().pointY() : null), "cubism.editor-model.point.y", point);
        if (!(rawX instanceof Number x) || !(rawY instanceof Number y)) {
            return BoundedString.INVALID;
        }
        return new BoundedString("(" + x.intValue() + "," + y.intValue() + ")", false, false);
    }

    private static boolean isExactInstance(final VerifiedClassCheck check, final Object value) {
        return check != null && check.isExactInstance(value);
    }

    private static Object invokeRequired(
            final VerifiedMethodCallSite callSite, final String alias, final Object target) {
        if (callSite == null) {
            throw HistoryDecoderRuntime.missing(alias);
        }
        return callSite.invoke(target);
    }

    private static Object resolvePostState(
            final Object entry, final Object target, final Object redo, final NativeHistoryDecodeContext context) {
        if (redo != null) {
            return redo;
        }
        if (context.mayReadLiveTarget(entry)) {
            return target;
        }
        return null;
    }

    private static NativeHistoryDecodeResult targetWithoutPostState(final String label, final HistoryTarget target) {
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(),
                Optional.empty(),
                Optional.of(POST_STATE_UNAVAILABLE)));
    }

    private static NativeHistoryDecodeResult partialLimitResult(final String label, final HistoryTarget target) {
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(),
                Optional.empty(),
                Optional.of(NODE_OR_DEPTH_LIMIT)));
    }

    private static NativeHistoryDecodeResult finalizeResult(
            final String label, final HistoryTarget target, final HistoryChange change, final boolean truncated) {
        final HistoryAction.DetailLevel level =
                truncated ? HistoryAction.DetailLevel.PARTIAL : HistoryAction.DetailLevel.FULL;
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                level,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                truncated ? Optional.of(NODE_OR_DEPTH_LIMIT) : Optional.empty()));
    }

    private static HistoryChange setChange(final String property, final String before, final String after) {
        return new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                OBJECT_CONTEXT);
    }

    private static String bookmarkSummary(final BookmarkItem item) {
        final String text = item.title().isEmpty() ? boundJoined(item.paramIds()) : item.title();
        return boundText(text).value();
    }

    private static String titleSequence(final List<BookmarkItem> items) {
        final List<String> titles = new ArrayList<>(items.size());
        for (final BookmarkItem item : items) {
            titles.add(item.title());
        }
        return boundJoined(titles);
    }

    private static String boundJoined(final List<String> values) {
        final String joined = String.join(",", values);
        return boundText(joined).value();
    }

    private static BoundedString readBoundedString(final Object value) {
        if (value == null) {
            return BoundedString.EMPTY;
        }
        if (!(value instanceof String text)) {
            return BoundedString.INVALID;
        }
        return boundText(text);
    }

    private static BoundedString boundText(final String text) {
        final String trimmed = text.trim();
        if (trimmed.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
            return new BoundedString(trimmed, false, false);
        }
        return new BoundedString(trimmed.substring(0, NativeHistoryDecodeContext.MAX_STRING_LENGTH), true, false);
    }

    private static Optional<String> nonEmpty(final String value) {
        return value == null || value.isEmpty() ? Optional.empty() : Optional.of(value);
    }

    private record BookmarkItem(String ownerTrackGuid, String title, List<String> paramIds, String position) {}

    private record BookmarkItemResult(BookmarkItem item, boolean truncated, boolean invalid) {
        private static final BookmarkItemResult INVALID = new BookmarkItemResult(null, false, true);
    }

    private record BookmarkListResult(List<BookmarkItem> items, boolean truncated, boolean invalid) {
        private static final BookmarkListResult INVALID = new BookmarkListResult(List.of(), false, true);
    }

    private record IdListResult(List<String> values, boolean truncated, boolean invalid) {
        private static final IdListResult INVALID = new IdListResult(List.of(), false, true);
    }

    private record GuidListResult(List<String> values, boolean truncated, boolean invalid) {
        private static final GuidListResult INVALID = new GuidListResult(List.of(), false, true);
    }

    private record BoundedString(String value, boolean truncated, boolean invalid) {
        private static final BoundedString EMPTY = new BoundedString("", false, false);
        private static final BoundedString INVALID = new BoundedString("", false, true);
    }

    private record MatchResult(List<BookmarkItem> removed, List<BookmarkItem> added) {}
}
