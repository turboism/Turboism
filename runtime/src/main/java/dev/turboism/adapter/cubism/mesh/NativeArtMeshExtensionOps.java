package dev.turboism.adapter.cubism.mesh;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import dev.turboism.sdk.cubism.mesh.MeshPointRef;
import dev.turboism.sdk.cubism.mesh.MeshSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings;
import dev.turboism.sdk.cubism.model.AutoMeshPreset;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Verified-selector operations for ArtMesh extensions ({@code CSubdivisionExtension},
 * {@code CEditableMeshExtension} lock &amp; snapshot, {@code CMeshGeneratorExtension} persisted
 * {@code MeshGenerateSetting}, and {@code MeshGeneratePreset} catalog).
 *
 * <p>Every host class, field, constructor, and method (including obfuscated {@code MeshGeneratePreset}
 * selectors) is resolved exclusively through {@link VerifiedMemberResolver}.</p>
 */
public final class NativeArtMeshExtensionOps {

    private static final String EXTENSIONS = "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String ADD_EXTENSION = "cubism.editor-model.parameter-controllable-source.add-extension";

    private static final String SUBDIV_CLASS = "cubism.editor-model.subdivision-extension.class";
    private static final String SUBDIV_CREATE = "cubism.editor-model.subdivision-extension.create";
    private static final String SUBDIV_ENABLED = "cubism.editor-model.subdivision-extension.enabled";
    private static final String SUBDIV_SET_ENABLED = "cubism.editor-model.subdivision-extension.set-enabled";
    private static final String SUBDIV_DIV = "cubism.editor-model.subdivision-extension.subdivide-div";
    private static final String SUBDIV_SET_DIV = "cubism.editor-model.subdivision-extension.set-subdivide-div";
    private static final String SUBDIV_USE_EDGE_REFINE = "cubism.editor-model.subdivision-extension.use-edge-refine";
    private static final String SUBDIV_SET_USE_EDGE_REFINE =
            "cubism.editor-model.subdivision-extension.set-use-edge-refine";

    private static final String EDITABLE_MESH_EXT_CLASS = "cubism.editor-model.editable-mesh-extension.class";
    private static final String EDITABLE_MESH_EXT_LOCKED = "cubism.editor-model.editable-mesh-extension.locked";
    private static final String EDITABLE_MESH_EXT_SET_LOCKED = "cubism.editor-model.editable-mesh-extension.set-locked";
    private static final String EDITABLE_MESH_EXT_MESH = "cubism.editor-model.editable-mesh-extension.mesh";

    private static final String MESH_GEN_EXT_CLASS = "cubism.editor-model.mesh-generator-extension.class";
    private static final String MESH_GEN_EXT_SETTING = "cubism.editor-model.mesh-generator-extension.setting";

    private static final String SETTING_CLASS = "cubism.editor-model.mesh-generate-setting.class";
    private static final String SETTING_OUTER_DENSITY = "cubism.editor-model.mesh-generate-setting.outer-density";
    private static final String SETTING_SET_OUTER_DENSITY =
            "cubism.editor-model.mesh-generate-setting.set-outer-density";
    private static final String SETTING_INNER_DENSITY = "cubism.editor-model.mesh-generate-setting.inner-density";
    private static final String SETTING_SET_INNER_DENSITY =
            "cubism.editor-model.mesh-generate-setting.set-inner-density";
    private static final String SETTING_MARGIN = "cubism.editor-model.mesh-generate-setting.margin";
    private static final String SETTING_SET_MARGIN = "cubism.editor-model.mesh-generate-setting.set-margin";
    private static final String SETTING_INNER_MARGIN = "cubism.editor-model.mesh-generate-setting.inner-margin";
    private static final String SETTING_SET_INNER_MARGIN = "cubism.editor-model.mesh-generate-setting.set-inner-margin";
    private static final String SETTING_MIN_MARGIN = "cubism.editor-model.mesh-generate-setting.min-margin";
    private static final String SETTING_SET_MIN_MARGIN = "cubism.editor-model.mesh-generate-setting.set-min-margin";
    private static final String SETTING_DENSITY_SCALE = "cubism.editor-model.mesh-generate-setting.density-scale";
    private static final String SETTING_SET_DENSITY_SCALE =
            "cubism.editor-model.mesh-generate-setting.set-density-scale";
    private static final String SETTING_MIN_BOUNDS_PT = "cubism.editor-model.mesh-generate-setting.min-bounds-pt";
    private static final String SETTING_SET_MIN_BOUNDS_PT =
            "cubism.editor-model.mesh-generate-setting.set-min-bounds-pt";
    private static final String SETTING_THRESHOLD_ALPHA = "cubism.editor-model.mesh-generate-setting.threshold-alpha";
    private static final String SETTING_SET_THRESHOLD_ALPHA =
            "cubism.editor-model.mesh-generate-setting.set-threshold-alpha";

