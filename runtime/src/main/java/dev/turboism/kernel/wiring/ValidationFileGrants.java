package dev.turboism.kernel.wiring;

import dev.turboism.home.PluginHomePaths;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.userfile.UserFileGrantSource;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Validation-only grant pinning for the model-import-3d persistence job (G2 2026-09-28).
 *
 * <p>A grant exists only inside a validation launch that sets both opt-in properties:
 * {@code turboism.validation.mi3d.persistenceSave=true} and a supported
 * {@code turboism.validation.mi3d.mode}. Every other launch resolves unavailable.</p>
 *
 * <p>An enabled launch grants one exact probe plugin, request ID, WRITE mode, ONE_OPERATION
 * lifetime, and the single {@code cmo3} extension. The target path always derives from this
 * runtime's own plugin state directory, never from a caller-supplied name. Grant-time path checks
 * are a pre-flight only: the use-point, one-operation, and REJECT_EXISTING guards revalidate at
 * execute time.</p>
 */
public final class ValidationFileGrants {

    /** Base validation probe plugin ID. */
    public static final String PLUGIN_ID = "dev.turboism.validation.model-import-3d";
    /** Request ID for the base persistence-save validation probe. */
    public static final String REQUEST_ID = "mi3d-t014-persistence-save";
    /** Target file name for the base persistence-save validation probe. */
    public static final String FILE_NAME = "mi3d-t014-model.cmo3";
    /** Request ID for the cube persistence-save validation probe. */
    public static final String CUBE_REQUEST_ID = "mi3d-cube-persistence-save";
    /** Target file name for the cube persistence-save validation probe. */
    public static final String CUBE_FILE_NAME = "mi3d-cube-model.cmo3";
    /** Apple user-entry validation probe plugin ID. */
    public static final String APPLE_PLUGIN_ID = "dev.turboism.validation.model-import-3d-user-entry";
    /** Request ID for the apple menu save validation probe. */
    public static final String APPLE_REQUEST_ID = "mi3d-apple-menu-save";
    /** Target file name for the apple menu save validation probe. */
    public static final String APPLE_FILE_NAME = "mi3d-apple-model.cmo3";
    /** Request ID for the surface menu save validation probe. */
    public static final String SURFACE_REQUEST_ID = "mi3d-surface-menu-save";
    /** Target file name for the surface menu save validation probe. */
    public static final String SURFACE_FILE_NAME = "mi3d-surface-model.cmo3";
    /** Request ID for the XYZ menu save validation probe. */
    public static final String XYZ_REQUEST_ID = "mi3d-xyz-menu-save";
    /** Target file name for the XYZ menu save validation probe. */
    public static final String XYZ_FILE_NAME = "mi3d-xyz-model.cmo3";
    /** Native character validation probe plugin ID. */
    public static final String CHARACTER_PLUGIN_ID = "dev.turboism.validation.native-character";
    /** Request ID for the native character save validation probe. */
    public static final String CHARACTER_REQUEST_ID = "native-character-save";
    /** Target file name for the native character save validation probe. */
    public static final String CHARACTER_FILE_NAME = "native-character.cmo3";

    /** Opt-in switch that gates every validation grant in this class. */
    public static final String SAVE_PROPERTY = "turboism.validation.mi3d.persistenceSave";
    /** Selects the probe profile of this validation launch. */
    public static final String MODE_PROPERTY = "turboism.validation.mi3d.mode";

    /** Only this exact value enables a probe property. */
    private static final String OPT_IN_VALUE = "true";

