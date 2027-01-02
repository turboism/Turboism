package dev.turboism.adapter.cubism.editor.object.read;

import dev.turboism.adapter.cubism.core.CoreDrawableDefinition;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionReadSupport;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * Shared read-projection contract implemented by {@code EditorObjectReadCore} and backed by
 * collaborators in {@code dev.turboism.adapter.cubism.editor.object.read}.
 */
public interface EditorObjectReadSurface {

    /**
     * Returns the backing read session context.
     *
     * @return read session context
     */
    EditorObjectReadSessionContext readSession();

    /**
     * Returns the backing projection collaborator.
     *
     * @return projection collaborator
     */
    EditorObjectReadProjectionOps readProjection();

    /**
     * Returns the backing ArtPath read collaborator.
     *
     * @return ArtPath collaborator
     */
    EditorObjectReadArtPathOps readArtPathOps();

    /**
     * Returns the backing snapshot collaborator.
     *
     * @return snapshot collaborator
     */
    EditorObjectReadSnapshotOps readSnapshotOps();

    /**
     * Projects all ArtMeshes in the active model.
     *
     * @param identity document identity
     * @param source host model source
     * @param model live host model
     * @return immutable list of ArtMesh references
     */
    List<ObjectRef> artMeshes(String identity, Object source, Object model);

    /**
     * Finds an ArtMesh reference by its identifier.
     *
     * @param identity document identity
     * @param source model source
     * @param model live host model
     * @param artMeshId ArtMesh identifier string
     * @return matching ArtMesh reference, or empty if absent
     */
    Optional<ObjectRef> findArtMeshRefById(String identity, Object source, Object model, String artMeshId);

    /**
     * Returns the validated Deformer snapshot for the active model.
     *
     * @param identity document identity
     * @param source host model source
     * @param model live host model
     * @return Deformer snapshot
     */
    EditorObjectReadSnapshotOps.DeformerSnapshot readDeformerSnapshot(String identity, Object source, Object model);

    /**
     * Returns the validated Glue snapshot for the active model.
     *
     * @param identity document identity
     * @param source host model source
     * @param model live host model
     * @return Glue snapshot
     */
    EditorObjectReadSnapshotOps.GlueSnapshot readGlueSnapshot(String identity, Object source, Object model);

    /**
     * Returns the validated ArtPath snapshot for the active model.
     *
     * @param identity document identity
     * @param source host model source
     * @param model live host model
     * @return ArtPath snapshot
     */
    EditorObjectReadSnapshotOps.ArtPathSnapshot readArtPathSnapshot(String identity, Object source, Object model);

    /**
     * Returns ArtMesh IDs indexed by host GUID for the active model.
     *
     * @param identity document identity
     * @param modelSource host model source
     * @param model live host model
     * @return GUID-to-ArtMeshId map
     */
    Map<String, ArtMeshId> readArtMeshIdsByGuid(String identity, Object modelSource, Object model);

    /**
     * Looks up the positional index of a Deformer source, or {@code null} if absent.
     *
     * @param identity document identity
     * @param modelSource host model source
     * @param model live host model
     * @param source deformer source
     * @return positional index or {@code null}
     */
    Integer readDeformerIndexOrNull(String identity, Object modelSource, Object model, Object source);

    /**
     * Resolves a Deformer reference by source identity.
     *
     * @param identity document identity
     * @param modelSource host model source
     * @param model live host model
     * @param source deformer source
     * @return matching Deformer reference
     */
    DeformerRef readDeformerRef(String identity, Object modelSource, Object model, Object source);

    /**
     * Returns whether the given ArtMesh source belongs to the active model.
     *
     * @param identity document identity
     * @param modelSource host model source
     * @param model live host model
     * @param artMeshSource art mesh source
     * @return {@code true} if present
     */
    boolean hasArtMeshSource(String identity, Object modelSource, Object model, Object artMeshSource);

