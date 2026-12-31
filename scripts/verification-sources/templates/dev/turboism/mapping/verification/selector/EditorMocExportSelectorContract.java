package dev.turboism.mapping.verification.selector;

import dev.turboism.internal.ReviewedVersions;
import java.util.HashSet;
import java.util.Set;

/**
 * Official Editor exporter, reviewed across Cubism Editor 5.0.00 through 5.3.05.
 * Native data remains inside the runtime adapter.
 */
public final class EditorMocExportSelectorContract {
    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "adapter.editor-model.readwrite";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.moc-export.read";
    /** Capability identifier constant {@code DISPLAY_INFO_CAPABILITY_ID}. */
    public static final String DISPLAY_INFO_CAPABILITY_ID = "cubism.editor-model.moc-export.display-info";

    /** Selector alias constant {@code FORMAT_300_ALIAS}. */
    public static final String FORMAT_300_ALIAS = "cubism.editor-model.official-export.format-300";
    /** Selector alias constant {@code FORMAT_330_ALIAS}. */
    public static final String FORMAT_330_ALIAS = "cubism.editor-model.official-export.format-330";
    /** Selector alias constant {@code FORMAT_400_ALIAS}. */
    public static final String FORMAT_400_ALIAS = "cubism.editor-model.official-export.format-400";
    /** Selector alias constant {@code FORMAT_420_ALIAS}. */
    public static final String FORMAT_420_ALIAS = "cubism.editor-model.official-export.format-420";
    /** Selector alias constant {@code FORMAT_500_ALIAS}. */
    public static final String FORMAT_500_ALIAS = "cubism.editor-model.official-export.format-500";
    /** Selector alias constant {@code FORMAT_530_ALIAS}. */
    public static final String FORMAT_530_ALIAS = "cubism.editor-model.official-export.format-530";
    /** Selector alias constant {@code SET_INVISIBLE_ALIAS_ALIAS}. */
    public static final String SET_INVISIBLE_ALIAS_ALIAS = "cubism.editor-model.official-export.set-invisible-alias";
    /** Selector alias constant {@code SET_EXTEND_EDGE_ALIAS}. */
    public static final String SET_EXTEND_EDGE_ALIAS = "cubism.editor-model.official-export.set-extend-edge";

    /** Selector alias constant {@code EXPORTED_MODEL_ALIAS}. */
    public static final String EXPORTED_MODEL_ALIAS = "cubism.editor-model.official-export.exported-model";
    /** Selector alias constant {@code DISPLAY_INFO_CREATE_ALIAS}. */
    public static final String DISPLAY_INFO_CREATE_ALIAS = "cubism.editor-model.official-export.display-info-create";
    /** Selector alias constant {@code DISPLAY_INFO_FORMAT_ALIAS}. */
    public static final String DISPLAY_INFO_FORMAT_ALIAS = "cubism.editor-model.official-export.display-info-format";
    /** Selector alias set {@code DISPLAY_INFO_ALIASES}. */
    public static final Set<String> DISPLAY_INFO_ALIASES =
            Set.of(EXPORTED_MODEL_ALIAS, DISPLAY_INFO_CREATE_ALIAS, DISPLAY_INFO_FORMAT_ALIAS);

