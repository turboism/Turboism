package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.CubismModel;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Package-private delegate for permission-checked drawable, deformer, glue, and art-path views. */
final class PermissionCheckedModelGeometryDelegate {

    private final PermissionCheckedFacadeSupport facade;
    private final PermissionCheckedModel ownerModel;
    private final Object wrapperOwner;
    private final CubismModel delegate;

    PermissionCheckedModelGeometryDelegate(
            final PermissionCheckedFacadeSupport facade,
            final PermissionCheckedModel ownerModel,
            final Object wrapperOwner,
            final CubismModel delegate) {
        this.facade = facade;
        this.ownerModel = ownerModel;
        this.wrapperOwner = wrapperOwner;
        this.delegate = delegate;
    }

    dev.turboism.sdk.cubism.model.Drawables drawables() {
        facade.requireModelRead("model.drawables");
        final dev.turboism.sdk.cubism.model.Drawables values = delegate.drawables();
        return new dev.turboism.sdk.cubism.model.Drawables() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Drawable> all() {
                facade.requireModelRead("model.drawables.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Drawable)
                                new PermissionCheckedDrawable(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawable find(final dev.turboism.sdk.cubism.id.ArtMeshId id) {
                facade.requireModelRead("model.drawables.find");
                return new PermissionCheckedDrawable(
                        facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtMeshSourceTriangulation previewSourceTriangulation(
                    final dev.turboism.sdk.cubism.model.ArtMeshGeometry geometry) {
                facade.requireModelRead("model.drawables.previewSourceTriangulation");
                return values.previewSourceTriangulation(Objects.requireNonNull(geometry, "geometry"));
            }

            @Override
            public void select(final List<dev.turboism.sdk.cubism.id.ArtMeshId> ids) {
                facade.requireModelWrite("model.drawables.select");
                final List<dev.turboism.sdk.cubism.id.ArtMeshId> checked =
                        List.copyOf(Objects.requireNonNull(ids, "ids"));
                facade.runSemanticConfirmed(
                        CubismOperation.CHANGE_SELECTION, delegate.id().value(), () -> values.select(checked));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawable create(
                    final String name,
                    final dev.turboism.sdk.cubism.model.Part parent,
                    final int index,
                    final dev.turboism.sdk.cubism.model.ArtMeshGeometry geometry) {
                facade.requireModelWrite("model.drawables.create");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent =
                        PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.Drawable created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_DRAWABLES,
                        delegate.id().value(),
                        () -> values.create(name, unwrappedParent, index, geometry));
                return new PermissionCheckedDrawable(facade, wrapperOwner, created);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawable createWithSourceGeometry(
                    final String name,
                    final dev.turboism.sdk.cubism.model.Part parent,
                    final int index,
                    final dev.turboism.sdk.cubism.model.ArtMeshGeometry sourceGeometry,
                    final List<dev.turboism.sdk.cubism.model.Point2> defaultPositions) {
                facade.requireModelWrite("model.drawables.createWithSourceGeometry");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent =
                        PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.Drawable created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_DRAWABLES,
                        delegate.id().value(),
                        () -> values.createWithSourceGeometry(
                                name, unwrappedParent, index, sourceGeometry, defaultPositions));
                return new PermissionCheckedDrawable(facade, wrapperOwner, created);
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.Drawable> createManyWithSourceGeometry(
                    final List<dev.turboism.sdk.cubism.model.Drawables.SourceGeometryRequest> requests) {
                facade.requireModelWrite("model.drawables.createManyWithSourceGeometry");
                final List<dev.turboism.sdk.cubism.model.Drawables.SourceGeometryRequest> checked =
                        List.copyOf(requests);
                final List<dev.turboism.sdk.cubism.model.Drawable> created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_DRAWABLES,
                        delegate.id().value(),
                        () -> values.createManyWithSourceGeometry(checked));
                return created.stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Drawable)
                                new PermissionCheckedDrawable(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Drawable createHitTest(
                    final dev.turboism.sdk.cubism.model.Drawables.HitTestArtMeshRequest request) {
                facade.requireModelWrite("model.drawables.createHitTest");
                final dev.turboism.sdk.cubism.model.Drawables.HitTestArtMeshRequest checked =
                        java.util.Objects.requireNonNull(request, "request");
                final dev.turboism.sdk.cubism.model.Drawable created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_DRAWABLES,
                        delegate.id().value(),
                        () -> values.createHitTest(checked));
                return new PermissionCheckedDrawable(facade, wrapperOwner, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Drawable drawable) {
                facade.requireModelWrite("model.drawables.remove");
                final dev.turboism.sdk.cubism.model.Drawable unwrapped =
                        PermissionCheckedUnwrappers.unwrapDrawable(drawable);
                facade.runVetoGuardedSemanticConfirmed(
                        delegate,
                        CubismOperation.MANAGE_DRAWABLES,
                        unwrapped.id().value(),
                        () -> values.remove(unwrapped));
            }
        };
    }

    dev.turboism.sdk.cubism.model.Deformers deformers() {
        facade.requireModelRead("model.deformers");
        final dev.turboism.sdk.cubism.model.Deformers values = delegate.deformers();
        return new dev.turboism.sdk.cubism.model.Deformers() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Deformer> all() {
                facade.requireModelRead("model.deformers.all");
                return values.all().stream()
                        .map(PermissionCheckedModelGeometryDelegate.this::wrapDeformer)
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Deformer find(final dev.turboism.sdk.cubism.id.DeformerId id) {
                facade.requireModelRead("model.deformers.find");
                return wrapDeformer(values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public dev.turboism.sdk.cubism.model.WarpDeformer createWarp(
                    final String name,
                    final dev.turboism.sdk.cubism.model.Part parent,
                    final int index,
                    final int rows,
                    final int columns) {
                facade.requireModelWrite("model.deformers.createWarp");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent =
                        PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.WarpDeformer created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_DEFORMERS,
                        delegate.id().value(),
                        () -> values.createWarp(name, unwrappedParent, index, rows, columns));
                return new PermissionCheckedWarpDeformer(facade, wrapperOwner, created);
            }

            @Override
            public dev.turboism.sdk.cubism.model.WarpDeformer createWarp(
                    final String name,
                    final dev.turboism.sdk.cubism.model.Part parent,
                    final int index,
                    final Optional<dev.turboism.sdk.cubism.id.DeformerId> target,
                    final dev.turboism.sdk.cubism.model.WarpGrid grid) {
                facade.requireModelWrite("model.deformers.createWarp");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent =
                        PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.WarpDeformer created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_DEFORMERS,
                        delegate.id().value(),
                        () -> values.createWarp(name, unwrappedParent, index, target, grid));
                return new PermissionCheckedWarpDeformer(facade, wrapperOwner, created);
            }

            @Override
            public dev.turboism.sdk.cubism.model.RotationDeformer createRotation(
                    final String name, final dev.turboism.sdk.cubism.model.Part parent, final int index) {
                facade.requireModelWrite("model.deformers.createRotation");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent =
                        PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.RotationDeformer created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_DEFORMERS,
                        delegate.id().value(),
                        () -> values.createRotation(name, unwrappedParent, index));
                return new PermissionCheckedRotationDeformer(facade, wrapperOwner, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Deformer deformer) {
                facade.requireModelWrite("model.deformers.remove");
                final dev.turboism.sdk.cubism.model.Deformer unwrapped =
                        PermissionCheckedUnwrappers.unwrapDeformer(wrapperOwner, deformer);
                facade.runVetoGuardedSemanticConfirmed(
                        delegate,
                        CubismOperation.MANAGE_DEFORMERS,
                        unwrapped.id().value(),
                        () -> values.remove(unwrapped));
            }

            @Override
            public void applyToChildren(final dev.turboism.sdk.cubism.model.Deformer deformer) {
                facade.requireModelWrite("model.deformers.applyToChildren");
                final dev.turboism.sdk.cubism.model.Deformer unwrapped =
                        PermissionCheckedUnwrappers.unwrapDeformer(wrapperOwner, deformer);
                facade.runVetoGuardedSemanticConfirmed(
                        delegate,
                        CubismOperation.MANAGE_DEFORMERS,
                        unwrapped.id().value(),
                        () -> values.applyToChildren(unwrapped));
            }

            @Override
            public dev.turboism.sdk.cubism.model.AutoCreateDeformersResult autoCreate(
                    final java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>
                            assignments) {
                facade.requireModelWrite("model.deformers.autoCreate");
                return facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_DEFORMERS,
                        delegate.id().value(),
                        () -> values.autoCreate(assignments));
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.DeformerContainmentReport> validateContainment() {
                facade.requireModelRead("model.deformers.validateContainment");
                return dev.turboism.sdk.cubism.model.DeformerContainmentValidator.validateAll(ownerModel);
            }
        };
    }

    private dev.turboism.sdk.cubism.model.Deformer wrapDeformer(final dev.turboism.sdk.cubism.model.Deformer value) {
        if (value instanceof dev.turboism.sdk.cubism.model.WarpDeformer warp) {
            return new PermissionCheckedWarpDeformer(facade, wrapperOwner, warp);
        }
        if (value instanceof dev.turboism.sdk.cubism.model.RotationDeformer rotation) {
            return new PermissionCheckedRotationDeformer(facade, wrapperOwner, rotation);
        }
        return new PermissionCheckedDeformer(facade, wrapperOwner, value);
    }

    dev.turboism.sdk.cubism.model.WarpDeformers warpDeformers() {
        facade.requireModelRead("model.warpDeformers");
        final dev.turboism.sdk.cubism.model.WarpDeformers values = delegate.warpDeformers();
        return new dev.turboism.sdk.cubism.model.WarpDeformers() {
            @Override
            public List<dev.turboism.sdk.cubism.model.WarpDeformer> all() {
                facade.requireModelRead("model.warpDeformers.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.WarpDeformer)
                                new PermissionCheckedWarpDeformer(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.WarpDeformer find(final dev.turboism.sdk.cubism.id.DeformerId id) {
                facade.requireModelRead("model.warpDeformers.find");
                return new PermissionCheckedWarpDeformer(
                        facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }
        };
    }

    dev.turboism.sdk.cubism.model.RotationDeformers rotationDeformers() {
        facade.requireModelRead("model.rotationDeformers");
        final dev.turboism.sdk.cubism.model.RotationDeformers values = delegate.rotationDeformers();
        return new dev.turboism.sdk.cubism.model.RotationDeformers() {
            @Override
            public List<dev.turboism.sdk.cubism.model.RotationDeformer> all() {
                facade.requireModelRead("model.rotationDeformers.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.RotationDeformer)
                                new PermissionCheckedRotationDeformer(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.RotationDeformer find(final dev.turboism.sdk.cubism.id.DeformerId id) {
                facade.requireModelRead("model.rotationDeformers.find");
                return new PermissionCheckedRotationDeformer(
                        facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }
        };
    }

    dev.turboism.sdk.cubism.model.Glues glues() {
        facade.requireModelRead("model.glues");
        final dev.turboism.sdk.cubism.model.Glues values = delegate.glues();
        return new dev.turboism.sdk.cubism.model.Glues() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Glue> all() {
                facade.requireModelRead("model.glues.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Glue) new PermissionCheckedGlue(facade, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glue find(final dev.turboism.sdk.cubism.model.GlueId id) {
                facade.requireModelRead("model.glues.find");
                return new PermissionCheckedGlue(facade, values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public java.util.Optional<String> providerVersion() {
                facade.requireModelRead("model.glues.providerVersion");
                return values.providerVersion();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glue create(
                    final String name,
                    final dev.turboism.sdk.cubism.id.ArtMeshId drawableA,
                    final dev.turboism.sdk.cubism.id.ArtMeshId drawableB) {
                facade.requireModelWrite("model.glues.create");
                final String checkedName = Objects.requireNonNull(name, "name");
                final dev.turboism.sdk.cubism.id.ArtMeshId checkedA = Objects.requireNonNull(drawableA, "drawableA");
                final dev.turboism.sdk.cubism.id.ArtMeshId checkedB = Objects.requireNonNull(drawableB, "drawableB");
                final dev.turboism.sdk.cubism.model.Glue created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_GLUES,
                        delegate.id().value(),
                        () -> values.create(checkedName, checkedA, checkedB));
                return new PermissionCheckedGlue(facade, created);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glue create(
                    final String name,
                    final dev.turboism.sdk.cubism.id.ArtMeshId drawableA,
                    final dev.turboism.sdk.cubism.id.ArtMeshId drawableB,
                    final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> vertexBindings) {
                facade.requireModelWrite("model.glues.create");
                final String checkedName = Objects.requireNonNull(name, "name");
                final dev.turboism.sdk.cubism.id.ArtMeshId checkedA = Objects.requireNonNull(drawableA, "drawableA");
                final dev.turboism.sdk.cubism.id.ArtMeshId checkedB = Objects.requireNonNull(drawableB, "drawableB");
                final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> checkedBindings =
                        Objects.requireNonNull(vertexBindings, "vertexBindings");
                final dev.turboism.sdk.cubism.model.Glue created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_GLUES,
                        delegate.id().value(),
                        () -> values.create(checkedName, checkedA, checkedB, checkedBindings));
                return new PermissionCheckedGlue(facade, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Glue glue) {
                facade.requireModelWrite("model.glues.remove");
                final dev.turboism.sdk.cubism.model.Glue target =
                        Objects.requireNonNull(glue, "glue") instanceof PermissionCheckedGlue wrapped
                                ? wrapped.delegate
                                : glue;
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.MANAGE_GLUES, target.id().value(), () -> values.remove(target));
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.GlueId id) {
                facade.requireModelWrite("model.glues.remove");
                final dev.turboism.sdk.cubism.model.GlueId checked = Objects.requireNonNull(id, "id");
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.MANAGE_GLUES, checked.value(), () -> values.remove(checked));
            }
        };
    }

    dev.turboism.sdk.cubism.model.ArtPaths artPaths() {
        facade.requireModelRead("model.artPaths");
        final dev.turboism.sdk.cubism.model.ArtPaths values = delegate.artPaths();
        return new dev.turboism.sdk.cubism.model.ArtPaths() {
            @Override
            public List<dev.turboism.sdk.cubism.model.ArtPath> all() {
                facade.requireModelRead("model.artPaths.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.ArtPath)
                                new PermissionCheckedArtPath(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPath find(final dev.turboism.sdk.cubism.id.ArtPathId id) {
                facade.requireModelRead("model.artPaths.find");
                return new PermissionCheckedArtPath(
                        facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ArtPathBrushPreset> brushes() {
                facade.requireModelRead("model.artPaths.brushes");
                return values.brushes();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathBrushPreset createBrush(
                    final dev.turboism.sdk.cubism.model.ArtPathBrushSpec spec) {
                facade.requireModelWrite("model.artPaths.createBrush");
                final dev.turboism.sdk.cubism.model.ArtPathBrushSpec targetSpec = Objects.requireNonNull(spec, "spec");
                return facade.runVetoGuardedSemantic(
                        values,
                        CubismOperation.CREATE_ART_PATH_BRUSH,
                        targetSpec.name().orElse("brush"),
                        () -> values.createBrush(targetSpec),
                        Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathBrushPreset updateBrush(
                    final String brushGuid, final dev.turboism.sdk.cubism.model.ArtPathBrushSpec spec) {
                facade.requireModelWrite("model.artPaths.updateBrush");
                final String targetGuid = Objects.requireNonNull(brushGuid, "brushGuid");
                final dev.turboism.sdk.cubism.model.ArtPathBrushSpec targetSpec = Objects.requireNonNull(spec, "spec");
                return facade.runVetoGuardedSemantic(
                        values,
                        CubismOperation.UPDATE_ART_PATH_BRUSH,
                        targetGuid,
                        () -> values.updateBrush(targetGuid, targetSpec),
                        Objects::nonNull);
            }

            @Override
            public void removeBrush(final String brushGuid) {
                facade.requireModelWrite("model.artPaths.removeBrush");
                final String targetGuid = Objects.requireNonNull(brushGuid, "brushGuid");
                facade.runVetoGuardedSemanticConfirmed(
                        values,
                        CubismOperation.DELETE_ART_PATH_BRUSH,
                        targetGuid,
                        () -> values.removeBrush(targetGuid));
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting defaultBrushSetting() {
                facade.requireModelRead("model.artPaths.defaultBrushSetting");
                return values.defaultBrushSetting();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting setDefaultBrushSetting(
                    final dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting setting) {
                facade.requireModelWrite("model.artPaths.setDefaultBrushSetting");
                final dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting target =
                        Objects.requireNonNull(setting, "setting");
                return facade.runVetoGuardedSemantic(
                        values,
                        CubismOperation.SET_ART_PATH_DEFAULT_BRUSH_SETTING,
                        "default-brush",
                        () -> values.setDefaultBrushSetting(target),
                        Objects::nonNull);
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult pickLineInfo(
                    final dev.turboism.sdk.cubism.id.ArtMeshId artMeshId,
                    final dev.turboism.sdk.cubism.model.Point2 startPoint,
                    final dev.turboism.sdk.cubism.model.Point2 endPoint,
                    final dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam param) {
                facade.requireModelRead("model.artPaths.pickLineInfo");
                return values.pickLineInfo(
                        Objects.requireNonNull(artMeshId, "artMeshId"),
                        Objects.requireNonNull(startPoint, "startPoint"),
                        Objects.requireNonNull(endPoint, "endPoint"),
                        Objects.requireNonNull(param, "param"));
            }

            @Override
            public java.util.Optional<String> providerVersion() {
                facade.requireModelRead("model.artPaths.providerVersion");
                return values.providerVersion();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPath create(
                    final String name,
                    final java.util.Optional<dev.turboism.sdk.cubism.model.ModelObjectReference> parent,
                    final dev.turboism.sdk.cubism.model.ArtPathGeometry geometry) {
                facade.requireModelWrite("model.artPaths.create");
                final String targetName = Objects.requireNonNull(name, "name");
                final dev.turboism.sdk.cubism.model.ArtPath created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.CREATE_ART_PATH,
                        targetName,
                        () -> values.create(targetName, parent, geometry),
                        Objects::nonNull);
                return new PermissionCheckedArtPath(facade, wrapperOwner, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.ArtPath artPath) {
                facade.requireModelWrite("model.artPaths.remove");
                final dev.turboism.sdk.cubism.model.ArtPath target =
                        Objects.requireNonNull(artPath, "artPath") instanceof PermissionCheckedArtPath wrapped
                                ? wrapped.delegate
                                : artPath;
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.DELETE_ART_PATH, target.id().value(), () -> values.remove(target));
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.id.ArtPathId id) {
                facade.requireModelWrite("model.artPaths.remove");
                final dev.turboism.sdk.cubism.id.ArtPathId targetId = Objects.requireNonNull(id, "id");
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.DELETE_ART_PATH, targetId.value(), () -> values.remove(targetId));
            }
        };
    }
}
