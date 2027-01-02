package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.bridge.NativeParameterControllerBridge;
import dev.turboism.adapter.cubism.editor.bridge.ParameterControllerBakeBridge;
import dev.turboism.adapter.cubism.editor.bridge.ParameterControllerLifecycleEvents;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Track-scoped Parameter Controller projection helpers for {@link ProjectedTrack}. */
final class ProjectedTrackParameterControllers {

    private static final String DEFAULT_PARAM_CTRL_GROUP_BLEND_ATTR_PREFIX = "ParamCtrlGroup_Blend_";

    private ProjectedTrackParameterControllers() {}

    static Optional<ParameterControllers> parameterControllers(final ProjectedTrack track) {
        return EditorHostThread.dispatch("Cubism animation track parameter controllers read", () -> {
            track.core.requireCurrent();
            if (track.kind != AnimationTrackKind.LIVE2D_MODEL && track.kind != AnimationTrackKind.MOC3) {
                return Optional.empty();
            }
            if (!track.core.parameterControllerReadAuthorized()) {
                return Optional.empty();
            }
            if (!NativeParameterControllerBridge.isParamCtrlSupportedTrack(track.core.resolver, track.trackSource)) {
                return Optional.empty();
            }
            return Optional.of(new ScopedParameterControllers(
                    track.core,
                    ParameterControllerLifecycleEvents.forTimelineAccess(track.projector),
                    track.guid,
                    track.fileContent,
                    track.sceneSource,
                    track.trackSource));
        });
    }