    /**
     * Returns whether the given Deformer source belongs to the active model.
     *
     * @param identity document identity
     * @param modelSource host model source
     * @param model live host model
     * @param deformerSource deformer source
     * @return {@code true} if present
     */
    boolean hasDeformerSource(String identity, Object modelSource, Object model, Object deformerSource);

    /**
     * Returns whether the given Part source belongs to the active model.
     *
     * @param identity document identity
     * @param modelSource host model source
     * @param model live host model
     * @param partSource part source
     * @return {@code true} if present
     */
    boolean hasPartSource(String identity, Object modelSource, Object model, Object partSource);

    /**
     * Reads a host float color object into an SDK {@link Color}.
     *
     * @param hostColor native float color object
     * @return decoded SDK color
     */
    default Color readColor(final Object hostColor) {
        return readProjection().readColor(hostColor);
    }

    /**
     * Transforms a single 2D point through the prebound deformer coordinate transform handle.
     *
     * @param deformerInstance live host deformer instance
     * @param localToCanvas {@code true} for local-to-canvas, {@code false} for canvas-to-local
     * @param src two-element source coordinate array
     * @param dst two-element destination coordinate array
     */
    default void transformDeformerPoint(
            final Object deformerInstance, final boolean localToCanvas, final float[] src, final float[] dst) {
        readProjection().transformDeformerPoint(deformerInstance, localToCanvas, src, dst);
    }

    /**
     * Verifies that the supplied model handle is still current for the given document identity.
     *
     * @param identity document identity
     * @param model live host model
     */
    default void requireCurrent(final String identity, final Object model) {
        readSession().requireCurrent(identity, model);
    }

    /**
     * Returns whether a source batch transaction is currently active.
     *
     * @return {@code true} when a source batch is active
     */
    default boolean sourceBatchActive() {
        return readSession().sourceBatchActive();
    }

    /** Verifies authorization for ArtMesh and Deformer read projections. */
    default void requireAuthorized() {
        readSession().requireAuthorized();
    }

    /** Verifies authorization for ArtMesh clip-mask read projections. */
    default void requireClipMaskReadAuthorized() {
        readSession().requireClipMaskReadAuthorized();
    }

    /** Verifies authorization for ArtPath read projections. */
    default void requireArtPathReadAuthorized() {
        readSession().requireArtPathReadAuthorized();
    }

    /** Verifies authorization for ArtPath authoring read/write projections. */
    default void requireArtPathAuthoringAuthorized() {
        readSession().requireArtPathAuthoringAuthorized();
    }

    /** Verifies authorization for ArtPath brush catalog reads. */
    default void requireArtPathBrushCatalogAuthorized() {
        readSession().requireArtPathBrushCatalogAuthorized();
    }

    /** Verifies authorization for ArtPath default brush setting reads. */
    default void requireArtPathDefaultBrushReadAuthorized() {
        readSession().requireArtPathDefaultBrushReadAuthorized();
    }

    /** Verifies authorization for ArtPath line info picking. */
    default void requireArtPathLineInfoPickAuthorized() {
        readSession().requireArtPathLineInfoPickAuthorized();
    }

    /**
     * Reads the target deformer source of a parameter-controllable source.
     *
     * @param objectSource host object source
     * @return target deformer source, or {@code null}
     */
    default Object targetDeformerSource(final Object objectSource) {
        return readProjection().targetDeformerSource(objectSource);
    }

    /**
     * Reads the string value of a host GUID object.
     *
     * @param guid host GUID object
     * @return non-blank GUID string
     */
    default String guidValue(final Object guid) {
        return readProjection().guidValue(guid);
    }

    /**
     * Reads the GUID text of a native model source object through the prebound handle table.
     *
     * @param source the native source object
     * @return the GUID text
     */
    default String sourceGuid(final Object source) {
        return readProjection().sourceGuid(source);
    }

