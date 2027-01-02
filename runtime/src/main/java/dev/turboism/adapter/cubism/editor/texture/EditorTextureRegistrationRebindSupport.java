package dev.turboism.adapter.cubism.editor.texture;

import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.guidValue;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.list;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.runVetoedLifecycle;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.texture.lifecycle.ModelImageLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.adapter.cubism.editor.transaction.VerifiedEditorAuthoringTransactionHost;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
                                    final RebindMembers members = buildRebindMembers(
                                            access,
                                            target,
                                            meshSource,
                                            extension,
                                            oldInputs,
                                            targetInput,
                                            targetState,
                                            syncSourceUvs,
                                            removePreviousInputs,
                                            HistoryVocabulary.encodeValueToken(
                                                    "TEXTURE_INPUT_MODEL_IMAGE_ID", registration.modelImageGuidValue));
                                    active.mutate(
                                            binding,
                                            rebindContribution(
                                                    access,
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

    static RebindMembers buildRebindMembers(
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
        return new RebindMembers(
                access,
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
        final RebindMembers members = buildRebindMembers(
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
                    rebindContribution(
                            access,
                            binding,
                            CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT.id(),
                            meshSource,
                            transactionLabel,
                            members));
            return access.snapshotArtMeshTextureInputs(source, target, extension);
        });
    }

    private static EditorUndoContribution rebindContribution(
            final EditorTextureRegistrationBindingAccess access,
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final String operationId,
            final Object meshSource,
            final String label,
            final RebindMembers members) {
        final Object uuUndo = access.callSites.uuUndoInstance().readStatic();
        return new EditorUndoContribution(
                operationId,
                binding.modelIdentity() + ":art-mesh:" + members.meshId,
                label,
                (edit, transactionLabel) -> {
                    final Object undoable = access.callSites
                            .uuUndoLocalSimpleCreate()
                            .invoke(
                                    uuUndo,
                                    transactionLabel,
                                    Boolean.FALSE,
                                    access.resolver.createFunctionalArgumentProxy(
                                            EditorTextureRegistrationBindingAccess.UU_UNDO_CREATE, 2, ignored -> {
                                                members.applyForward(meshSource);
                                                return null;
                                            }),
                                    access.resolver.createFunctionalArgumentProxy(
                                            EditorTextureRegistrationBindingAccess.UU_UNDO_CREATE, 3, ignored -> {
                                                members.applyBackward(meshSource);
                                                return null;
                                            }),
                                    null);
                    access.admit(edit, undoable);
                },
                () -> members.applyForward(meshSource),
                () -> members.applied(meshSource),
                () -> members.applyBackward(meshSource),
                () -> members.reverted(meshSource),
                EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.MARK_DIRTY,
                        EditorRefreshRequirement.CANVAS),
                members.detail(binding.pluginId(), operationId));
    }

    static final class RebindMembers {
        private final EditorTextureRegistrationBindingAccess access;
        private final String meshId;
        private final Object extension;
        private final List<Object> oldInputs;
        private final Object targetInput;
        private final List<Object> inputsToRemove;
        private final Object oldCurrent;
        private final Object oldTexture;
        private final Object oldState;
        private final Object targetState;
        private final float[] oldUvs;
        private final boolean syncSourceUvs;
        private final String targetSummary;
        private final Object[] newTexture = new Object[1];
        private final float[][] newUvs = new float[1][];

        RebindMembers(
                final EditorTextureRegistrationBindingAccess access,
                final String meshId,
                final Object extension,
                final List<Object> oldInputs,
                final Object targetInput,
                final List<Object> inputsToRemove,
                final Object oldCurrent,
                final Object oldTexture,
                final Object oldState,
                final Object targetState,
                final float[] oldUvs,
                final boolean syncSourceUvs,
                final String targetSummary) {
            this.access = access;
            this.meshId = meshId;
            this.extension = extension;
            this.oldInputs = oldInputs;
            this.targetInput = targetInput;
            this.inputsToRemove = inputsToRemove;
            this.oldCurrent = oldCurrent;
            this.oldTexture = oldTexture;
            this.oldState = oldState;
            this.targetState = targetState;
            this.oldUvs = oldUvs;
            this.syncSourceUvs = syncSourceUvs;
            this.targetSummary = targetSummary;
        }

        private void applyForward(final Object meshSource) {
            if (!containsByIdentity(
                    list(
                            access.callSites,
                            EditorTextureRegistrationBindingAccess.EXTENSION_INPUTS,
                            extension,
                            "texture input"),
                    targetInput)) {
                access.callSites.textureInputExtensionAddInput().invoke(extension, targetInput);
            }
            for (final Object obsolete : inputsToRemove) {
                if (containsByIdentity(
                        list(
                                access.callSites,
                                EditorTextureRegistrationBindingAccess.EXTENSION_INPUTS,
                                extension,
                                "texture input"),
                        obsolete)) {
                    access.callSites.textureInputExtensionRemoveInput().invoke(extension, obsolete);
                }
            }
            access.callSites.textureInputExtensionSetCurrentInput().invoke(extension, targetInput);
            if (syncSourceUvs) {
                access.callSites.textureInputExtensionUpdateArtMeshSourceUvs().invoke(extension);
                Object updatedTexture = access.callSites.artMeshSourceTexture().invoke(meshSource);
                if (updatedTexture == null) {
                    updatedTexture = access.cachedImageTexture(targetInput);
                    access.callSites.artMeshSourceSetTexture().invoke(meshSource, updatedTexture);
                }
                newTexture[0] = updatedTexture;
                newUvs[0] = access.copyUvs(meshSource);
            } else {
                newTexture[0] = access.cachedImageTexture(targetInput);
                access.callSites.artMeshSourceSetTexture().invoke(meshSource, newTexture[0]);
            }
            access.callSites.artMeshSourceSetTextureState().invoke(meshSource, targetState);
        }

        private void applyBackward(final Object meshSource) {
            final List<Object> currentInputs = List.copyOf(list(
                    access.callSites,
                    EditorTextureRegistrationBindingAccess.EXTENSION_INPUTS,
                    extension,
                    "texture input"));
            for (final Object item : currentInputs) {
                access.callSites.textureInputExtensionRemoveInput().invoke(extension, item);
            }
            for (final Object original : oldInputs) {
                access.callSites.textureInputExtensionAddInput().invoke(extension, original);
            }
            access.callSites.textureInputExtensionSetCurrentInput().invoke(extension, oldCurrent);
            access.callSites.artMeshSourceSetTexture().invoke(meshSource, oldTexture);
            access.callSites.artMeshSourceSetTextureState().invoke(meshSource, oldState);
            if (oldUvs != null) {
                access.callSites.artMeshSourceSetUvs().invoke(meshSource, oldUvs.clone());
            }
        }

        private boolean applied(final Object meshSource) {
            final List<?> inputs = list(
                    access.callSites,
                    EditorTextureRegistrationBindingAccess.EXTENSION_INPUTS,
                    extension,
                    "texture input");
            if (!containsByIdentity(inputs, targetInput)) {
                return false;
            }
            for (final Object obsolete : inputsToRemove) {
                if (containsByIdentity(inputs, obsolete)) {
                    return false;
                }
            }
            if (access.callSites.textureInputExtensionCurrentInput().invoke(extension) != targetInput
                    || access.callSites.artMeshSourceTexture().invoke(meshSource) != newTexture[0]
                    || access.callSites.artMeshSourceTextureState().invoke(meshSource) != targetState) {
                return false;
            }
            if (syncSourceUvs && newUvs[0] != null) {
                return Arrays.equals(access.copyUvs(meshSource), newUvs[0]);
            }
            return true;
        }

        private boolean reverted(final Object meshSource) {
            final List<?> inputs = list(
                    access.callSites,
                    EditorTextureRegistrationBindingAccess.EXTENSION_INPUTS,
                    extension,
                    "texture input");
            if (inputs.size() != oldInputs.size()) {
                return false;
            }
            for (int i = 0; i < oldInputs.size(); i++) {
                if (inputs.get(i) != oldInputs.get(i)) {
                    return false;
                }
            }
            if (access.callSites.textureInputExtensionCurrentInput().invoke(extension) != oldCurrent
                    || access.callSites.artMeshSourceTexture().invoke(meshSource) != oldTexture
                    || access.callSites.artMeshSourceTextureState().invoke(meshSource) != oldState) {
                return false;
            }
            if (oldUvs != null) {
                return Arrays.equals(access.copyUvs(meshSource), oldUvs);
            }
            return true;
        }

        private boolean containsByIdentity(final List<?> list, final Object target) {
            for (final Object item : list) {
                if (item == target) {
                    return true;
                }
            }
            return false;
        }

        private HistoryEntryDetail detail(final String pluginId, final String operationId) {
            final String previousSummary = describeInputSummary(access.callSites, oldCurrent);
            return new HistoryEntryDetail(
                    "Rebind texture input on " + meshId + " to " + targetSummary,
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.turboism(pluginId, operationId),
                    List.of(new HistoryTarget("ART_MESH", Optional.of(meshId), Optional.empty())),
                    List.of(new HistoryChange(
                            HistoryChange.Operation.SET,
                            Optional.of(0),
                            Optional.of("textureInput"),
                            Optional.of(previousSummary),
                            Optional.of(targetSummary),
                            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                    Optional.empty(),
                    Optional.empty());
        }
    }

    static String describeInputSummary(final GeneratedEditorTextureCallSites callSites, final Object input) {
        if (input == null) {
            return HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_NONE");
        }
        if (callSites.textureInputModelImageClass().isInstance(input)) {
            final Object guid = callSites.textureInputModelImageModelImageGuid().invoke(input);
            return guid == null
                    ? HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_MODEL_IMAGE")
                    : HistoryVocabulary.encodeValueToken(
                            "TEXTURE_INPUT_MODEL_IMAGE_ID", guidValue(callSites, guid, "model image"));
        }
        if (callSites.textureInputTextureAtlasRegionClass().isInstance(input)) {
            final Object guid = callSites.textureAtlasGuid().invoke(input);
            return guid == null
                    ? HistoryVocabulary.encodeValueToken("UNKNOWN")
                    : HistoryVocabulary.encodeValueToken(
                            "TEXTURE_INPUT_ATLAS_ID", guidValue(callSites, guid, "texture atlas"));
        }
        return HistoryVocabulary.encodeValueToken("UNKNOWN");
    }
}
