package dev.turboism.adapter.cubism.model;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.service.query.ModelObjectDeletePreview;
import dev.turboism.sdk.cubism.service.query.ModelObjectDeletePreviewRequest;
import dev.turboism.sdk.cubism.service.query.ModelObjectReferenceGraph;
import dev.turboism.sdk.cubism.service.query.ModelObjectStateToken;
import dev.turboism.sdk.cubism.service.query.ModelReferencePage;
import dev.turboism.sdk.cubism.service.query.ModelReferenceQuery;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Permission-checked automation service backed by the active natural Editor model API. */
public final class RuntimeModelObjectService implements ModelObjectService {

    private final CubismModelAccess modelAccess;
    private final PermissionChecker permissions;
    private final BooleanSupplier activeScope;
    private final RuntimeModelObjectCreateProvider createProvider;
    private final ModelObjectLifecycleEvents lifecycleEvents;
    private final Supplier<Optional<ModelObjectStateToken>> stateTokenSupplier;

    /**
     * Creates a new {@code RuntimeModelObjectService} instance.
     *
     * @param modelAccess the model access
     * @param permissions the permissions
     * @param activeScope the active scope
     */
    public RuntimeModelObjectService(
            final CubismModelAccess modelAccess,
            final PermissionChecker permissions,
            final BooleanSupplier activeScope) {
        this(modelAccess, permissions, activeScope, new ModelObjectLifecycleEvents(), Optional::empty);
    }

    /**
     * Creates a model-object service with an explicit lifecycle event publisher.
     *
     * @param modelAccess backing Cubism model access
     * @param permissions permission checker for model-object operations
     * @param activeScope supplier indicating whether the plugin scope is active
     * @param lifecycleEvents lifecycle event publisher for model-object mutations
     */
    public RuntimeModelObjectService(
            final CubismModelAccess modelAccess,
            final PermissionChecker permissions,
            final BooleanSupplier activeScope,
            final ModelObjectLifecycleEvents lifecycleEvents) {
        this(modelAccess, permissions, activeScope, lifecycleEvents, Optional::empty);
    }

    /**
     * Creates a model-object service with explicit lifecycle event publishing and compare-and-swap
     * state token capture for read-only previews.
     *
     * @param modelAccess backing Cubism model access
     * @param permissions permission checker for model-object operations
     * @param activeScope supplier indicating whether the plugin scope is active
     * @param lifecycleEvents lifecycle event publisher for model-object mutations
     * @param stateTokenSupplier supplier of the active document/model/history state token
     */
    public RuntimeModelObjectService(
            final CubismModelAccess modelAccess,
            final PermissionChecker permissions,
            final BooleanSupplier activeScope,
            final ModelObjectLifecycleEvents lifecycleEvents,
            final Supplier<Optional<ModelObjectStateToken>> stateTokenSupplier) {
        this.modelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.activeScope = Objects.requireNonNull(activeScope, "activeScope");
        this.createProvider = modelAccess instanceof RuntimeModelObjectCreateProvider provider ? provider : null;
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
        this.stateTokenSupplier = Objects.requireNonNull(stateTokenSupplier, "stateTokenSupplier");
    }

    @Override
    public boolean isAvailable() {
        return modelAccess.isAvailable();
    }

    @Override
    public List<ModelObjectDescriptor> list() {
        requireRead("modelObjects.list");
        return translate("List model objects", () -> list(activeModel()));
    }

    @Override
    public ModelObjectDeletePreview previewDelete(final ModelObjectDeletePreviewRequest request) {
        requireRead("modelObjects.previewDelete");
        final ModelObjectDeletePreviewRequest checked = Objects.requireNonNull(request, "request");
        return translate("Preview delete model object", () -> {
            final Optional<ModelObjectStateToken> token = captureStateToken();
            return ModelObjectReferenceGraph.fromModel(activeModel()).previewDelete(checked, token);
        });
    }

    @Override
    public ModelReferencePage queryRelations(final ModelReferenceQuery query) {
        requireRead("modelObjects.queryRelations");
        final ModelReferenceQuery checked = Objects.requireNonNull(query, "query");
        return translate(
                "Query model object relations",
                () -> ModelObjectReferenceGraph.fromModel(activeModel()).queryRelations(checked));
    }

