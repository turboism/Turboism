package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleManaged;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutService;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.permissions.CubismFacadeNarrowable;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.permissions.PermissionGateNarrowable;
import dev.turboism.psd.RuntimePsdExportService;
import dev.turboism.psd.RuntimePsdReplaceService;
import dev.turboism.sdk.cubism.CubismActivitySnapshot;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The runtime's implementation of the plugin-facing Cubism facade.
 *
 * <p>Every accessor is permission-checked and scope-checked: reads require the corresponding
 * {@code turboism.cubism.*} permission of the owning plugin, and any call made after that plugin has
 * been disabled fails with {@link IllegalStateException} rather than touching the host, so a leaked
 * facade reference cannot outlive its plugin.
 *
 * <p>The snapshots handed out are immutable projections of host state taken at call time; they do not
 * track later host changes. Calls are expected to originate on the Cubism host thread. Where the host
 * offers no capability, the facade degrades to empty snapshots and no-op services instead of throwing.
 */
public final class CubismFacadeImpl implements CubismFacade, CubismFacadeNarrowable {

    private static final String SKINNING_INSPECT = "skinning.inspect";
    private static final String SKINNING_APPLY = "skinning.apply";
    private static final String TEMPLATE_LIST = "templates.list";
    private static final String TEMPLATE_CREATE = "templates.create";
    private static final String TEMPLATE_IMPORT = "templates.import";
    private static final String TEMPLATE_DELETE = "templates.delete";
    private static final String TEMPLATE_PREVIEW = "templates.preview";
    private static final String TEMPLATE_APPLY = "templates.apply";
    private static final String PHYSICS_PRESET_LIST = "physics.presets.list";
    private static final String PHYSICS_PRESET_CREATE = "physics.presets.create";
    private static final String PHYSICS_PRESET_UPDATE = "physics.presets.update";
    private static final String PHYSICS_PRESET_RENAME = "physics.presets.rename";
    private static final String PHYSICS_PRESET_DELETE = "physics.presets.delete";
    private static final String PHYSICS_PRESET_IMPORT = "physics.presets.import";
    private static final String PHYSICS_PRESET_EXPORT = "physics.presets.export";
    private static final String PHYSICS_PRESET_RESET = "physics.presets.reset";
    private static final String PHYSICS_PRESET_APPLY = "physics.presets.apply";
    private static final String PHYSICS_SIMULATE = "physics.simulate";
    private static final String PHYSICS_OUTPUT_SCALE = "physics.output-scale";
    private static final String PHYSICS_JSON_IMPORT = "physics.json.import";
    private static final String PHYSICS_JSON_EXPORT = "physics.json.export";
    private static final String PHYSICS_RESET_FPS = "physics.reset-fps";
    private static final String PHYSICS_CURSOR_READ = "physics.cursor.read";
    private static final String PHYSICS_CURSOR_WRITE = "physics.cursor.write";
    private static final String PHYSICS_RESET_PARAMETERS = "physics.parameters.reset";
    private static final String PHYSICS_CLEAN_PARAMETERS = "physics.parameters.clean";
    private static final String PHYSICS_WINDOW_STATE = "physics.window.state";
    private static final String PHYSICS_WINDOW_OPEN = "physics.window.open";
    private static final String PHYSICS_WINDOW_CLOSE = "physics.window.close";
    private static final String PHYSICS_WINDOW_CONFIGURE = "physics.window.configure";
    private static final String PHYSICS_PLAYLIST_READ = "physics.playlists.read";
    private static final String PHYSICS_PLAYLIST_WRITE = "physics.playlists.write";
    private static final String PHYSICS_RANDOM_POSE_READ = "physics.random_pose.read";
    private static final String PHYSICS_RANDOM_POSE_WRITE = "physics.random_pose.write";
    private static final String EXPRESSION_POSE_WINDOW_STATE = "expressionPose.window.state";
    private static final String EXPRESSION_POSE_WINDOW_LIFECYCLE = "expressionPose.window.lifecycle";
    private static final String EXPRESSION_POSE_PROJECT_OPEN = "expressionPose.project.open";
    private static final String EXPRESSION_POSE_PROJECT_SAVE = "expressionPose.project.save";
    private static final String EXPRESSION_POSE_LIST = "expressionPose.expressions.list";
    private static final String EXPRESSION_POSE_READ = "expressionPose.expressions.read";
    private static final String EXPRESSION_POSE_CREATE = "expressionPose.expressions.create";
    private static final String EXPRESSION_POSE_IMPORT = "expressionPose.expressions.import";
    private static final String EXPRESSION_POSE_DELETE = "expressionPose.expressions.delete";
    private static final String EXPRESSION_POSE_UPDATE = "expressionPose.expressions.update";
    private static final String EXPRESSION_POSE_SAVE = "expressionPose.expressions.save";
    private static final String EXPRESSION_POSE_POSE_READ = "expressionPose.pose.read";
    private static final String EXPRESSION_POSE_POSE_CREATE = "expressionPose.pose.create";
    private static final String EXPRESSION_POSE_POSE_IMPORT = "expressionPose.pose.import";
    private static final String EXPRESSION_POSE_POSE_DELETE = "expressionPose.pose.delete";
    private static final String EXPRESSION_POSE_POSE_UPDATE = "expressionPose.pose.update";
    private static final String EXPRESSION_POSE_POSE_SAVE = "expressionPose.pose.save";
    private static final String EXPRESSION_POSE_PREVIEW = "expressionPose.preview";
    private static final String MOTION_SYNC_PRESETS_READ = "motionSync.presets.read";
    private static final String MOTION_SYNC_PRESETS_WRITE = "motionSync.presets.write";
    private static final String MOTION_SYNC_PRESETS_EXPORT_XML = "motionSync.presets.exportXml";
    private static final String MOTION_SYNC_PRESETS_EXPORT_JSON = "motionSync.presets.exportJson";
    private static final String MOTION_SYNC_IO_EXPORT = "motionSync.io.export";
    private static final String MOTION_SYNC_IO_IMPORT = "motionSync.io.import";
    private static final String MOTION_SYNC_OW_READ = "motionSync.ow.read";
    private static final String MOTION_SYNC_OW_WRITE = "motionSync.ow.write";
    private static final String OW_HIT_AREAS_READ = "owHitAreas.read";
    private static final String OW_HIT_AREAS_WRITE = "owHitAreas.write";
    private static final String SHAPE_COPY_PASTE_READ = "shapeCopyPaste.read";
    private static final String SHAPE_COPY_PASTE_WRITE = "shapeCopyPaste.write";
    private static final String OW_MOTIONS_READ = "owMotions.read";
    private static final String OW_MOTIONS_WRITE = "owMotions.write";
    private static final String OW_USER_DATA_READ = "owUserData.read";
    private static final String OW_USER_DATA_WRITE = "owUserData.write";
    private static final String OW_MODEL_SETTINGS_READ = "owModelSettings.read";
    private static final String OW_MODEL_SETTINGS_WRITE = "owModelSettings.write";
    private static final String OW_PREVIEW_READ = "owPreview.read";
    private static final String OW_PREVIEW_WRITE = "owPreview.write";
    private static final String OW_PROJECT_READ = "owProject.read";
    private static final String OW_PROJECT_WRITE = "owProject.write";
    private static final String OW_PROJECT_SAVE_AS = "owProject.saveProjectAs";
    private static final String PART_PACKAGES_EXPORT_PARTS = "partPackages.exportParts";
    private static final String EXPORT_UNAVAILABLE_FAILURE = "UNAVAILABLE";
    private static final String EXPORT_CANCELLED_FALLBACK = "cancelled";
    private static final String OW_DIAGNOSTICS_READ = "owDiagnostics.read";
    private static final String ANIMATION_BOOKMARKS_READ = "animation.bookmarks.read";
    private static final String ANIMATION_BOOKMARKS_WRITE = "animation.bookmarks.write";