    /** Selector alias constant {@code MODEL_JSON_CREATE_ALIAS}. */
    public static final String MODEL_JSON_CREATE_ALIAS = "cubism.editor-model.official-export.model-json-create";
    /** Selector alias constant {@code MODEL_JSON_FORMAT_V3_ALIAS}. */
    public static final String MODEL_JSON_FORMAT_V3_ALIAS = "cubism.editor-model.official-export.model-json-format-v3";
    /** Selector alias constant {@code MODEL_JSON_SET_FORMAT_ALIAS}. */
    public static final String MODEL_JSON_SET_FORMAT_ALIAS =
            "cubism.editor-model.official-export.model-json-set-format";
    /** Selector alias constant {@code MODEL_JSON_SET_MOC_ALIAS}. */
    public static final String MODEL_JSON_SET_MOC_ALIAS = "cubism.editor-model.official-export.model-json-set-moc";
    /** Selector alias constant {@code MODEL_JSON_TEXTURES_ALIAS}. */
    public static final String MODEL_JSON_TEXTURES_ALIAS = "cubism.editor-model.official-export.model-json-textures";
    /** Selector alias constant {@code MODEL_JSON_SET_PHYSICS_ALIAS}. */
    public static final String MODEL_JSON_SET_PHYSICS_ALIAS =
            "cubism.editor-model.official-export.model-json-set-physics";
    /** Selector alias constant {@code MODEL_JSON_SET_DISPLAY_INFO_ALIAS}. */
    public static final String MODEL_JSON_SET_DISPLAY_INFO_ALIAS =
            "cubism.editor-model.official-export.model-json-set-display-info";
    /** Selector alias for setting {@code FileReferences.UserData} on the native {@code .model3.json} builder. */
    public static final String MODEL_JSON_SET_USER_DATA_ALIAS =
            "cubism.editor-model.official-export.model-json-set-user-data";
    /** Selector alias for setting {@code CEffectParameterGroups} on the {@code .model3.json} formatter. */
    public static final String MODEL_JSON_SET_EFFECT_GROUPS_ALIAS =
            "cubism.editor-model.official-export.model-json-set-effect-groups";
    /** Selector alias for setting {@code FileReferences.MotionSync} on the {@code .model3.json} formatter. */
    public static final String MODEL_JSON_SET_MOTION_SYNC_ALIAS =
            "cubism.editor-model.official-export.model-json-set-motion-sync";

    /** Selector alias constant {@code MODEL_JSON_FORMAT_ALIAS}. */
    public static final String MODEL_JSON_FORMAT_ALIAS = "cubism.editor-model.official-export.model-json-format";
    /** Selector alias set {@code MODEL_JSON_ALIASES}. */
    public static final Set<String> MODEL_JSON_ALIASES = Set.of(
            MODEL_JSON_CREATE_ALIAS,
            MODEL_JSON_FORMAT_V3_ALIAS,
            MODEL_JSON_SET_FORMAT_ALIAS,
            MODEL_JSON_SET_MOC_ALIAS,
            MODEL_JSON_TEXTURES_ALIAS,
            MODEL_JSON_SET_PHYSICS_ALIAS,
            MODEL_JSON_SET_DISPLAY_INFO_ALIAS,
            MODEL_JSON_FORMAT_ALIAS);

    /** Selector alias for constructing the native {@code CUserDataJsonParser} formatter. */
    public static final String USER_DATA_JSON_CREATE_ALIAS =
            "cubism.editor-model.official-export.user-data-json-create";
    /** Selector alias for formatting {@code .userdata3.json} from a {@code CModelSource}. */
    public static final String USER_DATA_JSON_FORMAT_ALIAS =
            "cubism.editor-model.official-export.user-data-json-format";
    /** Required selector aliases for native {@code .userdata3.json} export. */
    public static final Set<String> USER_DATA_JSON_ALIASES =
            Set.of(USER_DATA_JSON_CREATE_ALIAS, USER_DATA_JSON_FORMAT_ALIAS, MODEL_JSON_SET_USER_DATA_ALIAS);

    /** Selector alias for reading all ArtMeshes from {@code CModelSource} to derive {@code HitAreas}. */
    public static final String HIT_AREAS_ALL_ART_MESHES_ALIAS = "cubism.editor-model.model-source.all-art-meshes";
    /** Selector alias for reading an ArtMesh object ID when deriving {@code HitAreas}. */
    public static final String HIT_AREAS_OBJECT_ID_ALIAS = "cubism.editor-model.parameter-controllable-source.id";
    /** Selector alias for reading the string value of an ArtMesh ID. */
    public static final String HIT_AREAS_ID_VALUE_ALIAS = "cubism.editor-model.id.value";
    /** Selector alias for reading the display name of a HitArea ArtMesh. */
    public static final String HIT_AREAS_OBJECT_NAME_ALIAS =
            "cubism.editor-model.parameter-controllable-source.name-or-id-string";
    /** Required selector aliases for deriving {@code HitAreas} entries in {@code .model3.json}. */
    public static final Set<String> HIT_AREAS_ALIASES = Set.of(
            HIT_AREAS_ALL_ART_MESHES_ALIAS,
            HIT_AREAS_OBJECT_ID_ALIAS,
            HIT_AREAS_ID_VALUE_ALIAS,
            HIT_AREAS_OBJECT_NAME_ALIAS);

