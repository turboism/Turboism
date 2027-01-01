package dev.turboism.adapter.cubism.shapecopypaste;

import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteHostBridge.CapturedShape;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteHostBridge.ResolvedObject;
import dev.turboism.adapter.cubism.shapecopypaste.VerifiedShapeCopyPasteHostBridge.ModelingSessionAccess;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeObjectKind;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private collaborator for selective attribute-filtered and mirrored shape paste
 * execution, deformer hierarchy-depth refresh coalescing, and batch-local paste option caching.
 */
final class ShapeCopyPasteOptionsExecutor {

    @FunctionalInterface
    interface InterpolatedFormCloner {
        Object cloneInterpolatedForm(Object hostObject, String objectId);
    }

    @FunctionalInterface
    interface KeyformEditUndoFactory {
        Object createKeyformEditUndo(Object hostObject, String objectId, String undoLabel);
    }

    private final ModelingSessionAccess session;
    private final GeneratedShapeCopyPasteOptionsCallSites pasteOptionHandles;
    private final boolean v53PasteOptionsAuthorized;
    private final boolean parentDeformerHierarchyAuthorized;
    private final InterpolatedFormCloner interpolatedFormCloner;
    private final KeyformEditUndoFactory keyformEditUndoFactory;

    ShapeCopyPasteOptionsExecutor(
            final ModelingSessionAccess session,
            final GeneratedShapeCopyPasteOptionsCallSites pasteOptionHandles,
            final boolean v53PasteOptionsAuthorized,
            final boolean parentDeformerHierarchyAuthorized,
            final InterpolatedFormCloner interpolatedFormCloner,
            final KeyformEditUndoFactory keyformEditUndoFactory) {
        this.session = session;
        this.pasteOptionHandles = pasteOptionHandles;
        this.v53PasteOptionsAuthorized = v53PasteOptionsAuthorized;
        this.parentDeformerHierarchyAuthorized = parentDeformerHierarchyAuthorized;
        this.interpolatedFormCloner = interpolatedFormCloner;
        this.keyformEditUndoFactory = keyformEditUndoFactory;
    }

    void applyPasteWithOptions(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel,
            final ShapePasteAttributeFilter attributeFilter,
            final ShapeMirrorPasteConfig mirrorConfig) {
        if (pairs.isEmpty()) {
            throw new IllegalArgumentException("At least one paste target pair is required");
        }
        session.runInUndoGroup(undoLabel, undoRegistrar -> {
            final Map<Object, TargetFormSnapshot> snapshotsByHost = new LinkedHashMap<>(pairs.size());
            final List<Object> undoables = new ArrayList<>(pairs.size());
            for (final Map.Entry<CapturedShape, ResolvedObject> pair : pairs) {
                final ResolvedObject target = pair.getValue();
                final Object targetHost = target.hostObject();
                if (!snapshotsByHost.containsKey(targetHost)) {
                    snapshotsByHost.put(targetHost, captureTargetFormSnapshot(targetHost, target.objectId()));
                    undoables.add(
                            keyformEditUndoFactory.createKeyformEditUndo(targetHost, target.objectId(), undoLabel));
                }
            }
            for (final Object undoable : undoables) {
                undoRegistrar.register(undoable);
            }
            if (overwriteKeyform) {
                for (final TargetFormSnapshot snapshot : snapshotsByHost.values()) {
                    if (snapshot.currentKeyform() != null) {
                        pasteOptionHandles
                                .formInterpolate()
                                .invoke(snapshot.currentKeyform(), snapshot.currentKeyformClone(), 1.0f);
                    }
                }
            }
            final List<Map.Entry<CapturedShape, ResolvedObject>> deformerPairs = new ArrayList<>();
            final List<Map.Entry<CapturedShape, ResolvedObject>> nonDeformerPairs = new ArrayList<>();
            for (final Map.Entry<CapturedShape, ResolvedObject> pair : pairs) {
                final ShapeObjectKind kind = pair.getValue().kind();
                if (kind == ShapeObjectKind.WARP_DEFORMER || kind == ShapeObjectKind.ROTATION_DEFORMER) {
                    deformerPairs.add(pair);
                } else {
                    nonDeformerPairs.add(pair);
                }
            }
            final Map<OptionCacheKey, CachedPasteOption> optionCache = new HashMap<>();
            if (!deformerPairs.isEmpty()) {
                if (!mirrorConfig.isActive() || deformerPairs.size() == 1) {
                    applyPasteOptionsBatch(
                            deformerPairs,
                            snapshotsByHost,
                            blendWeight,
                            attributeFilter,
                            mirrorConfig,
                            optionCache,
                            false,
                            true);
                } else if (!parentDeformerHierarchyAuthorized) {
                    applyPasteOptionsBatch(
                            deformerPairs,
                            snapshotsByHost,
                            blendWeight,
                            attributeFilter,
                            mirrorConfig,
                            optionCache,
                            true,
                            false);
                } else {
                    for (final List<Map.Entry<CapturedShape, ResolvedObject>> layer :
                            groupDeformersByHierarchyDepth(deformerPairs)) {
                        applyPasteOptionsBatch(
                                layer,
                                snapshotsByHost,
                                blendWeight,
                                attributeFilter,
                                mirrorConfig,
                                optionCache,
                                false,
                                true);
                    }
                }
            }
            if (!nonDeformerPairs.isEmpty()) {
                applyPasteOptionsBatch(
                        nonDeformerPairs,
                        snapshotsByHost,
                        blendWeight,
                        attributeFilter,
                        mirrorConfig,
                        optionCache,
                        false,
                        false);
            }
        });
    }

