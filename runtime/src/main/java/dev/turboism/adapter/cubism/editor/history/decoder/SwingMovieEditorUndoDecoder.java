package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.formatValue;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.fullDetail;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isLazyPrimitiveAfterPopulated;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalHostId;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.partialDetail;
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
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only Tier-2 decoder for Movie Editor sub-editor Swing undo edits
 * (effect membership, scene bounds, group track membership/reorder, effect settings, and text track edits).
 */
final class SwingMovieEditorUndoDecoder {

    private static final String EFFECT_CLASS =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.class";
    private static final String EFFECT_TRACK =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.track";
    private static final String EFFECT_EFFECT =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.effect";
    private static final String EFFECT_INDEX =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.index";
    private static final String EFFECT_ADDED =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.added";

    private static final String SCENE_CLASS =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.class";
    private static final String SCENE_TARGET =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.scene";
    private static final String SCENE_BEFORE_1 =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-first";
    private static final String SCENE_BEFORE_2 =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-second";
    private static final String SCENE_BEFORE_3 =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-third";
    private static final String SCENE_AFTER_1 =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-first";
    private static final String SCENE_AFTER_2 =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-second";
    private static final String SCENE_AFTER_3 =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-third";

    private static final String GROUP_MEMBER_CLASS =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-b.class";
    private static final String GROUP_MEMBER_TRACK =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-b.track";
    private static final String GROUP_MEMBER_INDEX =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-b.index";
    private static final String GROUP_MEMBER_ADDED =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-b.added";

    private static final String EFFECT_SETTINGS_CLASS =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.class";
    private static final String EFFECT_SETTINGS_TRACK =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.track";
    private static final String EFFECT_SETTINGS_BEFORE =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.before";
    private static final String EFFECT_SETTINGS_AFTER =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.after";

    private static final String GROUP_REORDER_CLASS =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.class";
    private static final String GROUP_REORDER_TRACK =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.track";
    private static final String GROUP_REORDER_BEFORE =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.before-index";
    private static final String GROUP_REORDER_AFTER =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.after-index";

    private static final String TEXT_TRACK_CLASS =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.class";
    private static final String TEXT_TRACK_TARGET =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.track";
    private static final String TEXT_TRACK_BEFORE =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.before";
    private static final String TEXT_TRACK_AFTER =
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.after";

    private static final Set<String> EFFECT_ALIASES =
            Set.of(EFFECT_CLASS, EFFECT_TRACK, EFFECT_EFFECT, EFFECT_INDEX, EFFECT_ADDED);
    private static final Set<String> SCENE_ALIASES = Set.of(
            SCENE_CLASS,
            SCENE_TARGET,
            SCENE_BEFORE_1,
            SCENE_BEFORE_2,
            SCENE_BEFORE_3,
            SCENE_AFTER_1,
            SCENE_AFTER_2,
            SCENE_AFTER_3);
    private static final Set<String> GROUP_MEMBER_ALIASES =
            Set.of(GROUP_MEMBER_CLASS, GROUP_MEMBER_TRACK, GROUP_MEMBER_INDEX, GROUP_MEMBER_ADDED);
    private static final Set<String> EFFECT_SETTINGS_ALIASES =
            Set.of(EFFECT_SETTINGS_CLASS, EFFECT_SETTINGS_TRACK, EFFECT_SETTINGS_BEFORE, EFFECT_SETTINGS_AFTER);
    private static final Set<String> GROUP_REORDER_ALIASES =
            Set.of(GROUP_REORDER_CLASS, GROUP_REORDER_TRACK, GROUP_REORDER_BEFORE, GROUP_REORDER_AFTER);
    private static final Set<String> TEXT_TRACK_ALIASES =
            Set.of(TEXT_TRACK_CLASS, TEXT_TRACK_TARGET, TEXT_TRACK_BEFORE, TEXT_TRACK_AFTER);

    static Set<String> declaredTargetTypes() {
        return Set.of("MOVIE_EFFECT", "MOVIE_SCENE", "MOVIE_TRACK");
    }

    static Set<String> declaredProperties() {
        return Set.of(
                "effectIndex",
                "sceneBounds",
                "trackIndex",
                "effectSettings",
                "trackOrder",
                "textLayer",
                "movieEditorState");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(
                "history.swing.movie-editor.effect-partial",
                "history.swing.movie-editor.scene-partial",
                "history.swing.movie-editor.group-member-partial",
                "history.swing.movie-editor.effect-settings-partial",
                "history.swing.movie-editor.reorder-partial",
                "history.swing.movie-editor.text-partial");
    }

