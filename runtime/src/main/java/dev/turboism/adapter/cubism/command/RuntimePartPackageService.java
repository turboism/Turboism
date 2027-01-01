package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.export.ImportLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleManaged;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.permissions.PermissionGateNarrowable;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.model.PartPackageService;
import dev.turboism.sdk.cubism.model.PartPackageSummary;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.UserFileHandle;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Runtime {@link PartPackageService} backed by the verified editor command pipeline. */
public final class RuntimePartPackageService
        implements PartPackageService, PermissionGateNarrowable<PartPackageService>, ExportLifecycleManaged {
    private static final String INSPECT_OPERATION = "partPackages.inspect";

    private final EditorCommandService editorCommands;
    private final EditorCommandAdapter adapter;
    private final EditorFileCommandResolver fileResolver;
    private final CubismPermissionGate permissions;
    private final BooleanSupplier activeScope;
    private final ImportLifecycleCoordinator importLifecycle;
    private final Supplier<RuntimeEditorCommandService.ExportIdentity> activeIdentitySupplier;

    /**
     * Creates a runtime {@link PartPackageService} backed by the verified editor command pipeline.
     *
     * @param editorCommands typed editor command service for export and import execution
     * @param adapter verified command adapter for read-only {@code .cmp3} preflight inspection
     * @param fileResolver file grant resolver for authorized {@code .cmp3} paths
     * @param permissions permission gate enforcing read permissions on preflight inspection
     * @param activeScope supplier returning {@code true} while the owning plugin remains active
     */
    public RuntimePartPackageService(
            final EditorCommandService editorCommands,
            final EditorCommandAdapter adapter,
            final EditorFileCommandResolver fileResolver,
            final CubismPermissionGate permissions,
            final BooleanSupplier activeScope) {
        this(
                editorCommands,
                adapter,
                fileResolver,
                permissions,
                activeScope,
                null,
                () -> RuntimeEditorCommandService.ExportIdentity.EMPTY);
    }

    /**
     * Creates a runtime {@link PartPackageService} backed by the verified editor command pipeline
     * and wired to {@link ImportLifecycleCoordinator} for reentrancy-safe four-phase import
     * lifecycle publication under {@link ImportLifecycleEvent.Origin#SDK_PART_PACKAGE_SERVICE}.
     *
     * @param editorCommands typed editor command service for export and import execution
     * @param adapter verified command adapter for read-only {@code .cmp3} preflight inspection
     * @param fileResolver file grant resolver for authorized {@code .cmp3} paths
     * @param permissions permission gate enforcing read permissions on preflight inspection
     * @param activeScope supplier returning {@code true} while the owning plugin remains active
     * @param importLifecycle optional coordinator publishing four-phase {@link ImportLifecycleEvent}
     * @param activeIdentitySupplier supplier resolving the active document and model identifiers
     */
    public RuntimePartPackageService(
            final EditorCommandService editorCommands,
            final EditorCommandAdapter adapter,
            final EditorFileCommandResolver fileResolver,
            final CubismPermissionGate permissions,
            final BooleanSupplier activeScope,
            final ImportLifecycleCoordinator importLifecycle,
            final Supplier<RuntimeEditorCommandService.ExportIdentity> activeIdentitySupplier) {
        this.editorCommands = Objects.requireNonNull(editorCommands, "editorCommands");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.fileResolver = Objects.requireNonNull(fileResolver, "fileResolver");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.activeScope = Objects.requireNonNull(activeScope, "activeScope");
        this.importLifecycle = importLifecycle;
        this.activeIdentitySupplier = Objects.requireNonNull(activeIdentitySupplier, "activeIdentitySupplier");
    }

    /**
     * Derives a lightweight part-package service view sharing this service's command pipeline,
     * adapter, file resolver, and active scope while enforcing {@code narrowedGate}.
     *
     * @param narrowedGate narrowed Cubism permission gate; must not be null
     * @return a derived part-package service bound to {@code narrowedGate}
     */
    @Override
    public RuntimePartPackageService withPermissionGate(final CubismPermissionGate narrowedGate) {
        return new RuntimePartPackageService(
                editorCommands,
                adapter,
                fileResolver,
                narrowedGate,
                activeScope,
                importLifecycle,
                activeIdentitySupplier);
    }

    @Override
    public boolean isAvailable() {
        return activeScope.getAsBoolean() && editorCommands.isAvailable() && adapter.isAvailable();
    }

    @Override
    public PartPackageSummary inspect(final UserFileHandle sourceFile) {
        requireActiveScope();
        Objects.requireNonNull(sourceFile, "sourceFile");
        permissions.require(PermissionIds.TURBOISM_CUBISM_MODEL_READ, INSPECT_OPERATION);
        permissions.require(PermissionIds.TURBOISM_FILE_READ, INSPECT_OPERATION);
        if (!adapter.isAvailable()) {
            throw new UnsupportedOperationException(INSPECT_OPERATION);
        }
        final ResolvedEditorFileCommand resolved = fileResolver.resolve(new EditorFileCommandRequest(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE, sourceFile, EditorOverwritePolicy.REJECT_EXISTING));
        if (resolved == null) {
            throw new IllegalArgumentException(
                    "Source .cmp3 file grant is invalid, revoked, wrong mode, or not a readable file.");
        }
        return adapter.inspectModelPartPackage(resolved.file());
    }

    @Override
    public EditorCommandResult exportParts(
            final UserFileHandle destination,
            final EditorOverwritePolicy overwritePolicy,
            final EditorModelPartPackageExportOptions options) {
        requireActiveScope();
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(overwritePolicy, "overwritePolicy");
        Objects.requireNonNull(options, "options");
        permissions.require(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "partPackages.exportParts");
        permissions.require(PermissionIds.TURBOISM_FILE_WRITE, "partPackages.exportParts");
        return editorCommands.execute(new EditorFileCommandRequest(
                EditorFileCommand.EXPORT_MODEL_PART_PACKAGE, destination, overwritePolicy, Optional.of(options)));
    }

    @Override
    public EditorCommandResult importParts(
            final UserFileHandle sourceFile, final EditorModelPartPackageImportOptions options) {
        requireActiveScope();
        Objects.requireNonNull(sourceFile, "sourceFile");
        Objects.requireNonNull(options, "options");
        permissions.require(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "partPackages.importParts");
        permissions.require(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, "partPackages.importParts");
        permissions.require(PermissionIds.TURBOISM_FILE_READ, "partPackages.importParts");
        final EditorFileCommandRequest request = new EditorFileCommandRequest(
                EditorFileCommand.IMPORT_MODEL_PART_PACKAGE,
                sourceFile,
                EditorOverwritePolicy.REJECT_EXISTING,
                Optional.of(options));
        if (importLifecycle == null || importLifecycle.isActiveOnCurrentThread()) {
            return editorCommands.execute(request);
        }
        final RuntimeEditorCommandService.ExportIdentity identity = resolveActiveIdentity();
        final ImportLifecycleEvent.Descriptor descriptor = new ImportLifecycleEvent.Descriptor(
                ImportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                ImportLifecycleEvent.Origin.SDK_PART_PACKAGE_SERVICE,
                identity.documentId(),
                identity.modelId(),
                ImportLifecycleCoordinator.sanitizeSourceName(sourceFile.displayName()),
                Optional.of(request.commandId()),
                false);
        final ImportLifecycleCoordinator.Invocation invocation = importLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
        }
        final EditorCommandResult outcome;
        try {
            outcome = importLifecycle.runWithinActiveScope(() -> editorCommands.execute(request));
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

    private RuntimeEditorCommandService.ExportIdentity resolveActiveIdentity() {
        try {
            final RuntimeEditorCommandService.ExportIdentity resolved = activeIdentitySupplier.get();
            return resolved == null ? RuntimeEditorCommandService.ExportIdentity.EMPTY : resolved;
        } catch (RuntimeException ignored) {
            return RuntimeEditorCommandService.ExportIdentity.EMPTY;
        }
    }

    private void requireActiveScope() {
        if (!activeScope.getAsBoolean()) {
            throw new IllegalStateException(
                    "PartPackageService reference is stale because the owning plugin is disabled.");
        }
    }
}
