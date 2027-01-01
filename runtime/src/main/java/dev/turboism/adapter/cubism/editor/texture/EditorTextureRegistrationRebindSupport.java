package dev.turboism.adapter.cubism.editor.texture;

import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.list;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.runVetoedLifecycle;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.VerifiedEditorAuthoringTransactionHost;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.ModelImageLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import java.util.List;
import java.util.Objects;

/**
 * Package-private orchestration for single-transaction image registration + ArtMesh rebinding and shared rebind
 * member construction.
 */
final class EditorTextureRegistrationRebindSupport {
    private EditorTextureRegistrationRebindSupport() {}

    static ModelImageBinding registerImageAndRebind(
            final EditorTextureRegistrationBindingAccess access,
            final String identity,
            final Object source,
            final Object model,
            final AuthorizedImageContent image,
            final ArtMeshId target,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs) {
        access.requireRegisterBindAuthorization();
        access.requireRebindAuthorization();
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(target, "target");
        access.modelGuard.requireCurrent(identity, model);
        return EditorHostThread.dispatch("Model image registration and rebinding", () -> {
            access.modelGuard.requireCurrent(identity, model);
            access.resolveBoundDocument(source, model);
            final long generation = access.generationOf(identity);
            final VerifiedEditorAuthoringTransactionHost host = access.selfHost(identity, source, model, generation);
            final EditorAuthoringTransactionCoordinator active = access.authoringCoordinator != null
                    ? access.authoringCoordinator
                    : new EditorAuthoringTransactionCoordinator(host);
            final EditorAuthoringTransactionCoordinator.Binding binding = access.bindingSupplier != null
                    ? access.bindingSupplier.get()
                    : host.binding(EditorTextureRegistrationBindingAccess.REGISTER_PLUGIN_ID)
                            .orElseThrow(() -> new IllegalStateException("Editor authoring binding is unavailable."));
            final Object meshSource = access.resolveArtMeshSource(source, target);
            final Object extension = access.requireRebindableExtension(meshSource);
            final List<Object> oldInputs = List.copyOf(list(
                    access.callSites,
                    EditorTextureRegistrationBindingAccess.EXTENSION_INPUTS,
                    extension,
                    "texture input"));
            final Object targetState = access.callSites.textureStateModelImage().readStatic();
            final ModelImageLifecycleEvents.Context context = ModelImageLifecycleEvents.Context.of(
                            ModelImageLifecycleEvent.Operation.REGISTER_IMAGE_AND_REBIND, identity)
                    .withArtMeshId(target)
                    .withGroupName(access.activeGroupName(model, image))
                    .withRebindFlags(syncSourceUvs, removePreviousInputs);
            return runVetoedLifecycle(
                    access.modelImageLifecycleEvents(), context, "Register and Rebind Model Image", () -> {
                        image.claim();
                        return access.participateOrExecute(
                                active, binding, "Turboism: Register and Rebind Model Image", () -> {
                                    final EditorTextureRegistrationBindingAccess.RegistrationMembers registration =
                                            access.buildRegistration(source, model, image);
                                    active.mutate(
                                            binding,
                                            access.registrationContribution(
                                                    binding,
                                                    CubismOperation.REGISTER_MODEL_IMAGE.id(),
                                                    source,
                                                    registration));
                                    final Object targetInput = access.callSites
                                            .newTextureInputModelImageCreate()
                                            .construct(extension, registration.modelImage);
                                    final EditorTextureRegistrationBindingAccess.RebindMembers members =
                                            buildRebindMembers(
                                                    access,
                                                    target,
                                                    meshSource,
                                                    extension,
                                                    oldInputs,
                                                    targetInput,
                                                    targetState,
                                                    syncSourceUvs,
                                                    removePreviousInputs,
                                                    "model-image:" + registration.modelImageGuidValue);
                                    active.mutate(
                                            binding,
                                            access.rebindContribution(
                                                    binding,
                                                    CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT.id(),
                                                    meshSource,
                                                    "Turboism: Register and Rebind Model Image",
                                                    members));
                                    return access.handle(
                                            identity,
                                            binding,
                                            registration.rawImageGuidValue,
                                            registration.modelImageGuidValue,
                                            target);
                                });
                    });
        });
    }

    static EditorTextureRegistrationBindingAccess.RebindMembers buildRebindMembers(
            final EditorTextureRegistrationBindingAccess access,
            final ArtMeshId target,
            final Object meshSource,
            final Object extension,
            final List<Object> oldInputs,
            final Object targetInput,
            final Object targetState,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs,
            final String targetSummary) {
        final List<Object> inputsToRemove = removePreviousInputs
                ? oldInputs.stream().filter(input -> input != targetInput).toList()
                : List.of();
        return access
        .new RebindMembers(
                target.value(),
                extension,
                oldInputs,
                targetInput,
                inputsToRemove,
                access.callSites.textureInputExtensionCurrentInput().invoke(extension),
                access.callSites.artMeshSourceTexture().invoke(meshSource),
                access.callSites.artMeshSourceTextureState().invoke(meshSource),
                targetState,
                access.copyUvs(meshSource),
                syncSourceUvs,
                targetSummary);
    }

    static ArtMeshTextureInputs executeRebind(
            final EditorTextureRegistrationBindingAccess access,
            final EditorAuthoringTransactionCoordinator active,
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final Object source,
            final ArtMeshId target,
            final Object meshSource,
            final Object extension,
            final List<Object> oldInputs,
            final Object targetInput,
            final Object targetState,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs,
            final String transactionLabel,
            final String targetSummary) {
        final EditorTextureRegistrationBindingAccess.RebindMembers members = buildRebindMembers(
                access,
                target,
                meshSource,
                extension,
                oldInputs,
                targetInput,
                targetState,
                syncSourceUvs,
                removePreviousInputs,
                targetSummary);
        return access.participateOrExecute(active, binding, transactionLabel, () -> {
            active.mutate(
                    binding,
                    access.rebindContribution(
                            binding,
                            CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT.id(),
                            meshSource,
                            transactionLabel,
                            members));
            return access.snapshotArtMeshTextureInputs(source, target, extension);
        });
    }
}