    static Optional<AnimationParamCtrlGroupsEffect> paramCtrlGroupsEffect(final ProjectedTrack track) {
        return EditorHostThread.dispatch("Cubism animation Parameter Controller groups effect read", () -> {
            final EditorTimelineAccessCore core = track.core;
            core.requireCurrent();
            if (track.kind != AnimationTrackKind.LIVE2D_MODEL && track.kind != AnimationTrackKind.MOC3) {
                return Optional.empty();
            }
            if (!core.parameterControllerReadAuthorized() || !core.parameterControllerTimelineAuthorized()) {
                return Optional.empty();
            }
            if (!NativeParameterControllerBridge.isParamCtrlSupportedTrack(core.resolver, track.trackSource)) {
                return Optional.empty();
            }
            final Object effect = core.handles()
                    .editLifecycle()
                    .paramCtrlTrackSourceGroupEffect()
                    .invoke(track.trackSource);
            if (effect == null) {
                return Optional.empty();
            }
            core.requireInstance(
                    "cubism.editor-model.param-ctrl-group-effect.class",
                    effect,
                    "Editor animation Parameter Controller groups effect is invalid.");
            final boolean active = core.flag(
                    core.handles().trackCurve().effectActive().invoke(effect),
                    "Editor animation Parameter Controller groups active flag");
            final Object rawName =
                    core.handles().editLifecycle().paramCtrlGroupEffectName().invoke(effect);
            final String effectName = rawName instanceof String s ? s : "";
            final Object rawEffectId = core.handles().trackCurve().effectId().invoke(effect);
            final String effectId = rawEffectId == null
                    ? "ParamCtrlGroups"
                    : core.text(
                            core.handles().sceneMovie().idValue().invoke(rawEffectId), "Editor animation effect id");
            final Object rawBlendPrefix = core.handles()
                    .editLifecycle()
                    .paramCtrlGroupEffectBlendAttrIdPrefix()
                    .readStatic();
            final String blendAttrPrefix =
                    rawBlendPrefix instanceof String s && !s.isEmpty() ? s : DEFAULT_PARAM_CTRL_GROUP_BLEND_ATTR_PREFIX;

            final Map<String, Object> domainGroupsByHeadGuid = new LinkedHashMap<>();
            final Object groupSet = core.handles()
                    .editLifecycle()
                    .paramCtrlTrackSourceGroupSet()
                    .invoke(track.trackSource);
            if (groupSet != null
                    && core.handles().editLifecycle().paramCtrlGroupSetClass().isInstance(groupSet)) {
                final Object rawDomainGroups =
                        core.handles().editLifecycle().paramCtrlGroupSetGroups().invoke(groupSet);
                if (rawDomainGroups instanceof List<?> domainGroups) {
                    for (final Object domainGroup : domainGroups) {
                        if (domainGroup == null) {
                            continue;
                        }
                        final String headGuid = guidOrNull(
                                core,
                                core.handles()
                                        .editLifecycle()
                                        .paramCtrlGroupHeadGuid()
                                        .invoke(domainGroup));
                        if (headGuid != null) {
                            domainGroupsByHeadGuid.put(headGuid, domainGroup);
                        }
                    }
                }
            }

            final boolean canReadBlendAttr = core.parameterControllerGroupBlendAuthorized();
            final List<AnimationParamCtrlGroupsEffect.Group> groups = new ArrayList<>();
            final Object rawMvGroups = core.handles()
                    .editLifecycle()
                    .paramCtrlGroupEffectGroupList()
                    .invoke(effect);
            if (rawMvGroups instanceof List<?> mvGroups) {
                for (final Object mvGroup : mvGroups) {
                    if (mvGroup == null
                            || !core.handles()
                                    .editLifecycle()
                                    .mvParamCtrlGroupClass()
                                    .isInstance(mvGroup)) {
                        continue;
                    }
                    final String headGuid = guidOrNull(
                            core,
                            core.handles()
                                    .editLifecycle()
                                    .mvParamCtrlGroupHeadGuid()
                                    .read(mvGroup));
                    if (headGuid == null) {
                        continue;
                    }
                    final boolean expanded = Boolean.TRUE.equals(core.handles()
                            .editLifecycle()
                            .mvParamCtrlGroupExpanded()
                            .read(mvGroup));
                    final Object domainGroup = domainGroupsByHeadGuid.get(headGuid);
                    final List<String> controllerGuids = new ArrayList<>();
                    if (domainGroup != null) {
                        final Object rawMarkers = core.handles()
                                .editLifecycle()
                                .paramCtrlGroupMarkers()
                                .invoke(domainGroup);
                        if (rawMarkers instanceof List<?> markers) {
                            for (final Object marker : markers) {
                                if (marker == null) {
                                    continue;
                                }
                                final String markerGuid = guidOrNull(
                                        core,
                                        core.handles()
                                                .editLifecycle()
                                                .paramCtrlMarkerGuid()
                                                .invoke(marker));
                                if (markerGuid != null) {
                                    controllerGuids.add(markerGuid);
                                }
                            }
                        }
                    }
                    if (controllerGuids.isEmpty()) {
                        controllerGuids.add(headGuid);
                    }
                    final Optional<AnimationAttribute> blendAttribute;
                    if (canReadBlendAttr && domainGroup != null) {
                        final Object nativeBlendAttr = core.handles()
                                .editLifecycle()
                                .paramCtrlGroupEffectFindBlendAttr()
                                .invoke(effect, domainGroup);
                        blendAttribute = nativeBlendAttr == null
                                ? Optional.empty()
                                : Optional.of(EditorAnimationTimelineAccess.projectAttribute(
                                        core,
                                        nativeBlendAttr,
                                        effectId,
                                        false,
                                        false,
                                        track.trackSource,
                                        track.sceneSource,
                                        track.fileContent,
                                        false));
                    } else {
                        blendAttribute = Optional.empty();
                    }
                    groups.add(new AnimationParamCtrlGroupsEffect.Group(
                            headGuid, controllerGuids, expanded, blendAttribute));
                }
            }

            final List<AnimationAttribute> markerAttributes = new ArrayList<>();
            final Object rawAttrs = core.handles().trackCurve().effectAttrs().invoke(effect);
            for (final Object attr : asAttributeList(rawAttrs)) {
                if (attr == null) {
                    continue;
                }
                final String attrId = core.text(
                        core.handles()
                                .sceneMovie()
                                .idValue()
                                .invoke(core.handles().trackCurve().attrId().invoke(attr)),
                        "Editor animation attribute id");
                if (attrId.startsWith(blendAttrPrefix)) {
                    continue;
                }
                markerAttributes.add(EditorAnimationTimelineAccess.projectAttribute(
                        core,
                        attr,
                        effectId,
                        false,
                        false,
                        track.trackSource,
                        track.sceneSource,
                        track.fileContent,
                        false));
            }
            return Optional.of(new AnimationParamCtrlGroupsEffect(active, effectName, groups, markerAttributes));
        });
    }