    private static final String VALIDATION_PROPERTY_PREFIX = "turboism.validation.mi3d.";
    private static final String EQUIVALENT_SLOT_PROBE_PROPERTY = VALIDATION_PROPERTY_PREFIX + "equivalentSlotProbe";
    private static final String PARTITION_BOUND_PROBE_PROPERTY = VALIDATION_PROPERTY_PREFIX + "partitionBoundProbe";
    private static final String MESH_START_INDEX_PROPERTY = VALIDATION_PROPERTY_PREFIX + "meshStartIndex";
    private static final String MESH_END_INDEX_PROPERTY = VALIDATION_PROPERTY_PREFIX + "meshEndIndex";
    private static final String MESH_EDITING_PROBE_PROPERTY = VALIDATION_PROPERTY_PREFIX + "meshEditingProbe";
    private static final String ORIGINAL_MESH_EDITING_PROPERTY = VALIDATION_PROPERTY_PREFIX + "originalMeshEditing";
    private static final String MESH_EDITING_COMMIT_SAVE_PROPERTY =
            VALIDATION_PROPERTY_PREFIX + "meshEditingCommitSave";
    private static final String XYZ_PROBE_PROPERTY = VALIDATION_PROPERTY_PREFIX + "xyzProbe";

    /** Mesh indices that the partition-bound probe pins on the host side. */
    private static final String MESH_START_INDEX = "26";

    private static final String MESH_END_INDEX = "27";

    private static final String NATIVE_CHARACTER_MODE = "native-character-save";
    private static final String APPLE_DERIVED_MODE = "apple-derived-save";
    private static final String APPLE_ALL_MESH_EDIT_MODE = "apple-all-mesh-edit";
    private static final String APPLE_MENU_EDITABILITY_COMPACT_MODE = "apple-menu-editability-compact";
    private static final String INTERPOLATION_WITNESS_MODE = "interpolation-witness-save";
    private static final String CUBE_XYZ_MENU_MODE = "cube-xyz-menu-save";
    private static final String PERSISTENCE_SAVE_MODE = "persistence-save";
    private static final String CUBE_PERSISTENCE_SAVE_MODE = "cube-persistence-save";
    private static final String CUBE_ATLAS_SAVE_MODE = "cube-atlas-save";
    private static final String CAT_VERTEX_SAVE_MODE = "cat-vertex-save";
    private static final String CAT_OPTIMIZED_SAVE_MODE = "cat-optimized-save";
    private static final String CAT_ADAPTIVE_SAVE_MODE = "cat-adaptive-save";
    private static final String CAT_COST_SAVE_MODE = "cat-cost-save";
    private static final String CAT_DEFAULT_SERIALIZATION_MODE = "cat-default-serialization";
    private static final String APPLE_MENU_SAVE_MODE = "apple-menu-save";
    private static final String APPLE_MENU_SAVE_COMPACT_MODE = "apple-menu-save-compact";
    private static final String APPLE_MENU_ATLAS_SAVE_COMPACT_MODE = "apple-menu-atlas-save-compact";
    private static final String PLANE_MENU_SAVE_MODE = "plane-menu-save";
    private static final String SEAM_MENU_SAVE_MODE = "seam-menu-save";
    private static final String PLANE_MENU_ATLAS_SAVE_MODE = "plane-menu-atlas-save";
    private static final String SEAM_MENU_ATLAS_SAVE_MODE = "seam-menu-atlas-save";

    private static final String CAT_REQUEST_ID = "mi3d-cat-menu-save";
    private static final String CAT_FILE_NAME = "mi3d-cat-model.cmo3";
    private static final String INTERPOLATION_REQUEST_ID = "mi3d-interpolation-save";
    private static final String INTERPOLATION_FILE_NAME = "mi3d-interpolation-model.cmo3";

    private static final String PERSISTENCE_DIRECTORY = "persistence";
    private static final String GRANTED_EXTENSION = "cmo3";

    /**
     * Modes that any probed plugin identity may request. The base probe plugin alone accepts the
     * remaining persistence modes, so a stale profile name cannot widen another identity's grants.
     */
    private static final Set<String> SHARED_MODES = Set.of(
            NATIVE_CHARACTER_MODE,
            APPLE_MENU_SAVE_MODE,
            APPLE_MENU_SAVE_COMPACT_MODE,
            APPLE_MENU_ATLAS_SAVE_COMPACT_MODE,
            APPLE_MENU_EDITABILITY_COMPACT_MODE,
            PLANE_MENU_SAVE_MODE,
            SEAM_MENU_SAVE_MODE,
            PLANE_MENU_ATLAS_SAVE_MODE,
            SEAM_MENU_ATLAS_SAVE_MODE,
            CUBE_XYZ_MENU_MODE,
            INTERPOLATION_WITNESS_MODE,
            APPLE_ALL_MESH_EDIT_MODE,
            APPLE_DERIVED_MODE,
            CAT_VERTEX_SAVE_MODE,
            CAT_OPTIMIZED_SAVE_MODE,
            CAT_ADAPTIVE_SAVE_MODE,
            CAT_COST_SAVE_MODE,
            CAT_DEFAULT_SERIALIZATION_MODE);

