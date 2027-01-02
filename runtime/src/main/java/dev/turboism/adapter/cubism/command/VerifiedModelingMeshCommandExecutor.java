package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.modeling.GeneratedModelingScaleCallSites;
import dev.turboism.adapter.cubism.command.modeling.ModelingScaleSelectorContract;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInMeshEditorModeRequest;
import dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorResizeArtMeshWithScaleRequest;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Domain-scoped executor for modeling ArtMesh scaling, mesh generation, and draw-order commands.
 *
 * <p>Gated on the independent {@link EditorCommandModelingVerificationManifest} slice. Every
 * mutating operation checks {@code isEditing}, executes inside a single native Undo step with
 * {@code SimpleUndo} snapshots registered on {@code GroupUndo}, and verifies Undo rollback on
 * failure.</p>
 */
final class VerifiedModelingMeshCommandExecutor implements VerifiedParameterizedCommandExecutor {

    static final String MODELING_MODEL_SOURCE_ROOT_PART = "cubism.editor-command.modeling.model-source.root-part";
    static final String MODELING_PART_SOURCE_CLASS = "cubism.editor-command.modeling.part-source.class";
    static final String MODELING_PART_SOURCE_CHILDREN = "cubism.editor-command.modeling.part-source.children";
    static final String MODELING_PART_SOURCE_IS_SKETCH = "cubism.editor-command.modeling.part-source.is-sketch";
    static final String MODELING_PART_SOURCE_ENABLE_DRAW_ORDER_GROUP =
            "cubism.editor-command.modeling.part-source.enable-draw-order-group";
    static final String MODELING_MESH_GENERATOR_SET_INNER_MARGIN =
            "cubism.editor-command.modeling.mesh-generator.set-inner-margin";
    static final String MODELING_MESH_GENERATOR_SET_MIN_MARGIN =
            "cubism.editor-command.modeling.mesh-generator.set-min-margin";
    static final String MODELING_MESH_GENERATOR_SET_DENSITY_SCALE =
            "cubism.editor-command.modeling.mesh-generator.set-density-scale";
    static final String MODELING_MESH_GENERATOR_SET_MIN_BOUNDS_PT =
            "cubism.editor-command.modeling.mesh-generator.set-min-bounds-pt";
    static final String MODELING_MESH_GENERATOR_SET_THRESHOLD_ALPHA =
            "cubism.editor-command.modeling.mesh-generator.set-threshold-alpha";

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE,
            EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE,
            EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE,
            EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER,
            EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver modelingCommandResolver;
    private GeneratedModelingScaleCallSites scaleCallSites;
    private volatile VerifiedEditorCommandAdapter.MeshEditCommandLifecycle meshEditCommandLifecycle =
            (operation, commandId, action) -> DeferredSemanticLifecycleScope.enterIfPresent(
                    action, result -> result != null && result.executed());

    VerifiedModelingMeshCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver modelingCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.modelingCommandResolver = modelingCommandResolver;
    }

    private synchronized GeneratedModelingScaleCallSites scaleCallSites() {
        if (scaleCallSites == null) {
            scaleCallSites = GeneratedModelingScaleCallSites.bind(modelingCommandResolver);
        }
        return scaleCallSites;
    }

    /**
     * Binds the session-owned {@link VerifiedEditorCommandAdapter.MeshEditCommandLifecycle}
     * interceptor used for mesh commands.
     *
     * @param lifecycle the session mesh-edit command lifecycle interceptor
     */
    void bindMeshEditCommandLifecycle(final VerifiedEditorCommandAdapter.MeshEditCommandLifecycle lifecycle) {
        this.meshEditCommandLifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        final EditorCommandResult gate = support.checkModelingResolverAndVersion(modelingCommandResolver, request);
        if (gate != null) {
            return gate;
        }
        return switch (request.command()) {
            case RESIZE_ARTMESH_WITH_SCALE ->
                executeWithMeshLifecycle(
                        MeshEditLifecycleEvent.Operation.RESIZE_WITH_SCALE,
                        request.commandId(),
                        () -> resizeArtMeshWithScale((EditorResizeArtMeshWithScaleRequest) request));
            case GENERATE_MESH_IN_MODELING_MODE -> {
                final EditorGenerateMeshInModelingModeRequest meshRequest =
                        (EditorGenerateMeshInModelingModeRequest) request;
                yield executeWithMeshLifecycle(
                        MeshEditLifecycleEvent.Operation.GENERATE_MESH,
                        request.commandId(),
                        () -> generateMesh(
                                request.commandId(),
                                new MeshGenerateParams(
                                        meshRequest.outerDensity(),
                                        meshRequest.innerDensity(),
                                        meshRequest.margin(),
                                        meshRequest.innerMargin(),
                                        meshRequest.minMargin(),
                                        meshRequest.densityScale(),
                                        meshRequest.minBoundsPt(),
                                        meshRequest.thresholdAlpha()),
                                false,
                                "Generate Mesh"));
            }
            case GENERATE_MESH_IN_MESH_EDITOR_MODE -> {
                final EditorGenerateMeshInMeshEditorModeRequest meshRequest =
                        (EditorGenerateMeshInMeshEditorModeRequest) request;
                yield executeWithMeshLifecycle(
                        MeshEditLifecycleEvent.Operation.GENERATE_MESH,
                        request.commandId(),
                        () -> generateMesh(
                                request.commandId(),
                                new MeshGenerateParams(
                                        meshRequest.outerDensity(),
                                        meshRequest.innerDensity(),
                                        meshRequest.margin(),
                                        meshRequest.innerMargin(),
                                        meshRequest.minMargin(),
                                        meshRequest.densityScale(),
                                        meshRequest.minBoundsPt(),
                                        meshRequest.thresholdAlpha()),
                                true,
                                "Generate Mesh (Mesh Editor)"));
            }
            case CHANGE_MESH_DRAW_ORDER ->
                executeWithMeshLifecycle(
                        MeshEditLifecycleEvent.Operation.CHANGE_DRAW_ORDER,
                        request.commandId(),
                        () -> changeSelectedMeshDrawOrder((EditorChangeMeshDrawOrderRequest) request));
            case CHANGE_ALL_MESH_DRAW_ORDER ->
                executeWithMeshLifecycle(
                        MeshEditLifecycleEvent.Operation.CHANGE_DRAW_ORDER,
                        request.commandId(),
                        () -> changeAllMeshDrawOrder((EditorChangeAllMeshDrawOrderRequest) request));
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult executeWithMeshLifecycle(
            final MeshEditLifecycleEvent.Operation operation,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        return meshEditCommandLifecycle.execute(operation, commandId, action);
    }

    private EditorCommandResult resizeArtMeshWithScale(final EditorResizeArtMeshWithScaleRequest request) {
        final float scaleX = (float) request.scaleX();
        final float scaleY = (float) request.scaleY();
        if (!Float.isFinite(scaleX) || scaleX <= 0.0f || !Float.isFinite(scaleY) || scaleY <= 0.0f) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        support.requireResolvable(Aliases.CANVAS_SIMPLE_UNDO, Aliases.CANVAS_GROUP_ADD);
        support.requireCommonModelingSelectors(
                modelingCommandResolver,
                Aliases.MODELING_DEFORMER_SOURCE_CLASS,
                Aliases.MODELING_DRAWABLE_SOURCE_CLASS,
                Aliases.MODELING_ROTATION_DEFORMER_SOURCE_CLASS,
                Aliases.MODELING_CONTROLLABLE_GUID,
                Aliases.MODELING_CONTROLLABLE_KEYFORMS,
                Aliases.MODELING_CONTROLLABLE_GET_HANDLER,
                Aliases.MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT,
                ModelingScaleSelectorContract.MODELING_MODEL_GET_OBJECT,
                ModelingScaleSelectorContract.MODELING_CONTROLLABLE_CURRENT_KEYFORM,
                ModelingScaleSelectorContract.MODELING_WARP_DEFORMER_FORM_CLASS,
                ModelingScaleSelectorContract.MODELING_DRAWABLE_FORM_CLASS,
                ModelingScaleSelectorContract.MODELING_DRAWABLE_FORM_BOUNDS_RECT,
                ModelingScaleSelectorContract.MODELING_GRECTF_CTOR,
                ModelingScaleSelectorContract.MODELING_GRECTF_GET_CENTER,
                ModelingScaleSelectorContract.MODELING_GVECTOR2_GET_X,
                ModelingScaleSelectorContract.MODELING_GVECTOR2_GET_Y,
                ModelingScaleSelectorContract.MODELING_CAFFINE_CTOR,
                ModelingScaleSelectorContract.MODELING_CAFFINE_TRANSLATE,
                ModelingScaleSelectorContract.MODELING_CAFFINE_SCALE,
                ModelingScaleSelectorContract.MODELING_AFFINE_TRANSFORM_CTOR,
                ModelingScaleSelectorContract.MODELING_ACFORM_TRANSFORM_DEFAULT,
                ModelingScaleSelectorContract.MODELING_COPYABLE_COPY_DEFAULT,
                ModelingScaleSelectorContract.MODELING_ROTATION_DEFORMER_FORM_CLASS,
                ModelingScaleSelectorContract.MODELING_ROTATION_DEFORMER_FORM_GET_SCALE,
                ModelingScaleSelectorContract.MODELING_ROTATION_DEFORMER_FORM_SET_SCALE,
                Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES);
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver, Aliases.MODELING_EDIT_MODE_BEGIN_EDIT, Aliases.MODELING_EDIT_MODE_END_EDIT);

        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final GeneratedCommandCallSites sites = support.callSites(modelingCommandResolver);
        final GeneratedModelingScaleCallSites scaleSites = scaleCallSites();

        if (support.isModelingEditing(modelingCommandResolver, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final List<?> rawSelected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<Object> targets = new ArrayList<>(rawSelected.size());
        final boolean nonUniformScale = Double.compare(request.scaleX(), request.scaleY()) != 0;
        for (Object obj : rawSelected) {
            if (obj == null) {
                continue;
            }
            if (sites.modelingDeformerSourceClass().isInstance(obj)
                    || sites.modelingDrawableSourceClass().isInstance(obj)) {
                // RotationDeformerForm only maintains a single scalar scale; reject non-uniform scale fast.
                if (nonUniformScale
                        && sites.modelingRotationDeformerSourceClass().isInstance(obj)) {
                    return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
                }
                targets.add(obj);
            }
        }
        // Native CUB3-1018 guard: empty eligible selection.
        if (targets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final List<Object> targetForms = new ArrayList<>();
        if (request.currentKeyformOnly()) {
            if (context.model() == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            for (Object source : targets) {
                final Object guid = sites.modelingControllableGuidDynM().invoke(source);
                if (guid == null) {
                    return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
                }
                final Object runtimeObj = scaleSites.modelGetObject().invoke(context.model(), guid);
                if (runtimeObj == null) {
                    return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
                }
                final Object currentForm =
                        scaleSites.controllableCurrentKeyform().invoke(runtimeObj);
                // Native CUB3-1019 (all missing) and CUB3-1020 (partial missing) fail closed headlessly.
                if (currentForm == null) {
                    return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
                }
                targetForms.add(currentForm);
            }
        } else {
            for (Object source : targets) {
                final Object rawKeyforms = sites.modelingControllableKeyforms().invoke(source);
                if (!(rawKeyforms instanceof List<?> forms)) {
                    continue;
                }
                for (Object form : forms) {
                    if (form != null) {
                        targetForms.add(form);
                    }
                }
            }
        }
        if (targetForms.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final String undoLabel = "Resize ArtMesh With Scale";
        return support.executeModelingEditTransaction(
                modelingCommandResolver,
                context,
                targets,
                request.commandId(),
                undoLabel,
                (ctx, ignored, groupUndo) -> {
                    final VerifiedMethodCallSite groupAdd =
                            support.callSites(support.resolver()).canvasGroupAdd();
                    for (Object source : targets) {
                        final Object handler =
                                sites.modelingControllableGetHandlerDynM().invoke(source);
                        if (handler == null) {
                            throw new IllegalStateException(
                                    "Controllable handler is required to register keyform edit undo");
                        }
                        final Object keyformUndo = scaleSites
                                .controllableHandlerCreateUndoKeyformEdit()
                                .invoke(handler, undoLabel);
                        if (keyformUndo == null) {
                            throw new IllegalStateException("Keyform edit undo must not be null");
                        }
                        groupAdd.invoke(groupUndo, keyformUndo);
                    }

                    int updatedForms = 0;
                    for (Object form : targetForms) {
                        if (scaleSites.warpDeformerFormClass().isInstance(form)) {
                            final Object unitRect = scaleSites.newGrectfCtor().construct(0.0f, 0.0f, 1.0f, 1.0f);
                            applyAffineFormScale(scaleSites, form, unitRect, scaleX, scaleY, undoLabel, groupUndo);
                            updatedForms++;
                        } else if (scaleSites.drawableFormClass().isInstance(form)) {
                            final Object boundsRect =
                                    scaleSites.drawableFormBoundsRect().invoke(form);
                            if (boundsRect == null) {
                                continue;
                            }
                            applyAffineFormScale(scaleSites, form, boundsRect, scaleX, scaleY, undoLabel, groupUndo);
                            updatedForms++;
                        } else if (scaleSites.rotationDeformerFormClass().isInstance(form)) {
                            final float oldScale = (Float)
                                    scaleSites.rotationDeformerFormGetScale().invoke(form);
                            final float newScale = oldScale * scaleX;
                            scaleSites.rotationDeformerFormSetScale().invoke(form, newScale);
                            final float actualScale = (Float)
                                    scaleSites.rotationDeformerFormGetScale().invoke(form);
                            if (Float.compare(actualScale, newScale) != 0) {
                                throw new IllegalStateException("Rotation deformer scale readback mismatch: expected="
                                        + newScale + " actual=" + actualScale);
                            }
                            updatedForms++;
                        }
                    }
                    if (updatedForms == 0) {
                        return false;
                    }
                    sites.modelingModelSourceUpdateInstances().invoke(ctx.modelSource());
                    return true;
                });
    }

    private void applyAffineFormScale(
            final GeneratedModelingScaleCallSites scaleSites,
            final Object form,
            final Object boundsRect,
            final float scaleX,
            final float scaleY,
            final String undoLabel,
            final Object groupUndo) {
        final Object center = Objects.requireNonNull(
                scaleSites.grectfGetCenter().invoke(boundsRect), "GRectF.getCenter() must not return null");
        final float centerX = (Float) scaleSites.gvector2GetX().invoke(center);
        final float centerY = (Float) scaleSites.gvector2GetY().invoke(center);
        final Object affine = scaleSites.newCaffineCtor().construct();
        scaleSites.caffineTranslate().invoke(affine, centerX, centerY);
        scaleSites.caffineScale().invoke(affine, scaleX, scaleY);
        scaleSites.caffineTranslate().invoke(affine, -centerX, -centerY);
        registerSimpleUndo(undoLabel, form, groupUndo);
        final Object transform = scaleSites.newAffineTransformCtor().construct(affine);
        final Object transformed = Objects.requireNonNull(
                scaleSites.acformTransformDefaultStatic().invokeStatic(form, transform, null, 2, null),
                "ACForm.transform$default must not return null");
        scaleSites.copyableCopyDefaultStatic().invokeStatic(form, transformed, null, 2, null);
    }

    private record MeshGenerateParams(
            int outerDensity,
            int innerDensity,
            int margin,
            Integer innerMargin,
            Integer minMargin,
            Float densityScale,
            Integer minBoundsPt,
            Integer thresholdAlpha) {}

    private EditorCommandResult generateMesh(
            final String commandId,
            final MeshGenerateParams params,
            final boolean meshEditorMode,
            final String undoLabel) {
        support.requireResolvable(Aliases.CANVAS_SIMPLE_UNDO, Aliases.CANVAS_GROUP_ADD);
        final String updateMeshDescriptor = modelingCommandResolver
                .verifiedSelector(Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH)
                .descriptor();
        final boolean usesThreeArgUpdateMesh = countDescriptorParameters(updateMeshDescriptor) == 3;
        if (usesThreeArgUpdateMesh) {
            support.requireResolvable(Aliases.CANVAS_COMPLETE_PACK);
        }
        if (meshEditorMode) {
            return support.executeMeshEditorEdit(
                    modelingCommandResolver,
                    commandId,
                    undoLabel,
                    (context, ignored, groupUndo) -> {
                        final List<Object> targets = meshEditorTargetArtMeshes(context.editMode());
                        return applyMeshGeneration(
                                context, targets, groupUndo, params, usesThreeArgUpdateMesh, undoLabel);
                    },
                    Aliases.MODELING_EDIT_MODE_MESH_EDITOR_EDIT_DATA_LIST,
                    Aliases.MODELING_EDIT_MODE_MESH_EDITOR_EDIT_DATA_ART_MESH,
                    Aliases.MODELING_ART_MESH_CLASS,
                    Aliases.MODELING_CONTROLLABLE_GET_EXTENSIONS,
                    Aliases.MODELING_CONTROLLABLE_ADD_EXTENSION,
                    Aliases.MODELING_MESH_GENERATOR_CLASS,
                    Aliases.MODELING_MESH_GENERATOR_CTOR,
                    Aliases.MODELING_MESH_GENERATOR_SETTING,
                    Aliases.MODELING_MESH_GENERATOR_SET_OUTER_DENSITY,
                    Aliases.MODELING_MESH_GENERATOR_SET_INNER_DENSITY,
                    Aliases.MODELING_MESH_GENERATOR_SET_MARGIN,
                    MODELING_MESH_GENERATOR_SET_INNER_MARGIN,
                    MODELING_MESH_GENERATOR_SET_MIN_MARGIN,
                    MODELING_MESH_GENERATOR_SET_DENSITY_SCALE,
                    MODELING_MESH_GENERATOR_SET_MIN_BOUNDS_PT,
                    MODELING_MESH_GENERATOR_SET_THRESHOLD_ALPHA,
                    Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH,
                    Aliases.MODELING_UI_EVENT_UPDATED_DIRECTLY);
        }
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                commandId,
                undoLabel,
                (context, selected, groupUndo) ->
                        applyMeshGeneration(context, selected, groupUndo, params, usesThreeArgUpdateMesh, undoLabel),
                Aliases.MODELING_ART_MESH_CLASS,
                Aliases.MODELING_CONTROLLABLE_GET_EXTENSIONS,
                Aliases.MODELING_CONTROLLABLE_ADD_EXTENSION,
                Aliases.MODELING_MESH_GENERATOR_CLASS,
                Aliases.MODELING_MESH_GENERATOR_CTOR,
                Aliases.MODELING_MESH_GENERATOR_SETTING,
                Aliases.MODELING_MESH_GENERATOR_SET_OUTER_DENSITY,
                Aliases.MODELING_MESH_GENERATOR_SET_INNER_DENSITY,
                Aliases.MODELING_MESH_GENERATOR_SET_MARGIN,
                MODELING_MESH_GENERATOR_SET_INNER_MARGIN,
                MODELING_MESH_GENERATOR_SET_MIN_MARGIN,
                MODELING_MESH_GENERATOR_SET_DENSITY_SCALE,
                MODELING_MESH_GENERATOR_SET_MIN_BOUNDS_PT,
                MODELING_MESH_GENERATOR_SET_THRESHOLD_ALPHA,
                Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH,
                Aliases.MODELING_UI_EVENT_UPDATED_DIRECTLY);
    }

    private List<Object> meshEditorTargetArtMeshes(final Object meshEditorEditMode) {
        final Object rawEditDataList = support.callSites(modelingCommandResolver)
                .modelingEditModeMeshEditorEditDataList()
                .invoke(meshEditorEditMode);
        if (!(rawEditDataList instanceof List<?> editDataList) || editDataList.isEmpty()) {
            return List.of();
        }
        final List<Object> meshes = new ArrayList<>(editDataList.size());
        for (Object editData : editDataList) {
            if (editData == null) {
                continue;
            }
            final Object artMesh = support.callSites(modelingCommandResolver)
                    .modelingEditModeMeshEditorEditDataArtMesh()
                    .invoke(editData);
            if (artMesh != null
                    && support.callSites(modelingCommandResolver)
                            .modelingArtMeshClass()
                            .isInstance(artMesh)) {
                meshes.add(artMesh);
            }
        }
        return meshes;
    }

    private boolean applyMeshGeneration(
            final VerifiedCommandSupport.ModelingContext context,
            final List<?> candidates,
            final Object groupUndo,
            final MeshGenerateParams params,
            final boolean usesThreeArgUpdateMesh,
            final String undoLabel) {
        final List<Object> artMeshes = new ArrayList<>();
        for (Object candidate : candidates) {
            if (candidate != null
                    && support.callSites(modelingCommandResolver)
                            .modelingArtMeshClass()
                            .isInstance(candidate)) {
                artMeshes.add(candidate);
            }
        }
        if (artMeshes.isEmpty()) {
            return false;
        }
        final Object eventType = Objects.requireNonNull(
                support.callSites(modelingCommandResolver)
                        .modelingUiEventUpdatedDirectlyStaticField()
                        .readStatic(),
                "mesh update event type must not be null");
        final Object callback = createNoopFunction0Callback(modelingCommandResolver);
        final Object completePack = usesThreeArgUpdateMesh
                ? Objects.requireNonNull(
                        support.callSites(support.resolver())
                                .canvasCompletePack()
                                .invoke(support.appInstance()),
                        "completePack must not be null")
                : null;
        final GeneratedCommandCallSites sites = support.callSites(modelingCommandResolver);
        final GeneratedCommandDomainCallSites domainSites = support.domainCallSites(modelingCommandResolver);
        for (Object artMesh : artMeshes) {
            registerSimpleUndo(undoLabel, artMesh, groupUndo);
            final Object extension = resolveOrAttachMeshGeneratorExtension(artMesh);
            final Object setting = Objects.requireNonNull(
                    sites.modelingMeshGeneratorSetting().invoke(extension), "MeshGenerateSetting must not be null");
            sites.modelingMeshGeneratorSetOuterDensity().invoke(setting, params.outerDensity());
            sites.modelingMeshGeneratorSetInnerDensity().invoke(setting, params.innerDensity());
            sites.modelingMeshGeneratorSetMargin().invoke(setting, params.margin());
            if (params.innerMargin() != null) {
                domainSites
                        .modelingMeshGeneratorSetInnerMargin()
                        .invoke(setting, params.innerMargin().intValue());
            }
            if (params.minMargin() != null) {
                domainSites
                        .modelingMeshGeneratorSetMinMargin()
                        .invoke(setting, params.minMargin().intValue());
            }
            if (params.densityScale() != null) {
                domainSites
                        .modelingMeshGeneratorSetDensityScale()
                        .invoke(setting, params.densityScale().floatValue());
            }
            if (params.minBoundsPt() != null) {
                domainSites
                        .modelingMeshGeneratorSetMinBoundsPt()
                        .invoke(setting, params.minBoundsPt().intValue());
            }
            if (params.thresholdAlpha() != null) {
                domainSites
                        .modelingMeshGeneratorSetThresholdAlpha()
                        .invoke(setting, params.thresholdAlpha().intValue());
            }
            if (usesThreeArgUpdateMesh) {
                sites.modelingMeshGeneratorUpdateMesh().invoke(extension, completePack, eventType, callback);
            } else {
                sites.modelingMeshGeneratorUpdateMesh().invoke(extension, eventType, callback);
            }
        }
        return true;
    }

    private Object resolveOrAttachMeshGeneratorExtension(final Object artMesh) {
        final Object rawExtensions = support.callSites(modelingCommandResolver)
                .modelingControllableGetExtensions()
                .invoke(artMesh);
        if (rawExtensions instanceof List<?> extensions) {
            for (Object ext : extensions) {
                if (ext != null
                        && support.callSites(modelingCommandResolver)
                                .modelingMeshGeneratorClass()
                                .isInstance(ext)) {
                    return ext;
                }
            }
        }
        final Object created = support.callSites(modelingCommandResolver)
                .newModelingMeshGeneratorCtor()
                .construct(artMesh);
        support.callSites(modelingCommandResolver)
                .modelingControllableAddExtension()
                .invoke(artMesh, created, 0);
        return created;
    }

    private EditorCommandResult changeAllMeshDrawOrder(final EditorChangeAllMeshDrawOrderRequest request) {
        support.requireResolvable(Aliases.CANVAS_SIMPLE_UNDO, Aliases.CANVAS_GROUP_ADD);
        final String undoLabel = "Change All Mesh Draw Order";
        return support.executeModelWideModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                undoLabel,
                (context, ignored, groupUndo) -> {
                    try (DrawOrderOps ops = DrawOrderOps.bind(modelingCommandResolver, true)) {
                        final List<Object> orderedMeshes =
                                collectAllEligibleArtMeshesInPartTreeOrder(ops, context.modelSource());
                        if (orderedMeshes.isEmpty()) {
                            return false;
                        }
                        final int stepValue = request.resolveStepValue(orderedMeshes.size());
                        final int startValue = EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(
                                orderedMeshes.size(), stepValue);
                        return applyDrawOrder(ops, context, orderedMeshes, groupUndo, startValue, stepValue, undoLabel);
                    }
                },
                MODELING_MODEL_SOURCE_ROOT_PART,
                MODELING_PART_SOURCE_CLASS,
                MODELING_PART_SOURCE_CHILDREN,
                MODELING_PART_SOURCE_IS_SKETCH,
                MODELING_PART_SOURCE_ENABLE_DRAW_ORDER_GROUP,
                Aliases.MODELING_ART_MESH_CLASS,
                Aliases.MODELING_ART_MESH_KEYFORMS,
                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
                Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES);
    }

    private EditorCommandResult changeSelectedMeshDrawOrder(final EditorChangeMeshDrawOrderRequest request) {
        support.requireResolvable(Aliases.CANVAS_SIMPLE_UNDO, Aliases.CANVAS_GROUP_ADD);
        final String undoLabel = "Change Mesh Draw Order";
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                undoLabel,
                (context, targets, groupUndo) -> {
                    try (DrawOrderOps ops = DrawOrderOps.bind(modelingCommandResolver, false)) {
                        final List<Object> orderedMeshes =
                                collectSelectedArtMeshesInPartTreeOrder(ops, context.modelSource(), targets);
                        if (orderedMeshes.isEmpty()) {
                            return false;
                        }
                        return applyDrawOrder(
                                ops,
                                context,
                                orderedMeshes,
                                groupUndo,
                                request.startValue(),
                                request.stepValue(),
                                undoLabel);
                    }
                },
                MODELING_MODEL_SOURCE_ROOT_PART,
                MODELING_PART_SOURCE_CLASS,
                MODELING_PART_SOURCE_CHILDREN,
                Aliases.MODELING_ART_MESH_CLASS,
                Aliases.MODELING_ART_MESH_KEYFORMS,
                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
                Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES);
    }

    private List<Object> collectAllEligibleArtMeshesInPartTreeOrder(final DrawOrderOps ops, final Object modelSource) {
        final Object rootPart = ops.rootPart.invoke(modelSource);
        if (rootPart == null) {
            return List.of();
        }
        final List<Object> ordered = new ArrayList<>();
        final Set<Object> visitedParts = Collections.newSetFromMap(new IdentityHashMap<>());
        collectAllEligibleArtMeshesFromPart(ops, rootPart, ordered, visitedParts);
        return ordered;
    }

    private void collectAllEligibleArtMeshesFromPart(
            final DrawOrderOps ops, final Object part, final List<Object> ordered, final Set<Object> visitedParts) {
        if (part == null || !visitedParts.add(part)) {
            return;
        }
        final Object rawChildren = ops.partChildren.invoke(part);
        if (!(rawChildren instanceof List<?> children)) {
            return;
        }
        for (Object child : children) {
            if (child == null) {
                continue;
            }
            if (ops.artMeshClass.isInstance(child)) {
                ordered.add(child);
            } else if (ops.partSourceClass.isInstance(child)) {
                if (Boolean.TRUE.equals(ops.partIsSketch.invoke(child))
                        || Boolean.TRUE.equals(ops.partEnableDrawOrderGroup.invoke(child))) {
                    continue;
                }
                collectAllEligibleArtMeshesFromPart(ops, child, ordered, visitedParts);
            }
        }
    }

    private List<Object> collectSelectedArtMeshesInPartTreeOrder(
            final DrawOrderOps ops, final Object modelSource, final List<?> targets) {
        final Set<Object> selectedSet = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object target : targets) {
            if (target != null && ops.artMeshClass.isInstance(target)) {
                selectedSet.add(target);
            }
        }
        if (selectedSet.isEmpty()) {
            return List.of();
        }
        final Object rootPart = ops.rootPart.invoke(modelSource);
        if (rootPart == null) {
            return List.of();
        }
        final List<Object> ordered = new ArrayList<>(selectedSet.size());
        final Set<Object> visitedParts = Collections.newSetFromMap(new IdentityHashMap<>());
        collectSelectedArtMeshesFromPart(ops, rootPart, selectedSet, ordered, visitedParts);
        return ordered;
    }

    private void collectSelectedArtMeshesFromPart(
            final DrawOrderOps ops,
            final Object part,
            final Set<Object> selectedSet,
            final List<Object> ordered,
            final Set<Object> visitedParts) {
        if (part == null || !visitedParts.add(part)) {
            return;
        }
        final Object rawChildren = ops.partChildren.invoke(part);
        if (!(rawChildren instanceof List<?> children)) {
            return;
        }
        for (Object child : children) {
            if (child == null) {
                continue;
            }
            if (ops.artMeshClass.isInstance(child)) {
                if (selectedSet.contains(child)) {
                    ordered.add(child);
                }
            } else if (ops.partSourceClass.isInstance(child)) {
                collectSelectedArtMeshesFromPart(ops, child, selectedSet, ordered, visitedParts);
            }
        }
    }

    private boolean applyDrawOrder(
            final DrawOrderOps ops,
            final VerifiedCommandSupport.ModelingContext context,
            final List<Object> orderedTargets,
            final Object groupUndo,
            final int startValue,
            final int stepValue,
            final String undoLabel) {
        int updatedForms = 0;
        int currentValue = startValue;
        for (Object target : orderedTargets) {
            final int clamped = Math.max(0, Math.min(1000, currentValue));
            final Object keyforms = ops.artMeshKeyforms.invoke(target);
            if (keyforms instanceof List<?> forms) {
                for (Object form : forms) {
                    if (form == null) {
                        continue;
                    }
                    registerSimpleUndo(undoLabel, form, groupUndo);
                    ops.drawableFormSetDrawOrder.invoke(form, clamped);
                    final int actual = (Integer) ops.drawableFormGetDrawOrder.invoke(form);
                    if (actual != clamped) {
                        throw new IllegalStateException(
                                "Draw order readback mismatch: expected=" + clamped + " actual=" + actual);
                    }
                    updatedForms++;
                }
            }
            currentValue -= stepValue;
        }
        if (updatedForms == 0) {
            return false;
        }
        ops.modelSourceUpdateInstances.invoke(context.modelSource());
        return true;
    }

    private static final class DrawOrderOps implements AutoCloseable {
        private final VerifiedCallSiteBundle bundle;
        final VerifiedMethodCallSite rootPart;
        final VerifiedClassCheck partSourceClass;
        final VerifiedMethodCallSite partChildren;
        final VerifiedMethodCallSite partIsSketch;
        final VerifiedMethodCallSite partEnableDrawOrderGroup;
        final VerifiedClassCheck artMeshClass;
        final VerifiedMethodCallSite artMeshKeyforms;
        final VerifiedMethodCallSite drawableFormSetDrawOrder;
        final VerifiedMethodCallSite drawableFormGetDrawOrder;
        final VerifiedMethodCallSite modelSourceUpdateInstances;

        private DrawOrderOps(final VerifiedCallSiteBundle bundle, final boolean includeAllMeshFilters) {
            this.bundle = bundle;
            this.rootPart = bundle.bind(MODELING_MODEL_SOURCE_ROOT_PART);
            this.partSourceClass = bundle.bindClass(MODELING_PART_SOURCE_CLASS);
            this.partChildren = bundle.bind(MODELING_PART_SOURCE_CHILDREN);
            this.partIsSketch = includeAllMeshFilters ? bundle.bind(MODELING_PART_SOURCE_IS_SKETCH) : null;
            this.partEnableDrawOrderGroup =
                    includeAllMeshFilters ? bundle.bind(MODELING_PART_SOURCE_ENABLE_DRAW_ORDER_GROUP) : null;
            this.artMeshClass = bundle.bindClass(Aliases.MODELING_ART_MESH_CLASS);
            this.artMeshKeyforms = bundle.bind(Aliases.MODELING_ART_MESH_KEYFORMS);
            this.drawableFormSetDrawOrder = bundle.bind(Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER);
            this.drawableFormGetDrawOrder = bundle.bind(Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER);
            this.modelSourceUpdateInstances = bundle.bind(Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES);
        }

        static DrawOrderOps bind(final VerifiedMemberResolver resolver, final boolean includeAllMeshFilters) {
            return VerifiedCallSiteBundle.build(resolver, bundle -> new DrawOrderOps(bundle, includeAllMeshFilters));
        }

        @Override
        public void close() {
            bundle.close();
        }
    }

    private void registerSimpleUndo(final String label, final Object target, final Object groupUndo) {
        final Object undo =
                support.callSites(support.resolver()).newCanvasSimpleUndo().construct(label, target, null);
        support.callSites(support.resolver()).canvasGroupAdd().invoke(groupUndo, undo);
    }

    private static int countDescriptorParameters(final String descriptor) {
        final int end = descriptor.indexOf(')');
        if (descriptor.isEmpty() || descriptor.charAt(0) != '(' || end < 1) {
            throw new IllegalStateException("Invalid JVM method descriptor: " + descriptor);
        }
        int count = 0;
        int i = 1;
        while (i < end) {
            char c = descriptor.charAt(i);
            while (c == '[') {
                i++;
                c = descriptor.charAt(i);
            }
            if (c == 'L') {
                final int semi = descriptor.indexOf(';', i);
                if (semi < 0 || semi > end) {
                    throw new IllegalStateException("Invalid JVM method descriptor: " + descriptor);
                }
                i = semi + 1;
            } else {
                i++;
            }
            count++;
        }
        return count;
    }

    private static String lastObjectParameterInternalName(final String descriptor) {
        final int end = descriptor.indexOf(')');
        if (descriptor.isEmpty() || descriptor.charAt(0) != '(' || end < 1) {
            return null;
        }
        String lastObject = null;
        int i = 1;
        while (i < end) {
            char c = descriptor.charAt(i);
            while (c == '[') {
                i++;
                c = descriptor.charAt(i);
            }
            if (c == 'L') {
                final int semi = descriptor.indexOf(';', i);
                if (semi < 0 || semi > end) {
                    return null;
                }
                lastObject = descriptor.substring(i + 1, semi);
                i = semi + 1;
            } else {
                lastObject = null;
                i++;
            }
        }
        return lastObject;
    }

    private static Object createNoopFunction0Callback(final VerifiedMemberResolver resolver) {
        final String descriptor = resolver.verifiedSelector(Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH)
                .descriptor();
        final String callbackInternalName = lastObjectParameterInternalName(descriptor);
        if (callbackInternalName == null) {
            throw new IllegalStateException("updateMesh callback parameter type missing in descriptor: " + descriptor);
        }
        final ClassLoader loader = resolver.hostClassLoader();
        final Class<?> callbackType;
        try {
            callbackType = HostClassCache.load(loader, callbackInternalName.replace('/', '.'), false);
        } catch (ClassNotFoundException | LinkageError failure) {
            throw new IllegalStateException(
                    "Failed to load updateMesh callback type: " + callbackInternalName, failure);
        }
        if (!callbackType.isInterface()) {
            throw new IllegalStateException("updateMesh callback type is not an interface: " + callbackType.getName());
        }
        final Object unitInstance = HostKotlinInterop.kotlinUnitOrNull(loader);
        return Proxy.newProxyInstance(
                callbackType.getClassLoader(), new Class<?>[] {callbackType}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "TurboismNoopMeshUpdateCallback";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    return unitInstance;
                });
    }
}