    @Override
    public ModelObjectDescriptor rename(final ModelObjectReference target, final String name) {
        requireWrite("modelObjects.rename");
        final ModelObjectReference checkedTarget = Objects.requireNonNull(target, "target");
        final String checkedName = normalizeName(name);
        final Optional<ModelObjectReference> targetOpt = Optional.of(checkedTarget);
        final Optional<String> requestedName = Optional.of(checkedName);
        final Optional<String> vetoReason = lifecycleEvents.veto(
                ModelObjectLifecycleEvent.Operation.RENAME,
                checkedTarget.kind(),
                targetOpt,
                Optional.empty(),
                Optional.empty(),
                requestedName);
        if (vetoReason.isPresent()) {
            throw vetoed("Rename model object", vetoReason.orElseThrow());
        }
        lifecycleEvents.before(
                ModelObjectLifecycleEvent.Operation.RENAME,
                checkedTarget.kind(),
                targetOpt,
                Optional.empty(),
                Optional.empty(),
                requestedName);
        boolean succeeded = false;
        String summary = null;
        try {
            final ModelObjectDescriptor descriptor =
                    lifecycleEvents.runWithinActiveScope(() -> translate("Rename model object", () -> {
                        final CubismModel model = activeModel();
                        switch (checkedTarget.kind()) {
                            case PART ->
                                model.parts()
                                        .find(new PartId(checkedTarget.id()))
                                        .setName(checkedName);
                            case ART_MESH ->
                                model.drawables()
                                        .find(new ArtMeshId(checkedTarget.id()))
                                        .setName(checkedName);
                            case WARP_DEFORMER ->
                                model.warpDeformers()
                                        .find(new DeformerId(checkedTarget.id()))
                                        .setName(checkedName);
                            case ROTATION_DEFORMER ->
                                model.rotationDeformers()
                                        .find(new DeformerId(checkedTarget.id()))
                                        .setName(checkedName);
                            case GLUE ->
                                model.glues()
                                        .find(new GlueId(checkedTarget.id()))
                                        .setName(checkedName);
                            case ART_PATH ->
                                model.artPaths()
                                        .find(new ArtPathId(checkedTarget.id()))
                                        .setName(checkedName);
                            case ALIAS ->
                                model.aliases()
                                        .find(new AliasId(checkedTarget.id()))
                                        .setName(checkedName);
                        }
                        return describe(model, checkedTarget);
                    }));
            succeeded = true;
            summary = descriptor.name();
            lifecycleEvents.on(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    checkedTarget.kind(),
                    targetOpt,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(summary));
            return descriptor;
        } catch (RuntimeException failure) {
            summary = failure.getMessage();
            throw failure;
        } finally {
            lifecycleEvents.after(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    checkedTarget.kind(),
                    targetOpt,
                    Optional.empty(),
                    Optional.empty(),
                    succeeded,
                    Optional.ofNullable(summary));
        }
    }

    @Override
    public ModelObjectDescriptor reparent(
            final ModelObjectReference target, final ModelObjectReference parent, final int index) {
        requireWrite("modelObjects.reparent");
        final ModelObjectReference checkedTarget = Objects.requireNonNull(target, "target");
        final ModelObjectReference checkedParent = Objects.requireNonNull(parent, "parent");
        final Optional<ModelObjectReference> targetOpt = Optional.of(checkedTarget);
        final Optional<ModelObjectReference> parentOpt = Optional.of(checkedParent);
        final Optional<String> vetoReason = lifecycleEvents.veto(
                ModelObjectLifecycleEvent.Operation.REPARENT,
                checkedTarget.kind(),
                targetOpt,
                parentOpt,
                Optional.empty(),
                Optional.empty());
        if (vetoReason.isPresent()) {
            throw vetoed("Reparent model object", vetoReason.orElseThrow());
        }
        lifecycleEvents.before(
                ModelObjectLifecycleEvent.Operation.REPARENT,
                checkedTarget.kind(),
                targetOpt,
                parentOpt,
                Optional.empty(),
                Optional.empty());
        boolean succeeded = false;
        String summary = null;
        try {
            final ModelObjectDescriptor descriptor = lifecycleEvents.runWithinActiveScope(() -> translate(
                    "Reparent model object", () -> reparent(activeModel(), checkedTarget, checkedParent, index)));
            succeeded = true;
            summary = descriptor.name();
            lifecycleEvents.on(
                    ModelObjectLifecycleEvent.Operation.REPARENT,
                    checkedTarget.kind(),
                    targetOpt,
                    descriptor.parent(),
                    Optional.empty(),
                    Optional.of(summary));
            return descriptor;
        } catch (RuntimeException failure) {
            summary = failure.getMessage();
            throw failure;
        } finally {
            lifecycleEvents.after(
                    ModelObjectLifecycleEvent.Operation.REPARENT,
                    checkedTarget.kind(),
                    targetOpt,
                    parentOpt,
                    Optional.empty(),
                    succeeded,
                    Optional.ofNullable(summary));
        }
    }

