package dev.turboism.sdk.cubism;

import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.Optional;

/** View of the Cubism host exposed to plugins. */
@dev.turboism.sdk.CubismEditor
public interface CubismFacade {

    /**
     * Returns the optional native Skinning service.
     *
     * @return the skinning
     */
    default dev.turboism.sdk.cubism.skinning.SkinningService skinning() {
        return dev.turboism.sdk.cubism.skinning.SkinningService.unavailable();
    }

    /**
     * Returns the cross-mesh spatial Glue skinning weight transfer, preview, and cleanup service.
     *
     * @return the skinning weight transfer service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService skinningWeightTransfer() {
        return dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.forFacade(this);
    }

    /**
     * Returns the optional native Deform Path service.
     *
     * @return the deform paths
     */
    default dev.turboism.sdk.cubism.deformpath.DeformPathService deformPaths() {
        return dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable();
    }

    /**
     * Returns the optional native deformation brush settings service covering Cubism's four native
     * deformation brush models and {@code 5.3.00+} brush shape/rotation controls.
     *
     * @return the native deform brush service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush() {
        return dev.turboism.sdk.cubism.deformbrush.DeformBrushService.unavailable();
    }

    /**
     * Returns the optional native Model Template service.
     *
     * @return the templates
     */
    default dev.turboism.sdk.cubism.template.ModelTemplateService templates() {
        return dev.turboism.sdk.cubism.template.ModelTemplateService.unavailable();
    }

    /**
     * Returns the optional native Physics Simulator service.
     *
     * @return the physics simulator
     */
    default dev.turboism.sdk.cubism.physics.PhysicsSimulatorService physicsSimulator() {
        return dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.unavailable();
    }

    /**
     * Returns the optional native Original Workflow Expression and Pose service.
     *
     * @return the expression and pose service
     */
    default dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService expressionPose() {
        return dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.unavailable();
    }

    /**
     * Returns the optional native MotionSync preset, standalone JSON I/O, and OWViewer audio
     * analysis preview service.
     *
     * @return the MotionSync service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.motionsync.MotionSyncService motionSync() {
        return dev.turboism.sdk.cubism.motionsync.MotionSyncService.unavailable();
    }

    /**
     * Returns the optional native Original Workflow HitArea inspection and authoring service.
     *
     * @return the Original Workflow HitArea service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.owhitarea.OwHitAreaService owHitAreas() {
        return dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.unavailable();
    }

    /**
     * Returns the optional native Original Workflow motion and motion-group authoring and preview
     * service.
     *
     * @return the Original Workflow motion service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.owmotion.OwMotionService owMotions() {
        return dev.turboism.sdk.cubism.owmotion.OwMotionService.unavailable();
    }

    /**
     * Returns the optional native Original Workflow UserData inspection and lifecycle service.
     *
     * @return the Original Workflow UserData service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.owuserdata.OwUserDataService owUserData() {
        return dev.turboism.sdk.cubism.owuserdata.OwUserDataService.unavailable();
    }

    /**
     * Returns the optional native Original Workflow model, part, physics, and texture settings
     * service.
     *
     * @return the Original Workflow model settings service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService owModelSettings() {
        return dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.unavailable();
    }

    /**
     * Returns the optional native {@code .cmp3} reusable model part package inspection, export,
     * and import service.
     *
     * @return the part package service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.model.PartPackageService partPackages() {
        return dev.turboism.sdk.cubism.model.PartPackageService.unavailable();
    }

    /**
     * Returns the optional native Original Workflow preview canvas control service.
     *
     * @return the Original Workflow preview service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.owpreview.OwPreviewService owPreview() {
        return dev.turboism.sdk.cubism.owpreview.OwPreviewService.unavailable();
    }

    /**
     * Returns the optional native Original Workflow project state and headless persistence service.
     *
     * @return the Original Workflow project service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.owproject.OwProjectService owProject() {
        return dev.turboism.sdk.cubism.owproject.OwProjectService.unavailable();
    }

    /**
     * Returns the optional native Original Workflow on-demand model statistics and render order
     * diagnostics service.
     *
     * @return the Original Workflow diagnostics service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService owDiagnostics() {
        return dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.unavailable();
    }

    /**
     * Returns the optional native Animator parameter bookmark read and authoring service.
     *
     * @return the Animator parameter bookmark service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService animationParameterBookmarks() {
        return dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.unavailable();
    }

    /**
     * Returns the optional native modeling-view temporary snapshot service ({@code 5.0.00+}).
     *
     * @return the modeling-view temporary snapshot service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService tempSnapshots() {
        return dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService.unavailable();
    }

    /**
     * Returns the optional native Cubism external-application WebSocket link lifecycle, session
     * telemetry, and client authorization service.
     *
     * <p>Available on Cubism Editor {@code 5.1.00} and later. On earlier hosts, returns
     * {@link dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService#unavailable()}.</p>
     *
     * @return the external-application link service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.1.00")
    default dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink() {
        return dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.unavailable();
    }

    /**
     * Returns the host runtime identity and version snapshot.
     *
     * @return the runtime
     */
    CubismRuntimeSnapshot runtime();

