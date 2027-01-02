package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_VALUE_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isLazyPrimitiveAfterPopulated;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalHostId;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.Tier2Decode;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only Tier-2 decoder for Movie Timeline Track Swing undo edits (track start, duration,
 * bounds, membership, rename, marker, and effect attribute edits).
 */
final class SwingMovieTrackUndoDecoder {

    private static final Set<String> START_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_START_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_START_EDIT_TRACK_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_START_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_START_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);

    private static final Set<String> DURATION_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_TRACK_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);

    private static final Set<String> BOUNDS_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_TRACK_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_START_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_START_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_DURATION_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_DURATION_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_OFFSET_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_OFFSET_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);

    private static final Set<String> MEMBERSHIP_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_TRACK_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_ADDED_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_INDEX_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);

    private static final Set<String> RENAME_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_TRACK_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);

    private static final Set<String> MARKER_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_TRACK_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS);

    private static final Set<String> ATTR_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_TARGET_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_ATTR_ID_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_ATTR_NAME_ALIAS);

    static Set<String> declaredTargetTypes() {
        return Set.of("MOVIE_TRACK", "MOVIE_ATTR");
    }

    static Set<String> declaredProperties() {
        return Set.of(
                "trackStart",
                "trackDuration",
                "trackBounds",
                "trackIndex",
                "trackName",
                "visible",
                "editable",
                "movieAttr");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(
                "history.swing.movie.start-partial",
                "history.swing.movie.duration-partial",
                "history.swing.movie.bounds-partial",
                "history.swing.movie.membership-partial",
                "history.swing.movie.rename-partial",
                "history.swing.movie.marker-partial",
                "history.swing.movie.attr-partial");
    }

    private static final Set<String> TRACK_START_LIVE_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.MOVIE_TRACK_START_METHOD_ALIAS);
    private static final Set<String> TRACK_DURATION_LIVE_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.MOVIE_TRACK_DURATION_METHOD_ALIAS);
    private static final Set<String> TRACK_BOUNDS_LIVE_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_TRACK_START_METHOD_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_INTERNAL_OFFSET_METHOD_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_DURATION_METHOD_ALIAS);
    private static final Set<String> TRACK_STATE_LIVE_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_TRACK_VISIBLE_METHOD_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_EDITABLE_METHOD_ALIAS);
    private static final Set<String> TRACK_STATE_SNAPSHOT_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_TRACK_STATE_SNAPSHOT_VISIBLE_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_TRACK_STATE_SNAPSHOT_EDITABLE_ALIAS);

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.MOVIE_START_EDIT_CLASS_ALIAS,
                START_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodeLazyTrackPrimitiveChange(
                        resolver,
                        edit,
                        label,
                        context,
                        EditorSwingHistorySliceLoader.MOVIE_START_EDIT_TRACK_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_START_EDIT_BEFORE_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_START_EDIT_AFTER_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_TRACK_START_METHOD_ALIAS,
                        TRACK_START_LIVE_ALIASES,
                        "trackStart",
                        HistoryChange.Operation.MOVE,
                        "history.swing.movie.start-partial")),
                (resolver, edit, collector) -> readField(
                                resolver, EditorSwingHistorySliceLoader.MOVIE_START_EDIT_TRACK_ALIAS, edit)
                        .ifPresent(collector::recordIdentity));
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_CLASS_ALIAS,
                DURATION_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodeLazyTrackPrimitiveChange(
                        resolver,
                        edit,
                        label,
                        context,
                        EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_TRACK_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_BEFORE_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_AFTER_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_TRACK_DURATION_METHOD_ALIAS,
                        TRACK_DURATION_LIVE_ALIASES,
                        "trackDuration",
                        HistoryChange.Operation.SET,
                        "history.swing.movie.duration-partial")),
                (resolver, edit, collector) -> readField(
                                resolver, EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_TRACK_ALIAS, edit)
                        .ifPresent(collector::recordIdentity));
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_CLASS_ALIAS,
                BOUNDS_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodeBounds(resolver, edit, label, context)),
                (resolver, edit, collector) -> readField(
                                resolver, EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_TRACK_ALIAS, edit)
                        .ifPresent(collector::recordIdentity));
        registrar.register(
                EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_CLASS_ALIAS,
                MEMBERSHIP_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeMembership(resolver, edit, label)));
        registrar.register(
                EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_CLASS_ALIAS,
                RENAME_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeTrackScalarChange(
                        resolver,
                        edit,
                        label,
                        EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_TRACK_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_BEFORE_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_AFTER_ALIAS,
                        "trackName",
                        HistoryChange.Operation.SET,
                        "history.swing.movie.rename-partial")));
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_CLASS_ALIAS,
                MARKER_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodeTrackState(resolver, edit, label, context)),
                (resolver, edit, collector) -> readField(
                                resolver, EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_TRACK_ALIAS, edit)
                        .ifPresent(collector::recordIdentity));
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_CLASS_ALIAS,
                ATTR_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodeAttr(resolver, edit, label, context)),
                (resolver, edit, collector) -> readField(
                                resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_TARGET_ALIAS, edit)
                        .ifPresent(collector::recordIdentity));
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        return decode(resolver, edit, label, SwingUndoDecodeContext.SNAPSHOT_PROJECTION)
                .map(Tier2Decode::detail);
    }

    Optional<Tier2Decode> decode(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (authorized(resolver, START_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_START_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeLazyTrackPrimitiveChange(
                    resolver,
                    edit,
                    label,
                    context,
                    EditorSwingHistorySliceLoader.MOVIE_START_EDIT_TRACK_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_START_EDIT_BEFORE_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_START_EDIT_AFTER_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_TRACK_START_METHOD_ALIAS,
                    TRACK_START_LIVE_ALIASES,
                    "trackStart",
                    HistoryChange.Operation.MOVE,
                    "history.swing.movie.start-partial"));
        }
        if (authorized(resolver, DURATION_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeLazyTrackPrimitiveChange(
                    resolver,
                    edit,
                    label,
                    context,
                    EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_TRACK_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_BEFORE_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_AFTER_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_TRACK_DURATION_METHOD_ALIAS,
                    TRACK_DURATION_LIVE_ALIASES,
                    "trackDuration",
                    HistoryChange.Operation.SET,
                    "history.swing.movie.duration-partial"));
        }
        if (authorized(resolver, BOUNDS_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeBounds(resolver, edit, label, context));
        }
        if (authorized(resolver, MEMBERSHIP_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(Tier2Decode.of(decodeMembership(resolver, edit, label)));
        }
        if (authorized(resolver, RENAME_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(Tier2Decode.of(decodeTrackScalarChange(
                    resolver,
                    edit,
                    label,
                    EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_TRACK_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_BEFORE_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_AFTER_ALIAS,
                    "trackName",
                    HistoryChange.Operation.SET,
                    "history.swing.movie.rename-partial")));
        }
        if (authorized(resolver, MARKER_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeTrackState(resolver, edit, label, context));
        }
        if (authorized(resolver, ATTR_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeAttr(resolver, edit, label, context));
        }
        return Optional.empty();
    }

    private Tier2Decode decodeLazyTrackPrimitiveChange(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context,
            final String trackAlias,
            final String beforeAlias,
            final String afterAlias,
            final String liveGetterAlias,
            final Set<String> liveAliases,
            final String property,
            final HistoryChange.Operation operation,
            final String partialReason) {
        final Optional<Object> trackObj = readField(resolver, trackAlias, edit);
        final HistoryTarget target = trackTarget(resolver, trackObj);
        final Optional<String> before =
                readField(resolver, beforeAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        Optional<String> after = Optional.empty();
        if (isLazyPrimitiveAfterPopulated(edit)) {
            after = readField(resolver, afterAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        } else if (context.allowLiveTargetPostState() && authorized(resolver, liveAliases)) {
            after = trackObj.flatMap(t -> invoke(resolver, liveGetterAlias, t))
                    .flatMap(SwingUndoDecoderSupport::formatScalar);
        }
        final boolean full = before.isPresent() && after.isPresent();
        final HistoryChange change =
                new HistoryChange(operation, Optional.of(0), Optional.of(property), before, after, OBJECT_CONTEXT);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                summary(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of(partialReason));
        return new Tier2Decode(detail, after.isEmpty());
    }

    private Tier2Decode decodeTrackState(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Optional<Object> trackObj =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_TRACK_ALIAS, edit);
        final HistoryTarget target = trackTarget(resolver, trackObj);
        final TrackStateSnapshot before = readTrackState(
                resolver, readField(resolver, EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_BEFORE_ALIAS, edit));
        final Optional<Object> afterField =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_AFTER_ALIAS, edit);
        TrackStateSnapshot after = readTrackState(resolver, afterField);
        if (afterField.isEmpty()
                && context.allowLiveTargetPostState()
                && authorized(resolver, TRACK_STATE_LIVE_ALIASES)) {
            after = readLiveTrackState(resolver, trackObj);
        }
        final boolean full = before.isComplete() && after.isComplete();
        final List<HistoryChange> changes = trackStateChanges(before, after);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                summary(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                changes,
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.swing.movie.marker-partial"));
        return new Tier2Decode(detail, !after.isComplete());
    }

    private static List<HistoryChange> trackStateChanges(
            final TrackStateSnapshot before, final TrackStateSnapshot after) {
        if (before.isComplete() && after.isComplete()) {
            final boolean visibleChanged = !before.visible().equals(after.visible());
            final boolean editableChanged = !before.editable().equals(after.editable());
            if (visibleChanged && !editableChanged) {
                return List.of(trackStateChange("visible", before.visible(), after.visible()));
            }
            if (!visibleChanged && editableChanged) {
                return List.of(trackStateChange("editable", before.editable(), after.editable()));
            }
        }
        return List.of(
                trackStateChange("visible", before.visible(), after.visible()),
                trackStateChange("editable", before.editable(), after.editable()));
    }

    private static HistoryChange trackStateChange(
            final String property, final Optional<String> before, final Optional<String> after) {
        return new HistoryChange(
                HistoryChange.Operation.SET, Optional.of(0), Optional.of(property), before, after, OBJECT_CONTEXT);
    }

    private static TrackStateSnapshot readTrackState(
            final VerifiedMemberResolver resolver, final Optional<Object> stateObj) {
        if (stateObj.isEmpty() || !authorized(resolver, TRACK_STATE_SNAPSHOT_ALIASES)) {
            return TrackStateSnapshot.EMPTY;
        }
        final Object raw = stateObj.orElseThrow();
        if (SwingUndoDecoderSupport.formatScalar(raw).isPresent()) {
            return TrackStateSnapshot.EMPTY;
        }
        final Optional<String> visible = readField(
                        resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_STATE_SNAPSHOT_VISIBLE_ALIAS, raw)
                .flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> editable = readField(
                        resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_STATE_SNAPSHOT_EDITABLE_ALIAS, raw)
                .flatMap(SwingUndoDecoderSupport::formatScalar);
        if (visible.isPresent() && editable.isPresent()) {
            return new TrackStateSnapshot(visible, editable);
        }
        return TrackStateSnapshot.EMPTY;
    }

    private static TrackStateSnapshot readLiveTrackState(
            final VerifiedMemberResolver resolver, final Optional<Object> trackObj) {
        if (trackObj.isEmpty()) {
            return TrackStateSnapshot.EMPTY;
        }
        final Object track = trackObj.orElseThrow();
        final Optional<String> visible = invoke(
                        resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_VISIBLE_METHOD_ALIAS, track)
                .flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> editable = invoke(
                        resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_EDITABLE_METHOD_ALIAS, track)
                .flatMap(SwingUndoDecoderSupport::formatScalar);
        if (visible.isPresent() && editable.isPresent()) {
            return new TrackStateSnapshot(visible, editable);
        }
        return TrackStateSnapshot.EMPTY;
    }

    private record TrackStateSnapshot(Optional<String> visible, Optional<String> editable) {
        private static final TrackStateSnapshot EMPTY = new TrackStateSnapshot(Optional.empty(), Optional.empty());

        private boolean isComplete() {
            return visible.isPresent() && editable.isPresent();
        }
    }

    private HistoryEntryDetail decodeTrackScalarChange(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final String trackAlias,
            final String beforeAlias,
            final String afterAlias,
            final String property,
            final HistoryChange.Operation operation,
            final String partialReason) {
        final HistoryTarget target = trackTarget(resolver, readField(resolver, trackAlias, edit));
        final Optional<String> before =
                readField(resolver, beforeAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> after =
                readField(resolver, afterAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final boolean full = before.isPresent() && after.isPresent();
        final HistoryChange change =
                new HistoryChange(operation, Optional.of(0), Optional.of(property), before, after, OBJECT_CONTEXT);
        return new HistoryEntryDetail(
                summary(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of(partialReason));
    }

    private Tier2Decode decodeBounds(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Optional<Object> trackObj =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_TRACK_ALIAS, edit);
        final HistoryTarget target = trackTarget(resolver, trackObj);
        final Optional<String> before = formatBounds(
                resolver,
                edit,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_START_ALIAS,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_OFFSET_ALIAS,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_DURATION_ALIAS);
        Optional<String> after = Optional.empty();
        if (isLazyPrimitiveAfterPopulated(edit)) {
            after = formatBounds(
                    resolver,
                    edit,
                    EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_START_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_OFFSET_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_DURATION_ALIAS);
        } else if (context.allowLiveTargetPostState() && authorized(resolver, TRACK_BOUNDS_LIVE_ALIASES)) {
            after = formatLiveBounds(resolver, trackObj);
        }
        final boolean full = before.isPresent() && after.isPresent();
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET, Optional.of(0), Optional.of("trackBounds"), before, after, OBJECT_CONTEXT);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                summary(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.swing.movie.bounds-partial"));
        return new Tier2Decode(detail, after.isEmpty());
    }

    private static Optional<String> formatLiveBounds(
            final VerifiedMemberResolver resolver, final Optional<Object> trackObj) {
        if (trackObj.isEmpty()) {
            return Optional.empty();
        }
        final Object track = trackObj.orElseThrow();
        final Optional<String> start = invoke(
                        resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_START_METHOD_ALIAS, track)
                .flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> offset = invoke(
                        resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_INTERNAL_OFFSET_METHOD_ALIAS, track)
                .flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> duration = invoke(
                        resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_DURATION_METHOD_ALIAS, track)
                .flatMap(SwingUndoDecoderSupport::formatScalar);
        if (start.isEmpty() || offset.isEmpty() || duration.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "MOVIE_TRACK_BOUNDS", start.orElseThrow(), offset.orElseThrow(), duration.orElseThrow()));
    }

    private HistoryEntryDetail decodeMembership(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        final HistoryTarget target = trackTarget(
                resolver, readField(resolver, EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_TRACK_ALIAS, edit));
        final Optional<Object> addedObj =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_ADDED_ALIAS, edit);
        final Optional<String> index = readField(
                        resolver, EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_INDEX_ALIAS, edit)
                .flatMap(SwingUndoDecoderSupport::formatScalar);
        final boolean added = addedObj.filter(Boolean.class::isInstance)
                .map(Boolean.class::cast)
                .orElse(Boolean.TRUE);
        final HistoryChange.Operation operation = added ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE;
        final Optional<String> before = added ? Optional.empty() : index;
        final Optional<String> after = added ? index : Optional.empty();
        final HistoryChange change =
                new HistoryChange(operation, Optional.of(0), Optional.of("trackIndex"), before, after, OBJECT_CONTEXT);
        final boolean full = addedObj.isPresent();
        return new HistoryEntryDetail(
                summary(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.swing.movie.membership-partial"));
    }

    private Tier2Decode decodeAttr(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Optional<Object> targetObj =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_TARGET_ALIAS, edit);
        final Optional<Object> beforeObj =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_BEFORE_ALIAS, edit);
        Optional<Object> afterObj =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_AFTER_ALIAS, edit);
        if (afterObj.isEmpty() && context.allowLiveTargetPostState()) {
            afterObj = targetObj;
        }
        final Optional<Object> effectiveAfter = afterObj;
        final HistoryTarget target =
                attrTarget(resolver, targetObj.or(() -> effectiveAfter).or(() -> beforeObj));
        final FormattedAttrValue before = formatAttrValue(resolver, beforeObj);
        final FormattedAttrValue after = formatAttrValue(resolver, effectiveAfter);
        final boolean full = before.summarized() && after.summarized();
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("movieAttr"),
                before.value(),
                after.value(),
                OBJECT_CONTEXT);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                summary(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.swing.movie.attr-partial"));
        return new Tier2Decode(detail, effectiveAfter.isEmpty());
    }

    private static Optional<String> formatBounds(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String startAlias,
            final String offsetAlias,
            final String durationAlias) {
        final Optional<String> start =
                readField(resolver, startAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> offset =
                readField(resolver, offsetAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> duration =
                readField(resolver, durationAlias, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        if (start.isEmpty() || offset.isEmpty() || duration.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "MOVIE_TRACK_BOUNDS", start.orElseThrow(), offset.orElseThrow(), duration.orElseThrow()));
    }

    private static HistoryTarget trackTarget(final VerifiedMemberResolver resolver, final Optional<Object> trackObj) {
        final Optional<String> id = trackObj.flatMap(
                        t -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS, t))
                .flatMap(v -> optionalHostId(resolver, v, MAX_ID_LENGTH));
        final Optional<String> name = trackObj.flatMap(
                        t -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS, t))
                .flatMap(v -> optionalText(v, MAX_VALUE_LENGTH));
        return new HistoryTarget("MOVIE_TRACK", id, name);
    }

    private static FormattedAttrValue formatAttrValue(
            final VerifiedMemberResolver resolver, final Optional<Object> attrObj) {
        if (attrObj.isEmpty()) {
            return FormattedAttrValue.EMPTY;
        }
        final Object attr = attrObj.orElseThrow();
        final Optional<String> summaryValue = SwingUndoDecoderSupport.formatValue(resolver, attr);
        if (summaryValue.isPresent()) {
            return new FormattedAttrValue(summaryValue, true);
        }
        final Optional<String> name = invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_NAME_ALIAS, attr)
                .flatMap(v -> optionalText(v, MAX_VALUE_LENGTH));
        if (name.isPresent()) {
            return new FormattedAttrValue(name, false);
        }
        final Optional<String> id = invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_ID_ALIAS, attr)
                .flatMap(v -> optionalHostId(resolver, v, MAX_VALUE_LENGTH));
        if (id.isPresent()) {
            return new FormattedAttrValue(id, false);
        }
        return FormattedAttrValue.EMPTY;
    }

    private record FormattedAttrValue(Optional<String> value, boolean summarized) {
        private static final FormattedAttrValue EMPTY = new FormattedAttrValue(Optional.empty(), false);
    }

    private static HistoryTarget attrTarget(final VerifiedMemberResolver resolver, final Optional<Object> attrObj) {
        final Optional<String> id = attrObj.flatMap(
                        a -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_ID_ALIAS, a))
                .flatMap(v -> optionalHostId(resolver, v, MAX_ID_LENGTH));
        final Optional<String> name = attrObj.flatMap(
                        a -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_NAME_ALIAS, a))
                .flatMap(v -> optionalText(v, MAX_VALUE_LENGTH));
        return new HistoryTarget("MOVIE_ATTR", id, name);
    }
}