    private static final String PRESET_CLASS = "cubism.editor-model.mesh-generate-preset.class";
    private static final String PRESET_VERSION = "cubism.editor-model.mesh-generate-preset.version";
    private static final String PRESET_LIST = "cubism.editor-model.mesh-generate-preset.list";
    private static final String PRESET_BIG_OBJECT = "cubism.editor-model.mesh-generate-preset.big-object";
    private static final String PRESET_MIDDLE_OBJECT = "cubism.editor-model.mesh-generate-preset.middle-object";
    private static final String PRESET_SMALL_OBJECT = "cubism.editor-model.mesh-generate-preset.small-object";
    private static final String PRESET_SETTING_CLASS = "cubism.editor-model.mesh-generate-preset-setting.class";
    private static final String PRESET_SETTING_SETTING = "cubism.editor-model.mesh-generate-preset-setting.setting";
    private static final String PRESET_SETTING_NAME = "cubism.editor-model.mesh-generate-preset-setting.name";
    private static final String PRESET_STORE_INSTANCE = "cubism.editor-model.mesh-generate-preset-store.instance";
    private static final String PRESET_STORE_FILE = "cubism.editor-model.mesh-generate-preset-store.file";
    private static final String SERIALIZE_INSTANCE = "cubism.editor-model.serialize.instance";
    private static final String SERIALIZE_READ_XML_FILE = "cubism.editor-model.serialize.read-xml-file";

    private NativeArtMeshExtensionOps() {}