    /**
     * Resolves parameter indices for the given parameter IDs against the active model.
     *
     * @param model live host model
     * @param ids parameter identifiers to locate
     * @return parameter indices in matching order
     */
    default List<Integer> parameterIndices(final Object model, final List<ParameterId> ids) {
        return readProjection().parameterIndices(model, ids);
    }

    /**
     * Reads the identifier string of a parameter-controllable host source.
     *
     * @param source host object source
     * @return object identifier string
     */
    default String objectId(final Object source) {
        return readProjection().objectId(source);
    }

    /**
     * Reads the display name of a host source, falling back to its identifier.
     *
     * @param source host object source
     * @param id fallback identifier
     * @return display name or fallback id
     */
    default String objectName(final Object source, final String id) {
        return readProjection().objectName(source, id);
    }

    /**
     * Reads the optional local display name of a host source.
     *
     * @param source host object source
     * @return local name if non-blank
     */
    default Optional<String> localObjectName(final Object source) {
        return readProjection().localObjectName(source);
    }

    /**
     * Reads a boolean flag from a host source via the given selector alias.
     *
     * @param alias verified selector alias
     * @param source host object source
     * @param label diagnostic error label
     * @return boolean flag value
     */
    default boolean sourceFlag(final String alias, final Object source, final String label) {
        return readProjection().sourceFlag(alias, source, label);
    }

    /**
     * Reads the current keyform of a live ArtMesh instance.
     *
     * @param instance live ArtMesh instance
     * @return current keyform object
     */
    default Object artMeshForm(final Object instance) {
        return readProjection().artMeshForm(instance);
    }

    /**
     * Reads the current keyform of a live Deformer instance.
     *
     * @param instance live Deformer instance
     * @return current keyform object
     */
    default Object deformerForm(final Object instance) {
        return readProjection().deformerForm(instance);
    }

    /**
     * Reads ArtMesh geometry (positions, UVs, triangle indices) from a source and live instance.
     *
     * @param source host ArtMesh source
     * @param instance live ArtMesh instance
     * @return validated ArtMesh geometry
     */
    default ArtMeshGeometry geometry(final Object source, final Object instance) {
        return readProjection().geometry(source, instance);
    }

    /**
     * Reads Warp Deformer grid geometry from a source and live instance.
     *
     * @param source host Warp source
     * @param instance live Warp instance
     * @return warp grid
     */
    default WarpGrid warpGrid(final Object source, final Object instance) {
        return readProjection().warpGrid(source, instance);
    }

    /**
     * Reads Rotation Deformer form values from a live instance.
     *
     * @param instance live Rotation Deformer instance
     * @return rotation deformer form
     */
    default RotationDeformerForm rotationForm(final Object instance) {
        return readProjection().rotationForm(instance);
    }

    /**
     * Locates a deformer source by identifier on the active model source.
     *
     * @param identity document identity
     * @param modelSource host model source
     * @param model live host model
     * @param id deformer identifier
     * @return matching deformer source, or {@code null}
     */
    default Object deformerSourceById(
            final String identity, final Object modelSource, final Object model, final DeformerId id) {
        return readProjection().deformerSourceById(identity, modelSource, model, id);
    }

    /**
     * Reads evaluated Core drawable data for the given document identity and drawable ID.
     *
     * @param identity document identity
     * @param id drawable identifier
     * @return Core drawable definition
     */
    default CoreDrawableDefinition evaluated(final String identity, final String id) {
        return readSession().evaluated(identity, id);
    }

    /**
     * Derives an ArtPath's legacy blend mode from its host color composition.
     *
     * @param artPathSource the art path source
     * @return the art path blend mode
     */
    default BlendMode artPathBlendMode(final Object artPathSource) {
        return readSession().artPathBlendMode(artPathSource);
    }

    /**
     * Decodes an ArtPath's host color composition.
     *
     * @param artPathSource the art path source
     * @return the art path color composition
     */
    default ColorComposition artPathColorComposition(final Object artPathSource) {
        return readSession().artPathColorComposition(artPathSource);
    }

