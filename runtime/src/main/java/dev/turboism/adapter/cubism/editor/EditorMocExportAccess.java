package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncJsonAccess;
import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.adapter.cubism.optimization.export.MocBinaryWriterSupport;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Official exporter boundary. No native objects or borrowed texture arrays escape. */
public final class EditorMocExportAccess {
    private static final String INSTANCES = "cubism.editor-model.model-source.model-instances";
    private static final String CURRENT = "cubism.editor-model.model-source.current-instance";
    private static final String MANAGER = "cubism.texture-atlas.model-source.texture-manager";
    private static final String ATLASES = "cubism.texture-atlas.texture-manager.atlases";
    private static final String FORMAT_300 = "cubism.editor-model.official-export.format-300";
    private static final String FORMAT_330 = "cubism.editor-model.official-export.format-330";
    private static final String FORMAT_400 = "cubism.editor-model.official-export.format-400";
    private static final String FORMAT_420 = "cubism.editor-model.official-export.format-420";
    private static final String FORMAT_500 = "cubism.editor-model.official-export.format-500";
    private static final String FORMAT_530 = "cubism.editor-model.official-export.format-530";
    private static final String SET_INVISIBLE_ALIAS = "cubism.editor-model.official-export.set-invisible-alias";
    private static final String SET_EXTEND_EDGE = "cubism.editor-model.official-export.set-extend-edge";
    private static final String EXPORTED_MODEL = "cubism.editor-model.official-export.exported-model";
    private static final String DISPLAY_INFO_CREATE = "cubism.editor-model.official-export.display-info-create";
    private static final String DISPLAY_INFO_FORMAT = "cubism.editor-model.official-export.display-info-format";
    private static final String MODEL_JSON_CREATE = "cubism.editor-model.official-export.model-json-create";
    private static final String MODEL_JSON_FORMAT_V3 = "cubism.editor-model.official-export.model-json-format-v3";
    private static final String MODEL_JSON_SET_FORMAT = "cubism.editor-model.official-export.model-json-set-format";
    private static final String MODEL_JSON_SET_MOC = "cubism.editor-model.official-export.model-json-set-moc";
    private static final String MODEL_JSON_TEXTURES = "cubism.editor-model.official-export.model-json-textures";
    private static final String MODEL_JSON_SET_PHYSICS = "cubism.editor-model.official-export.model-json-set-physics";
    private static final String MODEL_JSON_SET_DISPLAY_INFO =
            "cubism.editor-model.official-export.model-json-set-display-info";
    private static final String MODEL_JSON_SET_USER_DATA =
            "cubism.editor-model.official-export.model-json-set-user-data";
    private static final String MODEL_JSON_SET_EFFECT_GROUPS =
            "cubism.editor-model.official-export.model-json-set-effect-groups";
    private static final String MODEL_JSON_SET_MOTION_SYNC =
            "cubism.editor-model.official-export.model-json-set-motion-sync";
    private static final String MODEL_JSON_FORMAT = "cubism.editor-model.official-export.model-json-format";
    private static final String MODEL_INFO = "cubism.editor-model.model-source.model-info";
    private static final String EFFECT_PARAMETER_GROUPS = "cubism.editor-model.model-info.effect-parameter-groups";
    private static final String USER_DATA_JSON_CREATE = "cubism.editor-model.official-export.user-data-json-create";
    private static final String USER_DATA_JSON_FORMAT = "cubism.editor-model.official-export.user-data-json-format";
    private static final String HIT_AREAS_ALL_ART_MESHES =
            EditorMocExportSelectorContract.HIT_AREAS_ALL_ART_MESHES_ALIAS;
    private static final String HIT_AREAS_OBJECT_ID = EditorMocExportSelectorContract.HIT_AREAS_OBJECT_ID_ALIAS;
    private static final String HIT_AREAS_ID_VALUE = EditorMocExportSelectorContract.HIT_AREAS_ID_VALUE_ALIAS;
    private static final String HIT_AREAS_OBJECT_NAME = EditorMocExportSelectorContract.HIT_AREAS_OBJECT_NAME_ALIAS;
    private static final String PHYSICS_SETTINGS_SET = "cubism.editor-model.official-export.physics-settings-set";
    private static final String PHYSICS_VERIFIED_SET = "cubism.editor-model.official-export.physics-verified-set";
    private static final String PHYSICS_JSON_CREATE = "cubism.editor-model.official-export.physics-json-create";
    private static final String PHYSICS_JSON_FORMAT = "cubism.editor-model.official-export.physics-json-format";
    private static final String MOTION_SYNC_SETTINGS_SET =
            "cubism.editor-model.model-source.motion-sync-setting-source-set";
    private static final String MOTION_SYNC_VERIFIED_SOURCES =
            "cubism.editor-model.motion-sync-set.verified-sources-for-sdk";
    private static final String MOTION_SYNC_JSON_INSTANCE =
            "cubism.editor-model.official-export.motion-sync-json-instance";
    private static final String MOTION_SYNC_JSON_FORMAT = "cubism.editor-model.official-export.motion-sync-json-format";
    private static final String WRITABLE_IMAGE_CREATE_REDUCED = "cubism.editor-model.writable-image.create-reduced";
    private static final String WRITABLE_IMAGE_FLUSH = "cubism.editor-model.writable-image.flush";
    private static final String EXPORT_TYPE_SDK = "cubism.editor-model.official-export.export-type-sdk";
    private static final String EXPORT_TYPE_NIZIMA = "cubism.editor-model.official-export.export-type-nizima";
    private static final String MODEL_VIEWER_SETTING = "cubism.editor-model.official-export.model-viewer-setting";
    private static final String TRACK_CURSOR_SETTINGS = "cubism.editor-model.official-export.track-cursor-settings";
    private static final String TRACK_CURSOR_GUID = "cubism.editor-model.official-export.track-cursor-guid";
    private static final String TRACK_CURSOR_VALUE = "cubism.editor-model.official-export.track-cursor-value";
    private static final String TRACK_CURSOR_WEIGHT = "cubism.editor-model.official-export.track-cursor-weight";
    private static final String PARAMETER_SOURCE_SET = EditorMocExportSelectorContract.PARAMETER_SOURCE_SET_ALIAS;
    private static final String PARAMETER_SOURCE_SET_GET =
            EditorMocExportSelectorContract.PARAMETER_SOURCE_SET_GET_ALIAS;
    private static final String PARAMETER_SOURCE_ID = EditorMocExportSelectorContract.PARAMETER_SOURCE_ID_ALIAS;
    private static final boolean PRETTY_PRINT_DISPLAY_INFO = true;
    private static final boolean PRETTY_PRINT_MODEL_JSON = true;
    private static final boolean PRETTY_PRINT_USER_DATA = true;
    private static final String HIT_AREA_TOKEN = "HitArea";
    private static final int MAX_HIT_AREAS = 256;

