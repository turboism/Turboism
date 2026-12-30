package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.core.MocInfo;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * One Cubism model exposed as natural objects and methods.
 *
 * <p>The object graph is the single recommended parameter read/write plane:
 * {@link #parameters()} yields live {@link Parameter} objects whose {@link Parameter#getValue()} /
 * {@link Parameter#setValue(float)} read and write the Editor authoring value. Immutable
 * point-in-time views exist elsewhere — {@link dev.turboism.sdk.cubism.ParameterSnapshot} inside
 * facade snapshots and {@link dev.turboism.sdk.cubism.core.OwnedParameter} inside the detached
 * owned model — but none of them is a write handle.
 */
@CubismEditor
public interface CubismModel {

    /**
     * Returns this model's stable identity when the model-read contract is admitted.
     *
     * @return the ID
     */
    @CubismEditor(from = "5.0.00")
    ModelId id();

    /**
     * Returns the model's display name.
     *
     * @throws UnsupportedOperationException when the backend does not expose it
     * @return the name
     */
    default String name() {
        throw new UnsupportedOperationException("Cubism model name is unavailable.");
    }

    /**
     * Renames the model through the Editor authoring path.
     *
     * @throws UnsupportedOperationException when the backend does not support name editing
     * @param name the name
     */
    default void setName(final String name) {
        throw new UnsupportedOperationException("Cubism model-name editing is unavailable.");
    }

    /**
     * Returns the model's MOC metadata.
     *
     * @throws UnsupportedOperationException when the backend does not expose MOC inspection
     * @return the MOC info
     */
    default MocInfo mocInfo() {
        throw new UnsupportedOperationException("Cubism MOC metadata is unavailable.");
    }

    /**
     * Returns the model's parameter-definition document projection.
     * @throws UnsupportedOperationException when the backend does not expose parameter definitions
     * @return the parameter definitions
     */
    @CubismEditor(from = "5.0.00")
    default ParameterDefinitions parameterDefinitions() {
        throw new UnsupportedOperationException("Cubism parameter-definition access is unavailable.");
    }

    /**
     * Returns the Editor model-instance list (host {@code CModelSource.getModelInstances()}).
     *
     * <p>Read-only: instance creation and switching are Editor-internal operations with
     * no verified authoring/undo evidence, so no write projection is declared.</p>
     * @throws UnsupportedOperationException when the backend does not expose model instances
     * @return the model instances
     */
    default List<ModelInstance> modelInstances() {
        throw new UnsupportedOperationException("Cubism model-instance access is unavailable.");
    }

    /**
     * Returns the Editor's current model instance, when one is selected.
     * @throws UnsupportedOperationException when the backend does not expose model instances
     * @return an optional current model instance
     */
    default Optional<ModelInstance> currentModelInstance() {
        throw new UnsupportedOperationException("Cubism current-model-instance access is unavailable.");
    }

    /**
     * Returns whether the Editor is currently editing the model source.
     * @throws UnsupportedOperationException when the backend does not expose the editing state
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean modelEditing() {
        throw new UnsupportedOperationException("Cubism model-editing state is unavailable.");
    }

    /**
     * Returns the model's read-only physics settings document projection.
     * @throws UnsupportedOperationException when the backend does not expose the physics settings document
     * @return the physics settings
     */
    default PhysicsSettings physicsSettings() {
        throw new UnsupportedOperationException("Cubism physics-settings document access is unavailable.");
    }

    /**
     * Replaces the model's physics settings groups and global forces on the Editor thread.
     *
     * @param document complete physics settings document to apply
     * @throws UnsupportedOperationException when the backend does not support physics settings editing
     */
    @CubismEditor(from = "5.0.00")
    default void replacePhysicsSettings(final PhysicsSettings.DocumentSpec document) {
        throw new UnsupportedOperationException("Cubism physics-settings editing is unavailable.");
    }

    /**
     * Returns the model's auto-Yure (Auto Sway) inspection and authoring handle.
     *
     * <p>Reads project evaluated {@code CAutoYureConfigExtension} bindings; writes invoke the
     * non-dialog native Auto Sway creator and persist {@code CAutoYureConfigExtension} inside
     * a single native Editor Undo step.</p>
     * @throws UnsupportedOperationException when the backend does not expose auto-Yure access
     * @return the auto yure
     */
    @CubismEditor(from = "5.1.00")
    default AutoYure autoYure() {
        throw new UnsupportedOperationException("Cubism auto-Yure evaluation access is unavailable.");
    }

    /**
     * Returns the model's Apply 3D Rotation Expression ({@code CRotate3DExtension}) inspection and
     * authoring handle.
     *
     * <p>Reads project evaluated {@code CRotate3DExtension} bindings across deformers, ArtMeshes,
     * and ArtPaths; writes update extension settings and regenerate keyforms without opening
     * {@code Rotate3DSettingDialog} inside a single native Editor Undo step.</p>
     * @throws UnsupportedOperationException when the backend does not expose 3D rotation access
     * @return the 3D rotation handle for this model
     */
    @CubismEditor(from = "5.1.00")
    default Rotate3D rotate3d() {
        throw new UnsupportedOperationException("Cubism 3D rotation access is unavailable.");
    }

    /**
     * Returns the Cubism 5.2+ Animation Parameter Controllers inspection, authoring, and
     * {@code .paramctrl3.json} persistence handle.
     *
     * @throws UnsupportedOperationException when the backend does not expose parameter controllers
     * @return the parameter controllers handle for this model
     */
    @CubismEditor(from = "5.2.00")
    default ParameterControllers parameterControllers() {
        throw new UnsupportedOperationException("Cubism Parameter Controller access is unavailable.");
    }

    /**
     * Returns the stateless Auto Generation of Facial Motion ({@code autoface}) authoring handle.
     *
     * <p>No persistent Editor document entry exists for auto-face evaluation state; callers check
     * local ONNX model readiness via {@link AutoFace#modelStatus()} and invoke deformer or motion
     * generation inside a single native Editor Undo step.</p>
     * @throws UnsupportedOperationException when the backend does not expose auto-face authoring
     * @return the auto facial motion handle for this model
     */
    @CubismEditor(from = "5.0.00")
    default AutoFace autoFace() {
        throw new UnsupportedOperationException("Cubism auto-face authoring is unavailable.");
    }

    /**
     * Returns the native Auto-Mesh preset catalog ({@code MeshGeneratePreset}) exposing built-in
     * default presets and user-saved presets.
     *
     * @throws UnsupportedOperationException when the backend does not expose native Auto-Mesh presets
     * @return the native Auto-Mesh preset catalog
     */
    @CubismEditor(from = "5.0.00")
    default AutoMeshPresetCatalog autoMeshPresets() {
        throw new UnsupportedOperationException("Cubism native Auto-Mesh preset catalog is unavailable.");
    }

    /**
     * Returns the model's animation file-content documents.
     *
     * <p>Animation scene add/delete ({@code CAnimationFileContent.addScene /
     * deleteScene / setCurrentSceneDoc}) has no reviewed Undo registration in Cubism
     * 5.2.03, 5.3.02, or 5.3.03, so scene writes stay unavailable (fail closed).</p>
     * @throws UnsupportedOperationException when the backend does not expose animation documents
     * @return the animation documents
     */
    default List<AnimationDocument> animationDocuments() {
        throw new UnsupportedOperationException("Cubism animation-document access is unavailable.");
    }

    /**
     * Returns the model's texture library projection.
     *
     * <p>Reads expose the Editor's {@code CTextureManager} document state (raw
     * images, model image groups, texture atlases); writes are Editor-authoring
     * operations inside the native Undo envelope.</p>
     * @throws UnsupportedOperationException when the backend does not expose the texture library
     * @return the textures
     */
    default ModelTextures textures() {
        throw new UnsupportedOperationException("Cubism texture-library access is unavailable.");
    }

    /**
     * Renders the current model document state into an offscreen raster of
     * {@code width}x{@code height} pixels using the Editor's own renderer, and
     * returns an owned immutable copy of the pixels.
     *
     * <p>This is a read of document state: the current parameter set of the
     * active model instance is rendered, never a stored or synthetic frame. The
     * call fails when the host cannot produce the raster, when the raster does
     * not match the requested dimensions, or when the temporary render instance
     * cannot be observed to leave the model unchanged — no cached, cropped,
     * rescaled or fallback image is ever substituted.</p>
     *
     * @param width the width
     * @param height the height
     * @return the render pixels
     */
    @CubismEditor(from = "5.0.00")
    default CubismRenderedPixels renderPixels(final int width, final int height) {
        throw new UnsupportedOperationException("Cubism native model rendering is unavailable.");
    }

    /**
     * Exports MOC3 bytes, atlas textures, and optional runtime bundle JSON files through the
     * official Editor exporter. The model must already have a valid atlas. The exporter works on
     * its own copy; it does not save files or add an Undo entry to the current document.
     * All settings are explicit and the returned data is bounded and owned by the caller.
     * The ArtMesh display information option requires a verified Cubism 5.3.05 host or later.
     *
     * @throws UnsupportedOperationException if the host cannot provide the requested format or output
     * @param settings the settings
     * @return the export MOC
     */
    @CubismEditor
    default CubismMocExport exportMoc(final CubismMocExportSettings settings) {
        throw new UnsupportedOperationException("Cubism official MOC export is unavailable.");
    }

    /**
     * Exports a validated Cubism Expression3 ({@code .exp3.json}) document directly from this
     * model without requiring an {@link AnimationScene}.
     *
     * <p>When {@code parameters} is empty, the current parameter values of {@link #parameters()}
     * are captured with {@code "Overwrite"} blending.</p>
     *
     * @param fadeInTime fade-in duration in seconds ({@code >= 0})
     * @param fadeOutTime fade-out duration in seconds ({@code >= 0})
     * @param parameters explicit expression parameter entries, or empty to snapshot current model parameters
     * @return validated {@code .exp3.json} document text
     */
    @CubismEditor
    default String exportExpressionJson(
            final double fadeInTime,
            final double fadeOutTime,
            final List<dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings.ExpressionParameter> parameters) {
        final var settings = new dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings(
                "expression",
                java.util.Set.of(dev.turboism.sdk.cubism.export.RuntimeAnimationAssetKind.EXP3),
                fadeInTime,
                fadeOutTime,
                parameters,
                List.of(),
                List.of());
        return dev.turboism.sdk.cubism.export.RuntimeAnimationExporter.exportExp3Json(this, settings);
    }

    /**
     * Exports a validated Cubism Expression3 ({@code .exp3.json}) document from a native
     * {@link dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionSnapshot},
     * preserving only enabled parameters, their explicit blend modes ({@code Add}/{@code Multiply}/
     * {@code Overwrite}), and fade timings without dumping all model parameters.
     *
     * @param expression native expression snapshot
     * @return validated {@code .exp3.json} document text
     */
    @CubismEditor
    default String exportExpressionJson(
            final dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionSnapshot expression) {
        java.util.Objects.requireNonNull(expression, "expression");
        final double fadeInSec = expression.fadeInMs() == null ? 0.0 : expression.fadeInMs() / 1000.0;
        final double fadeOutSec = expression.fadeOutMs() == null ? 0.0 : expression.fadeOutMs() / 1000.0;
        final List<dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings.ExpressionParameter> enabledParams =
                expression.parameters().stream()
                        .filter(
                                dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService
                                                .ExpressionParameterSnapshot::enabled)
                        .map(param ->
                                new dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings.ExpressionParameter(
                                        param.parameterId(),
                                        param.value(),
                                        param.blendMode().exp3Name()))
                        .toList();
        final var settings = new dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings(
                expression.name(),
                java.util.Set.of(dev.turboism.sdk.cubism.export.RuntimeAnimationAssetKind.EXP3),
                fadeInSec,
                fadeOutSec,
                enabledParams,
                List.of(),
                List.of());
        return dev.turboism.sdk.cubism.export.RuntimeAnimationExporter.exportExp3Json((CubismModel) null, settings);
    }

    /**
     * Exports a validated Cubism Pose3 ({@code .pose3.json}) document directly from this model
     * without requiring an {@link AnimationScene}.
     *
     * <p>When {@code poseGroups} is empty, mutually exclusive part groups are derived from
     * {@link #parts()} hierarchy metadata.</p>
     *
     * @param fadeInTime fade-in duration in seconds ({@code >= 0})
     * @param poseGroups explicit pose part groups, or empty to derive from model part hierarchy
     * @return validated {@code .pose3.json} document text
     */
    @CubismEditor
    default String exportPoseJson(
            final double fadeInTime,
            final List<List<dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings.PosePart>> poseGroups) {
        final var settings = new dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings(
                "pose",
                java.util.Set.of(dev.turboism.sdk.cubism.export.RuntimeAnimationAssetKind.POSE3),
                fadeInTime,
                0.0,
                List.of(),
                poseGroups,
                List.of());
        return dev.turboism.sdk.cubism.export.RuntimeAnimationExporter.exportPose3Json(this, settings);
    }

    /**
     * Exports a validated Cubism Pose3 ({@code .pose3.json}) document from a native
     * {@link dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseSnapshot},
     * preserving explicit mutually exclusive groups and cross-hierarchy {@code Link} parts without
     * falling back to parent/child sibling heuristics.
     *
     * @param pose native pose snapshot
     * @return validated {@code .pose3.json} document text
     */
    @CubismEditor
    default String exportPoseJson(
            final dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseSnapshot pose) {
        java.util.Objects.requireNonNull(pose, "pose");
        final double fadeInSec = pose.fadeInMs() == null ? 0.0 : pose.fadeInMs() / 1000.0;
        final List<List<dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings.PosePart>> groups =
                pose.groups().stream()
                        .map(group -> group.parts().stream()
                                .map(row -> new dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings.PosePart(
                                        row.partId(),
                                        row.linkPartId().isEmpty() ? List.of() : List.of(row.linkPartId())))
                                .toList())
                        .filter(group -> !group.isEmpty())
                        .toList();
        final var settings = new dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings(
                "pose",
                java.util.Set.of(dev.turboism.sdk.cubism.export.RuntimeAnimationAssetKind.POSE3),
                fadeInSec,
                0.0,
                List.of(),
                groups,
                List.of());
        return dev.turboism.sdk.cubism.export.RuntimeAnimationExporter.exportPose3Json((CubismModel) null, settings);
    }

    /**
     * Returns the model's structural and render-resource statistics.
     *
     * @return the statistics
     */
    default ModelStatistics statistics() {
        return ModelStatisticsCalculator.calculate(this);
    }

    /**
     * Runs headless deformer containment and hierarchy validation on this model without opening
     * any Swing UI dialog.
     *
     * @return immutable deformer validation report
     */
    @CubismEditor(from = "5.0.00")
    default DeformerValidationReport validateDeformers() {
        return DeformerContainmentValidator.validateDeformers(this);
    }

    /**
     * Runs headless parameter-mapping validation on this model without opening any Swing UI dialog.
     *
     * @return immutable parameter-mapping validation report
     */
    @CubismEditor(from = "5.0.00")
    default ParameterMappingReport validateParameterMappings() {
        return ParameterMappingValidator.validateAll(this);
    }

    /**
     * Returns a read-only diagnostic snapshot of native host {@code ConflictPolygon} counts across
     * all drawables of this model.
     *
     * <p>Native {@code ConflictPolygon} tracking was introduced in Cubism Editor 5.3.00. On earlier
     * versions (5.0.00..5.2.03) or non-Editor backends, this method fails closed with
     * {@link UnsupportedOperationException}.</p>
     *
     * @return immutable host conflict-polygon diagnostic report
     * @throws UnsupportedOperationException when the host version does not support conflict-polygon diagnostics
     */
    @CubismEditor(from = "5.3.00")
    default HostConflictPolygonReport hostConflictPolygons() {
        throw new UnsupportedOperationException(
                "Host conflict-polygon diagnostics require Cubism Editor 5.3.00 or later.");
    }

    /**
     * Returns a read-only diagnostic snapshot of native host {@code ConflictPolygon} counts and
     * optional bounded XY conflict triangle vertices for drawables matching {@code query}.
     *
     * <p>Host {@code getConflictPolygonVertices()} encodes vertices as 2 floats {@code (x, y)} per
     * vertex and 3 vertices per conflict triangle. This operation is strictly read-only and does
     * not mutate model data, conflict caches, or editor highlight preferences.</p>
     *
     * @param query query filter and vertex budget options
     * @return immutable host conflict-polygon diagnostic report
     * @throws UnsupportedOperationException when the host version does not support conflict-polygon diagnostics
     */
    @CubismEditor(from = "5.3.00")
    default HostConflictPolygonDiagnosticReport hostConflictPolygons(final HostConflictPolygonQuery query) {
        throw new UnsupportedOperationException(
                "Host conflict-polygon diagnostics require Cubism Editor 5.3.00 or later.");
    }

    /**
     * Returns Cubism Editor's current global {@code ConflictPolygon} viewport highlight state.
     *
     * <p>This is a read-only query of editor-global state and does not modify model data or
     * editor preferences.</p>
     *
     * @return immutable viewport highlight state snapshot
     * @throws UnsupportedOperationException when the host version does not support conflict-polygon diagnostics
     */
    @CubismEditor(from = "5.3.00")
    default HostConflictPolygonHighlightState hostConflictPolygonHighlight() {
        throw new UnsupportedOperationException(
                "Host conflict-polygon diagnostics require Cubism Editor 5.3.00 or later.");
    }

    /**
     * Synchronously recalculates Cubism Editor's native {@code ConflictPolygon} cache for the
     * specified drawables (or all ArtMesh drawables when {@code drawableIds} is empty).
     *
     * <p>This updates runtime conflict caches synchronously on the UI thread without polling or
     * background timers and does not enter the document undo stack.</p>
     *
     * @param drawableIds target drawable identifiers, or an empty list to update all drawables
     * @return number of drawables whose conflict-polygon cache was updated
     * @throws UnsupportedOperationException when the host version does not support conflict-polygon controls
     */
    @CubismEditor(from = "5.3.00")
    default int updateHostConflictPolygons(final List<ArtMeshId> drawableIds) {
        throw new UnsupportedOperationException(
                "Host conflict-polygon controls require Cubism Editor 5.3.00 or later.");
    }

    /**
     * Synchronously clears Cubism Editor's native {@code ConflictPolygon} cache for the specified
     * drawables (or all ArtMesh drawables when {@code drawableIds} is empty).
     *
     * <p>This clears runtime conflict caches synchronously on the UI thread and does not enter the
     * document undo stack.</p>
     *
     * @param drawableIds target drawable identifiers, or an empty list to clear all drawables
     * @return number of drawables whose conflict-polygon cache was cleared
     * @throws UnsupportedOperationException when the host version does not support conflict-polygon controls
     */
    @CubismEditor(from = "5.3.00")
    default int clearHostConflictPolygons(final List<ArtMeshId> drawableIds) {
        throw new UnsupportedOperationException(
                "Host conflict-polygon controls require Cubism Editor 5.3.00 or later.");
    }

    /**
     * Updates Cubism Editor's global {@code ConflictPolygon} viewport highlight toggle and RGBA
     * color.
     *
     * <p><strong>Editor-global side effect:</strong> Highlight visibility is persisted to Cubism
     * Editor's global {@code UUConfig("conflictPolygon.highlightEnabled")} preference and neither
     * the toggle nor the color enters the document undo stack.</p>
     *
     * @param enabled whether conflict-polygon viewport highlighting should be enabled
     * @param color RGBA highlight color with each channel within {@code [0.0, 1.0]}
     * @return resulting viewport highlight state snapshot
     * @throws UnsupportedOperationException when the host version does not support conflict-polygon controls
     */
    @CubismEditor(from = "5.3.00")
    default HostConflictPolygonHighlightState setHostConflictPolygonHighlight(
            final boolean enabled, final Color color) {
        throw new UnsupportedOperationException(
                "Host conflict-polygon controls require Cubism Editor 5.3.00 or later.");
    }

    /**
     * Immutable PSD resource snapshots associated with this Editor model.
     * @throws UnsupportedOperationException when the backend does not expose PSD snapshots
     * @return the PSD documents
     */
    default List<PsdClipMaskDocumentSnapshot> psdDocuments() {
        throw new UnsupportedOperationException("Cubism PSD snapshot access is unavailable.");
    }

    /**
     * Returns whether the Editor's default keyform is locked.
     * @throws UnsupportedOperationException when the backend does not expose the default-keyform lock state
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean defaultKeyformLocked() {
        throw new UnsupportedOperationException("Cubism default-keyform lock state is unavailable.");
    }

    /**
     * Changes whether the Editor's default keyform is locked.
     * @throws UnsupportedOperationException when the backend does not support default-keyform lock editing
     * @param locked the locked
     */
    default void setDefaultKeyformLocked(final boolean locked) {
        throw new UnsupportedOperationException("Cubism default-keyform lock editing is unavailable.");
    }

    /**
     * Returns the active Cubism Editor model editing level.
     * @throws UnsupportedOperationException when the backend does not expose the edit level
     * @return the edit level
     */
    default ModelEditLevel editLevel() {
        throw new UnsupportedOperationException("Cubism model edit-level state is unavailable.");
    }

    /**
     * Switches the active Cubism Editor model editing level.
     * @throws UnsupportedOperationException when the backend does not support edit-level switching
     * @param level the level
     */
    default void setEditLevel(final ModelEditLevel level) {
        throw new UnsupportedOperationException("Cubism model edit-level switching is unavailable.");
    }

    /**
     * Returns the model's configured target Cubism SDK version, or empty when unselected.
     * @throws UnsupportedOperationException when the backend does not expose the target version
     * @return an optional target version
     */
    @CubismEditor(from = "5.0.00")
    default Optional<ModelTargetVersion> targetVersion() {
        throw new UnsupportedOperationException("Cubism model target-version state is unavailable.");
    }

    /**
     * Returns the selectable target versions supported by the running Cubism Editor host.
     * @throws UnsupportedOperationException when the backend does not expose supported target versions
     * @return the supported target versions
     */
    @CubismEditor(from = "5.0.00")
    default List<ModelTargetVersion> supportedTargetVersions() {
        throw new UnsupportedOperationException("Cubism supported target versions are unavailable.");
    }

    /**
     * Changes the model's target Cubism SDK version and refreshes the Editor toolbar and inspector.
     *
     * @param version target version supported by the running Cubism Editor host
     * @throws IllegalArgumentException when the running host does not support {@code version}
     * @throws UnsupportedOperationException when the backend does not support target-version switching
     */
    @CubismEditor(from = "5.0.00")
    default void setTargetVersion(final ModelTargetVersion version) {
        throw new UnsupportedOperationException("Cubism model target-version switching is unavailable.");
    }

    /**
     * Returns the model's immutable canvas metrics.
     * @throws UnsupportedOperationException when the backend does not expose canvas metrics
     * @return the canvas
     */
    @CubismEditor(from = "5.0.00")
    default Canvas canvas() {
        throw new UnsupportedOperationException("Cubism canvas access is unavailable.");
    }

    /**
     * Returns the Editor model profile metrics (pixels-per-unit and origin).
     *
     * @throws UnsupportedOperationException when the backend does not expose them
     * @return the profile
     */
    default ModelProfile profile() {
        throw new UnsupportedOperationException("Cubism model profile is unavailable.");
    }

    /**
     * Returns the model's parameter collection.
     *
     * <p>This is the recommended read/write entry: {@code parameters().find(id).setValue(v)}
     * performs a single validated, undoable Editor write.
     *
     * @return the parameters
     */
    Parameters parameters();

    /**
     * Returns the model's parameter-group collection.
     *
     * @throws UnsupportedOperationException when the backend does not expose parameter groups
     * @return the parameter groups
     */
    default ParameterGroups parameterGroups() {
        throw new UnsupportedOperationException("Cubism parameter-group access is unavailable.");
    }

    /**
     * Returns the binding-edit operations for one parameter.
     *
     * @param parameterId the parameter whose bindings are edited
     * @throws UnsupportedOperationException when the backend does not support binding edits
     * @return the parameter bindings
     */
    default ParameterBindingOperations parameterBindings(final dev.turboism.sdk.cubism.id.ParameterId parameterId) {
        throw new UnsupportedOperationException("Cubism parameter-binding editing is unavailable.");
    }

    /**
     * Returns the batch binding-edit operations spanning multiple parameters.
     *
     * @throws UnsupportedOperationException when the backend does not support batch edits
     * @return the parameter binding batch
     */
    default ParameterBindingBatchOperations parameterBindingBatch() {
        throw new UnsupportedOperationException("Cubism parameter-binding batch editing is unavailable.");
    }

    /**
     * Returns every parameter, Part, Deformer and ArtMesh name with its parent links in one read.
     *
     * <p>A caller that visits every object pays a full re-validation per property when it reads
     * live handles, so a batch that only needs names and parent links reads this index once
     * instead of asking the host per object. The index is a detached value: it does not track
     * later Editor edits.</p>
     *
     * @throws UnsupportedOperationException when the backend does not expose a batch naming read
     * @return the naming index
     */
    default ModelNamingIndex namingIndex() {
        throw new UnsupportedOperationException("Cubism model naming index is unavailable.");
    }

    /**
     * Returns the model's part collection.
     *
     * @return the parts
     */
    Parts parts();

    /**
     * Returns the model's drawable (ArtMesh) collection.
     *
     * @return the drawables
     */
    Drawables drawables();

    /**
     * Applies one batch of ArtMesh draw-order shifts (relative delta or absolute) clamped to
     * {@code [0, 1000]} inside a single Editor Undo step.
     *
     * <p>All targets are validated before mutation. Unselected ArtMeshes remain unchanged.</p>
     *
     * @param shifts the draw-order shifts to apply; each ArtMesh may appear at most once
     * @throws IllegalArgumentException when {@code shifts} is null, repeats an ArtMesh, or references an unknown ArtMesh
     * @throws UnsupportedOperationException when the backend does not support batch draw-order shifting
     */
    @CubismEditor(from = "5.0.00")
    default void shiftDrawOrders(final List<DrawOrderShift> shifts) {
        throw new UnsupportedOperationException("Cubism batch draw-order shifting is unavailable.");
    }

    /**
     * Applies one conditional clip-mask replacement batch as one Editor edit.
     * @throws UnsupportedOperationException when the backend does not support clip-mask authoring replacement
     * @param replacements the replacements
     */
    default void replaceArtMeshClipMasks(final java.util.List<ClipMaskReplacement> replacements) {
        throw new UnsupportedOperationException("Cubism clip-mask authoring replacement is unavailable.");
    }

    /**
     * Returns the model's unified deformer collection.
     *
     * @return the deformers
     */
    Deformers deformers();

    /**
     * Applies one conditional deformer rename batch as one Editor edit.
     *
     * <p>The batch is all-or-nothing: when any deformer no longer carries its expected name, no
     * deformer is renamed. Every rename shares one Editor Undo step and one palette refresh, so a
     * batch of hundreds does not pay a full refresh per deformer.</p>
     *
     * @param renames the renames to apply; each deformer may appear once
     * @throws IllegalArgumentException when a deformer appears more than once
     * @throws IllegalStateException when a deformer's expected name no longer matches
     * @throws UnsupportedOperationException when the backend does not support batch renaming
     */
    default void renameDeformers(final java.util.List<DeformerRename> renames) {
        throw new UnsupportedOperationException("Cubism batch deformer renaming is unavailable.");
    }

    /**
     * Applies one conditional multi-object rename batch across Parts, Deformers, ArtMeshes, and
     * Parameters as one Editor edit.
     *
     * <p>The batch is all-or-nothing: when any target object no longer carries its expected name,
     * no object is renamed. Every rename shares one Editor Undo step and coalesced palette
     * refreshes.</p>
     *
     * @param renames the renames to apply; each {@code (kind, objectId)} pair may appear once
     * @throws IllegalArgumentException when an object appears more than once
     * @throws IllegalStateException when a target object's expected name no longer matches
     * @throws UnsupportedOperationException when the backend does not support multi-object batch renaming
     */
    @CubismEditor(from = "5.0.00")
    default void renameObjects(final java.util.List<ObjectRename> renames) {
        throw new UnsupportedOperationException("Cubism batch object renaming is unavailable.");
    }

    /**
     * Returns the model's Warp Deformer collection.
     *
     * @throws UnsupportedOperationException when the backend does not expose Warp Deformers
     * @return the warp deformers
     */
    default WarpDeformers warpDeformers() {
        throw new UnsupportedOperationException("Cubism Warp Deformer access is unavailable.");
    }

    /**
     * Returns the model's Rotation Deformer collection.
     *
     * @throws UnsupportedOperationException when the backend does not expose Rotation Deformers
     * @return the rotation deformers
     */
    default RotationDeformers rotationDeformers() {
        throw new UnsupportedOperationException("Cubism Rotation Deformer access is unavailable.");
    }

    /**
     * Returns the model's glue collection.
     *
     * @return the glues
     */
    @CubismEditor(from = "5.0.00")
    Glues glues();

    /**
     * Returns the model's Cubism 5 ArtPath collection.
     *
     * @return ArtPath collection for this model
     * @throws UnsupportedOperationException when the backend does not expose ArtPaths
     */
    @CubismEditor(from = "5.0.00")
    default ArtPaths artPaths() {
        throw new UnsupportedOperationException("Cubism ArtPath access is unavailable.");
    }

    /**
     * Returns the model's Cubism 5.3+ Model Alias collection.
     *
     * @return Alias collection for this model
     * @throws UnsupportedOperationException when the backend does not expose Model Aliases
     */
    @CubismEditor(from = "5.3.00")
    default Aliases aliases() {
        throw new UnsupportedOperationException("Cubism Model Alias access is unavailable.");
    }

    /**
     * Returns the model's Eye Blink and Lip Sync parameter groups ({@code CEffectParameterGroups}).
     *
     * <p>These groups are separate from UI parameter palette folders ({@link #parameterGroups()}).</p>
     *
     * @return typed Eye Blink and Lip Sync parameter groups
     * @throws UnsupportedOperationException when the backend does not expose verified effect parameter groups
     */
    @CubismEditor(from = "5.0.00")
    default EffectParameterGroups effectParameterGroups() {
        throw new UnsupportedOperationException("Cubism Eye Blink and Lip Sync parameter groups are unavailable.");
    }

    /**
     * Replaces the model's Eye Blink and Lip Sync parameter groups in a single native Editor Undo step.
     *
     * <p>All referenced parameter IDs are validated against the active model before mutating.</p>
     *
     * @param spec replacement Eye Blink and Lip Sync parameter groups
     * @return updated Eye Blink and Lip Sync parameter groups
     * @throws IllegalArgumentException when {@code spec} is null or references an unknown parameter ID
     * @throws UnsupportedOperationException when the backend does not expose verified effect parameter group writes
     */
    @CubismEditor(from = "5.0.00")
    default EffectParameterGroups replaceEffectParameterGroups(final EffectParameterGroups.DocumentSpec spec) {
        java.util.Objects.requireNonNull(spec, "spec");
        throw new UnsupportedOperationException(
                "Cubism Eye Blink and Lip Sync parameter group writing is unavailable.");
    }

    /**
     * Returns the model's MotionSync settings ({@code CMotionSyncSettingSourceSet}).
     *
     * @return typed MotionSync settings projection
     * @throws UnsupportedOperationException when the backend does not expose verified MotionSync settings
     */
    @CubismEditor(from = "5.0.00")
    default MotionSyncSettings motionSyncSettings() {
        throw new UnsupportedOperationException("Cubism MotionSync settings are unavailable.");
    }

    /**
     * Replaces the model's MotionSync settings in a single native Editor Undo step.
     *
     * <p>All referenced parameter IDs are validated against the active model before mutating.</p>
     *
     * @param spec replacement MotionSync settings document
     * @return updated MotionSync settings projection
     * @throws IllegalArgumentException when {@code spec} is null or references an unknown parameter ID
     * @throws UnsupportedOperationException when the backend does not expose verified MotionSync writes
     */
    @CubismEditor(from = "5.0.00")
    default MotionSyncSettings replaceMotionSyncSettings(final MotionSyncSettings.DocumentSpec spec) {
        java.util.Objects.requireNonNull(spec, "spec");
        throw new UnsupportedOperationException("Cubism MotionSync settings writing is unavailable.");
    }

    /**
     * Performs non-dialog programmatic MotionSync baking using the host's verified MotionSync analyzer
     * and baking acceleration hooks.
     *
     * @param request baking request specifying setting ID, audio file, FPS, options, and optional timeline target
     * @return baked parameter keyframes and write summary
     * @throws IllegalArgumentException when {@code request} is null, references an unknown setting or parameter,
     *     or specifies an invalid audio file
     * @throws IllegalStateException when invoked synchronously on the Swing EDT instead of
     *     {@link #bakeMotionSyncAsync(MotionSyncSettings.BakeRequest)}
     * @throws UnsupportedOperationException when the backend does not expose verified non-dialog MotionSync baking
     */
    @CubismEditor(from = "5.0.00")
    default MotionSyncSettings.BakeResult bakeMotionSync(final MotionSyncSettings.BakeRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("Cubism MotionSync baking is unavailable.");
    }

    /**
     * Performs event-driven asynchronous non-dialog programmatic MotionSync baking using the host's
     * verified MotionSync analyzer and baking acceleration hooks.
     *
     * <p>Stage 1 snapshots the model and setting briefly on the Swing EDT, Stage 2 runs CRI audio
     * analysis, resampling, and frame stepping off-EDT, and Stage 3 commits the baked keyframes on
     * the EDT when an animation target is present.</p>
     *
     * @param request baking request specifying setting ID, audio file, FPS, options, and optional timeline target
     * @return completion stage yielding baked parameter keyframes and write summary
     * @throws IllegalArgumentException when {@code request} is null, references an unknown setting or parameter,
     *     or specifies an invalid audio file
     * @throws UnsupportedOperationException when the backend does not expose verified non-dialog MotionSync baking
     */
    @CubismEditor(from = "5.0.00")
    default CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final MotionSyncSettings.BakeRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("Cubism MotionSync baking is unavailable.");
    }

    /**
     * Performs non-dialog programmatic MotionSync baking using an opaque {@code UserFileHandle}
     * read grant instead of a raw filesystem path.
     *
     * @param request capability-safe baking request specifying setting ID, active read grant, FPS,
     *     options, and optional timeline target
     * @return baked parameter keyframes and write summary
     * @throws IllegalArgumentException when {@code request} is null, references an unknown setting
     *     or parameter, or carries an invalid, revoked, or unreadable file grant
     * @throws IllegalStateException when invoked synchronously on the Swing EDT instead of
     *     {@link #bakeMotionSyncAsync(MotionSyncSettings.UserFileBakeRequest)}
     * @throws UnsupportedOperationException when the backend does not expose verified non-dialog
     *     MotionSync baking
     */
    @CubismEditor(from = "5.0.00")
    default MotionSyncSettings.BakeResult bakeMotionSync(final MotionSyncSettings.UserFileBakeRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("Cubism MotionSync baking is unavailable.");
    }

    /**
     * Performs event-driven asynchronous non-dialog programmatic MotionSync baking using an opaque
     * {@code UserFileHandle} read grant instead of a raw filesystem path.
     *
     * <p>Stage 1 resolves the grant and snapshots the model and setting briefly on the Swing EDT,
     * Stage 2 runs CRI audio analysis, resampling, and frame stepping off-EDT, and Stage 3 commits
     * the baked keyframes on the EDT when an animation target is present.</p>
     *
     * @param request capability-safe baking request specifying setting ID, active read grant, FPS,
     *     options, and optional timeline target
     * @return completion stage yielding baked parameter keyframes and write summary
     * @throws IllegalArgumentException when {@code request} is null, references an unknown setting
     *     or parameter, or carries an invalid, revoked, or unreadable file grant
     * @throws UnsupportedOperationException when the backend does not expose verified non-dialog
     *     MotionSync baking
     */
    @CubismEditor(from = "5.0.00")
    default CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final MotionSyncSettings.UserFileBakeRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("Cubism MotionSync baking is unavailable.");
    }

    /**
     * Performs non-dialog programmatic physics-to-animation baking using Cubism's native two-loop
     * physics simulation and optional curve reduction hooks.
     *
     * @param request baking request specifying target animation track, frame range, physics group
     *     or output parameter filters, FPS, {@code ParamBreath} inclusion, curve mode, and optional
     *     scene backup
     * @return summary of baked output parameters, resulting keyframe counts, and optional backup scene GUID
     * @throws IllegalArgumentException when {@code request} is null or references an unknown
     *     animation document, scene, track, physics group, or output parameter
     * @throws IllegalStateException when invoked synchronously on the Swing EDT instead of
     *     {@link #bakePhysicsAsync(PhysicsSettings.PhysicsBakeRequest)}
     * @throws UnsupportedOperationException when the backend does not expose verified non-dialog
     *     physics baking
     */
    @CubismEditor(from = "5.0.00")
    default PhysicsSettings.PhysicsBakeResult bakePhysics(final PhysicsSettings.PhysicsBakeRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("Cubism physics baking is unavailable.");
    }

    /**
     * Performs event-driven asynchronous non-dialog physics-to-animation baking using Cubism's
     * native two-loop physics simulation and optional curve reduction hooks.
     *
     * <p>Stage 1 snapshots the model and timeline briefly on the Swing EDT, Stage 2 executes the
     * two-pass physics simulation off-EDT, and Stage 3 commits the baked keyframes in one native
     * Undo step on the EDT without blocking the UI thread during simulation.</p>
     *
     * @param request baking request specifying target animation track, frame range, physics group
     *     or output parameter filters, FPS, {@code ParamBreath} inclusion, curve mode, and optional
     *     scene backup
     * @return completion stage yielding the summary of baked output parameters, resulting keyframe
     *     counts, and optional backup scene GUID
     * @throws IllegalArgumentException when {@code request} is null or references an unknown
     *     animation document, scene, track, physics group, or output parameter
     * @throws UnsupportedOperationException when the backend does not expose verified non-dialog
     *     physics baking
     */
    @CubismEditor(from = "5.0.00")
    default CompletionStage<PhysicsSettings.PhysicsBakeResult> bakePhysicsAsync(
            final PhysicsSettings.PhysicsBakeRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("Cubism physics baking is unavailable.");
    }

    /**
     * Thread-confined read-snapshot scope closed with try-with-resources.
     *
     * <p>While open on the calling thread, repeated live-handle reads against this model reuse
     * validated collection snapshots instead of rescanning the host on every property getter.
     * Any model write invalidates cached snapshots immediately. Nested scopes stack and close
     * independently.</p>
     */
    interface ReadScope extends AutoCloseable {

        /** No-op scope returned by backends that do not cache read snapshots. */
        ReadScope NOOP = () -> {};

        @Override
        void close();
    }

    /**
     * Opens a thread-confined read-snapshot scope for synchronous multi-object reads on the
     * calling thread.
     *
     * <p>Callers that iterate live handles outside a host read epoch (such as background workers
     * or direct Swing listeners) should wrap their read pass in try-with-resources so collection
     * validation runs once per object family instead of once per property getter. Any write
     * performed while the scope is open invalidates cached snapshots immediately.</p>
     *
     * @return a closeable scope handle (never {@code null})
     */
    default ReadScope openReadScope() {
        return ReadScope.NOOP;
    }

    /** Runs one host model-instance update pass, re-evaluating the model's current state. */
    void update();
}