    /**
     * Returns the prebound composition read helper for ArtMesh and ArtPath sources.
     *
     * @return the composition read helper
     */
    default EditorCompositionReadSupport compositionReads() {
        return readSession().composition();
    }

    /**
     * Resolves the active or default keyform of an ArtPath source.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return validated ArtPath form
     */
    default Object artPathForm(final Object model, final Object artPathSource) {
        return readArtPathOps().artPathForm(model, artPathSource);
    }

    /**
     * Reads the brush preset GUID referenced by an ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return brush GUID if present
     */
    default Optional<String> artPathBrushGuid(final Object artPathSource) {
        return readArtPathOps().artPathBrushGuid(artPathSource);
    }

    /**
     * Reads the curve algorithm type name of an ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return curve type name if present
     */
    default Optional<String> artPathCurveType(final Object artPathSource) {
        return readArtPathOps().artPathCurveType(artPathSource);
    }

    /**
     * Counts the control points on an ArtPath's active or default form.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return control point count
     */
    default int artPathControlPointCount(final Object model, final Object artPathSource) {
        return readArtPathOps().artPathControlPointCount(model, artPathSource);
    }

    /**
     * Reads all control points of an ArtPath's active or default form.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return immutable list of ArtPath control points
     */
    default List<ArtPathPoint> artPathControlPoints(final Object model, final Object artPathSource) {
        return readArtPathOps().artPathControlPoints(model, artPathSource);
    }

    /**
     * Reads the ArtPath brush preset catalog from the model source.
     *
     * @param modelSource host model source
     * @return immutable list of brush presets
     */
    default List<ArtPathBrushPreset> artPathBrushes(final Object modelSource) {
        return readArtPathOps().artPathBrushes(modelSource);
    }

    /**
     * Decodes a single host ArtPath brush entry into an SDK {@link ArtPathBrushPreset}.
     *
     * @param brush host brush object
     * @param detailsAuthorized whether detail fields are authorized
     * @return decoded brush preset
     */
    default ArtPathBrushPreset readArtPathBrushPreset(final Object brush, final boolean detailsAuthorized) {
        return readArtPathOps().readArtPathBrushPreset(brush, detailsAuthorized);
    }

    /**
     * Reads optional sprite data from a host ArtPath brush entry.
     *
     * @param brush host brush object
     * @return sprite data if present
     */
    default Optional<ArtPathBrushPreset.SpriteData> readBrushSpriteData(final Object brush) {
        return readArtPathOps().readBrushSpriteData(brush);
    }

    /**
     * Reads the multiply color of an ArtPath form.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return multiply color
     */
    default Color artPathMultiplyColor(final Object model, final Object artPathSource) {
        return readArtPathOps().artPathMultiplyColor(model, artPathSource);
    }

    /**
     * Reads the screen color of an ArtPath form.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return screen color
     */
    default Color artPathScreenColor(final Object model, final Object artPathSource) {
        return readArtPathOps().artPathScreenColor(model, artPathSource);
    }

    /**
     * Reads the user data text of an ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return user data text, or empty string
     */
    default String artPathUserData(final Object artPathSource) {
        return readArtPathOps().artPathUserData(artPathSource);
    }

    /**
     * Reads whether an ArtPath source is closed.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return {@code true} if closed
     */
    default boolean artPathClosed(final Object model, final Object artPathSource) {
        return readArtPathOps().artPathClosed(model, artPathSource);
    }

    /**
     * Reads the curve subdivision count ({@code divNum}) of the given ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return curve subdivision count
     */
    default int artPathDivNum(final Object artPathSource) {
        return readArtPathOps().artPathDivNum(artPathSource);
    }

    /**
     * Reads the optional line alignment of an ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return line alignment if present
     */
    default Optional<ArtPathLineAlignment> artPathLineAlignment(final Object artPathSource) {
        return readArtPathOps().artPathLineAlignment(artPathSource);
    }