    private List<List<Map.Entry<CapturedShape, ResolvedObject>>> groupDeformersByHierarchyDepth(
            final List<Map.Entry<CapturedShape, ResolvedObject>> deformerPairs) {
        final int count = deformerPairs.size();
        final Object[] sources = new Object[count];
        final Set<Object> batchSources = Collections.newSetFromMap(new IdentityHashMap<>(count));
        for (int i = 0; i < count; i++) {
            final Object source = pasteOptionHandles
                    .controllableGetSource()
                    .invoke(deformerPairs.get(i).getValue().hostObject());
            sources[i] = source;
            if (source != null) {
                batchSources.add(source);
            }
        }
        final List<List<Map.Entry<CapturedShape, ResolvedObject>>> layers = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int depth = 0;
            final Object source = sources[i];
            if (source != null) {
                final Object ancestorsObj = pasteOptionHandles
                        .controllableSourceGetAllParentDeformers()
                        .invoke(source);
                if (ancestorsObj instanceof Iterable<?> ancestors) {
                    final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
                    visited.add(source);
                    for (final Object ancestor : ancestors) {
                        if (ancestor == null || !visited.add(ancestor)) {
                            break;
                        }
                        if (batchSources.contains(ancestor)) {
                            depth++;
                        }
                    }
                }
            }
            while (layers.size() <= depth) {
                layers.add(new ArrayList<>());
            }
            layers.get(depth).add(deformerPairs.get(i));
        }
        return layers;
    }

    private void applyPasteOptionsBatch(
            final List<Map.Entry<CapturedShape, ResolvedObject>> batch,
            final Map<Object, TargetFormSnapshot> snapshotsByHost,
            final float blendWeight,
            final ShapePasteAttributeFilter attributeFilter,
            final ShapeMirrorPasteConfig mirrorConfig,
            final Map<OptionCacheKey, CachedPasteOption> optionCache,
            final boolean updateModelInstancesAfterEach,
            final boolean updateModelInstancesAfterBatch) {
        final Set<Object> pendingModelSources =
                updateModelInstancesAfterBatch ? Collections.newSetFromMap(new IdentityHashMap<>()) : null;
        for (final Map.Entry<CapturedShape, ResolvedObject> pair : batch) {
            final Object copyData = pair.getKey().hostCopyData();
            final ResolvedObject target = pair.getValue();
            final Object targetHost = target.hostObject();
            final TargetFormSnapshot snapshot = snapshotsByHost.get(targetHost);
            final boolean isMorphTarget = Boolean.TRUE.equals(
                    pasteOptionHandles.copyDataIsMorphTarget().invoke(copyData));
            final CachedPasteOption cachedOption =
                    optionCache.computeIfAbsent(new OptionCacheKey(target.kind(), isMorphTarget), key -> {
                        final Object descriptor = buildPasteOptionDescriptor(key.kind(), attributeFilter, mirrorConfig);
                        if (key.morphTarget()) {
                            pasteOptionHandles.pasteOptionDisableNonMorph().invoke(descriptor);
                        }
                        final boolean hasMirror = Boolean.TRUE.equals(
                                pasteOptionHandles.pasteOptionHasMirror().invoke(descriptor));
                        return new CachedPasteOption(descriptor, hasMirror);
                    });
            final Object optionDescriptor = cachedOption.optionDescriptor();
            final boolean hasMirror = cachedOption.hasMirror();
            final Object sourceForm = hasMirror
                    ? pasteOptionHandles.copyDataGetMirroredForm().invoke(copyData, optionDescriptor, targetHost)
                    : pasteOptionHandles.copyDataGetForm().invoke(copyData);
            if (sourceForm == null) {
                throw new IllegalStateException("Host returned null source form for " + target.objectId());
            }
            final Object weights =
                    pasteOptionHandles.copyDataGetWeightsForOption().invoke(copyData, optionDescriptor);
            if (snapshot.currentKeyform() != null) {
                pasteOptionHandles
                        .formApplyBlending()
                        .invoke(
                                snapshot.currentKeyform(),
                                sourceForm,
                                blendWeight,
                                weights,
                                optionDescriptor,
                                snapshot.interpolatedFormClone());
            }
            if (updateModelInstancesAfterEach || updateModelInstancesAfterBatch) {
                final Object source = pasteOptionHandles.controllableGetSource().invoke(targetHost);
                if (source != null) {
                    final Object modelSource = pasteOptionHandles
                            .controllableSourceGetModelSource()
                            .invoke(source);
                    if (modelSource != null) {
                        if (updateModelInstancesAfterEach) {
                            pasteOptionHandles.modelSourceUpdateInstances().invoke(modelSource);
                        } else {
                            pendingModelSources.add(modelSource);
                        }
                    }
                }
            }
        }
        if (pendingModelSources != null) {
            for (final Object modelSource : pendingModelSources) {
                pasteOptionHandles.modelSourceUpdateInstances().invoke(modelSource);
            }
        }
    }

    private record OptionCacheKey(ShapeObjectKind kind, boolean morphTarget) {}

    private record CachedPasteOption(Object optionDescriptor, boolean hasMirror) {}

    private Object buildPasteOptionDescriptor(
            final ShapeObjectKind kind, final ShapePasteAttributeFilter filter, final ShapeMirrorPasteConfig mirror) {
        final Object hostAxis = resolveMirrorAxis(mirror);
        final float axisPosition = mirror.isActive() ? mirror.axisPosition() : 0.0f;
        final boolean reflectAngle = mirror.isActive() && mirror.reflectAngle();
        final boolean adjustPointOrder = mirror.isActive() && mirror.adjustPointOrder();
        final List<Object> items = new ArrayList<>();
        switch (kind) {
            case ART_MESH -> {
                items.add(constructPlainItem(VerifiedShapeCopyPasteHostBridge.PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_DRAW_ORDER, filter.drawOrder(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_SCREEN, filter.screenColor(), false));
                items.add(constructPositionItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_POSITIONS,
                        filter.positions(),
                        true,
                        hostAxis,
                        axisPosition,
                        false));
            }
            case ART_PATH -> {
                items.add(constructPlainItem(VerifiedShapeCopyPasteHostBridge.PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_DRAW_ORDER, filter.drawOrder(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_SCREEN, filter.screenColor(), false));
                items.add(constructPositionItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_POSITIONS,
                        filter.positions(),
                        false,
                        hostAxis,
                        axisPosition,
                        false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_POINT_WIDTH, filter.artPathWidth(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_POINT_COLOR, filter.artPathColor(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_POINT_OPACITY, filter.artPathOpacity(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_POINT_IS_CORNER, filter.artPathCorner(), false));
            }
            case ROTATION_DEFORMER -> {
                items.add(constructPlainItem(VerifiedShapeCopyPasteHostBridge.PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_SCREEN, filter.screenColor(), false));
                items.add(constructAngleItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_ANGLE, filter.rotationAngle(), false, reflectAngle));
                items.add(constructPositionItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_ORIGIN,
                        filter.positions(),
                        false,
                        hostAxis,
                        axisPosition,
                        false));
                items.add(
                        constructPlainItem(VerifiedShapeCopyPasteHostBridge.PROP_SCALE, filter.rotationScale(), false));
            }
            case WARP_DEFORMER -> {
                items.add(constructPlainItem(VerifiedShapeCopyPasteHostBridge.PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_SCREEN, filter.screenColor(), false));
                items.add(constructPositionItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_POSITIONS,
                        filter.positions(),
                        true,
                        hostAxis,
                        axisPosition,
                        adjustPointOrder));
            }
            case PART, ALIAS -> {
                items.add(constructPlainItem(VerifiedShapeCopyPasteHostBridge.PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_DRAW_ORDER, filter.drawOrder(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(
                        VerifiedShapeCopyPasteHostBridge.PROP_COLOR_SCREEN, filter.screenColor(), false));
            }
        }
        return pasteOptionHandles.pasteOptionCtor().construct(items);
    }

    private Object resolveMirrorAxis(final ShapeMirrorPasteConfig mirror) {
        if (!mirror.isActive()) {
            return pasteOptionHandles.mirrorAxisNone().readStatic();
        }
        return switch (mirror.axis()) {
            case NONE -> pasteOptionHandles.mirrorAxisNone().readStatic();
            case VERTICAL -> pasteOptionHandles.mirrorAxisVertical().readStatic();
            case HORIZONTAL -> pasteOptionHandles.mirrorAxisHorizontal().readStatic();
        };
    }

    private Object constructPlainItem(final String name, final boolean enabled, final boolean isPointProperty) {
        if (v53PasteOptionsAuthorized) {
            return pasteOptionHandles.v53PasteOptionItemPlainCtor().construct(name, enabled, isPointProperty);
        }
        return pasteOptionHandles.v52PasteOptionItemPlainCtor().construct(name, enabled);
    }

    private Object constructAngleItem(
            final String name, final boolean enabled, final boolean isPointProperty, final boolean reflectAngle) {
        if (v53PasteOptionsAuthorized) {
            return pasteOptionHandles
                    .v53PasteOptionItemAngleCtor()
                    .construct(name, enabled, isPointProperty, reflectAngle);
        }
        return pasteOptionHandles.v52PasteOptionItemAngleCtor().construct(name, enabled, reflectAngle);
    }

    private Object constructPositionItem(
            final String name,
            final boolean enabled,
            final boolean isPointProperty,
            final Object hostAxis,
            final float axisPosition,
            final boolean adjustOrder) {
        if (v53PasteOptionsAuthorized) {
            return pasteOptionHandles
                    .v53PasteOptionItemPositionCtor()
                    .construct(name, enabled, isPointProperty, hostAxis, axisPosition, adjustOrder);
        }
        return pasteOptionHandles
                .v52PasteOptionItemPositionCtor()
                .construct(name, enabled, hostAxis, axisPosition, adjustOrder);
    }

    private TargetFormSnapshot captureTargetFormSnapshot(final Object hostObject, final String objectId) {
        final Object currentKeyform =
                pasteOptionHandles.controllableGetCurrentKeyform().invoke(hostObject);
        final Object currentKeyformClone;
        if (currentKeyform != null) {
            currentKeyformClone = pasteOptionHandles.copyableCopyDefault().invokeStatic(currentKeyform, null, 1, null);
            if (currentKeyformClone == null) {
                throw new IllegalStateException("Host keyform clone returned null for " + objectId);
            }
        } else {
            currentKeyformClone = null;
        }
        final Object interpolatedFormClone = interpolatedFormCloner.cloneInterpolatedForm(hostObject, objectId);
        return new TargetFormSnapshot(currentKeyform, currentKeyformClone, interpolatedFormClone);
    }

    private record TargetFormSnapshot(
            Object currentKeyform, Object currentKeyformClone, Object interpolatedFormClone) {}
}
