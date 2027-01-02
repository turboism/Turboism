package dev.turboism.exportsettings.host;

import static dev.turboism.exportsettings.host.ProtectedExportHostVocabulary.*;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.ProtectedExportVerificationManifest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Package-private version capability gates and verified alias sets for
 * {@link VerifiedProtectedExportHostOperations}.
 */
final class ProtectedExportHostVersionGates {

    private ProtectedExportHostVersionGates() {}

    private static final Set<String> METHOD_ALIASES_USED = Set.of(
            APP_INSTANCE,
            CURRENT_DOCUMENT,
            CURRENT_PROJECT,
            COMMAND_OPEN,
            COMMAND_CLOSE,
            MAIN_FRAME_CTRL,
            MAIN_FRAME,
            PROJECT_CHILDREN,
            DOC_MODEL_SOURCE,
            DOC_FILE_CONTENT,
            DOC_SELECTOR,
            DOC_EDIT_MODE_CURRENT,
            DOC_EDIT_MODE_MAIN,
            DOC_MARK_SAVED,
            DOC_FILE,
            DOC_UNDO,
            FILE_CONTENT_FILE,
            FILE_CONTENT_MODIFIED,
            UNDO_POSITION,
            UNDO_EDIT_COUNT,
            UNDO_CAN_UNDO,
            SELECTOR_CLEAR,
            SELECTOR_SELECTED,
            SELECTOR_SELECTED_COUNT,
            SELECTOR_ADD_SOURCE,
            SELECTOR_SELECTED_DEFORMERS,
            EDIT_MODE_APPLY,
            MS_DOCUMENT,
            MS_HANDLER,
            MODEL_HANDLER_BAKE_DEFORMER,
            MS_INSTANCE,
            MS_DEFORMERS,
            MS_OBJECTS,
            MS_ART_MESHES,
            MS_PARTS,
            MS_ROOT_PART,
            MS_PARAMETERS,
            MS_PHYSICS,
            MS_MOTION_SYNC,
            MS_GUID,
            MS_SAVE_MODEL,
            MS_CONTAIN_MULTIPLY,
            MS_CONTAIN_SCREEN,
            MS_CONTAIN_MORPH,
            MS_CONTAIN_MORPH_ENH,
            MS_CONTAIN_ADVANCED_BLEND,
            MS_CONTAIN_ART_PATH,
            MS_CONTAIN_ALIAS,
            MS_CONTAIN_INVERT_CLIP,
            MS_CONTAIN_QUAD,
            MS_CONTAIN_OFFSCREEN,
            MS_CONTAIN_MOTION_SYNC,
            MS_CONTAIN_MOTION_SYNC_FIX,
            SOURCE_MORPH_SET,
            SOURCE_EXT_MORPH_SET,
            SOURCE_EXTENSIONS,
            MORPH_SET_TARGETS,
            MODEL_PARAMETER_SET,
            SOURCE_GUID,
            SOURCE_ID,
            SOURCE_LOCAL_NAME,
            SOURCE_SET_LOCAL_NAME,
            SOURCE_GRID,
            SOURCE_EXT_GRID,
            GRID_BINDINGS,
            BINDING_EXT_TYPE,
            BINDING_ILLEGAL,
            BINDING_PARAMETER_ID,
            BINDING_KEYS,
            PART_CHILD_GUIDS,
            GLUE_TARGET_A,
            GLUE_TARGET_B,
            SOURCE_TARGET_DEFORMER,
            DRAWABLE_CLIP_GUIDS,
            DRAWABLE_INVERT_CLIP,
            ART_PATH_BRUSH,
            ALIAS_REFERENCE,
            ALIAS_CLIP_GUIDS,
            ALIAS_INVERT_CLIP,
            ALIAS_USE_OFFSCREEN,
            ALIAS_COLOR_COMPOSITION,
            ALIAS_ALPHA_COMPOSITION,
            ALIAS_CIRCULATED,
            PART_CLIP_GUIDS,
            PART_INVERT_CLIP,
            PART_USE_OFFSCREEN,
            PART_COLOR_COMPOSITION,
            PART_ALPHA_COMPOSITION,
            PHYSICS_SETTINGS_GUID,
            PHYSICS_SETTINGS_ID,
            PHYSICS_SETTINGS_NAME,
            PHYSICS_SETTINGS_SET_NAME,
            PHYSICS_SETTINGS_SET_ID,
            PHYSICS_SETTING_ID_CREATE,
            PHYSICS_SETTINGS_ENABLE,
            PHYSICS_SETTINGS_INPUTS,
            PHYSICS_SETTINGS_OUTPUTS,
            PHYSICS_SETTINGS_VERTICES,
            PHYSICS_SETTINGS_TOTAL_ANGLE,
            PHYSICS_SETTINGS_NORM_POS_MIN,
            PHYSICS_SETTINGS_NORM_POS_DEFAULT,
            PHYSICS_SETTINGS_NORM_POS_MAX,
            PHYSICS_SETTINGS_NORM_ANGLE_MIN,
            PHYSICS_SETTINGS_NORM_ANGLE_DEFAULT,
            PHYSICS_SETTINGS_NORM_ANGLE_MAX,
            PHYSICS_INPUT_SOURCE,
            PHYSICS_INPUT_WEIGHT,
            PHYSICS_INPUT_TYPE,
            PHYSICS_INPUT_REVERSE,
            PHYSICS_INPUT_ANGLE_SCALE,
            PHYSICS_INPUT_TRANSLATION_SCALE,
            PHYSICS_OUTPUT_DESTINATION,
            PHYSICS_OUTPUT_VERTEX_INDEX,
            PHYSICS_OUTPUT_WEIGHT,
            PHYSICS_OUTPUT_TYPE,
            PHYSICS_OUTPUT_REVERSE,
            PHYSICS_OUTPUT_ANGLE_SCALE,
            PHYSICS_OUTPUT_TRANSLATION_SCALE,
            PHYSICS_OUTPUT_BELOW_MINIMUM,
            PHYSICS_OUTPUT_EXCEEDED_MAXIMUM,
            PHYSICS_VERTEX_POSITION,
            PHYSICS_VERTEX_MOBILITY,
            PHYSICS_VERTEX_DELAY,
            PHYSICS_VERTEX_ACCELERATION,
            PHYSICS_VERTEX_RADIUS,
            VECTOR2_X,
            VECTOR2_Y,
            PARAMETER_SOURCE_GUID,
            MS_PHYSICS_SETTINGS_SET,
            PHYSICS_SET_GRAVITY,
            PHYSICS_SET_WIND,
            PHYSICS_SET_FPS,
            PHYSICS_SET_SELECTED,
            MOTION_SYNC_GUID,
            MOTION_SYNC_ID,
            MOTION_SYNC_ID_FIELD,
            MOTION_SYNC_NAME,
            MOTION_SYNC_SET_NAME,
            MOTION_SYNC_ID_CREATE,
            MOTION_SYNC_MAPPING,
            MOTION_SYNC_POSTPROC,
            MOTION_SYNC_VERSION,
            MOTION_SYNC_MAPPING_CHECKSUM,
            MOTION_SYNC_POSTPROC_CHECKSUM,
            DEFORMER_GUID,
            DEFORMER_TARGET,
            DEFORMER_CHILDREN,
            DRAWABLE_ID_GET,
            DRAWABLE_ID_SET,
            DRAWABLE_ID_CREATE,
            GUID_UUID,
            ID_STRING,
            PARAMETER_SET_PARAMETERS,
            PARAMETER_INSTANCE_VALUE,
            PARAMETER_INSTANCE_ID,
            PARAMETER_INSTANCE_SET_VALUE,
            MODEL_REINIT_EXE,
            MODEL_ART_MESHES,
            ART_MESH_INSTANCE_SOURCE,
            ART_MESH_INSTANCE_FORM,
            ART_MESH_FORM_POSITIONS,
            PARAMETER_SOURCE_ID,
            PARAMETER_SOURCE_NAME,
            PARAMETER_SOURCE_MIN,
            PARAMETER_SOURCE_MAX,
            PARAMETER_SOURCE_DEFAULT,
            PARAMETER_SOURCE_REPEAT,
            DIALOG_MODEL_SOURCE,
            DRIVER_INSTANCE,
            DRIVER_EXPORT,
            FILE_CACHE_INSTANCE,
            FILE_CACHE_HANDLES,
            FILE_CACHE_BY_FILE,
            FILE_CACHE_REMOVE,
            FILE_HANDLE_FILE,
            FILE_HANDLE_LOADER,
            FILE_HANDLE_LISTENERS,
            FILE_HANDLE_UNLOAD,
            FILE_HANDLE_RELEASE,
            EXPORTER_ENTRY,
            EXPORTER_MOC3_CHOOSER,
            EXPORTER_MOC3_CONTINUATION,
            EXPORTER_GATED_CHOOSER,
            EXPORTER_GATED_CONTINUATION);
    private static final Set<String> CLASS_ALIASES_REQUIRED = Set.of(
            APP_CONTROLLER_CLASS,
            PROJECT_CLASS,
            MAIN_FRAME_CTRL_CLASS,
            DOCUMENT_CLASS,
            FILE_CONTENT_CLASS,
            UNDO_CLASS,
            SELECTOR_INTERFACE,
            SELECTOR_CLASS,
            EDIT_MODE_BASE_CLASS,
            EDIT_MODE_CLASS,
            MODEL_SOURCE_CLASS,
            MODEL_HANDLER_CLASS,
            MODEL_CLASS,
            DEFORMER_CLASS,
            WARP_CLASS,
            ROTATION_CLASS,
            ART_MESH_CLASS,
            PART_CLASS,
            PARAMETER_CLASS,
            DRAWABLE_CLASS,
            GLUE_CLASS,
            CONTROLLABLE_CLASS,
            ART_PATH_CLASS,
            ALIAS_CLASS,
            PHYSICS_SETTINGS_CLASS,
            PHYSICS_SETTING_ID_CLASS,
            MOTION_SYNC_CLASS,
            MOTION_SYNC_ID_CLASS,
            DRAWABLE_ID_CLASS,
            PARAMETER_ID_CLASS,
            GUID_CLASS,
            ID_CLASS,
            PARAMETER_SET_CLASS,
            PARAMETER_INSTANCE_CLASS,
            ART_MESH_INSTANCE_CLASS,
            ART_MESH_FORM_CLASS,
            GRID_CLASS,
            BINDING_CLASS,
            EXT_TYPE_CLASS,
            MORPH_SET_CLASS,
            DIALOG_CLASS,
            DRIVER_CLASS,
            FILE_CACHE_CLASS,
            FILE_HANDLE_CLASS,
            EXPORTER_OWNER_CLASS);

