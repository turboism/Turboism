package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.CubismModelIdentity;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.core.io.TempFiles;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdReplaceSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdSelectorContract;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.id.RawImageId;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Cross-package runtime boundary for grant-backed external PSD raw-image replacement
 * ({@link dev.turboism.sdk.cubism.command.EditorFileCommand#REIMPORT_PSD} in
 * {@code REPLACE_RAW_IMAGES} mode).
 *
 * <p>Brackets heavy file staging, bounded copy (up to 512 MiB), native {@code CPsdDocument}
 * parsing, and temp-file cleanup on the calling worker thread between short synchronous
 * {@link EditorHostThread} pre-check and native-mutation windows.</p>
 */
public final class EditorRawImagePsdReimportAccess {

    /** Internal adapter constant for max stage bytes. */
    public static final long MAX_STAGE_BYTES = 512L * 1024 * 1024;

    private static final int COPY_BUFFER_BYTES = 64 * 1024;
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
        return replaceRawImages(
                editorModelResolver,
                appController,
                document,
                modelSource,
                targetRawImageIds,
                grantedPsdFile,
                commandId,
                MAX_STAGE_BYTES,
                null,
                null);
    }

    /**
     * Replaces one or more existing raw images in the active model using an authorized external PSD,
     * publishing {@link PsdTextureReplaceLifecycleEvent} phases through {@code lifecycleEvents}.
     *
     * @param editorModelResolver verified editor-model resolver
     * @param appController active native CEAppCtrl instance
     * @param document active native CModelingDocument instance
     * @param modelSource active native CModelSource instance
     * @param targetRawImageIds non-empty, duplicate-free target raw image identifiers
     * @param grantedPsdFile verified readable `.psd` file path from a consumed READ grant
     * @param commandId command identifier for the returned {@link EditorCommandResult}
     * @param lifecycleEvents optional session PSD texture replace lifecycle publisher
     * @return sanitized {@link EditorCommandResult}
     */
    public static EditorCommandResult replaceRawImages(
            final VerifiedMemberResolver editorModelResolver,
            final Object appController,
            final Object document,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final Path grantedPsdFile,
            final String commandId,
            final PsdTextureReplaceLifecycleEvents lifecycleEvents) {
        return replaceRawImages(
                editorModelResolver,
                appController,
                document,
                modelSource,
                targetRawImageIds,
                grantedPsdFile,
                commandId,
                null,
                lifecycleEvents);
    }

    /**
     * Replaces one or more existing raw images in the active model using an authorized external PSD,
     * publishing {@link PsdTextureReplaceLifecycleEvent} phases with the canonical
     * {@code EditorModelGeneration} identity through {@code lifecycleEvents}.
     *
     * @param editorModelResolver verified editor-model resolver
     * @param appController active native CEAppCtrl instance
     * @param document active native CModelingDocument instance
     * @param modelSource active native CModelSource instance
     * @param targetRawImageIds non-empty, duplicate-free target raw image identifiers
     * @param grantedPsdFile verified readable `.psd` file path from a consumed READ grant
     * @param commandId command identifier for the returned {@link EditorCommandResult}
     * @param modelIdentity canonical {@code EditorModelGeneration} identity, or {@code null} to derive
     * @param lifecycleEvents optional session PSD texture replace lifecycle publisher
     * @return sanitized {@link EditorCommandResult}
     */
    public static EditorCommandResult replaceRawImages(
            final VerifiedMemberResolver editorModelResolver,
            final Object appController,
            final Object document,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final Path grantedPsdFile,
            final String commandId,
            final String modelIdentity,
            final PsdTextureReplaceLifecycleEvents lifecycleEvents) {
        return replaceRawImages(
                editorModelResolver,
                appController,
                document,
                modelSource,
                targetRawImageIds,
                grantedPsdFile,
                commandId,
                MAX_STAGE_BYTES,
                modelIdentity,
                lifecycleEvents);
    }

    /**
     * Package-private overload with an explicit stage-size bound for deterministic tests.
     *
     * @param editorModelResolver editor model resolver
     * @param appController app controller
     * @param document document
     * @param modelSource model source
     * @param targetRawImageIds target raw image ids
     * @param grantedPsdFile granted psd file
     * @param commandId command id
     * @param maxStageBytes max stage bytes
     * @return replace raw images result
     */
    public static EditorCommandResult replaceRawImages(
            final VerifiedMemberResolver editorModelResolver,
            final Object appController,
            final Object document,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final Path grantedPsdFile,
            final String commandId,
            final long maxStageBytes) {
        return replaceRawImages(
                editorModelResolver,
                appController,
                document,
                modelSource,
                targetRawImageIds,
                grantedPsdFile,
                commandId,
                maxStageBytes,
                null,
                null);
    }

    /** Package-private overload with explicit stage-size bound and lifecycle publisher for tests. */
    static EditorCommandResult replaceRawImages(
            final VerifiedMemberResolver editorModelResolver,
            final Object appController,
            final Object document,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final Path grantedPsdFile,
            final String commandId,
            final long maxStageBytes,
            final String modelIdentity,
            final PsdTextureReplaceLifecycleEvents lifecycleEvents) {
        Objects.requireNonNull(editorModelResolver, "editorModelResolver");
        Objects.requireNonNull(appController, "appController");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(modelSource, "modelSource");
        Objects.requireNonNull(targetRawImageIds, "targetRawImageIds");
        Objects.requireNonNull(grantedPsdFile, "grantedPsdFile");
        Objects.requireNonNull(commandId, "commandId");
        if (maxStageBytes <= 0 || maxStageBytes > MAX_STAGE_BYTES) {
            throw new IllegalArgumentException("invalid maxStageBytes: " + maxStageBytes);
        }

        if (targetRawImageIds.isEmpty() || new LinkedHashSet<>(targetRawImageIds).size() != targetRawImageIds.size()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
        }
        for (final RawImageId targetId : targetRawImageIds) {
            if (targetId == null) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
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

        final Path fileNamePath = grantedPsdFile.getFileName();
        final String rawFileName = fileNamePath == null ? "reimport.psd" : fileNamePath.toString();
        final String fileName = rawFileName.isBlank() ? "reimport.psd" : rawFileName;

        if (lifecycleEvents == null || lifecycleEvents.isActiveOnCurrentThread()) {
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> executeReplaceRawImages(
                                    editorModelResolver,
                                    appController,
                                    document,
                                    modelSource,
                                    targetRawImageIds,
                                    grantedPsdFile,
                                    fileName,
                                    commandId,
                                    maxStageBytes)
                            .result(),
                    result -> result != null && result.executed());
        }

        final String resolvedModelIdentity =
                resolveModelIdentity(editorModelResolver, document, modelSource, modelIdentity);
        final PsdTextureReplaceLifecycleEvent.Operation operation =
                PsdTextureReplaceLifecycleEvent.Operation.REIMPORT_PSD_REPLACE_RAW_IMAGES;
        for (final RawImageId targetId : targetRawImageIds) {
            final Optional<String> vetoReason =
                    lifecycleEvents.veto(operation, resolvedModelIdentity, targetId, fileName);
            if (vetoReason.isPresent()) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
        }
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    for (final RawImageId targetId : targetRawImageIds) {
                        lifecycleEvents.before(operation, resolvedModelIdentity, targetId, fileName);
                    }
                    boolean succeeded = false;
                    String statusCode = EditorCommandResult.Status.FAILED.name();
                    try {
                        final ExecutionOutcome outcome =
                                lifecycleEvents.runWithinActiveScope(() -> executeReplaceRawImages(
                                        editorModelResolver,
                                        appController,
                                        document,
                                        modelSource,
                                        targetRawImageIds,
                                        grantedPsdFile,
                                        fileName,
                                        commandId,
                                        maxStageBytes));
                        final EditorCommandResult result = outcome.result();
                        statusCode = outcome.lifecycleStatusCode();
                        succeeded = result != null
                                && result.executed()
                                && outcome.observedRawImageId().isPresent();
                        if (succeeded) {
                            for (final RawImageId targetId : targetRawImageIds) {
                                lifecycleEvents.on(
                                        operation,
                                        resolvedModelIdentity,
                                        targetId,
                                        fileName,
                                        outcome.observedRawImageId());
                            }
                        }
                        return result;
                    } finally {
                        for (final RawImageId targetId : targetRawImageIds) {
                            lifecycleEvents.after(
                                    operation, resolvedModelIdentity, targetId, fileName, succeeded, statusCode);
                        }
                    }
                },
                result -> result != null && result.executed());
    }

    private static String resolveModelIdentity(
            final VerifiedMemberResolver resolver,
            final Object document,
            final Object modelSource,
            final String suppliedIdentity) {
        if (suppliedIdentity != null && !suppliedIdentity.isBlank()) {
            return suppliedIdentity;
        }
        if (resolver.hasAlias("cubism.editor-model.model-source.guid")
                && resolver.hasAlias(EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS)) {
            try {
                final Object value = EditorTextureCallSites.withHandles(resolver, handles -> {
                    final Object guid = handles.invoke("cubism.editor-model.model-source.guid", modelSource);
                    return guid == null
                            ? null
                            : handles.invoke(EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS, guid);
                });
                if (value instanceof String text && !text.isBlank()) {
                    return CubismModelIdentity.resolveForDocument(document, modelSource, text);
                }
            } catch (final RuntimeException ignored) {
                // Fall back to process-local identity when model-source GUID aliases are unavailable.
            }
        }
        return "editor-model:" + Integer.toHexString(System.identityHashCode(modelSource));
    }

    private static ExecutionOutcome executeReplaceRawImages(
            final VerifiedMemberResolver editorModelResolver,
            final Object appController,
            final Object document,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final Path grantedPsdFile,
            final String fileName,
            final String commandId,
            final long maxStageBytes) {
        try (EditorTextureCallSites handles = EditorTextureCallSites.open(editorModelResolver)) {
            final EditorCurrentGuard currentGuard = (identity, model) -> {
                if (editorModelResolver.hasAlias(CURRENT_DOCUMENT_ALIAS)) {
                    final Object currentDoc = handles.invoke(CURRENT_DOCUMENT_ALIAS, appController);
                    if (currentDoc != document) {
                        throw new IllegalStateException("active Cubism document changed during PSD re-import");
                    }
                }
            };
            final EditorRawImagePsdSourceBinding sourceBinding = new EditorRawImagePsdSourceBinding(
                    editorModelResolver, new EditorRawImagePsdIntegrityAccess(editorModelResolver, handles), handles);

            // Phase 1: short EDT pre-check for active document, editing state, and target RawImageIds.
            final PreCheck preCheck = EditorHostThread.dispatch(
                    "Cubism PSD re-import pre-check",
                    () -> preCheckOnHostThread(
                            editorModelResolver,
                            handles,
                            appController,
                            document,
                            modelSource,
                            targetRawImageIds,
                            sourceBinding,
                            commandId));
            if (preCheck.failure() != null) {
                return ExecutionOutcome.unobserved(preCheck.failure());
            }

            // Phase 2: off-EDT file verification, bounded staging (<= 512 MiB), and native PSD parse.
            final Path stagedFile;
            try {
                final BasicFileAttributes attrs =
                        Files.readAttributes(grantedPsdFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attrs.isSymbolicLink()
                        || !attrs.isRegularFile()
                        || attrs.size() == 0
                        || attrs.size() > maxStageBytes) {
                    return ExecutionOutcome.unobserved(
                            new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId));
                }
                stagedFile = TempFiles.createPath("turboism-psd-reimport-", ".psd");
            } catch (IOException failure) {
                return ExecutionOutcome.unobserved(
                        new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId));
            }

            try {
                try {
                    copyBounded(grantedPsdFile, stagedFile, maxStageBytes);
                } catch (StageRejectedException rejected) {
                    return ExecutionOutcome.unobserved(
                            new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId));
                } catch (IOException ioFailure) {
                    return ExecutionOutcome.unobserved(
                            new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
                }

                final EditorRawImagePsdAccess psdAccess =
                        new EditorRawImagePsdAccess(editorModelResolver, currentGuard, handles);
                final Object incomingLayeredImage;
                try {
                    incomingLayeredImage = psdAccess.parseStage(stagedFile, fileName);
                } catch (IOException | RuntimeException parseFailure) {
                    return ExecutionOutcome.unobserved(
                            new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
                }

                // Phase 3: short EDT guard re-verification, target re-binding, and native replacement.
                return EditorHostThread.dispatch(
                        "Cubism PSD re-import apply",
                        () -> applyOnHostThread(
                                editorModelResolver,
                                handles,
                                currentGuard,
                                sourceBinding,
                                appController,
                                document,
                                modelSource,
                                targetRawImageIds,
                                preCheck.targets(),
                                incomingLayeredImage,
                                stagedFile,
                                commandId));
            } finally {
                try {
                    Files.deleteIfExists(stagedFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temporary staged copy on the worker thread.
                }
            }
        }
    }

    private static PreCheck preCheckOnHostThread(
            final VerifiedMemberResolver resolver,
            final EditorTextureCallSites handles,
            final Object appController,
            final Object document,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final EditorRawImagePsdSourceBinding sourceBinding,
            final String commandId) {
        if (resolver.hasAlias(CURRENT_DOCUMENT_ALIAS)) {
            final Object currentDoc = handles.invoke(CURRENT_DOCUMENT_ALIAS, appController);
            if (currentDoc != document) {
                return new PreCheck(new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId), null);
            }
        }

        final EditorCommandResult editingCheck = checkNotEditing(handles, document, commandId);
        if (editingCheck != null) {
            return new PreCheck(editingCheck, null);
        }

        final List<Object> targetLayeredImages = new ArrayList<>(targetRawImageIds.size());
        for (final RawImageId targetId : targetRawImageIds) {
            final EditorRawImagePsdSourceBinding.BindingResult binding =
                    sourceBinding.bindIdentityOnHostThread(modelSource, targetId);
            if (binding.status() == EditorRawImagePsdSourceBinding.BindingStatus.UNAVAILABLE) {
                return new PreCheck(new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId), null);
            }
            if (binding.status() != EditorRawImagePsdSourceBinding.BindingStatus.MATCHED) {
                return new PreCheck(new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId), null);
            }
            targetLayeredImages.add(binding.candidate().nativeSource());
        }
        return new PreCheck(null, List.copyOf(targetLayeredImages));
    }

    private static ExecutionOutcome applyOnHostThread(
            final VerifiedMemberResolver resolver,
            final EditorTextureCallSites handles,
            final EditorCurrentGuard currentGuard,
            final EditorRawImagePsdSourceBinding sourceBinding,
            final Object appController,
            final Object document,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final List<Object> expectedTargets,
            final Object incomingLayeredImage,
            final Path stagedFile,
            final String commandId) {
        if (resolver.hasAlias(CURRENT_DOCUMENT_ALIAS)) {
            final Object currentDoc = handles.invoke(CURRENT_DOCUMENT_ALIAS, appController);
            if (currentDoc != document) {
                return ExecutionOutcome.unobserved(
                        new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
            }
        }

        final EditorCommandResult editingCheck = checkNotEditing(handles, document, commandId);
        if (editingCheck != null) {
            return ExecutionOutcome.unobserved(editingCheck);
        }

        // Re-verify target bindings after off-EDT staging and parsing.
        final List<Object> reboundTargets = new ArrayList<>(targetRawImageIds.size());
        for (int index = 0; index < targetRawImageIds.size(); index++) {
            final EditorRawImagePsdSourceBinding.BindingResult binding =
                    sourceBinding.bindIdentityOnHostThread(modelSource, targetRawImageIds.get(index));
            if (binding.status() == EditorRawImagePsdSourceBinding.BindingStatus.UNAVAILABLE) {
                return ExecutionOutcome.unobserved(
                        new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId));
            }
            if (binding.status() != EditorRawImagePsdSourceBinding.BindingStatus.MATCHED
                    || binding.candidate().nativeSource() != expectedTargets.get(index)) {
                return ExecutionOutcome.unobserved(
                        new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
            }
            reboundTargets.add(binding.candidate().nativeSource());
        }

        final RawImageId incomingRawId = readRawImageId(handles, incomingLayeredImage);
        final EditorRawImagePsdReplaceAccess replaceAccess =
                new EditorRawImagePsdReplaceAccess(resolver, currentGuard, handles);
        final EditorRawImagePsdReplaceAccess.ReplaceResult replaceResult = replaceAccess.replacePsd(
                "reimport-psd:" + commandId,
                modelSource,
                appController,
                document,
                reboundTargets,
                incomingLayeredImage,
                stagedFile);

        return switch (replaceResult.status()) {
            case NATIVE_RETURNED_UNVERIFIED -> {
                final Optional<RawImageId> observed =
                        observeReplacementOnHostThread(sourceBinding, modelSource, targetRawImageIds, incomingRawId);
                final String lifecycleStatus = observed.isPresent()
                        ? EditorCommandResult.Status.EXECUTED.name()
                        : EditorRawImagePsdReplaceAccess.ReplaceStatus.NATIVE_RETURNED_UNVERIFIED.name();
                yield new ExecutionOutcome(
                        new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId),
                        observed,
                        lifecycleStatus);
            }
            case EDITING_REJECTED, STALE_BEFORE_NATIVE ->
                ExecutionOutcome.unobserved(
                        new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
            case INVALID_INPUT ->
                ExecutionOutcome.unobserved(new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId));
            case UNAVAILABLE ->
                ExecutionOutcome.unobserved(new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId));
            case PARTIAL_FAILURE ->
                ExecutionOutcome.unobserved(new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
        };
    }

    private static RawImageId readRawImageId(final EditorTextureCallSites handles, final Object layeredImage) {
        try {
            final Object guid =
                    handles.invoke(EditorRawImagePsdSelectorContract.LAYERED_IMAGE_GUID_ALIAS, layeredImage);
            final Object value =
                    guid == null ? null : handles.invoke(EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS, guid);
            if (value instanceof String text && !text.isBlank()) {
                return new RawImageId(text);
            }
        } catch (final RuntimeException ignored) {
            return null;
        }
        return null;
    }

    private static Optional<RawImageId> observeReplacementOnHostThread(
            final EditorRawImagePsdSourceBinding sourceBinding,
            final Object modelSource,
            final List<RawImageId> targetRawImageIds,
            final RawImageId incomingRawId) {
        if (incomingRawId == null || targetRawImageIds.contains(incomingRawId)) {
            return Optional.empty();
        }
        final EditorRawImagePsdSourceBinding.BindingResult binding =
                sourceBinding.bindIdentityOnHostThread(modelSource, incomingRawId);
        return binding.status() == EditorRawImagePsdSourceBinding.BindingStatus.MATCHED
                ? Optional.of(incomingRawId)
                : Optional.empty();
    }

    private record ExecutionOutcome(
            EditorCommandResult result, Optional<RawImageId> observedRawImageId, String lifecycleStatusCode) {
        private static ExecutionOutcome unobserved(final EditorCommandResult result) {
            return new ExecutionOutcome(
                    result, Optional.empty(), result.status().name());
        }
    }

    private static EditorCommandResult checkNotEditing(
            final EditorTextureCallSites handles, final Object document, final String commandId) {
        final Object editMode;
        final Object editingValue;
        try {
            editMode = handles.invoke(EditorRawImagePsdReplaceSelectorContract.CURRENT_EDIT_MODE_ALIAS, document);
            if (editMode == null) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
            }
            editingValue = handles.invoke(EditorRawImagePsdReplaceSelectorContract.EDITING_STATE_ALIAS, editMode);
        } catch (RuntimeException failure) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        if (!(editingValue instanceof Boolean editing)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        if (editing) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        return null;
    }

    private static void copyBounded(final Path source, final Path target, final long maxBytes)
            throws IOException, StageRejectedException {
        final ByteBuffer buffer = ByteBuffer.allocate(COPY_BUFFER_BYTES);
        long total = 0;
        try (FileChannel input = FileChannel.open(source, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
                FileChannel output = FileChannel.open(
                        target,
                        StandardOpenOption.WRITE,
                        StandardOpenOption.TRUNCATE_EXISTING,
                        LinkOption.NOFOLLOW_LINKS)) {
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count == 0) {
                    continue;
                }
                total += count;
                if (total > maxBytes) {
                    throw new StageRejectedException("PSD exceeds maximum stage size");
                }
                buffer.flip();
                while (buffer.hasRemaining()) {
                    output.write(buffer);
                }
                buffer.clear();
            }
        }
        if (total == 0) {
            throw new StageRejectedException("PSD is empty");
        }
    }

    private record PreCheck(EditorCommandResult failure, List<Object> targets) {}

    private static final class StageRejectedException extends Exception {
        private StageRejectedException(final String message) {
            super(message);
        }
    }
}
