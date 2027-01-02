package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.AliasKeyform;
import dev.turboism.sdk.cubism.model.AliasKeyformValues;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshKeyform;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformValues;
import dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathKeyform;
import dev.turboism.sdk.cubism.model.ArtPathKeyformValues;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueKeyform;
import dev.turboism.sdk.cubism.model.GlueKeyformValues;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartKeyform;
import dev.turboism.sdk.cubism.model.PartKeyformValues;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationKeyformForm;
import dev.turboism.sdk.cubism.model.RotationKeyformValues;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import dev.turboism.sdk.cubism.model.WarpKeyformValues;
import dev.turboism.sdk.cubism.modeling.KeyformEditLifecycleEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Custom keyform wrapper hooks invoked by generated permission-checked Cubism entity wrappers. */
final class PermissionCheckedKeyformHooks {

    private PermissionCheckedKeyformHooks() {}

    static ArtMeshKeyform ordinaryKeyform(
            final PermissionCheckedFacadeSupport facade,
            final Drawable delegate,
            final List<ArtMeshAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("artMesh.ordinaryKeyform");
        return PermissionCheckedWrappers.wrapArtMeshKeyform(
                facade, delegate, coordinates, delegate.ordinaryKeyform(coordinates));
    }

    static ArtMeshMorphKeyform morphKeyform(
            final PermissionCheckedFacadeSupport facade,
            final Drawable delegate,
            final String parameterGuid,
            final float keyValue) {
        facade.requireModelRead("artMesh.morphKeyform");
        return permissionCheckedMorphKeyform(facade, delegate, delegate.morphKeyform(parameterGuid, keyValue));
    }

    static ArtMeshMorphKeyform createMorphKeyform(
            final PermissionCheckedFacadeSupport facade,
            final Drawable delegate,
            final String parameterGuid,
            final float keyValue) {
        facade.requireModelWrite("artMesh.createMorphKeyform");
        if (Objects.requireNonNull(parameterGuid, "parameterGuid").isBlank()
                || !Float.isFinite(keyValue)
                || keyValue <= 0f
                || keyValue > 1f) {
            throw new IllegalArgumentException("a native parameter GUID and positive morph key are required");
        }
        final var created = new ArtMeshMorphKeyform[1];
        facade.runSemantic(
                CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM,
                delegate.id().value() + ":" + parameterGuid + ":" + Float.toString(keyValue),
                delegate::authoringSnapshot,
                () -> created[0] = delegate.createMorphKeyform(parameterGuid, keyValue));
        return permissionCheckedMorphKeyform(
                facade, delegate, Objects.requireNonNull(created[0], "created morph keyform"));
    }