    /** One pinned request identity and archive name granted by a validation mode. */
    private record Profile(String requestId, String fileName) {}

    private static final Profile BASE_PROFILE = new Profile(REQUEST_ID, FILE_NAME);
    private static final Profile CUBE_PROFILE = new Profile(CUBE_REQUEST_ID, CUBE_FILE_NAME);
    private static final Profile APPLE_PROFILE = new Profile(APPLE_REQUEST_ID, APPLE_FILE_NAME);
    private static final Profile SURFACE_PROFILE = new Profile(SURFACE_REQUEST_ID, SURFACE_FILE_NAME);

    private ValidationFileGrants() {}

    /**
     * Resolves the non-interactive validation grant source for a probed plugin identity.
     *
     * @param pluginId plugin identifier
     * @param paths resolved plugin home directories
     * @return a pinned grant source when validation opt-in properties match, or an unavailable source
     */
    public static UserFileGrantSource source(final String pluginId, final PluginHomePaths paths) {
        Objects.requireNonNull(pluginId, "pluginId");
        if (!isProbedPluginId(pluginId) || !isOptedIn(SAVE_PROPERTY)) {
            return UserFileGrantSource.unavailable();
        }
        final String mode = System.getProperty(MODE_PROPERTY, "");
        // Keep the native character identity isolated from every other profile.
        if (CHARACTER_PLUGIN_ID.equals(pluginId) && !NATIVE_CHARACTER_MODE.equals(mode)) {
            return UserFileGrantSource.unavailable();
        }
        final Profile profile = profileFor(pluginId, mode);
        if (profile == null || (!SHARED_MODES.contains(mode) && !PLUGIN_ID.equals(pluginId))) {
            return UserFileGrantSource.unavailable();
        }
        final Path stateDir = Objects.requireNonNull(paths, "paths").stateDir();
        return request ->
                CompletableFuture.completedFuture(grant(request, stateDir, profile.requestId(), profile.fileName()));
    }

    private static boolean isProbedPluginId(final String pluginId) {
        return PLUGIN_ID.equals(pluginId) || APPLE_PLUGIN_ID.equals(pluginId) || CHARACTER_PLUGIN_ID.equals(pluginId);
    }

    /** True only when this launch sets the property to the exact opt-in value. */
    private static boolean isOptedIn(final String property) {
        return OPT_IN_VALUE.equals(System.getProperty(property));
    }