    @Override
    public dev.turboism.sdk.cubism.skinning.SkinningService skinning() {
        requireActiveScope();
        return new dev.turboism.sdk.cubism.skinning.SkinningService() {
            @Override
            public Inspection inspect() {
                requireModelRead(SKINNING_INSPECT);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.skinning.SkinningService.unavailable()
                            .inspect();
                }
                return skinningService.inspect();
            }

            @Override
            public java.util.List<String> apply(final String artMeshId, final java.util.List<String> chain) {
                requireModelRead(SKINNING_APPLY);
                requireModelWrite(SKINNING_APPLY);
                permissionGate.require(EDIT_PERMISSION, SKINNING_APPLY);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return runVetoGuardedSemantic(
                        skinningService,
                        CubismOperation.CREATE_SKINNING,
                        artMeshId,
                        () -> skinningService.apply(artMeshId, chain),
                        result -> result != null && !result.isEmpty());
            }

            @Override
            public java.util.List<String> apply(final ApplyRequest request) {
                requireModelRead(SKINNING_APPLY);
                requireModelWrite(SKINNING_APPLY);
                permissionGate.require(EDIT_PERMISSION, SKINNING_APPLY);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return runVetoGuardedSemantic(
                        skinningService,
                        CubismOperation.CREATE_SKINNING,
                        request == null ? null : request.artMeshId(),
                        () -> skinningService.apply(request),
                        result -> result != null && !result.isEmpty());
            }

            @Override
            public DeformPathSkinningResult applyFromDeformPath(final DeformPathSkinningRequest request) {
                requireModelRead(SKINNING_APPLY);
                requireModelWrite(SKINNING_APPLY);
                permissionGate.require(EDIT_PERMISSION, SKINNING_APPLY);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                return runVetoGuardedSemantic(
                        skinningService,
                        CubismOperation.CREATE_SKINNING,
                        request == null ? null : request.artMeshId(),
                        () -> skinningService.applyFromDeformPath(request),
                        result -> result != null);
            }

            @Override
            public MultiApplyResult applyMulti(final MultiApplyRequest request) {
                requireModelRead(SKINNING_APPLY);
                requireModelWrite(SKINNING_APPLY);
                permissionGate.require(EDIT_PERMISSION, SKINNING_APPLY);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(SKINNING_APPLY);
                final String subject = request != null && !request.artMeshIds().isEmpty()
                        ? request.artMeshIds().get(0)
                        : null;
                return runVetoGuardedSemantic(
                        skinningService,
                        CubismOperation.CREATE_SKINNING,
                        subject,
                        () -> skinningService.applyMulti(request),
                        result -> result != null);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.deformpath.DeformPathService deformPaths() {
        requireActiveScope();
        return new dev.turboism.sdk.cubism.deformpath.DeformPathService() {
            private static final String INSPECT_OP = "deformPaths.inspect";
            private static final String CREATE_OP = "deformPaths.create";
            private static final String UPDATE_OP = "deformPaths.updatePoints";
            private static final String REMOVE_OP = "deformPaths.remove";

            @Override
            public Inspection inspect(final java.util.Optional<String> artMeshId) {
                requireModelRead(INSPECT_OP);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable()
                            .inspect(artMeshId);
                }
                return deformPathService.inspect(artMeshId);
            }

            @Override
            public TargetInspection inspectTarget(final InspectRequest request) {
                requireModelRead(INSPECT_OP);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable()
                            .inspectTarget(request);
                }
                return deformPathService.inspectTarget(request);
            }

            @Override
            public CreatedCurve create(final CreateRequest request) {
                requireModelRead(CREATE_OP);
                requireModelWrite(CREATE_OP);
                permissionGate.require(EDIT_PERMISSION, CREATE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(CREATE_OP);
                return runVetoGuardedSemantic(
                        deformPathService,
                        CubismOperation.CREATE_DEFORM_PATH,
                        request == null ? null : request.artMeshId(),
                        () -> deformPathService.create(request),
                        result -> result != null);
            }

            @Override
            public TargetCreatedCurve createTarget(final TargetCreateRequest request) {
                requireModelRead(CREATE_OP);
                requireModelWrite(CREATE_OP);
                permissionGate.require(EDIT_PERMISSION, CREATE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(CREATE_OP);
                final String subject = request == null || request.target() == null
                        ? null
                        : request.target().id();
                return runVetoGuardedSemantic(
                        deformPathService,
                        CubismOperation.CREATE_DEFORM_PATH,
                        subject,
                        () -> deformPathService.createTarget(request),
                        result -> result != null);
            }

            @Override
            public UpdatedCurve updatePoints(final UpdatePointsRequest request) {
                requireModelRead(UPDATE_OP);
                requireModelWrite(UPDATE_OP);
                permissionGate.require(EDIT_PERMISSION, UPDATE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(UPDATE_OP);
                return runSemanticWithOutcome(
                        CubismOperation.UPDATE_DEFORM_PATH,
                        request == null ? null : request.artMeshId(),
                        () -> deformPathService.updatePoints(request),
                        result -> result != null);
            }

            @Override
            public TargetUpdatedCurve updateTargetPoints(final TargetUpdatePointsRequest request) {
                requireModelRead(UPDATE_OP);
                requireModelWrite(UPDATE_OP);
                permissionGate.require(EDIT_PERMISSION, UPDATE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(UPDATE_OP);
                final String subject = request == null || request.target() == null
                        ? null
                        : request.target().id();
                return runSemanticWithOutcome(
                        CubismOperation.UPDATE_DEFORM_PATH,
                        subject,
                        () -> deformPathService.updateTargetPoints(request),
                        result -> result != null);
            }

            @Override
            public RemoveResult remove(final String artMeshId, final java.util.Optional<String> curveId) {
                requireModelRead(REMOVE_OP);
                requireModelWrite(REMOVE_OP);
                permissionGate.require(EDIT_PERMISSION, REMOVE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(REMOVE_OP);
                return runVetoGuardedSemantic(
                        deformPathService,
                        CubismOperation.DELETE_DEFORM_PATH,
                        artMeshId,
                        () -> deformPathService.remove(artMeshId, curveId),
                        result -> result != null && (result.removedCurves() > 0 || result.extensionRemoved()));
            }

            @Override
            public TargetRemoveResult removeTarget(final Target target, final java.util.Optional<String> curveId) {
                requireModelRead(REMOVE_OP);
                requireModelWrite(REMOVE_OP);
                permissionGate.require(EDIT_PERMISSION, REMOVE_OP);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(REMOVE_OP);
                return runVetoGuardedSemantic(
                        deformPathService,
                        CubismOperation.DELETE_DEFORM_PATH,
                        target == null ? null : target.id(),
                        () -> deformPathService.removeTarget(target, curveId),
                        result -> result != null && (result.removedCurves() > 0 || result.extensionRemoved()));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.template.ModelTemplateService templates() {
        requireActiveScope();
        return new dev.turboism.sdk.cubism.template.ModelTemplateService() {
            @Override
            public TemplateCatalog list() {
                requireModelRead(TEMPLATE_LIST);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.template.ModelTemplateService.unavailable()
                            .list();
                }
                return modelTemplateService.list();
            }

            @Override
            public TemplateEntry create(final CreateRequest request) {
                requireModelRead(TEMPLATE_CREATE);
                requireModelWrite(TEMPLATE_CREATE);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_CREATE);
                return modelTemplateService.create(request);
            }

            @Override
            public TemplateEntry importTemplate(final ImportRequest request) {
                requireModelRead(TEMPLATE_IMPORT);
                requireModelWrite(TEMPLATE_IMPORT);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_IMPORT);
                return modelTemplateService.importTemplate(request);
            }

            @Override
            public boolean delete(final String templateId) {
                requireModelRead(TEMPLATE_DELETE);
                requireModelWrite(TEMPLATE_DELETE);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_DELETE);
                return modelTemplateService.delete(templateId);
            }

            @Override
            public TemplatePreview preview(final PreviewRequest request) {
                requireModelRead(TEMPLATE_PREVIEW);
                if (!source.isHostPresent()) {
                    return dev.turboism.sdk.cubism.template.ModelTemplateService.unavailable()
                            .preview(request);
                }
                return modelTemplateService.preview(request);
            }

            @Override
            public ApplyResult apply(final ApplyRequest request) {
                requireModelRead(TEMPLATE_APPLY);
                requireModelWrite(TEMPLATE_APPLY);
                if (!source.isHostPresent()) throw new UnsupportedOperationException(TEMPLATE_APPLY);
                return modelTemplateService.apply(request);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.physics.PhysicsSimulatorService physicsSimulator() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService live = editorBridgeServices.physicsSimulator();
        final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService unavailable =
                dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.unavailable();
        return new dev.turboism.sdk.cubism.physics.PhysicsSimulatorService() {
            @Override
            public PresetCatalog listPresets() {
                requireModelRead(PHYSICS_PRESET_LIST);
                if (!source.isHostPresent()) return unavailable.listPresets();
                return live.listPresets();
            }

            @Override
            public PresetEntry createPreset(final CreatePresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_CREATE);
                if (!source.isHostPresent()) return unavailable.createPreset(request);
                return runSemanticWithOutcome(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_CREATE,
                        () -> live.createPreset(request),
                        Objects::nonNull);
            }

            @Override
            public PresetEntry updatePreset(final CreatePresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_UPDATE);
                if (!source.isHostPresent()) return unavailable.updatePreset(request);
                return runSemanticWithOutcome(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_UPDATE,
                        () -> live.updatePreset(request),
                        Objects::nonNull);
            }

            @Override
            public PresetEntry renamePreset(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind,
                    final String currentName,
                    final String newName) {
                requirePhysicsWrite(PHYSICS_PRESET_RENAME);
                if (!source.isHostPresent()) return unavailable.renamePreset(kind, currentName, newName);
                return runSemanticWithOutcome(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_RENAME,
                        () -> live.renamePreset(kind, currentName, newName),
                        Objects::nonNull);
            }

            @Override
            public boolean deletePreset(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind, final String name) {
                requirePhysicsWrite(PHYSICS_PRESET_DELETE);
                if (!source.isHostPresent()) return unavailable.deletePreset(kind, name);
                return runSemanticWithOutcome(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_DELETE,
                        () -> live.deletePreset(kind, name),
                        Boolean::booleanValue);
            }

            @Override
            public PresetCatalog importPresetsXml(final byte[] xmlBytes) {
                requirePhysicsWrite(PHYSICS_PRESET_IMPORT);
                if (!source.isHostPresent()) return unavailable.importPresetsXml(xmlBytes);
                return runSemanticWithOutcome(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_IMPORT,
                        () -> live.importPresetsXml(xmlBytes),
                        Objects::nonNull);
            }

            @Override
            public byte[] exportPresetsXml() {
                requireModelRead(PHYSICS_PRESET_EXPORT);
                if (!source.isHostPresent()) return unavailable.exportPresetsXml();
                return runProgrammaticExport(
                        ExportLifecycleEvent.Kind.PHYSICS_SETTINGS,
                        null,
                        Optional.empty(),
                        PHYSICS_PRESET_EXPORT,
                        live::exportPresetsXml,
                        result -> result != null && result.length > 0);
            }

            @Override
            public PresetCatalog resetPresets(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind kind) {
                requirePhysicsWrite(PHYSICS_PRESET_RESET);
                if (!source.isHostPresent()) return unavailable.resetPresets(kind);
                return runSemanticWithOutcome(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_PRESET_RESET,
                        () -> live.resetPresets(kind),
                        Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.model.PhysicsSettings applyPreset(final ApplyPresetRequest request) {
                requirePhysicsWrite(PHYSICS_PRESET_APPLY);
                if (!source.isHostPresent()) return unavailable.applyPreset(request);
                return runVetoGuardedPhysicsSemantic(
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_PRESET_APPLY,
                        dev.turboism.sdk.cubism.model.PhysicsSettings.class,
                        () -> live.applyPreset(request),
                        Objects::nonNull);
            }

            @Override
            public SimulationResult simulate(final SimulationRequest request) {
                requirePhysicsWrite(PHYSICS_SIMULATE);
                if (!source.isHostPresent()) return unavailable.simulate(request);
                return runSemanticWithOutcome(
                        CubismOperation.EXECUTE_EDITOR_COMMAND,
                        PHYSICS_SIMULATE,
                        () -> live.simulate(request),
                        result -> result != null && result.available());
            }

            @Override
            public OutputAdjustmentResult adjustOutputScale(final OutputAdjustmentRequest request) {
                requirePhysicsWrite(PHYSICS_OUTPUT_SCALE);
                if (!source.isHostPresent()) return unavailable.adjustOutputScale(request);
                return runVetoGuardedPhysicsSemantic(
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_OUTPUT_SCALE,
                        OutputAdjustmentResult.class,
                        () -> live.adjustOutputScale(request),
                        result -> result != null && result.available());
            }

            @Override
            public PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
                requirePhysicsWrite(PHYSICS_JSON_IMPORT);
                if (!source.isHostPresent()) return unavailable.importPhysicsJson(jsonBytes);
                return runVetoGuardedPhysicsSemantic(
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_JSON_IMPORT,
                        PhysicsJsonImportResult.class,
                        () -> live.importPhysicsJson(jsonBytes),
                        result -> result != null && result.imported());
            }

            @Override
            public PhysicsJsonExportResult exportPhysicsJson(final boolean includeFps) {
                requireModelRead(PHYSICS_JSON_EXPORT);
                if (!source.isHostPresent()) return unavailable.exportPhysicsJson(includeFps);
                return runProgrammaticExport(
                        ExportLifecycleEvent.Kind.PHYSICS_SETTINGS,
                        null,
                        Optional.empty(),
                        PHYSICS_JSON_EXPORT,
                        () -> live.exportPhysicsJson(includeFps),
                        result -> result != null && result.available());
            }

            @Override
            public int resetCalculationFps() {
                requirePhysicsWrite(PHYSICS_RESET_FPS);
                if (!source.isHostPresent()) return unavailable.resetCalculationFps();
                return runVetoGuardedPhysicsSemantic(
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_RESET_FPS,
                        Integer.class,
                        live::resetCalculationFps,
                        fps -> fps != null && fps > 0);
            }

            @Override
            public List<CursorTrackingBinding> cursorTrackingSettings() {
                requireModelRead(PHYSICS_CURSOR_READ);
                if (!source.isHostPresent()) return unavailable.cursorTrackingSettings();
                return live.cursorTrackingSettings();
            }

            @Override
            public List<CursorTrackingBinding> replaceCursorTrackingSettings(
                    final List<CursorTrackingBinding> bindings) {
                requirePhysicsWrite(PHYSICS_CURSOR_WRITE);
                if (!source.isHostPresent()) return unavailable.replaceCursorTrackingSettings(bindings);
                return runSemanticWithOutcome(
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_CURSOR_WRITE,
                        () -> live.replaceCursorTrackingSettings(bindings),
                        Objects::nonNull);
            }

            @Override
            public void resetParametersToDefault() {
                requirePhysicsWrite(PHYSICS_RESET_PARAMETERS);
                if (!source.isHostPresent()) {
                    unavailable.resetParametersToDefault();
                    return;
                }
                runSemanticConfirmed(
                        CubismOperation.RESET_PARAMETER_TO_DEFAULT,
                        PHYSICS_RESET_PARAMETERS,
                        live::resetParametersToDefault);
            }

            @Override
            public int cleanInvalidParameters() {
                requirePhysicsWrite(PHYSICS_CLEAN_PARAMETERS);
                if (!source.isHostPresent()) return unavailable.cleanInvalidParameters();
                return runVetoGuardedPhysicsSemantic(
                        live,
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_CLEAN_PARAMETERS,
                        Integer.class,
                        live::cleanInvalidParameters,
                        removed -> removed != null && removed > 0);
            }

            @Override
            public SimulatorWindowState windowState() {
                requireModelRead(PHYSICS_WINDOW_STATE);
                if (!source.isHostPresent()) return unavailable.windowState();
                return live.windowState();
            }

            @Override
            public SimulatorWindowState openWindow() {
                requirePhysicsWrite(PHYSICS_WINDOW_OPEN);
                if (!source.isHostPresent()) return unavailable.openWindow();
                return runSemanticWithOutcome(
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        PHYSICS_WINDOW_OPEN,
                        live::openWindow,
                        result -> result != null && result.open());
            }

            @Override
            public boolean closeWindow() {
                requirePhysicsWrite(PHYSICS_WINDOW_CLOSE);
                if (!source.isHostPresent()) return unavailable.closeWindow();
                return runSemanticWithOutcome(
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        PHYSICS_WINDOW_CLOSE,
                        live::closeWindow,
                        Boolean::booleanValue);
            }

            @Override
            public SimulatorWindowState configureWindow(final WindowControlRequest request) {
                requirePhysicsWrite(PHYSICS_WINDOW_CONFIGURE);
                if (!source.isHostPresent()) return unavailable.configureWindow(request);
                return runSemanticWithOutcome(
                        CubismOperation.UPDATE_EDITOR_UI_STATE,
                        PHYSICS_WINDOW_CONFIGURE,
                        () -> live.configureWindow(request),
                        result -> result != null && result.available());
            }

            @Override
            public PlaylistCatalog playlists() {
                requireModelRead(PHYSICS_PLAYLIST_READ);
                if (!source.isHostPresent()) return unavailable.playlists();
                return live.playlists();
            }

            @Override
            public PlaylistCatalog managePlaylists(final PlaylistMutationRequest request) {
                requirePhysicsWrite(PHYSICS_PLAYLIST_WRITE);
                if (!source.isHostPresent()) return unavailable.managePlaylists(request);
                return runSemanticWithOutcome(
                        CubismOperation.UPDATE_SCENE_BLENDING_SETTINGS,
                        PHYSICS_PLAYLIST_WRITE,
                        () -> live.managePlaylists(request),
                        result -> result != null && result.available());
            }

            @Override
            public RandomPoseCatalog randomPoseConfig() {
                requireModelRead(PHYSICS_RANDOM_POSE_READ);
                if (!source.isHostPresent()) return unavailable.randomPoseConfig();
                return live.randomPoseConfig();
            }

            @Override
            public RandomPoseCatalog updateRandomPoseConfig(final RandomPoseUpdateRequest request) {
                requirePhysicsWrite(PHYSICS_RANDOM_POSE_WRITE);
                if (!source.isHostPresent()) return unavailable.updateRandomPoseConfig(request);
                return runSemanticWithOutcome(
                        CubismOperation.UPDATE_PHYSICS_SETTINGS,
                        PHYSICS_RANDOM_POSE_WRITE,
                        () -> live.updateRandomPoseConfig(request),
                        result -> result != null && result.available());
            }

            @Override
            public List<String> executeRandomPose(final Integer presetIndex) {
                requirePhysicsWrite(PHYSICS_RANDOM_POSE_WRITE);
                if (!source.isHostPresent()) return unavailable.executeRandomPose(presetIndex);
                return runSemanticWithOutcome(
                        CubismOperation.SET_PARAMETER_VALUE,
                        PHYSICS_RANDOM_POSE_WRITE,
                        () -> live.executeRandomPose(presetIndex),
                        result -> result != null && !result.isEmpty());
            }

            private <T> T runVetoGuardedPhysicsSemantic(
                    final dev.turboism.sdk.cubism.physics.PhysicsSimulatorService delegate,
                    final CubismOperation operation,
                    final String subjectId,
                    final Class<T> resultType,
                    final Supplier<T> invocation,
                    final Predicate<T> confirmedPredicate) {
                if (delegate
                        instanceof
                        dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsWriteCoordinator
                                .VetoGuardedPhysicsSimulator) {
                    return dev.turboism.adapter.cubism.editor.transaction.DeferredSemanticWrapper
                            .withDeferredSemanticWrapper(
                                    admitted -> runSemanticWithOutcome(
                                            operation,
                                            subjectId,
                                            () -> resultType.cast(admitted.get()),
                                            confirmedPredicate),
                                    invocation);
                }
                return runSemanticWithOutcome(operation, subjectId, invocation, confirmedPredicate);
            }

            /** Requires the model read and write grants plus the authoring permission. */
            private void requirePhysicsWrite(final String operation) {
                requireModelRead(operation);
                requireModelWrite(operation);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService expressionPose() {
        return expressionPose(editorBridgeServices.expressionPose());
    }

    dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService expressionPose(
            final dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService unavailable =
                dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.unavailable();
        return new dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService() {
            @Override
            public ViewerWindowState windowState() {
                requireModelRead(EXPRESSION_POSE_WINDOW_STATE);
                if (!source.isHostPresent()) return unavailable.windowState();
                return live.windowState();
            }

            @Override
            public ViewerWindowState openWindow() {
                requireExpressionPoseWrite(EXPRESSION_POSE_WINDOW_LIFECYCLE);
                if (!source.isHostPresent()) return unavailable.openWindow();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.OPEN_EXPRESSION_POSE_WINDOW,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        null,
                        "Open Expression/Pose Window",
                        live::openWindow);
            }

            @Override
            public ViewerWindowState closeWindow() {
                requireExpressionPoseWrite(EXPRESSION_POSE_WINDOW_LIFECYCLE);
                if (!source.isHostPresent()) return unavailable.closeWindow();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.CLOSE_EXPRESSION_POSE_WINDOW,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        null,
                        "Close Expression/Pose Window",
                        live::closeWindow);
            }

            @Override
            public ViewerWindowState openProject(final java.nio.file.Path model3JsonFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_OPEN);
                if (!source.isHostPresent()) return unavailable.openProject(model3JsonFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.OPEN_EXPRESSION_POSE_PROJECT,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        pathFileName(model3JsonFile),
                        "Open Expression/Pose Project",
                        () -> live.openProject(model3JsonFile));
            }

            @Override
            public ViewerWindowState openProject(final dev.turboism.sdk.ui.UserFileHandle model3JsonFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_OPEN);
                requireFileRead(EXPRESSION_POSE_PROJECT_OPEN);
                Objects.requireNonNull(model3JsonFile, "model3JsonFile");
                if (!source.isHostPresent()) return unavailable.openProject(model3JsonFile);
                final java.nio.file.Path resolvedSource = resolveExpressionPoseReadSource(model3JsonFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.OPEN_EXPRESSION_POSE_PROJECT,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        pathFileName(resolvedSource),
                        "Open Expression/Pose Project",
                        () -> live.openProject(resolvedSource));
            }

            @Override
            public ViewerWindowState saveProject() {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_SAVE);
                if (!source.isHostPresent()) return unavailable.saveProject();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION_POSE_PROJECT,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        null,
                        "Save Expression/Pose Project",
                        live::saveProject);
            }

            @Override
            public ViewerWindowState saveProjectAs(final java.nio.file.Path targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_SAVE);
                if (!source.isHostPresent()) return unavailable.saveProjectAs(targetFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION_POSE_PROJECT_AS,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        pathFileName(targetFile),
                        "Save Expression/Pose Project As",
                        () -> runProgrammaticExport(
                                ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                                null,
                                ExportLifecycleCoordinator.sanitizeTargetName(targetFile),
                                EXPRESSION_POSE_PROJECT_SAVE,
                                () -> live.saveProjectAs(targetFile),
                                Objects::nonNull));
            }

            @Override
            public ViewerWindowState saveProjectAs(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PROJECT_SAVE);
                requireFileWrite(EXPRESSION_POSE_PROJECT_SAVE);
                Objects.requireNonNull(targetFile, "targetFile");
                if (!source.isHostPresent()) return unavailable.saveProjectAs(targetFile);
                final java.nio.file.Path resolvedTarget = resolveExpressionPoseWriteTarget(targetFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION_POSE_PROJECT_AS,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        pathFileName(resolvedTarget),
                        "Save Expression/Pose Project As",
                        () -> runProgrammaticExport(
                                ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                                null,
                                ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                                EXPRESSION_POSE_PROJECT_SAVE,
                                () -> live.saveProjectAs(resolvedTarget),
                                Objects::nonNull));
            }

            @Override
            public ExpressionSnapshot createExpression(final String expressionName, final String fileName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_CREATE);
                if (!source.isHostPresent()) return unavailable.createExpression(expressionName, fileName);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.CREATE_EXPRESSION,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        expressionName,
                        "Create Expression",
                        () -> live.createExpression(expressionName, fileName));
            }