    static GlueKeyform ordinaryKeyform(
            final PermissionCheckedFacadeSupport facade,
            final Glue delegate,
            final List<GlueAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("glue.ordinaryKeyform");
        final var target = delegate.ordinaryKeyform(coordinates);
        return new GlueKeyform() {
            @Override
            public List<GlueAuthoringSnapshot.Coordinate> coordinates() {
                facade.requireModelRead("glue.ordinaryKeyform.coordinates");
                return target.coordinates();
            }

            @Override
            public GlueAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("glue.ordinaryKeyform.snapshot");
                return target.snapshot();
            }

            @Override
            public boolean defaultKeyform() {
                facade.requireModelRead("glue.ordinaryKeyform.defaultKeyform");
                return target.defaultKeyform();
            }

            @Override
            public void setIntensity(final float intensity) {
                facade.requireModelWrite("glue.ordinaryKeyform.setIntensity");
                facade.runSemantic(
                        CubismOperation.UPDATE_GLUE_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setIntensity(intensity));
            }
        };
    }

    static PartKeyform ordinaryKeyform(
            final PermissionCheckedFacadeSupport facade,
            final Part delegate,
            final List<PartAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("part.ordinaryKeyform");
        return PermissionCheckedWrappers.wrapPartKeyform(
                facade, delegate, coordinates, delegate.ordinaryKeyform(coordinates));
    }

    static AliasKeyform ordinaryKeyform(
            final PermissionCheckedFacadeSupport facade,
            final Alias delegate,
            final List<AliasAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("alias.ordinaryKeyform");
        final AliasKeyform target = delegate.ordinaryKeyform(coordinates);
        return new AliasKeyform() {
            @Override
            public List<AliasAuthoringSnapshot.Coordinate> coordinates() {
                facade.requireModelRead("alias.ordinaryKeyform.coordinates");
                return target.coordinates();
            }

            @Override
            public AliasAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("alias.ordinaryKeyform.snapshot");
                return target.snapshot();
            }

            @Override
            public boolean defaultKeyform() {
                facade.requireModelRead("alias.ordinaryKeyform.defaultKeyform");
                return target.defaultKeyform();
            }

            @Override
            public void setOpacity(final float opacity) {
                facade.requireModelWrite("alias.ordinaryKeyform.setOpacity");
                facade.runSemantic(
                        CubismOperation.UPDATE_ALIAS_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setOpacity(opacity));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                facade.requireModelWrite("alias.ordinaryKeyform.setDrawOrder");
                facade.runSemantic(
                        CubismOperation.UPDATE_ALIAS_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setDrawOrder(drawOrder));
            }

            @Override
            public void setMultiplyColor(final Color color) {
                facade.requireModelWrite("alias.ordinaryKeyform.setMultiplyColor");
                final Color checked = Objects.requireNonNull(color, "color");
                facade.runSemantic(
                        CubismOperation.UPDATE_ALIAS_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setMultiplyColor(checked));
            }

            @Override
            public void setScreenColor(final Color color) {
                facade.requireModelWrite("alias.ordinaryKeyform.setScreenColor");
                final Color checked = Objects.requireNonNull(color, "color");
                facade.runSemantic(
                        CubismOperation.UPDATE_ALIAS_PROPERTIES,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setScreenColor(checked));
            }
        };
    }

    static ArtPathKeyform ordinaryKeyform(
            final PermissionCheckedFacadeSupport facade,
            final ArtPath delegate,
            final List<ArtPathAuthoringSnapshot.Coordinate> coordinates) {
        facade.requireModelRead("artPath.ordinaryKeyform");
        final ArtPathKeyform target = delegate.ordinaryKeyform(coordinates);
        return new ArtPathKeyform() {
            @Override
            public List<ArtPathAuthoringSnapshot.Coordinate> coordinates() {
                facade.requireModelRead("artPath.ordinaryKeyform.coordinates");
                return target.coordinates();
            }

            @Override
            public ArtPathAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("artPath.ordinaryKeyform.snapshot");
                return target.snapshot();
            }

            @Override
            public boolean defaultKeyform() {
                facade.requireModelRead("artPath.ordinaryKeyform.defaultKeyform");
                return target.defaultKeyform();
            }

            @Override
            public void setControlPoints(final List<ArtPathPoint> controlPoints) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setControlPoints");
                final List<ArtPathPoint> input = List.copyOf(controlPoints);
                facade.runSemantic(
                        CubismOperation.SET_ART_PATH_CONTROL_POINTS,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setControlPoints(input));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setDrawOrder");
                facade.runSemantic(
                        CubismOperation.SET_ART_PATH_DRAW_ORDER,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setDrawOrder(drawOrder));
            }

            @Override
            public void setOpacity(final float opacity) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setOpacity");
                facade.runSemantic(
                        CubismOperation.SET_ART_PATH_OPACITY,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setOpacity(opacity));
            }

            @Override
            public void setMultiplyColor(final Color color) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setMultiplyColor");
                final Color input = Objects.requireNonNull(color, "color");
                facade.runSemantic(
                        CubismOperation.SET_ART_PATH_MULTIPLY_COLOR,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setMultiplyColor(input));
            }

            @Override
            public void setScreenColor(final Color color) {
                facade.requireModelWrite("artPath.ordinaryKeyform.setScreenColor");
                final Color input = Objects.requireNonNull(color, "color");
                facade.runSemantic(
                        CubismOperation.SET_ART_PATH_SCREEN_COLOR,
                        delegate.id().value(),
                        delegate::authoringSnapshot,
                        () -> target.setScreenColor(input));
            }
        };
    }

    private static ArtMeshMorphKeyform permissionCheckedMorphKeyform(
            final PermissionCheckedFacadeSupport facade, final Drawable delegate, final ArtMeshMorphKeyform target) {
        return new ArtMeshMorphKeyform() {
            @Override
            public String parameterGuid() {
                facade.requireModelRead("artMesh.morphKeyform.parameterGuid");
                return target.parameterGuid();
            }

            @Override
            public float keyValue() {
                facade.requireModelRead("artMesh.morphKeyform.keyValue");
                return target.keyValue();
            }

            @Override
            public ArtMeshAuthoringSnapshot.Form snapshot() {
                facade.requireModelRead("artMesh.morphKeyform.snapshot");
                return target.snapshot();
            }

            @Override
            public ArtMeshAuthoringSnapshot.Form baseSnapshot() {
                facade.requireModelRead("artMesh.morphKeyform.baseSnapshot");
                return target.baseSnapshot();
            }

            @Override
            public void setPositions(final List<Point2> positions) {
                facade.requireModelWrite("artMesh.morphKeyform.setPositions");
                final var input = List.copyOf(positions);
                facade.runSemantic(
                        CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_POSITIONS,
                        delegate.id().value() + ":" + target.snapshot().formGuid(),
                        target::snapshot,
                        () -> target.setPositions(input));
            }

            @Override
            public void setDrawOrder(final int drawOrder) {
                facade.requireModelWrite("artMesh.morphKeyform.setDrawOrder");
                if (drawOrder < 0 || drawOrder > 1000) {
                    throw new IllegalArgumentException("keyform draw order must be between 0 and 1000");
                }
                facade.runSemantic(
                        CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_DRAW_ORDER,
                        delegate.id().value() + ":" + target.snapshot().formGuid(),
                        target::snapshot,
                        () -> target.setDrawOrder(drawOrder));
            }
        };
    }

    static void setOrdinaryKeyformValues(
            final PermissionCheckedFacadeSupport facade,
            final Alias delegate,
            final AliasAuthoringSnapshot expected,
            final List<AliasKeyformValues> edits) {
        facade.requireModelWrite("alias.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        facade.runSemantic(
                CubismOperation.UPDATE_ALIAS_PROPERTIES,
                delegate.id().value(),
                delegate::authoringSnapshot,
                () -> delegate.setOrdinaryKeyformValues(expected, input));
    }

    static void setOrdinaryKeyformValues(
            final PermissionCheckedFacadeSupport facade,
            final ArtPath delegate,
            final ArtPathAuthoringSnapshot expected,
            final List<ArtPathKeyformValues> edits) {
        facade.requireModelWrite("artPath.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        facade.runSemantic(
                CubismOperation.SET_ART_PATH_CONTROL_POINTS,
                delegate.id().value(),
                delegate::authoringSnapshot,
                () -> delegate.setOrdinaryKeyformValues(expected, input));
    }

    static void setOrdinaryKeyformPositions(
            final PermissionCheckedFacadeSupport facade,
            final Drawable delegate,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> edits) {
        facade.requireModelWrite("artMesh.setOrdinaryKeyformPositions");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemantic(
                events,
                CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS_BATCH,
                entityId,
                delegate::authoringSnapshot,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_POSITIONS,
                        Optional.empty(),
                        input.size(),
                        delegate::authoringSnapshot,
                        () -> delegate.setOrdinaryKeyformPositions(expected, input)));
    }

    static void setOrdinaryKeyformDrawOrders(
            final PermissionCheckedFacadeSupport facade,
            final Drawable delegate,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformDrawOrder> edits) {
        facade.requireModelWrite("artMesh.setOrdinaryKeyformDrawOrders");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemantic(
                events,
                CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDERS_BATCH,
                entityId,
                delegate::authoringSnapshot,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_DRAW_ORDER,
                        Optional.empty(),
                        input.size(),
                        delegate::authoringSnapshot,
                        () -> delegate.setOrdinaryKeyformDrawOrders(expected, input)));
    }

    static void setOrdinaryKeyforms(
            final PermissionCheckedFacadeSupport facade,
            final Drawable delegate,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformPositions> positions,
            final List<ArtMeshKeyformDrawOrder> drawOrders) {
        facade.requireModelWrite("artMesh.setOrdinaryKeyforms");
        final var input = List.copyOf(positions);
        final var orders = List.copyOf(drawOrders);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemantic(
                events,
                CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                entityId,
                delegate::authoringSnapshot,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_KEYFORMS,
                        Optional.empty(),
                        input.size() + orders.size(),
                        delegate::authoringSnapshot,
                        () -> delegate.setOrdinaryKeyforms(expected, input, orders)));
    }

    static void setOrdinaryKeyformValues(
            final PermissionCheckedFacadeSupport facade,
            final Drawable delegate,
            final ArtMeshAuthoringSnapshot expected,
            final List<ArtMeshKeyformValues> edits) {
        facade.requireModelWrite("artMesh.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemantic(
                events,
                CubismOperation.SET_DRAWABLE_KEYFORMS_BATCH,
                entityId,
                delegate::authoringSnapshot,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        input.size(),
                        delegate::authoringSnapshot,
                        () -> delegate.setOrdinaryKeyformValues(expected, input)));
    }

    static void setOrdinaryKeyformValues(
            final PermissionCheckedFacadeSupport facade,
            final Glue delegate,
            final GlueAuthoringSnapshot expected,
            final List<GlueKeyformValues> edits) {
        facade.requireModelWrite("glue.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        facade.runSemantic(
                CubismOperation.UPDATE_GLUE_PROPERTIES,
                delegate.id().value(),
                delegate::authoringSnapshot,
                () -> delegate.setOrdinaryKeyformValues(expected, input));
    }

    static void setOrdinaryKeyformValues(
            final PermissionCheckedFacadeSupport facade,
            final Part delegate,
            final PartAuthoringSnapshot expected,
            final List<PartKeyformValues> edits) {
        facade.requireModelWrite("part.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        final var events = facade.partLifecycle().keyformEditEvents();
        final String entityId = delegate.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.UPDATE_PART_COMPOSITING,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.PART,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        input.size(),
                        () -> delegate.setOrdinaryKeyformValues(expected, input)));
    }

    static void setOrdinaryKeyformForms(
            final PermissionCheckedFacadeSupport facade,
            final RotationDeformer rotation,
            final RotationAuthoringSnapshot expected,
            final List<RotationKeyformForm> edits) {
        facade.requireModelWrite("rotationDeformer.setOrdinaryKeyformForms");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = rotation.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_ROTATION_KEYFORM_FORMS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ROTATION_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_FORMS,
                        Optional.empty(),
                        input.size(),
                        () -> rotation.setOrdinaryKeyformForms(expected, input)));
    }

    static void setOrdinaryKeyformValues(
            final PermissionCheckedFacadeSupport facade,
            final RotationDeformer rotation,
            final RotationAuthoringSnapshot expected,
            final List<RotationKeyformValues> edits) {
        facade.requireModelWrite("rotationDeformer.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = rotation.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_ROTATION_KEYFORM_FORMS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.ROTATION_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        input.size(),
                        () -> rotation.setOrdinaryKeyformValues(expected, input)));
    }

    static void createMorphKeyform(
            final PermissionCheckedFacadeSupport facade,
            final RotationDeformer rotation,
            final ParameterId parameterId,
            final float keyValue,
            final RotationDeformerForm absoluteForm) {
        facade.requireModelWrite("rotationDeformer.createMorphKeyform");
        Objects.requireNonNull(parameterId, "parameterId");
        Objects.requireNonNull(absoluteForm, "absoluteForm");
        if (!Float.isFinite(keyValue)) throw new IllegalArgumentException("finite morph key required");
        facade.runSemantic(
                CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
                rotation.id().value() + ":" + parameterId.value() + ":" + Float.toString(keyValue),
                rotation::morphSnapshot,
                () -> rotation.createMorphKeyform(parameterId, keyValue, absoluteForm));
    }

    static void setCurrentKeyformCanvasPositions(
            final PermissionCheckedFacadeSupport facade,
            final WarpDeformer warp,
            final WarpEvaluationSnapshot expected,
            final List<Point2> canvasControlPoints) {
        facade.requireModelWrite("warpDeformer.setCurrentKeyformCanvasPositions");
        final var input = List.copyOf(canvasControlPoints);
        final var coordinator = facade.editorObjectLifecycle().deformer();
        facade.runVetoGuardedSemanticConfirmed(
                coordinator,
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                warp.id().value(),
                () -> coordinator.setCurrentKeyformCanvasPositions(
                        warp, input, effective -> warp.setCurrentKeyformCanvasPositions(expected, effective)));
    }

    static void setOrdinaryKeyformPositions(
            final PermissionCheckedFacadeSupport facade,
            final WarpDeformer warp,
            final WarpAuthoringSnapshot expected,
            final List<WarpKeyformPositions> edits) {
        facade.requireModelWrite("warpDeformer.setOrdinaryKeyformPositions");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = warp.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.WARP_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_POSITIONS,
                        Optional.empty(),
                        input.size(),
                        () -> warp.setOrdinaryKeyformPositions(expected, input)));
    }

    static void setOrdinaryKeyformCanvasPositions(
            final PermissionCheckedFacadeSupport facade,
            final WarpDeformer warp,
            final WarpAuthoringSnapshot expected,
            final List<WarpKeyformPositions> edits) {
        facade.requireModelWrite("warpDeformer.setOrdinaryKeyformCanvasPositions");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = warp.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.WARP_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_CANVAS_POSITIONS,
                        Optional.empty(),
                        input.size(),
                        () -> warp.setOrdinaryKeyformCanvasPositions(expected, input)));
    }

    static void setOrdinaryKeyformValues(
            final PermissionCheckedFacadeSupport facade,
            final WarpDeformer warp,
            final WarpAuthoringSnapshot expected,
            final List<WarpKeyformValues> edits) {
        facade.requireModelWrite("warpDeformer.setOrdinaryKeyformValues");
        final var input = List.copyOf(edits);
        final var events = facade.editorObjectLifecycle().keyformEditEvents();
        final String entityId = warp.id().value();
        facade.runVetoGuardedSemanticConfirmed(
                events,
                CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH,
                entityId,
                () -> events.runVoidLifecycle(
                        KeyformEditLifecycleEvent.EntityKind.WARP_DEFORMER,
                        entityId,
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        input.size(),
                        () -> warp.setOrdinaryKeyformValues(expected, input)));
    }

    static void createOpacityMorphKeyform(
            final PermissionCheckedFacadeSupport facade,
            final WarpDeformer warp,
            final ParameterId parameterId,
            final float keyValue,
            final float absoluteOpacity) {
        facade.requireModelWrite("warpDeformer.createOpacityMorphKeyform");
        if (Objects.requireNonNull(parameterId, "parameterId").value().isBlank()
                || !Float.isFinite(keyValue)
                || !Float.isFinite(absoluteOpacity)
                || absoluteOpacity < 0f
                || absoluteOpacity > 1f) throw new IllegalArgumentException("invalid Warp opacity morph key");
        facade.runSemantic(
                CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM,
                warp.id().value() + ":" + parameterId.value() + ":" + Float.toString(keyValue),
                warp::morphSnapshot,
                () -> warp.createOpacityMorphKeyform(parameterId, keyValue, absoluteOpacity));
    }

    static void createMorphKeyform(
            final PermissionCheckedFacadeSupport facade,
            final WarpDeformer warp,
            final ParameterId parameterId,
            final float keyValue,
            final List<Point2> controls) {
        facade.requireModelWrite("warpDeformer.createMorphKeyform");
        Objects.requireNonNull(parameterId, "parameterId");
        final var input = List.copyOf(controls);
        if (!Float.isFinite(keyValue) || input.isEmpty())
            throw new IllegalArgumentException("finite morph key and non-empty controls required");
        facade.runSemantic(
                CubismOperation.CREATE_WARP_MORPH_KEYFORM,
                warp.id().value() + ":" + parameterId.value() + ":" + Float.toString(keyValue),
                warp::morphSnapshot,
                () -> warp.createMorphKeyform(parameterId, keyValue, input));
    }
}
