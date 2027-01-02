package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.mapping.verification.EditorCommandExportVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.ui.host.EdtDispatch;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Domain-scoped executor for typed model PNG and PSD export commands.
 *
 * <p>Gated on the independent {@link EditorCommandExportVerificationManifest} slice and
 * requires a pre-resolved, TOCTOU-checked target path from {@link EditorFileCommandResolver}.
 * Path admission, parameter validation, lifecycle coordination, and native image/PSD encoding
 * execute on the calling thread, while only host model reads and off-screen rendering hop onto
 * the Swing EDT via {@link EdtDispatch}.</p>
 */
final class VerifiedExportCommandExecutor implements VerifiedParameterizedCommandExecutor {

    static final String EXPORT_PNG_RENDER_LABEL = "Cubism model PNG render";
    static final String EXPORT_PSD_RENDER_LABEL = "Cubism model PSD render";

    private static final Set<EditorParameterizedCommand> SUPPORTED =
            Set.of(EditorParameterizedCommand.EXPORT_MODEL_AS_PNG, EditorParameterizedCommand.EXPORT_MODEL_AS_PSD);

    private record RenderStage(EditorCommandResult earlyResult, Object artifact) {}

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver exportCommandResolver;
    private final ExportLifecycleCoordinator exportLifecycle;

    VerifiedExportCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver exportCommandResolver) {
        this(support, exportCommandResolver, null);
    }

    VerifiedExportCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver exportCommandResolver,
            final ExportLifecycleCoordinator exportLifecycle) {
        this.support = Objects.requireNonNull(support, "support");
        this.exportCommandResolver = exportCommandResolver;
        this.exportLifecycle = exportLifecycle;
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        final VerifiedMemberResolver export = exportCommandResolver;
        if (export == null
                || !export.authorizesFeature(
                        EditorCommandExportVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExportVerificationManifest.CAPABILITY_ID,
                        EditorCommandExportVerificationManifest.REQUIRED_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        return switch (request.command()) {
            case EXPORT_MODEL_AS_PNG -> exportPng(export, (EditorExportModelAsPngRequest) request, resolvedFile);
            case EXPORT_MODEL_AS_PSD -> exportPsd(export, (EditorExportModelAsPsdRequest) request, resolvedFile);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult exportPng(
            final VerifiedMemberResolver export, final EditorExportModelAsPngRequest request, final Path resolvedFile) {
        if (!targetAdmitted(resolvedFile, request.overwritePolicy())) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
        }
        validateBackgroundColor(request.backgroundColor());
        VerifiedCommandSupport.requireResolvable(
                export,
                Aliases.EXPORT_VIEW_MODEL,
                Aliases.EXPORT_PARAMETER_SET,
                Aliases.EXPORT_COLOR_CTOR,
                Aliases.EXPORT_RENDER_IMAGE,
                Aliases.EXPORT_WRITE_IMAGE);
        support.requireResolvable(
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_MODELING_VIEW,
                Aliases.CANVAS_MODELING_DOC,
                Aliases.CANVAS_MODEL_SOURCE,
                support.appInstanceAlias());
        return runWithExportLifecycle(ExportLifecycleEvent.Kind.MODEL_PNG, request.commandId(), resolvedFile, () -> {
            final RenderStage stage = EdtDispatch.call(EXPORT_PNG_RENDER_LABEL, () -> {
                final VerifiedMemberResolver resolver = support.resolver();
                final Object viewContext =
                        support.callSites(resolver).canvasCurrentViewContext().invoke(support.appInstance());
                final Object document = support.modelingDocument(viewContext);
                if (document == null) {
                    return new RenderStage(
                            new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId()),
                            null);
                }
                final Object modelSource =
                        support.callSites(resolver).canvasModelSource().invoke(document);
                final Object model =
                        support.domainCallSites(export).exportViewModel().invoke(viewContext);
                final Object parameterSet = model == null
                        ? null
                        : support.domainCallSites(export).exportParameterSet().invoke(model);
                if (modelSource == null || parameterSet == null) {
                    return new RenderStage(
                            new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId()),
                            null);
                }
                final Object background = resolveBackground(export, request.backgroundColor());
                final Object rendered = support.domainCallSites(export)
                        .exportRenderImage()
                        .invokeStatic(
                                modelSource,
                                viewContext,
                                request.widthPixels(),
                                request.heightPixels(),
                                parameterSet,
                                background,
                                null,
                                32,
                                null);
                if (rendered == null) {
                    return new RenderStage(
                            new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId()), null);
                }
                return new RenderStage(null, rendered);
            });
            if (stage.earlyResult() != null) {
                return stage.earlyResult();
            }
            support.domainCallSites(export).exportWriteImage().invoke(stage.artifact(), resolvedFile.toFile());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        });
    }

    private EditorCommandResult exportPsd(
            final VerifiedMemberResolver export, final EditorExportModelAsPsdRequest request, final Path resolvedFile) {
        if (!targetAdmitted(resolvedFile, request.overwritePolicy())) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
        }
        validateBackgroundColor(request.backgroundColor());
        VerifiedCommandSupport.requireResolvable(
                export,
                Aliases.EXPORT_VIEW_MODEL,
                Aliases.EXPORT_PARAMETER_SET,
                Aliases.EXPORT_COLOR_CTOR,
                Aliases.EXPORT_RENDER_PSD,
                Aliases.EXPORT_WRITE_PSD);
        support.requireResolvable(
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_MODELING_VIEW,
                Aliases.CANVAS_MODELING_DOC,
                Aliases.CANVAS_MODEL_SOURCE,
                support.appInstanceAlias());
        return runWithExportLifecycle(ExportLifecycleEvent.Kind.MODEL_PSD, request.commandId(), resolvedFile, () -> {
            final RenderStage stage = EdtDispatch.call(EXPORT_PSD_RENDER_LABEL, () -> {
                final VerifiedMemberResolver resolver = support.resolver();
                final Object viewContext =
                        support.callSites(resolver).canvasCurrentViewContext().invoke(support.appInstance());
                final Object document = support.modelingDocument(viewContext);
                if (document == null) {
                    return new RenderStage(
                            new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId()),
                            null);
                }
                final Object modelSource =
                        support.callSites(resolver).canvasModelSource().invoke(document);
                final Object model =
                        support.domainCallSites(export).exportViewModel().invoke(viewContext);
                final Object parameterSet = model == null
                        ? null
                        : support.domainCallSites(export).exportParameterSet().invoke(model);
                if (modelSource == null || parameterSet == null) {
                    return new RenderStage(
                            new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId()),
                            null);
                }
                final Object background = resolveBackground(export, request.backgroundColor());
                final Object psdDocument = support.domainCallSites(export)
                        .exportRenderPsd()
                        .invoke(
                                modelSource,
                                request.widthPixels(),
                                request.heightPixels(),
                                parameterSet,
                                background,
                                null,
                                null);
                if (psdDocument == null) {
                    return new RenderStage(
                            new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId()), null);
                }
                return new RenderStage(null, psdDocument);
            });
            if (stage.earlyResult() != null) {
                return stage.earlyResult();
            }
            support.domainCallSites(export).exportWritePsd().invoke(stage.artifact(), resolvedFile.toFile());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        });
    }

    private EditorCommandResult runWithExportLifecycle(
            final ExportLifecycleEvent.Kind kind,
            final String commandId,
            final Path resolvedFile,
            final Supplier<EditorCommandResult> action) {
        if (exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return action.get();
        }
        final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                kind,
                ExportLifecycleEvent.Origin.SDK_PARAMETERIZED_COMMAND,
                Optional.empty(),
                Optional.empty(),
                ExportLifecycleCoordinator.sanitizeTargetName(resolvedFile),
                Optional.of(commandId));
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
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

    private static void validateBackgroundColor(final Optional<Color> backgroundColor) {
        if (backgroundColor != null && backgroundColor.isPresent()) {
            final Color color = backgroundColor.get();
            validateChannel("red", color.red());
            validateChannel("green", color.green());
            validateChannel("blue", color.blue());
            validateChannel("alpha", color.alpha());
        }
    }

    private Object resolveBackground(final VerifiedMemberResolver export, final Optional<Color> backgroundColor) {
        if (backgroundColor != null && backgroundColor.isPresent()) {
            final Color color = backgroundColor.get();
            return support.domainCallSites(export)
                    .exportColorCtor()
                    .construct(color.red(), color.green(), color.blue(), color.alpha());
        }
        return support.domainCallSites(export).exportColorCtor().construct(0.0f, 0.0f, 0.0f, 0.0f);
    }

    private static void validateChannel(final String name, final float value) {
        if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
            throw new IllegalArgumentException("backgroundColor " + name + " must be finite and within [0.0, 1.0]");
        }
    }

    private static boolean targetAdmitted(final Path resolvedFile, final EditorOverwritePolicy overwritePolicy) {
        if (resolvedFile == null) {
            return false;
        }
        if (Files.isSymbolicLink(resolvedFile)) {
            return false;
        }
        if (overwritePolicy == EditorOverwritePolicy.REJECT_EXISTING
                && Files.exists(resolvedFile, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        final Path parent = resolvedFile.getParent();
        return parent != null && Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS);
    }
}