    private static final Set<String> SCENE_LIVE_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_EDITOR_SCENE_MOVIE_INFO_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_EDITOR_MOVIE_INFO_DURATION_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_START_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_END_ALIAS);
    private static final Set<String> EFFECT_SETTINGS_LIVE_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.MOVIE_EDITOR_TRACK_VISUAL_HANDLER_ALIAS,
            EditorSwingHistorySliceLoader.MOVIE_EDITOR_VISUAL_HANDLER_SNAPSHOT_ALIAS);
    private static final Set<String> TEXT_TRACK_LIVE_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.MOVIE_EDITOR_TEXT_TRACK_TEXT_LAYER_ALIAS);

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.register(EFFECT_CLASS, EFFECT_ALIASES, this::decodeEffectMembership);
        registrar.registerContextual(
                SCENE_CLASS,
                SCENE_ALIASES,
                this::decodeSceneBounds,
                (resolver, edit, collector) ->
                        readField(resolver, SCENE_TARGET, edit).ifPresent(collector::recordIdentity));
        registrar.register(GROUP_MEMBER_CLASS, GROUP_MEMBER_ALIASES, this::decodeGroupMembership);
        registrar.registerContextual(
                EFFECT_SETTINGS_CLASS,
                EFFECT_SETTINGS_ALIASES,
                this::decodeEffectSettings,
                (resolver, edit, collector) ->
                        readField(resolver, EFFECT_SETTINGS_TRACK, edit).ifPresent(collector::recordIdentity));
        registrar.register(GROUP_REORDER_CLASS, GROUP_REORDER_ALIASES, this::decodeGroupReorder);
        registrar.registerContextual(
                TEXT_TRACK_CLASS,
                TEXT_TRACK_ALIASES,
                this::decodeTextTrack,
                (resolver, edit, collector) ->
                        readField(resolver, TEXT_TRACK_TARGET, edit).ifPresent(collector::recordIdentity));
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
        if (isExactInstance(resolver, EFFECT_CLASS, edit)) {
            return decodeEffectMembership(resolver, edit, label).map(Tier2Decode::of);
        }
        if (isExactInstance(resolver, SCENE_CLASS, edit)) {
            return decodeSceneBounds(resolver, edit, label, context);
        }
        if (isExactInstance(resolver, GROUP_MEMBER_CLASS, edit)) {
            return decodeGroupMembership(resolver, edit, label).map(Tier2Decode::of);
        }
        if (isExactInstance(resolver, EFFECT_SETTINGS_CLASS, edit)) {
            return decodeEffectSettings(resolver, edit, label, context);
        }
        if (isExactInstance(resolver, GROUP_REORDER_CLASS, edit)) {
            return decodeGroupReorder(resolver, edit, label).map(Tier2Decode::of);
        }
        if (isExactInstance(resolver, TEXT_TRACK_CLASS, edit)) {
            return decodeTextTrack(resolver, edit, label, context);
        }
        return Optional.empty();
    }

    private Optional<HistoryEntryDetail> decodeEffectMembership(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, EFFECT_ALIASES)) {
            return Optional.empty();
        }
        final Optional<Object> effectObj = readField(resolver, EFFECT_EFFECT, edit);
        final Optional<Object> trackObj = readField(resolver, EFFECT_TRACK, edit);
        final HistoryTarget primaryTarget = effectTarget(resolver, effectObj);
        final List<HistoryTarget> targets;
        if (trackObj.isPresent()) {
            final HistoryTarget parentTrack = trackTarget(resolver, "MOVIE_TRACK", trackObj);
            if (parentTrack.id().isPresent() || parentTrack.displayName().isPresent()) {
                targets = List.of(primaryTarget, parentTrack);
            } else {
                targets = List.of(primaryTarget);
            }
        } else {
            targets = List.of(primaryTarget);
        }
        final boolean hasEffectIdentity =
                primaryTarget.id().isPresent() || primaryTarget.displayName().isPresent();
        final Optional<Object> index = readField(resolver, EFFECT_INDEX, edit);
        final Optional<Object> added = readField(resolver, EFFECT_ADDED, edit);
        if (hasEffectIdentity
                && index.isPresent()
                && added.isPresent()
                && added.orElseThrow() instanceof Boolean isAdded) {
            final String value = String.valueOf(index.orElseThrow());
            final HistoryChange change = new HistoryChange(
                    isAdded ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE,
                    Optional.of(0),
                    Optional.of("effectIndex"),
                    isAdded ? Optional.empty() : Optional.of(value),
                    isAdded ? Optional.of(value) : Optional.empty(),
                    OBJECT_CONTEXT);
            return Optional.of(fullDetail(label, targets, List.of(change)));
        }
        return Optional.of(
                partialDetail(label, targets, "movieEditorState", "history.swing.movie-editor.effect-partial"));
    }

    private Optional<Tier2Decode> decodeSceneBounds(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (!authorized(resolver, SCENE_ALIASES)) {
            return Optional.empty();
        }
        final HistoryTarget target = new HistoryTarget("MOVIE_SCENE", Optional.empty(), Optional.empty());
        final Optional<Object> b1 = readField(resolver, SCENE_BEFORE_1, edit);
        final Optional<Object> b2 = readField(resolver, SCENE_BEFORE_2, edit);
        final Optional<Object> b3 = readField(resolver, SCENE_BEFORE_3, edit);
        final Optional<String> before = (b1.isPresent() && b2.isPresent() && b3.isPresent())
                ? Optional.of(b1.orElseThrow() + "," + b2.orElseThrow() + "," + b3.orElseThrow())
                : Optional.empty();

        Optional<String> after = Optional.empty();
        if (isLazyPrimitiveAfterPopulated(edit)) {
            final Optional<Object> a1 = readField(resolver, SCENE_AFTER_1, edit);
            final Optional<Object> a2 = readField(resolver, SCENE_AFTER_2, edit);
            final Optional<Object> a3 = readField(resolver, SCENE_AFTER_3, edit);
            if (a1.isPresent() && a2.isPresent() && a3.isPresent()) {
                after = Optional.of(a1.orElseThrow() + "," + a2.orElseThrow() + "," + a3.orElseThrow());
            }
        } else if (context.allowLiveTargetPostState() && authorized(resolver, SCENE_LIVE_ALIASES)) {
            final Optional<Object> movieInfo = readField(resolver, SCENE_TARGET, edit)
                    .flatMap(scene ->
                            invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_EDITOR_SCENE_MOVIE_INFO_ALIAS, scene));
            if (movieInfo.isPresent()) {
                final Object info = movieInfo.orElseThrow();
                final Optional<Object> a1 =
                        invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_EDITOR_MOVIE_INFO_DURATION_ALIAS, info);
                final Optional<Object> a2 = invoke(
                        resolver, EditorSwingHistorySliceLoader.MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_START_ALIAS, info);
                final Optional<Object> a3 = invoke(
                        resolver,
                        EditorSwingHistorySliceLoader.MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_END_ALIAS,
                        info,
                        Boolean.FALSE);
                if (a1.isPresent() && a2.isPresent() && a3.isPresent()) {
                    after = Optional.of(a1.orElseThrow() + "," + a2.orElseThrow() + "," + a3.orElseThrow());
                }
            }
        }
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(Tier2Decode.of(fullDetail(
                    label,
                    target,
                    List.of(HistoryChange.set(0, "sceneBounds", before.orElseThrow(), after.orElseThrow())))));
        }
        return Optional.of(partialPropertyDecode(
                label, target, "sceneBounds", before, after, "history.swing.movie-editor.scene-partial"));
    }

    private Optional<HistoryEntryDetail> decodeGroupMembership(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, GROUP_MEMBER_ALIASES)) {
            return Optional.empty();
        }
        final HistoryTarget target =
                trackTarget(resolver, "MOVIE_TRACK", readField(resolver, GROUP_MEMBER_TRACK, edit));
        final Optional<Object> index = readField(resolver, GROUP_MEMBER_INDEX, edit);
        final Optional<Object> added = readField(resolver, GROUP_MEMBER_ADDED, edit);
        if (index.isPresent() && added.isPresent() && added.orElseThrow() instanceof Boolean isAdded) {
            final String value = String.valueOf(index.orElseThrow());
            final HistoryChange change = new HistoryChange(
                    isAdded ? HistoryChange.Operation.ADD : HistoryChange.Operation.REMOVE,
                    Optional.of(0),
                    Optional.of("trackIndex"),
                    isAdded ? Optional.empty() : Optional.of(value),
                    isAdded ? Optional.of(value) : Optional.empty(),
                    OBJECT_CONTEXT);
            return Optional.of(fullDetail(label, target, List.of(change)));
        }
        return Optional.of(
                partialDetail(label, target, "movieEditorState", "history.swing.movie-editor.group-member-partial"));
    }

    private Optional<Tier2Decode> decodeEffectSettings(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (!authorized(resolver, EFFECT_SETTINGS_ALIASES)) {
            return Optional.empty();
        }
        final Optional<Object> trackObj = readField(resolver, EFFECT_SETTINGS_TRACK, edit);
        final HistoryTarget target = trackTarget(resolver, "MOVIE_EFFECT", trackObj);
        final Optional<String> before =
                readField(resolver, EFFECT_SETTINGS_BEFORE, edit).flatMap(v -> formatValue(resolver, v));
        Optional<Object> afterObj = readField(resolver, EFFECT_SETTINGS_AFTER, edit);
        if (afterObj.isEmpty()
                && context.allowLiveTargetPostState()
                && authorized(resolver, EFFECT_SETTINGS_LIVE_ALIASES)) {
            afterObj = trackObj.flatMap(t ->
                            invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_EDITOR_TRACK_VISUAL_HANDLER_ALIAS, t))
                    .flatMap(h -> invoke(
                            resolver, EditorSwingHistorySliceLoader.MOVIE_EDITOR_VISUAL_HANDLER_SNAPSHOT_ALIAS, h));
        }
        final Optional<String> after = afterObj.flatMap(v -> formatValue(resolver, v));
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(Tier2Decode.of(fullDetail(
                    label,
                    target,
                    List.of(HistoryChange.set(0, "effectSettings", before.orElseThrow(), after.orElseThrow())))));
        }
        return Optional.of(partialPropertyDecode(
                label, target, "effectSettings", before, after, "history.swing.movie-editor.effect-settings-partial"));
    }

    private Optional<HistoryEntryDetail> decodeGroupReorder(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, GROUP_REORDER_ALIASES)) {
            return Optional.empty();
        }
        final HistoryTarget target =
                trackTarget(resolver, "MOVIE_TRACK", readField(resolver, GROUP_REORDER_TRACK, edit));
        final Optional<Object> before = readField(resolver, GROUP_REORDER_BEFORE, edit);
        final Optional<Object> after = readField(resolver, GROUP_REORDER_AFTER, edit);
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(fullDetail(
                    label,
                    target,
                    List.of(HistoryChange.set(
                            0,
                            "trackOrder",
                            String.valueOf(before.orElseThrow()),
                            String.valueOf(after.orElseThrow())))));
        }
        return Optional.of(
                partialDetail(label, target, "movieEditorState", "history.swing.movie-editor.reorder-partial"));
    }

    private Optional<Tier2Decode> decodeTextTrack(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (!authorized(resolver, TEXT_TRACK_ALIASES)) {
            return Optional.empty();
        }
        final Optional<Object> trackObj = readField(resolver, TEXT_TRACK_TARGET, edit);
        final HistoryTarget target = trackTarget(resolver, "MOVIE_TRACK", trackObj);
        final Optional<String> before =
                readField(resolver, TEXT_TRACK_BEFORE, edit).flatMap(v -> formatValue(resolver, v));
        Optional<Object> afterObj = readField(resolver, TEXT_TRACK_AFTER, edit);
        if (afterObj.isEmpty() && context.allowLiveTargetPostState() && authorized(resolver, TEXT_TRACK_LIVE_ALIASES)) {
            afterObj = trackObj.flatMap(
                    t -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_EDITOR_TEXT_TRACK_TEXT_LAYER_ALIAS, t));
        }
        final Optional<String> after = afterObj.flatMap(v -> formatValue(resolver, v));
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(Tier2Decode.of(fullDetail(
                    label,
                    target,
                    List.of(HistoryChange.set(0, "textLayer", before.orElseThrow(), after.orElseThrow())))));
        }
        return Optional.of(partialPropertyDecode(
                label, target, "textLayer", before, after, "history.swing.movie-editor.text-partial"));
    }

    private static Tier2Decode partialPropertyDecode(
            final String label,
            final HistoryTarget target,
            final String property,
            final Optional<String> before,
            final Optional<String> after,
            final String degradationCode) {
        final boolean lazyPending = before.isPresent() ^ after.isPresent();
        return new Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of(property),
                                before,
                                after,
                                OBJECT_CONTEXT)),
                        Optional.empty(),
                        Optional.of(degradationCode)),
                lazyPending);
    }

    private static HistoryTarget effectTarget(final VerifiedMemberResolver resolver, final Optional<Object> effect) {
        final Optional<String> id = effect.flatMap(
                        e -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_EFFECT_ID_ALIAS, e))
                .flatMap(v -> optionalHostId(resolver, v, MAX_ID_LENGTH));
        final Optional<String> name = effect.flatMap(
                        e -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_EFFECT_NAME_ALIAS, e))
                .flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        return new HistoryTarget("MOVIE_EFFECT", id, name);
    }

    private static HistoryTarget trackTarget(
            final VerifiedMemberResolver resolver, final String type, final Optional<Object> track) {
        final Optional<String> id = track.flatMap(
                        t -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_ID_ALIAS, t))
                .flatMap(v -> optionalHostId(resolver, v, MAX_ID_LENGTH));
        final Optional<String> name = track.flatMap(
                        t -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_TRACK_NAME_ALIAS, t))
                .flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        return new HistoryTarget(type, id, name);
    }
}
