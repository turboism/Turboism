package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.edit.RuntimeEditSessionManager;
import dev.turboism.adapter.cubism.edit.VerifiedEditorEditSessionHost;
import dev.turboism.adapter.cubism.editor.bridge.NativeEffectParameterGroupsBridge;
import dev.turboism.adapter.cubism.editor.deformer.NativeDeformPathBridge;
import dev.turboism.adapter.cubism.editor.deformer.NativeSkinningBridge;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncBridge;
import dev.turboism.adapter.cubism.editor.parameter.EditorMorphTargetAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterBindingAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterBindingBatchAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterCallSites;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterCombinedAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterGroupsAccess;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterStructureAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.part.EditorPartOpacityAccess;
import dev.turboism.adapter.cubism.editor.part.EditorPartStructureAccess;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsBakeBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.texture.EditorPsdSnapshotAccess;
import dev.turboism.adapter.cubism.editor.texture.EditorTextureAccess;
import dev.turboism.adapter.cubism.editor.texture.EditorTextureCallSites;
import dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.VerifiedEditorAuthoringTransactionHost;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEffectParameterGroupsReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorEffectParameterGroupsWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncBakeSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorMotionSyncWriteSelectorContract;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ParameterBindingBatchOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterDefinitions;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.ui.host.HostReadEpoch;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Generation-bound natural model view over one verified Editor modeling document. */
/** Shared fields and {@link CubismModel} projection for {@link EditorBackedCubismModelAccess}. */
abstract class EditorModelAccessSupport {

    VerifiedMemberResolver resolver;
    EditorParameterCallSites parameterCallSites;
    EditorObjectCallSites objectCallSites;
    EditorTextureCallSites textureCallSites;
    EditorCoreCallSites coreCallSites;

    final EditorCoreCallSites coreHandles() {
        return coreCallSites;
    }

    EditorModelGeneration modelGeneration;
    EditorParameterCombinedAccess combinedAccess;
    EditorParameterGroupsAccess parameterGroupsAccess;
    EditorDefaultKeyformLockAccess defaultKeyformLockAccess;
    EditorModelEditLevelAccess editLevelAccess;
    EditorModelTargetVersionAccess targetVersionAccess;
    EditorPartOpacityAccess partOpacityAccess;
    EditorAliasAccess aliasAccess;
    EditorPartStructureAccess partStructureAccess;
    EditorParameterStructureAccess parameterStructureAccess;
    EditorMorphTargetAccess morphTargetAccess;
    EditorModelProfileAccess modelProfileAccess;
    EditorObjectReadAccess objectReadAccess;
    EditorSelectionReadAccess selectionReadAccess;
    EditorObjectHierarchyEditAccess hierarchyEditAccess;
    EditorModelStatisticsAccess statisticsAccess;
    EditorHostConflictPolygonAccess conflictPolygonAccess;
    EditorPsdSnapshotAccess psdSnapshotAccess;
    VerifiedEditorAuthoringTransactionHost authoringHost;
    EditorAuthoringTransactionCoordinator authoringCoordinator;
    EditorAuthoringWriter authoringWriter;
    VerifiedEditorEditSessionHost editSessionHost;
    RuntimeEditSessionManager editSessionManager;
    /** Upper bound on retained parameter-position hints; an oversized table simply rescans. */
    static final int PARAMETER_INDEX_HINTS = 512;
    /**
     * Position hints for the parameter table, so a repeated {@code find} (a parameter-palette drag
     * resolves the same id on every slider event) does not rescan every entry with two verified
     * invokes each. A hint is only a hint: it is used for the bound model and generation only and
     * its live id is re-checked before use, so a rebuilt, reordered or renamed table falls back to
     * the scan and rewrites the entry.
     */
    java.util.concurrent.ConcurrentMap<String, ParameterIndexHint> parameterIndexHints =
            new java.util.concurrent.ConcurrentHashMap<>();