    /** Aliases independently required by this implementation, not copied from its trust manifest. */
    public static final Set<String> REQUIRED_ALIASES = requiredAliases();

    static Set<String> requiredAliases() {
        final java.util.HashSet<String> aliases = new java.util.HashSet<>(METHOD_ALIASES_USED);
        aliases.addAll(CLASS_ALIASES_REQUIRED);
        return Set.copyOf(aliases);
    }

    /**
     * Exact non-class aliases invoked by this implementation.
     *
     * @return the method aliases used
     */
    public static Set<String> methodAliasesUsed() {
        return METHOD_ALIASES_USED;
    }

    /**
     * Exact class aliases used for runtime type validation by this implementation.
     *
     * @return the class aliases used
     */
    public static Set<String> classAliasesUsed() {
        return CLASS_ALIASES_REQUIRED;
    }

    /**
     * Exact required alias roster for a reviewed Cubism Editor version, derived from the
     * verified manifest records. Unreviewed versions fall back to the full roster so
     * {@link VerifiedMemberResolver#authorizes} continues to fail closed.
     *
     * @param cubismVersion exact Cubism Editor version string
     * @return immutable required alias roster for {@code cubismVersion}
     */
    public static Set<String> requiredAliasesFor(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        return ProtectedExportVerificationManifest.aliasesForVersion(cubismVersion)
                .orElse(REQUIRED_ALIASES);
    }