    @Override
    public ModelObjectDescriptor create(final ModelObjectCreateRequest request) {
        requireWrite("modelObjects.create");
        final ModelObjectCreateRequest checked = Objects.requireNonNull(request, "request");
        final Optional<String> requestedName = Optional.of(checked.name());
        final Optional<String> vetoReason = lifecycleEvents.veto(
                ModelObjectLifecycleEvent.Operation.CREATE,
                checked.kind(),
                Optional.empty(),
                checked.parent(),
                Optional.empty(),
                requestedName);
        if (vetoReason.isPresent()) {
            throw vetoed("Create model object", vetoReason.orElseThrow());
        }
        lifecycleEvents.before(
                ModelObjectLifecycleEvent.Operation.CREATE,
                checked.kind(),
                Optional.empty(),
                checked.parent(),
                Optional.empty(),
                requestedName);
        boolean succeeded = false;
        Optional<ModelObjectReference> createdRef = Optional.empty();
        Optional<ModelObjectReference> settledParent = checked.parent();
        String summary = null;
        try {
            final ModelObjectDescriptor descriptor =
                    lifecycleEvents.runWithinActiveScope(() -> translate("Create model object", () -> {
                        if (createProvider != null) {
                            createProvider.requireCreateSupported(checked);
                        }
                        return create(activeModel(), checked);
                    }));
            succeeded = true;
            createdRef = Optional.of(descriptor.reference());
            settledParent = descriptor.parent();
            summary = descriptor.name();
            lifecycleEvents.on(
                    ModelObjectLifecycleEvent.Operation.CREATE,
                    checked.kind(),
                    createdRef,
                    settledParent,
                    Optional.empty(),
                    Optional.of(summary));
            return descriptor;
        } catch (RuntimeException failure) {
            summary = failure.getMessage();
            throw failure;
        } finally {
            lifecycleEvents.after(
                    ModelObjectLifecycleEvent.Operation.CREATE,
                    checked.kind(),
                    createdRef,
                    settledParent,
                    Optional.empty(),
                    succeeded,
                    Optional.ofNullable(summary));
        }
    }

