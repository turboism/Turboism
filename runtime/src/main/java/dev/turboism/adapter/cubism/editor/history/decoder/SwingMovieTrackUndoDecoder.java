package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_VALUE_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalHostId;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
                "trackStart", "trackDuration", "trackBounds", "trackIndex", "trackName", "trackMarker", "movieAttr");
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

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.register(
                EditorSwingHistorySliceLoader.MOVIE_START_EDIT_CLASS_ALIAS,
                START_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeTrackScalarChange(
                        resolver,
                        edit,
                        label,
                        EditorSwingHistorySliceLoader.MOVIE_START_EDIT_TRACK_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_START_EDIT_BEFORE_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_START_EDIT_AFTER_ALIAS,
                        "trackStart",
                        HistoryChange.Operation.MOVE,
                        "history.swing.movie.start-partial")));
        registrar.register(
                EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_CLASS_ALIAS,
                DURATION_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeTrackScalarChange(
                        resolver,
                        edit,
                        label,
                        EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_TRACK_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_BEFORE_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_AFTER_ALIAS,
                        "trackDuration",
                        HistoryChange.Operation.SET,
                        "history.swing.movie.duration-partial")));
        registrar.register(
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_CLASS_ALIAS,
                BOUNDS_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeBounds(resolver, edit, label)));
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
        registrar.register(
                EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_CLASS_ALIAS,
                MARKER_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeTrackScalarChange(
                        resolver,
                        edit,
                        label,
                        EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_TRACK_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_BEFORE_ALIAS,
                        EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_AFTER_ALIAS,
                        "trackMarker",
                        HistoryChange.Operation.SET,
                        "history.swing.movie.marker-partial")));
        registrar.register(
                EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_CLASS_ALIAS,
                ATTR_ALIASES,
                (resolver, edit, label) -> Optional.of(decodeAttr(resolver, edit, label)));
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (authorized(resolver, START_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_START_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeTrackScalarChange(
                    resolver,
                    edit,
                    label,
                    EditorSwingHistorySliceLoader.MOVIE_START_EDIT_TRACK_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_START_EDIT_BEFORE_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_START_EDIT_AFTER_ALIAS,
                    "trackStart",
                    HistoryChange.Operation.MOVE,
                    "history.swing.movie.start-partial"));
        }
        if (authorized(resolver, DURATION_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeTrackScalarChange(
                    resolver,
                    edit,
                    label,
                    EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_TRACK_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_BEFORE_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_AFTER_ALIAS,
                    "trackDuration",
                    HistoryChange.Operation.SET,
                    "history.swing.movie.duration-partial"));
        }
        if (authorized(resolver, BOUNDS_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeBounds(resolver, edit, label));
        }
        if (authorized(resolver, MEMBERSHIP_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_MEMBERSHIP_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeMembership(resolver, edit, label));
        }
        if (authorized(resolver, RENAME_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeTrackScalarChange(
                    resolver,
                    edit,
                    label,
                    EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_TRACK_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_BEFORE_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_RENAME_EDIT_AFTER_ALIAS,
                    "trackName",
                    HistoryChange.Operation.SET,
                    "history.swing.movie.rename-partial"));
        }
        if (authorized(resolver, MARKER_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeTrackScalarChange(
                    resolver,
                    edit,
                    label,
                    EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_TRACK_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_BEFORE_ALIAS,
                    EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_AFTER_ALIAS,
                    "trackMarker",
                    HistoryChange.Operation.SET,
                    "history.swing.movie.marker-partial"));
        }
        if (authorized(resolver, ATTR_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeAttr(resolver, edit, label));
        }
        return Optional.empty();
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

    private HistoryEntryDetail decodeBounds(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        final HistoryTarget target = trackTarget(
                resolver, readField(resolver, EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_TRACK_ALIAS, edit));
        final Optional<String> before = formatBounds(
                resolver,
                edit,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_START_ALIAS,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_OFFSET_ALIAS,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_DURATION_ALIAS);
        final Optional<String> after = formatBounds(
                resolver,
                edit,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_START_ALIAS,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_OFFSET_ALIAS,
                EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_DURATION_ALIAS);
        final boolean full = before.isPresent() && after.isPresent();
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET, Optional.of(0), Optional.of("trackBounds"), before, after, OBJECT_CONTEXT);
        return new HistoryEntryDetail(
                summary(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.swing.movie.bounds-partial"));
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

    private HistoryEntryDetail decodeAttr(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        final Optional<Object> targetObj =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_TARGET_ALIAS, edit);
        final Optional<Object> beforeObj =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_BEFORE_ALIAS, edit);
        final Optional<Object> afterObj =
                readField(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_AFTER_ALIAS, edit);
        final HistoryTarget target =
                attrTarget(resolver, targetObj.or(() -> afterObj).or(() -> beforeObj));
        final Optional<String> before = formatAttrValue(resolver, beforeObj);
        final Optional<String> after = formatAttrValue(resolver, afterObj);
        final boolean full = before.isPresent() && after.isPresent();
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET, Optional.of(0), Optional.of("movieAttr"), before, after, OBJECT_CONTEXT);
        return new HistoryEntryDetail(
                summary(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(change),
                Optional.empty(),
                full ? Optional.empty() : Optional.of("history.swing.movie.attr-partial"));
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

    private static Optional<String> formatAttrValue(
            final VerifiedMemberResolver resolver, final Optional<Object> attrObj) {
        if (attrObj.isEmpty()) {
            return Optional.empty();
        }
        final Object attr = attrObj.orElseThrow();
        final Optional<String> name = invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_NAME_ALIAS, attr)
                .flatMap(v -> optionalText(v, MAX_VALUE_LENGTH));
        if (name.isPresent()) {
            return name;
        }
        final Optional<String> id = invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_ID_ALIAS, attr)
                .flatMap(v -> optionalHostId(resolver, v, MAX_VALUE_LENGTH));
        if (id.isPresent()) {
            return id;
        }
        return SwingUndoDecoderSupport.formatScalar(attr);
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
