package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorCreateSceneFromSoundsRequest;
import dev.turboism.sdk.cubism.command.EditorDeformerValidationResult;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsResult;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorParameterMappingValidationResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.UserFileHandle;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Plugin-scoped permission and lifecycle boundary for semantic Editor commands. */
public final class RuntimeEditorCommandService implements EditorCommandService {
    /** Read permission. */
    public static final String READ_PERMISSION = CubismFacadeImpl.MODEL_READ_PERMISSION;
    /** Write permission. */
    public static final String WRITE_PERMISSION = CubismFacadeImpl.MODEL_WRITE_PERMISSION;

    private final EditorCommandAdapter adapter;
    private final CubismPermissionGate permissions;
    private final EditorFileCommandResolver fileResolver;
    private final BooleanSupplier active;
    private final SemanticOperationLifecycleCoordinator semanticLifecycle;
    private final ExportLifecycleCoordinator exportLifecycle;
    private final Supplier<ExportIdentity> activeIdentitySupplier;

    /**
     * Active document and model identifiers attached to programmatic export events when available.
     *
     * @param documentId optional active document identifier
     * @param modelId optional active model identifier
     */
    public record ExportIdentity(Optional<String> documentId, Optional<String> modelId) {
        /** Empty identity when no active document or model is available. */
        public static final ExportIdentity EMPTY = new ExportIdentity(Optional.empty(), Optional.empty());

        /**
         * Normalizes optional document and model identifiers.
         *
         * @param documentId optional active document identifier
         * @param modelId optional active model identifier
         */
        public ExportIdentity {
            documentId = ExportLifecycleCoordinator.normalizeOptionalText(documentId);
            modelId = ExportLifecycleCoordinator.normalizeOptionalText(modelId);
        }
    }

    /**
     * Creates a new {@code RuntimeEditorCommandService} instance.
     *
     * @param adapter the adapter
     * @param permissions the permissions
     */
    public RuntimeEditorCommandService(final EditorCommandAdapter adapter, final CubismPermissionGate permissions) {
        this(adapter, permissions, EditorFileCommandResolver.unavailable());
    }

    /**
     * Creates a new {@code RuntimeEditorCommandService} instance.
     *
     * @param adapter the adapter
     * @param permissions the permissions
     * @param fileResolver the file resolver
     */
    public RuntimeEditorCommandService(
            final EditorCommandAdapter adapter,
            final CubismPermissionGate permissions,
            final EditorFileCommandResolver fileResolver) {
        this(adapter, permissions, fileResolver, () -> true);
    }

    /**
     * Creates a new {@code RuntimeEditorCommandService} instance.
     *
     * @param adapter the adapter
     * @param permissions the permissions
     * @param fileResolver the file resolver
     * @param active the active
     */
    public RuntimeEditorCommandService(
            final EditorCommandAdapter adapter,
            final CubismPermissionGate permissions,
            final EditorFileCommandResolver fileResolver,
            final BooleanSupplier active) {
        this(adapter, permissions, fileResolver, active, null, null, () -> ExportIdentity.EMPTY, false);
    }

    /**
     * Creates a command service wired to a semantic lifecycle coordinator for command-backed
     * lifecycle publication.
     *
     * @param adapter host command adapter
     * @param permissions plugin permission gate
     * @param fileResolver resolver for file-command handles
     * @param active supplier indicating whether the plugin scope is active
     * @param semanticLifecycle coordinator publishing semantic operation lifecycle events
     */
    public RuntimeEditorCommandService(
            final EditorCommandAdapter adapter,
            final CubismPermissionGate permissions,
            final EditorFileCommandResolver fileResolver,
            final BooleanSupplier active,
            final SemanticOperationLifecycleCoordinator semanticLifecycle) {
        this(
                adapter,
                permissions,
                fileResolver,
                active,
                Objects.requireNonNull(semanticLifecycle, "semanticLifecycle"),
                null,
                () -> ExportIdentity.EMPTY,
                true);
    }

    /**
     * Creates a command service wired to both semantic operation and typed export lifecycle
     * coordinators.
     *
     * @param adapter host command adapter
     * @param permissions plugin permission gate
     * @param fileResolver resolver for file-command handles
     * @param active supplier indicating whether the plugin scope is active
     * @param semanticLifecycle coordinator publishing semantic operation lifecycle events
     * @param exportLifecycle coordinator publishing four-phase {@link ExportLifecycleEvent}
     */
    public RuntimeEditorCommandService(
            final EditorCommandAdapter adapter,
            final CubismPermissionGate permissions,
            final EditorFileCommandResolver fileResolver,
            final BooleanSupplier active,
            final SemanticOperationLifecycleCoordinator semanticLifecycle,
            final ExportLifecycleCoordinator exportLifecycle) {
        this(
                adapter,
                permissions,
                fileResolver,
                active,
                semanticLifecycle,
                Objects.requireNonNull(exportLifecycle, "exportLifecycle"),
                () -> ExportIdentity.EMPTY,
                true);
    }