    /** Selector alias for the {@code .motionsync3.json} formatter singleton instance. */
    public static final String MOTION_SYNC_JSON_INSTANCE_ALIAS =
            "cubism.editor-model.official-export.motion-sync-json-instance";
    /** Selector alias for formatting verified MotionSync sources to {@code .motionsync3.json}. */
    public static final String MOTION_SYNC_JSON_FORMAT_ALIAS =
            "cubism.editor-model.official-export.motion-sync-json-format";
    /** Selector aliases required to export {@code .motionsync3.json} and link it in {@code .model3.json}. */
    public static final Set<String> MOTION_SYNC_JSON_ALIASES = Set.of(
            MODEL_JSON_SET_MOTION_SYNC_ALIAS,
            MOTION_SYNC_JSON_INSTANCE_ALIAS,
            MOTION_SYNC_JSON_FORMAT_ALIAS,
            "cubism.editor-model.model-source.motion-sync-setting-source-set",
            "cubism.editor-model.motion-sync-set.verified-sources-for-sdk");

    /** Selector alias constant {@code PHYSICS_SETTINGS_SET_ALIAS}. */
    public static final String PHYSICS_SETTINGS_SET_ALIAS = "cubism.editor-model.official-export.physics-settings-set";
    /** Selector alias constant {@code PHYSICS_VERIFIED_SET_ALIAS}. */
    public static final String PHYSICS_VERIFIED_SET_ALIAS = "cubism.editor-model.official-export.physics-verified-set";
    /** Selector alias constant {@code PHYSICS_JSON_CREATE_ALIAS}. */
    public static final String PHYSICS_JSON_CREATE_ALIAS = "cubism.editor-model.official-export.physics-json-create";
    /** Selector alias constant {@code PHYSICS_JSON_FORMAT_ALIAS}. */
    public static final String PHYSICS_JSON_FORMAT_ALIAS = "cubism.editor-model.official-export.physics-json-format";
    /** Selector alias set {@code PHYSICS_JSON_ALIASES}. */
    public static final Set<String> PHYSICS_JSON_ALIASES = Set.of(
            PHYSICS_SETTINGS_SET_ALIAS,
            PHYSICS_VERIFIED_SET_ALIAS,
            PHYSICS_JSON_CREATE_ALIAS,
            PHYSICS_JSON_FORMAT_ALIAS);

    /** Selector alias for downscaling an exported texture image via {@code CWritableImage.createReduced(int, int)}. */
    public static final String WRITABLE_IMAGE_CREATE_REDUCED_ALIAS =
            "cubism.editor-model.writable-image.create-reduced";
    /** Selector alias for releasing a newly allocated reduced {@code CWritableImage}. */
    public static final String WRITABLE_IMAGE_FLUSH_ALIAS = "cubism.editor-model.writable-image.flush";
    /** Selector aliases required when {@code textureScale > 1} is requested. */
    public static final Set<String> TEXTURE_SCALE_ALIASES =
            Set.of(WRITABLE_IMAGE_CREATE_REDUCED_ALIAS, WRITABLE_IMAGE_FLUSH_ALIAS);

    /** Selector alias for {@code CMocExportType.SDK}. */
    public static final String EXPORT_TYPE_SDK_ALIAS = "cubism.editor-model.official-export.export-type-sdk";
    /** Selector alias for {@code CMocExportType.NIZIMA}. */
    public static final String EXPORT_TYPE_NIZIMA_ALIAS = "cubism.editor-model.official-export.export-type-nizima";
    /** Selector aliases for official {@code CMocExportType} constants. */
    public static final Set<String> EXPORT_TYPE_ALIASES = Set.of(EXPORT_TYPE_SDK_ALIAS, EXPORT_TYPE_NIZIMA_ALIAS);