    @Override
    public void delete(final ModelObjectReference target, final ModelObjectDeletePolicy policy) {
        requireWrite("modelObjects.delete");
        final ModelObjectReference checkedTarget = Objects.requireNonNull(target, "target");
        final ModelObjectDeletePolicy checkedPolicy = Objects.requireNonNull(policy, "policy");
        final ModelObjectLifecycleEvent.Operation operation =
                checkedPolicy == ModelObjectDeletePolicy.REFLECT_TO_CHILDREN
                        ? ModelObjectLifecycleEvent.Operation.DELETE_AND_REFLECT_TO_CHILDREN
                        : ModelObjectLifecycleEvent.Operation.DELETE;
        final Optional<ModelObjectReference> targetOpt = Optional.of(checkedTarget);
        final Optional<ModelObjectDeletePolicy> policyOpt = Optional.of(checkedPolicy);
        final Optional<String> vetoReason = lifecycleEvents.veto(
                operation, checkedTarget.kind(), targetOpt, Optional.empty(), policyOpt, Optional.empty());
        if (vetoReason.isPresent()) {
            throw vetoed("Delete model object", vetoReason.orElseThrow());
        }
        lifecycleEvents.before(
                operation, checkedTarget.kind(), targetOpt, Optional.empty(), policyOpt, Optional.empty());
        boolean succeeded = false;
        String summary = null;
        try {
            lifecycleEvents.runWithinActiveScope(() -> translate("Delete model object", () -> {
                final CubismModel model = activeModel();
                if (checkedPolicy == ModelObjectDeletePolicy.REFLECT_TO_CHILDREN) {
                    switch (checkedTarget.kind()) {
                        case WARP_DEFORMER ->
                            model.warpDeformers()
                                    .find(new DeformerId(checkedTarget.id()))
                                    .deleteAndReflectToChildren();
                        case ROTATION_DEFORMER ->
                            model.rotationDeformers()
                                    .find(new DeformerId(checkedTarget.id()))
                                    .deleteAndReflectToChildren();
                        default ->
                            throw new IllegalArgumentException(
                                    "REFLECT_TO_CHILDREN delete policy is only supported for deformers: "
                                            + checkedTarget.kind());
                    }
                    return null;
                }
                if (checkedPolicy == ModelObjectDeletePolicy.REJECT_REFERENCED) {
                    ensureUnreferenced(model, checkedTarget);
                }
                switch (checkedTarget.kind()) {
                    case PART -> {
                        final Part part = model.parts().find(new PartId(checkedTarget.id()));
                        model.parts().remove(part);
                    }
                    case ART_MESH -> {
                        final Drawable drawable = model.drawables().find(new ArtMeshId(checkedTarget.id()));
                        model.drawables().remove(drawable);
                    }
                    case WARP_DEFORMER -> {
                        final WarpDeformer deformer = model.warpDeformers().find(new DeformerId(checkedTarget.id()));
                        model.deformers().remove(deformer);
                    }
                    case ROTATION_DEFORMER -> {
                        final RotationDeformer deformer =
                                model.rotationDeformers().find(new DeformerId(checkedTarget.id()));
                        model.deformers().remove(deformer);
                    }
                    case GLUE -> {
                        final Glue glue = model.glues().find(new GlueId(checkedTarget.id()));
                        model.glues().remove(glue);
                    }
                    case ART_PATH -> {
                        final ArtPath artPath = model.artPaths().find(new ArtPathId(checkedTarget.id()));
                        model.artPaths().remove(artPath);
                    }
                    case ALIAS -> {
                        final Alias alias = model.aliases().find(new AliasId(checkedTarget.id()));
                        model.aliases().remove(alias);
                    }
                }
                return null;
            }));
            succeeded = true;
            lifecycleEvents.on(
                    operation, checkedTarget.kind(), targetOpt, Optional.empty(), policyOpt, Optional.empty());
        } catch (RuntimeException failure) {
            summary = failure.getMessage();
            throw failure;
        } finally {
            lifecycleEvents.after(
                    operation,
                    checkedTarget.kind(),
                    targetOpt,
                    Optional.empty(),
                    policyOpt,
                    succeeded,
                    Optional.ofNullable(summary));
        }
    }

