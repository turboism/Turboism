package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.bridge.NativeParameterControllerBridge;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
            return Optional.of(new ScopedParameterControllers(track.core, track.sceneSource, track.trackSource));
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
            final Object effect =
                    core.resolver.invoke("cubism.editor-model.param-ctrl-track-source.group-effect", track.trackSource);
            if (effect == null) {
                return Optional.empty();
            }
            core.requireInstance(
                    "cubism.editor-model.param-ctrl-group-effect.class",
                    effect,
                    "Editor animation Parameter Controller groups effect is invalid.");
            final boolean active = core.flag(
                    core.resolver.invoke("cubism.editor-model.effect.active", effect),
                    "Editor animation Parameter Controller groups active flag");
            final Object rawName = core.resolver.invoke("cubism.editor-model.param-ctrl-group-effect.name", effect);
            final String effectName = rawName instanceof String s ? s : "";
            final Object rawEffectId = core.resolver.invoke("cubism.editor-model.effect.id", effect);
            final String effectId = rawEffectId == null
                    ? "ParamCtrlGroups"
                    : core.text(
                            core.resolver.invoke("cubism.editor-model.id.value", rawEffectId),
                            "Editor animation effect id");
            final Object rawBlendPrefix =
                    core.resolver.readStaticField("cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix");
            final String blendAttrPrefix =
                    rawBlendPrefix instanceof String s && !s.isEmpty() ? s : DEFAULT_PARAM_CTRL_GROUP_BLEND_ATTR_PREFIX;

            final Map<String, Object> domainGroupsByHeadGuid = new LinkedHashMap<>();
            final Object groupSet =
                    core.resolver.invoke("cubism.editor-model.param-ctrl-track-source.group-set", track.trackSource);
            if (groupSet != null
                    && core.resolver.isInstance("cubism.editor-model.param-ctrl-group-set.class", groupSet)) {
                final Object rawDomainGroups =
                        core.resolver.invoke("cubism.editor-model.param-ctrl-group-set.groups", groupSet);
                if (rawDomainGroups instanceof List<?> domainGroups) {
                    for (final Object domainGroup : domainGroups) {
                        if (domainGroup == null) {
                            continue;
                        }
                        final String headGuid = guidOrNull(
                                core,
                                core.resolver.invoke("cubism.editor-model.param-ctrl-group.head-guid", domainGroup));
                        if (headGuid != null) {
                            domainGroupsByHeadGuid.put(headGuid, domainGroup);
                        }
                    }
                }
            }

            final boolean canReadBlendAttr = core.parameterControllerGroupBlendAuthorized();
            final List<AnimationParamCtrlGroupsEffect.Group> groups = new ArrayList<>();
            final Object rawMvGroups =
                    core.resolver.invoke("cubism.editor-model.param-ctrl-group-effect.group-list", effect);
            if (rawMvGroups instanceof List<?> mvGroups) {
                for (final Object mvGroup : mvGroups) {
                    if (mvGroup == null
                            || !core.resolver.isInstance("cubism.editor-model.mv-param-ctrl-group.class", mvGroup)) {
                        continue;
                    }
                    final String headGuid = guidOrNull(
                            core,
                            core.resolver.readField("cubism.editor-model.mv-param-ctrl-group.head-guid", mvGroup));
                    if (headGuid == null) {
                        continue;
                    }
                    final boolean expanded = Boolean.TRUE.equals(
                            core.resolver.readField("cubism.editor-model.mv-param-ctrl-group.expanded", mvGroup));
                    final Object domainGroup = domainGroupsByHeadGuid.get(headGuid);
                    final List<String> controllerGuids = new ArrayList<>();
                    if (domainGroup != null) {
                        final Object rawMarkers =
                                core.resolver.invoke("cubism.editor-model.param-ctrl-group.markers", domainGroup);
                        if (rawMarkers instanceof List<?> markers) {
                            for (final Object marker : markers) {
                                if (marker == null) {
                                    continue;
                                }
                                final String markerGuid = guidOrNull(
                                        core,
                                        core.resolver.invoke("cubism.editor-model.param-ctrl-marker.guid", marker));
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
                        final Object nativeBlendAttr = core.resolver.invoke(
                                "cubism.editor-model.param-ctrl-group-effect.find-blend-attr", effect, domainGroup);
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
            final Object rawAttrs = core.resolver.invoke("cubism.editor-model.effect.attrs", effect);
            for (final Object attr : asAttributeList(rawAttrs)) {
                if (attr == null) {
                    continue;
                }
                final String attrId = core.text(
                        core.resolver.invoke(
                                "cubism.editor-model.id.value",
                                core.resolver.invoke("cubism.editor-model.attr.id", attr)),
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
        final Object raw = core.resolver.invoke("cubism.editor-model.guid.value", rawGuid);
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

    private static final class ScopedParameterControllers implements ParameterControllers {
        private final EditorTimelineAccessCore core;
        private final Object sceneSource;
        private final Object trackSource;

        ScopedParameterControllers(
                final EditorTimelineAccessCore core, final Object sceneSource, final Object trackSource) {
            this.core = core;
            this.sceneSource = sceneSource;
            this.trackSource = trackSource;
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
            return NativeParameterControllerBridge.upsertPointForTrack(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    trackSource,
                    core.model(),
                    spec);
        }

        @Override
        public void movePoint(final String pointGuid, final PointPosition position) {
            core.requireParameterControllerWriteAuthorization();
            NativeParameterControllerBridge.movePointForTrack(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    trackSource,
                    core.model(),
                    pointGuid,
                    position);
        }

        @Override
        public void removePoint(final String pointGuid) {
            core.requireParameterControllerWriteAuthorization();
            NativeParameterControllerBridge.removePointForTrack(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    trackSource,
                    core.model(),
                    pointGuid);
        }

        @Override
        public void upsertController(final ControllerSpec spec) {
            core.requireParameterControllerWriteAuthorization();
            NativeParameterControllerBridge.upsertControllerForTrack(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    sceneSource,
                    trackSource,
                    core.model(),
                    spec);
        }

        @Override
        public void removeController(final String controllerGuid) {
            core.requireParameterControllerWriteAuthorization();
            NativeParameterControllerBridge.removeControllerForTrack(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    sceneSource,
                    trackSource,
                    core.model(),
                    controllerGuid);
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
            NativeParameterControllerBridge.importJsonForTrack(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    trackSource,
                    core.model(),
                    json);
        }

        @Override
        public String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
            core.requireParameterControllerWriteAuthorization();
            return NativeParameterControllerBridge.convertToLineControllerForTrack(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    sceneSource,
                    trackSource,
                    core.model(),
                    startControllerGuid,
                    endControllerGuid);
        }

        @Override
        public List<String> splitLineController(final String lineControllerGuid) {
            core.requireParameterControllerWriteAuthorization();
            return NativeParameterControllerBridge.splitLineControllerForTrack(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    sceneSource,
                    trackSource,
                    core.model(),
                    lineControllerGuid);
        }

        @Override
        public String reverseLineControllerDirection(final String lineControllerGuid) {
            core.requireParameterControllerWriteAuthorization();
            return NativeParameterControllerBridge.reverseLineControllerDirectionForTrack(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    sceneSource,
                    trackSource,
                    core.model(),
                    lineControllerGuid);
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
            NativeParameterControllerBridge.setCalculationOrderForScene(
                    core.resolver,
                    core.modelGuard(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    sceneSource,
                    core.model(),
                    order);
        }

        @Override
        public PreviewBakeResult previewBake() {
            core.requireParameterControllerWriteAuthorization();
            return NativeParameterControllerBridge.previewBakeForScene(
                    core.resolver,
                    core.modelGuard(),
                    core.authoringCoordinator(),
                    core.physicsAuthoringRuntime(),
                    core.identity(),
                    sceneSource,
                    core.model());
        }
    }
}