    private static String guidOrNull(final EditorTimelineAccessCore core, final Object rawGuid) {
        if (rawGuid == null) {
            return null;
        }
        final Object raw = core.handles().sceneMovie().guidValue().invoke(rawGuid);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    private static List<?> asAttributeList(final Object rawAttrs) {
        if (rawAttrs instanceof Object[] array) {
            return Arrays.asList(array);
        }
        if (rawAttrs instanceof List<?> list) {
            return list;
        }
        return List.of();
    }

    private static NativeParameterControllerBridge bridgeFor(
            final EditorTimelineAccessCore core, final ParameterControllerLifecycleEvents lifecycleEvents) {
        final NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(core.resolver);
        if (lifecycleEvents != null) {
            bridge.bindLifecycleEvents(lifecycleEvents);
        }
        return bridge;
    }

    private static final class ScopedParameterControllers
            implements ParameterControllers, DeferredSemanticLifecycleScope.VetoGuarded {
        private final EditorTimelineAccessCore core;
        private final ParameterControllerLifecycleEvents lifecycleEvents;
        private final String trackGuid;
        private final Object fileContent;
        private final Object sceneSource;
        private final Object trackSource;

        ScopedParameterControllers(
                final EditorTimelineAccessCore core,
                final ParameterControllerLifecycleEvents lifecycleEvents,
                final String trackGuid,
                final Object fileContent,
                final Object sceneSource,
                final Object trackSource) {
            this.core = core;
            this.lifecycleEvents = lifecycleEvents;
            this.trackGuid = trackGuid;
            this.fileContent = fileContent;
            this.sceneSource = sceneSource;
            this.trackSource = trackSource;
        }

        private dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime sceneRuntime() {
            return core.sceneParameterControllerRuntime(fileContent, sceneSource);
        }

        private EditorModelGuard sceneGuard() {
            return core.sceneDocumentGuard(fileContent, sceneSource);
        }

        @Override
        public List<ParameterControllerMarker> controllers() {
            return EditorHostThread.dispatch("Cubism animation track parameter controllers read", () -> {
                core.requireParameterControllerReadAuthorization();
                core.requireCurrent();
                return NativeParameterControllerBridge.listControllersForTrack(core.resolver, trackSource);
            });
        }

        @Override
        public List<ParameterControllerPoint> points() {
            return EditorHostThread.dispatch("Cubism animation track parameter controller points read", () -> {
                core.requireParameterControllerReadAuthorization();
                core.requireCurrent();
                return NativeParameterControllerBridge.listPointsForTrack(core.resolver, trackSource);
            });
        }

        @Override
        public String upsertPoint(final PointSpec spec) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                return bridge.upsertPointForTrack(
                        sceneGuard(), sceneRuntime(), core.identity(), trackGuid, trackSource, core.model(), spec);
            }
        }