    /** Selector alias for {@code CModelExportSettingDialogData.getExportType()}. */
    public static final String DIALOG_DATA_GET_EXPORT_TYPE_ALIAS =
            "cubism.editor-model.official-export.dialog-data-get-export-type";
    /** Selector alias for {@code CModelExportSettingDialogData.setExportType(CMocExportType)}. */
    public static final String DIALOG_DATA_SET_EXPORT_TYPE_ALIAS =
            "cubism.editor-model.official-export.dialog-data-set-export-type";
    /** Selector alias for {@code CModelExportSettingDialogData.getExportNizimaModelName()}. */
    public static final String DIALOG_DATA_GET_NIZIMA_MODEL_NAME_ALIAS =
            "cubism.editor-model.official-export.dialog-data-get-nizima-model-name";
    /** Selector alias for {@code CModelExportSettingDialogData.setExportNizimaModelName(String)}. */
    public static final String DIALOG_DATA_SET_NIZIMA_MODEL_NAME_ALIAS =
            "cubism.editor-model.official-export.dialog-data-set-nizima-model-name";
    /** Selector alias for {@code CModelExportSettingDialogData.getExportNizimaPreviewTextureScale()}. */
    public static final String DIALOG_DATA_GET_NIZIMA_PREVIEW_TEXTURE_SCALE_ALIAS =
            "cubism.editor-model.official-export.dialog-data-get-nizima-preview-texture-scale";
    /** Selector alias for {@code CModelExportSettingDialogData.setExportNizimaPreviewTextureScale(int)}. */
    public static final String DIALOG_DATA_SET_NIZIMA_PREVIEW_TEXTURE_SCALE_ALIAS =
            "cubism.editor-model.official-export.dialog-data-set-nizima-preview-texture-scale";
    /** Selector alias for {@code CModelSource.getDocument()}. */
    public static final String MODEL_SOURCE_DOCUMENT_ALIAS =
            "cubism.editor-model.official-export.model-source-document";
    /** Selector alias for {@code CModelingDocument.getFile()}. */
    public static final String MODELING_DOCUMENT_FILE_ALIAS =
            "cubism.editor-model.official-export.modeling-document-file";
    /** Selector aliases required for native {@code NIZIMA} dual-resolution three-bundle export. */
    public static final Set<String> NIZIMA_EXPORT_ALIASES = Set.of(
            EXPORT_TYPE_NIZIMA_ALIAS,
            DIALOG_DATA_GET_EXPORT_TYPE_ALIAS,
            DIALOG_DATA_SET_EXPORT_TYPE_ALIAS,
            DIALOG_DATA_GET_NIZIMA_MODEL_NAME_ALIAS,
            DIALOG_DATA_SET_NIZIMA_MODEL_NAME_ALIAS,
            DIALOG_DATA_GET_NIZIMA_PREVIEW_TEXTURE_SCALE_ALIAS,
            DIALOG_DATA_SET_NIZIMA_PREVIEW_TEXTURE_SCALE_ALIAS,
            MODEL_SOURCE_DOCUMENT_ALIAS,
            MODELING_DOCUMENT_FILE_ALIAS);

    /** Selector alias for {@code CModelSource.getModelViewerSetting()}. */
    public static final String MODEL_VIEWER_SETTING_ALIAS = "cubism.editor-model.official-export.model-viewer-setting";
    /** Selector alias for {@code ModelViewerSetting.getTrackCursorSettingList()}. */
    public static final String TRACK_CURSOR_SETTINGS_ALIAS =
            "cubism.editor-model.official-export.track-cursor-settings";
    /** Selector alias for {@code TrackCursorSetting.getGuid()}. */
    public static final String TRACK_CURSOR_GUID_ALIAS = "cubism.editor-model.official-export.track-cursor-guid";
    /** Selector alias for {@code TrackCursorSetting.getValue()}. */
    public static final String TRACK_CURSOR_VALUE_ALIAS = "cubism.editor-model.official-export.track-cursor-value";
    /** Selector alias for {@code TrackCursorSetting.getWeight()}. */
    public static final String TRACK_CURSOR_WEIGHT_ALIAS = "cubism.editor-model.official-export.track-cursor-weight";
    /** Selector alias for {@code CModelSource.getParameterSourceSet()}. */
    public static final String PARAMETER_SOURCE_SET_ALIAS = "cubism.editor-model.model-source.parameter-source-set";
    /** Selector alias for {@code CParameterSourceSet.get(CParameterGuid)}. */
    public static final String PARAMETER_SOURCE_SET_GET_ALIAS = "cubism.editor-model.parameter-source-set.get";
    /** Selector alias for {@code CParameterSource.getId()}. */
    public static final String PARAMETER_SOURCE_ID_ALIAS = "cubism.editor-model.parameter-source.id";
    /** Selector aliases required to export {@code .ctc3.json} cursor-tracking metadata. */
    public static final Set<String> TRACK_CURSOR_JSON_ALIASES = Set.of(
            MODEL_VIEWER_SETTING_ALIAS,
            TRACK_CURSOR_SETTINGS_ALIAS,
            TRACK_CURSOR_GUID_ALIAS,
            TRACK_CURSOR_VALUE_ALIAS,
            TRACK_CURSOR_WEIGHT_ALIAS,
            PARAMETER_SOURCE_SET_ALIAS,
            PARAMETER_SOURCE_SET_GET_ALIAS,
            PARAMETER_SOURCE_ID_ALIAS,
            HIT_AREAS_ID_VALUE_ALIAS);