    /**
     * Returns the currently open project, or empty when no project is open.
     *
     * @return an optional active project
     */
    Optional<ProjectSnapshot> activeProject();

    /**
     * Returns the focused document, or empty when none is focused.
     *
     * @return an optional active document
     */
    Optional<DocumentSnapshot> activeDocument();

    /**
     * Returns active canvas overlay hints for the focused document.
     *
     * @return the active canvas hints
     */
    default java.util.List<CanvasHintSnapshot> activeCanvasHints() {
        return java.util.List.of();
    }

    /** Identifies tab commands that preserve unsaved work. */
    enum ModelTabAction {
        /** Activate option. */
        ACTIVATE,
        /** Close clean option. */
        CLOSE_CLEAN
    }

    /**
     * Requires the expected active document and a unique model tab on the editor thread.
     *
     * @param expectedId the expected ID
     * @param targetId the target ID
     * @param action the action
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean controlModelTab(String expectedId, String targetId, ModelTabAction action) {
        return false;
    }

    /**
     * Returns whether one of the Cubism process's top-level windows is the active desktop
     * window.
     *
     * <p>This is a best-effort process-level signal. It is false while no Editor window is
     * active, including when another application owns the desktop foreground. Implementations
     * that cannot observe desktop activation fail closed with {@code false}.</p>
     *
     * @return {@code true} if is editor foreground, otherwise {@code false}
     */
    default boolean isEditorForeground() {
        return false;
    }

    /**
     * Returns the current foreground state together with the active project tab.
     *
     * <p>The default is the inactive empty observation without touching the host.</p>
     *
     * @return the activity
     */
    default CubismActivitySnapshot activity() {
        return CubismActivitySnapshot.inactive(java.time.Instant.EPOCH);
    }

    /**
     * Returns the model owned by the active MODEL document only.
     *
     * <p>This is empty for animation scene, game-data, physics, and other documents, even when
     * those documents reference or preview a Live2D model.</p>
     *
     * @return an optional active model
     */
    Optional<ModelSnapshot> activeModel();

    /**
     * Returns the animation file that owns the active ANIMATION_SCENE document.
     *
     * @return an optional active animation
     */
    default Optional<AnimationSnapshot> activeAnimation() {
        return ActiveReadProjections.animationOf(activeDocument());
    }

    /**
     * Returns the active document only when it is a modeling document.
     *
     * @return an optional active model document
     */
    default Optional<DocumentSnapshot> activeModelDocument() {
        return activeDocument().filter(DocumentSnapshot::isModelDocument);
    }

    /**
     * Returns the active document only when it is an animation scene document.
     *
     * @return an optional active animation document
     */
    default Optional<DocumentSnapshot> activeAnimationDocument() {
        return activeDocument().filter(DocumentSnapshot::isAnimationDocument);
    }

    /**
     * Returns the active document only when it is a layered image/PSD document.
     *
     * @return an optional active image document
     */
    default Optional<DocumentSnapshot> activeImageDocument() {
        return ActiveReadProjections.imageDocumentOf(activeDocument());
    }

    /**
     * Returns the project entry that owns the active document.
     *
     * @return an optional active project content
     */
    default Optional<ProjectContentSnapshot> activeProjectContent() {
        return ActiveReadProjections.projectContentOf(activeProject(), activeDocument());
    }

    /**
     * Returns whether the backing snapshot source currently observes a host session — in
     * practice whether a project or document is visible to it. This is the source's
     * observability signal, not a guarantee that a physical host connection is alive.
     *
     * @return {@code true} if is host present, otherwise {@code false}
     */
    boolean isHostPresent();

    /**
     * Returns permission-checked Cubism Core metadata and MOC inspection.
     *
     * <p>The default is the {@link CoreRuntimeInfo#unavailable()} sentinel, matching
     * the facade's other optional accessors.</p>
     *
     * @return the core runtime
     */
    default CoreRuntimeInfo coreRuntime() {
        return CoreRuntimeInfo.unavailable();
    }