    /**
     * Creates a command service wired to semantic operation lifecycle, typed export lifecycle, and
     * an active document/model identity supplier.
     *
     * @param adapter host command adapter
     * @param permissions plugin permission gate
     * @param fileResolver resolver for file-command handles
     * @param active supplier indicating whether the plugin scope is active
     * @param semanticLifecycle coordinator publishing semantic operation lifecycle events
     * @param exportLifecycle coordinator publishing four-phase {@link ExportLifecycleEvent}
     * @param activeIdentitySupplier supplier resolving the active document and model identifiers
     */
    public RuntimeEditorCommandService(
            final EditorCommandAdapter adapter,
            final CubismPermissionGate permissions,
            final EditorFileCommandResolver fileResolver,
            final BooleanSupplier active,
            final SemanticOperationLifecycleCoordinator semanticLifecycle,
            final ExportLifecycleCoordinator exportLifecycle,
            final Supplier<ExportIdentity> activeIdentitySupplier) {
        this(
                adapter,
                permissions,
                fileResolver,
                active,
                semanticLifecycle,
                Objects.requireNonNull(exportLifecycle, "exportLifecycle"),
                Objects.requireNonNull(activeIdentitySupplier, "activeIdentitySupplier"),
                true);
    }

    private RuntimeEditorCommandService(
            final EditorCommandAdapter adapter,
            final CubismPermissionGate permissions,
            final EditorFileCommandResolver fileResolver,
            final BooleanSupplier active,
            final SemanticOperationLifecycleCoordinator semanticLifecycle,
            final ExportLifecycleCoordinator exportLifecycle,
            final Supplier<ExportIdentity> activeIdentitySupplier,
            final boolean ignored) {
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.fileResolver = Objects.requireNonNull(fileResolver, "fileResolver");
        this.active = Objects.requireNonNull(active, "active");
        this.semanticLifecycle = semanticLifecycle;
        this.exportLifecycle = exportLifecycle;
        this.activeIdentitySupplier = Objects.requireNonNull(activeIdentitySupplier, "activeIdentitySupplier");
    }

    @Override
    public Set<EditorCommand> available() {
        if (!active.getAsBoolean()) return Set.of();
        final EnumSet<EditorCommand> admitted = EnumSet.noneOf(EditorCommand.class);
        try {
            for (EditorCommand command : adapter.available()) {
                if (hasPermissions(command)) admitted.add(command);
            }
        } catch (RuntimeException exception) {
            return Set.of();
        }
        return Set.copyOf(admitted);
    }

    @Override
    public EditorCommandResult execute(final EditorCommand command) {
        Objects.requireNonNull(command, "command");
        if (!active.getAsBoolean()) return result(command, EditorCommandResult.Status.UNAVAILABLE);
        try {
            requirePermissions(command);
        } catch (CubismPermissionException exception) {
            return result(command, EditorCommandResult.Status.PERMISSION_DENIED);
        }
        final CubismOperation semanticOperation = semanticOperationOf(command);
        if (semanticOperation == null || semanticLifecycle == null) {
            return executeCommand(command);
        }
        if (isVetoGuardedCommand(command) && DeferredSemanticLifecycleScope.isVetoGuarded(adapter)) {
            return runDeferredSemantic(semanticOperation, command.id(), () -> executeCommand(command));
        }
        return semanticLifecycle.runWithOutcome(
                semanticOperation,
                CubismOperationOrigin.TURBOISM_API,
                Optional.of(command.id()),
                () -> executeCommand(command),
                EditorCommandResult::executed);
    }

    @Override
    public EditorCommandResult execute(final EditorFileCommandRequest request) {
        Objects.requireNonNull(request, "request");
        if (!active.getAsBoolean()) return result(request.commandId(), EditorCommandResult.Status.UNAVAILABLE);
        try {
            for (String permission : filePermissions(request.command())) {
                permissions.require(permission, "cubism.editor-command." + request.commandId());
            }
        } catch (CubismPermissionException exception) {
            return result(request.commandId(), EditorCommandResult.Status.PERMISSION_DENIED);
        }
        final ResolvedEditorFileCommand resolved;
        try {
            resolved = fileResolver.resolve(request);
        } catch (RuntimeException exception) {
            return publishRejectedIfMapped(request, null);
        }
        if (resolved == null) {
            return publishRejectedIfMapped(request, null);
        }
        final CubismOperation semanticOperation = semanticOperationOf(request, resolved);
        final ExportLifecycleEvent.Kind exportKind = exportKindOf(request.command());
        final boolean vetoGuarded =
                isVetoGuardedFileCommand(request.command()) && DeferredSemanticLifecycleScope.isVetoGuarded(adapter);
        if (exportKind == ExportLifecycleEvent.Kind.EMBEDDED_MODEL
                && vetoGuarded
                && exportLifecycle != null
                && !exportLifecycle.isActiveOnCurrentThread()) {
            final Optional<String> targetName = ExportLifecycleCoordinator.sanitizeTargetName(resolved.file())
                    .or(() -> ExportLifecycleCoordinator.sanitizeTargetName(
                            request.file().displayName()));
            return runWithDeferredExportLifecycle(
                    exportKind,
                    ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    targetName,
                    request.commandId(),
                    semanticOperation,
                    () -> executeResolvedFileCommand(request, resolved));
        }
        final Supplier<EditorCommandResult> invocation = () -> {
            if (semanticOperation == null || semanticLifecycle == null) {
                return executeResolvedFileCommand(request, resolved);
            }
            if (vetoGuarded) {
                return runDeferredSemantic(
                        semanticOperation, request.commandId(), () -> executeResolvedFileCommand(request, resolved));
            }
            return semanticLifecycle.runWithOutcome(
                    semanticOperation,
                    CubismOperationOrigin.TURBOISM_API,
                    Optional.of(request.commandId()),
                    () -> executeResolvedFileCommand(request, resolved),
                    EditorCommandResult::executed);
        };
        if (exportKind == null || exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return invocation.get();
        }
        final Optional<String> targetName = ExportLifecycleCoordinator.sanitizeTargetName(resolved.file())
                .or(() -> ExportLifecycleCoordinator.sanitizeTargetName(
                        request.file().displayName()));
        return runWithExportLifecycle(
                exportKind, ExportLifecycleEvent.Origin.SDK_FILE_COMMAND, targetName, request.commandId(), invocation);
    }

