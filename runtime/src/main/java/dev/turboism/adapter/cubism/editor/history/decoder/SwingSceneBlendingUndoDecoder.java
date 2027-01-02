package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_ID_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.MAX_VALUE_LENGTH;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.OBJECT_CONTEXT;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.authorized;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.fullDetail;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.invoke;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.isExactInstance;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalHostGuid;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.optionalText;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.readStaticField;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.sanitize;
import static dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderSupport.summary;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only Tier-2 decoder for Scene Blending sub-editor Swing undo edits
 * ({@code CSceneBlendingSettingsSource}).
 *
 * <p>Host {@code c$d} pushes onto the Swing undo stack before mutating the target settings source
 * and populates its post-state field lazily on first {@code undo()}. When {@code afterField} is
 * absent, this decoder therefore returns {@link HistoryAction.DetailLevel#PARTIAL} with
 * {@code lazyPostStatePending = true} even in {@link SwingUndoDecodeContext#ADD_EDIT_TIP}, allowing
 * event-driven undo transitions to refresh and upgrade the entry to
 * {@link HistoryAction.DetailLevel#FULL} with bounded field-level diffs.</p>
 */
final class SwingSceneBlendingUndoDecoder {

    static final int MAX_ENTRIES_PER_COLLECTION = 64;
    static final int MAX_ITEMS_PER_ENTRY = 64;
    static final int MAX_CHANGES = 16;

    private static final int MAX_SEQUENCE_PREVIEW_ITEMS = 4;
    private static final int MAX_SEQUENCE_ITEM_LENGTH = 24;
    private static final int MAX_TOKEN_ARG_LENGTH = 80;

    private static final String DIAGNOSTIC_PARTIAL = "history.swing.scene-blending.settings-partial";

    private static final Set<String> REQUIRED_ALIASES = Set.of(
            EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_CLASS_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_TARGET_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_BEFORE_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_AFTER_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_GUID_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS,
            EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS);

    private static final Set<String> SELECTED_PLAYLIST_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SELECTED_PLAYLIST_ALIAS);
    private static final Set<String> SELECTED_SCENE_GROUP_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SELECTED_SCENE_GROUP_ALIAS);
    private static final Set<String> PLAYLIST_GUID_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_GUID_ALIAS);
    private static final Set<String> PLAYLIST_NAME_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_NAME_ALIAS);
    private static final Set<String> PLAYLIST_LIST_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_LIST_ALIAS);
    private static final Set<String> PLAYLIST_ITEM_GUID_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_ITEM_DATA_GUID_ALIAS);
    private static final Set<String> SCENE_GROUP_GUID_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_GUID_ALIAS);
    private static final Set<String> SCENE_GROUP_NAME_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_NAME_ALIAS);
    private static final Set<String> SCENE_GROUP_LIST_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_LIST_ALIAS);
    private static final Set<String> SCENE_GROUP_ITEM_SCENE_GUID_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_SCENE_GUID_ALIAS);
    private static final Set<String> SCENE_GROUP_ITEM_TYPE_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_TYPE_ALIAS);
    private static final Set<String> SCENE_GROUP_ITEM_WEIGHT_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_WEIGHT_ALIAS);
    private static final Set<String> BLEND_TYPE_OVERWRITE_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_OVERWRITE_ALIAS);
    private static final Set<String> BLEND_TYPE_ADDITIVE_ALIAS =
            Set.of(EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_ADDITIVE_ALIAS);

    private record PlaylistSnapshot(
            Optional<String> guid,
            Optional<String> displayName,
            int totalItemCount,
            List<String> itemGuids,
            boolean itemsStructured,
            int skippedItems) {

        String label(final int index) {
            return displayName.or(() -> guid).orElseGet(() -> "#" + Integer.toString(index + 1));
        }
    }

    private record SceneGroupItemSnapshot(
            Optional<String> sceneGuid, String blendTypeToken, Optional<String> weightText) {}

    private record SceneGroupSnapshot(
            Optional<String> guid,
            Optional<String> displayName,
            int totalItemCount,
            List<SceneGroupItemSnapshot> items,
            boolean itemsStructured,
            int skippedItems) {

        String label(final int index) {
            return displayName.or(() -> guid).orElseGet(() -> "#" + Integer.toString(index + 1));
        }
    }

    private record SettingsSnapshot(
            Optional<Integer> playlistTotalCount,
            Optional<Integer> sceneGroupTotalCount,
            Optional<String> selectedPlaylistGuid,
            Optional<String> selectedSceneGroupGuid,
            List<PlaylistSnapshot> playlists,
            List<SceneGroupSnapshot> sceneGroups,
            boolean playlistsStructured,
            boolean sceneGroupsStructured,
            int skippedElements) {

        Optional<String> summaryToken() {
            if (playlistTotalCount.isEmpty() && sceneGroupTotalCount.isEmpty()) {
                return Optional.empty();
            }
            final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
            final String playlistsText =
                    playlistTotalCount.map(c -> Integer.toString(c)).orElse(unknown);
            final String groupsText =
                    sceneGroupTotalCount.map(c -> Integer.toString(c)).orElse(unknown);
            return Optional.of(
                    HistoryVocabulary.encodeValueToken("SCENE_BLENDING_SETTINGS_SUMMARY", playlistsText, groupsText));
        }
    }

    private record BlendTypeConstants(Object overwrite, Object additive) {}

    static Set<String> declaredTargetTypes() {
        return Set.of("SCENE_BLENDING_SETTINGS");
    }

    static Set<String> declaredProperties() {
        return Set.of(
                "sceneBlendingSettings",
                "sceneBlendingSelectedPlaylist",
                "sceneBlendingSelectedSceneGroup",
                "sceneBlendingPlaylists",
                "sceneBlendingPlaylistName",
                "sceneBlendingPlaylistItems",
                "sceneBlendingSceneGroups",
                "sceneBlendingSceneGroupName",
                "sceneBlendingSceneGroupItems",
                "sceneBlendingItemBlendType",
                "sceneBlendingItemWeight");
    }

    static Set<String> declaredDiagnosticCodes() {
        return Set.of(DIAGNOSTIC_PARTIAL);
    }

    void registerExactRoutes(final SwingUndoDecoderRegistry.Tier2RouteRegistrar registrar) {
        registrar.registerContextual(
                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_CLASS_ALIAS, REQUIRED_ALIASES, this::decodeMatched);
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

        final Optional<String> guid = settingsGuid(resolver, targetObj)
                .or(() -> settingsGuid(resolver, afterField))
                .or(() -> settingsGuid(resolver, beforeObj));
        final HistoryTarget target = new HistoryTarget("SCENE_BLENDING_SETTINGS", guid, Optional.empty());

        if (afterField.isEmpty() || beforeObj.isEmpty()) {
            final Optional<String> beforeSummary = settingsSummary(resolver, beforeObj);
            final Optional<String> afterSummary = settingsSummary(resolver, afterField);
            final HistoryChange partialChange = new HistoryChange(
                    HistoryChange.Operation.SET,
                    Optional.of(0),
                    Optional.of("sceneBlendingSettings"),
                    beforeSummary,
                    afterSummary,
                    OBJECT_CONTEXT);
            final boolean lazyPending = afterField.isEmpty();
            return Optional.of(new SwingUndoDecoderRegistry.Tier2Decode(
                    new HistoryEntryDetail(
                            summary(label),
                            HistoryAction.DetailLevel.PARTIAL,
                            HistoryOrigin.hostUnattributed(),
                            List.of(target),
                            List.of(partialChange),
                            Optional.empty(),
                            Optional.of(DIAGNOSTIC_PARTIAL)),
                    lazyPending));
        }

        final BlendTypeConstants blendTypes = resolveBlendTypes(resolver);
        final SettingsSnapshot beforeSnapshot = extractSnapshot(resolver, beforeObj.orElseThrow(), blendTypes);
        final SettingsSnapshot afterSnapshot = extractSnapshot(resolver, afterField.orElseThrow(), blendTypes);
        final Optional<String> beforeSummary = beforeSnapshot.summaryToken();
        final Optional<String> afterSummary = afterSnapshot.summaryToken();

        if (beforeSummary.isPresent() && afterSummary.isPresent()) {
            final List<HistoryChange> changes = diffSnapshots(
                    beforeSnapshot, afterSnapshot, beforeSummary.orElseThrow(), afterSummary.orElseThrow());
            return Optional.of(SwingUndoDecoderRegistry.Tier2Decode.of(fullDetail(label, target, changes)));
        }

        final HistoryChange partialChange = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of("sceneBlendingSettings"),
                beforeSummary,
                afterSummary,
                OBJECT_CONTEXT);
        return Optional.of(new SwingUndoDecoderRegistry.Tier2Decode(
                new HistoryEntryDetail(
                        summary(label),
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(target),
                        List.of(partialChange),
                        Optional.empty(),
                        Optional.of(DIAGNOSTIC_PARTIAL)),
                false));
    }

    private static BlendTypeConstants resolveBlendTypes(final VerifiedMemberResolver resolver) {
        final Object overwrite = authorized(resolver, BLEND_TYPE_OVERWRITE_ALIAS)
                ? readStaticField(
                                resolver,
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_OVERWRITE_ALIAS)
                        .orElse(null)
                : null;
        final Object additive = authorized(resolver, BLEND_TYPE_ADDITIVE_ALIAS)
                ? readStaticField(
                                resolver,
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_ADDITIVE_ALIAS)
                        .orElse(null)
                : null;
        return new BlendTypeConstants(overwrite, additive);
    }

    private static SettingsSnapshot extractSnapshot(
            final VerifiedMemberResolver resolver, final Object source, final BlendTypeConstants blendTypes) {
        final Optional<Collection<?>> rawPlaylists = invoke(
                        resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS, source)
                .filter(Collection.class::isInstance)
                .map(c -> (Collection<?>) c);
        final Optional<Collection<?>> rawSceneGroups = invoke(
                        resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS, source)
                .filter(Collection.class::isInstance)
                .map(c -> (Collection<?>) c);

        final Optional<String> selectedPlaylist = authorized(resolver, SELECTED_PLAYLIST_ALIAS)
                ? invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SELECTED_PLAYLIST_ALIAS, source)
                        .flatMap(v -> optionalHostGuid(resolver, v, MAX_ID_LENGTH))
                : Optional.empty();
        final Optional<String> selectedSceneGroup = authorized(resolver, SELECTED_SCENE_GROUP_ALIAS)
                ? invoke(
                                resolver,
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SELECTED_SCENE_GROUP_ALIAS,
                                source)
                        .flatMap(v -> optionalHostGuid(resolver, v, MAX_ID_LENGTH))
                : Optional.empty();

        final boolean canReadPlaylistFields = authorized(resolver, PLAYLIST_GUID_ALIAS)
                || authorized(resolver, PLAYLIST_NAME_ALIAS)
                || authorized(resolver, PLAYLIST_LIST_ALIAS);
        final boolean canReadSceneGroupFields = authorized(resolver, SCENE_GROUP_GUID_ALIAS)
                || authorized(resolver, SCENE_GROUP_NAME_ALIAS)
                || authorized(resolver, SCENE_GROUP_LIST_ALIAS);

        final List<PlaylistSnapshot> playlists = new ArrayList<>();
        boolean playlistsStructured = rawPlaylists.isPresent() && canReadPlaylistFields;
        int skippedElements = 0;
        if (rawPlaylists.isPresent() && canReadPlaylistFields) {
            final Collection<?> collection = rawPlaylists.orElseThrow();
            int count = 0;
            for (final Object element : collection) {
                if (count >= MAX_ENTRIES_PER_COLLECTION) {
                    skippedElements += collection.size() - count;
                    break;
                }
                count++;
                final Optional<PlaylistSnapshot> parsed = extractPlaylist(resolver, element);
                if (parsed.isEmpty()) {
                    playlistsStructured = false;
                    playlists.clear();
                    break;
                }
                playlists.add(parsed.orElseThrow());
                skippedElements += parsed.orElseThrow().skippedItems();
            }
        }

        final List<SceneGroupSnapshot> sceneGroups = new ArrayList<>();
        boolean sceneGroupsStructured = rawSceneGroups.isPresent() && canReadSceneGroupFields;
        if (rawSceneGroups.isPresent() && canReadSceneGroupFields) {
            final Collection<?> collection = rawSceneGroups.orElseThrow();
            int count = 0;
            for (final Object element : collection) {
                if (count >= MAX_ENTRIES_PER_COLLECTION) {
                    skippedElements += collection.size() - count;
                    break;
                }
                count++;
                final Optional<SceneGroupSnapshot> parsed = extractSceneGroup(resolver, element, blendTypes);
                if (parsed.isEmpty()) {
                    sceneGroupsStructured = false;
                    sceneGroups.clear();
                    break;
                }
                sceneGroups.add(parsed.orElseThrow());
                skippedElements += parsed.orElseThrow().skippedItems();
            }
        }

        return new SettingsSnapshot(
                rawPlaylists.map(Collection::size),
                rawSceneGroups.map(Collection::size),
                selectedPlaylist,
                selectedSceneGroup,
                List.copyOf(playlists),
                List.copyOf(sceneGroups),
                playlistsStructured,
                sceneGroupsStructured,
                skippedElements);
    }

    private static Optional<PlaylistSnapshot> extractPlaylist(
            final VerifiedMemberResolver resolver, final Object playlistObj) {
        if (playlistObj == null) {
            return Optional.empty();
        }
        final Optional<String> guid = authorized(resolver, PLAYLIST_GUID_ALIAS)
                ? invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_GUID_ALIAS, playlistObj)
                        .flatMap(v -> optionalHostGuid(resolver, v, MAX_ID_LENGTH))
                : Optional.empty();
        final Optional<String> displayName = authorized(resolver, PLAYLIST_NAME_ALIAS)
                ? invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_NAME_ALIAS, playlistObj)
                        .flatMap(v -> optionalText(v, MAX_VALUE_LENGTH))
                : Optional.empty();
        final Optional<Collection<?>> rawItems = authorized(resolver, PLAYLIST_LIST_ALIAS)
                ? invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_LIST_ALIAS, playlistObj)
                        .filter(Collection.class::isInstance)
                        .map(c -> (Collection<?>) c)
                : Optional.empty();

        if (guid.isEmpty() && displayName.isEmpty() && rawItems.isEmpty()) {
            return Optional.empty();
        }

        final List<String> itemGuids = new ArrayList<>();
        final boolean canReadItemGuid = authorized(resolver, PLAYLIST_ITEM_GUID_ALIAS);
        boolean itemsStructured = rawItems.isPresent() && canReadItemGuid;
        int totalItemCount = rawItems.map(Collection::size).orElse(0);
        int skippedItems = 0;
        if (rawItems.isPresent() && canReadItemGuid) {
            final Collection<?> items = rawItems.orElseThrow();
            int count = 0;
            for (final Object item : items) {
                if (count >= MAX_ITEMS_PER_ENTRY) {
                    skippedItems += items.size() - count;
                    break;
                }
                count++;
                final Optional<String> itemGuid = item == null
                        ? Optional.empty()
                        : invoke(
                                        resolver,
                                        EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_ITEM_DATA_GUID_ALIAS,
                                        item)
                                .flatMap(v -> optionalHostGuid(resolver, v, MAX_ID_LENGTH));
                if (itemGuid.isEmpty()) {
                    itemsStructured = false;
                    itemGuids.clear();
                    break;
                }
                itemGuids.add(itemGuid.orElseThrow());
            }
        }
        return Optional.of(new PlaylistSnapshot(
                guid, displayName, totalItemCount, List.copyOf(itemGuids), itemsStructured, skippedItems));
    }

    private static Optional<SceneGroupSnapshot> extractSceneGroup(
            final VerifiedMemberResolver resolver, final Object groupObj, final BlendTypeConstants blendTypes) {
        if (groupObj == null) {
            return Optional.empty();
        }
        final Optional<String> guid = authorized(resolver, SCENE_GROUP_GUID_ALIAS)
                ? invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_GUID_ALIAS, groupObj)
                        .flatMap(v -> optionalHostGuid(resolver, v, MAX_ID_LENGTH))
                : Optional.empty();
        final Optional<String> displayName = authorized(resolver, SCENE_GROUP_NAME_ALIAS)
                ? invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_NAME_ALIAS, groupObj)
                        .flatMap(v -> optionalText(v, MAX_VALUE_LENGTH))
                : Optional.empty();
        final Optional<Collection<?>> rawItems = authorized(resolver, SCENE_GROUP_LIST_ALIAS)
                ? invoke(resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_DATA_LIST_ALIAS, groupObj)
                        .filter(Collection.class::isInstance)
                        .map(c -> (Collection<?>) c)
                : Optional.empty();

        if (guid.isEmpty() && displayName.isEmpty() && rawItems.isEmpty()) {
            return Optional.empty();
        }

        final boolean canReadItemFields = authorized(resolver, SCENE_GROUP_ITEM_SCENE_GUID_ALIAS)
                || authorized(resolver, SCENE_GROUP_ITEM_TYPE_ALIAS)
                || authorized(resolver, SCENE_GROUP_ITEM_WEIGHT_ALIAS);
        final List<SceneGroupItemSnapshot> items = new ArrayList<>();
        boolean itemsStructured = rawItems.isPresent() && canReadItemFields;
        int totalItemCount = rawItems.map(Collection::size).orElse(0);
        int skippedItems = 0;
        if (rawItems.isPresent() && canReadItemFields) {
            final Collection<?> rawCollection = rawItems.orElseThrow();
            int count = 0;
            for (final Object item : rawCollection) {
                if (count >= MAX_ITEMS_PER_ENTRY) {
                    skippedItems += rawCollection.size() - count;
                    break;
                }
                count++;
                final Optional<SceneGroupItemSnapshot> parsedItem = extractSceneGroupItem(resolver, item, blendTypes);
                if (parsedItem.isEmpty()) {
                    itemsStructured = false;
                    items.clear();
                    break;
                }
                items.add(parsedItem.orElseThrow());
            }
        }
        return Optional.of(new SceneGroupSnapshot(
                guid, displayName, totalItemCount, List.copyOf(items), itemsStructured, skippedItems));
    }

    private static Optional<SceneGroupItemSnapshot> extractSceneGroupItem(
            final VerifiedMemberResolver resolver, final Object itemObj, final BlendTypeConstants blendTypes) {
        if (itemObj == null) {
            return Optional.empty();
        }
        final Optional<String> sceneGuid = authorized(resolver, SCENE_GROUP_ITEM_SCENE_GUID_ALIAS)
                ? invoke(
                                resolver,
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_SCENE_GUID_ALIAS,
                                itemObj)
                        .flatMap(v -> optionalHostGuid(resolver, v, MAX_ID_LENGTH))
                : Optional.empty();
        final Optional<Object> rawType = authorized(resolver, SCENE_GROUP_ITEM_TYPE_ALIAS)
                ? invoke(
                        resolver,
                        EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_TYPE_ALIAS,
                        itemObj)
                : Optional.empty();
        final Optional<String> weightText = authorized(resolver, SCENE_GROUP_ITEM_WEIGHT_ALIAS)
                ? invoke(
                                resolver,
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_WEIGHT_ALIAS,
                                itemObj)
                        .filter(Number.class::isInstance)
                        .map(Number.class::cast)
                        .map(SwingUndoDecoderSupport::formatNumber)
                : Optional.empty();

        if (sceneGuid.isEmpty() && rawType.isEmpty() && weightText.isEmpty()) {
            return Optional.empty();
        }
        final String blendTypeToken = encodeBlendType(rawType.orElse(null), blendTypes);
        return Optional.of(new SceneGroupItemSnapshot(sceneGuid, blendTypeToken, weightText));
    }

    private static String encodeBlendType(final Object rawType, final BlendTypeConstants blendTypes) {
        if (rawType != null && blendTypes.overwrite() != null && rawType == blendTypes.overwrite()) {
            return HistoryVocabulary.encodeValueToken("SCENE_BLENDING_BLEND_TYPE_OVERWRITE");
        }
        if (rawType != null && blendTypes.additive() != null && rawType == blendTypes.additive()) {
            return HistoryVocabulary.encodeValueToken("SCENE_BLENDING_BLEND_TYPE_ADDITIVE");
        }
        return HistoryVocabulary.encodeValueToken("UNKNOWN");
    }

    private static List<HistoryChange> diffSnapshots(
            final SettingsSnapshot before,
            final SettingsSnapshot after,
            final String beforeSummary,
            final String afterSummary) {
        final List<HistoryChange> changes = new ArrayList<>();
        final String unset = HistoryVocabulary.encodeValueToken("UNSET");

        if (!before.selectedPlaylistGuid().equals(after.selectedPlaylistGuid())) {
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingSelectedPlaylist",
                    boundValue(before.selectedPlaylistGuid().orElse(unset)),
                    boundValue(after.selectedPlaylistGuid().orElse(unset))));
        }
        if (!before.selectedSceneGroupGuid().equals(after.selectedSceneGroupGuid())) {
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingSelectedSceneGroup",
                    boundValue(before.selectedSceneGroupGuid().orElse(unset)),
                    boundValue(after.selectedSceneGroupGuid().orElse(unset))));
        }

        if (before.playlistsStructured() && after.playlistsStructured()) {
            diffPlaylists(before.playlists(), after.playlists(), unset, changes);
        }
        if (before.sceneGroupsStructured() && after.sceneGroupsStructured()) {
            diffSceneGroups(before.sceneGroups(), after.sceneGroups(), unset, changes);
        }

        final int totalSkipped = before.skippedElements() + after.skippedElements();
        if (changes.size() > MAX_CHANGES) {
            final int omitted = changes.size() - (MAX_CHANGES - 1) + totalSkipped;
            final List<HistoryChange> bounded = new ArrayList<>(MAX_CHANGES);
            bounded.addAll(changes.subList(0, MAX_CHANGES - 1));
            bounded.add(HistoryChange.set(
                    0,
                    "sceneBlendingSettings",
                    beforeSummary,
                    HistoryVocabulary.encodeValueToken("SCENE_BLENDING_CHANGES_TRUNCATED", Integer.toString(omitted))));
            return List.copyOf(bounded);
        }
        if (totalSkipped > 0) {
            if (changes.size() < MAX_CHANGES) {
                changes.add(HistoryChange.set(
                        0,
                        "sceneBlendingSettings",
                        beforeSummary,
                        HistoryVocabulary.encodeValueToken(
                                "SCENE_BLENDING_CHANGES_TRUNCATED", Integer.toString(totalSkipped))));
            }
            return List.copyOf(changes);
        }
        if (changes.isEmpty()) {
            return List.of(HistoryChange.set(0, "sceneBlendingSettings", beforeSummary, afterSummary));
        }
        return List.copyOf(changes);
    }

    private static void diffPlaylists(
            final List<PlaylistSnapshot> beforeList,
            final List<PlaylistSnapshot> afterList,
            final String unset,
            final List<HistoryChange> changes) {
        final Map<String, Integer> beforeByGuid = indexByGuid(beforeList, PlaylistSnapshot::guid);
        final Map<String, Integer> afterByGuid = indexByGuid(afterList, PlaylistSnapshot::guid);
        final boolean useGuids = beforeByGuid != null && afterByGuid != null;

        if (useGuids) {
            final Set<String> matchedGuids = new LinkedHashSet<>();
            final boolean sameMembership = beforeByGuid.size() == afterByGuid.size()
                    && beforeByGuid.keySet().equals(afterByGuid.keySet());
            for (int afterIdx = 0; afterIdx < afterList.size(); afterIdx++) {
                final PlaylistSnapshot afterItem = afterList.get(afterIdx);
                final String guid = afterItem.guid().orElseThrow();
                final Integer beforeIdx = beforeByGuid.get(guid);
                if (beforeIdx == null) {
                    changes.add(HistoryChange.set(
                            0,
                            "sceneBlendingPlaylists",
                            unset,
                            encodeBoundedToken(
                                    "SCENE_BLENDING_PLAYLIST_SUMMARY",
                                    afterItem.label(afterIdx),
                                    Integer.toString(afterItem.totalItemCount()))));
                } else {
                    matchedGuids.add(guid);
                    final PlaylistSnapshot beforeItem = beforeList.get(beforeIdx);
                    if (sameMembership && beforeIdx != afterIdx) {
                        changes.add(HistoryChange.set(
                                0,
                                "sceneBlendingPlaylists",
                                encodeBoundedToken(
                                        "SCENE_BLENDING_ORDER_POSITION",
                                        Integer.toString(beforeIdx + 1),
                                        beforeItem.label(beforeIdx)),
                                encodeBoundedToken(
                                        "SCENE_BLENDING_ORDER_POSITION",
                                        Integer.toString(afterIdx + 1),
                                        afterItem.label(afterIdx))));
                    }
                    diffMatchedPlaylist(beforeItem, afterItem, afterIdx, unset, changes);
                }
            }
            for (int beforeIdx = 0; beforeIdx < beforeList.size(); beforeIdx++) {
                final PlaylistSnapshot beforeItem = beforeList.get(beforeIdx);
                final String guid = beforeItem.guid().orElseThrow();
                if (!matchedGuids.contains(guid)) {
                    changes.add(HistoryChange.set(
                            0,
                            "sceneBlendingPlaylists",
                            encodeBoundedToken(
                                    "SCENE_BLENDING_PLAYLIST_SUMMARY",
                                    beforeItem.label(beforeIdx),
                                    Integer.toString(beforeItem.totalItemCount())),
                            unset));
                }
            }
            return;
        }

        final int common = Math.min(beforeList.size(), afterList.size());
        for (int i = 0; i < common; i++) {
            diffMatchedPlaylist(beforeList.get(i), afterList.get(i), i, unset, changes);
        }
        for (int i = common; i < afterList.size(); i++) {
            final PlaylistSnapshot added = afterList.get(i);
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingPlaylists",
                    unset,
                    encodeBoundedToken(
                            "SCENE_BLENDING_PLAYLIST_SUMMARY",
                            added.label(i),
                            Integer.toString(added.totalItemCount()))));
        }
        for (int i = common; i < beforeList.size(); i++) {
            final PlaylistSnapshot removed = beforeList.get(i);
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingPlaylists",
                    encodeBoundedToken(
                            "SCENE_BLENDING_PLAYLIST_SUMMARY",
                            removed.label(i),
                            Integer.toString(removed.totalItemCount())),
                    unset));
        }
    }

    private static void diffMatchedPlaylist(
            final PlaylistSnapshot before,
            final PlaylistSnapshot after,
            final int index,
            final String unset,
            final List<HistoryChange> changes) {
        if (!before.displayName().equals(after.displayName())) {
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingPlaylistName",
                    boundValue(before.displayName().orElse(unset)),
                    boundValue(after.displayName().orElse(unset))));
        }
        final String label = after.label(index);
        if (before.itemsStructured() && after.itemsStructured()) {
            if (!before.itemGuids().equals(after.itemGuids()) || before.totalItemCount() != after.totalItemCount()) {
                final int diffIdx = firstDiffIndex(before.itemGuids(), after.itemGuids());
                changes.add(HistoryChange.set(
                        0,
                        "sceneBlendingPlaylistItems",
                        encodeBoundedToken(
                                "SCENE_BLENDING_ITEM_LIST",
                                label,
                                formatItemSequence(before.itemGuids(), before.totalItemCount(), diffIdx, unset)),
                        encodeBoundedToken(
                                "SCENE_BLENDING_ITEM_LIST",
                                label,
                                formatItemSequence(after.itemGuids(), after.totalItemCount(), diffIdx, unset))));
            }
        } else if (before.totalItemCount() != after.totalItemCount()) {
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingPlaylistItems",
                    encodeBoundedToken(
                            "SCENE_BLENDING_ITEM_LIST",
                            label,
                            HistoryVocabulary.encodeValueToken(
                                    "ITEM_COUNT", Integer.toString(before.totalItemCount()))),
                    encodeBoundedToken(
                            "SCENE_BLENDING_ITEM_LIST",
                            label,
                            HistoryVocabulary.encodeValueToken(
                                    "ITEM_COUNT", Integer.toString(after.totalItemCount())))));
        }
    }

    private static void diffSceneGroups(
            final List<SceneGroupSnapshot> beforeList,
            final List<SceneGroupSnapshot> afterList,
            final String unset,
            final List<HistoryChange> changes) {
        final Map<String, Integer> beforeByGuid = indexByGuid(beforeList, SceneGroupSnapshot::guid);
        final Map<String, Integer> afterByGuid = indexByGuid(afterList, SceneGroupSnapshot::guid);
        final boolean useGuids = beforeByGuid != null && afterByGuid != null;

        if (useGuids) {
            final Set<String> matchedGuids = new LinkedHashSet<>();
            final boolean sameMembership = beforeByGuid.size() == afterByGuid.size()
                    && beforeByGuid.keySet().equals(afterByGuid.keySet());
            for (int afterIdx = 0; afterIdx < afterList.size(); afterIdx++) {
                final SceneGroupSnapshot afterItem = afterList.get(afterIdx);
                final String guid = afterItem.guid().orElseThrow();
                final Integer beforeIdx = beforeByGuid.get(guid);
                if (beforeIdx == null) {
                    changes.add(HistoryChange.set(
                            0,
                            "sceneBlendingSceneGroups",
                            unset,
                            encodeBoundedToken(
                                    "SCENE_BLENDING_SCENE_GROUP_SUMMARY",
                                    afterItem.label(afterIdx),
                                    Integer.toString(afterItem.totalItemCount()))));
                } else {
                    matchedGuids.add(guid);
                    final SceneGroupSnapshot beforeItem = beforeList.get(beforeIdx);
                    if (sameMembership && beforeIdx != afterIdx) {
                        changes.add(HistoryChange.set(
                                0,
                                "sceneBlendingSceneGroups",
                                encodeBoundedToken(
                                        "SCENE_BLENDING_ORDER_POSITION",
                                        Integer.toString(beforeIdx + 1),
                                        beforeItem.label(beforeIdx)),
                                encodeBoundedToken(
                                        "SCENE_BLENDING_ORDER_POSITION",
                                        Integer.toString(afterIdx + 1),
                                        afterItem.label(afterIdx))));
                    }
                    diffMatchedSceneGroup(beforeItem, afterItem, afterIdx, unset, changes);
                }
            }
            for (int beforeIdx = 0; beforeIdx < beforeList.size(); beforeIdx++) {
                final SceneGroupSnapshot beforeItem = beforeList.get(beforeIdx);
                final String guid = beforeItem.guid().orElseThrow();
                if (!matchedGuids.contains(guid)) {
                    changes.add(HistoryChange.set(
                            0,
                            "sceneBlendingSceneGroups",
                            encodeBoundedToken(
                                    "SCENE_BLENDING_SCENE_GROUP_SUMMARY",
                                    beforeItem.label(beforeIdx),
                                    Integer.toString(beforeItem.totalItemCount())),
                            unset));
                }
            }
            return;
        }

        final int common = Math.min(beforeList.size(), afterList.size());
        for (int i = 0; i < common; i++) {
            diffMatchedSceneGroup(beforeList.get(i), afterList.get(i), i, unset, changes);
        }
        for (int i = common; i < afterList.size(); i++) {
            final SceneGroupSnapshot added = afterList.get(i);
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingSceneGroups",
                    unset,
                    encodeBoundedToken(
                            "SCENE_BLENDING_SCENE_GROUP_SUMMARY",
                            added.label(i),
                            Integer.toString(added.totalItemCount()))));
        }
        for (int i = common; i < beforeList.size(); i++) {
            final SceneGroupSnapshot removed = beforeList.get(i);
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingSceneGroups",
                    encodeBoundedToken(
                            "SCENE_BLENDING_SCENE_GROUP_SUMMARY",
                            removed.label(i),
                            Integer.toString(removed.totalItemCount())),
                    unset));
        }
    }

    private static void diffMatchedSceneGroup(
            final SceneGroupSnapshot before,
            final SceneGroupSnapshot after,
            final int index,
            final String unset,
            final List<HistoryChange> changes) {
        if (!before.displayName().equals(after.displayName())) {
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingSceneGroupName",
                    boundValue(before.displayName().orElse(unset)),
                    boundValue(after.displayName().orElse(unset))));
        }
        final String label = after.label(index);
        if (before.itemsStructured() && after.itemsStructured()) {
            final List<String> beforeGuids = sceneGuidsOf(before.items(), unset);
            final List<String> afterGuids = sceneGuidsOf(after.items(), unset);
            final boolean orderOrMembershipChanged =
                    !beforeGuids.equals(afterGuids) || before.totalItemCount() != after.totalItemCount();
            if (orderOrMembershipChanged) {
                final int diffIdx = firstDiffIndex(beforeGuids, afterGuids);
                changes.add(HistoryChange.set(
                        0,
                        "sceneBlendingSceneGroupItems",
                        encodeBoundedToken(
                                "SCENE_BLENDING_ITEM_LIST",
                                label,
                                formatItemSequence(beforeGuids, before.totalItemCount(), diffIdx, unset)),
                        encodeBoundedToken(
                                "SCENE_BLENDING_ITEM_LIST",
                                label,
                                formatItemSequence(afterGuids, after.totalItemCount(), diffIdx, unset))));
            }
            diffSceneGroupItemProperties(before.items(), after.items(), !orderOrMembershipChanged, unset, changes);
        } else if (before.totalItemCount() != after.totalItemCount()) {
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingSceneGroupItems",
                    encodeBoundedToken(
                            "SCENE_BLENDING_ITEM_LIST",
                            label,
                            HistoryVocabulary.encodeValueToken(
                                    "ITEM_COUNT", Integer.toString(before.totalItemCount()))),
                    encodeBoundedToken(
                            "SCENE_BLENDING_ITEM_LIST",
                            label,
                            HistoryVocabulary.encodeValueToken(
                                    "ITEM_COUNT", Integer.toString(after.totalItemCount())))));
        }
    }

    private static void diffSceneGroupItemProperties(
            final List<SceneGroupItemSnapshot> beforeItems,
            final List<SceneGroupItemSnapshot> afterItems,
            final boolean alignedByIndex,
            final String unset,
            final List<HistoryChange> changes) {
        if (alignedByIndex) {
            final int count = Math.min(beforeItems.size(), afterItems.size());
            for (int i = 0; i < count; i++) {
                diffSceneGroupItemPair(beforeItems.get(i), afterItems.get(i), unset, changes);
            }
            return;
        }
        final Map<String, SceneGroupItemSnapshot> uniqueBefore = uniqueItemsBySceneGuid(beforeItems);
        final Map<String, SceneGroupItemSnapshot> uniqueAfter = uniqueItemsBySceneGuid(afterItems);
        for (final Map.Entry<String, SceneGroupItemSnapshot> entry : uniqueAfter.entrySet()) {
            final SceneGroupItemSnapshot beforeItem = uniqueBefore.get(entry.getKey());
            if (beforeItem != null) {
                diffSceneGroupItemPair(beforeItem, entry.getValue(), unset, changes);
            }
        }
    }

    private static void diffSceneGroupItemPair(
            final SceneGroupItemSnapshot beforeItem,
            final SceneGroupItemSnapshot afterItem,
            final String unset,
            final List<HistoryChange> changes) {
        if (!Objects.equals(beforeItem.blendTypeToken(), afterItem.blendTypeToken())) {
            changes.add(HistoryChange.set(
                    0, "sceneBlendingItemBlendType", beforeItem.blendTypeToken(), afterItem.blendTypeToken()));
        }
        if (!beforeItem.weightText().equals(afterItem.weightText())) {
            changes.add(HistoryChange.set(
                    0,
                    "sceneBlendingItemWeight",
                    boundValue(beforeItem.weightText().orElse(unset)),
                    boundValue(afterItem.weightText().orElse(unset))));
        }
    }

    private static Map<String, SceneGroupItemSnapshot> uniqueItemsBySceneGuid(
            final List<SceneGroupItemSnapshot> items) {
        final Map<String, SceneGroupItemSnapshot> unique = new LinkedHashMap<>();
        final Set<String> duplicates = new LinkedHashSet<>();
        for (final SceneGroupItemSnapshot item : items) {
            if (item.sceneGuid().isEmpty()) {
                continue;
            }
            final String guid = item.sceneGuid().orElseThrow();
            if (duplicates.contains(guid)) {
                continue;
            }
            if (unique.putIfAbsent(guid, item) != null) {
                unique.remove(guid);
                duplicates.add(guid);
            }
        }
        return unique;
    }

    private static List<String> sceneGuidsOf(final List<SceneGroupItemSnapshot> items, final String unset) {
        final List<String> guids = new ArrayList<>(items.size());
        for (final SceneGroupItemSnapshot item : items) {
            guids.add(item.sceneGuid().orElse(unset));
        }
        return guids;
    }

    private static <T> Map<String, Integer> indexByGuid(
            final List<T> entries, final java.util.function.Function<T, Optional<String>> guidExtractor) {
        final Map<String, Integer> index = new LinkedHashMap<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            final Optional<String> guid = guidExtractor.apply(entries.get(i));
            if (guid.isEmpty()) {
                return null;
            }
            if (index.putIfAbsent(guid.orElseThrow(), i) != null) {
                return null;
            }
        }
        return index;
    }

    private static int firstDiffIndex(final List<String> left, final List<String> right) {
        final int common = Math.min(left.size(), right.size());
        for (int i = 0; i < common; i++) {
            if (!Objects.equals(left.get(i), right.get(i))) {
                return i;
            }
        }
        return common;
    }

    private static String formatItemSequence(
            final List<String> items, final int totalCount, final int firstDiffIdx, final String unset) {
        if (items.isEmpty() && totalCount == 0) {
            return unset;
        }
        final int start = items.isEmpty() ? 0 : Math.min(Math.max(0, firstDiffIdx), Math.max(0, items.size() - 1));
        final int end = Math.min(items.size(), start + MAX_SEQUENCE_PREVIEW_ITEMS);
        final StringBuilder sb = new StringBuilder(64);
        if (start > 0) {
            sb.append('#').append(start + 1).append(' ');
        }
        for (int i = start; i < end; i++) {
            if (i > start) {
                sb.append(", ");
            }
            sb.append(sanitize(items.get(i), MAX_SEQUENCE_ITEM_LENGTH));
        }
        if (end < totalCount) {
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append("(+").append(totalCount - end).append(')');
        }
        return sb.isEmpty() ? unset : sb.toString();
    }

    private static String encodeBoundedToken(final String tokenName, final String arg1, final String arg2) {
        int limit = MAX_TOKEN_ARG_LENGTH;
        while (limit >= 8) {
            final String encoded =
                    HistoryVocabulary.encodeValueToken(tokenName, sanitize(arg1, limit), sanitize(arg2, limit));
            if (encoded.length() <= MAX_VALUE_LENGTH) {
                return encoded;
            }
            limit /= 2;
        }
        return HistoryVocabulary.encodeValueToken(tokenName, sanitize(arg1, 4), sanitize(arg2, 4));
    }

    private static String boundValue(final String raw) {
        return sanitize(raw, MAX_VALUE_LENGTH);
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
                .map(c -> Integer.toString(((Collection<?>) c).size()));
        final Optional<String> sceneGroups = invoke(
                        resolver, EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS, source)
                .filter(Collection.class::isInstance)
                .map(c -> Integer.toString(((Collection<?>) c).size()));
        if (playlists.isEmpty() && sceneGroups.isEmpty()) {
            return Optional.empty();
        }
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        return Optional.of(HistoryVocabulary.encodeValueToken(
                "SCENE_BLENDING_SETTINGS_SUMMARY", playlists.orElse(unknown), sceneGroups.orElse(unknown)));
    }
}
