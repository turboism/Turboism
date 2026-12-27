package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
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
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import dev.turboism.sdk.ui.UserFileHandle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
final class EditorDocumentReadAccess implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final EditorModelGuard modelGuard;
    private final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
            authoringCoordinator;
    private final PhysicsAuthoringRuntime physicsAuthoringRuntime;
    private final NativeParameterControllerBridge parameterControllerBridge;
    private volatile EditorTimelineCallSites timelineCallSites;
    private volatile boolean closed;
    private volatile dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents
            physicsSettingsLifecycleEvents =
                    new dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents();
    private volatile AnimationResourceLifecycleEvents animationResourceLifecycleEvents =
            new AnimationResourceLifecycleEvents();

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
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringCoordinator = authoringCoordinator;
        this.physicsAuthoringRuntime = physicsAuthoringRuntime;
        this.parameterControllerBridge = new NativeParameterControllerBridge(this.resolver);
    }

    private EditorTimelineCallSites timelineHandles() {
        if (closed) {
            throw new IllegalStateException("EditorDocumentReadAccess is closed.");
        }
        EditorTimelineCallSites current = timelineCallSites;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("EditorDocumentReadAccess is closed.");
            }
            current = timelineCallSites;
            if (current == null) {
                current = EditorTimelineCallSites.bind(resolver);
                timelineCallSites = current;
            }
            return current;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        parameterControllerBridge.close();
        final EditorTimelineCallSites currentTimelineCallSites = timelineCallSites;
        timelineCallSites = null;
        if (currentTimelineCallSites != null) {
            currentTimelineCallSites.close();
        }
    }

    void bindPhysicsSettingsLifecycleEvents(
            final dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents events) {
        this.physicsSettingsLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    void bindAnimationResourceLifecycleEvents(final AnimationResourceLifecycleEvents events) {
        this.animationResourceLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    PhysicsSettings physicsSettings(final String identity, final Object source, final Object model) {
        requireAuthorization(
                EditorPhysicsReadSelectorContract.ADAPTER_SLICE_ID,
                EditorPhysicsReadSelectorContract.CAPABILITY_ID,
                EditorPhysicsReadSelectorContract.REQUIRED_ALIASES,
                "Physics settings document access");
        modelGuard.requireCurrent(identity, model);
        final Object settings = resolver.invoke("cubism.editor-model.model-source.physics-settings-source-set", source);
        requireInstance(
                "cubism.editor-model.physics-settings-source-set.class",
                settings,
                "Editor physics settings are unavailable.");
        final Object gravity = resolver.invoke("cubism.editor-model.physics-settings-source-set.gravity", settings);
        final Object wind = resolver.invoke("cubism.editor-model.physics-settings-source-set.wind", settings);
        final Object rawFps = resolver.invoke("cubism.editor-model.physics-settings-source-set.setting-fps", settings);
        final Object rawSources = resolver.invoke("cubism.editor-model.physics-settings-source-set.sources", settings);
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
        return new AutoYure() {
            @Override
            public List<AutoYureBinding> bindings() {
                return readAutoYureBindings(identity, source, model);
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                applyAutoYureBinding(identity, source, model, binding);
            }

            @Override
            public void removeBinding(final DeformerId deformerId, final ParameterId parameterId) {
                removeAutoYureBinding(identity, source, model, deformerId, parameterId);
            }
        };
    }

    private List<AutoYureBinding> readAutoYureBindings(final String identity, final Object source, final Object model) {
        requireAuthorization(
                EditorAutoYureReadSelectorContract.ADAPTER_SLICE_ID,
                EditorAutoYureReadSelectorContract.CAPABILITY_ID,
                EditorAutoYureReadSelectorContract.REQUIRED_ALIASES,
                "Auto-Yure evaluation access");
        modelGuard.requireCurrent(identity, model);
        final Map<String, ParameterId> parametersByGuid = parametersByGuid(model);
        final List<AutoYureBinding> bindings = new ArrayList<>();
        for (Object deformerSource : list(
                resolver.invoke("cubism.editor-model.model-source.all-deformers", source), "Editor Deformer sources")) {
            if (!resolver.isInstance("cubism.editor-model.warp-source.class", deformerSource)) {
                continue;
            }
            final Object extension = extension(deformerSource);
            if (extension == null) {
                continue;
            }
            final Object rawMap =
                    resolver.invoke("cubism.editor-model.auto-yure-config-extension.param-to-config-map", extension);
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

    private void applyAutoYureBinding(
            final String identity, final Object source, final Object model, final AutoYure.BindingSpec binding) {
        requireAuthorization(
                EditorAutoYureWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorAutoYureWriteSelectorContract.CAPABILITY_ID,
                EditorAutoYureWriteSelectorContract.REQUIRED_ALIASES,
                "Auto-Yure authoring");
        NativeAutoYureBridge.applyBinding(
                resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, binding);
    }

    private void removeAutoYureBinding(
            final String identity,
            final Object source,
            final Object model,
            final DeformerId deformerId,
            final ParameterId parameterId) {
        requireAuthorization(
                EditorAutoYureWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorAutoYureWriteSelectorContract.CAPABILITY_ID,
                EditorAutoYureWriteSelectorContract.REQUIRED_ALIASES,
                "Auto-Yure authoring");
        NativeAutoYureBridge.removeBinding(
                resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, deformerId, parameterId);
    }

    Rotate3D rotate3d(final String identity, final Object source, final Object model) {
        readRotate3DBindings(identity, source, model);
        return new Rotate3D() {
            @Override
            public List<Rotate3DBinding> bindings() {
                return readRotate3DBindings(identity, source, model);
            }

            @Override
            public void applyBinding(final BindingSpec binding) {
                requireAuthorization(
                        EditorRotate3DWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorRotate3DWriteSelectorContract.CAPABILITY_ID,
                        EditorRotate3DWriteSelectorContract.REQUIRED_ALIASES,
                        "3D Rotation authoring");
                NativeRotate3DBridge.applyBinding(
                        resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, binding);
            }

            @Override
            public void removeBinding(final String targetId) {
                requireAuthorization(
                        EditorRotate3DWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorRotate3DWriteSelectorContract.CAPABILITY_ID,
                        EditorRotate3DWriteSelectorContract.REQUIRED_ALIASES,
                        "3D Rotation authoring");
                NativeRotate3DBridge.removeBinding(
                        resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, targetId);
            }
        };
    }

    private List<Rotate3DBinding> readRotate3DBindings(final String identity, final Object source, final Object model) {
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
        return new ParameterControllers() {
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
            public PreviewBakeResult previewBake() {
                requireAuthorization(
                        EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES,
                        "Parameter Controller preview bake");
                return parameterControllerBridge.previewBake(
                        modelGuard, authoringCoordinator, physicsAuthoringRuntime, identity, source, model);
            }
        };
    }

    private List<ParameterControllerMarker> readParameterControllers(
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
        return new AutoFace() {
            @Override
            public AutoFaceModelStatus modelStatus() {
                modelGuard.requireCurrent(identity, model);
                return NativeAutoFaceBridge.modelStatus();
            }

            @Override
            public void generateDeformers(final AutoFaceDeformerRequest request) {
                requireAuthorization(
                        EditorAutoFaceWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorAutoFaceWriteSelectorContract.CAPABILITY_ID,
                        EditorAutoFaceWriteSelectorContract.REQUIRED_ALIASES,
                        "Auto Facial Motion authoring");
                NativeAutoFaceBridge.generateDeformers(
                        resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, request);
            }

            @Override
            public void generateMotion(final AutoFaceMotionRequest request) {
                requireAuthorization(
                        EditorAutoFaceWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorAutoFaceWriteSelectorContract.CAPABILITY_ID,
                        EditorAutoFaceWriteSelectorContract.REQUIRED_ALIASES,
                        "Auto Facial Motion authoring");
                NativeAutoFaceBridge.generateMotion(
                        resolver, modelGuard, physicsAuthoringRuntime, identity, source, model, request);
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
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object document =
                app == null ? null : resolver.invoke("cubism.editor-model.app-controller.current-document", app);
        if (!resolver.isInstance("cubism.editor-model.modeling-document.class", document)) {
            throw unavailable("The active Cubism document is not a modeling document.");
        }
        modelGuard.requireCurrent(identity, model);
        final Object project = resolver.invoke("cubism.editor-model.app-controller.current-project", app);
        requireInstance("cubism.editor-model.project.class", project, "Editor current project is invalid.");
        final Object rawModelGuid = resolver.invoke("cubism.editor-model.model-source.guid", source);
        final String modelGuid = rawModelGuid == null
                ? null
                : text(resolver.invoke("cubism.editor-model.guid.value", rawModelGuid), "Editor model guid");
        final java.io.File modelFile =
                normalizedFile(resolver.invoke("cubism.editor-model.file-content.file", document));
        final boolean timelineAuthorized = resolver.authorizesFeature(
                EditorAnimationTimelineReadSelectorContract.ADAPTER_SLICE_ID,
                EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID,
                EditorAnimationTimelineReadSelectorContract.REQUIRED_ALIASES);
        final EditorAnimationTimelineAccess timelineAccess = timelineAuthorized
                ? new EditorAnimationTimelineAccess(
                        resolver,
                        modelGuard,
                        identity,
                        model,
                        authoringCoordinator,
                        physicsAuthoringRuntime,
                        animationResourceLifecycleEvents,
                        this::timelineHandles)
                : null;
        final List<AnimationDocument> documents = new ArrayList<>();
        for (Object content :
                list(resolver.invoke("cubism.editor-model.project.children", project), "Editor project entries")) {
            if (!resolver.isInstance("cubism.editor-model.animation-file-content.class", content)) {
                continue;
            }
            final Object animation = resolver.invoke("cubism.editor-model.animation-file-content.animation", content);
            requireInstance(
                    "cubism.editor-model.animation.class", animation, "Editor animation file content is invalid.");
            if (!linksModel(animation, source, modelGuid, modelFile)) {
                continue;
            }
            final String animationName =
                    text(resolver.invoke("cubism.editor-model.animation.name", animation), "Editor animation name");
            final Object rawScenes = resolver.invoke("cubism.editor-model.animation.scenes", animation);
            final List<?> scenes = list(rawScenes, "Editor animation scenes");
            final Object currentScene = resolver.invoke("cubism.editor-model.animation.current-scene", animation);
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
            documents.add(new AnimationDocument() {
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
                        return AnimationDocument.super.createScene(name);
                    }
                    return timelineAccess.createScene(content, animation, name);
                }

                @Override
                public AnimationScene duplicateScene(final String sceneGuid, final String newName) {
                    if (timelineAccess == null) {
                        return AnimationDocument.super.duplicateScene(sceneGuid, newName);
                    }
                    return timelineAccess.duplicateScene(content, animation, sceneGuid, newName);
                }

                @Override
                public void reorderScene(final String sceneGuid, final int targetIndex) {
                    if (timelineAccess == null) {
                        AnimationDocument.super.reorderScene(sceneGuid, targetIndex);
                        return;
                    }
                    timelineAccess.reorderScene(content, animation, sceneGuid, targetIndex);
                }

                @Override
                public void deleteScene(final String sceneGuid) {
                    if (timelineAccess == null) {
                        AnimationDocument.super.deleteScene(sceneGuid);
                        return;
                    }
                    timelineAccess.deleteScene(content, animation, sceneGuid);
                }

                @Override
                public AnimationResourceTree resources() {
                    if (timelineAccess == null) {
                        return AnimationDocument.super.resources();
                    }
                    return timelineAccess.resources(animation);
                }

                @Override
                public AnimationResourceEntry renameResource(final String resourceGuid, final String newName) {
                    if (timelineAccess == null) {
                        return AnimationDocument.super.renameResource(resourceGuid, newName);
                    }
                    return timelineAccess.renameResource(content, animation, resourceGuid, newName);
                }

                @Override
                public AnimationResourceEntry relinkResource(final String resourceGuid, final UserFileHandle file) {
                    if (timelineAccess == null) {
                        return AnimationDocument.super.relinkResource(resourceGuid, file);
                    }
                    return timelineAccess.relinkResource(content, animation, resourceGuid, file);
                }

                @Override
                public AnimationResourceGroup createResourceGroup(
                        final String parentGroupGuid, final String name, final int index) {
                    if (timelineAccess == null) {
                        return AnimationDocument.super.createResourceGroup(parentGroupGuid, name, index);
                    }
                    return timelineAccess.createResourceGroup(content, animation, parentGroupGuid, name, index);
                }

                @Override
                public AnimationResourceGroup renameResourceGroup(final String groupGuid, final String newName) {
                    if (timelineAccess == null) {
                        return AnimationDocument.super.renameResourceGroup(groupGuid, newName);
                    }
                    return timelineAccess.renameResourceGroup(content, animation, groupGuid, newName);
                }

                @Override
                public void moveResourceEntry(final String entryGuid, final String targetGroupGuid, final int index) {
                    if (timelineAccess == null) {
                        AnimationDocument.super.moveResourceEntry(entryGuid, targetGroupGuid, index);
                        return;
                    }
                    timelineAccess.moveResourceEntry(content, animation, entryGuid, targetGroupGuid, index);
                }

                @Override
                public void removeResourceGroup(final String groupGuid) {
                    if (timelineAccess == null) {
                        AnimationDocument.super.removeResourceGroup(groupGuid);
                        return;
                    }
                    timelineAccess.removeResourceGroup(content, animation, groupGuid);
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

    private Map<String, ParameterId> safeParametersByGuid(final Object model) {
        try {
            return parametersByGuid(model);
        } catch (RuntimeException unavailable) {
            return Map.of();
        }
    }

    private PhysicsSettingsSource physicsSource(final Object rawSource, final Map<String, ParameterId> paramByGuid) {
        requireInstance(
                "cubism.editor-model.physics-settings-source.class",
                rawSource,
                "Editor physics settings source is invalid.");
        final Object rawId = resolver.invoke("cubism.editor-model.physics-settings-source.id", rawSource);
        final String id =
                text(resolver.invoke("cubism.editor-model.id.value", rawId), "Editor physics settings source id");
        final String name = text(
                resolver.invoke("cubism.editor-model.physics-settings-source.name", rawSource),
                "Editor physics settings source name");
        final float totalAngle = number(
                resolver.invoke("cubism.editor-model.physics-settings-source.total-angle", rawSource),
                "Editor physics settings total angle");
        final int inputCount = list(
                        resolver.invoke("cubism.editor-model.physics-settings-source.inputs", rawSource),
                        "Editor physics inputs")
                .size();
        final int outputCount = list(
                        resolver.invoke("cubism.editor-model.physics-settings-source.outputs", rawSource),
                        "Editor physics outputs")
                .size();
        final int vertexCount = list(
                        resolver.invoke("cubism.editor-model.physics-settings-source.vertices", rawSource),
                        "Editor physics vertices")
                .size();
        NativePhysicsBridge.PhysicsGroupDetails details;
        try {
            details = NativePhysicsBridge.readDetails(resolver, rawSource, paramByGuid);
        } catch (RuntimeException fallback) {
            details = null;
        }
        final NativePhysicsBridge.PhysicsGroupDetails resolved = details;
        return new PhysicsSettingsSource() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public boolean enabled() {
                return resolved == null || resolved.enabled();
            }

            @Override
            public float totalAngle() {
                return totalAngle;
            }

            @Override
            public int inputCount() {
                return inputCount;
            }

            @Override
            public int outputCount() {
                return outputCount;
            }

            @Override
            public int vertexCount() {
                return vertexCount;
            }

            @Override
            public float normalizationPositionMin() {
                return resolved == null ? -10.0F : resolved.normPosMin();
            }

            @Override
            public float normalizationPositionDefault() {
                return resolved == null ? 0.0F : resolved.normPosDefault();
            }

            @Override
            public float normalizationPositionMax() {
                return resolved == null ? 10.0F : resolved.normPosMax();
            }

            @Override
            public float normalizationAngleMin() {
                return resolved == null ? -10.0F : resolved.normAngleMin();
            }

            @Override
            public float normalizationAngleDefault() {
                return resolved == null ? 0.0F : resolved.normAngleDefault();
            }

            @Override
            public float normalizationAngleMax() {
                return resolved == null ? 10.0F : resolved.normAngleMax();
            }

            @Override
            public List<PhysicsSettings.InputBinding> inputs() {
                return resolved == null ? List.of() : resolved.inputs();
            }

            @Override
            public List<PhysicsSettings.OutputBinding> outputs() {
                return resolved == null ? List.of() : resolved.outputs();
            }

            @Override
            public List<PhysicsSettings.PendulumVertex> vertices() {
                return resolved == null ? List.of() : resolved.vertices();
            }
        };
    }

    private Object extension(final Object deformerSource) {
        for (Object extension : list(
                resolver.invoke("cubism.editor-model.parameter-controllable-source.extensions", deformerSource),
                "Editor deformer extensions")) {
            if (resolver.isInstance("cubism.editor-model.auto-yure-config-extension.class", extension)) {
                return extension;
            }
        }
        return null;
    }

    private String deformerId(final Object deformerSource) {
        final Object rawId = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", deformerSource);
        if (rawId == null) {
            throw unavailable("Editor auto-Yure deformer id is unavailable.");
        }
        return text(resolver.invoke("cubism.editor-model.id.value", rawId), "Editor auto-Yure deformer id");
    }

    private Map<String, ParameterId> parametersByGuid(final Object model) {
        final Map<String, ParameterId> byGuid = new LinkedHashMap<>();
        final Object parameterSet = resolver.invoke("cubism.editor-model.model.parameter-set", model);
        if (parameterSet == null) {
            throw unavailable("Editor parameter set is unavailable.");
        }
        for (Object parameter : list(
                resolver.invoke("cubism.editor-model.parameter-set.parameters", parameterSet), "Editor parameters")) {
            requireInstance("cubism.editor-model.parameter.class", parameter, "Editor parameter is invalid.");
            final Object parameterSource = resolver.invoke("cubism.editor-model.parameter.source", parameter);
            if (parameterSource == null) {
                throw unavailable("Editor parameter source is unavailable.");
            }
            final String guid = guidValue(
                    resolver.invoke("cubism.editor-model.parameter-source.guid", parameterSource),
                    "Editor parameter GUID");
            final Object rawId = resolver.invoke("cubism.editor-model.parameter.id", parameter);
            final String id = text(resolver.invoke("cubism.editor-model.id.value", rawId), "Editor parameter id");
            if (byGuid.put(guid, new ParameterId(id)) != null) {
                throw unavailable("Editor parameter GUIDs are not unique: " + guid);
            }
        }
        return Map.copyOf(byGuid);
    }

    private AutoYureConfig yureConfig(final Object rawConfig) {
        final Object left = resolver.invoke("cubism.editor-model.auto-yure-config.left", rawConfig);
        final Object right = resolver.invoke("cubism.editor-model.auto-yure-config.right", rawConfig);
        final boolean sync = flag(
                resolver.invoke("cubism.editor-model.auto-yure-config.sync-left-right", rawConfig),
                "Editor auto-Yure sync flag");
        final YureRootDirection root =
                rootDirection(resolver.invoke("cubism.editor-model.auto-yure-config.root-direction", rawConfig));
        final boolean flip = flag(
                resolver.invoke("cubism.editor-model.auto-yure-config.flip", rawConfig), "Editor auto-Yure flip flag");
        final YureDeformConfig leftConfig = yureDeform(left);
        final YureDeformConfig rightConfig = yureDeform(right);
        return new AutoYureConfig() {
            @Override
            public YureDeformConfig left() {
                return leftConfig;
            }

            @Override
            public YureDeformConfig right() {
                return rightConfig;
            }

            @Override
            public boolean syncLeftRight() {
                return sync;
            }

            @Override
            public YureRootDirection rootDirection() {
                return root;
            }

            @Override
            public boolean isFlip() {
                return flip;
            }
        };
    }

    private YureDeformConfig yureDeform(final Object rawConfig) {
        requireInstance(
                "cubism.editor-model.yure-deform-config.class",
                rawConfig,
                "Editor auto-Yure deformation config is invalid.");
        final float scalePercentX = number(
                resolver.invoke("cubism.editor-model.yure-deform-config.scale-percent-x", rawConfig),
                "Editor auto-Yure scale percent X");
        final float scalePercentY = number(
                resolver.invoke("cubism.editor-model.yure-deform-config.scale-percent-y", rawConfig),
                "Editor auto-Yure scale percent Y");
        final float expandScale = number(
                resolver.invoke("cubism.editor-model.yure-deform-config.expand-scale", rawConfig),
                "Editor auto-Yure expand scale");
        final double decayLevel = doubleValue(
                resolver.invoke("cubism.editor-model.yure-deform-config.decay-level", rawConfig),
                "Editor auto-Yure decay level");
        return new YureDeformConfig() {
            @Override
            public float scalePercentX() {
                return scalePercentX;
            }

            @Override
            public float scalePercentY() {
                return scalePercentY;
            }

            @Override
            public float expandScale() {
                return expandScale;
            }

            @Override
            public double decayLevel() {
                return decayLevel;
            }
        };
    }

    private YureRootDirection rootDirection(final Object rawDirection) {
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.top")) {
            return YureRootDirection.TOP;
        }
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.right")) {
            return YureRootDirection.RIGHT;
        }
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.bottom")) {
            return YureRootDirection.BOTTOM;
        }
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.left")) {
            return YureRootDirection.LEFT;
        }
        throw unavailable("Editor auto-Yure root direction is invalid.");
    }

    private boolean sameInstance(final Object value, final String fieldAlias) {
        return value != null && value == resolver.readStaticField(fieldAlias);
    }

    private String sceneName(final Object sceneSource) {
        requireInstance("cubism.editor-model.scene-source.class", sceneSource, "Editor animation scene is invalid.");
        return text(
                resolver.invoke("cubism.editor-model.scene-source.scene-name", sceneSource),
                "Editor animation scene name");
    }

    /**
     * Returns true when the animation contains at least one Live2D-model track
     * whose linked model source is {@code source} (identity, or guid equality as
     * a fallback for separately resolved instances of the same file).
     */
    private boolean linksModel(
            final Object animation, final Object source, final String modelGuid, final java.io.File modelFile) {
        for (Object sceneSource :
                list(resolver.invoke("cubism.editor-model.animation.scenes", animation), "Editor animation scenes")) {
            final Object rootTrack = resolver.invoke("cubism.editor-model.scene-source.root-track", sceneSource);
            if (rootTrack != null && trackTreeLinksModel(rootTrack, source, modelGuid, modelFile, 0)) {
                return true;
            }
        }
        return false;
    }

    private boolean trackTreeLinksModel(
            final Object trackSource,
            final Object source,
            final String modelGuid,
            final java.io.File modelFile,
            final int depth) {
        if (depth > 64 || trackSource == null) {
            return false;
        }
        if (resolver.isInstance("cubism.editor-model.track-model.class", trackSource)) {
            final Object linked = resolver.invoke("cubism.editor-model.track-model.model", trackSource);
            if (linked == source) {
                return true;
            }
            // A track's resource resolves its CModelSource lazily through the
            // linked .cmo3 file, so a live editor holds a different source
            // instance (and instance guid) than the open modeling document.
            // The durable link is the resource's source file path.
            final Object resourceRef = resolver.invoke("cubism.editor-model.track-model.resource-ref", trackSource);
            final java.io.File linkedFile = resourceRef == null
                    ? null
                    : normalizedFile(resolver.invoke("cubism.editor-model.resource-file.src-file", resourceRef));
            if (linkedFile != null && linkedFile.equals(modelFile)) {
                return true;
            }
            if (linked != null
                    && modelGuid != null
                    && resolver.isInstance("cubism.editor-model.model-source.class", linked)) {
                final Object linkedGuid = resolver.invoke("cubism.editor-model.model-source.guid", linked);
                if (linkedGuid != null
                        && modelGuid.equals(resolver.invoke("cubism.editor-model.guid.value", linkedGuid))) {
                    return true;
                }
            }
        }
        if (!resolver.isInstance("cubism.editor-model.track-group.class", trackSource)) {
            return false;
        }
        for (Object child : list(
                resolver.invoke("cubism.editor-model.track-group.children", trackSource),
                "Editor animation track children")) {
            if (trackTreeLinksModel(child, source, modelGuid, modelFile, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    private static java.io.File normalizedFile(final Object file) {
        if (!(file instanceof java.io.File candidate)) {
            return null;
        }
        try {
            return candidate.getCanonicalFile();
        } catch (java.io.IOException failure) {
            return candidate.getAbsoluteFile().toPath().normalize().toFile();
        }
    }

    private float vectorComponent(final Object vector, final String alias, final String label) {
        requireInstance("cubism.editor-model.vector2.class", vector, "Editor vector is invalid.");
        return number(resolver.invoke(alias, vector), label);
    }

    private String guidValue(final Object rawGuid, final String label) {
        if (rawGuid == null) {
            throw unavailable(label + " is unavailable.");
        }
        return text(resolver.invoke("cubism.editor-model.guid.value", rawGuid), label);
    }

    private static List<?> list(final Object value, final String label) {
        return EditorAuthoringCoercions.copyList(value, () -> unavailable(label + " is unavailable."));
    }

    private void requireInstance(final String classAlias, final Object value, final String message) {
        if (!resolver.isInstance(classAlias, value)) {
            throw unavailable(message);
        }
    }

    private void requireAuthorization(
            final String sliceId, final String capabilityId, final java.util.Set<String> aliases, final String label) {
        if (!resolver.authorizesFeature(sliceId, capabilityId, aliases)) {
            throw new UnsupportedOperationException(label + " is unavailable without exact verified host evidence.");
        }
    }

    private static String text(final Object value, final String label) {
        return EditorAuthoringCoercions.requireText(value, () -> unavailable(label + " is invalid."));
    }

    private static boolean flag(final Object value, final String label) {
        if (!(value instanceof Boolean result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    private static float number(final Object value, final String label) {
        return EditorAuthoringCoercions.requireFiniteFloat(value, () -> unavailable(label + " is invalid."));
    }

    private static double doubleValue(final Object value, final String label) {
        if (!(value instanceof Double result) || !Double.isFinite(result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    private record SimpleAutoYureBinding(DeformerId deformerId, ParameterId parameterId, AutoYureConfig config)
            implements AutoYureBinding {}
}