    private EditorCommandResult executeCommand(final EditorCommand command) {
        try {
            return adapter.execute(command);
        } catch (RuntimeException exception) {
            return result(command, EditorCommandResult.Status.FAILED);
        }
    }

    private EditorCommandResult executeResolvedFileCommand(
            final EditorFileCommandRequest request, final ResolvedEditorFileCommand resolved) {
        try {
            return adapter.execute(resolved);
        } catch (RuntimeException exception) {
            return result(request.commandId(), EditorCommandResult.Status.FAILED);
        }
    }

    private EditorCommandResult publishRejectedIfMapped(
            final EditorFileCommandRequest request, final ResolvedEditorFileCommand resolved) {
        final EditorCommandResult rejected = result(request.commandId(), EditorCommandResult.Status.REJECTED);
        final CubismOperation semanticOperation = semanticOperationOf(request, resolved);
        if (semanticOperation == null || semanticLifecycle == null) {
            return rejected;
        }
        return semanticLifecycle.runWithOutcome(
                semanticOperation,
                CubismOperationOrigin.TURBOISM_API,
                Optional.of(request.commandId()),
                () -> rejected,
                EditorCommandResult::executed);
    }

    private static CubismOperation semanticOperationOf(final EditorCommand command) {
        return switch (command) {
            case RELOAD_MODEL -> CubismOperation.RELOAD_DOCUMENT;
            case SAVE -> CubismOperation.SAVE_DOCUMENT;
            case NEW_MODEL -> CubismOperation.OPEN_DOCUMENT;
            case UNDO -> CubismOperation.UNDO;
            case REDO -> CubismOperation.REDO;
            default -> CubismOperation.EXECUTE_EDITOR_COMMAND;
        };
    }

    private static CubismOperation semanticOperationOf(
            final EditorFileCommandRequest request, final ResolvedEditorFileCommand resolved) {
        return switch (request.command()) {
            case SAVE_AS -> CubismOperation.SAVE_DOCUMENT_AS;
            case OPEN -> isPsdTarget(request, resolved) ? CubismOperation.IMPORT_PROJECT : null;
            case IMPORT_SCENE_FROM_ANIMATION,
                    IMPORT_MOTION,
                    MODELING_TEMPLATE,
                    REIMPORT_PSD,
                    IMPORT_MODEL_PART_PACKAGE -> CubismOperation.IMPORT_PROJECT;
            case EXPORT_EMBEDDED_MODEL,
                    EXPORT_AS_TEMPLATE,
                    EXPORT_MOTION,
                    EXPORT_PHYSICS_SETTINGS,
                    EXPORT_VIDEO,
                    EXPORT_ANIMATED_GIF,
                    EXPORT_PNG_SEQUENCE,
                    EXPORT_COLLECTED_ANIMATION,
                    EXPORT_MODEL_PART_PACKAGE,
                    CSV_EXPORT_MODEL_IDS -> CubismOperation.EXPORT_PROJECT;
            case CSV_IMPORT_MODEL_IDS -> CubismOperation.IMPORT_MODEL_IDS;
            case CSV_IMPORT_MODEL_IDS_PARAMETER -> CubismOperation.IMPORT_PARAMETER_VALUES;
            case CSV_EXPORT_MODEL_IDS_PARAMETER -> CubismOperation.EXPORT_PARAMETER_VALUES;
            case REPLACE_MODEL, REPLACE_MODEL_RESOURCE -> CubismOperation.MANAGE_ANIMATION_RESOURCES;
        };
    }

