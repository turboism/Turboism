package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorShowViewerRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Domain-scoped executor for the 3 resolved validation/conversion commands
 * ({@code VALIDATE_DEFORMER_DIALOG}, {@code VALIDATE_PARAMETER_MAPPING_DIALOG},
 * {@code CONVERT_ID_MODEL}), fail-closed {@code MODELING_STATISTICS}, and {@code SHOW_VIEWER}.
 *
 * <p>All commands are gated on the independent {@link EditorCommandExtendedVerificationManifest}
 * slice and resolve exact version-verified host delegates with zero hardcoded obfuscated names.</p>
 */
final class VerifiedValidationAndToolsCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.VALIDATE_DEFORMER_DIALOG,
            EditorParameterizedCommand.VALIDATE_PARAMETER_MAPPING_DIALOG,
            EditorParameterizedCommand.CONVERT_ID_MODEL,
            EditorParameterizedCommand.MODELING_STATISTICS,
            EditorParameterizedCommand.SHOW_VIEWER);

    private static final Set<String> VALIDATE_DEFORMER_ALIASES =
            Set.of(Aliases.EXTENDED_MAIN_FRAME_VIEW_CTRL, Aliases.EXTENDED_VALIDATE_DEFORMER_DIALOG);
    private static final Set<String> VALIDATE_PARAMETER_MAPPING_ALIASES =
            Set.of(Aliases.EXTENDED_MAIN_FRAME_VIEW_CTRL, Aliases.EXTENDED_VALIDATE_PARAMETER_MAPPING_DIALOG);
    private static final Set<String> CONVERT_ID_MODEL_ALIASES =
            Set.of(Aliases.EXTENDED_CONVERT_ID_MODEL, Aliases.EXTENDED_CONVERT_ID_MODEL_INSTANCE);
    private static final Set<String> MODELING_STATISTICS_ALIASES =
            Set.of(Aliases.EXTENDED_MODELING_STATISTICS_SET_AUTO_UPDATE);
    private static final Set<String> SHOW_VIEWER_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_VIEWER_SETTING,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_VIEWER_SETTING_REORGANIZE);

    private static final String APP_MAIN_FRAME = "cubism.ui-top-menu.app-controller.main-frame";

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver extendedCommandResolver;

    VerifiedValidationAndToolsCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver extendedCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.extendedCommandResolver = extendedCommandResolver;
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        return switch (request.command()) {
            case VALIDATE_DEFORMER_DIALOG ->
                validateMainFrameDialog(
                        (EditorValidateDeformerDialogRequest) request,
                        VALIDATE_DEFORMER_ALIASES,
                        Aliases.EXTENDED_VALIDATE_DEFORMER_DIALOG);
            case VALIDATE_PARAMETER_MAPPING_DIALOG ->
                validateMainFrameDialog(
                        (EditorValidateParameterMappingDialogRequest) request,
                        VALIDATE_PARAMETER_MAPPING_ALIASES,
                        Aliases.EXTENDED_VALIDATE_PARAMETER_MAPPING_DIALOG);
            case CONVERT_ID_MODEL -> convertIdModel((EditorConvertIdModelRequest) request);
            case MODELING_STATISTICS -> modelingStatistics((EditorModelingStatisticsRequest) request);
            case SHOW_VIEWER -> showViewer((EditorShowViewerRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult validateMainFrameDialog(
            final EditorParameterizedRequest request, final Set<String> requiredAliases, final String dialogAlias) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        requiredAliases)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        support.requireResolvable(support.appInstanceAlias(), APP_MAIN_FRAME);
        final Object app = support.appInstance();
        if (app == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object mainFrame = support.resolver().invoke(APP_MAIN_FRAME, app);
        if (mainFrame == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object viewCtrl = extended.invoke(Aliases.EXTENDED_MAIN_FRAME_VIEW_CTRL, mainFrame);
        if (viewCtrl == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        extended.invoke(dialogAlias, viewCtrl);
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult convertIdModel(final EditorConvertIdModelRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        CONVERT_ID_MODEL_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        support.requireResolvable(support.appInstanceAlias(), Aliases.CANVAS_CURRENT_VIEW_CONTEXT);
        final Object app = support.appInstance();
        if (app == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object viewContext = support.resolver().invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app);
        if (viewContext == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object converter = extended.readStaticField(Aliases.EXTENDED_CONVERT_ID_MODEL_INSTANCE);
        if (converter == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        extended.invoke(Aliases.EXTENDED_CONVERT_ID_MODEL, converter, viewContext);
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    /**
     * Fails closed until a reviewed, non-modal holder chain for the modeling-statistics palette
     * controller exists. The setter's declared owner is the palette controller, not the modeling
     * document, so no current context object may be substituted for it.
     */
    private EditorCommandResult modelingStatistics(final EditorModelingStatisticsRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        MODELING_STATISTICS_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
    }

    private EditorCommandResult showViewer(final EditorShowViewerRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        SHOW_VIEWER_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final Object viewerSetting =
                extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_VIEWER_SETTING, context.modelSource());
        if (viewerSetting == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (request.reorganizeTrackCursorSettings()) {
            final List<?> parameters =
                    (List<?>) extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS, context.modelSource());
            if (parameters != null) {
                extended.invoke(Aliases.EXTENDED_VIEWER_SETTING_REORGANIZE, viewerSetting, parameters);
            }
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }
}
