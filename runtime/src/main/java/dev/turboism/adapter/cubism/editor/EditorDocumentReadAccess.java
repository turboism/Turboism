package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.bridge.NativeAutoFaceBridge;
import dev.turboism.adapter.cubism.editor.bridge.NativeAutoYureBridge;
import dev.turboism.adapter.cubism.editor.bridge.NativeParameterControllerBridge;
import dev.turboism.adapter.cubism.editor.bridge.NativeRotate3DBridge;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.model.ModelExtensionLifecycleEvents;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.EditorAnimationTimelineAccess;
import dev.turboism.adapter.cubism.editor.timeline.GeneratedEditorTimelineCallSites;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAutoFaceWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAutoYureReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAutoYureWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPhysicsReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRotate3DReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRotate3DWriteSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.AutoYureBinding;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.model.Rotate3D;
import dev.turboism.sdk.cubism.model.Rotate3DBinding;
import dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent;
import dev.turboism.sdk.ui.UserFileHandle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Verified read-only projections of Editor document families: physics settings,
 * animation file contents, and auto-Yure evaluations.
 *
 * <p>Every projection is generation-bound through the shared model guard and
 * fails closed unless the exact verified capability is authorized. Reads never
 * mutate host state.</p>
 */
final class EditorDocumentReadAccess extends EditorDocumentReadSupport implements AutoCloseable {

    private final NativeParameterControllerBridge parameterControllerBridge;
    private volatile GeneratedEditorTimelineCallSites timelineCallSites;
    private volatile boolean closed;

    EditorDocumentReadAccess(final VerifiedMemberResolver resolver, final EditorModelGuard modelGuard) {
        this(resolver, modelGuard, null, null);
    }

    EditorDocumentReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator) {
        this(resolver, modelGuard, authoringCoordinator, null);
    }

    EditorDocumentReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final PhysicsAuthoringRuntime physicsAuthoringRuntime) {
        this(resolver, modelGuard, authoringCoordinator, physicsAuthoringRuntime, null);
    }

    EditorDocumentReadAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                    authoringCoordinator,
            final PhysicsAuthoringRuntime physicsAuthoringRuntime,
            final GeneratedEditorCoreCallSites sharedCoreCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCoreCallSites = sharedCoreCallSites == null;
        this.coreCallSites =
                sharedCoreCallSites != null ? sharedCoreCallSites : GeneratedEditorCoreCallSites.bind(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringCoordinator = authoringCoordinator;
        this.physicsAuthoringRuntime = physicsAuthoringRuntime;
        this.parameterControllerBridge = new NativeParameterControllerBridge(this.resolver);
    }

    private GeneratedEditorTimelineCallSites timelineHandles() {
        if (closed) {
            throw new IllegalStateException("EditorDocumentReadAccess is closed.");
        }
        GeneratedEditorTimelineCallSites current = timelineCallSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("EditorDocumentReadAccess is closed.");
            }
            current = timelineCallSites;
            if (current == null) {
                current = GeneratedEditorTimelineCallSites.bind(resolver);
                timelineCallSites = current;
            }
            return current;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        NativeAutoFaceBridge.clearSessions();
        parameterControllerBridge.close();
        final GeneratedEditorTimelineCallSites currentTimelineCallSites = timelineCallSites;
        timelineCallSites = null;
        if (currentTimelineCallSites != null) {
            currentTimelineCallSites.close();
        }
        if (ownsCoreCallSites && coreCallSites != null) {
            coreCallSites.close();
        }
    }

    void bindPhysicsSettingsLifecycleEvents(
            final dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents events) {
        this.physicsSettingsLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    void bindAnimationResourceLifecycleEvents(final AnimationResourceLifecycleEvents events) {
        this.animationResourceLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    void bindAnimationParameterGroupLifecycleEvents(final AnimationParameterGroupLifecycleEvents events) {
        this.animationParameterGroupLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    void bindModelExtensionLifecycleEvents(final ModelExtensionLifecycleEvents events) {
        this.modelExtensionLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    private interface VetoGuardedAutoYure extends AutoYure, DeferredSemanticLifecycleScope.VetoGuarded {}

    private interface VetoGuardedRotate3D extends Rotate3D, DeferredSemanticLifecycleScope.VetoGuarded {}

    private interface VetoGuardedAutoFace extends AutoFace, DeferredSemanticLifecycleScope.VetoGuarded {}

    void bindParameterControllerLifecycleEvents(
            final dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents events) {
        final dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents nonNull =
                Objects.requireNonNull(events, "events");
        this.parameterControllerLifecycleEvents = nonNull;
        this.parameterControllerBridge.bindLifecycleEvents(nonNull);
    }

    PhysicsSettings physicsSettings(final String identity, final Object source, final Object model) {
        requireAuthorization(
                EditorPhysicsReadSelectorContract.ADAPTER_SLICE_ID,
                EditorPhysicsReadSelectorContract.CAPABILITY_ID,
                EditorPhysicsReadSelectorContract.REQUIRED_ALIASES,
                "Physics settings document access");
        modelGuard.requireCurrent(identity, model);
        final Object settings =
                coreHandles().modelSourcePhysicsSettingsSourceSet().invoke(source);
        requireInstance(
                "cubism.editor-model.physics-settings-source-set.class",
                settings,
                "Editor physics settings are unavailable.");
        final Object gravity = coreHandles().physicsSettingsSourceSetGravity().invoke(settings);
        final Object wind = coreHandles().physicsSettingsSourceSetWind().invoke(settings);
        final Object rawFps = coreHandles().physicsSettingsSourceSetSettingFps().invoke(settings);
        final Object rawSources =
                coreHandles().physicsSettingsSourceSetSources().invoke(settings);
        final Integer fps;
        if (rawFps == null) {
            fps = null;
        } else if (rawFps instanceof Integer value) {
            fps = value;
        } else {
            throw unavailable("Editor physics settings FPS is invalid.");
        }
        final float gravityX = vectorComponent(gravity, "cubism.editor-model.vector2.x", "gravity X");
        final float gravityY = vectorComponent(gravity, "cubism.editor-model.vector2.y", "gravity Y");
        final float windX = vectorComponent(wind, "cubism.editor-model.vector2.x", "wind X");
        final float windY = vectorComponent(wind, "cubism.editor-model.vector2.y", "wind Y");
        final Map<String, ParameterId> paramByGuid = safeParametersByGuid(model);
        final List<PhysicsSettingsSource> sources = list(rawSources, "Editor physics settings sources").stream()
                .map(rawSource -> physicsSource(rawSource, paramByGuid))
                .toList();
        modelGuard.requireCurrent(identity, model);
        return new PhysicsSettings() {
            @Override
            public float gravityX() {
                return gravityX;
            }

            @Override
            public float gravityY() {
                return gravityY;
            }

            @Override
            public float windX() {
                return windX;
            }

            @Override
            public float windY() {
                return windY;
            }

            @Override
            public Integer settingFps() {
                return fps;
            }

            @Override
            public List<PhysicsSettingsSource> sources() {
                return sources;
            }
        };
    }

    AutoYure autoYure(final String identity, final Object source, final Object model) {
        readAutoYureBindings(identity, source, model);
        return new VetoGuardedAutoYure() {
            @Override
            public List<AutoYureBinding> bindings() {
                return readAutoYureBindings(identity, source, model);
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                final BindingSpec checked = Objects.requireNonNull(binding, "binding");
                requireAutoYureWriteAuthorization();
                final String targetId = checked.deformerId().value() + ":"
                        + checked.parameterId().value();
                modelExtensionLifecycleEvents.runVetoedVoidLifecycle(
                        ModelExtensionLifecycleEvent.Operation.APPLY_AUTO_YURE_BINDING,
                        identity,
                        ModelExtensionLifecycleEvent.ExtensionKind.AUTO_YURE,
                        Optional.of(targetId),
                        Optional.of("auto-yure:apply-binding"),
                        () -> NativeAutoYureBridge.applyBinding(
                                resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, checked));
            }

            @Override
            public void removeBinding(final DeformerId deformerId, final ParameterId parameterId) {
                final DeformerId checkedDeformer = Objects.requireNonNull(deformerId, "deformerId");
                final ParameterId checkedParameter = Objects.requireNonNull(parameterId, "parameterId");
                requireAutoYureWriteAuthorization();
                final String targetId = checkedDeformer.value() + ":" + checkedParameter.value();
                modelExtensionLifecycleEvents.runVetoedVoidLifecycle(
                        ModelExtensionLifecycleEvent.Operation.REMOVE_AUTO_YURE_BINDING,
                        identity,
                        ModelExtensionLifecycleEvent.ExtensionKind.AUTO_YURE,
                        Optional.of(targetId),
                        Optional.of("auto-yure:remove-binding"),
                        () -> NativeAutoYureBridge.removeBinding(
                                resolver,
                                modelGuard,
                                physicsAuthoringRuntime,
                                identity,
                                source,
                                model,
                                checkedDeformer,
                                checkedParameter));
            }
        };
    }

    List<AutoYureBinding> readAutoYureBindings(final String identity, final Object source, final Object model) {
        requireAuthorization(
                EditorAutoYureReadSelectorContract.ADAPTER_SLICE_ID,
                EditorAutoYureReadSelectorContract.CAPABILITY_ID,
                EditorAutoYureReadSelectorContract.REQUIRED_ALIASES,
                "Auto-Yure evaluation access");
        modelGuard.requireCurrent(identity, model);
        final Map<String, ParameterId> parametersByGuid = parametersByGuid(model);
        final List<AutoYureBinding> bindings = new ArrayList<>();
        for (Object deformerSource :
                list(coreHandles().modelSourceAllDeformers().invoke(source), "Editor Deformer sources")) {
            if (!coreHandles().warpSourceClass().isInstance(deformerSource)) {
                continue;
            }
            final Object extension = extension(deformerSource);
            if (extension == null) {
                continue;
            }
            final Object rawMap =
                    coreHandles().autoYureConfigExtensionParamToConfigMap().invoke(extension);
            if (!(rawMap instanceof Map<?, ?> configMap)) {
                throw unavailable("Editor auto-Yure configuration map is invalid.");
            }
            final String deformerId = deformerId(deformerSource);
            for (Map.Entry<?, ?> entry : configMap.entrySet()) {
                final String guid = guidValue(entry.getKey(), "Editor auto-Yure parameter GUID");
                final ParameterId parameterId = parametersByGuid.get(guid);
                if (parameterId == null) {
                    throw unavailable("Editor auto-Yure parameter GUID has no model parameter: " + guid);
                }
                final Object config = entry.getValue();
                requireInstance(
                        "cubism.editor-model.auto-yure-config.class",
                        config,
                        "Editor auto-Yure configuration is invalid.");
                final AutoYureConfig projectedConfig = yureConfig(config);
                bindings.add(new SimpleAutoYureBinding(new DeformerId(deformerId), parameterId, projectedConfig));
            }
        }
        final List<AutoYureBinding> projectedBindings = List.copyOf(bindings);
        modelGuard.requireCurrent(identity, model);
        return projectedBindings;
    }

    private void requireAutoYureWriteAuthorization() {
        requireAuthorization(
                EditorAutoYureWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorAutoYureWriteSelectorContract.CAPABILITY_ID,
                EditorAutoYureWriteSelectorContract.REQUIRED_ALIASES,
                "Auto-Yure authoring");
    }

    private void requireRotate3DWriteAuthorization() {
        requireAuthorization(
                EditorRotate3DWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorRotate3DWriteSelectorContract.CAPABILITY_ID,
                EditorRotate3DWriteSelectorContract.REQUIRED_ALIASES,
                "3D Rotation authoring");
    }

    private void requireAutoFaceWriteAuthorization(final String label) {
        requireAuthorization(
                EditorAutoFaceWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorAutoFaceWriteSelectorContract.CAPABILITY_ID,
                EditorAutoFaceWriteSelectorContract.REQUIRED_ALIASES,
                label);
    }

    Rotate3D rotate3d(final String identity, final Object source, final Object model) {
        readRotate3DBindings(identity, source, model);
        return new VetoGuardedRotate3D() {
            @Override
            public List<Rotate3DBinding> bindings() {
                return readRotate3DBindings(identity, source, model);
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                final BindingSpec checked = Objects.requireNonNull(binding, "binding");
                requireRotate3DWriteAuthorization();
                modelExtensionLifecycleEvents.runVetoedVoidLifecycle(
                        ModelExtensionLifecycleEvent.Operation.APPLY_ROTATE3D_BINDING,
                        identity,
                        ModelExtensionLifecycleEvent.ExtensionKind.ROTATE_3D,
                        Optional.of(checked.targetId()),
                        Optional.of("rotate-3d:apply-binding"),
                        () -> NativeRotate3DBridge.applyBinding(
                                resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, checked));
            }

            @Override
            public void removeBinding(final String targetId) {
                final String checkedTarget = Objects.requireNonNull(targetId, "targetId");
                requireRotate3DWriteAuthorization();
                modelExtensionLifecycleEvents.runVetoedVoidLifecycle(
                        ModelExtensionLifecycleEvent.Operation.REMOVE_ROTATE3D_BINDING,
                        identity,
                        ModelExtensionLifecycleEvent.ExtensionKind.ROTATE_3D,
                        Optional.of(checkedTarget),
                        Optional.of("rotate-3d:remove-binding"),
                        () -> NativeRotate3DBridge.removeBinding(
                                resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, checkedTarget));
            }
        };
    }

    List<Rotate3DBinding> readRotate3DBindings(final String identity, final Object source, final Object model) {
        requireAuthorization(
                EditorRotate3DReadSelectorContract.ADAPTER_SLICE_ID,
                EditorRotate3DReadSelectorContract.CAPABILITY_ID,
                EditorRotate3DReadSelectorContract.REQUIRED_ALIASES,
                "3D Rotation evaluation access");
        modelGuard.requireCurrent(identity, model);
        final List<Rotate3DBinding> bindings = NativeRotate3DBridge.readBindings(resolver, source, model);
        modelGuard.requireCurrent(identity, model);
        return bindings;
    }

    ParameterControllers parameterControllers(final String identity, final Object source, final Object model) {
        readParameterControllers(identity, source, model);
        return new VetoGuardedParameterControllers() {
            @Override
            public List<ParameterControllerMarker> controllers() {
                return readParameterControllers(identity, source, model);
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ParameterControllerPoint> points() {
                requireAuthorization(
                        EditorParameterControllerReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller point inspection");
                modelGuard.requireCurrent(identity, model);
                final List<dev.turboism.sdk.cubism.model.ParameterControllerPoint> result =
                        parameterControllerBridge.listPoints(source);
                modelGuard.requireCurrent(identity, model);
                return result;
            }

            @Override
            public String upsertPoint(final PointSpec spec) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller point authoring");
                return parameterControllerBridge.upsertPoint(
                        modelGuard, physicsAuthoringRuntime, identity, source, model, spec);
            }

            @Override
            public void movePoint(final String pointGuid, final PointPosition position) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller point authoring");
                parameterControllerBridge.movePoint(
                        modelGuard, physicsAuthoringRuntime, identity, source, model, pointGuid, position);
            }

            @Override
            public void removePoint(final String pointGuid) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller point authoring");
                parameterControllerBridge.removePoint(
                        modelGuard, physicsAuthoringRuntime, identity, source, model, pointGuid);
            }

            @Override
            public void upsertController(final ControllerSpec spec) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller authoring");
                parameterControllerBridge.upsertController(
                        modelGuard, physicsAuthoringRuntime, identity, source, model, spec);
            }

            @Override
            public void removeController(final String controllerGuid) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller authoring");
                parameterControllerBridge.removeController(
                        modelGuard, physicsAuthoringRuntime, identity, source, model, controllerGuid);
            }

            @Override
            public String exportJson() {
                requireAuthorization(
                        EditorParameterControllerReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller export");
                modelGuard.requireCurrent(identity, model);
                final String json = parameterControllerBridge.exportJson(source);
                modelGuard.requireCurrent(identity, model);
                return json;
            }

            @Override
            public void importJson(final String json) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller import");
                parameterControllerBridge.importJson(
                        modelGuard, physicsAuthoringRuntime, identity, source, model, json);
            }

            @Override
            public String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller line conversion");
                return parameterControllerBridge.convertToLineController(
                        modelGuard,
                        physicsAuthoringRuntime,
                        identity,
                        source,
                        model,
                        startControllerGuid,
                        endControllerGuid);
            }

            @Override
            public List<String> splitLineController(final String lineControllerGuid) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller line splitting");
                return parameterControllerBridge.splitLineController(
                        modelGuard, physicsAuthoringRuntime, identity, source, model, lineControllerGuid);
            }

            @Override
            public String reverseLineControllerDirection(final String lineControllerGuid) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller line direction reversal");
                return parameterControllerBridge.reverseLineControllerDirection(
                        modelGuard, physicsAuthoringRuntime, identity, source, model, lineControllerGuid);
            }

            @Override
            public List<CalculationOrderEntry> calculationOrder() {
                requireAuthorization(
                        EditorParameterControllerReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller calculation order read");
                modelGuard.requireCurrent(identity, model);
                final List<CalculationOrderEntry> entries = parameterControllerBridge.calculationOrder(source);
                modelGuard.requireCurrent(identity, model);
                return entries;
            }

            @Override
            public void setCalculationOrder(final List<CalculationOrderUpdate> order) {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller calculation order authoring");
                parameterControllerBridge.setCalculationOrder(
                        modelGuard, physicsAuthoringRuntime, identity, source, model, order);
            }

            @Override
            public PreviewBakeResult bake() {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller bake");
                return parameterControllerBridge.bake(
                        modelGuard, authoringCoordinator, physicsAuthoringRuntime, identity, source, model);
            }

            @Override
            public PreviewBakeResult bake(final Collection<String> headControllerGuids) {
                Objects.requireNonNull(headControllerGuids, "headControllerGuids");
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller bake");
                return parameterControllerBridge.bake(
                        modelGuard,
                        authoringCoordinator,
                        physicsAuthoringRuntime,
                        identity,
                        source,
                        model,
                        headControllerGuids);
            }

            @Override
            @Deprecated
            public PreviewBakeResult previewBake() {
                return bake();
            }

            @Override
            public boolean hasPreviewCacheForFrame(final int frame) {
                requireAuthorization(
                        EditorParameterControllerReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller preview cache read");
                modelGuard.requireCurrent(identity, model);
                final boolean cached = parameterControllerBridge.hasPreviewCacheForFrame(source, frame);
                modelGuard.requireCurrent(identity, model);
                return cached;
            }

            @Override
            public int countPreviewCachedFrames(final int startFrame, final int endFrame) {
                requireAuthorization(
                        EditorParameterControllerReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller preview cache read");
                modelGuard.requireCurrent(identity, model);
                final int count = parameterControllerBridge.countPreviewCachedFrames(source, startFrame, endFrame);
                modelGuard.requireCurrent(identity, model);
                return count;
            }

            @Override
            public boolean refreshPreviewCache() {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller preview cache refresh");
                return parameterControllerBridge.refreshPreviewCache(modelGuard, identity, source, model);
            }

            @Override
            public void clearPreviewCache() {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller preview cache invalidation");
                parameterControllerBridge.clearPreviewCache(modelGuard, identity, source, model);
            }
        };
    }

    List<ParameterControllerMarker> readParameterControllers(
            final String identity, final Object source, final Object model) {
        requireAuthorization(
                EditorParameterControllerReadSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES,
                "Parameter Controller read access");
        modelGuard.requireCurrent(identity, model);
        final List<ParameterControllerMarker> markers = parameterControllerBridge.listControllers(source);
        modelGuard.requireCurrent(identity, model);
        return markers;
    }

    AutoFace autoFace(final String identity, final Object source, final Object model) {
        modelGuard.requireCurrent(identity, model);
        return new VetoGuardedAutoFace() {
            @Override
            public AutoFaceModelStatus modelStatus() {
                modelGuard.requireCurrent(identity, model);
                return NativeAutoFaceBridge.modelStatus();
            }

            @Override
            public void generateDeformers(final AutoFaceDeformerRequest request) {
                final AutoFaceDeformerRequest checked = Objects.requireNonNull(request, "request");
                requireAutoFaceWriteAuthorization("Auto Facial Motion authoring");
                modelExtensionLifecycleEvents.runVetoedVoidLifecycle(
                        ModelExtensionLifecycleEvent.Operation.GENERATE_AUTO_FACE_DEFORMERS,
                        identity,
                        ModelExtensionLifecycleEvent.ExtensionKind.AUTO_FACE,
                        Optional.empty(),
                        Optional.of("auto-face:generate-deformers"),
                        () -> NativeAutoFaceBridge.generateDeformers(
                                resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, checked));
            }

            @Override
            public void generateMotion(final AutoFaceMotionRequest request) {
                final AutoFaceMotionRequest checked = Objects.requireNonNull(request, "request");
                requireAutoFaceWriteAuthorization("Auto Facial Motion authoring");
                modelExtensionLifecycleEvents.runVetoedVoidLifecycle(
                        ModelExtensionLifecycleEvent.Operation.GENERATE_AUTO_FACE_MOTION,
                        identity,
                        ModelExtensionLifecycleEvent.ExtensionKind.AUTO_FACE,
                        Optional.empty(),
                        Optional.of("auto-face:generate-motion"),
                        () -> NativeAutoFaceBridge.generateMotion(
                                resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, checked));
            }

            @Override
            public AutoFace.MotionSliderState motionSliders() {
                requireAutoFaceWriteAuthorization("Auto Facial Motion sliders");
                return NativeAutoFaceBridge.motionSliders(resolver, modelGuard, identity, model);
            }

            @Override
            public AutoFace.MotionSliderState adjustMotionSliders(
                    final AutoFace.MotionSliderAdjustmentRequest request) {
                final AutoFace.MotionSliderAdjustmentRequest checked = Objects.requireNonNull(request, "request");
                requireAutoFaceWriteAuthorization("Auto Facial Motion slider adjustment");
                return modelExtensionLifecycleEvents.runVetoedLifecycle(
                        ModelExtensionLifecycleEvent.Operation.ADJUST_AUTO_FACE_MOTION_SLIDERS,
                        identity,
                        ModelExtensionLifecycleEvent.ExtensionKind.AUTO_FACE,
                        Optional.empty(),
                        Optional.of("auto-face:adjust-motion-sliders"),
                        () -> NativeAutoFaceBridge.adjustMotionSliders(
                                resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, checked),
                        Objects::nonNull);
            }
        };
    }

    List<AnimationDocument> animationDocuments(final String identity, final Object source, final Object model) {
        requireAuthorization(
                EditorAnimationReadSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationReadSelectorContract.CAPABILITY_ID,
                EditorAnimationReadSelectorContract.REQUIRED_ALIASES,
                "Animation document access");
        modelGuard.requireCurrent(identity, model);
        final Object app = coreHandles().appControllerInstance().invokeStatic();
        final Object document = app == null
                ? null
                : coreHandles().appControllerCurrentDocument().invoke(app);
        if (!coreHandles().modelingDocumentClass().isInstance(document)) {
            throw unavailable("The active Cubism document is not a modeling document.");
        }
        modelGuard.requireCurrent(identity, model);
        final Object project = coreHandles().appControllerCurrentProject().invoke(app);
        requireInstance("cubism.editor-model.project.class", project, "Editor current project is invalid.");
        final Object rawModelGuid = coreHandles().modelSourceGuid().invoke(source);
        final String modelGuid =
                rawModelGuid == null ? null : text(coreHandles().guidValue().invoke(rawModelGuid), "Editor model guid");
        final java.io.File modelFile =
                normalizedFile(coreHandles().fileContentFile().invoke(document));
        final boolean timelineAuthorized = resolver.authorizesFeature(
                EditorAnimationTimelineReadSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID,
                EditorAnimationTimelineReadSelectorContract.REQUIRED_ALIASES);
        final EditorAnimationTimelineAccess timelineAccess = timelineAuthorized
                ? dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents.bindTimelineAccess(
                        new EditorAnimationTimelineAccess(
                                resolver,
                                modelGuard,
                                identity,
                                model,
                                authoringCoordinator,
                                physicsAuthoringRuntime,
                                animationResourceLifecycleEvents,
                                animationParameterGroupLifecycleEvents,
                                this::timelineHandles),
                        parameterControllerLifecycleEvents)
                : null;
        final List<AnimationDocument> documents = new ArrayList<>();
        for (Object content : list(coreHandles().projectChildren().invoke(project), "Editor project entries")) {
            if (!coreHandles().animationFileContentClass().isInstance(content)) {
                continue;
            }
            final Object animation =
                    coreHandles().animationFileContentAnimation().invoke(content);
            requireInstance(
                    "cubism.editor-model.animation.class", animation, "Editor animation file content is invalid.");
            if (!linksModel(animation, source, modelGuid, modelFile)) {
                continue;
            }
            final String animationName = text(coreHandles().animationName().invoke(animation), "Editor animation name");
            final Object rawScenes = coreHandles().animationScenes().invoke(animation);
            final List<?> scenes = list(rawScenes, "Editor animation scenes");
            final Object currentScene = coreHandles().animationCurrentScene().invoke(animation);
            final Optional<String> currentName =
                    currentScene == null ? Optional.empty() : Optional.of(sceneName(currentScene));
            final List<String> sceneNames = scenes.stream()
                    .map(EditorDocumentReadAccess.this::sceneName)
                    .toList();
            if (currentName.isPresent() && !sceneNames.contains(currentName.orElseThrow())) {
                throw unavailable("Editor current animation scene is absent from the scene list.");
            }
            final List<AnimationScene> projectedScenes =
                    timelineAccess == null ? null : timelineAccess.scenes(scenes, content);
            documents.add(new VetoGuardedAnimationDocument() {
                @Override
                public boolean isVetoGuarded() {
                    return timelineAccess != null;
                }

                @Override
                public String animationName() {
                    return animationName;
                }

                @Override
                public int sceneCount() {
                    return sceneNames.size();
                }

                @Override
                public Optional<String> currentSceneName() {
                    return currentName;
                }

                @Override
                public List<String> sceneNames() {
                    return sceneNames;
                }

                @Override
                public List<AnimationScene> scenes() {
                    if (projectedScenes == null) {
                        throw new UnsupportedOperationException(
                                "Animation scene timelines are unavailable without exact verified host evidence.");
                    }
                    return projectedScenes;
                }

                @Override
                public AnimationScene createScene(final String name) {
                    if (timelineAccess == null) {
                        return VetoGuardedAnimationDocument.super.createScene(name);
                    }
                    return timelineAccess.createScene(content, animation, name);
                }

                @Override
                public AnimationScene duplicateScene(final String sceneGuid, final String newName) {
                    if (timelineAccess == null) {
                        return VetoGuardedAnimationDocument.super.duplicateScene(sceneGuid, newName);
                    }
                    return timelineAccess.duplicateScene(content, animation, sceneGuid, newName);
                }

                @Override
                public void reorderScene(final String sceneGuid, final int targetIndex) {
                    if (timelineAccess == null) {
                        VetoGuardedAnimationDocument.super.reorderScene(sceneGuid, targetIndex);
                        return;
                    }
                    timelineAccess.reorderScene(content, animation, sceneGuid, targetIndex);
                }

                @Override
                public void deleteScene(final String sceneGuid) {
                    if (timelineAccess == null) {
                        VetoGuardedAnimationDocument.super.deleteScene(sceneGuid);
                        return;
                    }
                    timelineAccess.deleteScene(content, animation, sceneGuid);
                }

                @Override
                public AnimationResourceTree resources() {
                    if (timelineAccess == null) {
                        return VetoGuardedAnimationDocument.super.resources();
                    }
                    return timelineAccess.resources(animation);
                }

                @Override
                public AnimationResourceEntry renameResource(final String resourceGuid, final String newName) {
                    if (timelineAccess == null) {
                        return VetoGuardedAnimationDocument.super.renameResource(resourceGuid, newName);
                    }
                    return timelineAccess.renameResource(content, animation, resourceGuid, newName);
                }

                @Override
                public AnimationResourceEntry relinkResource(final String resourceGuid, final UserFileHandle file) {
                    if (timelineAccess == null) {
                        return VetoGuardedAnimationDocument.super.relinkResource(resourceGuid, file);
                    }
                    return timelineAccess.relinkResource(content, animation, resourceGuid, file);
                }

                @Override
                public AnimationResourceGroup createResourceGroup(
                        final String parentGroupGuid, final String name, final int index) {
                    if (timelineAccess == null) {
                        return VetoGuardedAnimationDocument.super.createResourceGroup(parentGroupGuid, name, index);
                    }
                    return timelineAccess.createResourceGroup(content, animation, parentGroupGuid, name, index);
                }

                @Override
                public AnimationResourceGroup renameResourceGroup(final String groupGuid, final String newName) {
                    if (timelineAccess == null) {
                        return VetoGuardedAnimationDocument.super.renameResourceGroup(groupGuid, newName);
                    }
                    return timelineAccess.renameResourceGroup(content, animation, groupGuid, newName);
                }

                @Override
                public void moveResourceEntry(final String entryGuid, final String targetGroupGuid, final int index) {
                    if (timelineAccess == null) {
                        VetoGuardedAnimationDocument.super.moveResourceEntry(entryGuid, targetGroupGuid, index);
                        return;
                    }
                    timelineAccess.moveResourceEntry(content, animation, entryGuid, targetGroupGuid, index);
                }

                @Override
                public void removeResourceGroup(final String groupGuid) {
                    if (timelineAccess == null) {
                        VetoGuardedAnimationDocument.super.removeResourceGroup(groupGuid);
                        return;
                    }
                    timelineAccess.removeResourceGroup(content, animation, groupGuid);
                }

                @Override
                public AnimationTargetVersion targetVersion() {
                    if (timelineAccess == null) {
                        return VetoGuardedAnimationDocument.super.targetVersion();
                    }
                    return timelineAccess.targetVersion(animation);
                }

                @Override
                public void setTargetVersion(final AnimationTargetVersion targetVersion) {
                    if (timelineAccess == null) {
                        VetoGuardedAnimationDocument.super.setTargetVersion(targetVersion);
                        return;
                    }
                    timelineAccess.setTargetVersion(content, animation, targetVersion);
                }

                @Override
                public boolean smoothCurveLegacyMode() {
                    if (timelineAccess == null) {
                        return VetoGuardedAnimationDocument.super.smoothCurveLegacyMode();
                    }
                    return timelineAccess.smoothCurveLegacyMode(animation);
                }

                @Override
                public void setSmoothCurveLegacyMode(final boolean smoothCurveLegacyMode) {
                    if (timelineAccess == null) {
                        VetoGuardedAnimationDocument.super.setSmoothCurveLegacyMode(smoothCurveLegacyMode);
                        return;
                    }
                    timelineAccess.setSmoothCurveLegacyMode(content, animation, smoothCurveLegacyMode);
                }
            });
        }
        final List<AnimationDocument> projectedDocuments = List.copyOf(documents);
        modelGuard.requireCurrent(identity, model);
        return projectedDocuments;
    }

    void replacePhysicsSettings(
            final String identity,
            final Object source,
            final Object model,
            final PhysicsSettings.DocumentSpec document) {
        requireAuthorization(
                EditorPhysicsReadSelectorContract.ADAPTER_SLICE_ID,
                EditorPhysicsReadSelectorContract.WRITE_CAPABILITY_ID,
                EditorPhysicsReadSelectorContract.WRITE_REQUIRED_ALIASES,
                "Physics settings document editing");
        NativePhysicsBridge.replace(
                resolver,
                modelGuard,
                physicsAuthoringRuntime,
                identity,
                source,
                model,
                document,
                physicsSettingsLifecycleEvents);
    }

    private interface VetoGuardedAnimationDocument
            extends AnimationDocument, dev.turboism.core.event.DeferredSemanticLifecycleScope.ConditionalVetoGuarded {}

    private interface VetoGuardedParameterControllers
            extends ParameterControllers, dev.turboism.core.event.DeferredSemanticLifecycleScope.VetoGuarded {}
}