    private ModelObjectDescriptor reparent(
            final CubismModel model,
            final ModelObjectReference target,
            final ModelObjectReference parent,
            final int index) {
        if (target.equals(parent)) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.CONFLICT, "A model object cannot be its own parent");
        }
        if (parent.kind() == ModelObjectKind.ART_MESH) {
            throw new IllegalArgumentException("an ArtMesh cannot be used as a parent");
        }
        if (parent.kind() == ModelObjectKind.GLUE) {
            throw new IllegalArgumentException("a Glue cannot be used as a parent");
        }
        if (parent.kind() == ModelObjectKind.ART_PATH) {
            throw new IllegalArgumentException("an ArtPath cannot be used as a parent");
        }
        if (parent.kind() == ModelObjectKind.ALIAS) {
            throw new IllegalArgumentException("an Alias cannot be used as a parent");
        }
        if (target.kind() == ModelObjectKind.GLUE) {
            throw new IllegalArgumentException("a Glue cannot be reparented");
        }
        if (target.kind() == ModelObjectKind.ALIAS && parent.kind() != ModelObjectKind.PART) {
            throw new IllegalArgumentException("an Alias parent must be a Part");
        }
        if (target.kind() == ModelObjectKind.PART && parent.kind() != ModelObjectKind.PART) {
            throw new IllegalArgumentException("a Part parent must also be a Part");
        }

        final ParentResolution resolvedParent = resolveParent(model, Optional.of(parent));
        switch (target.kind()) {
            case PART -> model.parts().find(new PartId(target.id())).setParent(resolvedParent.part(), index);
            case ART_MESH -> {
                final Drawable drawable = model.drawables().find(new ArtMeshId(target.id()));
                if (resolvedParent.deformer() != null) {
                    drawable.setParent(resolvedParent.deformer(), index);
                } else {
                    drawable.setParent(resolvedParent.part(), index);
                }
            }
            case WARP_DEFORMER -> {
                final WarpDeformer deformer = model.warpDeformers().find(new DeformerId(target.id()));
                if (resolvedParent.deformer() != null) {
                    deformer.setParent(resolvedParent.deformer(), index);
                } else {
                    deformer.setParent(resolvedParent.part(), index);
                }
            }
            case ROTATION_DEFORMER -> {
                final RotationDeformer deformer = model.rotationDeformers().find(new DeformerId(target.id()));
                if (resolvedParent.deformer() != null) {
                    deformer.setParent(resolvedParent.deformer(), index);
                } else {
                    deformer.setParent(resolvedParent.part(), index);
                }
            }
            case GLUE -> throw new IllegalArgumentException("a Glue cannot be reparented");
            case ART_PATH -> {
                final ArtPath artPath = model.artPaths().find(new ArtPathId(target.id()));
                if (resolvedParent.deformer() != null) {
                    artPath.setParent(resolvedParent.deformer(), index);
                } else {
                    artPath.setParent(resolvedParent.part(), index);
                }
            }
            case ALIAS -> model.aliases().find(new AliasId(target.id())).setParent(resolvedParent.part(), index);
        }
        return describe(model, target);
    }

    private ModelObjectDescriptor create(final CubismModel model, final ModelObjectCreateRequest request) {
        if (createProvider != null) {
            final ModelObjectReference reference = Objects.requireNonNull(
                    createProvider.createModelObject(model, request), "created model-object reference");
            return describeCommitted(reference, () -> describe(model, reference));
        }
        final ParentResolution parent = resolveParent(model, request.parent());
        if (request instanceof ModelObjectCreateRequest.Part partRequest) {
            final Part created = model.parts().create(partRequest.name(), parent.part(), -1);
            final ModelObjectReference reference =
                    new ModelObjectReference(ModelObjectKind.PART, created.id().value());
            return describeCommitted(reference, () -> describe(created));
        }
        if (request instanceof ModelObjectCreateRequest.ArtMesh artMeshRequest) {
            final Drawable created =
                    model.drawables().create(artMeshRequest.name(), parent.part(), -1, artMeshRequest.geometry());
            if (parent.deformer() != null) {
                created.setParent(parent.deformer(), -1);
            }
            return describe(
                    model,
                    new ModelObjectReference(
                            ModelObjectKind.ART_MESH, created.id().value()));
        }
        if (request instanceof ModelObjectCreateRequest.ArtPath artPathRequest) {
            final ArtPath created =
                    model.artPaths().create(artPathRequest.name(), artPathRequest.parent(), artPathRequest.geometry());
            final ModelObjectReference reference = new ModelObjectReference(
                    ModelObjectKind.ART_PATH, created.id().value());
            return describeCommitted(reference, () -> describe(model, reference));
        }
        if (request instanceof ModelObjectCreateRequest.WarpDeformer warpRequest) {
            final WarpDeformer created = model.deformers()
                    .createWarp(
                            warpRequest.name(),
                            parent.part(),
                            -1,
                            warpRequest.grid().rows(),
                            warpRequest.grid().columns());
            if (!created.grid().equals(warpRequest.grid())) {
                created.replaceGrid(warpRequest.grid());
            }
            if (parent.deformer() != null) {
                created.setParent(parent.deformer(), -1);
            }
            return describe(
                    model,
                    new ModelObjectReference(
                            ModelObjectKind.WARP_DEFORMER, created.id().value()));
        }
        if (request instanceof ModelObjectCreateRequest.RotationDeformer rotationRequest) {
            final RotationDeformer created =
                    model.deformers().createRotation(rotationRequest.name(), parent.part(), -1);
            if (!created.form().equals(rotationRequest.form())) {
                created.replaceForm(rotationRequest.form());
            }
            if (parent.deformer() != null) {
                created.setParent(parent.deformer(), -1);
            }
            return describe(
                    model,
                    new ModelObjectReference(
                            ModelObjectKind.ROTATION_DEFORMER, created.id().value()));
        }
        if (request instanceof ModelObjectCreateRequest.Glue glueRequest) {
            final Glue created =
                    model.glues().create(glueRequest.name(), glueRequest.drawableA(), glueRequest.drawableB());
            final ModelObjectReference reference =
                    new ModelObjectReference(ModelObjectKind.GLUE, created.id().value());
            return describeCommitted(reference, () -> describe(created));
        }
        throw new IllegalArgumentException(
                "Unsupported model-object create request: " + request.getClass().getName());
    }

    private static List<ModelObjectDescriptor> list(final CubismModel model) {
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final List<WarpDeformer> warpDeformers = model.warpDeformers().all();
            final List<RotationDeformer> rotationDeformers =
                    model.rotationDeformers().all();
            final Map<DeformerId, ModelObjectKind> deformerKinds = deformerKinds(warpDeformers, rotationDeformers);
            final ArrayList<ModelObjectDescriptor> result = new ArrayList<>();
            model.parts().all().forEach(part -> result.add(describe(part)));
            model.drawables().all().forEach(drawable -> result.add(describe(deformerKinds, drawable)));
            warpDeformers.forEach(
                    deformer -> result.add(describe(deformerKinds, ModelObjectKind.WARP_DEFORMER, deformer)));
            rotationDeformers.forEach(
                    deformer -> result.add(describe(deformerKinds, ModelObjectKind.ROTATION_DEFORMER, deformer)));
            model.glues().all().forEach(glue -> result.add(describe(glue)));
            try {
                model.artPaths().all().forEach(artPath -> result.add(describe(deformerKinds, artPath)));
            } catch (UnsupportedOperationException ignoredArtPaths) {
                // Core-only models and pre-5.1 Editor sessions do not expose ArtPaths.
            }
            try {
                model.aliases().all().forEach(alias -> result.add(describe(alias)));
            } catch (UnsupportedOperationException ignoredAliases) {
                // Core-only models and pre-5.3 Editor sessions do not expose Aliases.
            }
            result.sort(Comparator.comparing((ModelObjectDescriptor value) ->
                            value.reference().kind().ordinal())
                    .thenComparing(value -> value.reference().id()));
            return List.copyOf(result);
        }
    }

    private ModelObjectDescriptor describe(final CubismModel model, final ModelObjectReference reference) {
        if (reference.kind() == ModelObjectKind.PART) {
            return describe(model.parts().find(new PartId(reference.id())));
        }
        if (reference.kind() == ModelObjectKind.GLUE) {
            return describe(model.glues().find(new GlueId(reference.id())));
        }
        if (reference.kind() == ModelObjectKind.ALIAS) {
            return describe(model.aliases().find(new AliasId(reference.id())));
        }
        final Map<DeformerId, ModelObjectKind> deformerKinds = deformerKinds(model);
        return switch (reference.kind()) {
            case PART, GLUE, ALIAS -> throw new AssertionError("handled above");
            case ART_MESH -> describe(deformerKinds, model.drawables().find(new ArtMeshId(reference.id())));
            case WARP_DEFORMER ->
                describe(
                        deformerKinds,
                        ModelObjectKind.WARP_DEFORMER,
                        model.warpDeformers().find(new DeformerId(reference.id())));
            case ROTATION_DEFORMER ->
                describe(
                        deformerKinds,
                        ModelObjectKind.ROTATION_DEFORMER,
                        model.rotationDeformers().find(new DeformerId(reference.id())));
            case ART_PATH -> describe(deformerKinds, model.artPaths().find(new ArtPathId(reference.id())));
        };
    }

    private static ModelObjectDescriptor describe(final Glue glue) {
        return new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.GLUE, glue.id().value()), glue.name(), Optional.empty());
    }

    private static ModelObjectDescriptor describe(final Alias alias) {
        return new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.ALIAS, alias.id().value()),
                alias.name(),
                alias.parentPartId().map(id -> new ModelObjectReference(ModelObjectKind.PART, id.value())));
    }

    private static ModelObjectDescriptor describe(
            final Map<DeformerId, ModelObjectKind> deformerKinds, final ArtPath artPath) {
        final Optional<ModelObjectReference> parent = artPath.parentDeformerId()
                .map(id -> deformerReference(deformerKinds, id))
                .or(() -> artPath.parentPartId().map(id -> new ModelObjectReference(ModelObjectKind.PART, id.value())));
        return new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.ART_PATH, artPath.id().value()), artPath.name(), parent);
    }

    private static ModelObjectDescriptor describe(final Part part) {
        return new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.PART, part.id().value()),
                part.name(),
                part.parentId().map(id -> new ModelObjectReference(ModelObjectKind.PART, id.value())));
    }

    private static ModelObjectDescriptor describe(
            final Map<DeformerId, ModelObjectKind> deformerKinds, final Drawable drawable) {
        final Optional<ModelObjectReference> parent = drawable.parentDeformerId()
                .map(id -> deformerReference(deformerKinds, id))
                .or(() ->
                        drawable.parentPartId().map(id -> new ModelObjectReference(ModelObjectKind.PART, id.value())));
        return new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.ART_MESH, drawable.id().value()), drawable.name(), parent);
    }

    private static ModelObjectDescriptor describe(
            final Map<DeformerId, ModelObjectKind> deformerKinds, final ModelObjectKind kind, final Deformer deformer) {
        final Optional<ModelObjectReference> parent = deformer.parentDeformerId()
                .map(id -> deformerReference(deformerKinds, id))
                .or(() ->
                        deformer.parentPartId().map(id -> new ModelObjectReference(ModelObjectKind.PART, id.value())));
        return new ModelObjectDescriptor(
                new ModelObjectReference(kind, deformer.id().value()), deformer.name(), parent);
    }

    private static Map<DeformerId, ModelObjectKind> deformerKinds(final CubismModel model) {
        return deformerKinds(
                model.warpDeformers().all(), model.rotationDeformers().all());
    }

    private static Map<DeformerId, ModelObjectKind> deformerKinds(
            final List<WarpDeformer> warpDeformers, final List<RotationDeformer> rotationDeformers) {
        final LinkedHashMap<DeformerId, ModelObjectKind> result = new LinkedHashMap<>();
        warpDeformers.forEach(value -> putDeformerKind(result, value.id(), ModelObjectKind.WARP_DEFORMER));
        rotationDeformers.forEach(value -> putDeformerKind(result, value.id(), ModelObjectKind.ROTATION_DEFORMER));
        return Map.copyOf(result);
    }

    private static void putDeformerKind(
            final Map<DeformerId, ModelObjectKind> target, final DeformerId id, final ModelObjectKind kind) {
        final ModelObjectKind previous = target.putIfAbsent(id, kind);
        if (previous != null) {
            throw new IllegalStateException("Cubism Deformer ID is ambiguous: " + id.value());
        }
    }

    private static ModelObjectReference deformerReference(
            final Map<DeformerId, ModelObjectKind> deformerKinds, final DeformerId id) {
        final ModelObjectKind kind = deformerKinds.get(id);
        if (kind == null) {
            throw new IllegalStateException("Cubism parent Deformer is absent: " + id.value());
        }
        return new ModelObjectReference(kind, id.value());
    }

    private static ParentResolution resolveParent(
            final CubismModel model, final Optional<ModelObjectReference> parent) {
        if (parent.isEmpty()) return new ParentResolution(null, null);
        final ModelObjectReference reference = parent.orElseThrow();
        if (reference.kind() == ModelObjectKind.PART) {
            return new ParentResolution(model.parts().find(new PartId(reference.id())), null);
        }
        final Deformer deformer =
                switch (reference.kind()) {
                    case PART, ART_MESH, GLUE, ART_PATH, ALIAS ->
                        throw new IllegalArgumentException(
                                "The requested object kind cannot be a parent: " + reference.kind());
                    case WARP_DEFORMER -> model.warpDeformers().find(new DeformerId(reference.id()));
                    case ROTATION_DEFORMER -> model.rotationDeformers().find(new DeformerId(reference.id()));
                };
        final Part part = deformer.parentPartId().map(model.parts()::find).orElse(null);
        return new ParentResolution(part, deformer);
    }

    private static ModelObjectDescriptor describeCommitted(
            final ModelObjectReference reference, final Supplier<ModelObjectDescriptor> readback) {
        try {
            return readback.get();
        } catch (RuntimeException failure) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.COMMITTED,
                    "Model object was created, but its descriptor could not be read back",
                    failure,
                    Optional.of(reference));
        }
    }

    private static void ensureUnreferenced(final CubismModel model, final ModelObjectReference target) {
        for (ModelObjectDescriptor descriptor : list(model)) {
            if (descriptor.reference().equals(target)) continue;
            if (descriptor.parent().filter(target::equals).isPresent()) {
                throw conflict(target, "a child object");
            }
        }
        if (target.kind() != ModelObjectKind.ART_MESH) return;
        final ArtMeshId id = new ArtMeshId(target.id());
        for (Drawable drawable : model.drawables().all()) {
            if (!drawable.id().equals(id) && drawable.maskIds().contains(id)) {
                throw conflict(target, "an ArtMesh mask");
            }
        }
        for (var glue : model.glues().all()) {
            if (glue.drawableAId().equals(id) || glue.drawableBId().equals(id)) {
                throw conflict(target, "a Glue relation");
            }
        }
    }

    private CubismModel activeModel() {
        return Objects.requireNonNull(modelAccess.active(), "active model");
    }

    private Optional<ModelObjectStateToken> captureStateToken() {
        final Optional<ModelObjectStateToken> supplied = stateTokenSupplier.get();
        return supplied == null ? Optional.empty() : supplied;
    }

    private void requireRead(final String operation) {
        requireActive();
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, operation);
    }

    private void requireWrite(final String operation) {
        requireRead(operation + ".read");
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, operation);
    }

    private void requireActive() {
        if (!activeScope.getAsBoolean()) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.STALE,
                    "Model-object service is stale because the owning plugin is disabled");
        }
    }

    private static String normalizeName(final String value) {
        final String result = Objects.requireNonNull(value, "name").strip();
        if (result.isEmpty()) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.INVALID_REQUEST, "name must not be blank");
        }
        if (result.length() > 256) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.INVALID_REQUEST, "name must not exceed 256 characters");
        }
        return result;
    }

    private static ModelObjectOperationException vetoed(final String action, final String reason) {
        return new ModelObjectOperationException(
                ModelObjectOperationException.Code.CONFLICT, action + " was vetoed: " + reason);
    }

    private static ModelObjectOperationException conflict(final ModelObjectReference target, final String reference) {
        return new ModelObjectOperationException(
                ModelObjectOperationException.Code.CONFLICT,
                target.kind() + " " + target.id() + " is still referenced by " + reference);
    }

    private static <T> T translate(final String action, final Supplier<T> invocation) {
        try {
            return invocation.get();
        } catch (ModelObjectOperationException failure) {
            throw failure;
        } catch (NoSuchElementException failure) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.NOT_FOUND,
                    failure.getMessage() == null ? action + " target was not found" : failure.getMessage(),
                    failure);
        } catch (UnsupportedOperationException failure) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.UNAVAILABLE,
                    failure.getMessage() == null ? action + " is unavailable" : failure.getMessage(),
                    failure);
        } catch (IllegalArgumentException failure) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.INVALID_REQUEST,
                    failure.getMessage() == null ? action + " request is invalid" : failure.getMessage(),
                    failure);
        } catch (IllegalStateException failure) {
            final String message = failure.getMessage() == null ? action + " is unavailable" : failure.getMessage();
            final String normalized = message.toLowerCase(Locale.ROOT);
            final ModelObjectOperationException.Code code;
            if (normalized.contains("stale")) {
                code = ModelObjectOperationException.Code.STALE;
            } else if (normalized.contains("unavailable")
                    || normalized.contains("no active")
                    || normalized.contains("absent")) {
                code = ModelObjectOperationException.Code.UNAVAILABLE;
            } else if (normalized.contains("conflict")
                    || normalized.contains("referenced")
                    || normalized.contains("cycle")) {
                code = ModelObjectOperationException.Code.CONFLICT;
            } else {
                code = ModelObjectOperationException.Code.FAILED;
            }
            throw new ModelObjectOperationException(code, message, failure);
        } catch (RuntimeException failure) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.FAILED,
                    failure.getMessage() == null ? action + " failed" : failure.getMessage(),
                    failure);
        }
    }

    private record ParentResolution(Part part, Deformer deformer) {}
}