    private static boolean isPsdTarget(
            final EditorFileCommandRequest request, final ResolvedEditorFileCommand resolved) {
        if (resolved != null && resolved.file().getFileName() != null) {
            return resolved.file()
                    .getFileName()
                    .toString()
                    .toLowerCase(Locale.ROOT)
                    .endsWith(".psd");
        }
        final String displayName = request.file().displayName();
        return displayName != null && displayName.toLowerCase(Locale.ROOT).endsWith(".psd");
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request) {
        Objects.requireNonNull(request, "request");
        if (!active.getAsBoolean()) return result(request.commandId(), EditorCommandResult.Status.UNAVAILABLE);
        try {
            for (String permission : parameterizedPermissions(request.command())) {
                permissions.require(permission, "cubism.editor-command." + request.commandId());
            }
            if (request.command() == EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS) {
                permissions.require(PermissionIds.TURBOISM_FILE_READ, "cubism.editor-command." + request.commandId());
            }
        } catch (CubismPermissionException exception) {
            return result(request.commandId(), EditorCommandResult.Status.PERMISSION_DENIED);
        }
        if (request instanceof EditorCreateSceneFromSoundsRequest soundsRequest) {
            final List<File> resolvedFiles =
                    new ArrayList<>(soundsRequest.soundFiles().size());
            for (UserFileHandle handle : soundsRequest.soundFiles()) {
                final Path path;
                try {
                    path = fileResolver.resolveReadFile(handle);
                } catch (RuntimeException exception) {
                    return result(request.commandId(), EditorCommandResult.Status.REJECTED);
                }
                if (path == null) {
                    return result(request.commandId(), EditorCommandResult.Status.REJECTED);
                }
                resolvedFiles.add(path.toFile());
            }
            return runParameterizedWithLifecycle(request, () -> {
                try {
                    return adapter.executeCreateSceneFromSounds(
                            List.copyOf(resolvedFiles), soundsRequest.targetModelName());
                } catch (RuntimeException exception) {
                    return result(request.commandId(), EditorCommandResult.Status.FAILED);
                }
            });
        }
        final Path resolvedFile;
        if (request instanceof EditorExportModelAsPngRequest png) {
            resolvedFile = resolveWriteTarget(png.file(), png.overwritePolicy());
            if (resolvedFile == null) {
                return result(request.commandId(), EditorCommandResult.Status.REJECTED);
            }
        } else if (request instanceof EditorExportModelAsPsdRequest psd) {
            resolvedFile = resolveWriteTarget(psd.file(), psd.overwritePolicy());
            if (resolvedFile == null) {
                return result(request.commandId(), EditorCommandResult.Status.REJECTED);
            }
        } else {
            resolvedFile = null;
        }
        final ExportLifecycleEvent.Kind exportKind = exportKindOf(request.command());
        final Supplier<EditorCommandResult> invocation = () -> runParameterizedWithLifecycle(request, () -> {
            try {
                return resolvedFile == null ? adapter.execute(request) : adapter.execute(request, resolvedFile);
            } catch (RuntimeException exception) {
                return result(request.commandId(), EditorCommandResult.Status.FAILED);
            }
        });
        if (exportKind == null || exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return invocation.get();
        }
        return runWithExportLifecycle(
                exportKind,
                ExportLifecycleEvent.Origin.SDK_PARAMETERIZED_COMMAND,
                ExportLifecycleCoordinator.sanitizeTargetName(resolvedFile),
                request.commandId(),
                invocation);
    }

