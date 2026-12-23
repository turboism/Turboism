package dev.turboism.mapping.verification.selector;

import dev.turboism.internal.ReviewedVersions;
import java.util.HashSet;
import java.util.Set;

/**
 * Official Editor exporter, reviewed across Cubism Editor 5.0.00 through 5.3.05.
 * Native data remains inside the runtime adapter.
 */
public final class EditorMocExportSelectorContract {
    public static final String ADAPTER_SLICE_ID = "adapter.editor-model.readwrite";
    public static final String CAPABILITY_ID = "cubism.editor-model.moc-export.read";
    public static final String DISPLAY_INFO_CAPABILITY_ID = "cubism.editor-model.moc-export.display-info";

    public static final String FORMAT_300_ALIAS = "cubism.editor-model.official-export.format-300";
    public static final String FORMAT_330_ALIAS = "cubism.editor-model.official-export.format-330";
    public static final String FORMAT_400_ALIAS = "cubism.editor-model.official-export.format-400";
    public static final String FORMAT_420_ALIAS = "cubism.editor-model.official-export.format-420";
    public static final String FORMAT_500_ALIAS = "cubism.editor-model.official-export.format-500";
    public static final String FORMAT_530_ALIAS = "cubism.editor-model.official-export.format-530";
    public static final String SET_INVISIBLE_ALIAS_ALIAS = "cubism.editor-model.official-export.set-invisible-alias";
    public static final String SET_EXTEND_EDGE_ALIAS = "cubism.editor-model.official-export.set-extend-edge";

    public static final String EXPORTED_MODEL_ALIAS = "cubism.editor-model.official-export.exported-model";
    public static final String DISPLAY_INFO_CREATE_ALIAS = "cubism.editor-model.official-export.display-info-create";
    public static final String DISPLAY_INFO_FORMAT_ALIAS = "cubism.editor-model.official-export.display-info-format";
    public static final Set<String> DISPLAY_INFO_ALIASES =
        Set.of(EXPORTED_MODEL_ALIAS, DISPLAY_INFO_CREATE_ALIAS, DISPLAY_INFO_FORMAT_ALIAS);

    public static final String MODEL_JSON_CREATE_ALIAS = "cubism.editor-model.official-export.model-json-create";
    public static final String MODEL_JSON_FORMAT_V3_ALIAS = "cubism.editor-model.official-export.model-json-format-v3";
    public static final String MODEL_JSON_SET_FORMAT_ALIAS = "cubism.editor-model.official-export.model-json-set-format";
    public static final String MODEL_JSON_SET_MOC_ALIAS = "cubism.editor-model.official-export.model-json-set-moc";
    public static final String MODEL_JSON_TEXTURES_ALIAS = "cubism.editor-model.official-export.model-json-textures";
    public static final String MODEL_JSON_SET_PHYSICS_ALIAS = "cubism.editor-model.official-export.model-json-set-physics";
    public static final String MODEL_JSON_SET_DISPLAY_INFO_ALIAS =
        "cubism.editor-model.official-export.model-json-set-display-info";
    /** Selector alias for setting {@code CEffectParameterGroups} on the {@code .model3.json} formatter. */
    public static final String MODEL_JSON_SET_EFFECT_GROUPS_ALIAS =
        "cubism.editor-model.official-export.model-json-set-effect-groups";
    /** Selector alias for setting {@code FileReferences.MotionSync} on the {@code .model3.json} formatter. */
    public static final String MODEL_JSON_SET_MOTION_SYNC_ALIAS =
        "cubism.editor-model.official-export.model-json-set-motion-sync";
    public static final String MODEL_JSON_FORMAT_ALIAS = "cubism.editor-model.official-export.model-json-format";
    public static final Set<String> MODEL_JSON_ALIASES = Set.of(
        MODEL_JSON_CREATE_ALIAS,
        MODEL_JSON_FORMAT_V3_ALIAS,
        MODEL_JSON_SET_FORMAT_ALIAS,
        MODEL_JSON_SET_MOC_ALIAS,
        MODEL_JSON_TEXTURES_ALIAS,
        MODEL_JSON_SET_PHYSICS_ALIAS,
        MODEL_JSON_SET_DISPLAY_INFO_ALIAS,
        MODEL_JSON_FORMAT_ALIAS
    );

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
        "cubism.editor-model.motion-sync-set.verified-sources-for-sdk"
    );

    public static final String PHYSICS_SETTINGS_SET_ALIAS = "cubism.editor-model.official-export.physics-settings-set";
    public static final String PHYSICS_VERIFIED_SET_ALIAS = "cubism.editor-model.official-export.physics-verified-set";
    public static final String PHYSICS_JSON_CREATE_ALIAS = "cubism.editor-model.official-export.physics-json-create";
    public static final String PHYSICS_JSON_FORMAT_ALIAS = "cubism.editor-model.official-export.physics-json-format";
    public static final Set<String> PHYSICS_JSON_ALIASES = Set.of(
        PHYSICS_SETTINGS_SET_ALIAS,
        PHYSICS_VERIFIED_SET_ALIAS,
        PHYSICS_JSON_CREATE_ALIAS,
        PHYSICS_JSON_FORMAT_ALIAS
    );

    /**
     * All reviewed Cubism 5.x generations supporting official MOC export.
     *
     * <p>Version-specific capabilities are gated per host:
     * {@code CMocExportSetting.setEnableExtendEdgeColor} is present from {@code 5.0.03} on;
     * {@code CMocExportFormat.V5_03_00} and {@code CMocExportSetting.setExportInvisibleAlias}
     * are present from {@code 5.3.00} on; ArtMesh display info export is verified across
     * all reviewed releases from {@code 5.0.00} on.</p>
     */
    public static final Set<String> SUPPORTED_CUBISM_VERSIONS =
        ReviewedVersions.since("5.0.00");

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
        "cubism.editor-model.official-export.texture-images"
    );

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
        aliases.addAll(PHYSICS_JSON_ALIASES);
        aliases.addAll(MOTION_SYNC_JSON_ALIASES);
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
            "cubism.editor-model.writable-image.j-buffered-image"
        ));
        REQUIRED_ALIASES = Set.copyOf(aliases);
    }

    private EditorMocExportSelectorContract() { }
}