    /**
     * All reviewed Cubism 5.x generations supporting official MOC export.
     *
     * <p>Version-specific capabilities are gated per host:
     * {@code CMocExportSetting.setEnableExtendEdgeColor} is present from {@code 5.0.03} on;
     * {@code CMocExportFormat.V5_03_00} and {@code CMocExportSetting.setExportInvisibleAlias}
     * are present from {@code 5.3.00} on; ArtMesh display info, UserData, HitAreas, texture scaling,
     * export type, and cursor tracking export are verified across all reviewed releases from {@code 5.0.00} on.</p>
     */
    public static final Set<String> SUPPORTED_CUBISM_VERSIONS = ReviewedVersions.since("5.0.00");

    /** Base official-export aliases present on every reviewed Cubism 5.0.00+ host. */
    public static final Set<String> BASE_ALIASES = Set.of(
            "cubism.editor-model.official-export.exporter-create",
            "cubism.editor-model.official-export.settings-create",
            "cubism.editor-model.official-export.exporter-settings",
            "cubism.editor-model.official-export.export",
            FORMAT_300_ALIAS,
            FORMAT_330_ALIAS,
            FORMAT_400_ALIAS,
            FORMAT_420_ALIAS,
            FORMAT_500_ALIAS,
            "cubism.editor-model.official-export.set-format",
            "cubism.editor-model.official-export.set-origin-x",
            "cubism.editor-model.official-export.set-origin-y",
            "cubism.editor-model.official-export.set-pixels-per-unit",
            "cubism.editor-model.official-export.set-invisible-part",
            "cubism.editor-model.official-export.set-sketch-part",
            "cubism.editor-model.official-export.set-invisible-mesh",
            "cubism.editor-model.official-export.moc-bytes",
            "cubism.editor-model.official-export.texture-images");

    /** Version-specific aliases added in 5.0.03+ ({@code extendEdgeColors}). */
    public static final Set<String> EXTEND_EDGE_ALIASES = Set.of(SET_EXTEND_EDGE_ALIAS);

    /** Version-specific aliases added in 5.3.00+ ({@code V5_03_00}, {@code includeInvisibleAliases}). */
    public static final Set<String> V530_ALIASES = Set.of(FORMAT_530_ALIAS, SET_INVISIBLE_ALIAS_ALIAS);

    /** Full set of official-export aliases available on 5.3.00+ hosts (retained for manifest compatibility). */
    public static final Set<String> NEW_ALIASES;

    static {
        final var aliases = new HashSet<>(BASE_ALIASES);
        aliases.addAll(EXTEND_EDGE_ALIASES);
        aliases.addAll(V530_ALIASES);
        aliases.addAll(DISPLAY_INFO_ALIASES);
        aliases.addAll(MODEL_JSON_ALIASES);
        aliases.addAll(USER_DATA_JSON_ALIASES);
        aliases.addAll(PHYSICS_JSON_ALIASES);
        aliases.addAll(MOTION_SYNC_JSON_ALIASES);
        aliases.addAll(TEXTURE_SCALE_ALIASES);
        aliases.addAll(EXPORT_TYPE_ALIASES);
        aliases.addAll(NIZIMA_EXPORT_ALIASES);
        aliases.addAll(TRACK_CURSOR_JSON_ALIASES);
        NEW_ALIASES = Set.copyOf(aliases);
    }

    /** Aliases required on every supported host (5.0.00+) before official MOC export is authorized. */
    public static final Set<String> REQUIRED_ALIASES;

    static {
        final var aliases = new HashSet<>(BASE_ALIASES);
        aliases.addAll(Set.of(
                "cubism.editor-model.model-source.current-instance",
                "cubism.editor-model.model-source.model-instances",
                "cubism.texture-atlas.model-source.texture-manager",
                "cubism.texture-atlas.texture-manager.atlases",
                "cubism.editor-model.image-resource.image",
                "cubism.editor-model.image-resource.width",
                "cubism.editor-model.image-resource.height",
                "cubism.editor-model.writable-image.j-buffered-image"));
        REQUIRED_ALIASES = Set.copyOf(aliases);
    }

    private EditorMocExportSelectorContract() {}
}
