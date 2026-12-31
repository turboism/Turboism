package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncJsonAccess;
import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.adapter.cubism.optimization.export.MocBinaryWriterSupport;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/** Official exporter boundary. No native objects or borrowed texture arrays escape. */
public final class EditorMocExportAccess implements AutoCloseable {
    private static final String FORMAT_300 = "cubism.editor-model.official-export.format-300";
    private static final String FORMAT_330 = "cubism.editor-model.official-export.format-330";
    private static final String FORMAT_400 = "cubism.editor-model.official-export.format-400";
    private static final String FORMAT_420 = "cubism.editor-model.official-export.format-420";
    private static final String FORMAT_500 = "cubism.editor-model.official-export.format-500";
    private static final String FORMAT_530 = "cubism.editor-model.official-export.format-530";
    private static final String SET_INVISIBLE_ALIAS = "cubism.editor-model.official-export.set-invisible-alias";
    private static final String SET_EXTEND_EDGE = "cubism.editor-model.official-export.set-extend-edge";
    private static final String EXPORTED_MODEL = "cubism.editor-model.official-export.exported-model";
    private static final String DISPLAY_INFO_FORMAT = "cubism.editor-model.official-export.display-info-format";
    private static final String MODEL_JSON_SET_EFFECT_GROUPS =
            "cubism.editor-model.official-export.model-json-set-effect-groups";
    private static final String MODEL_JSON_SET_MOTION_SYNC =
            "cubism.editor-model.official-export.model-json-set-motion-sync";
    private static final String MODEL_INFO = "cubism.editor-model.model-source.model-info";
    private static final String EFFECT_PARAMETER_GROUPS = "cubism.editor-model.model-info.effect-parameter-groups";
    private static final String HIT_AREAS_ALL_ART_MESHES =
            EditorMocExportSelectorContract.HIT_AREAS_ALL_ART_MESHES_ALIAS;
    private static final String HIT_AREAS_OBJECT_ID = EditorMocExportSelectorContract.HIT_AREAS_OBJECT_ID_ALIAS;
    private static final String HIT_AREAS_ID_VALUE = EditorMocExportSelectorContract.HIT_AREAS_ID_VALUE_ALIAS;
    private static final String HIT_AREAS_OBJECT_NAME = EditorMocExportSelectorContract.HIT_AREAS_OBJECT_NAME_ALIAS;
    private static final String EXPORT_TYPE_SDK = "cubism.editor-model.official-export.export-type-sdk";
    private static final String EXPORT_TYPE_NIZIMA = "cubism.editor-model.official-export.export-type-nizima";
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
    private final GeneratedEditorCoreCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final Function<Path, byte[]> nizimaCmo3Reader;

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
        this(resolver, modelGuard, null, EditorMocExportAccess::readNizimaSourceCmo3Bytes);
    }

    EditorMocExportAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final GeneratedEditorCoreCallSites sharedCallSites) {
        this(resolver, modelGuard, sharedCallSites, EditorMocExportAccess::readNizimaSourceCmo3Bytes);
    }

    EditorMocExportAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final GeneratedEditorCoreCallSites sharedCallSites,
            final Function<Path, byte[]> nizimaCmo3Reader) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : GeneratedEditorCoreCallSites.bind(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.nizimaCmo3Reader = Objects.requireNonNull(nizimaCmo3Reader, "nizimaCmo3Reader");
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
        final boolean isNizima = settings.exportType().orElse(CubismMocExportType.SDK) == CubismMocExportType.NIZIMA;
        if ((settings.textureScale() > 1 || (isNizima && settings.nizimaPreviewTextureScale() > 1))
                && !hasAllAliases(EditorMocExportSelectorContract.TEXTURE_SCALE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official textureScale export option is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (settings.exportType().isPresent()
                && !resolver.hasAlias(exportTypeAlias(settings.exportType().get()))) {
            throw new UnsupportedOperationException("Official exportType "
                    + settings.exportType().get() + " is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
        if (isNizima && !hasAllAliases(EditorMocExportSelectorContract.NIZIMA_EXPORT_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Official NIZIMA export is unavailable on Cubism " + resolver.cubismVersion() + ".");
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
        final EdtExportSnapshot snapshot = EditorHostThread.dispatch(
                "Cubism official MOC export",
                () -> exportOnEdt(identity, mocFileName, source, model, settings, resolvedFormat));
        if (snapshot.pendingNizima() == null) {
            return snapshot.sdkExport();
        }
        final PendingNizimaExport pending = snapshot.pendingNizima();
        final byte[] cmo3Bytes = nizimaCmo3Reader.apply(pending.sourceHandle().path());
        final CubismMocExport.NizimaBundle nizimaBundle = new CubismMocExport.NizimaBundle(
                pending.nizimaModelName(),
                pending.previewTextures(),
                pending.previewModelJson(),
                pending.sourceHandle().fileName(),
                cmo3Bytes);
        return new CubismMocExport(
                pending.moc(),
                pending.textures(),
                pending.settings(),
                pending.displayInfoJson(),
                pending.modelJson(),
                pending.physicsJson(),
                pending.motionSyncJson(),
                pending.userDataJson(),
                pending.trackCursorJson(),
                Optional.of(nizimaBundle));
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

    private VerifiedFieldHandle formatField(final CubismMocFormat format) {
        return switch (format) {
            case V3_00_00 -> callSites.officialExportFormat300Field();
            case V3_03_00 -> callSites.officialExportFormat330Field();
            case V4_00_00 -> callSites.officialExportFormat400Field();
            case V4_02_00 -> callSites.officialExportFormat420Field();
            case V5_00_00 -> callSites.officialExportFormat500Field();
            case V5_03_00 -> callSites.officialExportFormat530Field();
        };
    }

    private VerifiedFieldHandle exportTypeField(final CubismMocExportType exportType) {
        return switch (exportType) {
            case SDK -> callSites.officialExportExportTypeSdkField();
            case NIZIMA -> callSites.officialExportExportTypeNizimaField();
        };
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
        final Object exportedModel;
        if (exportedModelSelector.kind() == dev.turboism.mapping.verification.StaticSelector.Kind.FIELD) {
            try (var handle = resolver.bindField(EXPORTED_MODEL)) {
                exportedModel = handle.read(result);
            }
        } else {
            try (var handle = resolver.bind(EXPORTED_MODEL)) {
                exportedModel = handle.invoke(result);
            }
        }
        final Object formatter = callSites.newOfficialExportDisplayInfoCreate().construct();
        final Object value = supportsArtMeshNameToggle()
                ? callSites
                        .officialExportDisplayInfoFormat()
                        .invoke(
                                formatter,
                                exportedModel,
                                settings.includeArtMeshNamesInDisplayInfo(),
                                PRETTY_PRINT_DISPLAY_INFO)
                : callSites
                        .officialExportDisplayInfoFormat()
                        .invoke(formatter, exportedModel, PRETTY_PRINT_DISPLAY_INFO);
        if (!(value instanceof String json)) {
            throw new IllegalStateException("Official exporter returned no display information.");
        }
        return Optional.of(json);
    }

    private Optional<String> physicsJson(final Object source, final CubismMocExportSettings settings) {
        if (!settings.includePhysicsJson()) {
            return Optional.empty();
        }
        final Object physicsSet = callSites.officialExportPhysicsSettingsSet().invoke(source);
        if (physicsSet == null) {
            return Optional.empty();
        }
        final Object verified =
                callSites.officialExportPhysicsVerifiedSet().invoke(physicsSet, source, settings.ignorePhysicsFps());
        if (verified == null) {
            return Optional.empty();
        }
        final Object formatter = callSites.newOfficialExportPhysicsJsonCreate().construct();
        final Object value = callSites.officialExportPhysicsJsonFormat().invoke(formatter, source, verified);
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
        final Object settingSet =
                callSites.modelSourceMotionSyncSettingSourceSet().invoke(source);
        if (settingSet == null) {
            return Optional.empty();
        }
        final Object rawVerified =
                callSites.motionSyncSetVerifiedSourcesForSdk().invoke(settingSet);
        if (!(rawVerified instanceof List<?> verified) || verified.isEmpty()) {
            return Optional.empty();
        }
        final Object formatter =
                callSites.officialExportMotionSyncJsonInstanceField().readStatic();
        final Object value = callSites.officialExportMotionSyncJsonFormat().invoke(formatter, verified);
        return NativeMotionSyncJsonAccess.validateFormattedMotionSyncJson(value);
    }

    private Optional<String> userDataJson(final Object source, final CubismMocExportSettings settings) {
        if (!settings.includeUserDataJson()) {
            return Optional.empty();
        }
        final Object formatter = callSites.newOfficialExportUserDataJsonCreate().construct();
        final Object value =
                callSites.officialExportUserDataJsonFormat().invoke(formatter, source, PRETTY_PRINT_USER_DATA);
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
        final Object rawMeshes = callSites.modelSourceAllArtMeshes().invoke(source);
        if (!(rawMeshes instanceof List<?> meshes) || meshes.isEmpty()) {
            return List.of();
        }
        final List<Map<String, String>> areas = new ArrayList<>();
        for (Object mesh : meshes) {
            if (mesh == null) {
                continue;
            }
            final Object rawId = callSites.parameterControllableSourceId().invoke(mesh);
            if (rawId == null) {
                continue;
            }
            final Object idObj = callSites.idValue().invoke(rawId);
            if (!(idObj instanceof String id) || !id.contains(HIT_AREA_TOKEN)) {
                continue;
            }
            final Object nameObj =
                    callSites.parameterControllableSourceNameOrIdString().invoke(mesh);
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
        final Object viewerSetting =
                callSites.officialExportModelViewerSetting().invoke(source);
        if (viewerSetting == null) {
            return Optional.empty();
        }
        final Object rawSettings = callSites.officialExportTrackCursorSettings().invoke(viewerSetting);
        if (!(rawSettings instanceof List<?> cursorSettings) || cursorSettings.isEmpty()) {
            return Optional.empty();
        }
        final Object parameterSourceSet =
                callSites.modelSourceParameterSourceSet().invoke(source);
        if (parameterSourceSet == null) {
            return Optional.empty();
        }
        final List<Map<String, Object>> entries = new ArrayList<>();
        for (Object item : cursorSettings) {
            if (item == null) {
                continue;
            }
            final Object guid = callSites.officialExportTrackCursorGuid().invoke(item);
            if (guid == null) {
                continue;
            }
            final Object paramSource = callSites.parameterSourceSetGet().invoke(parameterSourceSet, guid);
            if (paramSource == null) {
                continue;
            }
            final Object paramId = callSites.parameterSourceId().invoke(paramSource);
            if (paramId == null) {
                continue;
            }
            final Object idObj = callSites.idValue().invoke(paramId);
            if (!(idObj instanceof String id) || id.isBlank()) {
                continue;
            }
            final Object rawValue = callSites.officialExportTrackCursorValue().invoke(item);
            if (rawValue == null) {
                continue;
            }
            final String settingName = (rawValue instanceof Enum<?> e) ? e.name() : rawValue.toString();
            if (settingName == null || settingName.isBlank()) {
                continue;
            }
            final Object rawWeight = callSites.officialExportTrackCursorWeight().invoke(item);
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
        final Object builder = callSites.newOfficialExportModelJsonCreate().construct();
        callSites
                .officialExportModelJsonSetFormat()
                .invoke(
                        builder,
                        callSites.officialExportModelJsonFormatV3Field().readStatic());
        callSites.officialExportModelJsonSetMoc().invoke(builder, layout.mocFileName());
        final Object rawTextures = callSites.officialExportModelJsonTextures().invoke(builder);
        if (rawTextures instanceof List<?> textureList) {
            // Host texture name list is a verified List<String> from the MOC export model.
            @SuppressWarnings("unchecked")
            final List<String> names = (List<String>) textureList;
            names.addAll(layout.texturePaths());
        }
        if (layout.physicsJsonPath().isPresent()) {
            callSites
                    .officialExportModelJsonSetPhysics()
                    .invoke(builder, layout.physicsJsonPath().orElseThrow());
        }
        if (layout.displayInfoJsonPath().isPresent()) {
            callSites
                    .officialExportModelJsonSetDisplayInfo()
                    .invoke(builder, layout.displayInfoJsonPath().orElseThrow());
        }
        if (layout.userDataJsonPath().isPresent()) {
            callSites
                    .officialExportModelJsonSetUserData()
                    .invoke(builder, layout.userDataJsonPath().orElseThrow());
        }
        if (layout.motionSyncJsonPath().isPresent() && resolver.hasAlias(MODEL_JSON_SET_MOTION_SYNC)) {
            callSites
                    .officialExportModelJsonSetMotionSync()
                    .invoke(builder, layout.motionSyncJsonPath().orElseThrow());
        }
        if (resolver.hasAlias(MODEL_JSON_SET_EFFECT_GROUPS)
                && resolver.hasAlias(MODEL_INFO)
                && resolver.hasAlias(EFFECT_PARAMETER_GROUPS)) {
            final Object modelInfo = callSites.modelSourceModelInfo().invoke(source);
            if (modelInfo != null) {
                final Object effectGroups =
                        callSites.modelInfoEffectParameterGroups().invoke(modelInfo);
                if (effectGroups != null) {
                    callSites.officialExportModelJsonSetEffectGroups().invoke(builder, effectGroups);
                }
            }
        }
        final Object value = callSites.officialExportModelJsonFormat().invoke(builder, PRETTY_PRINT_MODEL_JSON);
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

    private EdtExportSnapshot exportOnEdt(
            final String identity,
            final String mocFileName,
            final Object source,
            final Object model,
            final CubismMocExportSettings settings,
            final CubismMocFormat resolvedFormat) {
        modelGuard.requireCurrent(identity, model);
        final List<?> instances = snapshot(callSites.modelSourceModelInstances().invoke(source));
        final Object current = callSites.modelSourceCurrentInstance().invoke(source);
        final Object manager = callSites.modelSourceTextureManager().invoke(source);
        final List<?> atlases = snapshot(callSites.textureManagerAtlases().invoke(manager));
        if (atlases.isEmpty() || atlases.size() > CubismMocExport.MAX_TEXTURES) {
            throw new IllegalStateException("Official MOC export requires a bounded, populated texture atlas library.");
        }
        final boolean isNizima = settings.exportType().orElse(CubismMocExportType.SDK) == CubismMocExportType.NIZIMA;
        final NizimaSourceHandle nizimaSourceHandle = isNizima ? resolveNizimaSourceHandle(source) : null;
        Throwable primary = null;
        try {
            final Object nativeSettings =
                    callSites.newOfficialExportSettingsCreate().construct();
            callSites
                    .officialExportSetFormat()
                    .invoke(nativeSettings, formatField(resolvedFormat).readStatic());
            callSites.officialExportSetOriginX().invoke(nativeSettings, settings.originX());
            callSites.officialExportSetOriginY().invoke(nativeSettings, settings.originY());
            callSites.officialExportSetPixelsPerUnit().invoke(nativeSettings, settings.pixelsPerUnit());
            callSites.officialExportSetInvisiblePart().invoke(nativeSettings, settings.includeInvisibleParts());
            callSites.officialExportSetSketchPart().invoke(nativeSettings, settings.includeSketchParts());
            callSites.officialExportSetInvisibleMesh().invoke(nativeSettings, settings.includeInvisibleMeshes());
            if (resolver.hasAlias(EditorMocExportSelectorContract.SET_INVISIBLE_ALIAS_ALIAS)) {
                callSites.officialExportSetInvisibleAlias().invoke(nativeSettings, settings.includeInvisibleAliases());
            }
            if (resolver.hasAlias(EditorMocExportSelectorContract.SET_EXTEND_EDGE_ALIAS)) {
                callSites.officialExportSetExtendEdge().invoke(nativeSettings, settings.extendEdgeColors());
            }
            if (settings.exportType().isPresent()) {
                final Object nativeExportType =
                        exportTypeField(settings.exportType().get()).readStatic();
                if (nativeExportType == null) {
                    throw new IllegalStateException(
                            "Official exporter type " + settings.exportType().get() + " resolved to null.");
                }
            }
            final Object exporter = callSites.newOfficialExportExporterCreate().construct();
            callSites.officialExportExporterSettings().invoke(exporter, nativeSettings);
            // The native exporter entry supplies its own progress implementation. The official
            // exporter clones the source before preparing MOC data and texture resources.
            final Object result = callSites.officialExportExport().invoke(exporter, source, null);
            if (result == null) throw new IllegalStateException("Official exporter returned no result.");
            return copy(identity, mocFileName, source, result, settings, nizimaSourceHandle);
        } catch (RuntimeException | Error failure) {
            primary = failure;
            throw failure;
        } finally {
            try {
                modelGuard.requireCurrent(identity, model);
                if (callSites.modelSourceCurrentInstance().invoke(source) != current
                        || !sameIdentities(
                                instances,
                                snapshot(callSites.modelSourceModelInstances().invoke(source)))
                        || callSites.modelSourceTextureManager().invoke(source) != manager
                        || !sameIdentities(
                                atlases,
                                snapshot(callSites.textureManagerAtlases().invoke(manager)))) {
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

    private EdtExportSnapshot copy(
            final String identity,
            final String mocFileName,
            final Object source,
            final Object result,
            final CubismMocExportSettings settings,
            final NizimaSourceHandle nizimaSourceHandle) {
        final Object rawBytes = callSites.officialExportMocBytes().invoke(result);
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
        final Object rawTextures = callSites.officialExportTextureImages().invoke(result);
        if (!(rawTextures instanceof List<?> images) || images.size() > CubismMocExport.MAX_TEXTURES) {
            throw new IllegalStateException("Official exporter returned invalid or oversized texture data.");
        }
        final ExtractedTextures mainExtracted = extractTextures(images, settings.textureScale(), 0L);
        final List<CubismExportTexture> textures = mainExtracted.textures();
        final boolean isNizima = nizimaSourceHandle != null;
        final List<CubismExportTexture> previewTextures;
        if (isNizima) {
            final int previewScale = settings.nizimaPreviewTextureScale();
            if (previewScale == settings.textureScale()) {
                long combinedPixels = mainExtracted.totalPixels();
                for (CubismExportTexture texture : textures) {
                    combinedPixels += (long) texture.width() * texture.height();
                    if (combinedPixels > CubismMocExport.MAX_TOTAL_TEXTURE_PIXELS) {
                        throw new IllegalStateException("Official texture pixel budget exceeded.");
                    }
                }
                previewTextures = textures;
            } else {
                previewTextures = extractTextures(images, previewScale, mainExtracted.totalPixels())
                        .textures();
            }
        } else {
            previewTextures = List.of();
        }
        final Optional<String> displayInfoJson = displayInfo(result, settings);
        final Optional<String> physicsJson = physicsJson(source, settings);
        final Optional<String> motionSyncJson = motionSyncJson(source, settings);
        final Optional<String> userDataJson = userDataJson(source, settings);
        final Optional<String> trackCursorJson = trackCursorJson(source, settings);
        final List<Map<String, String>> hitAreas = hitAreas(source, settings);
        final String nizimaModelName = isNizima ? EditorMocExportBundleLayout.resolveNizimaModelName(settings) : null;
        final String effectiveIdentity = (isNizima && mocFileName == null) ? nizimaModelName : identity;
        final String effectiveMocFileName = (isNizima && mocFileName == null) ? null : mocFileName;
        final Optional<String> modelJson = modelJson(
                effectiveIdentity,
                effectiveMocFileName,
                source,
                textures,
                settings,
                displayInfoJson,
                physicsJson,
                motionSyncJson,
                userDataJson,
                trackCursorJson,
                hitAreas);
        if (isNizima) {
            final Optional<String> previewModelJson = modelJson(
                    nizimaModelName,
                    null,
                    source,
                    previewTextures,
                    settings,
                    displayInfoJson,
                    physicsJson,
                    motionSyncJson,
                    userDataJson,
                    trackCursorJson,
                    hitAreas);
            final PendingNizimaExport pendingNizima = new PendingNizimaExport(
                    moc,
                    textures,
                    settings,
                    displayInfoJson,
                    modelJson,
                    physicsJson,
                    motionSyncJson,
                    userDataJson,
                    trackCursorJson,
                    nizimaModelName,
                    previewTextures,
                    previewModelJson,
                    nizimaSourceHandle);
            return new EdtExportSnapshot(null, pendingNizima);
        }
        return new EdtExportSnapshot(
                new CubismMocExport(
                        moc,
                        textures,
                        settings,
                        displayInfoJson,
                        modelJson,
                        physicsJson,
                        motionSyncJson,
                        userDataJson,
                        trackCursorJson),
                null);
    }

    private ExtractedTextures extractTextures(final List<?> images, final int textureScale, final long initialPixels) {
        final List<CubismExportTexture> textures = new ArrayList<>();
        long pixels = initialPixels;
        for (Object image : images) {
            if (textures.size() >= CubismMocExport.MAX_TEXTURES) {
                throw new IllegalStateException("Official texture count changed beyond budget.");
            }
            final int sourceWidth = dimension(callSites.imageResourceWidth().invoke(image));
            final int sourceHeight = dimension(callSites.imageResourceHeight().invoke(image));
            if (textureScale == 1) {
                pixels += (long) sourceWidth * sourceHeight;
                if (pixels > CubismMocExport.MAX_TOTAL_TEXTURE_PIXELS) {
                    throw new IllegalStateException("Official texture pixel budget exceeded.");
                }
                final Object nativeImage = callSites.imageResourceImage().invoke(image);
                final Object rawRaster = callSites.writableImageJBufferedImage().invoke(nativeImage);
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
                final Object nativeImage = callSites.imageResourceImage().invoke(image);
                final Object reduced = callSites.writableImageCreateReduced().invoke(nativeImage, textureScale, 0);
                if (reduced == null) {
                    throw new IllegalStateException("Official texture downscale returned null.");
                }
                try {
                    final Object rawRaster =
                            callSites.writableImageJBufferedImage().invoke(reduced);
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
                        callSites.writableImageFlush().invoke(reduced);
                    }
                }
            }
        }
        return new ExtractedTextures(List.copyOf(textures), pixels);
    }

    private NizimaSourceHandle resolveNizimaSourceHandle(final Object source) {
        final Object document = callSites.officialExportModelSourceDocument().invoke(source);
        if (document == null) {
            throw new IllegalStateException(
                    "Official NIZIMA export requires an active modeling document with a saved .cmo3 file.");
        }
        final Object rawFile = callSites.officialExportModelingDocumentFile().invoke(document);
        if (!(rawFile instanceof File file)) {
            throw new IllegalStateException("Official NIZIMA export requires a saved .cmo3 document on disk.");
        }
        final Path cmo3Path = file.toPath();
        final Path fileNamePath = cmo3Path.getFileName();
        if (fileNamePath == null) {
            throw new IllegalStateException("Official NIZIMA export requires a saved .cmo3 document filename.");
        }
        final String fileName = fileNamePath.toString();
        if (fileName.isBlank()
                || fileName.contains("/")
                || fileName.contains("\\")
                || fileName.indexOf('\0') >= 0
                || ".".equals(fileName)
                || "..".equals(fileName)
                || !fileName.toLowerCase(Locale.ROOT).endsWith(".cmo3")) {
            throw new IllegalStateException("Official NIZIMA export requires a .cmo3 document file on disk.");
        }
        return new NizimaSourceHandle(cmo3Path, fileName);
    }

    static byte[] readNizimaSourceCmo3Bytes(final Path cmo3Path) {
        if (!Files.isRegularFile(cmo3Path)) {
            throw new IllegalStateException("Official NIZIMA export requires a saved .cmo3 document on disk.");
        }
        try {
            final long fileSize = Files.size(cmo3Path);
            if (fileSize < 1L || fileSize > CubismMocExport.NizimaBundle.MAX_SOURCE_CMO3_BYTES) {
                throw new IllegalStateException("Official NIZIMA source .cmo3 file is empty or exceeds size budget: "
                        + fileSize + " bytes (max " + CubismMocExport.NizimaBundle.MAX_SOURCE_CMO3_BYTES + ").");
            }
            final byte[] bytes = Files.readAllBytes(cmo3Path);
            if (bytes.length < 1 || bytes.length > CubismMocExport.NizimaBundle.MAX_SOURCE_CMO3_BYTES) {
                throw new IllegalStateException("Official NIZIMA source .cmo3 file is empty or exceeds size budget.");
            }
            return bytes;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read saved .cmo3 document for official NIZIMA export.", e);
        }
    }

    private record ExtractedTextures(List<CubismExportTexture> textures, long totalPixels) {}

    private record NizimaSourceHandle(Path path, String fileName) {}

    private record PendingNizimaExport(
            byte[] moc,
            List<CubismExportTexture> textures,
            CubismMocExportSettings settings,
            Optional<String> displayInfoJson,
            Optional<String> modelJson,
            Optional<String> physicsJson,
            Optional<String> motionSyncJson,
            Optional<String> userDataJson,
            Optional<String> trackCursorJson,
            String nizimaModelName,
            List<CubismExportTexture> previewTextures,
            Optional<String> previewModelJson,
            NizimaSourceHandle sourceHandle) {}

    private record EdtExportSnapshot(CubismMocExport sdkExport, PendingNizimaExport pendingNizima) {}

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

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