    private EditorCommandResult runWithExportLifecycle(
            final ExportLifecycleEvent.Kind kind,
            final ExportLifecycleEvent.Origin origin,
            final Optional<String> targetName,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        final ExportIdentity identity = resolveActiveIdentity();
        final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                kind, origin, identity.documentId(), identity.modelId(), targetName, Optional.of(commandId));
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            return result(commandId, EditorCommandResult.Status.REJECTED);
        }
        final EditorCommandResult outcome;
        try {
            outcome = exportLifecycle.runWithinActiveScope(action);
        } catch (RuntimeException exception) {
            exportLifecycle.complete(invocation, false, Optional.of(EditorCommandResult.Status.FAILED.name()));
            throw exception;
        }
        final boolean succeeded = outcome != null && outcome.executed();
        final Optional<String> failureSummary = succeeded
                ? Optional.empty()
                : Optional.of(
                        outcome == null
                                ? EditorCommandResult.Status.FAILED.name()
                                : outcome.status().name());
        exportLifecycle.complete(invocation, succeeded, failureSummary);
        return outcome;
    }

    private EditorCommandResult runWithDeferredExportLifecycle(
            final ExportLifecycleEvent.Kind kind,
            final ExportLifecycleEvent.Origin origin,
            final Optional<String> targetName,
            final String commandId,
            final CubismOperation semanticOperation,
            final Supplier<EditorCommandResult> action) {
        final ExportIdentity identity = resolveActiveIdentity();
        final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                kind, origin, identity.documentId(), identity.modelId(), targetName, Optional.of(commandId));
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.beginDeferred(descriptor);
        if (invocation.isCancelled()) {
            return result(commandId, EditorCommandResult.Status.REJECTED);
        }
        final AtomicBoolean claimed = new AtomicBoolean(false);
        final DeferredSemanticLifecycleScope.ConfirmedRunner runner = admittedOutcome -> {
            claimed.set(true);
            exportLifecycle.activateBefore(invocation);
            if (semanticOperation == null || semanticLifecycle == null) {
                final boolean admitted = admittedOutcome.getAsBoolean();
                if (!admitted) {
                    return;
                }
                return;
            }
            semanticLifecycle.runWithOutcome(
                    semanticOperation,
                    CubismOperationOrigin.TURBOISM_API,
                    Optional.of(commandId),
                    admittedOutcome::getAsBoolean,
                    Boolean::booleanValue);
        };
        final EditorCommandResult outcome;
        try {
            outcome = exportLifecycle.runWithinActiveScope(
                    () -> DeferredSemanticLifecycleScope.withDeferredSemantic(runner, action));
        } catch (RuntimeException exception) {
            exportLifecycle.complete(invocation, false, Optional.of(EditorCommandResult.Status.FAILED.name()));
            throw exception;
        }
        final boolean succeeded = outcome != null && outcome.executed();
        if (succeeded && !claimed.get()) {
            exportLifecycle.activateBefore(invocation);
            if (semanticOperation != null && semanticLifecycle != null) {
                semanticLifecycle.runWithOutcome(
                        semanticOperation,
                        CubismOperationOrigin.TURBOISM_API,
                        Optional.of(commandId),
                        () -> outcome,
                        EditorCommandResult::executed);
            }
        }
        final Optional<String> failureSummary = succeeded
                ? Optional.empty()
                : Optional.of(
                        outcome == null
                                ? EditorCommandResult.Status.FAILED.name()
                                : outcome.status().name());
        exportLifecycle.complete(invocation, succeeded, failureSummary);
        return outcome;
    }

    private EditorCommandResult runDeferredSemantic(
            final CubismOperation semanticOperation,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        final AtomicBoolean claimedSync = new AtomicBoolean(false);
        final SemanticOperationLifecycleCoordinator.DeferredInvocation deferred = semanticLifecycle.beginDeferred(
                semanticOperation, CubismOperationOrigin.TURBOISM_API, Optional.of(commandId));
        final EditorCommandResult outcome;
        try {
            outcome = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admittedOutcome -> {
                        claimedSync.set(true);
                        semanticLifecycle.runWithOutcome(
                                semanticOperation,
                                CubismOperationOrigin.TURBOISM_API,
                                Optional.of(commandId),
                                admittedOutcome::getAsBoolean,
                                Boolean::booleanValue);
                    },
                    () -> semanticLifecycle.activateBefore(deferred),
                    semanticOperation,
                    action);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            semanticLifecycle.complete(deferred, false);
            throw failure;
        }
        final boolean executed = outcome != null && outcome.executed();
        if (deferred.isBeforePublished()) {
            semanticLifecycle.complete(deferred, executed);
            return outcome;
        }
        if (executed && !claimedSync.get()) {
            semanticLifecycle.runWithOutcome(
                    semanticOperation,
                    CubismOperationOrigin.TURBOISM_API,
                    Optional.of(commandId),
                    () -> outcome,
                    EditorCommandResult::executed);
        }
        return outcome;
    }

    private static boolean isVetoGuardedCommand(final EditorCommand command) {
        return switch (command) {
            case COPY, CUT, PASTE, UNDO, REDO, SAVE, NEW_MODEL -> true;
            default -> false;
        };
    }

    private static boolean isVetoGuardedFileCommand(final EditorFileCommand command) {
        return switch (command) {
            case SAVE_AS,
                    REIMPORT_PSD,
                    REPLACE_MODEL,
                    REPLACE_MODEL_RESOURCE,
                    MODELING_TEMPLATE,
                    EXPORT_EMBEDDED_MODEL -> true;
            default -> false;
        };
    }

    private static boolean isVetoGuardedParameterizedCommand(final EditorParameterizedCommand command) {
        return switch (command) {
            case EXTERNAL_APP_SETTING,
                    OPEN_PARAMETER_GROUP_SETTING,
                    RESIZE_ARTMESH_WITH_SCALE,
                    GENERATE_MESH_IN_MODELING_MODE,
                    GENERATE_MESH_IN_MESH_EDITOR_MODE,
                    AUTO_CREATE_DEFORMERS,
                    TEXTURE_ATLAS,
                    CREATE_SCENE_FROM_SOUNDS -> true;
            default -> false;
        };
    }

    private ExportIdentity resolveActiveIdentity() {
        try {
            final ExportIdentity resolved = activeIdentitySupplier.get();
            return resolved == null ? ExportIdentity.EMPTY : resolved;
        } catch (RuntimeException ignored) {
            return ExportIdentity.EMPTY;
        }
    }

    static ExportLifecycleEvent.Kind exportKindOf(final EditorFileCommand command) {
        return switch (command) {
            case EXPORT_EMBEDDED_MODEL -> ExportLifecycleEvent.Kind.EMBEDDED_MODEL;
            case EXPORT_AS_TEMPLATE -> ExportLifecycleEvent.Kind.TEMPLATE;
            case EXPORT_MOTION -> ExportLifecycleEvent.Kind.MOTION;
            case EXPORT_PHYSICS_SETTINGS -> ExportLifecycleEvent.Kind.PHYSICS_SETTINGS;
            case EXPORT_VIDEO -> ExportLifecycleEvent.Kind.VIDEO;
            case EXPORT_ANIMATED_GIF -> ExportLifecycleEvent.Kind.ANIMATED_GIF;
            case EXPORT_PNG_SEQUENCE -> ExportLifecycleEvent.Kind.PNG_SEQUENCE;
            case EXPORT_COLLECTED_ANIMATION -> ExportLifecycleEvent.Kind.COLLECTED_ANIMATION;
            case CSV_EXPORT_MODEL_IDS -> ExportLifecycleEvent.Kind.CSV_MODEL_IDS;
            case CSV_EXPORT_MODEL_IDS_PARAMETER -> ExportLifecycleEvent.Kind.CSV_PARAMETER_VALUES;
            case EXPORT_MODEL_PART_PACKAGE -> ExportLifecycleEvent.Kind.MODEL_PART_PACKAGE;
            default -> null;
        };
    }

    static ExportLifecycleEvent.Kind exportKindOf(final EditorParameterizedCommand command) {
        return switch (command) {
            case EXPORT_MODEL_AS_PNG -> ExportLifecycleEvent.Kind.MODEL_PNG;
            case EXPORT_MODEL_AS_PSD -> ExportLifecycleEvent.Kind.MODEL_PSD;
            case EXPORT_SCENE_AS_PNG -> ExportLifecycleEvent.Kind.SCENE_PNG;
            case EXPORT_SCENE_AS_ANIMATED_GIF -> ExportLifecycleEvent.Kind.ANIMATED_GIF;
            case EXPORT_SCENE_AS_VIDEO -> ExportLifecycleEvent.Kind.VIDEO;
            default -> null;
        };
    }

    @Override
    public EditorModelingStatisticsResult executeModelingStatistics(final EditorModelingStatisticsRequest request) {
        Objects.requireNonNull(request, "request");
        if (!active.getAsBoolean()) {
            return new EditorModelingStatisticsResult(
                    result(request.commandId(), EditorCommandResult.Status.UNAVAILABLE), Optional.empty());
        }
        try {
            requireParameterizedPermissions(request);
        } catch (CubismPermissionException exception) {
            return new EditorModelingStatisticsResult(
                    result(request.commandId(), EditorCommandResult.Status.PERMISSION_DENIED), Optional.empty());
        }
        return runStructuredWithLifecycle(
                request,
                () -> {
                    try {
                        return adapter.executeModelingStatistics(request);
                    } catch (RuntimeException exception) {
                        return new EditorModelingStatisticsResult(
                                result(request.commandId(), EditorCommandResult.Status.FAILED), Optional.empty());
                    }
                },
                EditorModelingStatisticsResult::executed);
    }

    @Override
    public EditorDeformerValidationResult executeDeformerValidation(final EditorValidateDeformerDialogRequest request) {
        Objects.requireNonNull(request, "request");
        if (!active.getAsBoolean()) {
            return new EditorDeformerValidationResult(
                    result(request.commandId(), EditorCommandResult.Status.UNAVAILABLE), Optional.empty());
        }
        try {
            requireParameterizedPermissions(request);
        } catch (CubismPermissionException exception) {
            return new EditorDeformerValidationResult(
                    result(request.commandId(), EditorCommandResult.Status.PERMISSION_DENIED), Optional.empty());
        }
        return runStructuredWithLifecycle(
                request,
                () -> {
                    try {
                        return adapter.executeDeformerValidation(request);
                    } catch (RuntimeException exception) {
                        return new EditorDeformerValidationResult(
                                result(request.commandId(), EditorCommandResult.Status.FAILED), Optional.empty());
                    }
                },
                EditorDeformerValidationResult::executed);
    }

    @Override
    public EditorParameterMappingValidationResult executeParameterMappingValidation(
            final EditorValidateParameterMappingDialogRequest request) {
        Objects.requireNonNull(request, "request");
        if (!active.getAsBoolean()) {
            return new EditorParameterMappingValidationResult(
                    result(request.commandId(), EditorCommandResult.Status.UNAVAILABLE), Optional.empty());
        }
        try {
            requireParameterizedPermissions(request);
        } catch (CubismPermissionException exception) {
            return new EditorParameterMappingValidationResult(
                    result(request.commandId(), EditorCommandResult.Status.PERMISSION_DENIED), Optional.empty());
        }
        return runStructuredWithLifecycle(
                request,
                () -> {
                    try {
                        return adapter.executeParameterMappingValidation(request);
                    } catch (RuntimeException exception) {
                        return new EditorParameterMappingValidationResult(
                                result(request.commandId(), EditorCommandResult.Status.FAILED), Optional.empty());
                    }
                },
                EditorParameterMappingValidationResult::executed);
    }

    private void requireParameterizedPermissions(final EditorParameterizedRequest request) {
        for (String permission : parameterizedPermissions(request.command())) {
            permissions.require(permission, "cubism.editor-command." + request.commandId());
        }
    }

    private <R> R runStructuredWithLifecycle(
            final EditorParameterizedRequest request,
            final java.util.function.Supplier<R> action,
            final java.util.function.Predicate<R> succeeded) {
        final CubismOperation semanticOperation = semanticOperationOf(request.command());
        if (semanticOperation == null || semanticLifecycle == null) {
            return action.get();
        }
        return semanticLifecycle.runWithOutcome(
                semanticOperation,
                CubismOperationOrigin.TURBOISM_API,
                Optional.of(request.commandId()),
                action,
                succeeded);
    }

    private EditorCommandResult runParameterizedWithLifecycle(
            final EditorParameterizedRequest request, final java.util.function.Supplier<EditorCommandResult> action) {
        final CubismOperation semanticOperation = semanticOperationOf(request.command());
        if (semanticOperation == null || semanticLifecycle == null) {
            return action.get();
        }
        if (isVetoGuardedParameterizedCommand(request.command())
                && DeferredSemanticLifecycleScope.isVetoGuarded(adapter)) {
            return runDeferredSemantic(semanticOperation, request.commandId(), action);
        }
        return semanticLifecycle.runWithOutcome(
                semanticOperation,
                CubismOperationOrigin.TURBOISM_API,
                Optional.of(request.commandId()),
                action,
                EditorCommandResult::executed);
    }

    private static CubismOperation semanticOperationOf(final EditorParameterizedCommand command) {
        return switch (command) {
            case EXPORT_MODEL_AS_PNG,
                    EXPORT_MODEL_AS_PSD,
                    EXPORT_SCENE_AS_PNG,
                    EXPORT_SCENE_AS_ANIMATED_GIF,
                    EXPORT_SCENE_AS_VIDEO -> CubismOperation.EXPORT_PROJECT;
            case CREATE_YURE -> CubismOperation.UPDATE_AUTO_YURE_BINDING;
            case BLEND_SHAPE -> CubismOperation.UPDATE_BLEND_SHAPE_BINDING;
            case TEXTURE_ATLAS -> CubismOperation.UPDATE_MODEL_TEXTURES;
            case OPEN_PARAMETER_SETTING -> CubismOperation.UPDATE_PARAMETER_DEFINITION;
            case OPEN_PARAMETER_GROUP_SETTING -> CubismOperation.MANAGE_PARAMETER_GROUPS;
            case GENERATE_MESH_IN_MODELING_MODE, GENERATE_MESH_IN_MESH_EDITOR_MODE ->
                CubismOperation.AUTO_GENERATE_DRAWABLE_MESH;
            case MODEL_SETTING -> CubismOperation.UPDATE_MODEL_SETTINGS;
            default -> CubismOperation.EXECUTE_EDITOR_COMMAND;
        };
    }

    private Path resolveWriteTarget(final UserFileHandle file, final EditorOverwritePolicy overwritePolicy) {
        try {
            return fileResolver.resolveWriteTarget(file, overwritePolicy);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    static Set<String> filePermissions(final EditorFileCommand command) {
        return switch (command) {
            case OPEN,
                    CSV_IMPORT_MODEL_IDS,
                    CSV_IMPORT_MODEL_IDS_PARAMETER,
                    IMPORT_SCENE_FROM_ANIMATION,
                    MODELING_TEMPLATE,
                    REPLACE_MODEL,
                    REPLACE_MODEL_RESOURCE,
                    REIMPORT_PSD,
                    IMPORT_MOTION,
                    IMPORT_MODEL_PART_PACKAGE ->
                Set.of(WRITE_PERMISSION, READ_PERMISSION, PermissionIds.TURBOISM_FILE_READ);
            case EXPORT_VIDEO ->
                Set.of(PermissionIds.TURBOISM_PROCESS, WRITE_PERMISSION, PermissionIds.TURBOISM_FILE_WRITE);
            case SAVE_AS,
                    CSV_EXPORT_MODEL_IDS,
                    CSV_EXPORT_MODEL_IDS_PARAMETER,
                    EXPORT_AS_TEMPLATE,
                    EXPORT_EMBEDDED_MODEL,
                    EXPORT_MOTION,
                    EXPORT_PHYSICS_SETTINGS,
                    EXPORT_ANIMATED_GIF,
                    EXPORT_PNG_SEQUENCE,
                    EXPORT_COLLECTED_ANIMATION,
                    EXPORT_MODEL_PART_PACKAGE -> Set.of(WRITE_PERMISSION, PermissionIds.TURBOISM_FILE_WRITE);
        };
    }

    static Set<String> parameterizedPermissions(final EditorParameterizedCommand command) {
        return switch (command) {
            case EXTERNAL_APP_SETTING -> Set.of(PermissionIds.TURBOISM_NETWORK, PermissionIds.TURBOISM_PROCESS);
            case GRID_SETTING,
                    MODELING_STATISTICS,
                    PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG,
                    VALIDATE_DEFORMER_DIALOG,
                    VALIDATE_PARAMETER_MAPPING_DIALOG -> Set.of(READ_PERMISSION);
            case EXPORT_MODEL_AS_PNG,
                    EXPORT_MODEL_AS_PSD,
                    EXPORT_SCENE_AS_PNG,
                    EXPORT_SCENE_AS_ANIMATED_GIF,
                    EXPORT_SCENE_AS_VIDEO -> Set.of(READ_PERMISSION, PermissionIds.TURBOISM_FILE_WRITE);
            case CREATE_SCENE_FROM_SOUNDS -> Set.of(WRITE_PERMISSION, PermissionIds.TURBOISM_FILE_READ);
            default -> Set.of(WRITE_PERMISSION);
        };
    }

    private boolean hasPermissions(final EditorCommand command) {
        for (String permission : permissions(command)) {
            if (!permissions.hasPermission(permission)) return false;
        }
        return true;
    }

    private void requirePermissions(final EditorCommand command) {
        for (String permission : permissions(command)) {
            permissions.require(permission, "cubism.editor-command." + command.id());
        }
    }

    private static Set<String> permissions(final EditorCommand command) {
        return switch (command) {
            case SAVE -> Set.of(WRITE_PERMISSION, PermissionIds.TURBOISM_FILE_WRITE);
            case OPEN_COMMUNITY_PAGE,
                    OPEN_DOWNLOAD_PAGE,
                    OPEN_FAQ_PAGE,
                    OPEN_HOME_PAGE,
                    OPEN_LIVE2D_HELP_PAGE,
                    OPEN_MANUAL_PAGE,
                    OPEN_PRODUCT_PAGE,
                    OPEN_SAMPLE_MODEL_PAGE,
                    OPEN_STORE_PAGE,
                    SHOW_TUTORIAL_VIDEO -> Set.of(READ_PERMISSION, PermissionIds.TURBOISM_NETWORK);
            case OPEN_BACKUP_DIR, OPEN_LOG_FILE -> Set.of(READ_PERMISSION, PermissionIds.TURBOISM_PROCESS);
            case FOCUS_ON_SELECTED_OBJECTS,
                    MOVE_START,
                    MOVE_START_WORKSPACE,
                    MOVE_TAB_NEXT,
                    MOVE_TAB_PREV,
                    NEXT_FRAME,
                    PREV_FRAME,
                    NEXT_KEYFRAME,
                    PREV_KEYFRAME,
                    NEXT_TRACK_KEYFRAME,
                    PREV_TRACK_KEYFRAME,
                    NEXT_TIMELINE_MARKER,
                    PREV_TIMELINE_MARKER,
                    NEXT_ONIONSKIN_MARKER,
                    PREV_ONIONSKIN_MARKER,
                    SET_ALL_VIEWS_TO_SAME_DISPLAY_POSITION,
                    SHOW_FULL_SCENE,
                    SHOW_FULL_WORKSPACE,
                    SHOW_DEFAULT_ZOOM,
                    SHOW_DEFORMER_PALETTE,
                    SHOW_INSPECTOR_PALETTE,
                    SHOW_LOG_PALETTE,
                    SHOW_PARAMETER_PALETTE,
                    SHOW_PARTS_PALETTE,
                    SHOW_PROJECT_PALETTE,
                    SHOW_SCENE_PALETTE,
                    SHOW_TEMPLATE_PALETTE,
                    SHOW_TIMELINE_PALETTE,
                    SHOW_TOOL_PALETTE,
                    SHOW_HOME_DIALOG,
                    OPEN_ABOUT,
                    SHOW_ARTMESH_POINT,
                    SHOW_CHILD_UNDER_WARP_DEFORMER_CTRL_MODE,
                    SHOW_GUI_GRID,
                    SHOW_GUI_GUIDE,
                    SHOW_GUI_GUIDE_FOR_MODELING,
                    SHOW_MODEL_BY_RAW_IMAGE,
                    SHOW_MODEL_BY_TEXTURE_ATLAS,
                    SHOW_PARAMETER_BOOKMARK_FORM_SELECTED_ATTRIBUTE,
                    SHOW_PARAM_CONTROLLER_TARGET_TRACKING,
                    SHOW_PARAM_CTRL_MARKER,
                    SHOW_POPUP_HOVERING_OBJECT,
                    SHOW_USER_OPERATION,
                    SHOW_VERTEX_INDEX -> Set.of(READ_PERMISSION);
            default -> Set.of(WRITE_PERMISSION);
        };
    }

    @Override
    public boolean isAvailable() {
        if (!active.getAsBoolean()) {
            return false;
        }
        // A probe failure (for example a delegate mid-teardown) means the
        // command surface is unavailable; the contract never throws.
        try {
            return adapter.isAvailable();
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    static EditorCommandResult.Status executedOrRejected() {
        return DeferredSemanticLifecycleScope.wasVetoed()
                ? EditorCommandResult.Status.REJECTED
                : EditorCommandResult.Status.EXECUTED;
    }

    static EditorCommandResult saveAsResult(final String commandId, final boolean saved) {
        if (saved) {
            return result(commandId, EditorCommandResult.Status.EXECUTED);
        }
        return result(
                commandId,
                DeferredSemanticLifecycleScope.wasVetoed()
                        ? EditorCommandResult.Status.REJECTED
                        : EditorCommandResult.Status.FAILED);
    }

    private static EditorCommandResult result(final EditorCommand command, final EditorCommandResult.Status status) {
        return new EditorCommandResult(status, command.id());
    }

    private static EditorCommandResult result(final String commandId, final EditorCommandResult.Status status) {
        return new EditorCommandResult(status, commandId);
    }
}