    /**
     * Exact non-class aliases invoked by this implementation on {@code cubismVersion}.
     *
     * @param cubismVersion exact Cubism Editor version string
     * @return immutable non-class alias set admitted for {@code cubismVersion}
     */
    public static Set<String> methodAliasesUsedFor(final String cubismVersion) {
        return intersect(METHOD_ALIASES_USED, requiredAliasesFor(cubismVersion));
    }

    /**
     * Exact class aliases used for runtime type validation on {@code cubismVersion}.
     *
     * @param cubismVersion exact Cubism Editor version string
     * @return immutable class alias set admitted for {@code cubismVersion}
     */
    public static Set<String> classAliasesUsedFor(final String cubismVersion) {
        return intersect(CLASS_ALIASES_REQUIRED, requiredAliasesFor(cubismVersion));
    }

    /**
     * Admitted {@code contain*} feature gates for {@code cubismVersion}.
     *
     * @param cubismVersion exact Cubism Editor version string
     * @return immutable map of admitted feature-gate aliases to stable feature tokens
     */
    public static Map<String, String> featureGatesFor(final String cubismVersion) {
        return featureGatesForAliases(requiredAliasesFor(cubismVersion));
    }

    private static Set<String> intersect(final Set<String> aliases, final Set<String> admitted) {
        final java.util.HashSet<String> retained = new java.util.HashSet<>(aliases);
        retained.retainAll(admitted);
        return Set.copyOf(retained);
    }

