package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import java.util.Objects;

/**
 * Regenerates meshes for the selected ArtMeshes in mesh-editor mode using explicit mesh-generation
 * settings without opening a dialog.
 *
 * <p>When any of the five optional {@code MeshGenerateSetting} fields ({@code innerMargin},
 * {@code minMargin}, {@code densityScale}, {@code minBoundsPt}, {@code thresholdAlpha}) is
 * {@code null}, the executor leaves that setting untouched on each target ArtMesh.</p>
 *
 * @param outerDensity outer polygon density (must be &gt; 0)
 * @param innerDensity inner polygon density (must be &gt;= 0)
 * @param margin outer polygon margin in pixels (must be &gt;= 0)
 * @param innerMargin optional inner polygon margin in pixels (when non-null, must be &gt;= 0)
 * @param minMargin optional minimum contour margin in pixels (when non-null, must be &gt;= 0)
 * @param densityScale optional global density multiplier (when non-null, must be finite and &gt; 0)
 * @param minBoundsPt optional minimum bounding polygon vertex count (when non-null, must be &gt;= 0)
 * @param thresholdAlpha optional alpha threshold in {@code [0, 255]} (when non-null, must be in {@code [0, 255]})
 */
@CubismEditor
public record EditorGenerateMeshInMeshEditorModeRequest(
        int outerDensity,
        int innerDensity,
        int margin,
        Integer innerMargin,
        Integer minMargin,
        Float densityScale,
        Integer minBoundsPt,
        Integer thresholdAlpha)
        implements EditorParameterizedRequest {

    /**
     * Validates that all required and non-null optional mesh-generation parameters are within valid bounds.
     *
     * @param outerDensity outer polygon density (must be &gt; 0)
     * @param innerDensity inner polygon density (must be &gt;= 0)
     * @param margin outer polygon margin in pixels (must be &gt;= 0)
     * @param innerMargin optional inner polygon margin in pixels (when non-null, must be &gt;= 0)
     * @param minMargin optional minimum contour margin in pixels (when non-null, must be &gt;= 0)
     * @param densityScale optional global density multiplier (when non-null, must be finite and &gt; 0)
     * @param minBoundsPt optional minimum bounding polygon vertex count (when non-null, must be &gt;= 0)
     * @param thresholdAlpha optional alpha threshold in {@code [0, 255]} (when non-null, must be in {@code [0, 255]})
     */
    public EditorGenerateMeshInMeshEditorModeRequest {
        if (outerDensity <= 0) {
            throw new IllegalArgumentException("outerDensity must be > 0");
        }
        if (innerDensity < 0) {
            throw new IllegalArgumentException("innerDensity must be >= 0");
        }
        if (margin < 0) {
            throw new IllegalArgumentException("margin must be >= 0");
        }
        if (innerMargin != null && innerMargin < 0) {
            throw new IllegalArgumentException("innerMargin must be >= 0");
        }
        if (minMargin != null && minMargin < 0) {
            throw new IllegalArgumentException("minMargin must be >= 0");
        }
        if (densityScale != null && (!Float.isFinite(densityScale) || densityScale <= 0.0f)) {
            throw new IllegalArgumentException("densityScale must be finite and > 0");
        }
        if (minBoundsPt != null && minBoundsPt < 0) {
            throw new IllegalArgumentException("minBoundsPt must be >= 0");
        }
        if (thresholdAlpha != null && (thresholdAlpha < 0 || thresholdAlpha > 255)) {
            throw new IllegalArgumentException("thresholdAlpha must be in [0, 255]");
        }
    }

    /**
     * Creates a request specifying only the core outer/inner density and outer margin, leaving the
     * five optional {@code MeshGenerateSetting} fields unset ({@code null}) so existing values on
     * target ArtMeshes are preserved.
     *
     * @param outerDensity outer polygon density (must be &gt; 0)
     * @param innerDensity inner polygon density (must be &gt;= 0)
     * @param margin outer polygon margin in pixels (must be &gt;= 0)
     */
    public EditorGenerateMeshInMeshEditorModeRequest(final int outerDensity, final int innerDensity, final int margin) {
        this(outerDensity, innerDensity, margin, null, null, null, null, null);
    }

    /**
     * Creates a full 8-parameter request from typed {@link NativeAutoMeshOptions}.
     *
     * @param options typed auto-mesh options (must not be null)
     * @return request populated with all eight settings from {@code options}
     */
    public static EditorGenerateMeshInMeshEditorModeRequest fromOptions(final NativeAutoMeshOptions options) {
        Objects.requireNonNull(options, "options");
        return new EditorGenerateMeshInMeshEditorModeRequest(
                options.outerDensity(),
                options.innerDensity(),
                options.margin(),
                options.innerMargin(),
                options.minMargin(),
                options.densityScale(),
                options.minBoundsPt(),
                options.thresholdAlpha());
    }

    /**
     * Creates a full 8-parameter request from a named auto-mesh preset ({@code "light"},
     * {@code "standard"}, {@code "heavy"}, or {@code "deformation"}).
     *
     * @param preset preset name (case-insensitive)
     * @return request populated with all eight settings for {@code preset}
     * @throws IllegalArgumentException when {@code preset} is blank or unknown
     */
    public static EditorGenerateMeshInMeshEditorModeRequest fromPreset(final String preset) {
        return fromOptions(NativeAutoMeshOptions.forPreset(preset));
    }

    /**
     * @return the parameterized command this request drives: generate mesh in mesh-editor mode
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE;
    }
}
