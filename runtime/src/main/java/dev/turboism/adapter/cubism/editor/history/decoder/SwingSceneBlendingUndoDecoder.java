package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalHostGuid;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only Tier-2 decoder for Scene Blending sub-editor Swing undo edits
 * ({@code CSceneBlendingSettingsSource}).
 */
final class SwingSceneBlendingUndoDecoder {

    private static final Set<String> REQUIRED_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_TARGET_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_GUID_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS);

    static Set<String> declaredTargetTypes() {
        return Set.of("SCENE_BLENDING_SETTINGS");
    }

    static Set<String> declaredProperties() {
        return Set.of("sceneBlendingSettings");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of("history.swing.scene-blending.settings-partial");
    }

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_CLASS_ALIAS,
                REQUIRED_ALIASES,
                this::decodeMatched,
                (resolver, edit, collector) -> readField(
                                resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_TARGET_ALIAS, edit)
                        .ifPresent(collector::recordIdentity));
    }

    Optional<HistoryEntryDetail> decode(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        return decode(resolver, edit, label, SwingUndoDecodeContext.SNAPSHOT_PROJECTION)
                .map(SwingUndoDecoderRegistry.Tier2Decode::detail);
    }

    Optional<SwingUndoDecoderRegistry.Tier2Decode> decode(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        if (!authorized(resolver, REQUIRED_ALIASES)
                || !isExactInstance(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_CLASS_ALIAS, edit)) {
            return Optional.empty();
        }
        return decodeMatched(resolver, edit, label, context);
    }

    private Optional<SwingUndoDecoderRegistry.Tier2Decode> decodeMatched(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Optional<Object> targetObj =
                readField(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_TARGET_ALIAS, edit);
        final Optional<Object> beforeObj =
                readField(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_BEFORE_ALIAS, edit);
        final Optional<Object> afterField =
                readField(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_AFTER_ALIAS, edit);
        final Optional<Object> resolvedAfterObj = afterField.isPresent()
                ? afterField
                : (context == SwingUndoDecodeContext.ADD_EDIT_TIP ? targetObj : Optional.empty());

        final Optional<String> guid = settingsGuid(resolver, targetObj)
                .or(() -> settingsGuid(resolver, resolvedAfterObj))
                .or(() -> settingsGuid(resolver, beforeObj));
        final Optional<String> beforeSummary = settingsSummary(resolver, beforeObj);
        final Optional<String> afterSummary = settingsSummary(resolver, resolvedAfterObj);

        final HistoryTarget target = new HistoryTarget("SCENE_BLENDING_SETTINGS", guid, Optional.empty());

        if (beforeSummary.isPresent() && afterSummary.isPresent()) {
            final HistoryChange change = HistoryChange.set(
                    0, "sceneBlendingSettings", beforeSummary.orElseThrow(), afterSummary.orElseThrow());
            return Optional.of(SwingUndoDecoderRegistry.Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(change),
                    Optional.empty(),
                    Optional.empty())));
        }
        final HistoryChange partialChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("sceneBlendingSettings"),
                beforeSummary,
                afterSummary,
                OBJECT_CONTEXT);
        final boolean lazyPending = afterField.isEmpty() && afterSummary.isEmpty();
        return Optional.of(new SwingUndoDecoderRegistry.Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(partialChange),
                        Optional.empty(),
                        Optional.of("history.swing.scene-blending.settings-partial")),
                lazyPending));
    }

    private static Optional<String> settingsGuid(
            final VerifiedMemberResolver resolver, final Optional<Object> settingsObj) {
        return settingsObj
                .flatMap(s -> invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_GUID_ALIAS, s))
                .flatMap(v -> optionalHostGuid(resolver, v, MAX_ID_LENGTH));
    }

    private static Optional<String> settingsSummary(
            final VerifiedMemberResolver resolver, final Optional<Object> settingsObj) {
        if (settingsObj.isEmpty()) {
            return Optional.empty();
        }
        final Object source = settingsObj.orElseThrow();
        final Optional<String> playlists = invoke(
                        resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS, source)
                .filter(Collection.class::isInstance)
                .map(c -> String.valueOf(((Collection<?>) c).size()));
        final Optional<String> sceneGroups = invoke(
                        resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS, source)
                .filter(Collection.class::isInstance)
                .map(c -> String.valueOf(((Collection<?>) c).size()));
        if (playlists.isEmpty() && sceneGroups.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "SCENE_BLENDING_SETTINGS_SUMMARY", playlists.orElse(unknown), sceneGroups.orElse(unknown)));
    }
}