    private final VerifiedMemberResolver resolver;
    private final EditorModelGuard modelGuard;

    /**
     * Creates an exporter access using a no-op model currency guard.
     *
     * @param resolver the resolver
     */
    public EditorMocExportAccess(final VerifiedMemberResolver resolver) {
        this(resolver, (id, model) -> {});
    }

    /**
     * Creates an exporter access using the given verified resolver and model currency guard.
     *
     * @param resolver the resolver
     * @param modelGuard the model guard
     */
    public EditorMocExportAccess(final VerifiedMemberResolver resolver, final EditorModelGuard modelGuard) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
    }

    /**
     * Runs Cubism Editor's official MOC3 exporter on the EDT and returns an owned, bounded bundle.
     *
     * @param identity logical model identity used to name bundle companion files
     * @param source host {@code CModelSource} instance
     * @param model host {@code CModel} instance
     * @param settings target format, export toggles, and companion JSON inclusion flags
     * @return owned MOC3 binary, texture images, and requested companion JSON payloads
     */
    public CubismMocExport exportMoc(
            final String identity, final Object source, final Object model, final CubismMocExportSettings settings) {
        return exportMoc(identity, null, source, model, settings);
    }

    /**
     * Runs Cubism Editor's official MOC3 exporter on the EDT and returns an owned, bounded bundle,
     * binding {@code FileReferences.Moc} to {@code mocFileName} when non-null.
     *
     * @param identity logical model identity used for model currency verification and sidecar naming
     * @param mocFileName optional exact target {@code .moc3} leaf filename for {@code FileReferences.Moc};
     *     when {@code null}, defaults to {@code <sanitizedIdentity>.moc3}
     * @param source host {@code CModelSource} instance
     * @param model host {@code CModel} instance
     * @param settings target format, export toggles, and companion JSON inclusion flags
     * @return owned MOC3 binary, texture images, and requested companion JSON payloads
     */
    public CubismMocExport exportMoc(
            final String identity,
            final String mocFileName,
            final Object source,
            final Object model,
            final CubismMocExportSettings settings) {
        Objects.requireNonNull(settings, "settings");
        if (EditorMocExportSelectorContract.SUPPORTED_CUBISM_VERSIONS.stream().noneMatch(resolver::isExactCubismVersion)
                || !resolver.authorizesFeature(
                        EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official MOC export is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        final CubismMocFormat resolvedFormat = resolveFormat(settings);
        final String formatAlias = formatAlias(resolvedFormat);
        if (!resolver.hasAlias(formatAlias)) {
            throw new UnsupportedOperationException("Official MOC format " + resolvedFormat
                    + " is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (settings.includeInvisibleAliases() && !resolver.hasAlias(SET_INVISIBLE_ALIAS)) {
            throw new UnsupportedOperationException(
                    "Official includeInvisibleAliases export option is unavailable on Cubism "
                            + resolver.cubismVersion() + ".");
        }
        if (settings.extendEdgeColors() && !resolver.hasAlias(SET_EXTEND_EDGE)) {
            throw new UnsupportedOperationException("Official extendEdgeColors export option is unavailable on Cubism "
                    + resolver.cubismVersion() + ".");
        }
        if (settings.includeArtMeshDisplayInfo()) {
            if (!resolver.authorizesFeature(
                    EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                    EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID,
                    EditorMocExportSelectorContract.DISPLAY_INFO_ALIASES)) {
                throw new UnsupportedOperationException(
                        "Official ArtMesh display information export is unavailable on Cubism "
                                + resolver.cubismVersion() + ".");
            }
            if (!settings.includeArtMeshNamesInDisplayInfo() && !supportsArtMeshNameToggle()) {
                throw new UnsupportedOperationException(
                        "Official includeArtMeshNamesInDisplayInfo=false export option is unavailable on Cubism "
                                + resolver.cubismVersion() + ".");
            }
        }
        if (settings.textureScale() > 1 && !hasAllAliases(EditorMocExportSelectorContract.TEXTURE_SCALE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official textureScale export option is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (settings.exportType().isPresent()
                && !resolver.hasAlias(exportTypeAlias(settings.exportType().get()))) {
            throw new UnsupportedOperationException("Official exportType "
                    + settings.exportType().get() + " is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (settings.includeModelJson() && !hasAllAliases(EditorMocExportSelectorContract.MODEL_JSON_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official .model3.json export is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (settings.includePhysicsJson() && !hasAllAliases(EditorMocExportSelectorContract.PHYSICS_JSON_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official .physics3.json export is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (settings.includeMotionSyncJson()
                && !hasAllAliases(EditorMocExportSelectorContract.MOTION_SYNC_JSON_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official .motionsync3.json export is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (settings.includeUserDataJson() && !hasAllAliases(EditorMocExportSelectorContract.USER_DATA_JSON_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official .userdata3.json export is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (settings.includeTrackCursorJson()
                && !hasAllAliases(EditorMocExportSelectorContract.TRACK_CURSOR_JSON_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official .ctc3.json export is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (settings.includeHitAreas() && !hasAllAliases(EditorMocExportSelectorContract.HIT_AREAS_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official HitAreas export is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        return EditorHostThread.dispatch(
                "Cubism official MOC export",
                () -> exportOnEdt(identity, mocFileName, source, model, settings, formatAlias));
    }

    private CubismMocFormat resolveFormat(final CubismMocExportSettings settings) {
        if (settings.targetFormat().isPresent()) {
            return settings.targetFormat().get();
        }
        if (resolver.hasAlias(FORMAT_530)) {
            return CubismMocFormat.V5_03_00;
        }
        return CubismMocFormat.V5_00_00;
    }

    private static String formatAlias(final CubismMocFormat format) {
        return switch (format) {
            case V3_00_00 -> FORMAT_300;
            case V3_03_00 -> FORMAT_330;
            case V4_00_00 -> FORMAT_400;
            case V4_02_00 -> FORMAT_420;
            case V5_00_00 -> FORMAT_500;
            case V5_03_00 -> FORMAT_530;
        };
    }

    private static String exportTypeAlias(final CubismMocExportType exportType) {
        return switch (exportType) {
            case SDK -> EXPORT_TYPE_SDK;
            case NIZIMA -> EXPORT_TYPE_NIZIMA;
        };
    }

    private boolean supportsArtMeshNameToggle() {
        final String formatDescriptor =
                resolver.verifiedSelector(DISPLAY_INFO_FORMAT).descriptor();
        return formatDescriptor != null && formatDescriptor.contains(";ZZ)");
    }

    private boolean hasAllAliases(final java.util.Set<String> aliases) {
        for (String alias : aliases) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    private Optional<String> displayInfo(final Object result, final CubismMocExportSettings settings) {
        if (!settings.includeArtMeshDisplayInfo()) {
            return Optional.empty();
        }
        // The exporter copy supplies the IDs and names that match the exported MOC.
        final var exportedModelSelector = resolver.verifiedSelector(EXPORTED_MODEL);
        final Object exportedModel =
                exportedModelSelector.kind() == dev.turboism.mapping.verification.StaticSelector.Kind.FIELD
                        ? resolver.readField(EXPORTED_MODEL, result)
                        : resolver.invoke(EXPORTED_MODEL, result);
        final Object formatter = resolver.construct(DISPLAY_INFO_CREATE);
        final Object value = supportsArtMeshNameToggle()
                ? resolver.invoke(
                        DISPLAY_INFO_FORMAT,
                        formatter,
                        exportedModel,
                        settings.includeArtMeshNamesInDisplayInfo(),
                        PRETTY_PRINT_DISPLAY_INFO)
                : resolver.invoke(DISPLAY_INFO_FORMAT, formatter, exportedModel, PRETTY_PRINT_DISPLAY_INFO);
        if (!(value instanceof String json)) {
            throw new IllegalStateException("Official exporter returned no display information.");
        }
        return Optional.of(json);
    }

    private Optional<String> physicsJson(final Object source, final CubismMocExportSettings settings) {
        if (!settings.includePhysicsJson()) {
            return Optional.empty();
        }
        final Object physicsSet = resolver.invoke(PHYSICS_SETTINGS_SET, source);
        if (physicsSet == null) {
            return Optional.empty();
        }
        final Object verified = resolver.invoke(PHYSICS_VERIFIED_SET, physicsSet, source, settings.ignorePhysicsFps());
        if (verified == null) {
            return Optional.empty();
        }
        final Object formatter = resolver.construct(PHYSICS_JSON_CREATE);
        final Object value = resolver.invoke(PHYSICS_JSON_FORMAT, formatter, source, verified);
        if (!(value instanceof String json) || json.isBlank()) {
            return Optional.empty();
        }
        if (json.length() > CubismMocExport.MAX_PHYSICS_JSON_CHARS) {
            throw new IllegalStateException("Official exporter returned oversized physics JSON.");
        }
        return Optional.of(json);
    }

    private Optional<String> motionSyncJson(final Object source, final CubismMocExportSettings settings) {
        if (!settings.includeMotionSyncJson()) {
            return Optional.empty();
        }
        final Object settingSet = resolver.invoke(MOTION_SYNC_SETTINGS_SET, source);
        if (settingSet == null) {
            return Optional.empty();
        }
        final Object rawVerified = resolver.invoke(MOTION_SYNC_VERIFIED_SOURCES, settingSet);
        if (!(rawVerified instanceof List<?> verified) || verified.isEmpty()) {
            return Optional.empty();
        }
        final Object formatter = resolver.readStaticField(MOTION_SYNC_JSON_INSTANCE);
        final Object value = resolver.invoke(MOTION_SYNC_JSON_FORMAT, formatter, verified);
        return NativeMotionSyncJsonAccess.validateFormattedMotionSyncJson(value);
    }

    private Optional<String> userDataJson(final Object source, final CubismMocExportSettings settings) {
        if (!settings.includeUserDataJson()) {
            return Optional.empty();
        }
        final Object formatter = resolver.construct(USER_DATA_JSON_CREATE);
        final Object value = resolver.invoke(USER_DATA_JSON_FORMAT, formatter, source, PRETTY_PRINT_USER_DATA);
        if (!(value instanceof String json) || json.isBlank()) {
            return Optional.empty();
        }
        if (json.length() > CubismMocExport.MAX_USER_DATA_JSON_CHARS) {
            throw new IllegalStateException("Official exporter returned oversized user data JSON.");
        }
        return Optional.of(json);
    }

    private List<Map<String, String>> hitAreas(final Object source, final CubismMocExportSettings settings) {
        if (!settings.includeModelJson() || !settings.includeHitAreas()) {
            return List.of();
        }
        final Object rawMeshes = resolver.invoke(HIT_AREAS_ALL_ART_MESHES, source);
        if (!(rawMeshes instanceof List<?> meshes) || meshes.isEmpty()) {
            return List.of();
        }
        final List<Map<String, String>> areas = new ArrayList<>();
        for (Object mesh : meshes) {
            if (mesh == null) {
                continue;
            }
            final Object rawId = resolver.invoke(HIT_AREAS_OBJECT_ID, mesh);
            if (rawId == null) {
                continue;
            }
            final Object idObj = resolver.invoke(HIT_AREAS_ID_VALUE, rawId);
            if (!(idObj instanceof String id) || !id.contains(HIT_AREA_TOKEN)) {
                continue;
            }
            final Object nameObj = resolver.invoke(HIT_AREAS_OBJECT_NAME, mesh);
            final String name = (nameObj instanceof String n && !n.isBlank()) ? n : id;
            if (areas.size() >= MAX_HIT_AREAS) {
                throw new IllegalStateException("Official exporter HitAreas count exceeded budget.");
            }
            final Map<String, String> entry = new LinkedHashMap<>();
            entry.put("Id", id);
            entry.put("Name", name);
            areas.add(Collections.unmodifiableMap(entry));
        }
        return List.copyOf(areas);
    }

    private Optional<String> trackCursorJson(final Object source, final CubismMocExportSettings settings) {
        if (!settings.includeTrackCursorJson()) {
            return Optional.empty();
        }
        final Object viewerSetting = resolver.invoke(MODEL_VIEWER_SETTING, source);
        if (viewerSetting == null) {
            return Optional.empty();
        }
        final Object rawSettings = resolver.invoke(TRACK_CURSOR_SETTINGS, viewerSetting);
        if (!(rawSettings instanceof List<?> cursorSettings) || cursorSettings.isEmpty()) {
            return Optional.empty();
        }
        final Object parameterSourceSet = resolver.invoke(PARAMETER_SOURCE_SET, source);
        if (parameterSourceSet == null) {
            return Optional.empty();
        }
        final List<Map<String, Object>> entries = new ArrayList<>();
        for (Object item : cursorSettings) {
            if (item == null) {
                continue;
            }
            final Object guid = resolver.invoke(TRACK_CURSOR_GUID, item);
            if (guid == null) {
                continue;
            }
            final Object paramSource = resolver.invoke(PARAMETER_SOURCE_SET_GET, parameterSourceSet, guid);
            if (paramSource == null) {
                continue;
            }
            final Object paramId = resolver.invoke(PARAMETER_SOURCE_ID, paramSource);
            if (paramId == null) {
                continue;
            }
            final Object idObj = resolver.invoke(HIT_AREAS_ID_VALUE, paramId);
            if (!(idObj instanceof String id) || id.isBlank()) {
                continue;
            }
            final Object rawValue = resolver.invoke(TRACK_CURSOR_VALUE, item);
            if (rawValue == null) {
                continue;
            }
            final String settingName = (rawValue instanceof Enum<?> e) ? e.name() : rawValue.toString();
            if (settingName == null || settingName.isBlank()) {
                continue;
            }
            final Object rawWeight = resolver.invoke(TRACK_CURSOR_WEIGHT, item);
            final double weight = (rawWeight instanceof Number n) ? n.doubleValue() : 1.0;
            if (!Double.isFinite(weight)) {
                continue;
            }
            final Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("Id", id);
            entry.put("Setting", settingName);
            entry.put("Weight", weight);
            entries.add(Collections.unmodifiableMap(entry));
        }
        if (entries.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("ParameterSetting", List.copyOf(entries));
        final String json = Json.stringify(root);
        if (json.length() > CubismMocExport.MAX_TRACK_CURSOR_JSON_CHARS) {
            throw new IllegalStateException("Official exporter returned oversized track cursor JSON.");
        }
        return Optional.of(json);
    }

    private Optional<String> modelJson(
            final String identity,
            final String mocFileName,
            final Object source,
            final List<CubismExportTexture> textures,
            final CubismMocExportSettings settings,
            final Optional<String> displayInfoJson,
            final Optional<String> physicsJson,
            final Optional<String> motionSyncJson,
            final Optional<String> userDataJson,
            final Optional<String> trackCursorJson,
            final List<Map<String, String>> hitAreas) {
        if (!settings.includeModelJson()) {
            return Optional.empty();
        }
        final EditorMocExportBundleLayout layout = EditorMocExportBundleLayout.of(
                identity,
                mocFileName,
                settings,
                textures,
                true,
                physicsJson.isPresent(),
                displayInfoJson.isPresent(),
                userDataJson.isPresent(),
                motionSyncJson.isPresent(),
                trackCursorJson.isPresent());
        final Object builder = resolver.construct(MODEL_JSON_CREATE);
        resolver.invoke(MODEL_JSON_SET_FORMAT, builder, resolver.readStaticField(MODEL_JSON_FORMAT_V3));
        resolver.invoke(MODEL_JSON_SET_MOC, builder, layout.mocFileName());
        final Object rawTextures = resolver.invoke(MODEL_JSON_TEXTURES, builder);
        if (rawTextures instanceof List<?> textureList) {
            // Host texture name list is a verified List<String> from the MOC export model.
            @SuppressWarnings("unchecked")
            final List<String> names = (List<String>) textureList;
            names.addAll(layout.texturePaths());
        }
        if (layout.physicsJsonPath().isPresent()) {
            resolver.invoke(
                    MODEL_JSON_SET_PHYSICS, builder, layout.physicsJsonPath().orElseThrow());
        }
        if (layout.displayInfoJsonPath().isPresent()) {
            resolver.invoke(
                    MODEL_JSON_SET_DISPLAY_INFO,
                    builder,
                    layout.displayInfoJsonPath().orElseThrow());
        }
        if (layout.userDataJsonPath().isPresent()) {
            resolver.invoke(
                    MODEL_JSON_SET_USER_DATA, builder, layout.userDataJsonPath().orElseThrow());
        }
        if (layout.motionSyncJsonPath().isPresent() && resolver.hasAlias(MODEL_JSON_SET_MOTION_SYNC)) {
            resolver.invoke(
                    MODEL_JSON_SET_MOTION_SYNC,
                    builder,
                    layout.motionSyncJsonPath().orElseThrow());
        }
        if (resolver.hasAlias(MODEL_JSON_SET_EFFECT_GROUPS)
                && resolver.hasAlias(MODEL_INFO)
                && resolver.hasAlias(EFFECT_PARAMETER_GROUPS)) {
            final Object modelInfo = resolver.invoke(MODEL_INFO, source);
            if (modelInfo != null) {
                final Object effectGroups = resolver.invoke(EFFECT_PARAMETER_GROUPS, modelInfo);
                if (effectGroups != null) {
                    resolver.invoke(MODEL_JSON_SET_EFFECT_GROUPS, builder, effectGroups);
                }
            }
        }
        final Object value = resolver.invoke(MODEL_JSON_FORMAT, builder, PRETTY_PRINT_MODEL_JSON);
        if (!(value instanceof String formatted) || formatted.isBlank()) {
            throw new IllegalStateException("Official exporter returned no model JSON.");
        }
        String json = formatted;
        if (layout.trackCursorJsonPath().isPresent() || !hitAreas.isEmpty()) {
            final Map<String, ?> parsed = Json.parseObject(json);
            final Map<String, Object> enriched = new LinkedHashMap<>();
            parsed.forEach(enriched::put);
            if (layout.trackCursorJsonPath().isPresent()) {
                final Map<String, Object> fileRefs = new LinkedHashMap<>();
                final Object existingFileRefs = enriched.get("FileReferences");
                if (existingFileRefs instanceof Map<?, ?> refMap) {
                    refMap.forEach((k, v) -> fileRefs.put(String.valueOf(k), v));
                }
                fileRefs.put("TrackCursorInfo", layout.trackCursorJsonPath().orElseThrow());
                enriched.put("FileReferences", fileRefs);
            }
            if (!hitAreas.isEmpty()) {
                enriched.put("HitAreas", hitAreas);
            }
            json = Json.stringify(enriched);
        }
        if (json.length() > CubismMocExport.MAX_MODEL_JSON_CHARS) {
            throw new IllegalStateException("Official exporter returned oversized model JSON.");
        }
        return Optional.of(json);
    }

    private CubismMocExport exportOnEdt(
            final String identity,
            final String mocFileName,
            final Object source,
            final Object model,
            final CubismMocExportSettings settings,
            final String formatAlias) {
        modelGuard.requireCurrent(identity, model);
        final List<?> instances = snapshot(resolver.invoke(INSTANCES, source));
        final Object current = resolver.invoke(CURRENT, source);
        final Object manager = resolver.invoke(MANAGER, source);
        final List<?> atlases = snapshot(resolver.invoke(ATLASES, manager));
        if (atlases.isEmpty() || atlases.size() > CubismMocExport.MAX_TEXTURES) {
            throw new IllegalStateException("Official MOC export requires a bounded, populated texture atlas library.");
        }
        Throwable primary = null;
        try {
            final Object nativeSettings = resolver.construct("cubism.editor-model.official-export.settings-create");
            resolver.invoke(
                    "cubism.editor-model.official-export.set-format",
                    nativeSettings,
                    resolver.readStaticField(formatAlias));
            resolver.invoke("cubism.editor-model.official-export.set-origin-x", nativeSettings, settings.originX());
            resolver.invoke("cubism.editor-model.official-export.set-origin-y", nativeSettings, settings.originY());
            resolver.invoke(
                    "cubism.editor-model.official-export.set-pixels-per-unit",
                    nativeSettings,
                    settings.pixelsPerUnit());
            resolver.invoke(
                    "cubism.editor-model.official-export.set-invisible-part",
                    nativeSettings,
                    settings.includeInvisibleParts());
            resolver.invoke(
                    "cubism.editor-model.official-export.set-sketch-part",
                    nativeSettings,
                    settings.includeSketchParts());
            resolver.invoke(
                    "cubism.editor-model.official-export.set-invisible-mesh",
                    nativeSettings,
                    settings.includeInvisibleMeshes());
            if (resolver.hasAlias(EditorMocExportSelectorContract.SET_INVISIBLE_ALIAS_ALIAS)) {
                resolver.invoke(
                        EditorMocExportSelectorContract.SET_INVISIBLE_ALIAS_ALIAS,
                        nativeSettings,
                        settings.includeInvisibleAliases());
            }
            if (resolver.hasAlias(EditorMocExportSelectorContract.SET_EXTEND_EDGE_ALIAS)) {
                resolver.invoke(
                        EditorMocExportSelectorContract.SET_EXTEND_EDGE_ALIAS,
                        nativeSettings,
                        settings.extendEdgeColors());
            }
            if (settings.exportType().isPresent()) {
                final Object nativeExportType = resolver.readStaticField(
                        exportTypeAlias(settings.exportType().get()));
                if (nativeExportType == null) {
                    throw new IllegalStateException(
                            "Official exporter type " + settings.exportType().get() + " resolved to null.");
                }
            }
            final Object exporter = resolver.construct("cubism.editor-model.official-export.exporter-create");
            resolver.invoke("cubism.editor-model.official-export.exporter-settings", exporter, nativeSettings);
            // The native exporter entry supplies its own progress implementation. The official
            // exporter clones the source before preparing MOC data and texture resources.
            final Object result = resolver.invoke("cubism.editor-model.official-export.export", exporter, source, null);
            if (result == null) throw new IllegalStateException("Official exporter returned no result.");
            return copy(identity, mocFileName, source, result, settings);
        } catch (RuntimeException | Error failure) {
            primary = failure;
            throw failure;
        } finally {
            try {
                modelGuard.requireCurrent(identity, model);
                if (resolver.invoke(CURRENT, source) != current
                        || !sameIdentities(instances, snapshot(resolver.invoke(INSTANCES, source)))
                        || resolver.invoke(MANAGER, source) != manager
                        || !sameIdentities(atlases, snapshot(resolver.invoke(ATLASES, manager)))) {
                    throw new IllegalStateException(
                            "Official export changed the active model or its resource membership.");
                }
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: post-export verification failure is merged with fatal prioritized, then rethrown
                if (primary == null) {
                    throw failure;
                }
                primary = FatalErrors.mergeForCleanup(primary, failure);
                throw FatalErrors.propagate(primary);
            }
        }
    }

    private CubismMocExport copy(
            final String identity,
            final String mocFileName,
            final Object source,
            final Object result,
            final CubismMocExportSettings settings) {
        final Object rawBytes = resolver.invoke("cubism.editor-model.official-export.moc-bytes", result);
        if (!(rawBytes instanceof List<?> bytes)) {
            throw new IllegalStateException("Official exporter returned a non-list MOC byte container: "
                    + (rawBytes == null ? "null" : rawBytes.getClass().getName()) + ".");
        }
        final int byteCount = bytes.size();
        if (byteCount < 64 || byteCount > CubismMocExport.MAX_MOC_BYTES) {
            throw new IllegalStateException("Official exporter returned invalid or oversized MOC data: length="
                    + byteCount + ", maximum=" + CubismMocExport.MAX_MOC_BYTES + ".");
        }
        final byte[] moc = copyMocBytes(bytes, byteCount);
        final Object rawTextures = resolver.invoke("cubism.editor-model.official-export.texture-images", result);
        if (!(rawTextures instanceof List<?> images) || images.size() > CubismMocExport.MAX_TEXTURES) {
            throw new IllegalStateException("Official exporter returned invalid or oversized texture data.");
        }
        final List<CubismExportTexture> textures = new ArrayList<>();
        final int textureScale = settings.textureScale();
        long pixels = 0;
        for (Object image : images) {
            if (textures.size() >= CubismMocExport.MAX_TEXTURES) {
                throw new IllegalStateException("Official texture count changed beyond budget.");
            }
            final int sourceWidth = dimension(resolver.invoke("cubism.editor-model.image-resource.width", image));
            final int sourceHeight = dimension(resolver.invoke("cubism.editor-model.image-resource.height", image));
            if (textureScale == 1) {
                pixels += (long) sourceWidth * sourceHeight;
                if (pixels > CubismMocExport.MAX_TOTAL_TEXTURE_PIXELS) {
                    throw new IllegalStateException("Official texture pixel budget exceeded.");
                }
                final Object nativeImage = resolver.invoke("cubism.editor-model.image-resource.image", image);
                final Object rawRaster =
                        resolver.invoke("cubism.editor-model.writable-image.j-buffered-image", nativeImage);
                if (!(rawRaster instanceof BufferedImage raster)
                        || raster.getWidth() != sourceWidth
                        || raster.getHeight() != sourceHeight) {
                    throw new IllegalStateException("Official texture raster dimensions differ from its resource.");
                }
                // Cached export textures are borrowed from CImageResource, unlike an owned
                // offscreen render. Copy pixels; never flush or modify that native cache.
                textures.add(new CubismExportTexture(
                        sourceWidth, sourceHeight, copyArgbPixels(raster, sourceWidth, sourceHeight)));
            } else {
                if (sourceWidth < textureScale || sourceHeight < textureScale) {
                    throw new IllegalStateException("Official texture scale exceeds texture dimensions.");
                }
                final int expectedWidth = sourceWidth / textureScale;
                final int expectedHeight = sourceHeight / textureScale;
                if (pixels + (long) expectedWidth * expectedHeight > CubismMocExport.MAX_TOTAL_TEXTURE_PIXELS) {
                    throw new IllegalStateException("Official texture pixel budget exceeded.");
                }
                final Object nativeImage = resolver.invoke("cubism.editor-model.image-resource.image", image);
                final Object reduced = resolver.invoke(WRITABLE_IMAGE_CREATE_REDUCED, nativeImage, textureScale, 0);
                if (reduced == null) {
                    throw new IllegalStateException("Official texture downscale returned null.");
                }
                try {
                    final Object rawRaster =
                            resolver.invoke("cubism.editor-model.writable-image.j-buffered-image", reduced);
                    if (!(rawRaster instanceof BufferedImage raster)) {
                        throw new IllegalStateException("Official scaled texture raster is unavailable.");
                    }
                    final int width = dimension(raster.getWidth());
                    final int height = dimension(raster.getHeight());
                    pixels += (long) width * height;
                    if (pixels > CubismMocExport.MAX_TOTAL_TEXTURE_PIXELS) {
                        throw new IllegalStateException("Official texture pixel budget exceeded.");
                    }
                    textures.add(new CubismExportTexture(width, height, copyArgbPixels(raster, width, height)));
                } finally {
                    if (reduced != nativeImage) {
                        resolver.invoke(WRITABLE_IMAGE_FLUSH, reduced);
                    }
                }
            }
        }
        final Optional<String> displayInfoJson = displayInfo(result, settings);
        final Optional<String> physicsJson = physicsJson(source, settings);
        final Optional<String> motionSyncJson = motionSyncJson(source, settings);
        final Optional<String> userDataJson = userDataJson(source, settings);
        final Optional<String> trackCursorJson = trackCursorJson(source, settings);
        final List<Map<String, String>> hitAreas = hitAreas(source, settings);
        final Optional<String> modelJson = modelJson(
                identity,
                mocFileName,
                source,
                textures,
                settings,
                displayInfoJson,
                physicsJson,
                motionSyncJson,
                userDataJson,
                trackCursorJson,
                hitAreas);
        return new CubismMocExport(
                moc,
                textures,
                settings,
                displayInfoJson,
                modelJson,
                physicsJson,
                motionSyncJson,
                userDataJson,
                trackCursorJson);
    }

    private static byte[] copyMocBytes(final List<?> bytes, final int byteCount) {
        final byte[] copied = MocBinaryWriterSupport.tryCopyByteArray(bytes);
        if (copied != null) {
            if (copied.length != byteCount) {
                throw new IllegalStateException("Official MOC byte count changed.");
            }
            return copied;
        }
        final byte[] moc = new byte[byteCount];
        int index = 0;
        for (Object value : bytes) {
            if (!(value instanceof Byte b) || index >= moc.length) {
                throw new IllegalStateException("Official MOC byte list is malformed.");
            }
            moc[index++] = b;
        }
        if (index != moc.length) {
            throw new IllegalStateException("Official MOC byte count changed.");
        }
        return moc;
    }

    /**
     * Copies packed ARGB pixels defensively without per-pixel color-model dispatch when the raster
     * exposes a zero-origin tightly packed {@code TYPE_INT_ARGB} {@code DataBufferInt}.
     */
    private static int[] copyArgbPixels(final BufferedImage raster, final int width, final int height) {
        final int[] backing = FastPngEncoder.extractIntArgbData(raster);
        if (backing != null && raster.getWidth() == width && raster.getHeight() == height) {
            return Arrays.copyOf(backing, Math.multiplyExact(width, height));
        }
        return raster.getRGB(0, 0, width, height, null, 0, width);
    }

    private static int dimension(final Object value) {
        if (!(value instanceof Integer size) || size < 1 || size > CubismExportTexture.MAX_DIMENSION) {
            throw new IllegalStateException("Official texture dimension is invalid.");
        }
        return size;
    }

    private static List<?> snapshot(final Object value) {
        if (!(value instanceof List<?> list)) throw new IllegalStateException("Native model list is unavailable.");
        return new ArrayList<>(list);
    }

    private static boolean sameIdentities(final List<?> left, final List<?> right) {
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) if (left.get(i) != right.get(i)) return false;
        return true;
    }
}
