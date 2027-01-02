package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.command.export.EditorCommandRouting;
import dev.turboism.adapter.cubism.command.export.ImportLifecycleCoordinator;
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
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.UserFileHandle;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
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

    private static final System.Logger LOG = System.getLogger(RuntimeEditorCommandService.class.getName());
    static final String DIAGNOSTIC_COMPONENT = "editor-command";

    private final EditorCommandAdapter adapter;
    private final CubismPermissionGate permissions;
    private final EditorFileCommandResolver fileResolver;
    private final BooleanSupplier active;
    private final SemanticOperationLifecycleCoordinator semanticLifecycle;
    private final ExportLifecycleCoordinator exportLifecycle;
    private final ImportLifecycleCoordinator importLifecycle;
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
        this(adapter, permissions, fileResolver, active, null, null, null, () -> ExportIdentity.EMPTY, false);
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
                null,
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
                null,
                Objects.requireNonNull(activeIdentitySupplier, "activeIdentitySupplier"),
                true);
    }

    /**
     * Creates a command service wired to semantic operation lifecycle, typed export lifecycle,
     * typed import lifecycle, and an active document/model identity supplier.
     *
     * @param adapter host command adapter
     * @param permissions plugin permission gate
     * @param fileResolver resolver for file-command handles
     * @param active supplier indicating whether the plugin scope is active
     * @param semanticLifecycle coordinator publishing semantic operation lifecycle events
     * @param exportLifecycle coordinator publishing four-phase {@link ExportLifecycleEvent}
     * @param importLifecycle coordinator publishing four-phase {@link ImportLifecycleEvent}
     * @param activeIdentitySupplier supplier resolving the active document and model identifiers
     */
    public RuntimeEditorCommandService(
            final EditorCommandAdapter adapter,
            final CubismPermissionGate permissions,
            final EditorFileCommandResolver fileResolver,
            final BooleanSupplier active,
            final SemanticOperationLifecycleCoordinator semanticLifecycle,
            final ExportLifecycleCoordinator exportLifecycle,
            final ImportLifecycleCoordinator importLifecycle,
            final Supplier<ExportIdentity> activeIdentitySupplier) {
        this(
                adapter,
                permissions,
                fileResolver,
                active,
                semanticLifecycle,
                Objects.requireNonNull(exportLifecycle, "exportLifecycle"),
                Objects.requireNonNull(importLifecycle, "importLifecycle"),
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
            final ImportLifecycleCoordinator importLifecycle,
            final Supplier<ExportIdentity> activeIdentitySupplier,
            final boolean ignored) {
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.fileResolver = Objects.requireNonNull(fileResolver, "fileResolver");
        this.active = Objects.requireNonNull(active, "active");
        this.semanticLifecycle = semanticLifecycle;
        this.exportLifecycle = exportLifecycle;
        this.importLifecycle = importLifecycle;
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
        final ImportLifecycleEvent.Kind importKind = importKindOf(request.command());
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
        if (exportKind != null && exportLifecycle != null && !exportLifecycle.isActiveOnCurrentThread()) {
            final Optional<String> targetName = ExportLifecycleCoordinator.sanitizeTargetName(resolved.file())
                    .or(() -> ExportLifecycleCoordinator.sanitizeTargetName(
                            request.file().displayName()));
            return runWithExportLifecycle(
                    exportKind,
                    ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    targetName,
                    request.commandId(),
                    invocation);
        }
        if (importKind != null && importLifecycle != null && !importLifecycle.isActiveOnCurrentThread()) {
            final Optional<String> sourceName = ImportLifecycleCoordinator.sanitizeSourceName(resolved.file())
                    .or(() -> ImportLifecycleCoordinator.sanitizeSourceName(
                            request.file().displayName()));
            return runWithImportLifecycle(
                    importKind,
                    ImportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    sourceName,
                    request.commandId(),
                    isDestructiveReplace(request),
                    invocation);
        }
        return invocation.get();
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
        return EditorCommandRouting.semanticOperationOf(command);
    }

    private static CubismOperation semanticOperationOf(
            final EditorFileCommandRequest request, final ResolvedEditorFileCommand resolved) {
        return EditorCommandRouting.semanticOperationOf(request, resolved == null ? null : resolved.file());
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

    private EditorCommandResult runWithImportLifecycle(
            final ImportLifecycleEvent.Kind kind,
            final ImportLifecycleEvent.Origin origin,
            final Optional<String> sourceName,
            final String commandId,
            final boolean destructiveReplace,
            final Supplier<EditorCommandResult> action) {
        final ExportIdentity identity = resolveActiveIdentity();
        final ImportLifecycleEvent.Descriptor descriptor = new ImportLifecycleEvent.Descriptor(
                kind,
                origin,
                identity.documentId(),
                identity.modelId(),
                sourceName,
                Optional.of(commandId),
                destructiveReplace);
        final ImportLifecycleCoordinator.Invocation invocation = importLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            return result(commandId, EditorCommandResult.Status.REJECTED);
        }
        final EditorCommandResult outcome;
        try {
            outcome = importLifecycle.runWithinActiveScope(action);
        } catch (RuntimeException exception) {
            importLifecycle.complete(invocation, false, Optional.of(EditorCommandResult.Status.FAILED.name()));
            throw exception;
        }
        final boolean succeeded = outcome != null && outcome.executed();
        final Optional<String> failureSummary = succeeded
                ? Optional.empty()
                : Optional.of(
                        outcome == null
                                ? EditorCommandResult.Status.FAILED.name()
                                : outcome.status().name());
        importLifecycle.complete(invocation, succeeded, failureSummary);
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
        return EditorCommandRouting.isVetoGuardedCommand(command);
    }

    private static boolean isVetoGuardedFileCommand(final EditorFileCommand command) {
        return EditorCommandRouting.isVetoGuardedFileCommand(command);
    }

    private static boolean isVetoGuardedParameterizedRequest(final EditorParameterizedRequest request) {
        if (request instanceof dev.turboism.sdk.cubism.command.EditorShowViewerRequest showViewer) {
            return showViewer.reorganizeTrackCursorSettings();
        }
        return EditorCommandRouting.isVetoGuardedParameterizedCommand(request.command());
    }

    private ExportIdentity resolveActiveIdentity() {
        return resolveActiveIdentity(activeIdentitySupplier, LOG);
    }

    static ExportIdentity resolveActiveIdentity(final Supplier<ExportIdentity> supplier, final System.Logger logger) {
        try {
            final ExportIdentity resolved = supplier.get();
            return resolved == null ? ExportIdentity.EMPTY : resolved;
        } catch (RuntimeException failure) {
            ImportLifecycleCoordinator.warnIdentityResolutionFailure(DIAGNOSTIC_COMPONENT, failure);
            logger.log(
                    System.Logger.Level.WARNING,
                    "Failed to resolve active document/model identity for lifecycle event metadata; falling back to empty identity.",
                    failure);
            return ExportIdentity.EMPTY;
        }
    }

    static ExportLifecycleEvent.Kind exportKindOf(final EditorFileCommand command) {
        return EditorCommandRouting.exportKindOf(command);
    }

    static ExportLifecycleEvent.Kind exportKindOf(final EditorParameterizedCommand command) {
        return EditorCommandRouting.exportKindOf(command);
    }

    static ImportLifecycleEvent.Kind importKindOf(final EditorFileCommand command) {
        return EditorCommandRouting.importKindOf(command);
    }

    static boolean isDestructiveReplace(final EditorFileCommandRequest request) {
        return EditorCommandRouting.isDestructiveReplace(request);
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
        if (isVetoGuardedParameterizedRequest(request) && DeferredSemanticLifecycleScope.isVetoGuarded(adapter)) {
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
        return EditorCommandRouting.semanticOperationOf(command);
    }

    private Path resolveWriteTarget(final UserFileHandle file, final EditorOverwritePolicy overwritePolicy) {
        try {
            return fileResolver.resolveWriteTarget(file, overwritePolicy);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    static Set<String> filePermissions(final EditorFileCommand command) {
        return EditorCommandRouting.filePermissions(command);
    }

    static Set<String> parameterizedPermissions(final EditorParameterizedCommand command) {
        return EditorCommandRouting.parameterizedPermissions(command);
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
        return EditorCommandRouting.permissions(command);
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