            @Override
            public ExpressionSnapshot importExpression(
                    final String expressionName, final java.nio.file.Path sourceFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_IMPORT);
                if (!source.isHostPresent()) return unavailable.importExpression(expressionName, sourceFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_EXPRESSION,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        expressionName,
                        "Import Expression",
                        () -> live.importExpression(expressionName, sourceFile));
            }

            @Override
            public ExpressionSnapshot importExpression(
                    final String expressionName, final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_IMPORT);
                requireFileRead(EXPRESSION_POSE_IMPORT);
                Objects.requireNonNull(expressionName, "expressionName");
                if (expressionName.isBlank()) {
                    throw new IllegalArgumentException("expressionName must not be blank.");
                }
                Objects.requireNonNull(sourceFile, "sourceFile");
                if (!source.isHostPresent()) return unavailable.importExpression(expressionName, sourceFile);
                final java.nio.file.Path resolvedSource = resolveExpressionPoseReadSource(sourceFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_EXPRESSION,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        expressionName,
                        "Import Expression",
                        () -> live.importExpression(expressionName, resolvedSource));
            }

            @Override
            public ViewerWindowState deleteExpression(final String expressionName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_DELETE);
                if (!source.isHostPresent()) return unavailable.deleteExpression(expressionName);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.DELETE_EXPRESSION,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        expressionName,
                        "Delete Expression",
                        () -> live.deleteExpression(expressionName));
            }

            @Override
            public PoseSnapshot createPose(final String fileName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_CREATE);
                if (!source.isHostPresent()) return unavailable.createPose(fileName);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.CREATE_POSE,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        fileName,
                        "Create Pose",
                        () -> live.createPose(fileName));
            }

            @Override
            public PoseSnapshot importPose(final java.nio.file.Path sourceFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_IMPORT);
                if (!source.isHostPresent()) return unavailable.importPose(sourceFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_POSE,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        pathFileName(sourceFile),
                        "Import Pose",
                        () -> live.importPose(sourceFile));
            }

            @Override
            public PoseSnapshot importPose(final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_IMPORT);
                requireFileRead(EXPRESSION_POSE_POSE_IMPORT);
                Objects.requireNonNull(sourceFile, "sourceFile");
                if (!source.isHostPresent()) return unavailable.importPose(sourceFile);
                final java.nio.file.Path resolvedSource = resolveExpressionPoseReadSource(sourceFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_POSE,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        pathFileName(resolvedSource),
                        "Import Pose",
                        () -> live.importPose(resolvedSource));
            }

            @Override
            public ViewerWindowState deletePose() {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_DELETE);
                if (!source.isHostPresent()) return unavailable.deletePose();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.DELETE_POSE,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        null,
                        "Delete Pose",
                        live::deletePose);
            }

            @Override
            public List<ExpressionSnapshot> listExpressions() {
                requireModelRead(EXPRESSION_POSE_LIST);
                if (!source.isHostPresent()) return unavailable.listExpressions();
                return live.listExpressions();
            }

            @Override
            public ExpressionSnapshot expression(final String expressionName) {
                requireModelRead(EXPRESSION_POSE_READ);
                if (!source.isHostPresent()) return unavailable.expression(expressionName);
                return live.expression(expressionName);
            }

            @Override
            public ExpressionSnapshot updateExpression(final ExpressionUpdateRequest request) {
                requireExpressionPoseWrite(EXPRESSION_POSE_UPDATE);
                if (!source.isHostPresent()) return unavailable.updateExpression(request);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.UPDATE_EXPRESSION,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        null,
                        "Update Expression",
                        () -> live.updateExpression(request));
            }

            @Override
            public ExpressionSnapshot saveExpression(final String expressionName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_SAVE);
                if (!source.isHostPresent()) return unavailable.saveExpression(expressionName);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        expressionName,
                        "Save Expression",
                        () -> live.saveExpression(expressionName));
            }

            @Override
            public ExpressionSnapshot saveExpressionTo(
                    final String expressionName, final java.nio.file.Path targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_SAVE);
                if (!source.isHostPresent()) return unavailable.saveExpressionTo(expressionName, targetFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION_TO,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        expressionName,
                        "Save Expression To",
                        () -> runProgrammaticExport(
                                ExportLifecycleEvent.Kind.EXPRESSION,
                                null,
                                ExportLifecycleCoordinator.sanitizeTargetName(targetFile),
                                EXPRESSION_POSE_SAVE,
                                () -> live.saveExpressionTo(expressionName, targetFile),
                                Objects::nonNull));
            }

            @Override
            public ExpressionSnapshot saveExpressionTo(
                    final String expressionName, final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_SAVE);
                requireFileWrite(EXPRESSION_POSE_SAVE);
                Objects.requireNonNull(expressionName, "expressionName");
                if (expressionName.isBlank()) {
                    throw new IllegalArgumentException("expressionName must not be blank.");
                }
                Objects.requireNonNull(targetFile, "targetFile");
                if (!source.isHostPresent()) return unavailable.saveExpressionTo(expressionName, targetFile);
                final java.nio.file.Path resolvedTarget = resolveExpressionPoseWriteTarget(targetFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_EXPRESSION_TO,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        expressionName,
                        "Save Expression To",
                        () -> runProgrammaticExport(
                                ExportLifecycleEvent.Kind.EXPRESSION,
                                null,
                                ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                                EXPRESSION_POSE_SAVE,
                                () -> live.saveExpressionTo(expressionName, resolvedTarget),
                                Objects::nonNull));
            }

            @Override
            public PoseSnapshot pose() {
                requireModelRead(EXPRESSION_POSE_POSE_READ);
                if (!source.isHostPresent()) return unavailable.pose();
                return live.pose();
            }

            @Override
            public PoseSnapshot updatePose(final PoseUpdateRequest request) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_UPDATE);
                if (!source.isHostPresent()) return unavailable.updatePose(request);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.UPDATE_POSE,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        null,
                        "Update Pose",
                        () -> live.updatePose(request));
            }

            @Override
            public PoseSnapshot savePose() {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_SAVE);
                if (!source.isHostPresent()) return unavailable.savePose();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_POSE,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        null,
                        "Save Pose",
                        live::savePose);
            }

            @Override
            public PoseSnapshot savePoseTo(final java.nio.file.Path targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_SAVE);
                if (!source.isHostPresent()) return unavailable.savePoseTo(targetFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_POSE_TO,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        pathFileName(targetFile),
                        "Save Pose To",
                        () -> runProgrammaticExport(
                                ExportLifecycleEvent.Kind.POSE,
                                null,
                                ExportLifecycleCoordinator.sanitizeTargetName(targetFile),
                                EXPRESSION_POSE_POSE_SAVE,
                                () -> live.savePoseTo(targetFile),
                                result -> result != null && result.available()));
            }

            @Override
            public PoseSnapshot savePoseTo(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                requireExpressionPoseWrite(EXPRESSION_POSE_POSE_SAVE);
                requireFileWrite(EXPRESSION_POSE_POSE_SAVE);
                Objects.requireNonNull(targetFile, "targetFile");
                if (!source.isHostPresent()) return unavailable.savePoseTo(targetFile);
                final java.nio.file.Path resolvedTarget = resolveExpressionPoseWriteTarget(targetFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_POSE_TO,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        pathFileName(resolvedTarget),
                        "Save Pose To",
                        () -> runProgrammaticExport(
                                ExportLifecycleEvent.Kind.POSE,
                                null,
                                ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                                EXPRESSION_POSE_POSE_SAVE,
                                () -> live.savePoseTo(resolvedTarget),
                                result -> result != null && result.available()));
            }

            @Override
            public ViewerWindowState previewExpression(final String expressionName) {
                requireExpressionPoseWrite(EXPRESSION_POSE_PREVIEW);
                if (!source.isHostPresent()) return unavailable.previewExpression(expressionName);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.PREVIEW_EXPRESSION,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        expressionName,
                        "Preview Expression",
                        () -> live.previewExpression(expressionName));
            }

            @Override
            public ViewerWindowState syncPosePreview() {
                requireExpressionPoseWrite(EXPRESSION_POSE_PREVIEW);
                if (!source.isHostPresent()) return unavailable.syncPosePreview();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SYNC_POSE_PREVIEW,
                        CubismOperation.MANAGE_OW_EXPRESSION_POSE,
                        null,
                        "Sync Pose Preview",
                        live::syncPosePreview);
            }

            private void requireExpressionPoseWrite(final String operation) {
                requireModelRead(operation);
                requireModelWrite(operation);
            }

            private java.nio.file.Path resolveExpressionPoseReadSource(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                        pluginId(), () -> EditorTrackAssetGrantBridge.resolveReadFile(sourceFile));
                if (resolved == null) {
                    throw new IllegalArgumentException(
                            "Source file grant is invalid, revoked, wrong mode, or not a readable file.");
                }
                return resolved;
            }

            private java.nio.file.Path resolveExpressionPoseWriteTarget(
                    final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                        pluginId(), () -> EditorTrackAssetGrantBridge.resolveWriteFile(targetFile));
                if (resolved == null) {
                    throw new IllegalArgumentException(
                            "Target file grant is invalid, revoked, wrong mode, or not a writable target path.");
                }
                return resolved;
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.motionsync.MotionSyncService motionSync() {
        return motionSync(editorBridgeServices.motionSync(() -> model().active()));
    }

    dev.turboism.sdk.cubism.motionsync.MotionSyncService motionSync(
            final dev.turboism.sdk.cubism.motionsync.MotionSyncService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.motionsync.MotionSyncService unavailable =
                dev.turboism.sdk.cubism.motionsync.MotionSyncService.unavailable();
        return new dev.turboism.sdk.cubism.motionsync.MotionSyncService() {
            @Override
            public PresetCatalog listPresets() {
                requireModelRead(MOTION_SYNC_PRESETS_READ);
                if (!source.isHostPresent()) return unavailable.listPresets();
                return live.listPresets();
            }

            @Override
            public Optional<PresetEntry> preset(final String idOrName) {
                requireModelRead(MOTION_SYNC_PRESETS_READ);
                if (!source.isHostPresent()) return unavailable.preset(idOrName);
                return live.preset(idOrName);
            }

            @Override
            public PresetEntry createPreset(final CreatePresetRequest request) {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!source.isHostPresent()) return unavailable.createPreset(request);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.CREATE_MOTION_SYNC_PRESET,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        null,
                        "Create MotionSync Preset",
                        () -> live.createPreset(request));
            }

            @Override
            public PresetEntry renamePreset(final String presetId, final String newName) {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!source.isHostPresent()) return unavailable.renamePreset(presetId, newName);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.RENAME_MOTION_SYNC_PRESET,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        presetId,
                        "Rename MotionSync Preset",
                        () -> live.renamePreset(presetId, newName));
            }

            @Override
            public DeletePresetsResult deletePresets(final List<String> presetIds) {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!source.isHostPresent()) return unavailable.deletePresets(presetIds);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.DELETE_MOTION_SYNC_PRESETS,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        null,
                        "Delete MotionSync Presets",
                        () -> live.deletePresets(presetIds));
            }

            @Override
            public byte[] exportPresetsXml() {
                requireModelRead(MOTION_SYNC_PRESETS_READ);
                if (!source.isHostPresent()) return unavailable.exportPresetsXml();
                return runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        Optional.empty(),
                        MOTION_SYNC_PRESETS_EXPORT_XML,
                        live::exportPresetsXml,
                        result -> result != null && result.length > 0);
            }

            @Override
            public MotionSyncJsonExportResult exportPresetsJson(
                    final List<dev.turboism.sdk.cubism.model.MotionSyncSettings.Setting> settings) {
                requireModelRead(MOTION_SYNC_PRESETS_READ);
                if (!source.isHostPresent()) return unavailable.exportPresetsJson(settings);
                return runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        Optional.empty(),
                        MOTION_SYNC_PRESETS_EXPORT_JSON,
                        () -> live.exportPresetsJson(settings),
                        result -> result != null && result.available());
            }

            @Override
            public void savePresets() {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!source.isHostPresent()) {
                    unavailable.savePresets();
                    return;
                }
                runOwWriteVoid(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_MOTION_SYNC_PRESETS,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        null,
                        "Save MotionSync Presets",
                        live::savePresets);
            }

            @Override
            public PresetCatalog resetPresets() {
                requireMotionSyncWrite(MOTION_SYNC_PRESETS_WRITE);
                if (!source.isHostPresent()) return unavailable.resetPresets();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.RESET_MOTION_SYNC_PRESETS,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        null,
                        "Reset MotionSync Presets",
                        live::resetPresets);
            }

            @Override
            public MotionSyncJsonExportResult exportMotionSyncJson() {
                requireModelRead(MOTION_SYNC_IO_EXPORT);
                if (!source.isHostPresent()) return unavailable.exportMotionSyncJson();
                return runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        Optional.empty(),
                        MOTION_SYNC_IO_EXPORT,
                        live::exportMotionSyncJson,
                        result -> result != null && result.available());
            }

            @Override
            public MotionSyncJsonExportResult exportMotionSyncJson(final java.nio.file.Path outputPath) {
                requireModelRead(MOTION_SYNC_IO_EXPORT);
                if (!source.isHostPresent()) return unavailable.exportMotionSyncJson(outputPath);
                return runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(outputPath),
                        MOTION_SYNC_IO_EXPORT,
                        () -> live.exportMotionSyncJson(outputPath),
                        result -> result != null && result.available());
            }

            @Override
            public MotionSyncJsonExportResult exportMotionSyncJson(
                    final dev.turboism.sdk.ui.UserFileHandle outputFile) {
                requireModelRead(MOTION_SYNC_IO_EXPORT);
                requireFileWrite(MOTION_SYNC_IO_EXPORT);
                Objects.requireNonNull(outputFile, "outputFile");
                if (!source.isHostPresent()) return unavailable.exportMotionSyncJson(outputFile);
                final java.nio.file.Path resolvedTarget = resolveMotionSyncWriteTarget(outputFile);
                return runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MOTION_SYNC_SETTINGS,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                        MOTION_SYNC_IO_EXPORT,
                        () -> live.exportMotionSyncJson(resolvedTarget),
                        result -> result != null && result.available());
            }

            @Override
            public MotionSyncJsonImportResult importMotionSyncJson(final byte[] jsonBytes) {
                requireMotionSyncWrite(MOTION_SYNC_IO_IMPORT);
                if (!source.isHostPresent()) return unavailable.importMotionSyncJson(jsonBytes);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_MOTION_SYNC_JSON,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        null,
                        "Import MotionSync JSON",
                        () -> live.importMotionSyncJson(jsonBytes));
            }

            @Override
            public MotionSyncJsonImportResult importMotionSyncJson(final java.nio.file.Path inputPath) {
                requireMotionSyncWrite(MOTION_SYNC_IO_IMPORT);
                if (!source.isHostPresent()) return unavailable.importMotionSyncJson(inputPath);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_MOTION_SYNC_JSON,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        pathFileName(inputPath),
                        "Import MotionSync JSON",
                        () -> live.importMotionSyncJson(inputPath));
            }

            @Override
            public MotionSyncJsonImportResult importMotionSyncJson(final dev.turboism.sdk.ui.UserFileHandle inputFile) {
                requireMotionSyncWrite(MOTION_SYNC_IO_IMPORT);
                requireFileRead(MOTION_SYNC_IO_IMPORT);
                Objects.requireNonNull(inputFile, "inputFile");
                if (!source.isHostPresent()) return unavailable.importMotionSyncJson(inputFile);
                final java.nio.file.Path resolvedSource = resolveMotionSyncReadSource(inputFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_MOTION_SYNC_JSON,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        pathFileName(resolvedSource),
                        "Import MotionSync JSON",
                        () -> live.importMotionSyncJson(resolvedSource));
            }

            @Override
            public OwAudioPreviewState owAudioState() {
                requireModelRead(MOTION_SYNC_OW_READ);
                if (!source.isHostPresent()) return unavailable.owAudioState();
                return live.owAudioState();
            }

            @Override
            public OwAudioPreviewState loadOwAudio(final java.nio.file.Path audioFile) {
                requireMotionSyncWrite(MOTION_SYNC_OW_WRITE);
                if (!source.isHostPresent()) return unavailable.loadOwAudio(audioFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.LOAD_OW_AUDIO,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        pathFileName(audioFile),
                        "Load OW Audio",
                        () -> live.loadOwAudio(audioFile));
            }

            @Override
            public OwAudioPreviewState loadOwAudio(final dev.turboism.sdk.ui.UserFileHandle audioFile) {
                requireMotionSyncWrite(MOTION_SYNC_OW_WRITE);
                requireFileRead(MOTION_SYNC_OW_WRITE);
                Objects.requireNonNull(audioFile, "audioFile");
                if (!source.isHostPresent()) return unavailable.loadOwAudio(audioFile);
                final java.nio.file.Path resolvedAudio = resolveMotionSyncReadSource(audioFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.LOAD_OW_AUDIO,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        pathFileName(resolvedAudio),
                        "Load OW Audio",
                        () -> live.loadOwAudio(resolvedAudio));
            }

            @Override
            public OwAudioPreviewState controlOwAudio(final OwAudioControlRequest request) {
                requireMotionSyncWrite(MOTION_SYNC_OW_WRITE);
                if (!source.isHostPresent()) return unavailable.controlOwAudio(request);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.CONTROL_OW_AUDIO,
                        CubismOperation.MANAGE_MOTION_SYNC_PRESETS,
                        null,
                        "Control OW Audio",
                        () -> live.controlOwAudio(request));
            }

            @Override
            public Optional<OwAnalyzedResult> owAnalyzedResult() {
                requireModelRead(MOTION_SYNC_OW_READ);
                if (!source.isHostPresent()) return unavailable.owAnalyzedResult();
                return live.owAnalyzedResult();
            }

            private void requireMotionSyncWrite(final String operation) {
                requireModelRead(operation);
                requireModelWrite(operation);
            }

            private java.nio.file.Path resolveMotionSyncWriteTarget(
                    final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                        pluginId(), () -> EditorTrackAssetGrantBridge.resolveWriteFile(targetFile));
                if (resolved == null) {
                    throw new IllegalArgumentException(
                            "Target file grant is invalid, revoked, wrong mode, or not a writable target path.");
                }
                return resolved;
            }

            private java.nio.file.Path resolveMotionSyncReadSource(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                        pluginId(), () -> EditorTrackAssetGrantBridge.resolveReadFile(sourceFile));
                if (resolved == null) {
                    throw new IllegalArgumentException(
                            "Source file grant is invalid, revoked, wrong mode, or not a readable file.");
                }
                return resolved;
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.owhitarea.OwHitAreaService owHitAreas() {
        return owHitAreas(editorBridgeServices.owHitAreas());
    }

    dev.turboism.sdk.cubism.owhitarea.OwHitAreaService owHitAreas(
            final dev.turboism.sdk.cubism.owhitarea.OwHitAreaService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owhitarea.OwHitAreaService unavailable =
                dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.unavailable();
        return new dev.turboism.sdk.cubism.owhitarea.OwHitAreaService() {
            @Override
            public List<HitAreaSnapshot> listHitAreas() {
                requireModelRead(OW_HIT_AREAS_READ);
                if (!source.isHostPresent()) return unavailable.listHitAreas();
                return live.listHitAreas();
            }

            @Override
            public HitAreaSnapshot hitArea(final String idOrName) {
                requireModelRead(OW_HIT_AREAS_READ);
                if (!source.isHostPresent()) return unavailable.hitArea(idOrName);
                return live.hitArea(idOrName);
            }

            @Override
            public List<String> listAvailableDrawables() {
                requireModelRead(OW_HIT_AREAS_READ);
                if (!source.isHostPresent()) return unavailable.listAvailableDrawables();
                return live.listAvailableDrawables();
            }

            @Override
            public HitAreaSnapshot createHitArea(final String drawableId, final String name) {
                requireOwWrite(OW_HIT_AREAS_WRITE);
                if (!source.isHostPresent()) return unavailable.createHitArea(drawableId, name);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.CREATE_OW_HIT_AREA,
                        CubismOperation.MANAGE_OW_HIT_AREAS,
                        name != null && !name.isBlank() ? name : drawableId,
                        "Create OW Hit Area",
                        () -> live.createHitArea(drawableId, name));
            }

            @Override
            public HitAreaSnapshot renameHitArea(final String idOrName, final String newName) {
                requireOwWrite(OW_HIT_AREAS_WRITE);
                if (!source.isHostPresent()) return unavailable.renameHitArea(idOrName, newName);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.RENAME_OW_HIT_AREA,
                        CubismOperation.MANAGE_OW_HIT_AREAS,
                        idOrName,
                        "Rename OW Hit Area",
                        () -> live.renameHitArea(idOrName, newName));
            }

            @Override
            public HitAreaSnapshot bindHitAreaDrawable(final String idOrName, final String newDrawableId) {
                requireOwWrite(OW_HIT_AREAS_WRITE);
                if (!source.isHostPresent()) return unavailable.bindHitAreaDrawable(idOrName, newDrawableId);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.BIND_OW_HIT_AREA_DRAWABLE,
                        CubismOperation.MANAGE_OW_HIT_AREAS,
                        idOrName,
                        "Bind OW Hit Area Drawable",
                        () -> live.bindHitAreaDrawable(idOrName, newDrawableId));
            }

            @Override
            public List<HitAreaSnapshot> deleteHitArea(final String idOrName) {
                requireOwWrite(OW_HIT_AREAS_WRITE);
                if (!source.isHostPresent()) return unavailable.deleteHitArea(idOrName);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.DELETE_OW_HIT_AREA,
                        CubismOperation.MANAGE_OW_HIT_AREAS,
                        idOrName,
                        "Delete OW Hit Area",
                        () -> live.deleteHitArea(idOrName));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste() {
        return shapeCopyPaste(shapeCopyPaste);
    }

    dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste(
            final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService unavailable =
                dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.unavailable();
        return new dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService() {
            @Override
            public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
                requireModelRead(SHAPE_COPY_PASTE_READ);
                if (!source.isHostPresent()) return unavailable.copyShapes(objectIds);
                return live.copyShapes(objectIds);
            }

            @Override
            public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
                requireModelWrite(SHAPE_COPY_PASTE_WRITE);
                if (!source.isHostPresent()) return unavailable.blendPaste(request);
                final String subject =
                        request != null && !request.targetObjectIds().isEmpty()
                                ? request.targetObjectIds().get(0)
                                : null;
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.BLEND_PASTE_SHAPE,
                        subject,
                        () -> live.blendPaste(request),
                        result -> result != null && result.status() == Status.EXECUTED);
            }

            @Override
            public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
                requireModelWrite(SHAPE_COPY_PASTE_WRITE);
                if (!source.isHostPresent()) return unavailable.mappedPaste(request);
                final String subject = request != null && !request.mappings().isEmpty()
                        ? request.mappings().get(0).targetObjectId()
                        : null;
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.MAPPED_PASTE_SHAPE,
                        subject,
                        () -> live.mappedPaste(request),
                        result -> result != null && result.status() == Status.EXECUTED);
            }

            @Override
            public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
                requireModelWrite(SHAPE_COPY_PASTE_WRITE);
                if (!source.isHostPresent()) return unavailable.constraintPaste(request);
                final String subject = request == null ? null : request.sourceObjectId();
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.CONSTRAINT_PASTE_SHAPE,
                        subject,
                        () -> live.constraintPaste(request),
                        result -> result != null && result.status() == Status.EXECUTED);
            }

            @Override
            public PasteBlendSettingsSnapshot pasteBlendSettings() {
                requireModelRead(SHAPE_COPY_PASTE_READ);
                if (!source.isHostPresent()) return unavailable.pasteBlendSettings();
                return live.pasteBlendSettings();
            }

            @Override
            public PasteBlendSettingsSnapshot updatePasteBlendSettings(
                    final boolean overwriteKeyform, final float blendWeight) {
                requireModelWrite(SHAPE_COPY_PASTE_WRITE);
                if (!source.isHostPresent()) {
                    return unavailable.updatePasteBlendSettings(overwriteKeyform, blendWeight);
                }
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.UPDATE_SHAPE_PASTE_BLEND_SETTINGS,
                        null,
                        () -> live.updatePasteBlendSettings(overwriteKeyform, blendWeight),
                        result -> result != null);
            }

            @Override
            public boolean releaseSession(final String sessionId) {
                requireModelRead(SHAPE_COPY_PASTE_READ);
                if (!source.isHostPresent()) return unavailable.releaseSession(sessionId);
                return live.releaseSession(sessionId);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.owmotion.OwMotionService owMotions() {
        return owMotions(editorBridgeServices.owMotions());
    }

    dev.turboism.sdk.cubism.owmotion.OwMotionService owMotions(
            final dev.turboism.sdk.cubism.owmotion.OwMotionService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owmotion.OwMotionService unavailable =
                dev.turboism.sdk.cubism.owmotion.OwMotionService.unavailable();
        return new dev.turboism.sdk.cubism.owmotion.OwMotionService() {
            @Override
            public List<MotionGroupSnapshot> listGroups() {
                requireModelRead(OW_MOTIONS_READ);
                if (!source.isHostPresent()) return unavailable.listGroups();
                return live.listGroups();
            }

            @Override
            public List<MotionSnapshot> listMotions() {
                requireModelRead(OW_MOTIONS_READ);
                if (!source.isHostPresent()) return unavailable.listMotions();
                return live.listMotions();
            }

            @Override
            public List<MotionSnapshot> listMotions(final String groupName) {
                requireModelRead(OW_MOTIONS_READ);
                if (!source.isHostPresent()) return unavailable.listMotions(groupName);
                return live.listMotions(groupName);
            }

            @Override
            public MotionSnapshot motion(final String motionId) {
                requireModelRead(OW_MOTIONS_READ);
                if (!source.isHostPresent()) return unavailable.motion(motionId);
                return live.motion(motionId);
            }

            @Override
            public MotionSnapshot importMotion(final String groupName, final java.nio.file.Path sourceFile) {
                requireOwWrite(OW_MOTIONS_WRITE);
                if (!source.isHostPresent()) return unavailable.importMotion(groupName, sourceFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_OW_MOTION,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        groupName,
                        "Import OW Motion",
                        () -> live.importMotion(groupName, sourceFile));
            }

            @Override
            public MotionSnapshot importMotion(
                    final String groupName, final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                requireOwWrite(OW_MOTIONS_WRITE);
                requireFileRead(OW_MOTIONS_WRITE);
                Objects.requireNonNull(sourceFile, "sourceFile");
                if (!source.isHostPresent()) return unavailable.importMotion(groupName, sourceFile);
                final java.nio.file.Path resolved = resolveOwReadSource(sourceFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_OW_MOTION,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        groupName,
                        "Import OW Motion",
                        () -> live.importMotion(groupName, resolved));
            }

            @Override
            public MotionSnapshot assignGroup(final String motionId, final String targetGroupName) {
                requireOwWrite(OW_MOTIONS_WRITE);
                if (!source.isHostPresent()) return unavailable.assignGroup(motionId, targetGroupName);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.ASSIGN_OW_MOTION_GROUP,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Assign OW Motion Group",
                        () -> live.assignGroup(motionId, targetGroupName));
            }

            @Override
            public MotionSnapshot updateMotionSettings(final MotionSettingsUpdateRequest request) {
                requireOwWrite(OW_MOTIONS_WRITE);
                if (!source.isHostPresent()) return unavailable.updateMotionSettings(request);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.UPDATE_OW_MOTION_SETTINGS,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        null,
                        "Update OW Motion Settings",
                        () -> live.updateMotionSettings(request));
            }

            @Override
            public MotionSnapshot bindAudio(final String motionId, final java.nio.file.Path audioFile) {
                requireOwWrite(OW_MOTIONS_WRITE);
                if (!source.isHostPresent()) return unavailable.bindAudio(motionId, audioFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.BIND_OW_MOTION_AUDIO,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Bind OW Motion Audio",
                        () -> live.bindAudio(motionId, audioFile));
            }

            @Override
            public MotionSnapshot bindAudio(final String motionId, final dev.turboism.sdk.ui.UserFileHandle audioFile) {
                requireOwWrite(OW_MOTIONS_WRITE);
                requireFileRead(OW_MOTIONS_WRITE);
                Objects.requireNonNull(audioFile, "audioFile");
                if (!source.isHostPresent()) return unavailable.bindAudio(motionId, audioFile);
                final java.nio.file.Path resolved = resolveOwReadSource(audioFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.BIND_OW_MOTION_AUDIO,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Bind OW Motion Audio",
                        () -> live.bindAudio(motionId, resolved));
            }

            @Override
            public MotionSnapshot clearAudio(final String motionId) {
                requireOwWrite(OW_MOTIONS_WRITE);
                if (!source.isHostPresent()) return unavailable.clearAudio(motionId);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.CLEAR_OW_MOTION_AUDIO,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Clear OW Motion Audio",
                        () -> live.clearAudio(motionId));
            }

            @Override
            public List<MotionSnapshot> deleteMotion(final String motionId) {
                requireOwWrite(OW_MOTIONS_WRITE);
                if (!source.isHostPresent()) return unavailable.deleteMotion(motionId);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.DELETE_OW_MOTION,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Delete OW Motion",
                        () -> live.deleteMotion(motionId));
            }

            @Override
            public MotionPreviewState previewPlay(final String motionId) {
                requireOwWrite(OW_MOTIONS_WRITE);
                if (!source.isHostPresent()) return unavailable.previewPlay(motionId);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.PLAY_OW_MOTION_PREVIEW,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Play OW Motion Preview",
                        () -> live.previewPlay(motionId));
            }

            @Override
            public MotionPreviewState previewStop() {
                requireOwWrite(OW_MOTIONS_WRITE);
                if (!source.isHostPresent()) return unavailable.previewStop();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.STOP_OW_MOTION_PREVIEW,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        null,
                        "Stop OW Motion Preview",
                        live::previewStop);
            }

            @Override
            public List<MotionEventSnapshot> listEvents(final String motionId) {
                requireModelRead(OW_MOTIONS_READ);
                if (!source.isHostPresent()) return unavailable.listEvents(motionId);
                return live.listEvents(motionId);
            }

            @Override
            public List<EventMessageSnapshot> recentEventMessages() {
                requireModelRead(OW_MOTIONS_READ);
                if (!source.isHostPresent()) return unavailable.recentEventMessages();
                return live.recentEventMessages();
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.owuserdata.OwUserDataService owUserData() {
        return owUserData(editorBridgeServices.owUserData());
    }

    dev.turboism.sdk.cubism.owuserdata.OwUserDataService owUserData(
            final dev.turboism.sdk.cubism.owuserdata.OwUserDataService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owuserdata.OwUserDataService unavailable =
                dev.turboism.sdk.cubism.owuserdata.OwUserDataService.unavailable();
        return new dev.turboism.sdk.cubism.owuserdata.OwUserDataService() {
            @Override
            public UserDataSnapshot listUserData() {
                requireModelRead(OW_USER_DATA_READ);
                if (!source.isHostPresent()) return unavailable.listUserData();
                return live.listUserData();
            }

            @Override
            public UserDataSnapshot importUserData(final java.nio.file.Path sourceFile) {
                requireOwWrite(OW_USER_DATA_WRITE);
                if (!source.isHostPresent()) return unavailable.importUserData(sourceFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_OW_USER_DATA,
                        CubismOperation.MANAGE_OW_USER_DATA,
                        pathFileName(sourceFile),
                        "Import OW User Data",
                        () -> live.importUserData(sourceFile));
            }

            @Override
            public UserDataSnapshot importUserData(final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                requireOwWrite(OW_USER_DATA_WRITE);
                requireFileRead(OW_USER_DATA_WRITE);
                Objects.requireNonNull(sourceFile, "sourceFile");
                if (!source.isHostPresent()) return unavailable.importUserData(sourceFile);
                final java.nio.file.Path resolved = resolveOwReadSource(sourceFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.IMPORT_OW_USER_DATA,
                        CubismOperation.MANAGE_OW_USER_DATA,
                        pathFileName(resolved),
                        "Import OW User Data",
                        () -> live.importUserData(resolved));
            }

            @Override
            public UserDataSnapshot unloadUserData() {
                requireOwWrite(OW_USER_DATA_WRITE);
                if (!source.isHostPresent()) return unavailable.unloadUserData();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.UNLOAD_OW_USER_DATA,
                        CubismOperation.MANAGE_OW_USER_DATA,
                        null,
                        "Unload OW User Data",
                        live::unloadUserData);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService owModelSettings() {
        return owModelSettings(editorBridgeServices.owModelSettings());
    }

    @Override
    public dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService animationParameterBookmarks() {
        return animationParameterBookmarks(editorBridgeServices.animationParameterBookmarks());
    }

    dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService animationParameterBookmarks(
            final dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService unavailable =
                dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.unavailable();
        return new dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService() {
            @Override
            public ParameterBookmarkSceneSnapshot scene() {
                requireModelRead(ANIMATION_BOOKMARKS_READ);
                if (!source.isHostPresent()) return unavailable.scene();
                return live.scene();
            }

            @Override
            public ParameterBookmarkSceneSnapshot scene(final String sceneName) {
                requireModelRead(ANIMATION_BOOKMARKS_READ);
                if (!source.isHostPresent()) return unavailable.scene(sceneName);
                return live.scene(sceneName);
            }

            @Override
            public java.util.List<ParameterBookmarkSceneSnapshot> scenes() {
                requireModelRead(ANIMATION_BOOKMARKS_READ);
                if (!source.isHostPresent()) return unavailable.scenes();
                return live.scenes();
            }

            @Override
            public ParameterBookmarkSnapshot createLabel(final ParameterBookmarkCreateRequest request) {
                requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                Objects.requireNonNull(request, "request");
                if (!source.isHostPresent()) return unavailable.createLabel(request);
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK,
                        request.trackGuid(),
                        () -> live.createLabel(request),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot renameLabel(
                    final String sceneName, final String trackGuid, final int labelIndex, final String title) {
                requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!source.isHostPresent()) return unavailable.renameLabel(sceneName, trackGuid, labelIndex, title);
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK,
                        trackGuid,
                        () -> live.renameLabel(sceneName, trackGuid, labelIndex, title),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelParameters(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final java.util.List<dev.turboism.sdk.cubism.id.ParameterId> paramIds) {
                requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!source.isHostPresent())
                    return unavailable.updateLabelParameters(sceneName, trackGuid, labelIndex, paramIds);
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS,
                        trackGuid,
                        () -> live.updateLabelParameters(sceneName, trackGuid, labelIndex, paramIds),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelPosition(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final ParameterBookmarkPosition position) {
                requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!source.isHostPresent())
                    return unavailable.updateLabelPosition(sceneName, trackGuid, labelIndex, position);
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION,
                        trackGuid,
                        () -> live.updateLabelPosition(sceneName, trackGuid, labelIndex, position),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot deleteLabel(
                    final String sceneName, final String trackGuid, final int labelIndex) {
                requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!source.isHostPresent()) return unavailable.deleteLabel(sceneName, trackGuid, labelIndex);
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK,
                        trackGuid,
                        () -> live.deleteLabel(sceneName, trackGuid, labelIndex),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveLabel(
                    final String sceneName, final String trackGuid, final int fromIndex, final int toIndex) {
                requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!source.isHostPresent()) return unavailable.moveLabel(sceneName, trackGuid, fromIndex, toIndex);
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK,
                        trackGuid,
                        () -> live.moveLabel(sceneName, trackGuid, fromIndex, toIndex),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveCarrierTrack(
                    final String sceneName, final String trackGuid, final int toIndex) {
                requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!source.isHostPresent()) return unavailable.moveCarrierTrack(sceneName, trackGuid, toIndex);
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK,
                        trackGuid,
                        () -> live.moveCarrierTrack(sceneName, trackGuid, toIndex),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkCopyResult copyLabels(final ParameterBookmarkCopyRequest request) {
                requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                Objects.requireNonNull(request, "request");
                if (!source.isHostPresent()) return unavailable.copyLabels(request);
                return runVetoGuardedSemantic(
                        live,
                        CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                        request.sourceTrackGuid(),
                        () -> live.copyLabels(request),
                        result -> result != null && result.copiedCount() > 0);
            }
        };
    }

    dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService owModelSettings(
            final dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService unavailable =
                dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.unavailable();
        return new dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService() {
            @Override
            public ModelSettingsCapabilities capabilities() {
                requireModelRead(OW_MODEL_SETTINGS_READ);
                if (!source.isHostPresent()) return unavailable.capabilities();
                return live.capabilities();
            }

            @Override
            public PhysicsSettingsSnapshot readPhysics() {
                requireModelRead(OW_MODEL_SETTINGS_READ);
                if (!source.isHostPresent()) return unavailable.readPhysics();
                return live.readPhysics();
            }

            @Override
            public PhysicsApplyResult applyPhysicsToModel(final float deltaTimeSeconds) {
                requireOwWrite(OW_MODEL_SETTINGS_WRITE);
                if (!source.isHostPresent()) return unavailable.applyPhysicsToModel(deltaTimeSeconds);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.APPLY_OW_PHYSICS_TO_MODEL,
                        CubismOperation.UPDATE_OW_MODEL_SETTINGS,
                        "dt:" + deltaTimeSeconds,
                        "Apply OW Physics To Model",
                        () -> live.applyPhysicsToModel(deltaTimeSeconds));
            }

            @Override
            public ModelSettingsSnapshot readModelSettings() {
                requireModelRead(OW_MODEL_SETTINGS_READ);
                if (!source.isHostPresent()) return unavailable.readModelSettings();
                return live.readModelSettings();
            }

            @Override
            public ModelSettingsSnapshot updateModelSettings(final ModelSettingsUpdateRequest request) {
                requireOwWrite(OW_MODEL_SETTINGS_WRITE);
                if (!source.isHostPresent()) return unavailable.updateModelSettings(request);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.UPDATE_OW_MODEL_SETTINGS,
                        CubismOperation.UPDATE_OW_MODEL_SETTINGS,
                        null,
                        "Update OW Model Settings",
                        () -> live.updateModelSettings(request));
            }

            @Override
            public TextureSettingsSnapshot readTextureSettings() {
                requireModelRead(OW_MODEL_SETTINGS_READ);
                if (!source.isHostPresent()) return unavailable.readTextureSettings();
                return live.readTextureSettings();
            }

            @Override
            public TextureSettingsSnapshot updateTextureSettings(final TextureSettingsUpdateRequest request) {
                requireOwWrite(OW_MODEL_SETTINGS_WRITE);
                Objects.requireNonNull(request, "request");
                if (request.replacementTexture() != null) {
                    requireFileRead(OW_MODEL_SETTINGS_WRITE);
                }
                if (!source.isHostPresent()) return unavailable.updateTextureSettings(request);
                final String subjectId = request.textureIndex() == null ? null : "texture:" + request.textureIndex();
                if (request.replacementTexture() != null) {
                    final java.nio.file.Path resolved = resolveOwReadSource(request.replacementTexture());
                    return runOwWrite(
                            dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.UPDATE_OW_TEXTURE_SETTINGS,
                            CubismOperation.UPDATE_OW_MODEL_SETTINGS,
                            subjectId,
                            "Update OW Texture Settings",
                            () -> editorBridgeServices.updateTextureSettingsResolved(
                                    live, request.mipmapEnabled(), request.textureIndex(), resolved));
                }
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.UPDATE_OW_TEXTURE_SETTINGS,
                        CubismOperation.UPDATE_OW_MODEL_SETTINGS,
                        subjectId,
                        "Update OW Texture Settings",
                        () -> live.updateTextureSettings(request));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.owpreview.OwPreviewService owPreview() {
        return owPreview(editorBridgeServices.owPreview());
    }

    dev.turboism.sdk.cubism.owpreview.OwPreviewService owPreview(
            final dev.turboism.sdk.cubism.owpreview.OwPreviewService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owpreview.OwPreviewService unavailable =
                dev.turboism.sdk.cubism.owpreview.OwPreviewService.unavailable();
        return new dev.turboism.sdk.cubism.owpreview.OwPreviewService() {
            @Override
            public PreviewCapabilities capabilities() {
                requireModelRead(OW_PREVIEW_READ);
                if (!source.isHostPresent()) return unavailable.capabilities();
                return live.capabilities();
            }

            @Override
            public PreviewStateSnapshot readState() {
                requireModelRead(OW_PREVIEW_READ);
                if (!source.isHostPresent()) return unavailable.readState();
                return live.readState();
            }

            @Override
            public CameraScaleReadResult getCameraScale() {
                requireModelRead(OW_PREVIEW_READ);
                if (!source.isHostPresent()) return unavailable.getCameraScale();
                return live.getCameraScale();
            }

            @Override
            public PreviewActionResult setCameraScale(final float scale) {
                requireOwWrite(OW_PREVIEW_WRITE);
                if (!source.isHostPresent()) return unavailable.setCameraScale(scale);
                return live.setCameraScale(scale);
            }

            @Override
            public PreviewActionResult showFullModel() {
                requireOwWrite(OW_PREVIEW_WRITE);
                if (!source.isHostPresent()) return unavailable.showFullModel();
                return live.showFullModel();
            }

            @Override
            public PreviewActionResult centerCamera() {
                requireOwWrite(OW_PREVIEW_WRITE);
                if (!source.isHostPresent()) return unavailable.centerCamera();
                return live.centerCamera();
            }

            @Override
            public PreviewActionResult clearMouseMotion() {
                requireOwWrite(OW_PREVIEW_WRITE);
                if (!source.isHostPresent()) return unavailable.clearMouseMotion();
                return live.clearMouseMotion();
            }

            @Override
            public BackgroundColorSnapshot readBackgroundColor() {
                requireModelRead(OW_PREVIEW_READ);
                if (!source.isHostPresent()) return unavailable.readBackgroundColor();
                return live.readBackgroundColor();
            }

            @Override
            public BackgroundColorSnapshot setBackgroundColor(final ColorRgba color) {
                requireOwWrite(OW_PREVIEW_WRITE);
                if (!source.isHostPresent()) return unavailable.setBackgroundColor(color);
                return live.setBackgroundColor(color);
            }

            @Override
            public BackgroundColorSnapshot setTranslucentBackgroundColor(final ColorRgba color) {
                requireOwWrite(OW_PREVIEW_WRITE);
                if (!source.isHostPresent()) return unavailable.setTranslucentBackgroundColor(color);
                return live.setTranslucentBackgroundColor(color);
            }

            @Override
            public PreviewActionResult setTranslucent(final boolean translucent) {
                requireOwWrite(OW_PREVIEW_WRITE);
                if (!source.isHostPresent()) return unavailable.setTranslucent(translucent);
                return live.setTranslucent(translucent);
            }

            @Override
            public PreviewActionResult setFps(final int fps) {
                requireOwWrite(OW_PREVIEW_WRITE);
                if (!source.isHostPresent()) return unavailable.setFps(fps);
                return live.setFps(fps);
            }

            @Override
            public CameraScaleSubscription onCameraScaleChanged(final CameraScaleListener listener) {
                requireModelRead(OW_PREVIEW_READ);
                if (!source.isHostPresent()) return unavailable.onCameraScaleChanged(listener);
                final CameraScaleSubscription subscription = live.onCameraScaleChanged(listener);
                final dev.turboism.sdk.plugin.DisposableScope scope = pluginScope;
                if (scope == null || subscription == null) {
                    return subscription;
                }
                final dev.turboism.sdk.plugin.Registration scopeRegistration;
                try {
                    scopeRegistration = scope.register(subscription);
                } catch (IllegalStateException scopeClosed) {
                    subscription.close();
                    throw scopeClosed;
                }
                return new CameraScaleSubscription() {
                    @Override
                    public boolean active() {
                        return subscription.active();
                    }

                    @Override
                    public String unavailableReason() {
                        return subscription.unavailableReason();
                    }

                    @Override
                    public void close() {
                        scopeRegistration.close();
                    }
                };
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.owproject.OwProjectService owProject() {
        return owProject(editorBridgeServices.owProject());
    }

    dev.turboism.sdk.cubism.owproject.OwProjectService owProject(
            final dev.turboism.sdk.cubism.owproject.OwProjectService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owproject.OwProjectService unavailable =
                dev.turboism.sdk.cubism.owproject.OwProjectService.unavailable();
        return new dev.turboism.sdk.cubism.owproject.OwProjectService() {
            @Override
            public ProjectCapabilities capabilities() {
                requireModelRead(OW_PROJECT_READ);
                if (!source.isHostPresent()) return unavailable.capabilities();
                return live.capabilities();
            }

            @Override
            public ProjectStateSnapshot readState() {
                requireModelRead(OW_PROJECT_READ);
                if (!source.isHostPresent()) return unavailable.readState();
                return live.readState();
            }

            @Override
            public ProjectStateSnapshot saveProject() {
                requireOwWrite(OW_PROJECT_WRITE);
                if (!source.isHostPresent()) return unavailable.saveProject();
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT,
                        CubismOperation.UPDATE_OW_PROJECT,
                        null,
                        "Save OW Project",
                        live::saveProject);
            }

            @Override
            public ProjectStateSnapshot saveProjectAs(final java.nio.file.Path targetFile) {
                requireOwWrite(OW_PROJECT_WRITE);
                if (!source.isHostPresent()) return unavailable.saveProjectAs(targetFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT_AS,
                        CubismOperation.UPDATE_OW_PROJECT,
                        pathFileName(targetFile),
                        "Save OW Project As",
                        () -> runProgrammaticExport(
                                ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                                null,
                                ExportLifecycleCoordinator.sanitizeTargetName(targetFile),
                                OW_PROJECT_SAVE_AS,
                                () -> live.saveProjectAs(targetFile),
                                result -> result != null && result.projectLoaded()));
            }

            @Override
            public ProjectStateSnapshot saveProjectAs(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                requireOwWrite(OW_PROJECT_WRITE);
                requireFileWrite(OW_PROJECT_WRITE);
                Objects.requireNonNull(targetFile, "targetFile");
                if (!source.isHostPresent()) return unavailable.saveProjectAs(targetFile);
                final java.nio.file.Path resolvedTarget = resolveOwWriteTarget(targetFile);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT_AS,
                        CubismOperation.UPDATE_OW_PROJECT,
                        pathFileName(resolvedTarget),
                        "Save OW Project As",
                        () -> runProgrammaticExport(
                                ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                                null,
                                ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                                OW_PROJECT_SAVE_AS,
                                () -> live.saveProjectAs(resolvedTarget),
                                result -> result != null && result.projectLoaded()));
            }

            @Override
            public ProjectStateSnapshot setDirty(final boolean dirty) {
                requireOwWrite(OW_PROJECT_WRITE);
                if (!source.isHostPresent()) return unavailable.setDirty(dirty);
                return runOwWrite(
                        dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation.SET_OW_PROJECT_DIRTY,
                        CubismOperation.UPDATE_OW_PROJECT,
                        "dirty:" + dirty,
                        "Set OW Project Dirty",
                        () -> live.setDirty(dirty));
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService owDiagnostics() {
        return owDiagnostics(editorBridgeServices.owDiagnostics());
    }

    dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService owDiagnostics(
            final dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService live) {
        requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService unavailable =
                dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.unavailable();
        return new dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService() {
            @Override
            public DiagnosticsCapabilities capabilities() {
                requireModelRead(OW_DIAGNOSTICS_READ);
                if (!source.isHostPresent()) return unavailable.capabilities();
                return live.capabilities();
            }

            @Override
            public ModelStatisticsSnapshot readStatistics() {
                requireModelRead(OW_DIAGNOSTICS_READ);
                if (!source.isHostPresent()) return unavailable.readStatistics();
                return live.readStatistics();
            }

            @Override
            public RenderOrderSnapshot readRenderOrder() {
                requireModelRead(OW_DIAGNOSTICS_READ);
                if (!source.isHostPresent()) return unavailable.readRenderOrder();
                return live.readRenderOrder();
            }
        };
    }

    private void requireOwWrite(final String operation) {
        requireModelRead(operation);
        requireModelWrite(operation);
    }

    private java.nio.file.Path resolveOwReadSource(final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
        final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                pluginId(), () -> EditorTrackAssetGrantBridge.resolveReadFile(sourceFile));
        if (resolved == null) {
            throw new IllegalArgumentException(
                    "Source file grant is invalid, revoked, wrong mode, or not a readable file.");
        }
        return resolved;
    }

    private java.nio.file.Path resolveOwWriteTarget(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
        final java.nio.file.Path resolved = EditorTrackAssetGrantBridge.withCallerPlugin(
                pluginId(), () -> EditorTrackAssetGrantBridge.resolveWriteFile(targetFile));
        if (resolved == null) {
            throw new IllegalArgumentException(
                    "Target file grant is invalid, revoked, wrong mode, or not a writable target path.");
        }
        return resolved;
    }

    public static final String PROJECT_READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_PROJECT_READ;
    public static final String MODEL_READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_READ;
    public static final String MODEL_WRITE_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_WRITE;
    public static final String MESH_READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_MESH_READ;
    public static final String EDIT_PERMISSION = PermissionIds.TURBOISM_CUBISM_EDIT;

    private static final HostSnapshotSource.HostSelection EMPTY_SELECTION =
            new HostSnapshotSource.HostSelection(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    private final HostSnapshotSource source;
    final CubismPermissionGate permissionGate;
    private final ImmutableSnapshotFactory snapshotFactory;
    private final CubismModelAccess rawModelAccess;
    private final CubismModelAccess modelAccess;
    private final CubismHistory history;
    private final AuthoringTransactionService authoringTransactions;
    private final dev.turboism.sdk.cubism.edit.EditSessionService editSessions;
    private final dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror;
    private final dev.turboism.sdk.cubism.skinning.SkinningService skinningService;
    private final dev.turboism.sdk.cubism.template.ModelTemplateService modelTemplateService;
    private final dev.turboism.sdk.cubism.deformpath.DeformPathService deformPathService;
    private final dev.turboism.sdk.cubism.model.PartPackageService partPackageService;
    private final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink;
    private final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste;
    private final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime;
    final ParameterLifecycleCoordinator parameterLifecycle;
    final PartLifecycleCoordinator partLifecycle;
    private final TextureAtlasLayoutService textureAtlasLayouts;
    final EditorObjectLifecycleCoordinator editorObjectLifecycle;
    private final BooleanSupplier activeScope;
    private final RuntimeTextureAtlasEditorUi textureAtlasEditorUi;
    private final RuntimeTextureAtlasEditorSession textureAtlasEditorSession;
    private final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms;
    private final RuntimePsdExportService psdExportService;
    private final RuntimePsdReplaceService psdReplaceService;
    /** Plugin scope auto-tied to atlas registrations; null outside the production composition. */
    private final dev.turboism.sdk.plugin.DisposableScope pluginScope;

    private final BooleanSupplier pluginSealed;
    private final CubismEditorBridgePort editorBridgeServices;

    private static final SelectionSnapshot EMPTY_RUNTIME_SELECTION =
            new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    final Object animationGraphOwner = new Object();

    private CubismFacadeImpl(final Builder builder) {
        this.source = builder.source;
        this.permissionGate = builder.permissionGate;
        this.snapshotFactory = builder.snapshotFactory;
        this.parameterLifecycle = builder.parameterLifecycle;
        this.partLifecycle = builder.partLifecycle;
        this.textureAtlasLayouts = builder.resolveTextureAtlasLayouts();
        this.editorObjectLifecycle = builder.editorObjectLifecycle;
        this.activeScope = builder.activeScope;
        this.coreRuntime = builder.coreRuntime;
        this.textureAtlasEditorUi = builder.textureAtlasEditorUi;
        this.textureAtlasEditorSession = builder.textureAtlasEditorSession;
        this.textureAtlasAlgorithms = builder.textureAtlasAlgorithms;
        this.history = builder.history;
        this.authoringTransactions = builder.authoringTransactions;
        this.editSessions = builder.editSessions;
        this.warpMirror = builder.warpMirror;
        this.skinningService = builder.skinningService;
        this.modelTemplateService = builder.modelTemplateService;
        this.deformPathService = builder.deformPathService;
        this.partPackageService = builder.partPackageService;
        this.externalAppLink = builder.externalAppLink;
        this.shapeCopyPaste = builder.shapeCopyPaste;
        this.psdExportService = builder.psdExportService;
        this.psdReplaceService = builder.psdReplaceService;
        this.pluginScope = builder.pluginScope;
        this.pluginSealed = builder.pluginSealed;
        this.editorBridgeServices = builder.editorBridgeServices;
        this.rawModelAccess = builder.modelAccess;
        this.modelAccess = CubismFacadeAdapters.permissionCheckedModelAccess(this, builder.modelAccess);
    }

    private CubismFacadeImpl(final CubismFacadeImpl parent, final CubismPermissionGate narrowedGate) {
        this.source = parent.source;
        this.permissionGate = Objects.requireNonNull(narrowedGate, "narrowedGate");
        this.snapshotFactory = parent.snapshotFactory;
        this.parameterLifecycle = parent.parameterLifecycle;
        this.partLifecycle = parent.partLifecycle;
        this.textureAtlasLayouts = parent.textureAtlasLayouts instanceof RuntimeTextureAtlasLayoutService runtimeLayouts
                ? runtimeLayouts.withPermissionGate(this.permissionGate)
                : parent.textureAtlasLayouts;
        this.editorObjectLifecycle = parent.editorObjectLifecycle;
        this.activeScope = parent.activeScope;
        this.coreRuntime = parent.coreRuntime;
        this.textureAtlasEditorUi = parent.textureAtlasEditorUi;
        this.textureAtlasEditorSession = parent.textureAtlasEditorSession;
        this.textureAtlasAlgorithms = parent.textureAtlasAlgorithms;
        this.history = parent.history;
        this.authoringTransactions = parent.authoringTransactions;
        this.editSessions = parent.editSessions;
        this.warpMirror = parent.warpMirror;
        this.skinningService = parent.skinningService;
        this.modelTemplateService = parent.modelTemplateService;
        this.deformPathService = parent.deformPathService;
        this.partPackageService = parent.partPackageService instanceof PermissionGateNarrowable<?> narrowable
                        && narrowable.withPermissionGate(this.permissionGate)
                                instanceof dev.turboism.sdk.cubism.model.PartPackageService narrowedPartPackages
                ? narrowedPartPackages
                : parent.partPackageService;
        this.externalAppLink = parent.externalAppLink;
        this.shapeCopyPaste = parent.shapeCopyPaste;
        this.psdExportService = parent.psdExportService;
        this.psdReplaceService = parent.psdReplaceService;
        this.pluginScope = parent.pluginScope;
        this.pluginSealed = parent.pluginSealed;
        this.editorBridgeServices = parent.editorBridgeServices;
        this.rawModelAccess = parent.rawModelAccess;
        this.modelAccess = CubismFacadeAdapters.permissionCheckedModelAccess(this, parent.rawModelAccess);
    }

    /**
     * Derives a lightweight facade view sharing this facade's host snapshot source, lifecycle scope,
     * and audit channel while enforcing permissions narrowed to {@code allowedPermissions}.
     *
     * <p>The parent facade and its {@link CubismPermissionGate} remain unmodified. Every sub-service
     * method on the derived view evaluates against the narrowed permission gate and records denials
     * to the parent plugin's audit sink.</p>
     *
     * @param allowedPermissions narrowed permission grants for the derived view; must not be null
     * @return a new facade view bound to the narrowed permission gate
     */
    @Override
    public CubismFacadeImpl narrowPermissions(final List<PluginPermission> allowedPermissions) {
        return new CubismFacadeImpl(this, permissionGate.narrow(allowedPermissions));
    }

    /**
     * Creates a fluent builder for {@link CubismFacadeImpl}.
     *
     * @param source host snapshot source
     * @param permissionGate Cubism permission gate
     * @return a new facade builder
     */
    public static Builder builder(final HostSnapshotSource source, final CubismPermissionGate permissionGate) {
        return new Builder(source, permissionGate);
    }

    /**
     * Fluent builder for {@link CubismFacadeImpl}.
     */
    public static final class Builder {

        private final HostSnapshotSource source;
        private final CubismPermissionGate permissionGate;
        private ImmutableSnapshotFactory snapshotFactory = new ImmutableSnapshotFactory();
        private CubismModelAccess modelAccess = CubismFacadeAdapters.unavailableModelAccess();
        private dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime =
                CubismFacadeAdapters.unavailableCoreRuntime();
        private ParameterLifecycleCoordinator parameterLifecycle = new ParameterLifecycleCoordinator();
        private PartLifecycleCoordinator partLifecycle = new PartLifecycleCoordinator();
        private TextureAtlasLayoutCoordinator textureAtlasLayoutCoordinator;
        private dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator nativeInvocations;
        private TextureAtlasLayoutService textureAtlasLayoutService;
        private EditorObjectLifecycleCoordinator editorObjectLifecycle = new EditorObjectLifecycleCoordinator();
        private BooleanSupplier activeScope = () -> true;
        private RuntimeTextureAtlasEditorUi textureAtlasEditorUi = new RuntimeTextureAtlasEditorUi();
        private RuntimeTextureAtlasEditorSession textureAtlasEditorSession =
                RuntimeTextureAtlasEditorSession.unavailable();
        private RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms =
                new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        private CubismHistory history = CubismHistory.unavailable();
        private AuthoringTransactionService authoringTransactions = AuthoringTransactionService.unavailable();
        private dev.turboism.sdk.cubism.edit.EditSessionService editSessions =
                dev.turboism.sdk.cubism.edit.EditSessionService.unavailable();
        private dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror =
                dev.turboism.sdk.cubism.mirror.WarpMirrorService.unavailable();
        private dev.turboism.sdk.cubism.skinning.SkinningService skinningService =
                dev.turboism.sdk.cubism.skinning.SkinningService.unavailable();
        private dev.turboism.sdk.cubism.template.ModelTemplateService modelTemplateService =
                dev.turboism.sdk.cubism.template.ModelTemplateService.unavailable();
        private dev.turboism.sdk.cubism.deformpath.DeformPathService deformPathService =
                dev.turboism.sdk.cubism.deformpath.DeformPathService.unavailable();
        private dev.turboism.sdk.cubism.model.PartPackageService partPackageService =
                dev.turboism.sdk.cubism.model.PartPackageService.unavailable();
        private dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink =
                dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.unavailable();
        private dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste =
                dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.unavailable();
        private RuntimePsdExportService psdExportService;
        private RuntimePsdReplaceService psdReplaceService;
        private dev.turboism.sdk.plugin.DisposableScope pluginScope;
        private BooleanSupplier pluginSealed = () -> false;
        private CubismEditorBridgePort editorBridgeServices = CubismEditorBridgePort.unavailable();

        private Builder(final HostSnapshotSource source, final CubismPermissionGate permissionGate) {
            this.source = Objects.requireNonNull(source, "source");
            this.permissionGate = Objects.requireNonNull(permissionGate, "permissionGate");
        }

        Builder snapshotFactory(final ImmutableSnapshotFactory snapshotFactory) {
            this.snapshotFactory = Objects.requireNonNull(snapshotFactory, "snapshotFactory");
            return this;
        }

        /**
         * Sets the Cubism model access implementation.
         *
         * @param modelAccess Cubism model access
         * @return this builder
         */
        public Builder modelAccess(final CubismModelAccess modelAccess) {
            this.modelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
            return this;
        }

        /**
         * Sets the Cubism Core runtime info.
         *
         * @param coreRuntime Cubism Core runtime info
         * @return this builder
         */
        public Builder coreRuntime(final dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime) {
            this.coreRuntime = Objects.requireNonNull(coreRuntime, "coreRuntime");
            return this;
        }

        /**
         * Configures both model access and Core runtime info from a Core model backend.
         *
         * @param coreBackend runtime Core model backend
         * @return this builder
         */
        public Builder coreBackend(final dev.turboism.adapter.cubism.core.RuntimeCoreModelBackend coreBackend) {
            final dev.turboism.adapter.cubism.core.RuntimeCoreModelBackend checked =
                    Objects.requireNonNull(coreBackend, "coreBackend");
            this.modelAccess = Objects.requireNonNull(checked.modelAccess(), "modelAccess");
            this.coreRuntime = Objects.requireNonNull(checked.coreRuntimeInfo(), "coreRuntime");
            return this;
        }

        /**
         * Sets the parameter lifecycle coordinator.
         *
         * @param parameterLifecycle parameter lifecycle coordinator
         * @return this builder
         */
        public Builder parameterLifecycle(final ParameterLifecycleCoordinator parameterLifecycle) {
            this.parameterLifecycle = Objects.requireNonNull(parameterLifecycle, "parameterLifecycle");
            return this;
        }

        /**
         * Sets the part lifecycle coordinator.
         *
         * @param partLifecycle part lifecycle coordinator
         * @return this builder
         */
        public Builder partLifecycle(final PartLifecycleCoordinator partLifecycle) {
            this.partLifecycle = Objects.requireNonNull(partLifecycle, "partLifecycle");
            return this;
        }

        /**
         * Sets the texture atlas layout coordinator.
         *
         * @param textureAtlasLayouts texture atlas layout coordinator
         * @return this builder
         */
        public Builder textureAtlasLayouts(final TextureAtlasLayoutCoordinator textureAtlasLayouts) {
            this.textureAtlasLayoutCoordinator = Objects.requireNonNull(textureAtlasLayouts, "textureAtlasLayouts");
            this.textureAtlasLayoutService = null;
            return this;
        }

        /**
         * Sets the texture atlas native invocation coordinator.
         *
         * @param nativeInvocations texture atlas native invocation coordinator
         * @return this builder
         */
        public Builder nativeInvocations(
                final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator
                        nativeInvocations) {
            this.nativeInvocations = Objects.requireNonNull(nativeInvocations, "nativeInvocations");
            return this;
        }

        Builder textureAtlasLayoutService(final TextureAtlasLayoutService textureAtlasLayoutService) {
            this.textureAtlasLayoutService = Objects.requireNonNull(textureAtlasLayoutService, "textureAtlasLayouts");
            return this;
        }

        /**
         * Sets the editor object lifecycle coordinator.
         *
         * @param editorObjectLifecycle editor object lifecycle coordinator
         * @return this builder
         */
        public Builder editorObjectLifecycle(final EditorObjectLifecycleCoordinator editorObjectLifecycle) {
            this.editorObjectLifecycle = Objects.requireNonNull(editorObjectLifecycle, "editorObjectLifecycle");
            return this;
        }

        /**
         * Sets the active plugin scope supplier.
         *
         * @param activeScope active scope supplier
         * @return this builder
         */
        public Builder activeScope(final BooleanSupplier activeScope) {
            this.activeScope = Objects.requireNonNull(activeScope, "activeScope");
            return this;
        }

        /**
         * Sets the texture atlas editor UI service.
         *
         * @param textureAtlasEditorUi texture atlas editor UI service
         * @return this builder
         */
        public Builder textureAtlasEditorUi(final RuntimeTextureAtlasEditorUi textureAtlasEditorUi) {
            this.textureAtlasEditorUi = Objects.requireNonNull(textureAtlasEditorUi, "textureAtlasEditorUi");
            return this;
        }

        /**
         * Sets the texture atlas editor session.
         *
         * @param textureAtlasEditorSession texture atlas editor session
         * @return this builder
         */
        public Builder textureAtlasEditorSession(final RuntimeTextureAtlasEditorSession textureAtlasEditorSession) {
            this.textureAtlasEditorSession =
                    Objects.requireNonNull(textureAtlasEditorSession, "textureAtlasEditorSession");
            return this;
        }

        /**
         * Sets the texture atlas layout algorithm registry.
         *
         * @param textureAtlasAlgorithms texture atlas layout algorithm registry
         * @return this builder
         */
        public Builder textureAtlasAlgorithms(final RuntimeTextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms) {
            this.textureAtlasAlgorithms = Objects.requireNonNull(textureAtlasAlgorithms, "textureAtlasAlgorithms");
            return this;
        }

        /**
         * Sets the Cubism history service.
         *
         * @param history Cubism history service
         * @return this builder
         */
        public Builder history(final CubismHistory history) {
            this.history = Objects.requireNonNull(history, "history");
            return this;
        }

        /**
         * Sets the authoring transaction service.
         *
         * @param authoringTransactions authoring transaction service
         * @return this builder
         */
        public Builder authoringTransactions(final AuthoringTransactionService authoringTransactions) {
            this.authoringTransactions = Objects.requireNonNull(authoringTransactions, "authoringTransactions");
            return this;
        }

        /**
         * Sets the optional runtime PSD export service.
         *
         * @param psdExportService PSD export service, or {@code null}
         * @return this builder
         */
        public Builder psdExportService(final RuntimePsdExportService psdExportService) {
            this.psdExportService = psdExportService;
            return this;
        }

        /**
         * Sets the optional runtime PSD replace service.
         *
         * @param psdReplaceService PSD replace service, or {@code null}
         * @return this builder
         */
        public Builder psdReplaceService(final RuntimePsdReplaceService psdReplaceService) {
            this.psdReplaceService = psdReplaceService;
            return this;
        }

        /**
         * Sets the plugin disposable scope bound to texture atlas registrations.
         *
         * @param pluginScope plugin disposable scope, or {@code null}
         * @return this builder
         */
        public Builder pluginScope(final dev.turboism.sdk.plugin.DisposableScope pluginScope) {
            this.pluginScope = pluginScope;
            return this;
        }

        /**
         * Sets the plugin sealed state supplier.
         *
         * @param pluginSealed plugin sealed supplier
         * @return this builder
         */
        public Builder pluginSealed(final BooleanSupplier pluginSealed) {
            this.pluginSealed = Objects.requireNonNull(pluginSealed, "pluginSealed");
            return this;
        }

        /**
         * Sets the external-application editing session service.
         *
         * @param editSessions edit session service
         * @return this builder
         */
        public Builder editSessions(final dev.turboism.sdk.cubism.edit.EditSessionService editSessions) {
            this.editSessions = Objects.requireNonNull(editSessions, "editSessions");
            return this;
        }

        /**
         * Sets the warp mirror service.
         *
         * @param warpMirror warp mirror service
         * @return this builder
         */
        public Builder warpMirror(final dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror) {
            this.warpMirror = Objects.requireNonNull(warpMirror, "warpMirror");
            return this;
        }

        /**
         * Sets the Glue Skinning service.
         *
         * @param skinningService Glue Skinning service
         * @return this builder
         */
        public Builder skinningService(final dev.turboism.sdk.cubism.skinning.SkinningService skinningService) {
            this.skinningService = Objects.requireNonNull(skinningService, "skinningService");
            return this;
        }

        /**
         * Sets the Model Template service.
         *
         * @param modelTemplateService Model Template service
         * @return this builder
         */
        public Builder modelTemplateService(
                final dev.turboism.sdk.cubism.template.ModelTemplateService modelTemplateService) {
            this.modelTemplateService = Objects.requireNonNull(modelTemplateService, "modelTemplateService");
            return this;
        }

        /**
         * Sets the Deform Path service.
         *
         * @param deformPathService Deform Path service
         * @return this builder
         */
        public Builder deformPathService(final dev.turboism.sdk.cubism.deformpath.DeformPathService deformPathService) {
            this.deformPathService = Objects.requireNonNull(deformPathService, "deformPathService");
            return this;
        }

        /**
         * Sets the Cubism {@code .cmp3} part package service.
         *
         * @param partPackageService part package service
         * @return this builder
         */
        public Builder partPackageService(final dev.turboism.sdk.cubism.model.PartPackageService partPackageService) {
            this.partPackageService = Objects.requireNonNull(partPackageService, "partPackageService");
            return this;
        }

        /**
         * Sets the External-Application WebSocket link service.
         *
         * @param externalAppLink external-app link service
         * @return this builder
         */
        public Builder externalAppLink(
                final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink) {
            this.externalAppLink = Objects.requireNonNull(externalAppLink, "externalAppLink");
            return this;
        }

        /**
         * Sets the headless shape copy/paste service.
         *
         * @param shapeCopyPaste shape copy/paste service
         * @return this builder
         */
        public Builder shapeCopyPaste(
                final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste) {
            this.shapeCopyPaste = Objects.requireNonNull(shapeCopyPaste, "shapeCopyPaste");
            return this;
        }

        /**
         * Sets the editor-backed native bridge services port.
         *
         * @param editorBridgeServices editor bridge port
         * @return this builder
         */
        public Builder editorBridgeServices(final CubismEditorBridgePort editorBridgeServices) {
            this.editorBridgeServices = Objects.requireNonNull(editorBridgeServices, "editorBridgeServices");
            return this;
        }

        /**
         * Builds the immutable {@link CubismFacadeImpl}.
         *
         * @return assembled facade
         */
        public CubismFacadeImpl build() {
            return new CubismFacadeImpl(this);
        }

        private TextureAtlasLayoutService resolveTextureAtlasLayouts() {
            if (textureAtlasLayoutService != null) {
                return textureAtlasLayoutService;
            }
            final TextureAtlasLayoutCoordinator coordinator = textureAtlasLayoutCoordinator != null
                    ? textureAtlasLayoutCoordinator
                    : new TextureAtlasLayoutCoordinator();
            if (nativeInvocations != null) {
                return new RuntimeTextureAtlasLayoutService(coordinator, permissionGate, nativeInvocations);
            }
            return new RuntimeTextureAtlasLayoutService(coordinator, permissionGate);
        }
    }

    @Override
    public CubismRuntimeSnapshot runtime() {
        requireActiveScope();
        return runtimeSnapshot();
    }

    /**
     * Reads the runtime snapshot together with the host invalidation token it was taken at.
     *
     * <p>Callers that cache a snapshot can compare the version to decide whether a re-read is needed;
     * an unchanged version means the host reported no invalidation between the two reads.
     *
     * @return the snapshot and the host version it was observed at
     * @throws IllegalStateException     if the owning plugin has been disabled, making this facade
     *                                   reference stale
     * @throws CubismPermissionException if the owning plugin lacks the required read permission
     */
    public SnapshotWithVersion runtimeWithVersion() {
        requireActiveScope();
        final RuntimeRead read = observeRuntimeRead();
        // The version is derived from the very observation the snapshot was built from, so the two
        // can never disagree and the host is not read again just to compute it.
        return new SnapshotWithVersion(runtimeSnapshot(read), source.versionOfSdkRuntime(read.observed()));
    }

    /** Returns the original audit-capable gate for capability-aware read services. */
    public CubismReadPermissionGate readPermissionGate() {
        return permissionGate::require;
    }

    /**
     * One normalized runtime read at SDK level.
     *
     * <p>The source owns the pairing, so the project, the document, the model and the selection come
     * from one traversal and the active model is never read through a second document read. Sources
     * that already hold SDK snapshots skip the intermediate {@code Host*} projection entirely;
     * host-shaped observations are projected here exactly as before. The permission gate still runs
     * before any invalidation version is computed.</p>
     */
    private RuntimeRead observeRuntimeRead() {
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        if (observed.host() == null) {
            final Optional<DocumentSnapshot> document = Optional.ofNullable(observed.document());
            if (document.isPresent()) {
                permissionGate.require(MODEL_READ_PERMISSION, "runtime");
            }
            final Optional<ProjectSnapshot> project = observed.project() != null && projectReadAllowed()
                    ? Optional.of(observed.project())
                    : Optional.empty();
            return new RuntimeRead(
                    project,
                    document,
                    document.flatMap(DocumentSnapshot::model),
                    observed.selection() != null ? observed.selection() : EMPTY_RUNTIME_SELECTION,
                    observed);
        }
        final HostSnapshotSource.Observation host = observed.host();
        // Project-read denial redacts only the project portion; the model portion stays readable.
        final Optional<HostSnapshotSource.HostProject> project = runtimeProjectSnapshot(host.project());
        if (host.document().isPresent() || host.model().isPresent() || hasSelection(host.selection())) {
            permissionGate.require(MODEL_READ_PERMISSION, "runtime");
        }
        return new RuntimeRead(
                project.map(snapshotFactory::project),
                host.document().map(snapshotFactory::document),
                host.model().map(snapshotFactory::model),
                snapshotFactory.selection(host.selection()),
                observed);
    }

    private CubismRuntimeSnapshot runtimeSnapshot() {
        return runtimeSnapshot(observeRuntimeRead());
    }

    private CubismRuntimeSnapshot runtimeSnapshot(final RuntimeRead read) {
        final Optional<ModelSnapshot> model = read.model();
        return new CubismRuntimeSnapshot(
                read.project(),
                read.document(),
                model,
                read.selection(),
                model.map(ModelSnapshot::objects).orElseGet(List::of),
                model.map(ModelSnapshot::parameters).orElseGet(List::of),
                model.map(ModelSnapshot::artMeshes).orElseGet(List::of),
                model.map(ModelSnapshot::deformers).orElseGet(List::of));
    }

    /**
     * The normalized result of one runtime read: SDK-level snapshots plus the observation whose
     * evidence {@link HostSnapshotSource#versionOfSdkRuntime} versions.
     */
    private record RuntimeRead(
            Optional<ProjectSnapshot> project,
            Optional<DocumentSnapshot> document,
            Optional<ModelSnapshot> model,
            SelectionSnapshot selection,
            HostSnapshotSource.SdkRuntimeObservation observed) {}

    @Override
    public boolean isEditorForeground() {
        requireActiveScope();
        return source.isForeground();
    }

    @Override
    public CubismActivitySnapshot activity() {
        requireActiveScope();
        permissionGate.require(PROJECT_READ_PERMISSION, "activity");
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        final Optional<ProjectSnapshot> project = observed.host() != null
                ? observed.host().project().map(snapshotFactory::project)
                : Optional.ofNullable(observed.project());
        return new CubismActivitySnapshot(source.isForeground(), project, java.time.Instant.now());
    }

    @Override
    public Optional<ProjectSnapshot> activeProject() {
        requireActiveScope();
        permissionGate.require(PROJECT_READ_PERMISSION, "activeProject");
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        return observed.host() != null
                ? observed.host().project().map(snapshotFactory::project)
                : Optional.ofNullable(observed.project());
    }

    @Override
    public Optional<DocumentSnapshot> activeDocument() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "activeDocument");
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        return observed.host() != null
                ? observed.host().document().map(snapshotFactory::document)
                : Optional.ofNullable(observed.document());
    }

    @Override
    public boolean controlModelTab(
            String expectedId, String targetId, dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
        requireActiveScope();
        final String operation = "controlModelTab";
        permissionGate.require(PROJECT_READ_PERMISSION, operation);
        permissionGate.require(MODEL_READ_PERMISSION, operation);
        permissionGate.require(MODEL_WRITE_PERMISSION, operation);
        return source.controlModelTab(expectedId, targetId, action);
    }

    @Override
    public List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "activeCanvasHints");
        return source.activeCanvasHints();
    }

    @Override
    public Optional<ModelSnapshot> activeModel() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "activeModel");
        final HostSnapshotSource.SdkRuntimeObservation observed = source.observeSdkRuntime();
        if (observed.host() != null) {
            return observed.host().model().map(snapshotFactory::model);
        }
        final Optional<DocumentSnapshot> document = Optional.ofNullable(observed.document());
        return document.filter(active -> active.kind() == DocumentKind.MODEL).flatMap(DocumentSnapshot::model);
    }

    @Override
    public dev.turboism.sdk.cubism.core.CoreRuntimeInfo coreRuntime() {
        requireModelRead("coreRuntime");
        return CubismFacadeAdapters.permissionCheckedCoreRuntime(this, coreRuntime);
    }

    @Override
    public dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService delegate = externalAppLink;
        return new dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService() {
            private void requireRead(final String op) {
                requireActiveScope();
                permissionGate.require(PermissionIds.TURBOISM_NETWORK, op);
            }

            private void requireWrite(final String op) {
                requireActiveScope();
                permissionGate.require(PermissionIds.TURBOISM_NETWORK, op);
                permissionGate.require(PermissionIds.TURBOISM_PROCESS, op);
            }

            @Override
            public boolean isAvailable() {
                requireRead("externalAppLink.isAvailable");
                return delegate.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus status() {
                requireRead("externalAppLink.status");
                return delegate.status();
            }

            @Override
            public List<dev.turboism.sdk.cubism.externalapp.ExternalAppSessionSummary> activeSessions() {
                requireRead("externalAppLink.activeSessions");
                return delegate.activeSessions();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult start(
                    final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig config) {
                requireWrite("externalAppLink.start");
                return delegate.start(config);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult stop() {
                requireWrite("externalAppLink.stop");
                return delegate.stop();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult restart(
                    final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig config) {
                requireWrite("externalAppLink.restart");
                return delegate.restart(config);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppAuthState getAuth(
                    final String clientToken, final String origin) {
                requireRead("externalAppLink.getAuth");
                return delegate.getAuth(clientToken, origin);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult setAuth(
                    final String clientToken, final String origin, final boolean authorized) {
                requireWrite("externalAppLink.setAuth");
                return delegate.setAuth(clientToken, origin, authorized);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult revokeAuth(
                    final String clientToken, final String origin) {
                requireWrite("externalAppLink.revokeAuth");
                return delegate.revokeAuth(clientToken, origin);
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult saveAuth() {
                requireWrite("externalAppLink.saveAuth");
                return delegate.saveAuth();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult clearOldAuth() {
                requireWrite("externalAppLink.clearOldAuth");
                return delegate.clearOldAuth();
            }

            @Override
            public dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult resetAuth() {
                requireWrite("externalAppLink.resetAuth");
                return delegate.resetAuth();
            }

            @Override
            public List<dev.turboism.sdk.cubism.externalapp.ExternalAppAuthorizedClient> listAuthorizedClients() {
                requireRead("externalAppLink.listAuthorizedClients");
                return delegate.listAuthorizedClients();
            }
        };
    }

    @Override
    public boolean isHostPresent() {
        requireActiveScope();
        return source.isHostPresent();
    }

    @Override
    public dev.turboism.sdk.cubism.model.PartPackageService partPackages() {
        requireActiveScope();
        if (partPackageService instanceof ExportLifecycleManaged) {
            return partPackageService;
        }
        final dev.turboism.sdk.cubism.model.PartPackageService delegate = partPackageService;
        return new dev.turboism.sdk.cubism.model.PartPackageService() {
            @Override
            public boolean isAvailable() {
                requireActiveScope();
                return delegate.isAvailable();
            }

            @Override
            public dev.turboism.sdk.cubism.model.PartPackageSummary inspect(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                requireActiveScope();
                return delegate.inspect(sourceFile);
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorCommandResult exportParts(
                    final dev.turboism.sdk.ui.UserFileHandle destination,
                    final dev.turboism.sdk.cubism.command.EditorOverwritePolicy overwritePolicy,
                    final dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions options) {
                requireActiveScope();
                requireModelRead(PART_PACKAGES_EXPORT_PARTS);
                requireFileWrite(PART_PACKAGES_EXPORT_PARTS);
                Objects.requireNonNull(destination, "destination");
                Objects.requireNonNull(overwritePolicy, "overwritePolicy");
                Objects.requireNonNull(options, "options");
                return runProgrammaticExport(
                        ExportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(destination.displayName()),
                        PART_PACKAGES_EXPORT_PARTS,
                        () -> delegate.exportParts(destination, overwritePolicy, options),
                        result -> result != null && result.executed());
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorCommandResult importParts(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile,
                    final dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions options) {
                requireActiveScope();
                return delegate.importParts(sourceFile, options);
            }
        };
    }

    @Override
    public CubismModelAccess model() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "model");
        return modelAccess;
    }

    /**
     * Runtime-internal availability probe for the bound model access: answers
     * {@code modelAccess.isAvailable()} without the permission or active-scope
     * checks {@link #model()} performs, so service-level probes stay free of
     * side effects and grants.
     *
     * @return {@code true} while the bound model access reports a live delegate
     */
    public boolean isModelAccessAvailable() {
        return modelAccess.isAvailable();
    }

    @Override
    public dev.turboism.sdk.cubism.mirror.WarpMirrorService warpMirror() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.mirror.WarpMirrorService delegate = warpMirror;
        return new dev.turboism.sdk.cubism.mirror.WarpMirrorService() {
            @Override
            public dev.turboism.sdk.cubism.mirror.WarpMirrorResult apply(
                    final dev.turboism.sdk.cubism.mirror.WarpMirrorRequest request) {
                requireActiveScope();
                permissionGate.require(MODEL_READ_PERMISSION, "warpMirror.apply");
                permissionGate.require(MODEL_WRITE_PERMISSION, "warpMirror.apply");
                final String subject = request == null || request.target() == null
                        ? null
                        : request.target().value();
                return runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MIRROR_WARP_DEFORMER,
                        subject,
                        () -> delegate.apply(request),
                        result -> result != null
                                && result.outcome() == dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome.APPLIED);
            }
        };
    }

    @Override
    public CubismHistory history() {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, "history");
        final CubismHistory delegate = history;
        return CubismFacadeAdapters.historyView(this, delegate);
    }

    @Override
    public AuthoringTransactionService authoringTransactions() {
        requireActiveScope();
        final AuthoringTransactionService delegate = authoringTransactions;
        return CubismFacadeAdapters.authoringTransactionsView(this, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.edit.EditSessionService edit() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.edit.EditSessionService delegate = editSessions;
        return CubismFacadeAdapters.editSessionServiceView(this, delegate);
    }

    @Override
    public TextureAtlasLayoutService textureAtlasLayouts() {
        requireActiveScope();
        final TextureAtlasLayoutService delegate = textureAtlasLayouts;
        return CubismFacadeAdapters.layoutServiceView(this, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService textureAtlasPolygonLayouts() {
        requireActiveScope();
        if (!(textureAtlasLayouts
                instanceof dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService delegate)) {
            return dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService.unavailable();
        }
        return new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService() {
            @Override
            public boolean isAvailable() {
                return delegate.isAvailable();
            }

            @Override
            public Optional<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot> currentPolygon() {
                requireActiveScope();
                return delegate.currentPolygon();
            }

            @Override
            public dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult apply(
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutTarget target,
                    final dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan plan) {
                requireActiveScope();
                return delegate.apply(target, plan);
            }
        };
    }

    @Override
    public dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession textureAtlasEditorSession() {
        requireActiveScope();
        final dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession delegate = textureAtlasEditorSession;
        return CubismFacadeAdapters.editorSessionView(this, delegate);
    }

    @Override
    public dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry textureAtlasAlgorithms() {
        requireActiveScope();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry delegate = textureAtlasAlgorithms;
        return CubismFacadeAdapters.algorithmRegistryView(this, delegate);
    }

    /**
     * Owner liveness for texture-atlas algorithm registrations: the facade scope must be
     * active AND the plugin scope must not be sealed for teardown. The seal observation
     * is wired by the services factory; once the lifecycle exposes {@code
     * DisposableScope.isSealed()} it is passed as the {@code pluginSealed} supplier so
     * dispatch cannot start or commit after the admission seal while disable/shutdown
     * is still running.
     */
    boolean textureAtlasOwnerLive() {
        return activeScope.getAsBoolean() && !pluginSealed.getAsBoolean();
    }

    /**
     * The plugin-owned disposal scope registrations are mirrored into, or {@code null}
     * when this facade was composed without one. Read at registration time so a scope
     * bound after the facade is created still captures later registrations.
     */
    dev.turboism.sdk.plugin.DisposableScope pluginScope() {
        return pluginScope;
    }

    private Optional<HostSnapshotSource.HostProject> runtimeProjectSnapshot(
            final Optional<HostSnapshotSource.HostProject> project) {
        if (project.isEmpty()) {
            return Optional.empty();
        }
        // runtime() redacts only the project portion on project-read denial so model-read plugins can
        // still inspect
        // model state.
        return projectReadAllowed() ? project : Optional.empty();
    }

    private boolean projectReadAllowed() {
        try {
            permissionGate.require(PROJECT_READ_PERMISSION, "runtime");
            return true;
        } catch (CubismPermissionException ignored) {
            return false;
        }
    }

    private boolean hasSelection(final HostSnapshotSource.HostSelection selection) {
        return !selection.selectedObjectIds().isEmpty()
                || selection.activeParameterId().isPresent()
                || selection.activeArtMeshId().isPresent()
                || selection.activeDeformerId().isPresent();
    }

    /**
     * The snapshot used when no host state is observable: no project, document or model, an empty
     * selection, and empty collections throughout.
     *
     * <p>Returned instead of null or an exception so callers can render a consistent empty state. It
     * requires neither permission nor an active scope, since it reads nothing from the host.
     *
     * @return a fully empty runtime snapshot
     */
    public static CubismRuntimeSnapshot emptyRuntimeSnapshot() {
        return new CubismRuntimeSnapshot(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new SelectionSnapshot(
                        EMPTY_SELECTION.selectedObjectIds(),
                        EMPTY_SELECTION.activeParameterId(),
                        EMPTY_SELECTION.activeArtMeshId(),
                        EMPTY_SELECTION.activeDeformerId()),
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }

    RuntimePsdExportService psdExportService() {
        return psdExportService;
    }

    RuntimePsdReplaceService psdReplaceService() {
        return psdReplaceService;
    }

    dev.turboism.sdk.cubism.model.Part unwrapPart(
            final Object expectedOwner, final dev.turboism.sdk.cubism.model.Part value) {
        if (value == null) return null;
        if (!(value instanceof PermissionCheckedPart checked) || checked.owner != expectedOwner) {
            throw new IllegalArgumentException("Part belongs to another Cubism facade or model generation");
        }
        return checked.delegate;
    }

    dev.turboism.sdk.cubism.model.AnimationAttribute unwrapAnimationAttribute(
            final Object expectedOwner, final dev.turboism.sdk.cubism.model.AnimationAttribute value) {
        if (!(value instanceof PermissionCheckedAnimationAttribute checked) || checked.owner != expectedOwner) {
            throw new IllegalArgumentException("Animation attribute belongs to another Cubism facade");
        }
        return checked.delegate;
    }

    dev.turboism.sdk.cubism.model.Drawable unwrapDrawable(final dev.turboism.sdk.cubism.model.Drawable value) {
        if (!(value instanceof PermissionCheckedDrawable checked)) {
            throw new IllegalArgumentException("Drawable belongs to another Cubism facade or model generation");
        }
        return checked.delegate;
    }

    dev.turboism.sdk.cubism.model.Deformer unwrapDeformer(
            final Object expectedOwner, final dev.turboism.sdk.cubism.model.Deformer value) {
        if (value instanceof PermissionCheckedWarpDeformer checked && checked.ownedBy(expectedOwner)) {
            return checked.warp;
        }
        if (value instanceof PermissionCheckedRotationDeformer checked && checked.ownedBy(expectedOwner)) {
            return checked.rotation;
        }
        if (value instanceof PermissionCheckedDeformer checked && checked.ownedBy(expectedOwner)) {
            return checked.delegate;
        }
        throw new IllegalArgumentException("Deformer belongs to another Cubism facade or model generation");
    }

    <T> void runSemantic(
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> state,
            final Runnable invocation) {
        editorObjectLifecycle
                .semantic()
                .runComparing(operation, CubismOperationOrigin.TURBOISM_API, Optional.of(subjectId), state, invocation);
    }

    <T> void runSemanticComparingTo(
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> state,
            final T finalState,
            final Runnable invocation) {
        editorObjectLifecycle
                .semantic()
                .runComparingTo(
                        operation,
                        CubismOperationOrigin.TURBOISM_API,
                        Optional.of(subjectId),
                        state,
                        finalState,
                        invocation);
    }

    void runSemanticConfirmed(final CubismOperation operation, final String subjectId, final Runnable invocation) {
        runSemanticWithOutcome(
                operation,
                subjectId,
                () -> {
                    Objects.requireNonNull(invocation, "invocation").run();
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    <T> T runVetoGuardedSemantic(
            final Object delegate,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> invocation,
            final Predicate<T> confirmedPredicate) {
        if (delegate instanceof dev.turboism.core.event.DeferredSemanticLifecycleScope.VetoGuarded) {
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.withDeferredSemantic(
                    action -> editorObjectLifecycle
                            .semantic()
                            .runWithOutcome(
                                    operation,
                                    CubismOperationOrigin.TURBOISM_API,
                                    optionalSubjectId(subjectId),
                                    action::getAsBoolean,
                                    Boolean::booleanValue),
                    invocation);
        }
        return runSemanticWithOutcome(operation, subjectId, invocation, confirmedPredicate);
    }

    <T> T runSemanticWithOutcome(
            final CubismOperation operation, final String subjectId, final Supplier<T> invocation) {
        return runSemanticWithOutcome(operation, subjectId, invocation, result -> true);
    }

    <T> T runSemanticWithOutcome(
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> invocation,
            final Predicate<T> confirmedPredicate) {
        return editorObjectLifecycle
                .semantic()
                .runWithOutcome(
                        operation,
                        CubismOperationOrigin.TURBOISM_API,
                        optionalSubjectId(subjectId),
                        invocation,
                        confirmedPredicate);
    }

    <T> java.util.concurrent.CompletionStage<T> runSemanticAsyncWithOutcome(
            final CubismOperation operation,
            final String subjectId,
            final Supplier<? extends java.util.concurrent.CompletionStage<T>> invocation) {
        return editorObjectLifecycle
                .semantic()
                .runAsyncWithOutcome(
                        operation,
                        CubismOperationOrigin.TURBOISM_API,
                        optionalSubjectId(subjectId),
                        invocation,
                        result -> true);
    }

    <T> T runOwWrite(
            final dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation owOperation,
            final CubismOperation semanticOperation,
            final String subjectId,
            final String label,
            final Supplier<T> invocation) {
        final Optional<String> subject = optionalSubjectId(subjectId);
        final dev.turboism.adapter.cubism.lifecycle.OwViewerLifecycleEvents events =
                editorObjectLifecycle.owViewerEvents();
        final Optional<String> vetoReason = events.veto(owOperation, subject);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(label + " vetoed by plugin: " + vetoReason.get());
        }
        events.before(owOperation, subject);
        boolean succeeded = false;
        try {
            final T result = runSemanticWithOutcome(semanticOperation, subjectId, invocation);
            events.on(owOperation, subject);
            succeeded = true;
            return result;
        } finally {
            events.after(owOperation, succeeded, subject);
        }
    }

    void runOwWriteVoid(
            final dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation owOperation,
            final CubismOperation semanticOperation,
            final String subjectId,
            final String label,
            final Runnable invocation) {
        runOwWrite(owOperation, semanticOperation, subjectId, label, () -> {
            invocation.run();
            return null;
        });
    }

    private static String pathFileName(final java.nio.file.Path path) {
        if (path == null) {
            return null;
        }
        final java.nio.file.Path fileName = path.getFileName();
        return fileName == null ? null : fileName.toString();
    }

    <T> T runProgrammaticExport(
            final ExportLifecycleEvent.Kind kind,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId,
            final Supplier<T> action,
            final Predicate<T> successPredicate) {
        final ExportLifecycleCoordinator exportLifecycle =
                editorObjectLifecycle == null ? null : editorObjectLifecycle.exportLifecycle();
        if (exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return action.get();
        }
        final ExportLifecycleEvent.Descriptor descriptor = buildProgrammaticExportDescriptor(
                kind, ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT, explicitModelId, targetName, commandId);
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            final String reason = invocation.cancellationReason().orElse(EXPORT_CANCELLED_FALLBACK);
            throw new IllegalStateException("Export was vetoed (" + commandId + "): " + reason);
        }
        final T result;
        try {
            result = exportLifecycle.runWithinActiveScope(action);
        } catch (RuntimeException | Error failure) {
            exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(failure)));
            throw failure;
        }
        final boolean succeeded;
        try {
            succeeded = successPredicate.test(result);
        } catch (RuntimeException | Error failure) {
            exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(failure)));
            throw failure;
        }
        exportLifecycle.complete(
                invocation, succeeded, succeeded ? Optional.empty() : Optional.of(EXPORT_UNAVAILABLE_FAILURE));
        return result;
    }

    <T> java.util.concurrent.CompletionStage<T> runProgrammaticExportAsync(
            final ExportLifecycleEvent.Kind kind,
            final ExportLifecycleEvent.Origin origin,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId,
            final Supplier<? extends java.util.concurrent.CompletionStage<T>> action,
            final Predicate<T> successPredicate) {
        final ExportLifecycleCoordinator exportLifecycle =
                editorObjectLifecycle == null ? null : editorObjectLifecycle.exportLifecycle();
        if (exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return action.get();
        }
        final ExportLifecycleEvent.Descriptor descriptor =
                buildProgrammaticExportDescriptor(kind, origin, explicitModelId, targetName, commandId);
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            final String reason = invocation.cancellationReason().orElse(EXPORT_CANCELLED_FALLBACK);
            throw new IllegalStateException("Export was vetoed (" + commandId + "): " + reason);
        }
        final java.util.concurrent.CompletionStage<T> stage;
        try {
            stage = exportLifecycle.runWithinActiveScope(action);
        } catch (RuntimeException | Error failure) {
            exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(failure)));
            throw failure;
        }
        if (stage == null) {
            exportLifecycle.complete(invocation, false, Optional.of(EXPORT_UNAVAILABLE_FAILURE));
            return null;
        }
        stage.whenComplete((result, failure) -> {
            if (failure != null) {
                final Throwable cause =
                        failure instanceof java.util.concurrent.CompletionException && failure.getCause() != null
                                ? failure.getCause()
                                : failure;
                exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(cause)));
                return;
            }
            final boolean succeeded;
            try {
                succeeded = successPredicate.test(result);
            } catch (RuntimeException | Error predicateFailure) {
                exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(predicateFailure)));
                throw predicateFailure;
            }
            exportLifecycle.complete(
                    invocation, succeeded, succeeded ? Optional.empty() : Optional.of(EXPORT_UNAVAILABLE_FAILURE));
        });
        return stage;
    }

    private ExportLifecycleEvent.Descriptor buildProgrammaticExportDescriptor(
            final ExportLifecycleEvent.Kind kind,
            final ExportLifecycleEvent.Origin origin,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId) {
        Optional<String> documentId = Optional.empty();
        Optional<String> modelId = ExportLifecycleCoordinator.optionalText(explicitModelId);
        if (source != null && source.isHostPresent()) {
            try {
                final Optional<HostSnapshotSource.HostDocument> activeDoc = source.activeDocument();
                if (activeDoc.isPresent()) {
                    documentId = ExportLifecycleCoordinator.optionalText(
                            activeDoc.get().documentId());
                    if (modelId.isEmpty() && activeDoc.get().model().isPresent()) {
                        modelId = ExportLifecycleCoordinator.optionalText(
                                activeDoc.get().model().get().modelId());
                    }
                }
                if (modelId.isEmpty()) {
                    modelId = source.activeModel()
                            .map(HostSnapshotSource.HostModel::modelId)
                            .flatMap(ExportLifecycleCoordinator::optionalText);
                }
            } catch (RuntimeException ignored) {
                // Best-effort identity enrichment; never abort export when snapshot read fails.
            }
        }
        final Optional<String> sanitizedTarget = targetName == null
                ? Optional.empty()
                : targetName.flatMap(ExportLifecycleCoordinator::sanitizeTargetName);
        return new ExportLifecycleEvent.Descriptor(
                kind, origin, documentId, modelId, sanitizedTarget, ExportLifecycleCoordinator.optionalText(commandId));
    }

    private static String exportFailureSummary(final Throwable failure) {
        final String simpleName = failure == null ? "" : failure.getClass().getSimpleName();
        return simpleName.isBlank() ? "FAILED" : simpleName;
    }

    private static Optional<String> optionalSubjectId(final String subjectId) {
        return subjectId == null || subjectId.isBlank() ? Optional.empty() : Optional.of(subjectId);
    }

    void requireModelRead(final String operation) {
        requireActiveScope();
        permissionGate.require(MODEL_READ_PERMISSION, operation);
    }

    void requireModelWrite(final String operation) {
        requireActiveScope();
        permissionGate.require(MODEL_WRITE_PERMISSION, operation);
    }

    void requireFileRead(final String operation) {
        requireActiveScope();
        permissionGate.require(PermissionIds.TURBOISM_FILE_READ, operation);
    }

    void requireFileWrite(final String operation) {
        requireActiveScope();
        permissionGate.require(PermissionIds.TURBOISM_FILE_WRITE, operation);
    }

    String pluginId() {
        return permissionGate.pluginId();
    }

    void requireActiveScope() {
        if (!activeScope.getAsBoolean()) {
            throw new IllegalStateException("Cubism service reference is stale because the owning plugin is disabled.");
        }
    }
}