    /**
     * Returns the unified model object API.
     *
     * <p>The default is the {@link CubismModelAccess#unavailable()} sentinel: it keeps
     * implementations without a Runtime backend fail-closed instead of throwing from
     * the accessor itself.</p>
     *
     * @return the model
     */
    default CubismModelAccess model() {
        return CubismModelAccess.unavailable();
    }

    /**
     * Returns active-document native Undo history access when installed by Runtime.
     *
     * @return the history
     */
    @dev.turboism.sdk.CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    default CubismHistory history() {
        return CubismHistory.unavailable();
    }

    /**
     * Returns the synchronous Editor-owned authoring transaction service — the recommended entry
     * for grouped or batched writes that must share one Editor Undo unit.
     *
     * <p>Single parameter writes do not need it: {@code model().active().parameters().find(id)
     * .setValue(v)} is already validated and undoable on its own.
     *
     * <p>The default fails closed and never executes work outside a verified transaction scope.</p>
     *
     * @return synchronous authoring transaction service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default AuthoringTransactionService authoringTransactions() {
        return AuthoringTransactionService.unavailable();
    }

    /**
     * Returns the external-application editing session service.
     *
     * <p>The default fails closed: sessions opened through it admit no operations until a
     * Runtime backend with verified editor bindings is installed.</p>
     *
     * @return the editing session service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00", to = "5.3.99")
    default dev.turboism.sdk.cubism.edit.EditSessionService edit() {
        return dev.turboism.sdk.cubism.edit.EditSessionService.unavailable();
    }

    /**
     * Returns whole-object Warp Deformer mirror operations when installed by Runtime.
     *
     * <p>The default fails closed and reports every request as unavailable.</p>
     *
     * @return whole-object warp mirror service
     */
    @dev.turboism.sdk.CubismEditor({
        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02", "5.1.03",
        "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"
    })
    default dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror() {
        return dev.turboism.sdk.cubism.mirror.WarpMirrorService.unavailable();
    }

    /**
     * Returns complete texture-atlas authoring layout access when installed.
     *
     * @return the texture atlas layouts
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService textureAtlasLayouts() {
        return dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService.unavailable();
    }

    /**
     * Returns polygon-aware texture-atlas layout access when installed.
     *
     * <p>Snapshots carry item outlines from the host's model-image contour source
     * (or a flagged bounds fallback), per-item layout policies and issued
     * transforms; {@code apply} writes arbitrary-angle, scaled placements through
     * the same affine/undo boundary as the rectangle service.</p>
     *
     * @return the texture atlas polygon layouts
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService textureAtlasPolygonLayouts() {
        return dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService.unavailable();
    }

    /**
     * Returns read access to the active native texture-atlas editor session.
     *
     * @return the texture atlas editor session
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession textureAtlasEditorSession() {
        return dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession.unavailable();
    }

    /** Returns UI contribution access to the native texture-atlas editor window. */

    /**
     * Returns the registry of registered texture-atlas layout algorithms.
     *
     * @return the texture atlas algorithms
     */
    default dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms() {
        return dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry.unavailable();
    }

    /**
     * Returns headless shape copy/paste, multi-object mapped paste, and constraint paste access
     * for the active modeling document.
     *
     * @return the shape copy/paste service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste() {
        return dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.unavailable();
    }

    /**
     * Returns the 2D Rotation Deformer chain IK/FK pose solving and validation service for the
     * active modeling document.
     *
     * @return the rotation chain pose service
     */
    @dev.turboism.sdk.CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.model.RotationChainPoseService rotationChainPose() {
        return dev.turboism.sdk.cubism.model.RotationChainPoseService.unavailable();
    }

    /**
     * Returns whether a project is currently open.
     *
     * @return {@code true} if has active project, otherwise {@code false}
     */
    default boolean hasActiveProject() {
        return activeProject().isPresent();
    }

    /**
     * Returns whether a document is currently focused.
     *
     * @return {@code true} if has active document, otherwise {@code false}
     */
    default boolean hasActiveDocument() {
        return activeDocument().isPresent();
    }

    /**
     * Returns whether the active document owns a Live2D model.
     *
     * @return {@code true} if has active model, otherwise {@code false}
     */
    default boolean hasActiveModel() {
        return activeModel().isPresent();
    }

    /**
     * Returns whether the active document is an animation scene.
     *
     * @return {@code true} if has active animation, otherwise {@code false}
     */
    default boolean hasActiveAnimation() {
        return activeAnimation().isPresent();
    }

    /**
     * Returns whether the active document is a layered image/PSD document.
     *
     * @return {@code true} if has active image document, otherwise {@code false}
     */
    default boolean hasActiveImageDocument() {
        return activeImageDocument().isPresent();
    }
}