    /**
     * Resolves an SDK {@link ArtPathLineAlignment} to the host enum constant.
     *
     * @param alignment SDK line alignment
     * @return host line alignment enum constant
     */
    default Object resolveNativeLineAlignment(final ArtPathLineAlignment alignment) {
        return readArtPathOps().resolveNativeLineAlignment(alignment);
    }

    /**
     * Resolves the host default brush setting object.
     *
     * @return host default brush setting object
     */
    default Object resolveDefaultBrushSettingNative() {
        return readArtPathOps().resolveDefaultBrushSettingNative();
    }

    /**
     * Decodes a host default brush setting object into an SDK {@link ArtPathDefaultBrushSetting}.
     *
     * @param setting host default brush setting
     * @return decoded default brush setting
     */
    default ArtPathDefaultBrushSetting readDefaultBrushSettingNative(final Object setting) {
        return readArtPathOps().readDefaultBrushSettingNative(setting);
    }

    /**
     * Reads the active host ArtPath default brush setting.
     *
     * @return default brush setting
     */
    default ArtPathDefaultBrushSetting artPathDefaultBrushSetting() {
        return readArtPathOps().artPathDefaultBrushSetting();
    }

    /**
     * Reads whether an ArtPath source inverts its clipping mask.
     *
     * @param artPathSource host ArtPath source
     * @return {@code true} if clipping mask is inverted
     */
    default boolean artPathInvertClippingMask(final Object artPathSource) {
        return readArtPathOps().artPathInvertClippingMask(artPathSource);
    }

    /**
     * Builds a native host ArtPath point object from an SDK {@link ArtPathPoint}.
     *
     * @param drawableGuid drawable GUID object
     * @param point SDK ArtPath point
     * @return constructed native point
     */
    default Object buildNativeArtPathPoint(final Object drawableGuid, final ArtPathPoint point) {
        return readArtPathOps().buildNativeArtPathPoint(drawableGuid, point);
    }

    /**
     * Resolves a curve type string to the host line algorithm enum constant.
     *
     * @param curveType curve type name
     * @return host line algorithm enum constant
     */
    default Object resolveNativeLineAlgorithm(final String curveType) {
        return readArtPathOps().resolveNativeLineAlgorithm(curveType);
    }

    /**
     * Reads the parent Part identifier of a host object source.
     *
     * @param objectSource host object source
     * @return parent Part identifier, if any
     */
    default Optional<PartId> parentPartId(final Object objectSource) {
        return readProjection().parentPartId(objectSource);
    }

    /**
     * Reads the parent Part index of a host object source within the model source.
     *
     * @param modelSource host model source
     * @param objectSource host object source
     * @return parent Part index, or {@code -1} if unparented
     */
    default int parentPartIndex(final Object modelSource, final Object objectSource) {
        return readProjection().parentPartIndex(modelSource, objectSource);
    }

    /**
     * Verifies that a Deformer reference is still current in the active model.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param expected expected reference
     * @return validated reference
     */
    default DeformerRef currentDeformer(
            final String identity, final Object modelSource, final Object model, final DeformerRef expected) {
        return readSnapshotOps().validateCurrentDeformer(readDeformerSnapshot(identity, modelSource, model), expected);
    }

    /**
     * Resolves a Deformer source for undo/redo replay validation.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param expected expected reference
     * @return validated deformer source
     */
    default Object replayDeformerSource(
            final String identity, final Object modelSource, final Object model, final DeformerRef expected) {
        final Object source = deformerSourceById(identity, modelSource, model, new DeformerId(expected.id()));
        if (source != expected.source()) throw EditorObjectReadProjectionOps.stale("Deformer", expected.id());
        return source;
    }

    /**
     * Verifies that a Glue reference is still current in the active model.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param expected expected reference
     * @return validated reference
     */
    default GlueRef currentGlue(
            final String identity, final Object modelSource, final Object model, final GlueRef expected) {
        return readSnapshotOps().validateCurrentGlue(readGlueSnapshot(identity, modelSource, model), expected);
    }