    /**
     * Reads {@code CSubdivisionExtension} settings for {@code source}.
     *
     * @param resolver verified host member resolver for the editor-model slice
     * @param source host ArtMesh source object
     * @return current smoothing settings, or {@link ArtMeshSmoothingSettings#disabled()} when absent
     */
    public static ArtMeshSmoothingSettings readSmoothing(final VerifiedMemberResolver resolver, final Object source) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        requireAliases(
                resolver,
                "ArtMesh smoothing",
                EXTENSIONS,
                SUBDIV_CLASS,
                SUBDIV_ENABLED,
                SUBDIV_DIV,
                SUBDIV_USE_EDGE_REFINE);
        final Object extension = findExtension(resolver, source, SUBDIV_CLASS);
        if (extension == null) {
            return ArtMeshSmoothingSettings.disabled();
        }
        final boolean enabled = requireBoolean(resolver.invoke(SUBDIV_ENABLED, extension), "smoothing.enabled");
        final int divisions = requireInt(resolver.invoke(SUBDIV_DIV, extension), "smoothing.subDivideDiv");
        final boolean useEdgeRefine =
                requireBoolean(resolver.invoke(SUBDIV_USE_EDGE_REFINE, extension), "smoothing.useEdgeRefine");
        return new ArtMeshSmoothingSettings(enabled, divisions, useEdgeRefine);
    }

    /**
     * Writes {@code CSubdivisionExtension} settings for {@code source}, attaching the extension if absent.
     *
     * @param resolver verified host member resolver for the editor-model slice
     * @param source host ArtMesh source object
     * @param settings smoothing settings to apply
     */
    public static void writeSmoothing(
            final VerifiedMemberResolver resolver, final Object source, final ArtMeshSmoothingSettings settings) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(settings, "settings");
        requireAliases(
                resolver,
                "ArtMesh smoothing editing",
                EXTENSIONS,
                ADD_EXTENSION,
                SUBDIV_CLASS,
                SUBDIV_CREATE,
                SUBDIV_ENABLED,
                SUBDIV_SET_ENABLED,
                SUBDIV_DIV,
                SUBDIV_SET_DIV,
                SUBDIV_USE_EDGE_REFINE,
                SUBDIV_SET_USE_EDGE_REFINE);
        Object extension = findExtension(resolver, source, SUBDIV_CLASS);
        if (extension == null) {
            extension = resolver.construct(SUBDIV_CREATE, source);
            resolver.invoke(ADD_EXTENSION, source, extension, 0);
        }
        resolver.invoke(SUBDIV_SET_ENABLED, extension, settings.enabled());
        resolver.invoke(SUBDIV_SET_DIV, extension, settings.divisions());
        resolver.invoke(SUBDIV_SET_USE_EDGE_REFINE, extension, settings.useEdgeRefine());
    }

    /**
     * Reads {@code CEditableMeshExtension#isLocked()} for {@code source}.
     *
     * @param resolver verified host member resolver for the editor-model slice
     * @param source host ArtMesh source object
     * @return {@code true} if the mesh topology is locked
     */
    public static boolean readMeshLocked(final VerifiedMemberResolver resolver, final Object source) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        requireAliases(
                resolver, "ArtMesh mesh lock state", EXTENSIONS, EDITABLE_MESH_EXT_CLASS, EDITABLE_MESH_EXT_LOCKED);
        final Object extension = requireExtension(
                resolver, source, EDITABLE_MESH_EXT_CLASS, "ArtMesh editable-mesh extension is unavailable.");
        return requireBoolean(resolver.invoke(EDITABLE_MESH_EXT_LOCKED, extension), "editableMesh.locked");
    }

    /**
     * Writes {@code CEditableMeshExtension#setLocked(boolean)} for {@code source}.
     *
     * @param resolver verified host member resolver for the editor-model slice
     * @param source host ArtMesh source object
     * @param locked whether to lock mesh topology edits
     */
    public static void writeMeshLocked(
            final VerifiedMemberResolver resolver, final Object source, final boolean locked) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        requireAliases(
                resolver,
                "ArtMesh mesh lock editing",
                EXTENSIONS,
                EDITABLE_MESH_EXT_CLASS,
                EDITABLE_MESH_EXT_LOCKED,
                EDITABLE_MESH_EXT_SET_LOCKED);
        final Object extension = requireExtension(
                resolver, source, EDITABLE_MESH_EXT_CLASS, "ArtMesh editable-mesh extension is unavailable.");
        resolver.invoke(EDITABLE_MESH_EXT_SET_LOCKED, extension, locked);
    }

    /**
     * Reads persisted {@code MeshGenerateSetting} from {@code CMeshGeneratorExtension}.
     *
     * @param resolver verified host member resolver for the editor-model slice
     * @param source host ArtMesh source object
     * @return stored native Auto-Mesh generation options
     */
    public static NativeAutoMeshOptions readStoredAutoMeshOptions(
            final VerifiedMemberResolver resolver, final Object source) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        requireAliases(
                resolver,
                "ArtMesh stored auto-mesh options",
                EXTENSIONS,
                MESH_GEN_EXT_CLASS,
                MESH_GEN_EXT_SETTING,
                SETTING_CLASS,
                SETTING_OUTER_DENSITY,
                SETTING_INNER_DENSITY,
                SETTING_MARGIN,
                SETTING_INNER_MARGIN,
                SETTING_MIN_MARGIN,
                SETTING_DENSITY_SCALE,
                SETTING_MIN_BOUNDS_PT,
                SETTING_THRESHOLD_ALPHA);
        final Object generator = requireExtension(
                resolver, source, MESH_GEN_EXT_CLASS, "Native Cubism Auto-Mesh generator extension is unavailable.");
        final Object setting = resolver.invoke(MESH_GEN_EXT_SETTING, generator);
        if (setting == null || !resolver.isInstance(SETTING_CLASS, setting)) {
            throw new UnsupportedOperationException("Native MeshGenerateSetting is unavailable.");
        }
        return readMeshGenerateSetting(resolver, setting);
    }

    /**
     * Writes persisted {@code MeshGenerateSetting} without invoking {@code updateMesh}.
     *
     * @param resolver verified host member resolver for the editor-model slice
     * @param source host ArtMesh source object
     * @param options native Auto-Mesh options to persist
     */
    public static void writeStoredAutoMeshOptions(
            final VerifiedMemberResolver resolver, final Object source, final NativeAutoMeshOptions options) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(options, "options");
        requireAliases(
                resolver,
                "ArtMesh stored auto-mesh options editing",
                EXTENSIONS,
                MESH_GEN_EXT_CLASS,
                MESH_GEN_EXT_SETTING,
                SETTING_CLASS,
                SETTING_SET_OUTER_DENSITY,
                SETTING_SET_INNER_DENSITY,
                SETTING_SET_MARGIN,
                SETTING_SET_INNER_MARGIN,
                SETTING_SET_MIN_MARGIN,
                SETTING_SET_DENSITY_SCALE,
                SETTING_SET_MIN_BOUNDS_PT,
                SETTING_SET_THRESHOLD_ALPHA);
        final Object generator = requireExtension(
                resolver, source, MESH_GEN_EXT_CLASS, "Native Cubism Auto-Mesh generator extension is unavailable.");
        final Object setting = resolver.invoke(MESH_GEN_EXT_SETTING, generator);
        if (setting == null || !resolver.isInstance(SETTING_CLASS, setting)) {
            throw new UnsupportedOperationException("Native MeshGenerateSetting is unavailable.");
        }
        resolver.invoke(SETTING_SET_OUTER_DENSITY, setting, options.outerDensity());
        resolver.invoke(SETTING_SET_INNER_DENSITY, setting, options.innerDensity());
        resolver.invoke(SETTING_SET_MARGIN, setting, options.margin());
        resolver.invoke(SETTING_SET_INNER_MARGIN, setting, options.innerMargin());
        resolver.invoke(SETTING_SET_MIN_MARGIN, setting, options.minMargin());
        resolver.invoke(SETTING_SET_DENSITY_SCALE, setting, options.densityScale());
        resolver.invoke(SETTING_SET_MIN_BOUNDS_PT, setting, options.minBoundsPt());
        resolver.invoke(SETTING_SET_THRESHOLD_ALPHA, setting, options.thresholdAlpha());
    }

    /**
     * Reads an immutable {@link MeshSnapshot} from {@code CEditableMeshExtension#getEditableMesh()}
     * reusing {@link NativeMeshMirrorGeometryOps#collectSnapshot}.
     *
     * @param resolver verified host member resolver for the editor-model slice
     * @param source host ArtMesh source object
     * @return immutable snapshot with classified border and inner edges
     */
    public static MeshSnapshot collectMeshSnapshot(final VerifiedMemberResolver resolver, final Object source) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(source, "source");
        requireAliases(resolver, "ArtMesh mesh snapshot", EXTENSIONS, EDITABLE_MESH_EXT_CLASS, EDITABLE_MESH_EXT_MESH);
        final Object extension = requireExtension(
                resolver, source, EDITABLE_MESH_EXT_CLASS, "ArtMesh editable-mesh extension is unavailable.");
        final Object editableMesh = resolver.invoke(EDITABLE_MESH_EXT_MESH, extension);
        if (editableMesh == null) {
            throw new UnsupportedOperationException("ArtMesh editable mesh instance is unavailable.");
        }
        final List<MeshPointRef> points = new ArrayList<>();
        final List<MeshEdgeRef> edges = new ArrayList<>();
        try {
            NativeMeshMirrorGeometryOps.collectSnapshot(editableMesh, points, edges);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(
                    "Failed to collect ArtMesh editable-mesh snapshot: " + failure.getMessage(), failure);
        }
        return new MeshSnapshot(points, edges);
    }

    /**
     * Reads Cubism's built-in default {@code MeshGeneratePreset} entries.
     *
     * @param resolver verified host member resolver for the editor-model slice
     * @return immutable list of built-in Auto-Mesh presets
     */
    public static List<AutoMeshPreset> readDefaultPresets(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        requireAliases(
                resolver,
                "Native Auto-Mesh default presets",
                PRESET_BIG_OBJECT,
                PRESET_MIDDLE_OBJECT,
                PRESET_SMALL_OBJECT,
                PRESET_SETTING_CLASS,
                PRESET_SETTING_SETTING,
                PRESET_SETTING_NAME,
                SETTING_CLASS,
                SETTING_OUTER_DENSITY,
                SETTING_INNER_DENSITY,
                SETTING_MARGIN,
                SETTING_INNER_MARGIN,
                SETTING_MIN_MARGIN,
                SETTING_DENSITY_SCALE,
                SETTING_MIN_BOUNDS_PT,
                SETTING_THRESHOLD_ALPHA);
        final List<AutoMeshPreset> result = new ArrayList<>(3);
        addPresetIfValid(resolver, resolver.invokeStatic(PRESET_BIG_OBJECT), true, result);
        addPresetIfValid(resolver, resolver.invokeStatic(PRESET_MIDDLE_OBJECT), true, result);
        addPresetIfValid(resolver, resolver.invokeStatic(PRESET_SMALL_OBJECT), true, result);
        return List.copyOf(result);
    }

    /**
     * Reads user-saved {@code MeshGeneratePreset} entries from Cubism's native XML preset file.
     *
     * @param resolver verified host member resolver for the editor-model slice
     * @return immutable list of user-saved Auto-Mesh presets
     */
    public static List<AutoMeshPreset> readUserPresets(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        requireAliases(
                resolver,
                "Native Auto-Mesh user presets",
                PRESET_CLASS,
                PRESET_VERSION,
                PRESET_LIST,
                PRESET_SETTING_CLASS,
                PRESET_SETTING_SETTING,
                PRESET_SETTING_NAME,
                PRESET_STORE_INSTANCE,
                PRESET_STORE_FILE,
                SERIALIZE_INSTANCE,
                SERIALIZE_READ_XML_FILE,
                SETTING_CLASS,
                SETTING_OUTER_DENSITY,
                SETTING_INNER_DENSITY,
                SETTING_MARGIN,
                SETTING_INNER_MARGIN,
                SETTING_MIN_MARGIN,
                SETTING_DENSITY_SCALE,
                SETTING_MIN_BOUNDS_PT,
                SETTING_THRESHOLD_ALPHA);
        final Object store = resolver.readStaticField(PRESET_STORE_INSTANCE);
        if (store == null) {
            return List.of();
        }
        final Object fileObj = resolver.invoke(PRESET_STORE_FILE, store);
        if (!(fileObj instanceof File file) || !file.exists()) {
            return List.of();
        }
        final Object serializer = resolver.readStaticField(SERIALIZE_INSTANCE);
        if (serializer == null) {
            return List.of();
        }
        final Object deserialized = resolver.invoke(SERIALIZE_READ_XML_FILE, serializer, file, null);
        if (deserialized == null || !resolver.isInstance(PRESET_CLASS, deserialized)) {
            return List.of();
        }
        if (resolver.invoke(PRESET_VERSION, deserialized) == null) {
            return List.of();
        }
        final Object listObj = resolver.invoke(PRESET_LIST, deserialized);
        if (!(listObj instanceof Iterable<?> entries)) {
            return List.of();
        }
        final List<AutoMeshPreset> result = new ArrayList<>();
        for (Object entry : entries) {
            addPresetIfValid(resolver, entry, false, result);
        }
        return List.copyOf(result);
    }

    private static void addPresetIfValid(
            final VerifiedMemberResolver resolver,
            final Object presetSetting,
            final boolean builtIn,
            final List<AutoMeshPreset> out) {
        if (presetSetting == null || !resolver.isInstance(PRESET_SETTING_CLASS, presetSetting)) {
            return;
        }
        final Object nameObj = resolver.invoke(PRESET_SETTING_NAME, presetSetting);
        final Object settingObj = resolver.invoke(PRESET_SETTING_SETTING, presetSetting);
        if (!(nameObj instanceof String name) || name.isBlank()) {
            return;
        }
        if (settingObj == null || !resolver.isInstance(SETTING_CLASS, settingObj)) {
            return;
        }
        out.add(new AutoMeshPreset(name, readMeshGenerateSetting(resolver, settingObj), builtIn));
    }

    private static NativeAutoMeshOptions readMeshGenerateSetting(
            final VerifiedMemberResolver resolver, final Object setting) {
        final int outerDensity = requireInt(resolver.invoke(SETTING_OUTER_DENSITY, setting), "outerDensity");
        final int innerDensity = requireInt(resolver.invoke(SETTING_INNER_DENSITY, setting), "innerDensity");
        final int margin = requireInt(resolver.invoke(SETTING_MARGIN, setting), "margin");
        final int innerMargin = requireInt(resolver.invoke(SETTING_INNER_MARGIN, setting), "innerMargin");
        final int minMargin = requireInt(resolver.invoke(SETTING_MIN_MARGIN, setting), "minMargin");
        final float densityScale = requireFloat(resolver.invoke(SETTING_DENSITY_SCALE, setting), "densityScale");
        final int minBoundsPt = requireInt(resolver.invoke(SETTING_MIN_BOUNDS_PT, setting), "minBoundsPt");
        final int thresholdAlpha = requireInt(resolver.invoke(SETTING_THRESHOLD_ALPHA, setting), "thresholdAlpha");
        return new NativeAutoMeshOptions(
                outerDensity, innerDensity, margin, innerMargin, minMargin, densityScale, minBoundsPt, thresholdAlpha);
    }

    private static Object requireExtension(
            final VerifiedMemberResolver resolver,
            final Object source,
            final String classAlias,
            final String unavailableMessage) {
        final Object extension = findExtension(resolver, source, classAlias);
        if (extension == null) {
            throw new UnsupportedOperationException(unavailableMessage);
        }
        return extension;
    }

    private static Object findExtension(
            final VerifiedMemberResolver resolver, final Object source, final String classAlias) {
        final Object extensions = resolver.invoke(EXTENSIONS, source);
        if (!(extensions instanceof Iterable<?> iterable)) {
            return null;
        }
        for (Object extension : iterable) {
            if (extension != null && resolver.isInstance(classAlias, extension)) {
                return extension;
            }
        }
        return null;
    }

    private static void requireAliases(
            final VerifiedMemberResolver resolver, final String feature, final String... aliases) {
        for (String alias : aliases) {
            if (!resolver.hasAlias(alias)) {
                throw new UnsupportedOperationException(
                        feature + " is unavailable on this Cubism host (missing selector: " + alias + ").");
            }
        }
    }

    private static boolean requireBoolean(final Object value, final String label) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        throw new IllegalStateException("Expected boolean for " + label + ", got " + value);
    }

    private static int requireInt(final Object value, final String label) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException("Expected integer for " + label + ", got " + value);
    }

    private static float requireFloat(final Object value, final String label) {
        if (value instanceof Number number) {
            return number.floatValue();
        }
        throw new IllegalStateException("Expected float for " + label + ", got " + value);
    }
}