        @Override
        public void movePoint(final String pointGuid, final PointPosition position) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                bridge.movePointForTrack(
                        sceneGuard(),
                        sceneRuntime(),
                        core.identity(),
                        trackGuid,
                        trackSource,
                        core.model(),
                        pointGuid,
                        position);
            }
        }

        @Override
        public void removePoint(final String pointGuid) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                bridge.removePointForTrack(
                        sceneGuard(), sceneRuntime(), core.identity(), trackGuid, trackSource, core.model(), pointGuid);
            }
        }

        @Override
        public void upsertController(final ControllerSpec spec) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                bridge.upsertControllerForTrack(
                        sceneGuard(),
                        sceneRuntime(),
                        core.identity(),
                        trackGuid,
                        sceneSource,
                        trackSource,
                        core.model(),
                        spec);
            }
        }

        @Override
        public void removeController(final String controllerGuid) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                bridge.removeControllerForTrack(
                        sceneGuard(),
                        sceneRuntime(),
                        core.identity(),
                        trackGuid,
                        sceneSource,
                        trackSource,
                        core.model(),
                        controllerGuid);
            }
        }

        @Override
        public String exportJson() {
            return EditorHostThread.dispatch("Cubism animation track parameter controllers export", () -> {
                core.requireParameterControllerReadAuthorization();
                core.requireCurrent();
                return NativeParameterControllerBridge.exportJsonForTrack(core.resolver, trackSource);
            });
        }

        @Override
        public void importJson(final String json) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                bridge.importJsonForTrack(
                        sceneGuard(), sceneRuntime(), core.identity(), trackGuid, trackSource, core.model(), json);
            }
        }

        @Override
        public String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                return bridge.convertToLineControllerForTrack(
                        sceneGuard(),
                        sceneRuntime(),
                        core.identity(),
                        trackGuid,
                        sceneSource,
                        trackSource,
                        core.model(),
                        startControllerGuid,
                        endControllerGuid);
            }
        }

        @Override
        public List<String> splitLineController(final String lineControllerGuid) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                return bridge.splitLineControllerForTrack(
                        sceneGuard(),
                        sceneRuntime(),
                        core.identity(),
                        trackGuid,
                        sceneSource,
                        trackSource,
                        core.model(),
                        lineControllerGuid);
            }
        }

        @Override
        public String reverseLineControllerDirection(final String lineControllerGuid) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                return bridge.reverseLineControllerDirectionForTrack(
                        sceneGuard(),
                        sceneRuntime(),
                        core.identity(),
                        trackGuid,
                        sceneSource,
                        trackSource,
                        core.model(),
                        lineControllerGuid);
            }
        }

        @Override
        public List<CalculationOrderEntry> calculationOrder() {
            return EditorHostThread.dispatch("Cubism animation scene calculation order read", () -> {
                core.requireParameterControllerReadAuthorization();
                core.requireCurrent();
                return NativeParameterControllerBridge.calculationOrderForScene(core.resolver, sceneSource);
            });
        }

        @Override
        public void setCalculationOrder(final List<CalculationOrderUpdate> order) {
            core.requireParameterControllerWriteAuthorization();
            try (NativeParameterControllerBridge bridge = bridgeFor(core, lifecycleEvents)) {
                bridge.setCalculationOrderForScene(
                        sceneGuard(),
                        sceneRuntime(),
                        core.identity(),
                        ParameterControllerLifecycleEvent.ScopeKind.ANIMATION_TRACK,
                        trackGuid,
                        sceneSource,
                        core.model(),
                        order);
            }
        }

        @Override
        public PreviewBakeResult bake() {
            core.requireParameterControllerWriteAuthorization();
            return ParameterControllerBakeBridge.bakeForScene(
                    core.resolver,
                    sceneGuard(),
                    core.authoringCoordinator(),
                    sceneRuntime(),
                    core.identity(),
                    sceneSource,
                    core.model(),
                    null,
                    () -> core.refreshAndMarkSceneDocumentForSource(fileContent, sceneSource));
        }

        @Override
        public PreviewBakeResult bake(final Collection<String> headControllerGuids) {
            Objects.requireNonNull(headControllerGuids, "headControllerGuids");
            core.requireParameterControllerWriteAuthorization();
            return ParameterControllerBakeBridge.bakeForScene(
                    core.resolver,
                    sceneGuard(),
                    core.authoringCoordinator(),
                    sceneRuntime(),
                    core.identity(),
                    sceneSource,
                    core.model(),
                    headControllerGuids,
                    () -> core.refreshAndMarkSceneDocumentForSource(fileContent, sceneSource));
        }

        @Override
        @Deprecated
        public PreviewBakeResult previewBake() {
            return bake();
        }

        @Override
        public boolean hasPreviewCacheForFrame(final int frame) {
            return EditorHostThread.dispatch("Cubism animation track parameter controller preview cache read", () -> {
                core.requireParameterControllerReadAuthorization();
                core.requireCurrent();
                return ParameterControllerBakeBridge.hasPreviewCacheForFrameForScene(core.resolver, sceneSource, frame);
            });
        }

        @Override
        public int countPreviewCachedFrames(final int startFrame, final int endFrame) {
            return EditorHostThread.dispatch("Cubism animation track parameter controller preview cache read", () -> {
                core.requireParameterControllerReadAuthorization();
                core.requireCurrent();
                return ParameterControllerBakeBridge.countPreviewCachedFramesForScene(
                        core.resolver, sceneSource, startFrame, endFrame);
            });
        }

        @Override
        public boolean refreshPreviewCache() {
            core.requireParameterControllerWriteAuthorization();
            return ParameterControllerBakeBridge.refreshPreviewCacheForScene(
                    core.resolver, sceneGuard(), core.identity(), sceneSource, core.model());
        }

        @Override
        public void clearPreviewCache() {
            core.requireParameterControllerWriteAuthorization();
            ParameterControllerBakeBridge.clearPreviewCacheForScene(
                    core.resolver, sceneGuard(), core.identity(), sceneSource, core.model());
        }
    }

    static List<AnimationTrack> sceneParameterControllerTracks(final ProjectedScene scene) {
        final EditorTimelineAccessCore core = scene.core;
        return EditorHostThread.dispatch("Cubism animation scene parameter controller tracks read", () -> {
            core.requireCurrent();
            if (!core.parameterControllerReadAuthorized()) {
                return List.of();
            }
            if (core.parameterControllerTimelineAuthorized()
                    && core.handles()
                            .editLifecycle()
                            .paramCtrlTrackProviderClass()
                            .isInstance(scene.sceneSource)) {
                final Object rawTracks = core.handles()
                        .editLifecycle()
                        .paramCtrlTrackProviderAllTracks()
                        .invoke(scene.sceneSource);
                if (rawTracks instanceof List<?> providedTracks) {
                    final List<AnimationTrack> result = new ArrayList<>(providedTracks.size());
                    for (final Object nativeTrack : providedTracks) {
                        if (nativeTrack == null) {
                            continue;
                        }
                        result.add(scene.projector.track(nativeTrack, scene.sceneSource, scene.fileContent, 1));
                    }
                    return List.copyOf(result);
                }
            }
            final List<AnimationTrack> fallback = new ArrayList<>();
            collectProjectedParamCtrlTracks(core, scene.tracks, fallback);
            return List.copyOf(fallback);
        });
    }

    static List<ParameterControllers.CalculationOrderEntry> sceneParameterControllerCalculationOrder(
            final ProjectedScene scene) {
        final EditorTimelineAccessCore core = scene.core;
        return EditorHostThread.dispatch("Cubism animation scene calculation order read", () -> {
            core.requireCurrent();
            if (!core.parameterControllerReadAuthorized()) {
                return List.of();
            }
            return NativeParameterControllerBridge.calculationOrderForScene(core.resolver, scene.sceneSource);
        });
    }

    static void setSceneParameterControllerCalculationOrder(
            final ProjectedScene scene, final List<ParameterControllers.CalculationOrderUpdate> order) {
        Objects.requireNonNull(order, "order");
        final EditorTimelineAccessCore core = scene.core;
        core.requireParameterControllerWriteAuthorization();
        try (NativeParameterControllerBridge bridge =
                bridgeFor(core, ParameterControllerLifecycleEvents.forTimelineAccess(scene.projector))) {
            bridge.setCalculationOrderForScene(
                    core.sceneDocumentGuard(scene.fileContent, scene.sceneSource),
                    core.sceneParameterControllerRuntime(scene.fileContent, scene.sceneSource),
                    core.identity(),
                    ParameterControllerLifecycleEvent.ScopeKind.ANIMATION_SCENE,
                    scene.guid,
                    scene.sceneSource,
                    core.model(),
                    order);
        }
    }

    static ParameterControllers.PreviewBakeResult bakeSceneParameterControllers(
            final ProjectedScene scene, final Collection<String> headControllerGuids) {
        final EditorTimelineAccessCore core = scene.core;
        core.requireParameterControllerWriteAuthorization();
        return ParameterControllerBakeBridge.bakeForScene(
                core.resolver,
                core.sceneDocumentGuard(scene.fileContent, scene.sceneSource),
                core.authoringCoordinator(),
                core.sceneParameterControllerRuntime(scene.fileContent, scene.sceneSource),
                core.identity(),
                scene.sceneSource,
                core.model(),
                headControllerGuids,
                () -> core.refreshAndMarkSceneDocumentForSource(scene.fileContent, scene.sceneSource));
    }

    static boolean hasSceneParameterControllerPreviewCacheForFrame(final ProjectedScene scene, final int frame) {
        final EditorTimelineAccessCore core = scene.core;
        return EditorHostThread.dispatch("Cubism animation scene preview cache read", () -> {
            core.requireParameterControllerReadAuthorization();
            core.requireCurrent();
            return ParameterControllerBakeBridge.hasPreviewCacheForFrameForScene(
                    core.resolver, scene.sceneSource, frame);
        });
    }

    static int countSceneParameterControllerPreviewCachedFrames(
            final ProjectedScene scene, final int startFrame, final int endFrame) {
        final EditorTimelineAccessCore core = scene.core;
        return EditorHostThread.dispatch("Cubism animation scene preview cache read", () -> {
            core.requireParameterControllerReadAuthorization();
            core.requireCurrent();
            return ParameterControllerBakeBridge.countPreviewCachedFramesForScene(
                    core.resolver, scene.sceneSource, startFrame, endFrame);
        });
    }

    static boolean refreshSceneParameterControllerPreviewCache(final ProjectedScene scene) {
        final EditorTimelineAccessCore core = scene.core;
        core.requireParameterControllerWriteAuthorization();
        return ParameterControllerBakeBridge.refreshPreviewCacheForScene(
                core.resolver,
                core.sceneDocumentGuard(scene.fileContent, scene.sceneSource),
                core.identity(),
                scene.sceneSource,
                core.model());
    }

    static void clearSceneParameterControllerPreviewCache(final ProjectedScene scene) {
        final EditorTimelineAccessCore core = scene.core;
        core.requireParameterControllerWriteAuthorization();
        ParameterControllerBakeBridge.clearPreviewCacheForScene(
                core.resolver,
                core.sceneDocumentGuard(scene.fileContent, scene.sceneSource),
                core.identity(),
                scene.sceneSource,
                core.model());
    }

    private static void collectProjectedParamCtrlTracks(
            final EditorTimelineAccessCore core,
            final List<AnimationTrack> candidates,
            final List<AnimationTrack> out) {
        for (final AnimationTrack candidate : candidates) {
            if (candidate instanceof ProjectedTrack pt
                    && NativeParameterControllerBridge.isParamCtrlSupportedTrack(core.resolver, pt.trackSource)) {
                out.add(pt);
            }
            collectProjectedParamCtrlTracks(core, candidate.children(), out);
        }
    }
}