    /**
     * Verifies that an ArtPath reference is still current in the active model.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param expected expected reference
     * @return validated reference
     */
    default ArtPathRef currentArtPath(
            final String identity, final Object modelSource, final Object model, final ArtPathRef expected) {
        return readSnapshotOps().validateCurrentArtPath(readArtPathSnapshot(identity, modelSource, model), expected);
    }

    /**
     * Resolves the positional index of an ArtPath source in the active model.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param artPathSource art path source
     * @return art path index
     */
    default int artPathIndex(
            final String identity, final Object modelSource, final Object model, final Object artPathSource) {
        final Integer index = readArtPathSnapshot(identity, modelSource, model).index(artPathSource);
        if (index != null) return index;
        throw EditorObjectReadProjectionOps.unavailable("Editor ArtPath is outside the active model.");
    }

    /**
     * Resolves clipping mask ArtMesh IDs for an ArtMesh source.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param artMeshSource art mesh source
     * @return immutable list of mask ArtMesh IDs
     */
    default List<ArtMeshId> maskIds(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        requireCurrent(identity, model);
        return readSnapshotOps()
                .resolveMaskIds(artMeshSource, () -> readArtMeshIdsByGuid(identity, modelSource, model));
    }

    /**
     * Resolves clipping mask ArtMesh IDs for an ArtPath source.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param artPathSource art path source
     * @return immutable list of mask ArtMesh IDs
     */
    default List<ArtMeshId> artPathClippingMaskIds(
            final String identity, final Object modelSource, final Object model, final Object artPathSource) {
        return maskIds(identity, modelSource, model, artPathSource);
    }

    /**
     * Resolves the positional index of a Deformer source in the active model.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param source deformer source
     * @return deformer index
     */
    default int deformerIndex(
            final String identity, final Object modelSource, final Object model, final Object source) {
        final Integer index = readDeformerIndexOrNull(identity, modelSource, model, source);
        if (index != null) return index;
        throw EditorObjectReadProjectionOps.unavailable("Editor Deformer is outside the active model.");
    }

    /**
     * Resolves the parent Deformer index for an object source, or {@code -1} if unparented.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param objectSource object source
     * @return parent deformer index or {@code -1}
     */
    default int parentDeformerIndex(
            final String identity, final Object modelSource, final Object model, final Object objectSource) {
        final Object target = targetDeformerSource(objectSource);
        if (target == null) return -1;
        final Integer index = readDeformerIndexOrNull(identity, modelSource, model, target);
        if (index != null) return index;
        throw EditorObjectReadProjectionOps.unavailable("Editor object target Deformer is outside the active model.");
    }

    /**
     * Resolves the parent Deformer ID for an object source.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param objectSource object source
     * @return optional parent deformer ID
     */
    default Optional<DeformerId> parentDeformerId(
            final String identity, final Object modelSource, final Object model, final Object objectSource) {
        final Object target = targetDeformerSource(objectSource);
        if (target == null) return Optional.empty();
        return Optional.of(new DeformerId(
                readDeformerRef(identity, modelSource, model, target).id()));
    }

    /**
     * Resolves positional indices for a list of ArtMesh IDs in the active model.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param ids art mesh IDs
     * @return list of art mesh indices
     */
    default List<Integer> artMeshIndices(
            final String identity, final Object modelSource, final Object model, final List<ArtMeshId> ids) {
        return readSnapshotOps().artMeshIndices(artMeshes(identity, modelSource, model), ids);
    }

