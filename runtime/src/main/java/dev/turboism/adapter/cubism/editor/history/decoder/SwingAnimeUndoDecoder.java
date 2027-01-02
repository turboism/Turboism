package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_PROPERTY_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalHostId;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readFieldNullable;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only Tier-2 decoder for Anime sub-editor Swing undo edits (attribute property and scene fade-in/fade-out edits).
 */
final class SwingAnimeUndoDecoder {

    private static final String ATTR_CLASS = "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.class";
    private static final String ATTR_TARGET = "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.attr";
    private static final String ATTR_PROPERTY =
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.property";
    private static final String ATTR_BEFORE =
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.before";
    private static final String ATTR_AFTER = "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.after";

    private static final String SCENE_CLASS = "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.class";
    private static final String SCENE_TARGET =
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.scene";
    private static final String SCENE_BEFORE_FADE_IN_MSEC =
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-in-msec";
    private static final String SCENE_BEFORE_FADE_OUT_MSEC =
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-out-msec";
    private static final String SCENE_AFTER_FADE_IN_MSEC =
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-in-msec";
    private static final String SCENE_AFTER_FADE_OUT_MSEC =
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-out-msec";

    private static final Map<String, String> HOST_OPTION_KEY_TO_PROPERTY = Map.of(
            "OPTION_KEY_FADE_IN_MSEC", "attrFadeInMsec",
            "OPTION_KEY_FADE_OUT_MSEC", "attrFadeOutMsec");

    private static final Set<String> ATTR_ALIASES =
            Set.of(ATTR_CLASS, ATTR_TARGET, ATTR_PROPERTY, ATTR_BEFORE, ATTR_AFTER);
    private static final Set<String> SCENE_ALIASES = Set.of(
            SCENE_CLASS,
            SCENE_TARGET,
            SCENE_BEFORE_FADE_IN_MSEC,
            SCENE_BEFORE_FADE_OUT_MSEC,
            SCENE_AFTER_FADE_IN_MSEC,
            SCENE_AFTER_FADE_OUT_MSEC);

    static Set<String> declaredTargetTypes() {
        return Set.of("ANIME_ATTR", "ANIME_SCENE");
    }

    static Set<String> declaredProperties() {
        return Set.of("attrValue", "attrFadeInMsec", "attrFadeOutMsec", "sceneFade");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of("history.swing.anime.attr-partial", "history.swing.anime.scene-partial");
    }

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.register(ATTR_CLASS, ATTR_ALIASES, this::decodeAttrEdit);
        registrar.register(SCENE_CLASS, SCENE_ALIASES, this::decodeSceneFadeEdit);
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (isExactInstance(resolver, ATTR_CLASS, edit)) {
            return decodeAttrEdit(resolver, edit, label);
        }
        if (isExactInstance(resolver, SCENE_CLASS, edit)) {
            return decodeSceneFadeEdit(resolver, edit, label);
        }
        return Optional.empty();
    }

    private Optional<HistoryEntryDetail> decodeAttrEdit(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, ATTR_ALIASES)) {
            return Optional.empty();
        }
        final Optional<Object> attr = readField(resolver, ATTR_TARGET, edit);
        final Optional<String> id = attr.flatMap(
                        a -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_ID_ALIAS, a))
                .flatMap(v -> optionalHostId(resolver, v, MAX_ID_LENGTH));
        final Optional<String> name = attr.flatMap(
                        a -> invoke(resolver, EditorSwingHistorySliceLoader.MOVIE_ATTR_NAME_ALIAS, a))
                .flatMap(v -> optionalText(v, MAX_ID_LENGTH));
        final HistoryTarget target = new HistoryTarget("ANIME_ATTR", id, name);
        final String property = readField(resolver, ATTR_PROPERTY, edit)
                .flatMap(v -> optionalText(v, MAX_PROPERTY_LENGTH))
                .map(SwingAnimeUndoDecoder::resolveAttrProperty)
                .orElse("attrValue");
        final Optional<String> before = formatAttrOptionValue(readFieldNullable(resolver, ATTR_BEFORE, edit));
        final Optional<String> after = formatAttrOptionValue(readFieldNullable(resolver, ATTR_AFTER, edit));
        if (before.isPresent() && after.isPresent()) {
            return Optional.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(HistoryChange.set(0, property, before.orElseThrow(), after.orElseThrow())),
                    Optional.empty(),
                    Optional.empty()));
        }
        return Optional.of(new HistoryEntryDetail(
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
                Optional.of("history.swing.anime.attr-partial")));
    }

    private static String resolveAttrProperty(final String candidate) {
        final String mapped = HOST_OPTION_KEY_TO_PROPERTY.get(candidate);
        if (mapped != null) {
            return mapped;
        }
        return HistoryVocabulary.standard().property(candidate).isPresent() ? candidate : "attrValue";
    }

    private static Optional<String> formatAttrOptionValue(final SwingUndoDecoderSupport.FieldReadResult readResult) {
        if (!readResult.readable()) {
            return Optional.empty();
        }
        if (readResult.value() == null) {
            return Optional.of(HistoryVocabulary.encodeValueToken("UNSET"));
        }
        return SwingUndoDecoderSupport.formatScalar(readResult.value());
    }

    private Optional<HistoryEntryDetail> decodeSceneFadeEdit(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        if (!authorized(resolver, SCENE_ALIASES)) {
            return Optional.empty();
        }
        final HistoryTarget target = new HistoryTarget("ANIME_SCENE", Optional.empty(), Optional.empty());
        final Optional<String> beforeFadeIn =
                readField(resolver, SCENE_BEFORE_FADE_IN_MSEC, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> beforeFadeOut =
                readField(resolver, SCENE_BEFORE_FADE_OUT_MSEC, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> afterFadeIn =
                readField(resolver, SCENE_AFTER_FADE_IN_MSEC, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> afterFadeOut =
                readField(resolver, SCENE_AFTER_FADE_OUT_MSEC, edit).flatMap(SwingUndoDecoderSupport::formatScalar);
        if (beforeFadeIn.isPresent()
                && beforeFadeOut.isPresent()
                && afterFadeIn.isPresent()
                && afterFadeOut.isPresent()) {
            final String before = HistoryVocabulary.encodeValueToken(
                    "MOVIE_SCENE_FADE", beforeFadeIn.orElseThrow(), beforeFadeOut.orElseThrow());
            final String after = HistoryVocabulary.encodeValueToken(
                    "MOVIE_SCENE_FADE", afterFadeIn.orElseThrow(), afterFadeOut.orElseThrow());
            return Optional.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(HistoryChange.set(0, "sceneFade", before, after)),
                    Optional.empty(),
                    Optional.empty()));
        }
        return Optional.of(new HistoryEntryDetail(
                summary(label),
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("sceneFade"),
                        Optional.empty(),
                        Optional.empty(),
                        OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of("history.swing.anime.scene-partial")));
    }
}