    private static Profile profileFor(final String pluginId, final String mode) {
        return switch (mode) {
            case NATIVE_CHARACTER_MODE ->
                CHARACTER_PLUGIN_ID.equals(pluginId) ? new Profile(CHARACTER_REQUEST_ID, CHARACTER_FILE_NAME) : null;
            case CAT_VERTEX_SAVE_MODE,
                    CAT_OPTIMIZED_SAVE_MODE,
                    CAT_ADAPTIVE_SAVE_MODE,
                    CAT_COST_SAVE_MODE,
                    CAT_DEFAULT_SERIALIZATION_MODE ->
                APPLE_PLUGIN_ID.equals(pluginId) ? new Profile(CAT_REQUEST_ID, CAT_FILE_NAME) : null;
            case APPLE_DERIVED_MODE -> APPLE_PLUGIN_ID.equals(pluginId) ? APPLE_PROFILE : null;
            case APPLE_ALL_MESH_EDIT_MODE -> appleAllMeshEditProfile(pluginId);
            case APPLE_MENU_EDITABILITY_COMPACT_MODE -> appleMenuEditabilityProfile(pluginId);
            case INTERPOLATION_WITNESS_MODE ->
                APPLE_PLUGIN_ID.equals(pluginId)
                        ? new Profile(INTERPOLATION_REQUEST_ID, INTERPOLATION_FILE_NAME)
                        : null;
            case CUBE_XYZ_MENU_MODE ->
                APPLE_PLUGIN_ID.equals(pluginId) && isOptedIn(XYZ_PROBE_PROPERTY)
                        ? new Profile(XYZ_REQUEST_ID, XYZ_FILE_NAME)
                        : null;
            case APPLE_MENU_SAVE_MODE, APPLE_MENU_SAVE_COMPACT_MODE, APPLE_MENU_ATLAS_SAVE_COMPACT_MODE ->
                APPLE_PLUGIN_ID.equals(pluginId) ? APPLE_PROFILE : null;
            case PLANE_MENU_SAVE_MODE, SEAM_MENU_SAVE_MODE, PLANE_MENU_ATLAS_SAVE_MODE, SEAM_MENU_ATLAS_SAVE_MODE ->
                APPLE_PLUGIN_ID.equals(pluginId) ? SURFACE_PROFILE : null;
            case PERSISTENCE_SAVE_MODE -> BASE_PROFILE;
            case CUBE_PERSISTENCE_SAVE_MODE, CUBE_ATLAS_SAVE_MODE -> CUBE_PROFILE;
            default -> null;
        };
    }

    private static Profile appleAllMeshEditProfile(final String pluginId) {
        if (!APPLE_PLUGIN_ID.equals(pluginId)
                || !isOptedIn(EQUIVALENT_SLOT_PROBE_PROPERTY)
                || !isOptedIn(PARTITION_BOUND_PROBE_PROPERTY)
                || !MESH_START_INDEX.equals(System.getProperty(MESH_START_INDEX_PROPERTY))
                || !MESH_END_INDEX.equals(System.getProperty(MESH_END_INDEX_PROPERTY))) {
            return null;
        }
        return APPLE_PROFILE;
    }

    private static Profile appleMenuEditabilityProfile(final String pluginId) {
        if (!APPLE_PLUGIN_ID.equals(pluginId)
                || !isOptedIn(MESH_EDITING_PROBE_PROPERTY)
                || !isOptedIn(ORIGINAL_MESH_EDITING_PROPERTY)
                || !isOptedIn(MESH_EDITING_COMMIT_SAVE_PROPERTY)) {
            return null;
        }
        return APPLE_PROFILE;
    }

    private static UserFileGrantSource.Decision grant(
            final UserFileRequest request, final Path stateDir, final String requestId, final String fileName) {
        if (!requestId.equals(request.id())
                || request.mode() != UserFileMode.WRITE
                || request.lifetime() != UserFileLifetime.ONE_OPERATION
                || !request.allowedExtensions().equals(List.of(GRANTED_EXTENSION))) {
            return UserFileGrantSource.Decision.unavailable();
        }
        try {
            final Path state = stateDir.toAbsolutePath().normalize();
            // The granted target must stay inside the real task home: the whole
            // state path chain must be symlink-free and the persistence
            // directory, if it already exists, must be a real directory.
            for (Path p = state; p != null; p = p.getParent()) {
                if (Files.isSymbolicLink(p)) {
                    return UserFileGrantSource.Decision.unavailable();
                }
            }
            if (!Files.isDirectory(state, LinkOption.NOFOLLOW_LINKS)) {
                return UserFileGrantSource.Decision.unavailable();
            }
            final Path parent = state.resolve(PERSISTENCE_DIRECTORY);
            if (Files.exists(parent, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
                return UserFileGrantSource.Decision.unavailable();
            }
            final Path target = parent.resolve(fileName);
            // No overwrite at grant time either — including a dangling symlink.
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                return UserFileGrantSource.Decision.unavailable();
            }
            return UserFileGrantSource.Decision.selected(target);
        } catch (RuntimeException failure) {
            return UserFileGrantSource.Decision.unavailable();
        }
    }
}
