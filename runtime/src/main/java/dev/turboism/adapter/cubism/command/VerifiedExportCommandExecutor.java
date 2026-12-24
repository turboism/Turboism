package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.EditorCommandExportVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;

/**
 * Domain-scoped executor for typed model PNG and PSD export commands.
 *
 * <p>Gated on the independent {@link EditorCommandExportVerificationManifest} slice and
 * requires a pre-resolved, TOCTOU-checked target path from {@link EditorFileCommandResolver}.</p>
 */
final class VerifiedExportCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED =
            Set.of(EditorParameterizedCommand.EXPORT_MODEL_AS_PNG, EditorParameterizedCommand.EXPORT_MODEL_AS_PSD);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver exportCommandResolver;

    VerifiedExportCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver exportCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.exportCommandResolver = exportCommandResolver;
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
        final VerifiedMemberResolver resolver = support.resolver();
        final Object viewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, support.appInstance());
        final Object document = support.modelingDocument(viewContext);
        if (document == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object modelSource = resolver.invoke(Aliases.CANVAS_MODEL_SOURCE, document);
        final Object model = export.invoke(Aliases.EXPORT_VIEW_MODEL, viewContext);
        final Object parameterSet = model == null ? null : export.invoke(Aliases.EXPORT_PARAMETER_SET, model);
        if (modelSource == null || parameterSet == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object background = transparentBackground(export);
        final Object rendered = export.invokeStatic(
                Aliases.EXPORT_RENDER_IMAGE,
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
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
        }
        export.invoke(Aliases.EXPORT_WRITE_IMAGE, rendered, resolvedFile.toFile(), null);
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult exportPsd(
            final VerifiedMemberResolver export, final EditorExportModelAsPsdRequest request, final Path resolvedFile) {
        if (!targetAdmitted(resolvedFile, request.overwritePolicy())) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
        }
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
        final VerifiedMemberResolver resolver = support.resolver();
        final Object viewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, support.appInstance());
        final Object document = support.modelingDocument(viewContext);
        if (document == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object modelSource = resolver.invoke(Aliases.CANVAS_MODEL_SOURCE, document);
        final Object model = export.invoke(Aliases.EXPORT_VIEW_MODEL, viewContext);
        final Object parameterSet = model == null ? null : export.invoke(Aliases.EXPORT_PARAMETER_SET, model);
        if (modelSource == null || parameterSet == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object background = transparentBackground(export);
        final Object psdDocument = export.invoke(
                Aliases.EXPORT_RENDER_PSD,
                modelSource,
                request.widthPixels(),
                request.heightPixels(),
                parameterSet,
                background,
                null,
                null);
        if (psdDocument == null) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
        }
        export.invoke(Aliases.EXPORT_WRITE_PSD, psdDocument, resolvedFile.toFile());
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private static Object transparentBackground(final VerifiedMemberResolver export) {
        return export.construct(Aliases.EXPORT_COLOR_CTOR, 0.0f, 0.0f, 0.0f, 0.0f);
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