    /**
     * The model source's own {@code contain*} gates — the host's semantic answer
     * to feature content the object census cannot see. Each predicate maps to a
     * stable family token. Detected families are pass-through content: the flag
     * set is pinned in the census, never a rejection reason by itself.
     */
    private static final Map<String, String> FEATURE_GATES = featureGates();

    /**
     * Table flag stating the reviewed record carries the legacy protected-export surface — the
     * selector roster without the alias and part-clipping family.
     *
     * <p>The {@code protected-export} table states the admission per version, so a newly reviewed
     * release declares its own row instead of inheriting an inlined range.</p>
     */
    private static final String LEGACY_SURFACE_FLAG = "legacySurface";

    /**
     * Table flag stating the reviewed record carries the MotionSync correction selectors
     * ({@code containMotionSyncSettingNeedCorrection} and {@code getMotionSyncVersion}).
     */
    private static final String MOTION_SYNC_CORRECTION_FLAG = "motionSyncCorrection";

    /** Reviewed table that states the legacy protected-export surface per version. */
    private static final String TABLE = "protected-export";

    /** Reviewed versions the table declares, used to refuse an unreviewed version. */
    private static final Set<String> REVIEWED_VERSIONS =
            TargetClassTable.load(TABLE).keySet();

    /**
     * @param cubismVersion the exact host version the resolver bound to
     * @return whether the reviewed table states the legacy surface on that version
     */
    static boolean legacySurface(final String cubismVersion) {
        return REVIEWED_VERSIONS.contains(cubismVersion)
                && TargetClassTable.flag(TABLE, cubismVersion, LEGACY_SURFACE_FLAG);
    }

    /**
     * @param cubismVersion the exact host version the resolver bound to
     * @return whether the reviewed table states the MotionSync correction selectors on that version
     */
    static boolean motionSyncCorrection(final String cubismVersion) {
        return !REVIEWED_VERSIONS.contains(cubismVersion)
                || TargetClassTable.flag(TABLE, cubismVersion, MOTION_SYNC_CORRECTION_FLAG);
    }

    static Map<String, String> featureGates() {
        return ProtectedExportHostVocabulary.featureGates();
    }

    static Map<String, String> featureGatesForAliases(final Set<String> admittedAliases) {
        final Map<String, String> admitted = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : FEATURE_GATES.entrySet()) {
            if (admittedAliases.contains(entry.getKey())) {
                admitted.put(entry.getKey(), entry.getValue());
            }
        }
        return java.util.Collections.unmodifiableMap(admitted);
    }
}
