package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_VALUE_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalHostGuid;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.Tier2Decode;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
 * Read-only Tier-2 decoder for Physics sub-editor Swing undo edits ({@code CPhysicsSettingsSource},
 * {@code CPhysicsPreset}, and {@code CPhysicsSettingsSourceSet}).
 */
final class SwingPhysicsUndoDecoder {

    private static final Set<String> SETTING_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_GUID_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_NAME_ALIAS);

    private static final Set<String> PRESET_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_PRESET_MODEL_GROUP_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_PRESET_INPUT_GROUP_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_PRESET_OUTPUT_GROUP_ALIAS);

    private static final Set<String> SETTINGS_SET_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_FPS_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_SOURCES_ALIAS);

    static Set<String> declaredTargetTypes() {
        return Set.of("PHYSICS_SETTINGS", "PHYSICS_PRESET", "PHYSICS_SETTINGS_SET");
    }

    static Set<String> declaredProperties() {
        return Set.of("physicsSettings", "physicsPreset", "physicsSettingsSet");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(
                "history.swing.physics.settings-partial",
                "history.swing.physics.preset-partial",
                "history.swing.physics.settings-set-partial");
    }

    private static final Set<String> SETTING_LIVE_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_SOURCE_SET_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SOURCE_SET_GET_BY_GUID_ALIAS);
    private static final Set<String> PRESET_LIVE_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_TARGET_ALIAS);
    private static final Set<String> SETTINGS_SET_LIVE_ALIASES =
            Set.of(EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_TARGET_ALIAS);

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_CLASS_ALIAS,
                SETTING_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodeSettingEdit(resolver, edit, label, context)),
                this::extractSettingEditTarget);
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_CLASS_ALIAS,
                PRESET_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodePresetEdit(resolver, edit, label, context)),
                (resolver, edit, collector) -> {
                    if (authorized(resolver, PRESET_LIVE_ALIASES)) {
                        readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_TARGET_ALIAS, edit)
                                .ifPresent(collector::recordIdentity);
                    }
                });
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_CLASS_ALIAS,
                SETTINGS_SET_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodeSettingsSetEdit(resolver, edit, label, context)),
                (resolver, edit, collector) -> {
                    if (authorized(resolver, SETTINGS_SET_LIVE_ALIASES)) {
                        readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_TARGET_ALIAS, edit)
                                .ifPresent(collector::recordIdentity);
                    }
                });
    }

    private void extractSettingEditTarget(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final SwingUndoDecoderRegistry.LiveTargetCollector collector) {
        if (!authorized(resolver, SETTING_LIVE_ALIASES)) {
            return;
        }
        final Optional<Object> sourceSet =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_SOURCE_SET_ALIAS, edit);
        final Optional<Object> guid =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_GUID_ALIAS, edit);
        if (sourceSet.isPresent() && guid.isPresent()) {
            final Object rawGuid = guid.orElseThrow();
            final Object guidKey = optionalHostGuid(resolver, rawGuid, MAX_ID_LENGTH)
                    .<Object>map(text -> text)
                    .orElse(rawGuid);
            collector.recordComposite(sourceSet.orElseThrow(), guidKey);
        }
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
        if (authorized(resolver, SETTING_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeSettingEdit(resolver, edit, label, context));
        }
        if (authorized(resolver, PRESET_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodePresetEdit(resolver, edit, label, context));
        }
        if (authorized(resolver, SETTINGS_SET_ALIASES)
                && isExactInstance(
                        resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeSettingsSetEdit(resolver, edit, label, context));
        }
        return Optional.empty();
    }

    private Tier2Decode decodeSettingEdit(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Optional<Object> beforeObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_BEFORE_ALIAS, edit);
        Optional<Object> afterObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_AFTER_ALIAS, edit);
        if (afterObj.isEmpty() && context.allowLiveTargetPostState() && authorized(resolver, SETTING_LIVE_ALIASES)) {
            final Optional<Object> sourceSet =
                    readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_SOURCE_SET_ALIAS, edit);
            final Optional<Object> guid =
                    readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_GUID_ALIAS, edit);
            if (sourceSet.isPresent() && guid.isPresent()) {
                afterObj = invoke(
                        resolver,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SOURCE_SET_GET_BY_GUID_ALIAS,
                        sourceSet.orElseThrow(),
                        guid.orElseThrow());
            }
        }

        final Optional<String> beforeName = settingName(resolver, beforeObj);
        final Optional<String> afterName = settingName(resolver, afterObj);
        final HistoryTarget target =
                new HistoryTarget("PHYSICS_SETTINGS", Optional.empty(), afterName.or(() -> beforeName));

        if (beforeName.isPresent() && afterName.isPresent()) {
            final HistoryChange change =
                    HistoryChange.set(0, "physicsSettings", beforeName.orElseThrow(), afterName.orElseThrow());
            return Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(change),
                    Optional.empty(),
                    Optional.empty()));
        }
        final HistoryChange partialChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("physicsSettings"),
                beforeName,
                afterName,
                OBJECT_CONTEXT);
        return new Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(partialChange),
                        Optional.empty(),
                        Optional.of("history.swing.physics.settings-partial")),
                afterName.isEmpty());
    }

    private Tier2Decode decodePresetEdit(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Optional<Object> beforeObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_BEFORE_ALIAS, edit);
        Optional<Object> afterObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_AFTER_ALIAS, edit);
        if (afterObj.isEmpty() && context.allowLiveTargetPostState() && authorized(resolver, PRESET_LIVE_ALIASES)) {
            afterObj = readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_TARGET_ALIAS, edit);
        }

        final Optional<String> beforeSummary = presetSummary(resolver, beforeObj);
        final Optional<String> afterSummary = presetSummary(resolver, afterObj);
        final HistoryTarget target =
                new HistoryTarget("PHYSICS_PRESET", Optional.empty(), afterSummary.or(() -> beforeSummary));

        if (beforeSummary.isPresent() && afterSummary.isPresent()) {
            final HistoryChange change =
                    HistoryChange.set(0, "physicsPreset", beforeSummary.orElseThrow(), afterSummary.orElseThrow());
            return Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(change),
                    Optional.empty(),
                    Optional.empty()));
        }
        final HistoryChange partialChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("physicsPreset"),
                beforeSummary,
                afterSummary,
                OBJECT_CONTEXT);
        return new Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(partialChange),
                        Optional.empty(),
                        Optional.of("history.swing.physics.preset-partial")),
                afterSummary.isEmpty());
    }

    private Tier2Decode decodeSettingsSetEdit(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String label,
            final SwingUndoDecodeContext context) {
        final Optional<Object> beforeObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_BEFORE_ALIAS, edit);
        Optional<Object> afterObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_AFTER_ALIAS, edit);
        if (afterObj.isEmpty()
                && context.allowLiveTargetPostState()
                && authorized(resolver, SETTINGS_SET_LIVE_ALIASES)) {
            afterObj = readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_TARGET_ALIAS, edit);
        }

        final Optional<String> beforeVal = settingsSetSummary(resolver, beforeObj);
        final Optional<String> afterVal = settingsSetSummary(resolver, afterObj);
        final HistoryTarget target = new HistoryTarget("PHYSICS_SETTINGS_SET", Optional.empty(), Optional.empty());

        if (beforeVal.isPresent() && afterVal.isPresent()) {
            final HistoryChange change =
                    HistoryChange.set(0, "physicsSettingsSet", beforeVal.orElseThrow(), afterVal.orElseThrow());
            return Tier2Decode.of(new HistoryEntryDetail(
                    summary(label),
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.hostUnattributed(),
                    List.of(target),
                    List.of(change),
                    Optional.empty(),
                    Optional.empty()));
        }
        final HistoryChange partialChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("physicsSettingsSet"),
                beforeVal,
                afterVal,
                OBJECT_CONTEXT);
        return new Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(partialChange),
                        Optional.empty(),
                        Optional.of("history.swing.physics.settings-set-partial")),
                afterVal.isEmpty());
    }

    private static Optional<String> settingName(
            final VerifiedMemberResolver resolver, final Optional<Object> settingObj) {
        return settingObj
                .flatMap(s -> invoke(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_NAME_ALIAS, s))
                .flatMap(v -> optionalText(v, MAX_VALUE_LENGTH));
    }

    private static Optional<String> presetSummary(
            final VerifiedMemberResolver resolver, final Optional<Object> presetObj) {
        if (presetObj.isEmpty()) {
            return Optional.empty();
        }
        final Object preset = presetObj.orElseThrow();
        final Optional<String> modelGroup = invoke(
                        resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_MODEL_GROUP_ALIAS, preset)
                .flatMap(SwingPhysicsUndoDecoder::formatGroupSummary);
        final Optional<String> inputGroup = invoke(
                        resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_INPUT_GROUP_ALIAS, preset)
                .flatMap(SwingPhysicsUndoDecoder::formatGroupSummary);
        final Optional<String> outputGroup = invoke(
                        resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_OUTPUT_GROUP_ALIAS, preset)
                .flatMap(SwingPhysicsUndoDecoder::formatGroupSummary);
        if (modelGroup.isEmpty() && inputGroup.isEmpty() && outputGroup.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "PHYSICS_PRESET_SUMMARY",
                modelGroup.orElse(unknown),
                inputGroup.orElse(unknown),
                outputGroup.orElse(unknown)));
    }

    static Optional<String> formatGroupSummary(final Object value) {
        if (value instanceof Collection<?> collection) {
            return Optional.of(String.valueOf(collection.size()));
        }
        return SwingUndoDecoderSupport.formatScalar(value);
    }

    private static Optional<String> settingsSetSummary(
            final VerifiedMemberResolver resolver, final Optional<Object> setObj) {
        if (setObj.isEmpty()) {
            return Optional.empty();
        }
        final Object set = setObj.orElseThrow();
        final Optional<String> fps = invoke(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_FPS_ALIAS, set)
                .flatMap(SwingUndoDecoderSupport::formatScalar);
        final Optional<String> count = invoke(
                        resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_SOURCES_ALIAS, set)
                .filter(Collection.class::isInstance)
                .map(c -> String.valueOf(((Collection<?>) c).size()));
        if (fps.isEmpty() && count.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "PHYSICS_SETTINGS_SET_SUMMARY", count.orElse(unknown), fps.orElse(unknown)));
    }
}