    EditorNativeControlAppearanceAccess nativeControlAppearanceAccess;
    PhysicsAuthoringRuntime physicsAuthoringRuntime;
    NativeSkinningBridge skinningBridge;
    NativeModelTemplateBridge modelTemplateBridge;
    NativeDeformPathBridge deformPathBridge;
    volatile java.util.function.BiConsumer<String, String> physicsCommitPublisher = (subject, label) -> {};
    volatile dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents physicsBakeLifecycleEvents =
            new dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents();
    volatile AnimationResourceLifecycleEvents animationResourceLifecycleEvents = new AnimationResourceLifecycleEvents();
    volatile AnimationParameterGroupLifecycleEvents animationParameterGroupLifecycleEvents =
            new AnimationParameterGroupLifecycleEvents();
    private static final dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService UNBOUND_TEMP_SNAPSHOT_SERVICE =
            new dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService() {
                @Override
                public boolean isAvailable() {
                    return false;
                }

                @Override
                public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState state() {
                    return dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState.empty(false);
                }

                @Override
                public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult save(final int slotIndex) {
                    return unavailableResult(slotIndex);
                }

                @Override
                public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult show(final int slotIndex) {
                    return unavailableResult(slotIndex);
                }

                @Override
                public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult hide(final int slotIndex) {
                    return unavailableResult(slotIndex);
                }

                private dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult unavailableResult(
                        final int slotIndex) {
                    return new dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult(
                            dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationStatus.UNAVAILABLE,
                            slotIndex,
                            dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState.empty(false),
                            "Modeling temporary snapshot service is not connected.");
                }
            };

    volatile dev.turboism.sdk.cubism.modeling.ModelingSoloService modelingSoloService =
            dev.turboism.sdk.cubism.modeling.ModelingSoloService.unavailable();
    volatile dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService modelingTempSnapshotService =
            UNBOUND_TEMP_SNAPSHOT_SERVICE;

    EditorDocumentReadAccess documentReadAccess;
    EditorModelInstanceAccess modelInstanceAccess;
    EditorRenderPixelsAccess renderPixelsAccess;
    EditorMocExportAccess mocExportAccess;
    EditorTextureAccess textureAccess;
    dev.turboism.adapter.cubism.core.CoreEvaluatedJoin evaluatedJoin;

    /**
     * Binds the session lifecycle event publisher for texture-atlas mode and restoration writes.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindTextureAtlasLifecycleEvents(
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents events) {
        this.textureAccess.bindTextureAtlasLifecycleEvents(events);
    }

    /**
     * Binds the session modeling-solo service for {@link CubismModel#modelingSolo()}.
     *
     * @param service the session-scoped modeling solo service
     */
    public void bindModelingSoloService(final dev.turboism.sdk.cubism.modeling.ModelingSoloService service) {
        this.modelingSoloService = Objects.requireNonNull(service, "service");
    }

    /**
     * Binds the session modeling temporary snapshot service for
     * {@link CubismModel#modelingTempSnapshots()}.
     *
     * @param service the session-scoped modeling temporary snapshot service
     */
    public void bindModelingTempSnapshotService(
            final dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService service) {
        this.modelingTempSnapshotService = Objects.requireNonNull(service, "service");
    }

    /**
     * Binds the session lifecycle event publisher for animation model replacement and resource-tree
     * operations.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindAnimationResourceLifecycleEvents(final AnimationResourceLifecycleEvents events) {
        final AnimationResourceLifecycleEvents nonNull = Objects.requireNonNull(events, "events");
        this.animationResourceLifecycleEvents = nonNull;
        this.documentReadAccess.bindAnimationResourceLifecycleEvents(nonNull);
    }

    /**
     * Returns the session lifecycle event publisher for animation model replacement and
     * resource-tree operations.
     *
     * @return the lifecycle publisher (defaults to a no-op instance until bound to a session broker)
     */
    public AnimationResourceLifecycleEvents animationResourceLifecycleEvents() {
        return animationResourceLifecycleEvents;
    }

