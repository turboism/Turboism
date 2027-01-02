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
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only Tier-2 decoder for Physics sub-editor Swing undo edits ({@code CPhysicsSettingsSource},
 * {@code CPhysicsPreset}, and {@code CPhysicsSettingsSourceSet}).
 *
 * <p>Host physics edits push onto the Swing undo stack before the host mutates the settings source or
 * preset, and populate their own post-state field lazily on first {@code undo()}. The live target
 * therefore still holds this edit's <em>pre</em>-state when the edit is decoded at the tip of the
 * stack, so this decoder never reconstructs post-state from a live target read. While the
 * post-state field is absent it returns {@link HistoryAction.DetailLevel#PARTIAL} with
 * {@code lazyPostStatePending = true} even in {@link SwingUndoDecodeContext#ADD_EDIT_TIP}, so the
 * metadata registry re-decodes the entry after the undo transition instead of permanently caching an
 * identical before/after projection.</p>
 *
 * <p>Setting collections (inputs, outputs, vertices) and preset groups are diffed element-wise so
 * in-place edits and reordering of already existing entries upgrade to
 * {@link HistoryAction.DetailLevel#FULL} instead of degrading to a size-only summary.</p>
 */
final class SwingPhysicsUndoDecoder {

    static final int MAX_ELEMENTS_PER_COLLECTION = 64;
    static final int MAX_ELEMENT_LENGTH = 48;
    static final int MAX_CHANGES = 16;

    private static final String MODEL_GROUP_KIND = "MODEL";
    private static final String INPUT_GROUP_KIND = "INPUT";
    private static final String OUTPUT_GROUP_KIND = "OUTPUT";

    /** Bounded projection of one ordered physics collection: full size plus per-element tokens. */
    private record ElementList(int totalSize, List<String> tokens) {}

    private static final Set<String> SETTING_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_GUID_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_NAME_ALIAS);

    private static final Set<String> SETTING_DETAIL_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_ENABLE_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_INPUTS_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_OUTPUTS_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_VERTICES_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_TOTAL_ANGLE_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_POSITION_MIN_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_POSITION_DEFAULT_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_POSITION_MAX_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_ANGLE_MIN_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_ANGLE_DEFAULT_ALIAS,
            EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_ANGLE_MAX_ALIAS);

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
        return Set.of(
                "name",
                "physicsSettings",
                "physicsEnabled",
                "physicsInputs",
                "physicsOutputs",
                "physicsVertices",
                "physicsTotalAngle",
                "physicsPositionNormalization",
                "physicsAngleNormalization",
                "physicsPreset",
                "physicsSettingsSet");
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
                (resolver, edit, label, context) -> Optional.of(decodeSettingEdit(resolver, edit, label)),
                this::extractSettingEditTarget);
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_CLASS_ALIAS,
                PRESET_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodePresetEdit(resolver, edit, label)),
                (resolver, edit, collector) -> {
                    if (authorized(resolver, PRESET_LIVE_ALIASES)) {
                        readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_TARGET_ALIAS, edit)
                                .ifPresent(collector::recordIdentity);
                    }
                });
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_CLASS_ALIAS,
                SETTINGS_SET_ALIASES,
                (resolver, edit, label, context) -> Optional.of(decodeSettingsSetEdit(resolver, edit, label)),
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
            return Optional.of(decodeSettingEdit(resolver, edit, label));
        }
        if (authorized(resolver, PRESET_ALIASES)
                && isExactInstance(resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodePresetEdit(resolver, edit, label));
        }
        if (authorized(resolver, SETTINGS_SET_ALIASES)
                && isExactInstance(
                        resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_CLASS_ALIAS, edit)) {
            return Optional.of(decodeSettingsSetEdit(resolver, edit, label));
        }
        return Optional.empty();
    }

    private Tier2Decode decodeSettingEdit(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        final Optional<Object> beforeObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_BEFORE_ALIAS, edit);
        final Optional<Object> afterObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_EDIT_AFTER_ALIAS, edit);

        final Optional<String> beforeName = settingName(resolver, beforeObj);
        final Optional<String> afterName = settingName(resolver, afterObj);
        final HistoryTarget target =
                new HistoryTarget("PHYSICS_SETTINGS", Optional.empty(), afterName.or(() -> beforeName));

        if (beforeObj.isPresent() && afterObj.isPresent()) {
            final Object before = beforeObj.orElseThrow();
            final Object after = afterObj.orElseThrow();
            final List<HistoryChange> changes = new ArrayList<>();
            if (beforeName.isPresent() && afterName.isPresent() && !beforeName.equals(afterName)) {
                changes.add(HistoryChange.set(0, "name", beforeName.orElseThrow(), afterName.orElseThrow()));
            }
            if (authorized(resolver, SETTING_DETAIL_ALIASES)) {
                addBooleanDiff(
                        resolver,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_ENABLE_ALIAS,
                        "physicsEnabled",
                        before,
                        after,
                        changes);
                addCollectionElementDiffs(
                        resolver,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_INPUTS_ALIAS,
                        "physicsInputs",
                        before,
                        after,
                        changes);
                addCollectionElementDiffs(
                        resolver,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_OUTPUTS_ALIAS,
                        "physicsOutputs",
                        before,
                        after,
                        changes);
                addCollectionElementDiffs(
                        resolver,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_VERTICES_ALIAS,
                        "physicsVertices",
                        before,
                        after,
                        changes);
                addFloatDiff(
                        resolver,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_TOTAL_ANGLE_ALIAS,
                        "physicsTotalAngle",
                        before,
                        after,
                        changes);
                addNormalizationRangeDiff(
                        resolver,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_POSITION_MIN_ALIAS,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_POSITION_DEFAULT_ALIAS,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_POSITION_MAX_ALIAS,
                        "physicsPositionNormalization",
                        before,
                        after,
                        changes);
                addNormalizationRangeDiff(
                        resolver,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_ANGLE_MIN_ALIAS,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_ANGLE_DEFAULT_ALIAS,
                        EditorSwingHistorySliceLoader.PHYSICS_SETTING_NORMALIZED_ANGLE_MAX_ALIAS,
                        "physicsAngleNormalization",
                        before,
                        after,
                        changes);
            }
            if (!changes.isEmpty()) {
                return Tier2Decode.of(
                        SwingUndoDecoderSupport.fullDetail(label, target, boundChanges("physicsSettings", changes)));
            }
            return Tier2Decode.of(SwingUndoDecoderSupport.partialDetail(
                    label, target, "physicsSettings", "history.swing.physics.settings-partial"));
        }
        return lazyPartial(
                label,
                target,
                "physicsSettings",
                "history.swing.physics.settings-partial",
                beforeName,
                afterName,
                afterObj.isEmpty());
    }

    private Tier2Decode decodePresetEdit(final VerifiedMemberResolver resolver, final Object edit, final String label) {
        final Optional<Object> beforeObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_BEFORE_ALIAS, edit);
        final Optional<Object> afterObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_PRESET_EDIT_AFTER_ALIAS, edit);

        final Optional<String> beforeSummary = presetSummary(resolver, beforeObj);
        final Optional<String> afterSummary = presetSummary(resolver, afterObj);
        final HistoryTarget target =
                new HistoryTarget("PHYSICS_PRESET", Optional.empty(), afterSummary.or(() -> beforeSummary));

        if (beforeSummary.isPresent() && afterSummary.isPresent()) {
            final List<HistoryChange> changes = new ArrayList<>();
            if (!beforeSummary.equals(afterSummary)) {
                changes.add(
                        HistoryChange.set(0, "physicsPreset", beforeSummary.orElseThrow(), afterSummary.orElseThrow()));
            }
            addPresetGroupDiffs(resolver, beforeObj.orElseThrow(), afterObj.orElseThrow(), changes);
            if (!changes.isEmpty()) {
                return Tier2Decode.of(
                        SwingUndoDecoderSupport.fullDetail(label, target, boundChanges("physicsPreset", changes)));
            }
            return Tier2Decode.of(SwingUndoDecoderSupport.partialDetail(
                    label, target, "physicsPreset", "history.swing.physics.preset-partial"));
        }
        return lazyPartial(
                label,
                target,
                "physicsPreset",
                "history.swing.physics.preset-partial",
                beforeSummary,
                afterSummary,
                afterObj.isEmpty());
    }

    private Tier2Decode decodeSettingsSetEdit(
            final VerifiedMemberResolver resolver, final Object edit, final String label) {
        final Optional<Object> beforeObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_BEFORE_ALIAS, edit);
        final Optional<Object> afterObj =
                readField(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTINGS_SET_EDIT_AFTER_ALIAS, edit);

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
        return lazyPartial(
                label,
                target,
                "physicsSettingsSet",
                "history.swing.physics.settings-set-partial",
                beforeVal,
                afterVal,
                afterObj.isEmpty());
    }

    /**
     * Projects a PARTIAL entry that keeps waiting for the host's lazily populated post-state field.
     *
     * @param label presentation label for the edit
     * @param target structured history target
     * @param property placeholder property carrying the available before/after summaries
     * @param degradationCode declared degradation code for the entry
     * @param beforeText before-side summary text, if available
     * @param afterText after-side summary text, if available
     * @param lazyPostStatePending whether the host still owes this edit's post-state field
     * @return PARTIAL projection flagged for a post-undo re-decode when the post-state is outstanding
     */
    private static Tier2Decode lazyPartial(
            final String label,
            final HistoryTarget target,
            final String property,
            final String degradationCode,
            final Optional<String> beforeText,
            final Optional<String> afterText,
            final boolean lazyPostStatePending) {
        final HistoryChange partialChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                beforeText,
                afterText,
                OBJECT_CONTEXT);
        return new Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(partialChange),
                        Optional.empty(),
                        Optional.of(degradationCode)),
                lazyPostStatePending);
    }

    /**
     * Caps the change list so one long element-wise diff cannot grow the history payload without
     * bound, appending a truncation marker that records how many property changes were omitted.
     *
     * @param markerProperty property used by the truncation marker change
     * @param changes ordered property changes collected so far
     * @return bounded immutable change list
     */
    private static List<HistoryChange> boundChanges(final String markerProperty, final List<HistoryChange> changes) {
        if (changes.size() <= MAX_CHANGES) {
            return List.copyOf(changes);
        }
        final int kept = MAX_CHANGES - 1;
        final List<HistoryChange> bounded = new ArrayList<>(MAX_CHANGES);
        bounded.addAll(changes.subList(0, kept));
        bounded.add(HistoryChange.set(
                0,
                markerProperty,
                HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(kept)),
                HistoryVocabulary.encodeValueToken(
                        "PHYSICS_CHANGES_TRUNCATED", Integer.toString(changes.size() - kept))));
        return List.copyOf(bounded);
    }

    private static Optional<String> settingName(
            final VerifiedMemberResolver resolver, final Optional<Object> settingObj) {
        return settingObj
                .flatMap(s -> invoke(resolver, EditorSwingHistorySliceLoader.PHYSICS_SETTING_NAME_ALIAS, s))
                .flatMap(v -> optionalText(v, MAX_VALUE_LENGTH));
    }

    private static void addBooleanDiff(
            final VerifiedMemberResolver resolver,
            final String alias,
            final String property,
            final Object before,
            final Object after,
            final List<HistoryChange> changes) {
        final Optional<Boolean> beforeVal = readBoolean(resolver, alias, before);
        final Optional<Boolean> afterVal = readBoolean(resolver, alias, after);
        if (beforeVal.isPresent() && afterVal.isPresent() && !beforeVal.equals(afterVal)) {
            changes.add(HistoryChange.set(
                    0,
                    property,
                    HistoryVocabulary.encodeBoolean(beforeVal.orElseThrow()),
                    HistoryVocabulary.encodeBoolean(afterVal.orElseThrow())));
        }
    }

    /**
     * Diffs one ordered settings collection element-wise: a size change keeps the
     * {@code ITEM_COUNT} summary row, and every changed element of the common prefix adds an
     * indexed {@code PHYSICS_ITEM} row so in-place edits and reordering stay visible.
     *
     * @param resolver verified host member resolver
     * @param alias collection getter alias
     * @param property history property carrying the change
     * @param before before-state settings object
     * @param after after-state settings object
     * @param changes collected changes
     */
    private static void addCollectionElementDiffs(
            final VerifiedMemberResolver resolver,
            final String alias,
            final String property,
            final Object before,
            final Object after,
            final List<HistoryChange> changes) {
        final Optional<ElementList> beforeList = readElementList(resolver, alias, before);
        final Optional<ElementList> afterList = readElementList(resolver, alias, after);
        if (beforeList.isEmpty() || afterList.isEmpty()) {
            return;
        }
        final ElementList beforeElements = beforeList.orElseThrow();
        final ElementList afterElements = afterList.orElseThrow();
        if (beforeElements.totalSize() != afterElements.totalSize()) {
            changes.add(HistoryChange.set(
                    0, property, countToken(beforeElements.totalSize()), countToken(afterElements.totalSize())));
        }
        addChangedElementDiffs(property, beforeElements, afterElements, SwingPhysicsUndoDecoder::elementToken, changes);
    }

    /**
     * Diffs the three preset group lists element-wise so group renames and reordering upgrade the
     * entry to FULL even though the group counts are unchanged.
     *
     * @param resolver verified host member resolver
     * @param beforePreset before-state preset object
     * @param afterPreset after-state preset object
     * @param changes collected changes
     */
    private static void addPresetGroupDiffs(
            final VerifiedMemberResolver resolver,
            final Object beforePreset,
            final Object afterPreset,
            final List<HistoryChange> changes) {
        addPresetGroupDiffs(
                resolver,
                beforePreset,
                afterPreset,
                MODEL_GROUP_KIND,
                EditorSwingHistorySliceLoader.PHYSICS_PRESET_MODEL_GROUP_ALIAS,
                changes);
        addPresetGroupDiffs(
                resolver,
                beforePreset,
                afterPreset,
                INPUT_GROUP_KIND,
                EditorSwingHistorySliceLoader.PHYSICS_PRESET_INPUT_GROUP_ALIAS,
                changes);
        addPresetGroupDiffs(
                resolver,
                beforePreset,
                afterPreset,
                OUTPUT_GROUP_KIND,
                EditorSwingHistorySliceLoader.PHYSICS_PRESET_OUTPUT_GROUP_ALIAS,
                changes);
    }

    private static void addPresetGroupDiffs(
            final VerifiedMemberResolver resolver,
            final Object beforePreset,
            final Object afterPreset,
            final String groupKind,
            final String alias,
            final List<HistoryChange> changes) {
        final Optional<ElementList> beforeList = readElementList(resolver, alias, beforePreset);
        final Optional<ElementList> afterList = readElementList(resolver, alias, afterPreset);
        if (beforeList.isEmpty() || afterList.isEmpty()) {
            return;
        }
        addChangedElementDiffs(
                "physicsPreset",
                beforeList.orElseThrow(),
                afterList.orElseThrow(),
                (index, token) -> groupItemToken(groupKind, index, token),
                changes);
    }

    /** Projects one indexed element value token for the collection being diffed. */
    @FunctionalInterface
    private interface IndexedTokenEncoder {
        String encode(int index, String valueToken);
    }

    private static void addChangedElementDiffs(
            final String property,
            final ElementList before,
            final ElementList after,
            final IndexedTokenEncoder encoder,
            final List<HistoryChange> changes) {
        final int common = Math.min(before.tokens().size(), after.tokens().size());
        for (int index = 0; index < common; index++) {
            final String beforeToken = before.tokens().get(index);
            final String afterToken = after.tokens().get(index);
            if (beforeToken.equals(afterToken)) {
                continue;
            }
            changes.add(HistoryChange.set(
                    0, property, encoder.encode(index, beforeToken), encoder.encode(index, afterToken)));
        }
    }

    private static String elementToken(final int index, final String valueToken) {
        return HistoryVocabulary.encodeValueToken("PHYSICS_ITEM", Integer.toString(index + 1), valueToken);
    }

    private static String groupItemToken(final String groupKind, final int index, final String valueToken) {
        return HistoryVocabulary.encodeValueToken(
                "PHYSICS_PRESET_GROUP_ITEM", groupKind, Integer.toString(index + 1), valueToken);
    }

    private static String countToken(final int count) {
        return HistoryVocabulary.encodeValueToken("ITEM_COUNT", Integer.toString(count));
    }

    private static Optional<ElementList> readElementList(
            final VerifiedMemberResolver resolver, final String alias, final Object settingObj) {
        return invoke(resolver, alias, settingObj)
                .filter(Collection.class::isInstance)
                .map(raw -> {
                    final Collection<?> collection = (Collection<?>) raw;
                    final List<String> tokens =
                            new ArrayList<>(Math.min(collection.size(), MAX_ELEMENTS_PER_COLLECTION));
                    for (final Object element : collection) {
                        if (tokens.size() >= MAX_ELEMENTS_PER_COLLECTION) {
                            break;
                        }
                        tokens.add(formatElement(resolver, element));
                    }
                    return new ElementList(collection.size(), List.copyOf(tokens));
                });
    }

    /**
     * Formats one collection element as a bounded, stable value token. Host identifiers project to
     * their GUID, scalars and text to their sanitized text, and anything without a stable textual
     * projection to the {@code UNKNOWN} token instead of a {@code toString()} that embeds identity.
     */
    private static String formatElement(final VerifiedMemberResolver resolver, final Object element) {
        if (element == null) {
            return HistoryVocabulary.encodeValueToken("UNSET");
        }
        final Optional<String> hostGuid = optionalHostGuid(resolver, element, MAX_ID_LENGTH);
        if (hostGuid.isPresent()) {
            return SwingUndoDecoderSupport.sanitize(hostGuid.orElseThrow(), MAX_ELEMENT_LENGTH);
        }
        final Optional<String> scalar = SwingUndoDecoderSupport.formatScalar(element);
        if (scalar.isEmpty()) {
            return HistoryVocabulary.encodeValueToken("UNKNOWN");
        }
        final String text = scalar.orElseThrow();
        return text.startsWith(HistoryVocabulary.VALUE_TOKEN_PREFIX)
                ? text
                : SwingUndoDecoderSupport.sanitize(text, MAX_ELEMENT_LENGTH);
    }

    private static void addFloatDiff(
            final VerifiedMemberResolver resolver,
            final String alias,
            final String property,
            final Object before,
            final Object after,
            final List<HistoryChange> changes) {
        final Optional<String> beforeVal = readNormalizedFloat(resolver, alias, before);
        final Optional<String> afterVal = readNormalizedFloat(resolver, alias, after);
        if (beforeVal.isPresent() && afterVal.isPresent() && !beforeVal.equals(afterVal)) {
            changes.add(HistoryChange.set(0, property, beforeVal.orElseThrow(), afterVal.orElseThrow()));
        }
    }

    private static void addNormalizationRangeDiff(
            final VerifiedMemberResolver resolver,
            final String minAlias,
            final String defaultAlias,
            final String maxAlias,
            final String property,
            final Object before,
            final Object after,
            final List<HistoryChange> changes) {
        final Optional<String> beforeRange = readNormalizationRange(resolver, minAlias, defaultAlias, maxAlias, before);
        final Optional<String> afterRange = readNormalizationRange(resolver, minAlias, defaultAlias, maxAlias, after);
        if (beforeRange.isPresent() && afterRange.isPresent() && !beforeRange.equals(afterRange)) {
            changes.add(HistoryChange.set(0, property, beforeRange.orElseThrow(), afterRange.orElseThrow()));
        }
    }

    private static Optional<Boolean> readBoolean(
            final VerifiedMemberResolver resolver, final String alias, final Object settingObj) {
        return invoke(resolver, alias, settingObj)
                .filter(Boolean.class::isInstance)
                .map(Boolean.class::cast);
    }

    private static Optional<String> readNormalizedFloat(
            final VerifiedMemberResolver resolver, final String alias, final Object settingObj) {
        return invoke(resolver, alias, settingObj)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .flatMap(SwingPhysicsUndoDecoder::formatFiniteFloat);
    }

    private static Optional<String> formatFiniteFloat(final Number value) {
        final float raw = value.floatValue();
        if (!Float.isFinite(raw)) {
            return Optional.empty();
        }
        final float normalized = raw == 0.0f ? 0.0f : raw;
        return Optional.of(SwingUndoDecoderSupport.formatNumber(normalized));
    }

    private static Optional<String> readNormalizationRange(
            final VerifiedMemberResolver resolver,
            final String minAlias,
            final String defaultAlias,
            final String maxAlias,
            final Object settingObj) {
        final Optional<String> min = readNormalizedFloat(resolver, minAlias, settingObj);
        final Optional<String> def = readNormalizedFloat(resolver, defaultAlias, settingObj);
        final Optional<String> max = readNormalizedFloat(resolver, maxAlias, settingObj);
        if (min.isEmpty() || def.isEmpty() || max.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "PHYSICS_NORMALIZATION_RANGE", min.orElseThrow(), def.orElseThrow(), max.orElseThrow()));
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
