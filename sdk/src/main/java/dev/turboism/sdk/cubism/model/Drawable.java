package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.mesh.MeshSnapshot;
import dev.turboism.sdk.ui.appearance.model.DrawableAppearance;
import java.util.List;
import java.util.Optional;

/** One evaluated Cubism drawable/ArtMesh. */
@CubismEditor(from = "5.0.00")
public interface Drawable {
    /**
     * Read-only ordinary stored writer prerequisites; success does not promise a write will apply.
     *
     * @return the ordinary keyform write support
     */
    default OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return OrdinaryKeyformWriteSupport.unknown();
    }

    /**
     * Returns this ArtMesh's stable identity within the model.
     *
     * @return the ID
     */
    ArtMeshId id();

    /**
     * Returns this ArtMesh's Cubism palette UI projection.
     *
     * @return the UI
     */
    default DrawableAppearance ui() {
        return DrawableAppearance.unavailable();
    }

    /**
     * Returns this ArtMesh's position within its owner's child list.
     *
     * @return the index
     */
    default int index() {
        throw unavailable("ArtMesh index");
    }

    /**
     * Returns whether this ArtMesh renders on both faces (no back-face culling).
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean doubleSided() {
        throw unavailable("ArtMesh double-sided state");
    }

    /**
     * Returns whether this ArtMesh is a Hit-Test ArtMesh (bound to
     * {@code CModelImageGuid.EMPTY_MODEL_IMAGE}).
     *
     * @return {@code true} if this ArtMesh is backed by the native empty hit-test model image
     */
    @CubismEditor(from = "5.0.00")
    default boolean isHitTest() {
        throw unavailable("ArtMesh hit-test state");
    }

    /**
     * Returns this ArtMesh's current evaluation state.
     *
     * @return the evaluation state
     */
    default DrawableEvaluationState evaluationState() {
        throw unavailable("ArtMesh evaluation state");
    }

    /**
     * Returns the parent Part identity, or empty when this ArtMesh is not under a Part.
     *
     * @return an optional parent part ID
     */
    default Optional<PartId> parentPartId() {
        throw unavailable("ArtMesh parent Part");
    }

    /**
     * Returns the parent Deformer identity, or empty when this ArtMesh is at the model root.
     *
     * @return an optional parent deformer ID
     */
    default Optional<DeformerId> parentDeformerId() {
        throw unavailable("ArtMesh parent Deformer");
    }

    /**
     * Returns the identities of the parameters bound to this ArtMesh.
     *
     * @return the parameter IDs
     */
    default List<ParameterId> parameterIds() {
        throw unavailable("ArtMesh parameters");
    }

    /**
     * Returns the identities of the ArtMeshes in this ArtMesh's clipping-mask list.
     *
     * @return the mask IDs
     */
    default List<ArtMeshId> maskIds() {
        throw unavailable("ArtMesh masks");
    }

    /**
     * Stable ArtMesh GUID (distinct from {@link #id()}); unavailable until the host access implements it.
     *
     * @return the guid
     */
    default String guid() {
        throw unavailable("ArtMesh guid");
    }

    /**
     * Renames this Drawable through the verified Editor authoring seam.
     *
     * @param name the name
     */
    default void setName(String name) {
        throw unavailable("Drawable renaming");
    }

    /**
     * Moves this Drawable under a Part parent at {@code index} (negative = append).
     *
     * <p>The native Cubism Part tree owns the detach/attach semantics and Undo/Redo.</p>
     *
     * @throws IllegalArgumentException when {@code parent} is this Drawable or one of its descendants
     * @param parent the parent
     * @param index the index
     */
    default void setParent(Part parent, int index) {
        throw unavailable("Drawable reparenting");
    }

    /**
     * Moves this Drawable under a Deformer through the native target-deformer relation.
     *
     * <p>This is the canonical reparent entry; {@link #setTargetDeformer} is the
     * Inspector-shaped alias of {@code setParent(deformer, -1)}.</p>
     *
     * @throws IllegalArgumentException when {@code parent} is this Drawable or one of its descendants
     * @param parent the parent
     * @param index the index
     */
    default void setParent(Deformer parent, int index) {
        throw unavailable("Drawable reparenting");
    }

    /**
     * Returns this ArtMesh's Editor display name.
     *
     * @return the name
     */
    default String name() {
        throw unavailable("ArtMesh name");
    }

    /**
     * Returns this ArtMesh's own visibility flag.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean visible() {
        throw unavailable("ArtMesh visibility");
    }

    /**
     * Writes this ArtMesh's visibility flag through the Editor authoring path.
     *
     * @param visible the visible
     */
    default void setVisible(final boolean visible) {
        throw unavailable("ArtMesh visibility editing");
    }

    /**
     * Returns this ArtMesh's own object-level lock flag (distinct from mesh-topology lock
     * {@link #meshLocked()}).
     *
     * @return {@code true} if the ArtMesh object is locked, otherwise {@code false}
     */
    default boolean locked() {
        throw unavailable("ArtMesh lock state");
    }

    /**
     * Writes this ArtMesh's object-level lock flag through the Editor authoring path (distinct from
     * mesh-topology lock {@link #setMeshLocked(boolean)}).
     *
     * @param locked the locked state
     */
    default void setLocked(final boolean locked) {
        throw unavailable("ArtMesh lock editing");
    }

    /**
     * Returns this ArtMesh's mesh-topology lock flag ({@code CEditableMeshExtension#isLocked()}).
     *
     * <p>This state is strictly independent from object-level {@link #locked()}: locking mesh
     * topology prevents vertex/edge edits without locking the Drawable object itself, and vice
     * versa.</p>
     *
     * @return {@code true} when mesh topology is locked, otherwise {@code false}
     * @throws UnsupportedOperationException when the backend or editable-mesh extension is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default boolean meshLocked() {
        throw unavailable("ArtMesh mesh lock state");
    }

    /**
     * Writes this ArtMesh's mesh-topology lock flag ({@code CEditableMeshExtension#setLocked(boolean)})
     * inside one undoable Editor transaction.
     *
     * <p>This state is strictly independent from object-level {@link #setLocked(boolean)}.</p>
     *
     * @param locked whether to lock mesh topology
     * @throws UnsupportedOperationException when the backend or editable-mesh extension is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default void setMeshLocked(final boolean locked) {
        throw unavailable("ArtMesh mesh lock editing");
    }

    /**
     * Returns this ArtMesh's smooth subdivision settings ({@code CSubdivisionExtension}).
     *
     * @return current smoothing settings (returns {@link ArtMeshSmoothingSettings#disabled()} when
     *     no subdivision extension is attached)
     * @throws UnsupportedOperationException when the backend does not expose ArtMesh smoothing
     */
    @CubismEditor(from = "5.0.00")
    default ArtMeshSmoothingSettings smoothing() {
        throw unavailable("ArtMesh smoothing settings");
    }

    /**
     * Writes this ArtMesh's smooth subdivision settings ({@code CSubdivisionExtension}) inside one
     * undoable Editor transaction.
     *
     * @param settings validated smoothing settings to apply
     * @throws IllegalArgumentException when {@code settings} is invalid
     * @throws UnsupportedOperationException when the backend does not expose ArtMesh smoothing
     */
    @CubismEditor(from = "5.0.00")
    default void setSmoothing(final ArtMeshSmoothingSettings settings) {
        throw unavailable("ArtMesh smoothing editing");
    }

    /**
     * Returns whether this ArtMesh is effectively visible, including ancestor state.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean visibleInHierarchy() {
        throw unavailable("ArtMesh effective visibility");
    }

    /**
     * Returns whether this ArtMesh is effectively locked, including ancestor state.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean lockedInHierarchy() {
        throw unavailable("ArtMesh effective lock state");
    }

    /**
     * Returns the Core constant flag bitmask for this ArtMesh.
     *
     * @return the constant flag
     */
    byte constantFlag();

    /**
     * Returns the Core dynamic flag bitmask for this ArtMesh.
     *
     * @return the dynamic flag
     */
    byte dynamicFlag();

    /**
     * Returns this ArtMesh's blend mode.
     *
     * @return the blend mode
     */
    BlendMode blendMode();

    /**
     * Returns this ArtMesh's color-composition mode (Inspector {@code colorComposition} entry), or
     * {@link ColorComposition#UNKNOWN} when the backend does not expose it.
     *
     * @return the color composition
     */
    default ColorComposition colorComposition() {
        return ColorComposition.UNKNOWN;
    }

    /**
     * Returns this ArtMesh's alpha-composition mode (Inspector {@code alphaComposition} entry), or
     * {@link AlphaComposition#UNKNOWN} when the backend does not expose it.
     *
     * @return the alpha composition
     */
    @CubismEditor(from = "5.3.00")
    default AlphaComposition alphaComposition() {
        return AlphaComposition.UNKNOWN;
    }

    /**
     * Returns the index of the texture this ArtMesh samples.
     *
     * @return the texture index
     */
    int textureIndex();

    /**
     * Returns the pixel raster of the texture input this ArtMesh samples: the model image
     * (PSD-layer composite) when the project has no texture atlas, or the atlas tile
     * otherwise. {@link #vertexUvs()} are normalized over the host's cached-image canvas, so
     * apply {@link TexturePixels#uvToPixel()} before indexing the raster.
     *
     * <p>Empty when the backend cannot resolve the texture input or decode its pixels.</p>
     *
     * @return an optional texture pixels
     */
    default Optional<TexturePixels> texturePixels() {
        return Optional.empty();
    }

    /**
     * Samples the current ArtMesh texture inside its UV bounds for small list icons.
     * The result preserves aspect ratio and limits both dimensions to 32 pixels.
     *
     * @return an optional texture thumbnail
     */
    default Optional<TexturePixels> textureThumbnail() {
        return Optional.empty();
    }

    /**
     * Returns this ArtMesh's keyform draw order.
     *
     * @return the draw order
     */
    int drawOrder();

    /**
     * Returns this ArtMesh's evaluated render order.
     *
     * @return the render order
     */
    int renderOrder();

    /**
     * Returns this ArtMesh's opacity in {@code [0,1]}.
     *
     * @return the opacity
     */
    float getOpacity();

    /**
     * Writes this ArtMesh's opacity through the Editor authoring path.
     *
     * @param opacity the opacity
     */
    default void setOpacity(final float opacity) {
        throw unavailable("ArtMesh opacity editing");
    }

    /**
     * Renames this ArtMesh's Editor ID (Inspector {@code setId} envelope).
     *
     * @throws IllegalArgumentException when the ID is blank, malformed, or already used in the model
     * @param id the ID
     */
    default void setId(final String id) {
        throw unavailable("ArtMesh ID editing");
    }

    /**
     * Moves this ArtMesh to another Deformer in the Editor hierarchy (Inspector
     * {@code targetDeformer} selection). Empty moves it to the model root.
     *
     * <p>Alias of {@link #setParent(Deformer, int)} (empty = model root detach).</p>
     *
     * @throws java.util.NoSuchElementException when the Deformer ID is absent
     * @param targetDeformer the target deformer
     */
    default void setTargetDeformer(final Optional<DeformerId> targetDeformer) {
        throw unavailable("ArtMesh target Deformer editing");
    }

    /**
     * Replaces this ArtMesh's clipping-mask list (Inspector {@code clippingMaskId} list).
     *
     * @throws IllegalArgumentException when any mask ID does not resolve to a Drawable in the model
     * @param maskIds the mask IDs
     */
    default void setClippingMaskIds(final List<ArtMeshId> maskIds) {
        throw unavailable("ArtMesh clipping mask editing");
    }

    /**
     * Toggles this ArtMesh's inverted clipping mask (Inspector {@code invertClippingMask}).
     *
     * @param inverted the inverted
     */
    default void setInvertedMask(final boolean inverted) {
        throw unavailable("ArtMesh inverted-mask editing");
    }

    /**
     * Sets this ArtMesh's keyform draw order, clamped to {@code [0, 1000]} (Inspector {@code drawOrder}).
     *
     * @param drawOrder the draw order
     */
    default void setDrawOrder(final int drawOrder) {
        throw unavailable("ArtMesh draw order editing");
    }

    /**
     * Sets this ArtMesh's multiply (base) color (Inspector {@code multiplyColor}).
     *
     * @param color the color
     */
    default void setMultiplyColor(final Color color) {
        throw unavailable("ArtMesh multiply color editing");
    }

    /**
     * Sets this ArtMesh's screen (effect) color (Inspector {@code screenColor}).
     *
     * @param color the color
     */
    default void setScreenColor(final Color color) {
        throw unavailable("ArtMesh screen color editing");
    }

    /**
     * Sets this ArtMesh's color composition (Inspector {@code colorComposition}).
     *
     * @param composition the composition
     */
    default void setColorComposition(final ColorComposition composition) {
        throw unavailable("ArtMesh color composition editing");
    }

    /**
     * Sets this ArtMesh's alpha composition (Inspector {@code alphaComposition}).
     *
     * @param composition the composition
     */
    @CubismEditor(from = "5.3.00")
    default void setAlphaComposition(final AlphaComposition composition) {
        throw unavailable("ArtMesh alpha composition editing");
    }

    /**
     * Sets this ArtMesh's culling state (Inspector {@code culling}).
     *
     * @param culling the culling
     */
    default void setCulling(final boolean culling) {
        throw unavailable("ArtMesh culling editing");
    }

    /**
     * Sets this ArtMesh's user data (Inspector {@code userData}).
     *
     * @param userData the user data
     */
    default void setUserData(final String userData) {
        throw unavailable("ArtMesh user data editing");
    }

    /**
     * Reads detached source geometry, stored forms, grid rows and morph identities together.
     * Unlike {@link #geometry()}, this does not substitute the currently evaluated keyform.
     * The result is historical data, not a writable target or proof of morph-key semantics.
     *
     * @throws UnsupportedOperationException when exact-version stored authoring reads are unavailable
     * @return the authoring snapshot
     */
    @CubismEditor(from = "5.0.00")
    default ArtMeshAuthoringSnapshot authoringSnapshot() {
        throw unavailable("ArtMesh stored authoring snapshot");
    }

    /**
     * Observes the Editor's last calculated form and parameter-consumption metadata without
     * triggering evaluation. The detached result does not assert freshness or success.
     * Requires the reviewed default Offscreen/EDT rendering configuration (verified 5.3.02+).
     *
     * @throws UnsupportedOperationException when this read or rendering configuration is unsupported
     * @return the evaluation snapshot
     */
    @CubismEditor(from = "5.0.00")
    default ArtMeshEvaluationSnapshot evaluationSnapshot() {
        throw unavailable("ArtMesh calculated-form observation");
    }

    /**
     * Locates one existing ordinary keyform by its complete parameter-GUID tuple.
     * Coordinate order is irrelevant; omitted, duplicate and undeclared keys are rejected.
     * The exact default tuple must exist, and the selected form must not be shared with
     * another ordinary cell or morph target. No keys are created and no sliders are moved.
     * A default reference is readable, but its positions cannot be edited through this method.
     *
     * @param coordinates every bound ordinary parameter's GUID and exact key value
     * @return a generation-bound stored-form reference, not an evaluated shape
     * @throws IllegalArgumentException for invalid or ambiguous coordinates/layout
     * @throws java.util.NoSuchElementException when the existing tuple is missing
     * @throws UnsupportedOperationException when exact-version keyform access is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default ArtMeshKeyform ordinaryKeyform(final List<ArtMeshAuthoringSnapshot.Coordinate> coordinates) {
        throw unavailable("ArtMesh ordinary keyform");
    }

    /**
     * Writes a bounded batch of existing non-default ordinary forms in one authoring contribution.
     * The complete current authoring state must equal {@code expected}; every edit must identify
     * an independent form by both its complete parameter-GUID tuple and existing form GUID.
     * Source geometry, topology, UVs, draw orders and unselected forms remain unchanged.
     * All targets are validated before mutation. Equal positions are a no-op. Native Undo/Redo
     * and transaction rollback cover the batch together. No keys or objects are created.
     *
     * @param expected detached state read from this mesh before planning the edits
     * @param edits at most 4096 distinct targets and 2000000 total vertex positions
     * @throws IllegalStateException when the expected state or owning generation is stale
     * @throws IllegalArgumentException for invalid, duplicate, shared or mismatched targets
     * @throws UnsupportedOperationException for default forms or unavailable verified authoring
     */
    @CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyformPositions(
            final ArtMeshAuthoringSnapshot expected, final List<ArtMeshKeyformPositions> edits) {
        throw unavailable("ArtMesh ordinary keyform position batch");
    }

    /**
     * Writes only existing non-default ordinary form draw orders in one bounded
     * compare-and-set contribution. Positions, geometry and other forms stay unchanged.
     *
     * @param expected the expected
     * @param edits the edits
     */
    default void setOrdinaryKeyformDrawOrders(
            final ArtMeshAuthoringSnapshot expected, final List<ArtMeshKeyformDrawOrder> edits) {
        throw unavailable("ArtMesh ordinary keyform draw order batch");
    }

    /**
     * Writes positions and draw orders together in one bounded authoring contribution.
     * Both lists must identify the same distinct non-default ordinary forms by full tuple
     * and form GUID. The complete current state must equal {@code expected}. All targets
     * and the existing 4096-form / 2000000-vertex budget are checked before mutation.
     * Native Undo/Redo and rollback cover both fields; unselected state stays unchanged.
     *
     * @param expected detached current authoring state
     * @param positions positions for every selected form
     * @param drawOrders draw orders for exactly the same forms, in any list order
     */
    @CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyforms(
            ArtMeshAuthoringSnapshot expected,
            List<ArtMeshKeyformPositions> positions,
            List<ArtMeshKeyformDrawOrder> drawOrders) {
        throw unavailable("ArtMesh combined ordinary keyform batch");
    }

    /**
     * Writes sparse positions, draw order and/or absolute ordinary opacity in one bounded
     * compare-and-set contribution. Every edit identifies an existing independent, non-default
     * ordinary form by complete GUID tuple and form GUID. Omitted fields retain expected values.
     * Opacity edits require an observed stored opacity and verified read/write selectors;
     * unknown opacity, default/shared/Morph targets and unsupported hosts fail closed.
     * The complete current snapshot must equal expected. At most 4096 distinct forms and
     * 2000000 target vertices (including retained positions) are admitted before any setter.
     * Native Undo/Redo and transaction rollback cover the whole contribution.
     *
     * @param expected the expected
     * @param edits the edits
     */
    @CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyformValues(ArtMeshAuthoringSnapshot expected, List<ArtMeshKeyformValues> edits) {
        throw unavailable("ArtMesh ordinary keyform values batch");
    }

    /**
     * Locates an existing, non-basic morph key by native parameter GUID and exact key value.
     * Requires the supported root/ordinary-grid domain described by {@link ArtMeshMorphKeyform}.
     * Does not create keys, move sliders, or interpret zero/null as a writable basic key.
     * @param parameterGuid native parameter GUID in this model, not its display ID
     * @param keyValue positive non-basic key in (0, 1], outside the native snap epsilon
     * @return a generation- and membership-bound reference
     * @throws java.util.NoSuchElementException when the parameter or key does not exist
     * @throws IllegalArgumentException for an invalid key or identity
     * @throws UnsupportedOperationException when this exact-version domain is unsupported
     */
    @CubismEditor(from = "5.0.00")
    default ArtMeshMorphKeyform morphKeyform(final String parameterGuid, final float keyValue) {
        throw unavailable("ArtMesh morph keyform");
    }

    /**
     * Creates one absent non-basic morph key using native absolute-form interpolation for its seed.
     * Requires the member-snapshot authoring transaction protocol; never silently reuses a key.
     * Parameter creation is a separate operation. Reacquire earlier references after creating siblings.
     * @param parameterGuid native GUID of an existing normalized, non-repeating morph parameter
     * @param keyValue positive key in (0, 1], not conflicting within native snap epsilon
     * @return a reference to the new member, not an evaluated shape
     * @throws java.util.NoSuchElementException when the parameter does not exist
     * @throws IllegalArgumentException for an invalid or conflicting key
     * @throws UnsupportedOperationException when the member transaction protocol is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default ArtMeshMorphKeyform createMorphKeyform(final String parameterGuid, final float keyValue) {
        throw unavailable("ArtMesh morph key creation");
    }
    /**
     * Returns this ArtMesh's authoring geometry (Inspector {@code PointInfo} projection).
     *
     * <p>{@code positions()} is read from the ArtMesh's <em>current keyform</em>
     * ({@code CArtMeshForm.positions}), exactly the array the Inspector PointInfo widget
     * moves vertices on; {@code uvs()} and {@code triangleIndices()} are read from the
     * ArtMesh source ({@code CArtMeshSource.uvs/indices}), which is static per mesh.
     * Vertex count is {@code geometry().positions().size()}.</p>
     *
     * @throws UnsupportedOperationException when the backend does not expose authoring geometry
     * @return the geometry
     */
    default ArtMeshGeometry geometry() {
        throw unavailable("ArtMesh authoring geometry");
    }

    /**
     * Commits a complete ArtMesh geometry snapshot as one Editor edit (Inspector {@code PointInfo}
     * projection).
     *
     * <p>The Inspector's PointInfo widget edits <em>selected vertices</em> of the current keyform:
     * a single-vertex move is {@code replaceGeometry(geometry().withVertexPosition(i, x, y))}
     * (absolute) or {@code withVertexPosition(i, x + dx, y + dy)} (relative); multi-selection is
     * one {@code replaceGeometry} with several vertices moved. This method is the SDK projection of
     * that primitive: it writes positions to both the ArtMesh source and the current keyform form
     * (keeping the base geometry consistent) and uvs/indices to the source, inside the verified
     * Editor undo envelope.</p>
     *
     * <p>Undo semantics: the write is committed through {@code createUndoForAllEdit} — the generic
     * Editor edit undo — because the snapshot covers source-level arrays (uvs/indices/positions)
     * in addition to the keyform positions. The Inspector widget itself routes {@code pointInfo}
     * through {@code createUndoForKeyformEdit}; both are host {@code ACUndoable} entries added to
     * the same edit group, and both replay {@code updateModelInstances()} on undo/redo. The host's
     * default-keyform edit lock (a UI guard checked by the widget) is not mirrored: the SDK write
     * is unconditional. No-op when the geometry is unchanged.</p>
     *
     * @throws UnsupportedOperationException when the backend does not expose authoring geometry
     * @param geometry the geometry
     */
    default void replaceGeometry(final ArtMeshGeometry geometry) {
        throw unavailable("ArtMesh geometry editing");
    }

    /**
     * Runs Cubism's native texture-contour Auto-Mesh generator on this ArtMesh using a preset
     * ({@code "light"}, {@code "standard"}, {@code "heavy"}, or {@code "deformation"}).
     *
     * @param preset native auto-mesh density preset
     * @return {@code true} when the native generator updated the mesh, or {@code false} when the
     *     ArtMesh has no compatible texture input
     * @throws UnsupportedOperationException when the backend does not expose native auto-mesh generation
     */
    default boolean autoGenerateMesh(final String preset) {
        throw unavailable("ArtMesh native auto-mesh generation");
    }

    /**
     * Runs Cubism's native texture-contour Auto-Mesh generator on this ArtMesh using explicit
     * {@link NativeAutoMeshOptions} covering all eight {@code MeshGenerateSetting} parameters.
     *
     * @param options typed native auto-mesh generation options
     * @return {@code true} when the native generator updated the mesh, or {@code false} when the
     *     ArtMesh has no compatible texture input
     * @throws UnsupportedOperationException when the backend does not expose native auto-mesh generation
     */
    @CubismEditor(from = "5.0.00")
    default boolean autoGenerateMesh(final NativeAutoMeshOptions options) {
        throw unavailable("ArtMesh native auto-mesh generation");
    }

    /**
     * Returns this ArtMesh's persisted native Auto-Mesh configuration
     * ({@code CMeshGeneratorExtension#getMeshGenerateSetting()}) without modifying geometry.
     *
     * @return stored native auto-mesh options
     * @throws UnsupportedOperationException when the backend or mesh-generator extension is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default NativeAutoMeshOptions storedAutoMeshOptions() {
        throw unavailable("ArtMesh stored auto-mesh options");
    }

    /**
     * Persists this ArtMesh's native Auto-Mesh configuration
     * ({@code CMeshGeneratorExtension#getMeshGenerateSetting()}) inside one undoable Editor
     * transaction without invoking {@code updateMesh}.
     *
     * @param options validated native auto-mesh options to persist
     * @throws UnsupportedOperationException when the backend or mesh-generator extension is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default void setStoredAutoMeshOptions(final NativeAutoMeshOptions options) {
        throw unavailable("ArtMesh stored auto-mesh options editing");
    }

    /**
     * Returns an immutable point-and-edge topology snapshot read from this ArtMesh's editable mesh
     * ({@code CEditableMeshExtension#getEditableMesh()}), preserving accurate
     * {@link dev.turboism.sdk.cubism.mesh.MeshEdgeKind#BORDER} vs
     * {@link dev.turboism.sdk.cubism.mesh.MeshEdgeKind#INNER} edge classification.
     *
     * @return immutable mesh topology snapshot
     * @throws UnsupportedOperationException when the backend or editable-mesh extension is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default MeshSnapshot meshSnapshot() {
        throw unavailable("ArtMesh mesh snapshot");
    }

    /**
     * Scales this ArtMesh's source geometry and all stored keyforms around {@code anchor} inside
     * one Editor Undo group.
     *
     * @param scaleX horizontal scale factor (must be finite and non-zero)
     * @param scaleY vertical scale factor (must be finite and non-zero)
     * @param anchor pivot point in model coordinates
     * @throws IllegalArgumentException when {@code scaleX} or {@code scaleY} is non-finite or zero,
     *     or {@code anchor} is null
     * @throws UnsupportedOperationException when the backend does not expose ArtMesh scaling
     */
    @CubismEditor(from = "5.0.00")
    default void resizeWithScale(final float scaleX, final float scaleY, final Point2 anchor) {
        throw unavailable("ArtMesh resize with scale");
    }

    /**
     * Fits this ArtMesh's contour to its bound texture input without requiring UI selection.
     *
     * @return {@code true} when the contour-fit updated the mesh, or {@code false} when the
     *     ArtMesh has no compatible texture input
     * @throws UnsupportedOperationException when the backend does not expose target-addressed contour fit
     */
    @CubismEditor(from = "5.0.00")
    default boolean fitMeshContour() {
        throw unavailable("ArtMesh contour fit");
    }

    /**
     * Runs Cubism's native auto-connect triangulation on this ArtMesh's vertices without
     * requiring UI selection.
     *
     * @return {@code true} when triangulation succeeded, or {@code false} when the mesh has fewer
     *     than three vertices
     * @throws UnsupportedOperationException when the backend does not expose target-addressed auto-connect
     */
    @CubismEditor(from = "5.0.00")
    default boolean autoConnectMesh() {
        throw unavailable("ArtMesh auto-connect triangulation");
    }

    /**
     * Resets this ArtMesh's mesh topology back to its default quad covering its texture bounds
     * without requiring UI selection.
     *
     * @return {@code true} when the mesh was reset, or {@code false} when no geometry could be reset
     * @throws UnsupportedOperationException when the backend does not expose target-addressed mesh reset
     */
    @CubismEditor(from = "5.0.00")
    default boolean resetMesh() {
        throw unavailable("ArtMesh mesh reset");
    }
    /**
     * Returns the Core drawable indexes in this ArtMesh's clipping-mask list.
     *
     * @return the masks
     */
    IntSequence masks();

    /**
     * Returns whether this ArtMesh's clipping mask is inverted.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean invertedMask() {
        throw unavailable("ArtMesh inverted-mask state");
    }

    /**
     * Returns whether this ArtMesh is culled.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean culling() {
        throw unavailable("ArtMesh culling state");
    }

    /**
     * Returns this ArtMesh's free-form user data string.
     *
     * @return the user data
     */
    default String userData() {
        throw unavailable("ArtMesh user data");
    }

    /**
     * Returns the evaluated vertex positions as flat x/y pairs.
     *
     * @return the vertex positions
     */
    FloatSequence vertexPositions();

    /**
     * Returns the vertex UV coordinates as flat u/v pairs.
     *
     * @return the vertex uvs
     */
    FloatSequence vertexUvs();

    /**
     * Returns the triangle index list into the vertex arrays.
     *
     * @return the indices
     */
    IntSequence indices();

    /**
     * Returns this ArtMesh's multiply (base) color, channels in {@code [0,1]}.
     *
     * @return the multiply color
     */
    Color multiplyColor();

    /**
     * Returns this ArtMesh's screen (effect) color, channels in {@code [0,1]}.
     *
     * @return the screen color
     */
    Color screenColor();

    /**
     * Returns the Core index of the parent Part, or a negative value when there is none.
     *
     * @return the parent part index
     */
    int parentPartIndex();

    /**
     * Returns the Core index of the parent Deformer, or a negative value when there is none.
     *
     * @return the parent deformer index
     */
    int parentDeformerIndex();

    /**
     * Returns the Core parameter indexes bound to this ArtMesh.
     *
     * @return the parameters
     */
    IntSequence parameters();

    /**
     * Returns this ArtMesh's generation-bound Editor authoring bindings: keyform
     * grid bindings ({@link ParameterBindingFamily#KEYFORM_GRID}) followed by
     * morph-target bindings ({@link ParameterBindingFamily#BLEND_SHAPE}), in
     * stable host order. Use {@link #getNormalParameterBindings()}, {@link
     * #getMorphParameterBindings()} and {@link #getCombinedParameterBindings()}
     * to select one family.
     *
     * @return the get parameter bindings
     */
    default List<ParameterBinding> getParameterBindings() {
        throw unavailable("ArtMesh parameter binding projection");
    }

    /**
     * Returns this ArtMesh's morph-target (BLEND_SHAPE) bindings only.
     *
     * @return the get morph parameter bindings
     */
    default List<ParameterBinding> getMorphParameterBindings() {
        return getParameterBindings().stream()
                .filter(binding -> binding.family() == ParameterBindingFamily.BLEND_SHAPE)
                .toList();
    }

    /**
     * Returns this ArtMesh's normal bindings: keyform-grid bindings whose
     * parameter is neither a morph target nor Combined in the Editor. Requires
     * parameter-combined knowledge, so implementations that only project
     * bindings throw {@link UnsupportedOperationException}.
     *
     * @return the get normal parameter bindings
     */
    default List<ParameterBinding> getNormalParameterBindings() {
        throw unavailable("Normal ArtMesh parameter binding projection");
    }

    /**
     * Returns this ArtMesh's keyform bindings whose parameter is Combined in the
     * Editor. Requires parameter-combined knowledge, so implementations that
     * only project bindings throw {@link UnsupportedOperationException}.
     *
     * @return the get combined parameter bindings
     */
    default List<ParameterBinding> getCombinedParameterBindings() {
        throw unavailable("Combined ArtMesh parameter binding projection");
    }

    /**
     * Returns this ArtMesh's keyform Morph Targets in stable host order.
     *
     * @throws UnsupportedOperationException when the backend does not expose them
     * @return the morph targets
     */
    default MorphTargets morphTargets() {
        throw unavailable("ArtMesh Morph Targets");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
