package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

/**
 * Compiled monomorphic host accessor contract for hot deformer corner and grid-line overlays.
 */
public interface OverlayOps {

    /**
     * Returns the {@code GTransform} component on {@code entity}.
     *
     * @param entity the entity
     * @return the entity get transform
     */
    Object entityGetTransform(Object entity);

    /**
     * Returns the position {@code GVector3} on {@code transform}.
     *
     * @param transform the transform
     * @return the transform get position
     */
    Object transformGetPosition(Object transform);

    /**
     * Writes the Z coordinate on position {@code vec3}.
     *
     * @param vec3 the vec3
     * @param z the z-coordinate
     */
    void vec3SetZ(Object vec3, float z);

    /**
     * Returns the mesh container component on {@code entity}.
     *
     * @param entity the entity
     * @return the simple mesh entity get container
     */
    Object simpleMeshEntityGetContainer(Object entity);

    /**
     * Returns the mesh renderer component on {@code entity}.
     *
     * @param entity the entity
     * @return the simple mesh entity get renderer
     */
    Object simpleMeshEntityGetRenderer(Object entity);

    /**
     * Returns the underlying {@code GMesh} from {@code container}.
     *
     * @param container the container
     * @return the mesh container get mesh
     */
    Object meshContainerGetMesh(Object container);

    /**
     * Returns the {@code GMaterial} on {@code renderer}.
     *
     * @param renderer the renderer
     * @return the renderer get material
     */
    Object rendererGetMaterial(Object renderer);

    /**
     * Returns the line renderer component on {@code entity}.
     *
     * @param entity the entity
     * @return the simple lines entity get renderer
     */
    Object simpleLinesEntityGetRenderer(Object entity);

    /**
     * Assigns {@code layer} onto line or mesh {@code renderer}.
     *
     * @param renderer the renderer
     * @param layer the layer
     */
    void rendererSetSortingLayer(Object renderer, Object layer);

    /**
     * Reads geometry step on line {@code renderer}.
     *
     * @param renderer the renderer
     * @return the line renderer get step
     */
    int lineRendererGetStep(Object renderer);

    /**
     * Sets geometry step on line {@code renderer}.
     *
     * @param renderer the renderer
     * @param step the step
     */
    void lineRendererSetStep(Object renderer, int step);

    /**
     * Returns position vertices on line {@code renderer}.
     *
     * @param renderer the renderer
     * @return the line renderer get positions
     */
    float[] lineRendererGetPositions(Object renderer);

    /**
     * Sets position vertices on line {@code renderer}.
     *
     * @param renderer the renderer
     * @param positions the positions
     */
    void lineRendererSetPositions(Object renderer, float[] positions);

    /**
     * Returns index buffer values on line {@code renderer}.
     *
     * @param renderer the renderer
     * @return the line renderer get indices
     */
    int[] lineRendererGetIndices(Object renderer);

    /**
     * Sets index buffer values on line {@code renderer}.
     *
     * @param renderer the renderer
     * @param indices the indices
     */
    void lineRendererSetIndices(Object renderer, int[] indices);

    /**
     * Rebuilds line mesh buffers on {@code renderer}.
     *
     * @param renderer the renderer
     */
    void lineRendererUpdateMeshData(Object renderer);

    /**
     * Returns position GPU buffer wrapper on line {@code renderer}.
     *
     * @param renderer the renderer
     * @return the line renderer get positions buffer
     */
    Object lineRendererGetPositionsBuffer(Object renderer);

    /**
     * Returns vertex position array on {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get positions
     */
    float[] meshGetPositions(Object mesh);

    /**
     * Returns index array on {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get indices
     */
    int[] meshGetIndices(Object mesh);

    /**
     * Returns float position GPU buffer wrapper on {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get positions buffer
     */
    Object meshGetPositionsBuffer(Object mesh);

    /**
     * Returns int index GPU buffer wrapper on {@code mesh}.
     *
     * @param mesh the mesh
     * @return the mesh get indices buffer
     */
    Object meshGetIndicesBuffer(Object mesh);

    /**
     * Uploads modified float GPU buffer contents.
     *
     * @param buffer the buffer
     */
    void floatBufferUpload(Object buffer);

    /**
     * Uploads modified int GPU buffer contents.
     *
     * @param buffer the buffer
     */
    void intBufferUpload(Object buffer);

    /**
     * Reads red channel on {@code color}.
     *
     * @param color the color
     * @return the color get red
     */
    float colorGetRed(Object color);

    /**
     * Reads green channel on {@code color}.
     *
     * @param color the color
     * @return the color get green
     */
    float colorGetGreen(Object color);

    /**
     * Reads blue channel on {@code color}.
     *
     * @param color the color
     * @return the color get blue
     */
    float colorGetBlue(Object color);

    /**
     * Reads alpha channel on {@code color}.
     *
     * @param color the color
     * @return the color get alpha
     */
    float colorGetAlpha(Object color);
}