    /**
     * Picks ArtPath line info along a segment on the target ArtMesh.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param artMeshId target art mesh ID
     * @param startPoint segment start point
     * @param endPoint segment end point
     * @param param pick parameters
     * @return line info pick result
     */
    default ArtPathLineInfoPickResult pickArtPathLineInfo(
            final String identity,
            final Object modelSource,
            final Object model,
            final ArtMeshId artMeshId,
            final Point2 startPoint,
            final Point2 endPoint,
            final ArtPathLineInfoPickParam param) {
        Objects.requireNonNull(artMeshId, "artMeshId");
        Objects.requireNonNull(startPoint, "startPoint");
        Objects.requireNonNull(endPoint, "endPoint");
        Objects.requireNonNull(param, "param");
        requireArtPathLineInfoPickAuthorized();
        requireCurrent(identity, model);
        final ObjectRef meshRef = findArtMeshRefById(identity, modelSource, model, artMeshId.value())
                .orElseThrow(() -> new NoSuchElementException("ArtMesh not found: " + artMeshId.value()));
        return readArtPathOps().pickArtPathLineInfoForSource(meshRef.source(), startPoint, endPoint, param);
    }

    /**
     * Validates that a Part source belongs to the model source.
     * @param modelSource model source
     * @param partSource part source
     */
    default void requireCurrentPartSource(final Object modelSource, final Object partSource) {
        if (partSource != null && !readProjection().containsPartSourceUnscoped(modelSource, partSource)) {
            throw EditorObjectReadProjectionOps.stale("Part", readProjection().partSourceIdForError(partSource));
        }
    }

    /**
     * Validates that a Part source belongs to the active model.
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param partSource part source
     */
    default void requireCurrentPartSource(
            final String identity, final Object modelSource, final Object model, final Object partSource) {
        if (partSource != null && !hasPartSource(identity, modelSource, model, partSource)) {
            throw EditorObjectReadProjectionOps.stale("Part", readProjection().partSourceIdForError(partSource));
        }
    }

    /**
     * Validates that a Deformer source belongs to the active model.
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param deformerSource deformer source
     */
    default void requireCurrentDeformerSource(
            final String identity, final Object modelSource, final Object model, final Object deformerSource) {
        if (deformerSource != null && !hasDeformerSource(identity, modelSource, model, deformerSource)) {
            throw EditorObjectReadProjectionOps.stale("Deformer", objectId(deformerSource));
        }
    }

    /**
     * Validates that an ArtMesh source belongs to the active model.
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param artMeshSource art mesh source
     */
    default void requireCurrentArtMeshSource(
            final String identity, final Object modelSource, final Object model, final Object artMeshSource) {
        if (artMeshSource != null && !hasArtMeshSource(identity, modelSource, model, artMeshSource)) {
            throw EditorObjectReadProjectionOps.stale("ArtMesh", objectId(artMeshSource));
        }
    }

    /** Scoped read snapshot handle on the active editor adapter. */
    interface ReadSnapshotScope extends CubismModel.ReadScope {
        @Override
        void close();
    }

    /** Object kind handled by the active editor adapter. */
    enum Kind {
        /** Internal adapter constant for art mesh. */
        ART_MESH("ArtMesh"),
        /** Internal adapter constant for warp. */
        WARP("Warp Deformer"),
        /** Internal adapter constant for rotation. */
        ROTATION("Rotation Deformer");

        /** Human-readable label for this object kind. */
        public final String label;

        Kind(final String label) {
            this.label = label;
        }
    }

    /**
     * Reference to an editor object source and live instance.
     * @param id id
     * @param source source
     * @param instance instance
     */
    record ObjectRef(String id, Object source, Object instance) {}

    /**
     * Reference to an editor deformer source, live instance, and kind.
     * @param id id
     * @param source source
     * @param instance instance
     * @param kind kind
     */
    record DeformerRef(String id, Object source, Object instance, Kind kind) {}

    /**
     * Reference to an editor glue source.
     * @param id id
     * @param source source
     */
    record GlueRef(String id, Object source) {}

    /**
     * Reference to an editor ArtPath source.
     * @param id id
     * @param source source
     */
    record ArtPathRef(String id, Object source) {}

    /**
     * Named native source pair on the active editor adapter.
     * @param id id
     * @param source source
     */
    record NamedSource(String id, Object source) {}
}
