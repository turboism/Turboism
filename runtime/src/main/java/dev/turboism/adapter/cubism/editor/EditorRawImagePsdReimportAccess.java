package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdReplaceSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdSelectorContract;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.id.RawImageId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Cross-package runtime boundary for grant-backed external PSD raw-image replacement
 * ({@link dev.turboism.sdk.cubism.command.EditorFileCommand#REIMPORT_PSD} in
 * {@code REPLACE_RAW_IMAGES} mode).
 *
 * <p>Resolves every requested {@link RawImageId} in the active model source, stages the granted
 * external PSD as a verified runtime-owned regular file, parses it via
 * {@link EditorRawImagePsdAccess}, and invokes {@link EditorRawImagePsdReplaceAccess#replacePsd}
 * under Cubism's native Undo boundary.</p>
 */
public final class EditorRawImagePsdReimportAccess {

    private static final String CURRENT_DOCUMENT_ALIAS = "cubism.editor-model.app-controller.current-document";

    private static final Set<String> REQUIRED_PARSE_AND_BIND_ALIASES = Set.of(
            EditorRawImagePsdSelectorContract.MODEL_SOURCE_TEXTURE_MANAGER_ALIAS,
            EditorRawImagePsdSelectorContract.TEXTURE_MANAGER_RAW_IMAGES_ALIAS,
            EditorRawImagePsdSelectorContract.LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS,
            EditorRawImagePsdSelectorContract.LAYERED_IMAGE_CLASS_ALIAS,
            EditorRawImagePsdSelectorContract.LAYERED_IMAGE_GUID_ALIAS,
            EditorRawImagePsdSelectorContract.LAYERED_IMAGE_NAME_ALIAS,
            EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS,
            EditorRawImagePsdSelectorContract.PSD_DOCUMENT_CLASS_ALIAS,
            EditorRawImagePsdSelectorContract.PSD_DOCUMENT_COMPANION_ALIAS,
            EditorRawImagePsdSelectorContract.PSD_DOCUMENT_PARSE_FILE_ALIAS,
            EditorRawImagePsdSelectorContract.LAYERED_IMAGE_FROM_PSD_ALIAS);

    private EditorRawImagePsdReimportAccess() {}

    /**
     * Replaces one or more existing raw images in the active model using an authorized external PSD.
     *
     * @param editorModelResolver verified editor-model resolver
     * @param appController active native CEAppCtrl instance
     * @param document active native CModelingDocument instance
     * @param modelSource active native CModelSource instance
     * @param targetRawImageIds non-empty, duplicate-free target raw image identifiers
     * @param grantedPsdFile verified readable `.psd` file path from a consumed READ grant
     * @param commandId command identifier for the returned {@link EditorCommandResult}
     * @return sanitized {@link EditorCommandResult}
     */
    public static EditorCommandResult replaceRawImages(
            final VerifiedMemberResolver editorModelResolver,
            final Object appController,
            final Object document,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final Path grantedPsdFile,
            final String commandId) {
        Objects.requireNonNull(editorModelResolver, "editorModelResolver");
        Objects.requireNonNull(appController, "appController");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(modelSource, "modelSource");
        Objects.requireNonNull(targetRawImageIds, "targetRawImageIds");
        Objects.requireNonNull(grantedPsdFile, "grantedPsdFile");
        Objects.requireNonNull(commandId, "commandId");

        if (targetRawImageIds.isEmpty() || new LinkedHashSet<>(targetRawImageIds).size() != targetRawImageIds.size()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
        }

        if (EditorRawImagePsdReplaceSelectorContract.SUPPORTED_CUBISM_VERSIONS.stream()
                .noneMatch(editorModelResolver::isExactCubismVersion)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, commandId);
        }
        if (!editorModelResolver.authorizesFeature(
                        EditorRawImagePsdReplaceSelectorContract.ADAPTER_SLICE_ID,
                        EditorRawImagePsdReplaceSelectorContract.CAPABILITY_ID,
                        EditorRawImagePsdReplaceSelectorContract.REQUIRED_ALIASES)
                || !editorModelResolver.authorizesFeature(
                        EditorRawImagePsdSelectorContract.ADAPTER_SLICE_ID,
                        EditorRawImagePsdSelectorContract.CAPABILITY_ID,
                        REQUIRED_PARSE_AND_BIND_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }

        return EditorHostThread.dispatch(
                "Cubism PSD re-import replace",
                () -> replaceOnHostThread(
                        editorModelResolver,
                        appController,
                        document,
                        modelSource,
                        targetRawImageIds,
                        grantedPsdFile,
                        commandId));
    }

    private static EditorCommandResult replaceOnHostThread(
            final VerifiedMemberResolver resolver,
            final Object appController,
            final Object document,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final Path grantedPsdFile,
            final String commandId) {
        // Reject before staging or native mutation when Cubism reports an edit in progress.
        final Object editMode;
        final Object editingValue;
        try {
            editMode = resolver.invoke(EditorRawImagePsdReplaceSelectorContract.CURRENT_EDIT_MODE_ALIAS, document);
            if (editMode == null) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
            }
            editingValue = resolver.invoke(EditorRawImagePsdReplaceSelectorContract.EDITING_STATE_ALIAS, editMode);
        } catch (RuntimeException failure) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        if (!(editingValue instanceof Boolean editing)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        if (editing) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }

        // Resolve every requested RawImageId in the active model before staging or parsing.
        final EditorRawImagePsdSourceBinding sourceBinding =
                new EditorRawImagePsdSourceBinding(resolver, new EditorRawImagePsdIntegrityAccess(resolver));
        final List<Object> targetLayeredImages = new ArrayList<>(targetRawImageIds.size());
        for (final RawImageId targetId : targetRawImageIds) {
            if (targetId == null) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            final EditorRawImagePsdSourceBinding.BindingResult binding =
                    sourceBinding.bindIdentityOnHostThread(modelSource, targetId);
            if (binding.status() == EditorRawImagePsdSourceBinding.BindingStatus.UNAVAILABLE) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
            }
            if (binding.status() != EditorRawImagePsdSourceBinding.BindingStatus.MATCHED) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            targetLayeredImages.add(binding.candidate().nativeSource());
        }

        // Verify the granted PSD file is a non-empty regular file and copy to a runtime-owned stage.
        final Path stagedFile;
        try {
            final BasicFileAttributes attrs =
                    Files.readAttributes(grantedPsdFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isSymbolicLink() || !attrs.isRegularFile() || attrs.size() == 0) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            stagedFile = Files.createTempFile("turboism-psd-reimport-", ".psd");
        } catch (IOException failure) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
        }

        try {
            Files.copy(grantedPsdFile, stagedFile, StandardCopyOption.REPLACE_EXISTING);
            final EditorObjectReadAccess.CurrentGuard currentGuard = (identity, model) -> {
                if (resolver.hasAlias(CURRENT_DOCUMENT_ALIAS)) {
                    final Object currentDoc = resolver.invoke(CURRENT_DOCUMENT_ALIAS, appController);
                    if (currentDoc != document) {
                        throw new IllegalStateException("active Cubism document changed during PSD re-import");
                    }
                }
            };
            final EditorRawImagePsdAccess psdAccess = new EditorRawImagePsdAccess(resolver, currentGuard);
            final Path fileNamePath = grantedPsdFile.getFileName();
            final String fileName = fileNamePath == null ? "reimport.psd" : fileNamePath.toString();
            final Object incomingLayeredImage;
            try {
                incomingLayeredImage = psdAccess.parseStageOnHostThread(stagedFile, fileName);
            } catch (IOException | RuntimeException parseFailure) {
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
            }

            final EditorRawImagePsdReplaceAccess replaceAccess =
                    new EditorRawImagePsdReplaceAccess(resolver, currentGuard);
            final EditorRawImagePsdReplaceAccess.ReplaceResult replaceResult = replaceAccess.replacePsd(
                    "reimport-psd:" + commandId,
                    modelSource,
                    appController,
                    document,
                    targetLayeredImages,
                    incomingLayeredImage,
                    stagedFile);

            return switch (replaceResult.status()) {
                case NATIVE_RETURNED_UNVERIFIED ->
                    new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
                case EDITING_REJECTED, STALE_BEFORE_NATIVE ->
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
                case INVALID_INPUT -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
                case UNAVAILABLE -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
                case PARTIAL_FAILURE -> new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
            };
        } catch (IOException ioFailure) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        } finally {
            try {
                Files.deleteIfExists(stagedFile);
            } catch (IOException ignored) {
                // Best-effort cleanup of temporary staged copy.
            }
        }
    }
}
