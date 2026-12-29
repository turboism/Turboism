package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
import java.util.Arrays;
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

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE,
            EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE,
            EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE,
            EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER,
            EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver modelingCommandResolver;
    private volatile VerifiedEditorCommandAdapter.MeshEditCommandLifecycle meshEditCommandLifecycle =
            (operation, commandId, action) -> action.get();

    VerifiedModelingMeshCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver modelingCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.modelingCommandResolver = modelingCommandResolver;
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
            case GENERATE_MESH_IN_MODELING_MODE ->
                executeWithMeshLifecycle(
                        MeshEditLifecycleEvent.Operation.GENERATE_MESH,
                        request.commandId(),
                        () -> generateMesh(
                                request.commandId(),
                                ((EditorGenerateMeshInModelingModeRequest) request).outerDensity(),
                                ((EditorGenerateMeshInModelingModeRequest) request).innerDensity(),
                                ((EditorGenerateMeshInModelingModeRequest) request).margin(),
                                false,
                                "Generate Mesh"));
            case GENERATE_MESH_IN_MESH_EDITOR_MODE ->
                executeWithMeshLifecycle(
                        MeshEditLifecycleEvent.Operation.GENERATE_MESH,
                        request.commandId(),
                        () -> generateMesh(
                                request.commandId(),
                                ((EditorGenerateMeshInMeshEditorModeRequest) request).outerDensity(),
                                ((EditorGenerateMeshInMeshEditorModeRequest) request).innerDensity(),
                                ((EditorGenerateMeshInMeshEditorModeRequest) request).margin(),
                                true,
                                "Generate Mesh (Mesh Editor)"));
            case CHANGE_MESH_DRAW_ORDER ->
                changeDrawOrder(request.commandId(), ((EditorChangeMeshDrawOrderRequest) request).drawOrder(), false);
            case CHANGE_ALL_MESH_DRAW_ORDER ->
                changeDrawOrder(request.commandId(), ((EditorChangeAllMeshDrawOrderRequest) request).drawOrder(), true);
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
        support.requireResolvable(Aliases.CANVAS_SIMPLE_UNDO, Aliases.CANVAS_GROUP_ADD);
        final double scaleX = request.scaleX();
        final double scaleY = request.scaleY();
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Resize ArtMesh With Scale",
                (context, selected, groupUndo) -> {
                    int updatedForms = 0;
                    for (Object obj : selected) {
                        if (obj == null
                                || !support.callSites(modelingCommandResolver)
                                        .modelingArtMeshClass()
                                        .isInstance(obj)) {
                            continue;
                        }
                        final Object keyforms = support.callSites(modelingCommandResolver)
                                .modelingArtMeshKeyforms()
                                .invoke(obj);
                        if (!(keyforms instanceof List<?> forms)) {
                            continue;
                        }
                        for (Object form : forms) {
                            if (form == null) {
                                continue;
                            }
                            final Object rawPositions = support.callSites(modelingCommandResolver)
                                    .modelingArtMeshFormGetPositions()
                                    .invoke(form);
                            if (!(rawPositions instanceof float[] positions)
                                    || positions.length < 2
                                    || (positions.length & 1) != 0) {
                                continue;
                            }
                            final float[] scaled = scaleAroundBoundingBoxCenter(positions, scaleX, scaleY);
                            registerSimpleUndo("Resize ArtMesh With Scale", form, groupUndo);
                            support.callSites(modelingCommandResolver)
                                    .modelingArtMeshFormSetPositions()
                                    .invoke(form, (Object) scaled);
                            final Object readback = support.callSites(modelingCommandResolver)
                                    .modelingArtMeshFormGetPositions()
                                    .invoke(form);
                            if (!(readback instanceof float[] actual) || !Arrays.equals(actual, scaled)) {
                                throw new IllegalStateException("ArtMesh vertex positions readback mismatch");
                            }
                            updatedForms++;
                        }
                    }
                    if (updatedForms == 0) {
                        return false;
                    }
                    support.callSites(modelingCommandResolver)
                            .modelingModelSourceUpdateInstances()
                            .invoke(context.modelSource());
                    return true;
                },
                Aliases.MODELING_ART_MESH_CLASS,
                Aliases.MODELING_ART_MESH_KEYFORMS,
                Aliases.MODELING_ART_MESH_FORM_GET_POSITIONS,
                Aliases.MODELING_ART_MESH_FORM_SET_POSITIONS,
                Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES);
    }

    private EditorCommandResult generateMesh(
            final String commandId,
            final int outerDensity,
            final int innerDensity,
            final int margin,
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
                                context,
                                targets,
                                groupUndo,
                                outerDensity,
                                innerDensity,
                                margin,
                                usesThreeArgUpdateMesh,
                                undoLabel);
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
                    Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH,
                    Aliases.MODELING_UI_EVENT_UPDATED_DIRECTLY);
        }
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                commandId,
                undoLabel,
                (context, selected, groupUndo) -> applyMeshGeneration(
                        context,
                        selected,
                        groupUndo,
                        outerDensity,
                        innerDensity,
                        margin,
                        usesThreeArgUpdateMesh,
                        undoLabel),
                Aliases.MODELING_ART_MESH_CLASS,
                Aliases.MODELING_CONTROLLABLE_GET_EXTENSIONS,
                Aliases.MODELING_CONTROLLABLE_ADD_EXTENSION,
                Aliases.MODELING_MESH_GENERATOR_CLASS,
                Aliases.MODELING_MESH_GENERATOR_CTOR,
                Aliases.MODELING_MESH_GENERATOR_SETTING,
                Aliases.MODELING_MESH_GENERATOR_SET_OUTER_DENSITY,
                Aliases.MODELING_MESH_GENERATOR_SET_INNER_DENSITY,
                Aliases.MODELING_MESH_GENERATOR_SET_MARGIN,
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
            final int outerDensity,
            final int innerDensity,
            final int margin,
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
        for (Object artMesh : artMeshes) {
            registerSimpleUndo(undoLabel, artMesh, groupUndo);
            final Object extension = resolveOrAttachMeshGeneratorExtension(artMesh);
            final Object setting = Objects.requireNonNull(
                    support.callSites(modelingCommandResolver)
                            .modelingMeshGeneratorSetting()
                            .invoke(extension),
                    "MeshGenerateSetting must not be null");
            support.callSites(modelingCommandResolver)
                    .modelingMeshGeneratorSetOuterDensity()
                    .invoke(setting, outerDensity);
            support.callSites(modelingCommandResolver)
                    .modelingMeshGeneratorSetInnerDensity()
                    .invoke(setting, innerDensity);
            support.callSites(modelingCommandResolver)
                    .modelingMeshGeneratorSetMargin()
                    .invoke(setting, margin);
            if (usesThreeArgUpdateMesh) {
                support.callSites(modelingCommandResolver)
                        .modelingMeshGeneratorUpdateMesh()
                        .invoke(extension, completePack, eventType, callback);
            } else {
                support.callSites(modelingCommandResolver)
                        .modelingMeshGeneratorUpdateMesh()
                        .invoke(extension, eventType, callback);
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

    private EditorCommandResult changeDrawOrder(final String commandId, final int drawOrder, final boolean allMeshes) {
        support.requireResolvable(Aliases.CANVAS_SIMPLE_UNDO, Aliases.CANVAS_GROUP_ADD);
        final String undoLabel = allMeshes ? "Change All Mesh Draw Order" : "Change Mesh Draw Order";
        if (allMeshes) {
            return support.executeModelWideModelingEdit(
                    modelingCommandResolver,
                    commandId,
                    undoLabel,
                    (context, ignored, groupUndo) -> {
                        final Object rawMeshes = support.callSites(modelingCommandResolver)
                                .modelingModelSourceAllArtMeshes()
                                .invoke(context.modelSource());
                        if (!(rawMeshes instanceof List<?> meshes) || meshes.isEmpty()) {
                            return false;
                        }
                        return applyDrawOrder(context, meshes, groupUndo, drawOrder, undoLabel);
                    },
                    Aliases.MODELING_MODEL_SOURCE_ALL_ART_MESHES,
                    Aliases.MODELING_ART_MESH_CLASS,
                    Aliases.MODELING_ART_MESH_KEYFORMS,
                    Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                    Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
                    Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES);
        }
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                commandId,
                undoLabel,
                (context, targets, groupUndo) -> applyDrawOrder(context, targets, groupUndo, drawOrder, undoLabel),
                Aliases.MODELING_ART_MESH_CLASS,
                Aliases.MODELING_ART_MESH_KEYFORMS,
                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER,
                Aliases.MODELING_MODEL_SOURCE_UPDATE_INSTANCES);
    }

    private boolean applyDrawOrder(
            final VerifiedCommandSupport.ModelingContext context,
            final List<?> targets,
            final Object groupUndo,
            final int drawOrder,
            final String undoLabel) {
        int updatedForms = 0;
        for (Object target : targets) {
            if (target == null
                    || !support.callSites(modelingCommandResolver)
                            .modelingArtMeshClass()
                            .isInstance(target)) {
                continue;
            }
            final Object keyforms = support.callSites(modelingCommandResolver)
                    .modelingArtMeshKeyforms()
                    .invoke(target);
            if (!(keyforms instanceof List<?> forms)) {
                continue;
            }
            for (Object form : forms) {
                if (form == null) {
                    continue;
                }
                registerSimpleUndo(undoLabel, form, groupUndo);
                support.callSites(modelingCommandResolver)
                        .modelingDrawableFormSetDrawOrder()
                        .invoke(form, drawOrder);
                final int actual = (Integer) support.callSites(modelingCommandResolver)
                        .modelingDrawableFormGetDrawOrder()
                        .invoke(form);
                if (actual != drawOrder) {
                    throw new IllegalStateException(
                            "Draw order readback mismatch: expected=" + drawOrder + " actual=" + actual);
                }
                updatedForms++;
            }
        }
        if (updatedForms == 0) {
            return false;
        }
        support.callSites(modelingCommandResolver)
                .modelingModelSourceUpdateInstances()
                .invoke(context.modelSource());
        return true;
    }

    private void registerSimpleUndo(final String label, final Object target, final Object groupUndo) {
        final Object undo =
                support.callSites(support.resolver()).newCanvasSimpleUndo().construct(label, target, null);
        support.callSites(support.resolver()).canvasGroupAdd().invoke(groupUndo, undo);
    }

    private static float[] scaleAroundBoundingBoxCenter(
            final float[] positions, final double scaleX, final double scaleY) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < positions.length; i += 2) {
            final double x = positions[i];
            final double y = positions[i + 1];
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        final double centerX = (minX + maxX) * 0.5;
        final double centerY = (minY + maxY) * 0.5;
        final float[] scaled = new float[positions.length];
        for (int i = 0; i < positions.length; i += 2) {
            scaled[i] = (float) (centerX + (positions[i] - centerX) * scaleX);
            scaled[i + 1] = (float) (centerY + (positions[i + 1] - centerY) * scaleY);
        }
        return scaled;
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
