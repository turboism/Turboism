package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * One registered texture-atlas layout algorithm.
 *
 * <p>A {@code null} planner designates the pass-through algorithm (Cubism's native
 * packing): the automatic-layout entry is delegated to the host and no Turboism
 * plan is produced. A non-null planner receives the automatic-layout invocation and
 * the user's parallel-search flag.</p>
 *
 * <p>A planner implementing {@link TextureAtlasPolygonLayoutPlanner} receives
 * the native page's real outlines and issued transforms through its polygon
 * entry. The runtime validates and applies that plan through the polygon service.</p>
 *
 * <p>{@code supportsPolygonOptions} declares that the algorithm consumes the
 * extended packing controls (rotation granularity, lock preset, scale mode and
 * auto-scale tuning, kernel choice); the dialog enables those controls only for
 * algorithms declaring it and they are ignored for every other selection.</p>
 *
 * @param id the ID
 * @param displayName the display name
 * @param supportsParallel the supports parallel
 * @param supportsPolygonOptions the supports polygon options
 * @param planner the planner
 */
@CubismEditor
public record TextureAtlasLayoutAlgorithm(
        String id,
        String displayName,
        boolean supportsParallel,
        boolean supportsPolygonOptions,
        TextureAtlasLayoutPlanner planner) {
    /**
     * Compatibility constructor keeping the pre-polygon-options signature:
     * the algorithm declares no extended packing-option support.
     *
     * @param id the ID
     * @param displayName the display name
     * @param supportsParallel the supports parallel
     * @param planner the planner
     */
    public TextureAtlasLayoutAlgorithm(
            final String id,
            final String displayName,
            final boolean supportsParallel,
            final TextureAtlasLayoutPlanner planner) {
        this(id, displayName, supportsParallel, false, planner);
    }

    /**
     * Creates a new {@code TextureAtlasLayoutAlgorithm} instance.
     *
     * @param id the ID
     * @param displayName the display name
     * @param supportsParallel the supports parallel
     * @param supportsPolygonOptions the supports polygon options
     * @param planner the planner
     */
    public TextureAtlasLayoutAlgorithm {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayName, "displayName");
        if (id.isBlank()) throw new IllegalArgumentException("id must not be blank");
        if (displayName.isBlank()) throw new IllegalArgumentException("displayName must not be blank");
    }

    /**
     * True for the pass-through (Cubism native) algorithm.
     *
     * @return {@code true} if is native, otherwise {@code false}
     */
    public boolean isNative() {
        return planner == null;
    }
}
