package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

/**
 * Host-accessor contract for ArtMeshes, parts, and glue affecters.
 */
public interface HostMeshAndGlueOps {

    /**
     * Checks runtime invisibility on {@code mesh}.
     *
     * @param mesh the mesh
     * @return {@code true} if mesh is invisible succeeds
     */
    boolean meshIsInvisible(Object mesh);

    /**
     * Returns the source object of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get source
     */
    Object meshGetSource(Object mesh);

    /**
     * Reads the mesh structure version on {@code source}.
     *
     * @param source the source
     * @return the mesh source get mesh version
     */
    int meshSourceGetMeshVersion(Object source);

    /**
     * Reads copied mesh structure version on {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get copied mesh version
     */
    int meshGetCopiedMeshVersion(Object mesh);

    /**
     * Reads draw order on {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get draw order
     */
    int meshGetDrawOrder(Object mesh);

    /**
     * Returns the interpolated form of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get interpolated form
     */
    Object meshGetInterpolatedForm(Object mesh);

    /**
     * Returns the deformed form of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get deformed form
     */
    Object meshGetDeformedForm(Object mesh);

    /**
     * Returns the affected form of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get affected form
     */
    Object meshGetAffectedForm(Object mesh);

    /**
     * Returns the calculated form of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get calculated form
     */
    Object meshGetCalculatedForm(Object mesh);

    /**
     * Returns the local animated form of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get local animated form
     */
    Object meshGetLocalAnimatedForm(Object mesh);

    /**
     * Returns the animated form of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get animated form
     */
    Object meshGetAnimatedForm(Object mesh);

    /**
     * Returns vertex positions backing ArtMesh {@code form}.
     *
     * @param form the form
     * @return the mesh form get positions
     */
    float[] meshFormGetPositions(Object form);

    /**
     * Returns the mesh container component of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get container
     */
    Object meshGetContainer(Object mesh);

    /**
     * Returns the underlying GMesh from {@code container}.
     *
     * @param container the container
     * @return the mesh container get mesh
     */
    Object meshContainerGetMesh(Object container);

    /**
     * Returns vertex positions from underlying {@code meshBase}.
     *
     * @param meshBase the mesh base
     * @return the mesh base get positions
     */
    float[] meshBaseGetPositions(Object meshBase);

    /**
     * Returns the GUID of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get guid
     */
    Object meshGetGuid(Object mesh);

    /**
     * Returns the parent deformer GUID of {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get target guid
     */
    Object meshGetTargetGuid(Object mesh);

    /**
     * Reads opacity on ArtMesh {@code form}.
     *
     * @param form the form
     * @return the mesh form get opacity
     */
    float meshFormGetOpacity(Object form);

    /**
     * Returns multiply color on ArtMesh {@code form}.
     *
     * @param form the form
     * @return the mesh form get multiply color
     */
    Object meshFormGetMultiplyColor(Object form);

    /**
     * Returns screen color on ArtMesh {@code form}.
     *
     * @param form the form
     * @return the mesh form get screen color
     */
    Object meshFormGetScreenColor(Object form);

    /**
     * Returns the source object of {@code part}.
     *
     * @param part the part
     * @return the part get source
     */
    Object partGetSource(Object part);

    /**
     * Checks direct visibility on {@code partSource}.
     *
     * @param partSource the part source
     * @return {@code true} if part source is visible succeeds
     */
    boolean partSourceIsVisible(Object partSource);

    /**
     * Checks hierarchical visibility on {@code partSource}.
     *
     * @param partSource the part source
     * @return {@code true} if part source is visible hierarchy succeeds
     */
    boolean partSourceIsVisibleHierarchy(Object partSource);

    /**
     * Reads draw order on {@code part}.
     *
     * @param part the part
     * @return the part get draw order
     */
    int partGetDrawOrder(Object part);

    /**
     * Returns the interpolated form of {@code part}.
     *
     * @param part the part
     * @return the part get interpolated form
     */
    Object partGetInterpolatedForm(Object part);

    /**
     * Returns the source object of {@code glue}.
     *
     * @param glue the glue
     * @return the glue get source
     */
    Object glueGetSource(Object glue);

    /**
     * Returns the interpolated form of {@code glue}.
     *
     * @param glue the glue
     * @return the glue get interpolated form
     */
    Object glueGetInterpolatedForm(Object glue);

    /**
     * Reads cached edit version from {@code glue} affecter.
     *
     * @param glue the glue
     * @return the glue get cached edit version
     */
    int glueGetCachedEditVersion(Object glue);

    /**
     * Reads source edit version from {@code glueSource}.
     *
     * @param glueSource the glue source
     * @return the glue source get edit version
     */
    int glueSourceGetEditVersion(Object glueSource);

    /**
     * Reads glue intensity from {@code form}.
     *
     * @param form the form
     * @return the glue form get intensity
     */
    float glueFormGetIntensity(Object form);

    /**
     * Returns the live vertex weight array owned by {@code glueSource}.
     *
     * @param glueSource the glue source
     * @return the glue source get weights
     */
    float[] glueSourceGetWeights(Object glueSource);

    /**
     * Returns the bound vertex UID array owned by {@code glueSource}.
     *
     * @param glueSource the glue source
     * @return the glue source get bind vertex uids
     */
    long[] glueSourceGetBindVertexUids(Object glueSource);

    /**
     * Returns the first ArtMesh GUID linked by {@code glueSource}.
     *
     * @param glueSource the glue source
     * @return the glue source get mesh a guid
     */
    Object glueSourceGetMeshAGuid(Object glueSource);

    /**
     * Returns the second ArtMesh GUID linked by {@code glueSource}.
     *
     * @param glueSource the glue source
     * @return the glue source get mesh b guid
     */
    Object glueSourceGetMeshBGuid(Object glueSource);

    /**
     * Ensures buffer compatibility and transforms {@code mesh} through {@code parent}.
     *
     * @param mesh the mesh
     * @param parent the parent
     * @param canvasCoordType the canvas coord type
     */
    void prepareAndTransformArtMesh(Object mesh, Object parent, Object canvasCoordType);
}