    /**
     * Binds the session lifecycle event publisher for animation parameter group and native
     * frame-step operations.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindAnimationParameterGroupLifecycleEvents(final AnimationParameterGroupLifecycleEvents events) {
        final AnimationParameterGroupLifecycleEvents nonNull = Objects.requireNonNull(events, "events");
        this.animationParameterGroupLifecycleEvents = nonNull;
        this.documentReadAccess.bindAnimationParameterGroupLifecycleEvents(nonNull);
    }

    /**
     * Returns the session lifecycle event publisher for animation parameter group and native
     * frame-step operations.
     *
     * @return the lifecycle publisher (defaults to a no-op instance until bound to a session broker)
     */
    public AnimationParameterGroupLifecycleEvents animationParameterGroupLifecycleEvents() {
        return animationParameterGroupLifecycleEvents;
    }

    /**
     * Binds the session lifecycle event publisher for parameter and parameter-group structure
     * operations.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindParameterStructureLifecycleEvents(final ParameterStructureLifecycleEvents events) {
        this.parameterStructureAccess.bindLifecycleEvents(events);
    }

    final class EditorModel implements CubismModel, dev.turboism.core.event.DeferredSemanticLifecycleScope.VetoGuarded {
        final String identity;
        final String modelId;
        final Object source;
        final Object model;

        EditorModel(final String identity, final String modelId, final Object source, final Object model) {
            this.identity = identity;
            this.modelId = modelId;
            this.source = source;
            this.model = model;
        }

        void current() {
            requireCurrent(identity, model);
        }

        @Override
        public ModelId id() {
            current();
            return new ModelId(modelId);
        }

        @Override
        public String name() {
            current();
            final Object value = coreHandles().modelSourceName().invoke(source);
            if (value == null) return modelId;
            if (!(value instanceof String text)) {
                throw unavailable("Editor model name is invalid.");
            }
            return text.isBlank() ? modelId : text;
        }

        @Override
        public void setName(final String name) {
            modelProfileAccess.setName(identity, source, model, name);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelProfile profile() {
            return modelProfileAccess.profile(identity, source, model);
        }

        @Override
        public ParameterDefinitions parameterDefinitions() {
            return EditorModelAccessSupport.this.parameterDefinitions(identity, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelStatistics statistics() {
            current();
            return statisticsAccess.statistics(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.HostConflictPolygonReport hostConflictPolygons() {
            current();
            return conflictPolygonAccess.report(identity, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.HostConflictPolygonDiagnosticReport hostConflictPolygons(
                final dev.turboism.sdk.cubism.model.HostConflictPolygonQuery query) {
            current();
            return conflictPolygonAccess.diagnose(identity, model, query);
        }

        @Override
        public dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState hostConflictPolygonHighlight() {
            current();
            return conflictPolygonAccess.readHighlight();
        }

        @Override
        public int updateHostConflictPolygons(final java.util.List<dev.turboism.sdk.cubism.id.ArtMeshId> drawableIds) {
            current();
            return conflictPolygonAccess.update(identity, model, drawableIds);
        }

        @Override
        public int clearHostConflictPolygons(final java.util.List<dev.turboism.sdk.cubism.id.ArtMeshId> drawableIds) {
            current();
            return conflictPolygonAccess.clear(identity, model, drawableIds);
        }

        @Override
        public dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState setHostConflictPolygonHighlight(
                final boolean enabled, final dev.turboism.sdk.cubism.model.Color color) {
            current();
            return conflictPolygonAccess.setHighlight(enabled, color);
        }

        @Override
        public java.util.List<dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot> psdDocuments() {
            current();
            return psdSnapshotAccess.snapshots(identity, source, model);
        }

        @Override
        public boolean defaultKeyformLocked() {
            return defaultKeyformLockAccess.locked(identity, source, model);
        }

        @Override
        public void setDefaultKeyformLocked(final boolean locked) {
            defaultKeyformLockAccess.setLocked(identity, source, model, locked);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelEditLevel editLevel() {
            return editLevelAccess.level(identity, model);
        }

        @Override
        public void setEditLevel(final dev.turboism.sdk.cubism.model.ModelEditLevel level) {
            editLevelAccess.setLevel(identity, model, level);
        }

        @Override
        public Optional<dev.turboism.sdk.cubism.model.ModelTargetVersion> targetVersion() {
            return targetVersionAccess.targetVersion(identity, source, model);
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.ModelTargetVersion> supportedTargetVersions() {
            return targetVersionAccess.supportedTargetVersions(identity, model);
        }

        @Override
        public void setTargetVersion(final dev.turboism.sdk.cubism.model.ModelTargetVersion version) {
            targetVersionAccess.setTargetVersion(identity, source, model, version);
        }

        @Override
        public dev.turboism.sdk.cubism.core.MocInfo mocInfo() {
            current();
            return EditorModelAccessSupport.this.mocInfo();
        }

        @Override
        public dev.turboism.sdk.cubism.model.PhysicsSettings physicsSettings() {
            return documentReadAccess.physicsSettings(identity, source, model);
        }

        @Override
        public void replacePhysicsSettings(final dev.turboism.sdk.cubism.model.PhysicsSettings.DocumentSpec document) {
            documentReadAccess.replacePhysicsSettings(identity, source, model, document);
        }

        @Override
        public dev.turboism.sdk.cubism.model.EffectParameterGroups effectParameterGroups() {
            if (!resolver.authorizesFeature(
                    EditorEffectParameterGroupsReadSelectorContract.ADAPTER_SLICE_ID,
                    EditorEffectParameterGroupsReadSelectorContract.CAPABILITY_ID,
                    EditorEffectParameterGroupsReadSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "Eye Blink and Lip Sync parameter group reading is unavailable on Cubism "
                                + resolver.cubismVersion() + ".");
            }
            return NativeEffectParameterGroupsBridge.read(
                    resolver, EditorModelAccessSupport.this::requireCurrent, identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.EffectParameterGroups replaceEffectParameterGroups(
                final dev.turboism.sdk.cubism.model.EffectParameterGroups.DocumentSpec spec) {
            if (!resolver.authorizesFeature(
                    EditorEffectParameterGroupsWriteSelectorContract.ADAPTER_SLICE_ID,
                    EditorEffectParameterGroupsWriteSelectorContract.CAPABILITY_ID,
                    EditorEffectParameterGroupsWriteSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "Eye Blink and Lip Sync parameter group writing is unavailable on Cubism "
                                + resolver.cubismVersion() + ".");
            }
            return NativeEffectParameterGroupsBridge.replace(
                    resolver,
                    EditorModelAccessSupport.this::requireCurrent,
                    physicsAuthoringRuntime,
                    identity,
                    source,
                    model,
                    spec);
        }

        @Override
        public dev.turboism.sdk.cubism.model.MotionSyncSettings motionSyncSettings() {
            if (!resolver.authorizesFeature(
                    EditorMotionSyncReadSelectorContract.ADAPTER_SLICE_ID,
                    EditorMotionSyncReadSelectorContract.CAPABILITY_ID,
                    EditorMotionSyncReadSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "MotionSync settings reading is unavailable on Cubism " + resolver.cubismVersion() + ".");
            }
            return NativeMotionSyncBridge.read(
                    resolver, EditorModelAccessSupport.this::requireCurrent, identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.MotionSyncSettings replaceMotionSyncSettings(
                final dev.turboism.sdk.cubism.model.MotionSyncSettings.DocumentSpec spec) {
            if (!resolver.authorizesFeature(
                    EditorMotionSyncWriteSelectorContract.ADAPTER_SLICE_ID,
                    EditorMotionSyncWriteSelectorContract.CAPABILITY_ID,
                    EditorMotionSyncWriteSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "MotionSync settings writing is unavailable on Cubism " + resolver.cubismVersion() + ".");
            }
            return NativeMotionSyncBridge.replace(
                    resolver,
                    EditorModelAccessSupport.this::requireCurrent,
                    physicsAuthoringRuntime,
                    identity,
                    source,
                    model,
                    spec);
        }

        @Override
        public dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult bakeMotionSync(
                final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest request) {
            if (!resolver.authorizesFeature(
                    EditorMotionSyncBakeSelectorContract.ADAPTER_SLICE_ID,
                    EditorMotionSyncBakeSelectorContract.CAPABILITY_ID,
                    EditorMotionSyncBakeSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "MotionSync baking is unavailable on Cubism " + resolver.cubismVersion() + ".");
            }
            return NativeMotionSyncBridge.bake(
                    resolver, EditorModelAccessSupport.this::requireCurrent, identity, source, model, this, request);
        }

        @Override
        public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeResult>
                bakeMotionSyncAsync(final dev.turboism.sdk.cubism.model.MotionSyncSettings.BakeRequest request) {
            if (!resolver.authorizesFeature(
                    EditorMotionSyncBakeSelectorContract.ADAPTER_SLICE_ID,
                    EditorMotionSyncBakeSelectorContract.CAPABILITY_ID,
                    EditorMotionSyncBakeSelectorContract.REQUIRED_ALIASES)) {
                throw new UnsupportedOperationException(
                        "MotionSync baking is unavailable on Cubism " + resolver.cubismVersion() + ".");
            }
            return NativeMotionSyncBridge.bakeAsync(
                    resolver, EditorModelAccessSupport.this::requireCurrent, identity, source, model, this, request);
        }

        @Override
        public dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult bakePhysics(
                final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest request) {
            return NativePhysicsBakeBridge.bake(
                    resolver,
                    EditorModelAccessSupport.this::requireCurrent,
                    authoringCoordinator,
                    identity,
                    source,
                    model,
                    request,
                    physicsBakeLifecycleEvents);
        }

        @Override
        public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeResult>
                bakePhysicsAsync(final dev.turboism.sdk.cubism.model.PhysicsSettings.PhysicsBakeRequest request) {
            return NativePhysicsBakeBridge.bakeAsync(
                    resolver,
                    EditorModelAccessSupport.this::requireCurrent,
                    authoringCoordinator,
                    identity,
                    source,
                    model,
                    request,
                    physicsBakeLifecycleEvents);
        }

        @Override
        public dev.turboism.sdk.cubism.model.AutoYure autoYure() {
            return documentReadAccess.autoYure(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.Rotate3D rotate3d() {
            return documentReadAccess.rotate3d(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ParameterControllers parameterControllers() {
            return documentReadAccess.parameterControllers(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.AutoFace autoFace() {
            return documentReadAccess.autoFace(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog autoMeshPresets() {
            return new dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog() {
                @Override
                public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> presets() {
                    final List<dev.turboism.sdk.cubism.model.AutoMeshPreset> defaults = defaultPresets();
                    final List<dev.turboism.sdk.cubism.model.AutoMeshPreset> users = userPresets();
                    final java.util.ArrayList<dev.turboism.sdk.cubism.model.AutoMeshPreset> all =
                            new java.util.ArrayList<>(defaults.size() + users.size());
                    all.addAll(defaults);
                    all.addAll(users);
                    return List.copyOf(all);
                }

                @Override
                public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> defaultPresets() {
                    if (!EditorHostThread.isCurrent()) {
                        return EditorHostThread.dispatch("Cubism read default auto-mesh presets", this::defaultPresets);
                    }
                    return dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readDefaultPresets(resolver);
                }

                @Override
                public List<dev.turboism.sdk.cubism.model.AutoMeshPreset> userPresets() {
                    if (!EditorHostThread.isCurrent()) {
                        return EditorHostThread.dispatch("Cubism read user auto-mesh presets", this::userPresets);
                    }
                    return dev.turboism.adapter.cubism.mesh.NativeArtMeshExtensionOps.readUserPresets(resolver);
                }
            };
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.AnimationDocument> animationDocuments() {
            return documentReadAccess.animationDocuments(identity, source, model);
        }

        @Override
        public List<dev.turboism.sdk.cubism.model.ModelInstance> modelInstances() {
            return modelInstanceAccess.modelInstances(identity, source, model);
        }

        @Override
        public java.util.Optional<dev.turboism.sdk.cubism.model.ModelInstance> currentModelInstance() {
            return modelInstanceAccess.currentModelInstance(identity, source, model);
        }

        @Override
        public boolean modelEditing() {
            return modelInstanceAccess.modelEditing(identity, source, model);
        }

        @Override
        public dev.turboism.sdk.cubism.model.CubismMocExport exportMoc(
                final dev.turboism.sdk.cubism.model.CubismMocExportSettings settings) {
            return mocExportAccess.exportMoc(identity, source, model, settings);
        }

        @Override
        public dev.turboism.sdk.cubism.model.CubismRenderedPixels renderPixels(final int width, final int height) {
            return renderPixelsAccess.renderPixels(identity, source, model, width, height);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelTextures textures() {
            return textureAccess.textures(identity, source, model);
        }

        @Override
        public Parameters parameters() {
            current();
            return newEditorParameters(identity, source, model);
        }

        @Override
        public ParameterGroups parameterGroups() {
            current();
            return parameterGroupsAccess.groups(identity, source, model);
        }

        @Override
        public ParameterBindingOperations parameterBindings(final ParameterId parameterId) {
            current();
            parameter(model, Objects.requireNonNull(parameterId, "parameterId"));
            return new EditorParameterBindingAccess(
                    resolver,
                    identity,
                    source,
                    model,
                    parameterId,
                    EditorModelAccessSupport.this::requireCurrent,
                    objectReadAccess::parameterBindings,
                    objectReadAccess::bindingTargetSource,
                    EditorModelAccessSupport.this::source,
                    authoringCoordinator,
                    EditorModelAccessSupport.this::authoringParticipationBinding,
                    authoringWriter,
                    parameterCallSites);
        }

        @Override
        public ParameterBindingBatchOperations parameterBindingBatch() {
            current();
            return new EditorParameterBindingBatchAccess(
                    resolver,
                    identity,
                    source,
                    model,
                    EditorModelAccessSupport.this::requireCurrent,
                    objectReadAccess::bindingTargetSource,
                    EditorModelAccessSupport.this::source,
                    authoringWriter,
                    authoringCoordinator,
                    EditorModelAccessSupport.this::authoringParticipationBinding,
                    parameterCallSites);
        }

        @Override
        public Canvas canvas() {
            return modelProfileAccess.canvas(identity, source, model);
        }

        @Override
        public void renameDeformers(final List<dev.turboism.sdk.cubism.model.DeformerRename> renames) {
            current();
            objectReadAccess.renameDeformers(identity, source, model, renames);
        }

        @Override
        public void renameObjects(final List<dev.turboism.sdk.cubism.model.rename.ObjectRename> renames) {
            current();
            objectReadAccess.renameObjects(identity, source, model, renames);
        }

        @Override
        public dev.turboism.sdk.cubism.model.ModelNamingIndex namingIndex() {
            current();
            return objectReadAccess.namingIndex(identity, source, model);
        }

        @Override
        public Parts parts() {
            current();
            return partOpacityAccess.parts(identity, source, model);
        }

        @Override
        public Drawables drawables() {
            current();
            return objectReadAccess.drawables(identity, source, model);
        }

        @Override
        public Deformers deformers() {
            current();
            return objectReadAccess.deformers(identity, source, model);
        }

        @Override
        public WarpDeformers warpDeformers() {
            current();
            return objectReadAccess.warpDeformers(identity, source, model);
        }

        @Override
        public RotationDeformers rotationDeformers() {
            current();
            return objectReadAccess.rotationDeformers(identity, source, model);
        }

        @Override
        public Glues glues() {
            current();
            return objectReadAccess.glues(identity, source, model);
        }

        @Override
        public ArtPaths artPaths() {
            current();
            return objectReadAccess.artPaths(identity, source, model);
        }

        @Override
        public Aliases aliases() {
            current();
            return aliasAccess.aliases(identity, source, model);
        }

        @Override
        public void replaceArtMeshClipMasks(final List<ClipMaskReplacement> replacements) {
            current();
            objectReadAccess.replaceArtMeshClipMasks(identity, source, model, replacements);
        }

        @Override
        public void shiftDrawOrders(final List<dev.turboism.sdk.cubism.model.DrawOrderShift> shifts) {
            current();
            objectReadAccess.shiftDrawOrders(identity, source, model, shifts);
        }

        @Override
        public ReadScope openReadScope() {
            current();
            return objectReadAccess.openReadSnapshotScope();
        }

        @Override
        public dev.turboism.sdk.cubism.modeling.ModelingSoloService modelingSolo() {
            current();
            return modelingSoloService;
        }

        @Override
        public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService modelingTempSnapshots() {
            current();
            final dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService service = modelingTempSnapshotService;
            return new dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService() {
                @Override
                public boolean isAvailable() {
                    current();
                    return service.isAvailable();
                }

                @Override
                public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState state() {
                    current();
                    return service.state();
                }

                @Override
                public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult save(final int slotIndex) {
                    current();
                    return service.save(slotIndex);
                }

                @Override
                public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult show(final int slotIndex) {
                    current();
                    return service.show(slotIndex);
                }

                @Override
                public dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult hide(final int slotIndex) {
                    current();
                    return service.hide(slotIndex);
                }
            };
        }

        @Override
        public void update() {
            current();
            HostReadEpoch.noteHostWrite();
            coreHandles().modelSourceUpdateInstances().invoke(source);
            HostReadEpoch.noteHostWrite();
            current();
        }
    }

    final void closeOwnedResources() {
        RuntimeException first = null;
        for (final AutoCloseable resource : new AutoCloseable[] {
            objectReadAccess,
            hierarchyEditAccess,
            documentReadAccess,
            textureAccess,
            psdSnapshotAccess,
            aliasAccess,
            conflictPolygonAccess,
            selectionReadAccess,
            defaultKeyformLockAccess,
            combinedAccess,
            parameterStructureAccess,
            parameterGroupsAccess,
            morphTargetAccess,
            textureCallSites,
            coreCallSites,
            objectCallSites,
            parameterCallSites
        }) {
            if (resource == null) {
                continue;
            }
            try {
                resource.close();
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            } catch (Exception failure) {
                final RuntimeException wrapped = new IllegalStateException("Editor model access close failed", failure);
                if (first == null) {
                    first = wrapped;
                } else {
                    first.addSuppressed(wrapped);
                }
            }
        }
        if (first != null) {
            throw first;
        }
    }

    abstract Parameters newEditorParameters(String identity, Object source, Object model);

    abstract void requireCurrent(String expectedIdentity, Object expectedModel);

    abstract Object source(Object model, ParameterId id);

    abstract ParameterBinding parameter(Object model, ParameterId id);

    record ParameterBinding(String id, Object parameter, int index) {}

    static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    record ParameterIndexHint(WeakReference<Object> model, long generation, int index) {
        boolean matches(final Object currentModel, final long currentGeneration) {
            return generation == currentGeneration && model.get() == currentModel;
        }
    }

    abstract ParameterDefinitions parameterDefinitions(String identity, Object model);

    abstract dev.turboism.sdk.cubism.core.MocInfo mocInfo();

    abstract void publishPhysicsCommitted(String subjectId, String label);

    abstract boolean ambientAuthoringScopeActive();

    abstract VerifiedEditorAuthoringTransactionHost.NativeBinding authoringNativeBinding();

    abstract EditorAuthoringTransactionCoordinator.Binding authoringParticipationBinding();
}
