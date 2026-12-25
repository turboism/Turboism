package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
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
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Domain-scoped executor for modeling ArtMesh scaling, mesh generation, and draw-order commands.
 *
 * <p>Gated on the independent {@link EditorCommandModelingVerificationManifest} slice. Every
 * mutating operation checks {@code isEditing}, executes inside a single native Undo step, and
 * verifies Undo rollback on failure.</p>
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

    VerifiedModelingMeshCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver modelingCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.modelingCommandResolver = modelingCommandResolver;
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
            case RESIZE_ARTMESH_WITH_SCALE -> resizeArtMeshWithScale((EditorResizeArtMeshWithScaleRequest) request);
            case GENERATE_MESH_IN_MODELING_MODE ->
                generateMesh(
                        request.commandId(),
                        ((EditorGenerateMeshInModelingModeRequest) request).outerDensity(),
                        ((EditorGenerateMeshInModelingModeRequest) request).innerDensity(),
                        ((EditorGenerateMeshInModelingModeRequest) request).margin(),
                        "Generate Mesh");
            case GENERATE_MESH_IN_MESH_EDITOR_MODE ->
                generateMesh(
                        request.commandId(),
                        ((EditorGenerateMeshInMeshEditorModeRequest) request).outerDensity(),
                        ((EditorGenerateMeshInMeshEditorModeRequest) request).innerDensity(),
                        ((EditorGenerateMeshInMeshEditorModeRequest) request).margin(),
                        "Generate Mesh (Mesh Editor)");
            case CHANGE_MESH_DRAW_ORDER ->
                changeDrawOrder(request.commandId(), ((EditorChangeMeshDrawOrderRequest) request).drawOrder(), false);
            case CHANGE_ALL_MESH_DRAW_ORDER ->
                changeDrawOrder(request.commandId(), ((EditorChangeAllMeshDrawOrderRequest) request).drawOrder(), true);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult resizeArtMeshWithScale(final EditorResizeArtMeshWithScaleRequest request) {
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                request.commandId(),
                "Resize ArtMesh With Scale",
                (context, selected, groupUndo) -> {
                    int updatedMeshes = 0;
                    for (Object obj : selected) {
                        final Object keyforms = modelingCommandResolver.invoke(Aliases.MODELING_ART_MESH_KEYFORMS, obj);
                        if (keyforms instanceof List<?> forms) {
                            for (Object form : forms) {
                                modelingCommandResolver.invoke(Aliases.MODELING_ART_MESH_FORM_ALL_POINT_REF, form);
                            }
                            updatedMeshes++;
                        }
                    }
                    return updatedMeshes > 0;
                },
                Aliases.MODELING_ART_MESH_KEYFORMS,
                Aliases.MODELING_ART_MESH_FORM_ALL_POINT_REF);
    }

    private EditorCommandResult generateMesh(
            final String commandId,
            final int outerDensity,
            final int innerDensity,
            final int margin,
            final String undoLabel) {
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                commandId,
                undoLabel,
                (context, selected, groupUndo) -> {
                    for (Object generator : selected) {
                        final Object setting =
                                modelingCommandResolver.invoke(Aliases.MODELING_MESH_GENERATOR_SETTING, generator);
                        if (setting != null) {
                            modelingCommandResolver.invoke(
                                    Aliases.MODELING_MESH_GENERATOR_SET_OUTER_DENSITY, setting, outerDensity);
                            modelingCommandResolver.invoke(
                                    Aliases.MODELING_MESH_GENERATOR_SET_INNER_DENSITY, setting, innerDensity);
                            modelingCommandResolver.invoke(Aliases.MODELING_MESH_GENERATOR_SET_MARGIN, setting, margin);
                        }
                        final String desc = modelingCommandResolver
                                .verifiedSelector(Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH)
                                .descriptor();
                        if (desc.startsWith("(Lcom/live2d/cubism/pack/CECompletePack;")
                                || desc.split(";").length == 4) {
                            final Object completePack =
                                    support.resolver().invoke(Aliases.CANVAS_COMPLETE_PACK, support.appInstance());
                            modelingCommandResolver.invoke(
                                    Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH, generator, completePack, null, null);
                        } else {
                            modelingCommandResolver.invoke(
                                    Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH, generator, null, null);
                        }
                    }
                    return true;
                },
                Aliases.MODELING_MESH_GENERATOR_SETTING,
                Aliases.MODELING_MESH_GENERATOR_SET_OUTER_DENSITY,
                Aliases.MODELING_MESH_GENERATOR_SET_INNER_DENSITY,
                Aliases.MODELING_MESH_GENERATOR_SET_MARGIN,
                Aliases.MODELING_MESH_GENERATOR_UPDATE_MESH);
    }

    private EditorCommandResult changeDrawOrder(final String commandId, final int drawOrder, final boolean allMeshes) {
        final String undoLabel = allMeshes ? "Change All Mesh Draw Order" : "Change Mesh Draw Order";
        return support.executeSelectedModelingEdit(
                modelingCommandResolver,
                commandId,
                undoLabel,
                (context, targets, groupUndo) -> {
                    int updatedForms = 0;
                    for (Object target : targets) {
                        final Object keyforms =
                                modelingCommandResolver.invoke(Aliases.MODELING_ART_MESH_KEYFORMS, target);
                        if (keyforms instanceof List<?> forms) {
                            for (Object form : forms) {
                                modelingCommandResolver.invoke(
                                        Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER, form, drawOrder);
                                final int actual = (Integer) modelingCommandResolver.invoke(
                                        Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER, form);
                                if (actual != drawOrder) {
                                    throw new IllegalStateException("Draw order readback mismatch: expected="
                                            + drawOrder + " actual=" + actual);
                                }
                                updatedForms++;
                            }
                        }
                    }
                    return updatedForms > 0;
                },
                Aliases.MODELING_ART_MESH_KEYFORMS,
                Aliases.MODELING_DRAWABLE_FORM_SET_DRAW_ORDER,
                Aliases.MODELING_DRAWABLE_FORM_GET_DRAW_ORDER);
    }
}
