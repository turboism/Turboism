package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorDeformerValidationResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsResult;
import dev.turboism.sdk.cubism.command.EditorParameterMappingValidationResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;

/** Invokes only enabled exact-version native menu items from the verified top-menu root. */
public final class VerifiedEditorCommandAdapter implements EditorCommandAdapter, AutoCloseable {
    private static final String APP_INSTANCE = "cubism.ui-top-menu.app-controller.instance";
    private static final String APP_MAIN_FRAME = "cubism.ui-top-menu.app-controller.main-frame";
    private static final String MAIN_FRAME_WINDOW = "cubism.ui-top-menu.main-frame.window";
    private static final String WINDOW_MENU_BAR = "cubism.ui-top-menu.window.menu-bar";
    private static final String MENU_BAR_SWING = "cubism.ui-top-menu.menu-bar.swing";

    private record TypedOperationsConfig(
            VerifiedMemberResolver editorModelResolver,
            VerifiedMemberResolver externalAppResolver,
            VerifiedMemberResolver modelingCommandResolver,
            VerifiedMemberResolver animationCommandResolver,
            VerifiedMemberResolver exportCommandResolver,
            VerifiedMemberResolver extendedCommandResolver,
            dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            java.util.function.Consumer<java.io.File> templateApplier,
            java.util.function.Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
            Supplier<CubismModel> activeModelSupplier,
            BooleanSupplier headlessChecker,
            java.util.function.Function<
                            java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier,
            Supplier<dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
                    animationResourceLifecycleEventsSupplier) {}

    private final VerifiedMemberResolver resolver;
    private final VerifiedMemberResolver fileCommandResolver;
    private final Set<EditorCommand> supported;
    private final TypedOperationsConfig typedConfig;
    private final Object initLock = new Object();
    private volatile boolean closed;
    private volatile VerifiedCommandCallSites callSites;
    private volatile VerifiedTypedEditorCommandOperations typed;
    private volatile VerifiedTypedEditorCommandOperations typedFileCommands;
    private volatile PsdTextureReplaceLifecycleEvents boundPsdLifecycleEvents;
    private volatile Supplier<String> boundPsdModelIdentitySupplier;
    private volatile MeshEditCommandLifecycle boundMeshEditLifecycle;

    /**
     * Creates a new {@code VerifiedEditorCommandAdapter} instance.
     *
     * @param resolver the resolver
     */
    public VerifiedEditorCommandAdapter(final VerifiedMemberResolver resolver) {
        this(resolver, resolver, resolver);
    }

    /**
     * Shares the separately verified editor-model selector for instance rebuilds.
     *
     * <p>The file commands then resolve against the same plan as the menu commands, which is the
     * shape a test fixture or an exact-host caller needs when one record carries both.</p>
     *
     * @param resolver the top-menu resolver; {@code null} leaves menu commands unavailable
     * @param editorModelResolver the editor-model resolver for canvas-size instance rebuilds
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver, final VerifiedMemberResolver editorModelResolver) {
        this(resolver, editorModelResolver, resolver);
    }

    /**
     * Binds menu and file commands to separate records.
     *
     * <p>The typed file commands replay document, scene and app-controller selectors that the
     * dedicated file-command record pins on its own, so a host refused by the top-menu record
     * still performs save and open.</p>
     *
     * @param resolver the top-menu resolver; {@code null} leaves menu commands unavailable
     * @param editorModelResolver the editor-model resolver for canvas-size instance rebuilds
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver) {
        this(resolver, editorModelResolver, fileCommandResolver, null);
    }

    /**
     * Binds the typed external-application commands to their own record.
     *
     * <p>The WebSocket selectors they replay exist only from Cubism 5.1.00, so they live in a
     * separate slice. A host without that slice refuses only those commands; the top menu and
     * every other command keep their own admission.</p>
     *
     * @param resolver the top-menu resolver; {@code null} leaves menu commands unavailable
     * @param editorModelResolver the editor-model resolver for canvas-size instance rebuilds
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     * @param externalAppResolver the external-application resolver; {@code null} leaves the typed
     *     external-application settings command unavailable
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver) {
        this(resolver, editorModelResolver, fileCommandResolver, externalAppResolver, null);
    }

    /**
     * Builds an adapter with explicit authoring-transaction support for file commands.
     *
     * @param resolver the editor-command resolver; {@code null} leaves editor commands unavailable
     * @param editorModelResolver the editor-model resolver; {@code null} leaves model-backed commands unavailable
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     * @param externalAppResolver the external-application resolver; {@code null} leaves the typed
     *     external-application settings command unavailable
     * @param authoringWriter the authoring transaction writer for transactional CSV imports; may be {@code null}
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter) {
        this(resolver, editorModelResolver, fileCommandResolver, externalAppResolver, authoringWriter, null);
    }

    /**
     * Builds an adapter with explicit authoring-transaction and template-application support for file commands.
     *
     * @param resolver the editor-command resolver; {@code null} leaves editor commands unavailable
     * @param editorModelResolver the editor-model resolver; {@code null} leaves model-backed commands unavailable
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     * @param externalAppResolver the external-application resolver; {@code null} leaves the typed
     *     external-application settings command unavailable
     * @param authoringWriter the authoring transaction writer for transactional CSV imports; may be {@code null}
     * @param templateApplier the session-bound template file applier for modeling template commands; may be {@code null}
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                null,
                null,
                null,
                authoringWriter,
                templateApplier);
    }

    /**
     * Builds an adapter with independent domain-scoped verification slice resolvers for modeling,
     * animation, and export parameterized commands.
     *
     * @param resolver the editor-command resolver; {@code null} leaves editor commands unavailable
     * @param editorModelResolver the editor-model resolver; {@code null} leaves model-backed commands unavailable
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     * @param externalAppResolver the external-application resolver; {@code null} leaves external-app commands unavailable
     * @param modelingCommandResolver the modeling command slice resolver; {@code null} leaves modeling reflection unavailable
     * @param animationCommandResolver the animation command slice resolver; {@code null} leaves animation creation unavailable
     * @param exportCommandResolver the export command slice resolver; {@code null} leaves model PNG/PSD export unavailable
     * @param authoringWriter the authoring transaction writer for transactional CSV imports; may be {@code null}
     * @param templateApplier the session-bound template file applier for modeling template commands; may be {@code null}
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                null,
                authoringWriter,
                templateApplier);
    }

    /**
     * Builds an adapter with independent domain-scoped verification slice resolvers including the
     * extended Wave 2/3 command slice.
     *
     * @param resolver the editor-command resolver; {@code null} leaves editor commands unavailable
     * @param editorModelResolver the editor-model resolver; {@code null} leaves model-backed commands unavailable
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     * @param externalAppResolver the external-application resolver; {@code null} leaves external-app commands unavailable
     * @param modelingCommandResolver the modeling command slice resolver; {@code null} leaves modeling reflection unavailable
     * @param animationCommandResolver the animation command slice resolver; {@code null} leaves animation creation unavailable
     * @param exportCommandResolver the export command slice resolver; {@code null} leaves model PNG/PSD export unavailable
     * @param extendedCommandResolver the extended Wave 2/3 command slice resolver; {@code null} leaves extended commands unavailable
     * @param authoringWriter the authoring transaction writer for transactional CSV imports; may be {@code null}
     * @param templateApplier the session-bound template file applier for modeling template commands; may be {@code null}
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                null,
                GraphicsEnvironment::isHeadless,
                null,
                null);
    }

    /**
     * Builds an adapter with independent domain-scoped verification slice resolvers and an active
     * model supplier for headless diagnostics and statistics commands.
     *
     * @param resolver the editor-command resolver; {@code null} leaves editor commands unavailable
     * @param editorModelResolver the editor-model resolver; {@code null} leaves model-backed commands unavailable
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     * @param externalAppResolver the external-application resolver; {@code null} leaves external-app commands unavailable
     * @param modelingCommandResolver the modeling command slice resolver; {@code null} leaves modeling commands unavailable
     * @param animationCommandResolver the animation command slice resolver; {@code null} leaves animation commands unavailable
     * @param exportCommandResolver the export command slice resolver; {@code null} leaves model PNG/PSD export unavailable
     * @param extendedCommandResolver the extended Wave 2/3 command slice resolver; {@code null} leaves extended commands unavailable
     * @param authoringWriter the authoring transaction writer for transactional CSV imports; may be {@code null}
     * @param templateApplier the session-bound template file applier for modeling template commands; may be {@code null}
     * @param activeModelSupplier supplier of the active {@link CubismModel} for headless diagnostics/statistics; may be {@code null}
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier,
            final Supplier<CubismModel> activeModelSupplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                activeModelSupplier,
                GraphicsEnvironment::isHeadless,
                null,
                null);
    }

    /**
     * Builds an adapter with independent domain-scoped verification slice resolvers and native
     * deformer/Auto Sway bridge delegates.
     *
     * @param resolver the editor-command resolver; {@code null} leaves editor commands unavailable
     * @param editorModelResolver the editor-model resolver; {@code null} leaves model-backed commands unavailable
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     * @param externalAppResolver the external-application resolver; {@code null} leaves external-app commands unavailable
     * @param modelingCommandResolver the modeling command slice resolver; {@code null} leaves modeling commands unavailable
     * @param animationCommandResolver the animation command slice resolver; {@code null} leaves animation commands unavailable
     * @param exportCommandResolver the export command slice resolver; {@code null} leaves model PNG/PSD export unavailable
     * @param extendedCommandResolver the extended Wave 2/3 command slice resolver; {@code null} leaves extended commands unavailable
     * @param authoringWriter the authoring transaction writer for transactional CSV imports; may be {@code null}
     * @param templateApplier the session-bound template file applier for modeling template commands; may be {@code null}
     * @param autoDeformerCreator the native auto-create deformers bridge delegate; may be {@code null}
     * @param autoYureApplier the native Auto Sway bridge delegate; may be {@code null}
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier,
            final java.util.function.Function<
                            java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                null,
                GraphicsEnvironment::isHeadless,
                autoDeformerCreator,
                autoYureApplier);
    }

    /**
     * Builds an adapter with independent domain-scoped verification slice resolvers, an active model
     * supplier for headless diagnostics/statistics, and native deformer/Auto Sway bridge delegates.
     *
     * @param resolver the editor-command resolver; {@code null} leaves editor commands unavailable
     * @param editorModelResolver the editor-model resolver; {@code null} leaves model-backed commands unavailable
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     * @param externalAppResolver the external-application resolver; {@code null} leaves external-app commands unavailable
     * @param modelingCommandResolver the modeling command slice resolver; {@code null} leaves modeling commands unavailable
     * @param animationCommandResolver the animation command slice resolver; {@code null} leaves animation commands unavailable
     * @param exportCommandResolver the export command slice resolver; {@code null} leaves model PNG/PSD export unavailable
     * @param extendedCommandResolver the extended Wave 2/3 command slice resolver; {@code null} leaves extended commands unavailable
     * @param authoringWriter the authoring transaction writer for transactional CSV imports; may be {@code null}
     * @param templateApplier the session-bound template file applier for modeling template commands; may be {@code null}
     * @param activeModelSupplier supplier of the active {@link CubismModel} for headless diagnostics/statistics; may be {@code null}
     * @param autoDeformerCreator the native auto-create deformers bridge delegate; may be {@code null}
     * @param autoYureApplier the native Auto Sway bridge delegate; may be {@code null}
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier,
            final Supplier<CubismModel> activeModelSupplier,
            final java.util.function.Function<
                            java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                null,
                activeModelSupplier,
                GraphicsEnvironment::isHeadless,
                autoDeformerCreator,
                autoYureApplier);
    }

    /**
     * Builds an adapter with independent domain-scoped verification slice resolvers, template
     * applier and exporter delegates, an active model supplier, and native deformer/Auto Sway
     * bridge delegates.
     *
     * @param resolver the editor-command resolver; {@code null} leaves editor commands unavailable
     * @param editorModelResolver the editor-model resolver; {@code null} leaves model-backed commands unavailable
     * @param fileCommandResolver the file-command resolver; {@code null} leaves file commands unavailable
     * @param externalAppResolver the external-application resolver; {@code null} leaves external-app commands unavailable
     * @param modelingCommandResolver the modeling command slice resolver; {@code null} leaves modeling commands unavailable
     * @param animationCommandResolver the animation command slice resolver; {@code null} leaves animation commands unavailable
     * @param exportCommandResolver the export command slice resolver; {@code null} leaves model PNG/PSD export unavailable
     * @param extendedCommandResolver the extended Wave 2/3 command slice resolver; {@code null} leaves extended commands unavailable
     * @param authoringWriter the authoring transaction writer for transactional CSV imports; may be {@code null}
     * @param templateApplier the session-bound template file applier for modeling template commands; may be {@code null}
     * @param templateExporter the session-bound template exporter for {@code EXPORT_AS_TEMPLATE}; may be {@code null}
     * @param activeModelSupplier supplier of the active {@link CubismModel} for headless diagnostics/statistics; may be {@code null}
     * @param autoDeformerCreator the native auto-create deformers bridge delegate; may be {@code null}
     * @param autoYureApplier the native Auto Sway bridge delegate; may be {@code null}
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier,
            final java.util.function.Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
            final Supplier<CubismModel> activeModelSupplier,
            final java.util.function.Function<
                            java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                templateExporter,
                activeModelSupplier,
                GraphicsEnvironment::isHeadless,
                autoDeformerCreator,
                autoYureApplier,
                null);
    }

    /**
     * Constructs a command adapter with all verified resolvers, authoring callbacks, and the
     * session animation-resource lifecycle event supplier.
     *
     * @param resolver verified command resolver
     * @param editorModelResolver verified editor model resolver
     * @param fileCommandResolver verified file command resolver
     * @param externalAppResolver verified external app resolver
     * @param modelingCommandResolver verified modeling command resolver
     * @param animationCommandResolver verified animation command resolver
     * @param exportCommandResolver verified export command resolver
     * @param extendedCommandResolver verified extended command resolver
     * @param authoringWriter shared authoring writer
     * @param templateApplier native model template applier
     * @param templateExporter native model template exporter
     * @param activeModelSupplier supplier for the active Cubism model
     * @param autoDeformerCreator callback for auto-deformer creation
     * @param autoYureApplier callback for AutoYure binding application
     * @param animationResourceLifecycleEventsSupplier supplier for the session animation-resource lifecycle publisher
     */
    public VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier,
            final java.util.function.Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
            final Supplier<CubismModel> activeModelSupplier,
            final java.util.function.Function<
                            java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier,
            final Supplier<dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
                    animationResourceLifecycleEventsSupplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                templateExporter,
                activeModelSupplier,
                GraphicsEnvironment::isHeadless,
                autoDeformerCreator,
                autoYureApplier,
                animationResourceLifecycleEventsSupplier);
    }

    VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier,
            final Supplier<CubismModel> activeModelSupplier,
            final BooleanSupplier headlessChecker) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                null,
                activeModelSupplier,
                headlessChecker,
                null,
                null);
    }

    VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier,
            final Supplier<CubismModel> activeModelSupplier,
            final BooleanSupplier headlessChecker,
            final java.util.function.Function<
                            java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                null,
                activeModelSupplier,
                headlessChecker,
                autoDeformerCreator,
                autoYureApplier);
    }

    VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier,
            final java.util.function.Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
            final Supplier<CubismModel> activeModelSupplier,
            final BooleanSupplier headlessChecker,
            final java.util.function.Function<
                            java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier) {
        this(
                resolver,
                editorModelResolver,
                fileCommandResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                templateExporter,
                activeModelSupplier,
                headlessChecker,
                autoDeformerCreator,
                autoYureApplier,
                null);
    }

    VerifiedEditorCommandAdapter(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver fileCommandResolver,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<java.io.File> templateApplier,
            final java.util.function.Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
            final Supplier<CubismModel> activeModelSupplier,
            final BooleanSupplier headlessChecker,
            final java.util.function.Function<
                            java.util.Map<
                                    dev.turboism.sdk.cubism.id.ArtMeshId,
                                    dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier,
            final Supplier<dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
                    animationResourceLifecycleEventsSupplier) {
        this.resolver = resolver;
        this.fileCommandResolver = fileCommandResolver;
        this.typedConfig = new TypedOperationsConfig(
                editorModelResolver,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                templateExporter,
                activeModelSupplier,
                headlessChecker,
                autoDeformerCreator,
                autoYureApplier,
                animationResourceLifecycleEventsSupplier);
        final EnumSet<EditorCommand> commands = EnumSet.noneOf(EditorCommand.class);
        if (resolver != null) {
            for (EditorCommand command : EditorCommand.values()) {
                if (command.supports(resolver.cubismVersion())) commands.add(command);
            }
        }
        this.supported = Set.copyOf(commands);
    }

    boolean isCallSitesInitialized() {
        return callSites != null;
    }

    boolean isTypedInitialized() {
        return typed != null;
    }

    boolean isTypedFileCommandsInitialized() {
        return typedFileCommands != null;
    }

    private VerifiedCommandCallSites requireCallSites() {
        if (closed) {
            throw new VerifiedAccessException(
                    APP_INSTANCE,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "VerifiedEditorCommandAdapter has been closed.",
                    null);
        }
        VerifiedCommandCallSites current = callSites;
        if (current != null) {
            return current;
        }
        synchronized (initLock) {
            if (closed) {
                throw new VerifiedAccessException(
                        APP_INSTANCE,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "VerifiedEditorCommandAdapter has been closed.",
                        null);
            }
            current = callSites;
            if (current == null) {
                current = VerifiedCommandCallSites.open(resolver);
                callSites = current;
            }
            return current;
        }
    }

    private VerifiedTypedEditorCommandOperations typedOperations() {
        if (resolver == null) {
            return null;
        }
        if (closed) {
            throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
        }
        VerifiedTypedEditorCommandOperations current = typed;
        if (current != null) {
            return current;
        }
        synchronized (initLock) {
            if (closed) {
                throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
            }
            current = typed;
            if (current == null) {
                current = new VerifiedTypedEditorCommandOperations(
                        resolver,
                        typedConfig.editorModelResolver(),
                        APP_INSTANCE,
                        typedConfig.externalAppResolver(),
                        typedConfig.modelingCommandResolver(),
                        typedConfig.animationCommandResolver(),
                        typedConfig.exportCommandResolver(),
                        typedConfig.extendedCommandResolver(),
                        typedConfig.authoringWriter(),
                        typedConfig.templateApplier(),
                        typedConfig.templateExporter(),
                        typedConfig.activeModelSupplier(),
                        typedConfig.headlessChecker(),
                        typedConfig.autoDeformerCreator(),
                        typedConfig.autoYureApplier(),
                        typedConfig.animationResourceLifecycleEventsSupplier());
                applyBoundLifecycleEvents(current);
                typed = current;
            }
            return current;
        }
    }

    private VerifiedTypedEditorCommandOperations typedFileCommandOperations() {
        if (fileCommandResolver == null) {
            return null;
        }
        if (closed) {
            throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
        }
        VerifiedTypedEditorCommandOperations current = typedFileCommands;
        if (current != null) {
            return current;
        }
        synchronized (initLock) {
            if (closed) {
                throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
            }
            current = typedFileCommands;
            if (current == null) {
                current = new VerifiedTypedEditorCommandOperations(
                        fileCommandResolver,
                        typedConfig.editorModelResolver(),
                        VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                        null,
                        null,
                        null,
                        null,
                        null,
                        typedConfig.authoringWriter(),
                        typedConfig.templateApplier(),
                        typedConfig.templateExporter(),
                        typedConfig.activeModelSupplier(),
                        typedConfig.headlessChecker(),
                        typedConfig.autoDeformerCreator(),
                        typedConfig.autoYureApplier(),
                        typedConfig.animationResourceLifecycleEventsSupplier());
                applyBoundLifecycleEvents(current);
                typedFileCommands = current;
            }
            return current;
        }
    }

    private void applyBoundLifecycleEvents(final VerifiedTypedEditorCommandOperations operations) {
        final PsdTextureReplaceLifecycleEvents psdEvents = boundPsdLifecycleEvents;
        if (psdEvents != null) {
            operations.bindPsdTextureReplaceLifecycleEvents(psdEvents, boundPsdModelIdentitySupplier);
        }
        final MeshEditCommandLifecycle meshLifecycle = boundMeshEditLifecycle;
        if (meshLifecycle != null) {
            operations.bindMeshEditCommandLifecycle(meshLifecycle);
        }
    }

    /**
     * Binds the session-owned {@link PsdTextureReplaceLifecycleEvents} publisher for PSD re-import.
     *
     * @param events the session PSD texture replace lifecycle publisher
     */
    public void bindPsdTextureReplaceLifecycleEvents(final PsdTextureReplaceLifecycleEvents events) {
        bindPsdTextureReplaceLifecycleEvents(events, null);
    }

    /**
     * Binds the session-owned {@link PsdTextureReplaceLifecycleEvents} publisher and canonical
     * model-identity supplier for PSD re-import.
     *
     * @param events the session PSD texture replace lifecycle publisher
     * @param modelIdentitySupplier optional supplier returning the canonical {@code EditorModelGeneration} identity
     */
    public void bindPsdTextureReplaceLifecycleEvents(
            final PsdTextureReplaceLifecycleEvents events, final Supplier<String> modelIdentitySupplier) {
        Objects.requireNonNull(events, "events");
        synchronized (initLock) {
            this.boundPsdLifecycleEvents = events;
            this.boundPsdModelIdentitySupplier = modelIdentitySupplier;
            if (typed != null) {
                typed.bindPsdTextureReplaceLifecycleEvents(events, modelIdentitySupplier);
            }
            if (typedFileCommands != null) {
                typedFileCommands.bindPsdTextureReplaceLifecycleEvents(events, modelIdentitySupplier);
            }
        }
    }

    /**
     * Lifecycle interceptor for parameterized mesh-editing commands, decoupling
     * {@code adapter.cubism.command} from {@code adapter.cubism.mesh}.
     */
    @FunctionalInterface
    public interface MeshEditCommandLifecycle {

        /**
         * Executes {@code action} within the mesh-edit lifecycle for {@code operation}.
         *
         * @param operation the mesh-edit lifecycle operation
         * @param commandId the command identifier used when returning a rejected result
         * @param action the underlying command execution
         * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
         */
        EditorCommandResult execute(
                MeshEditLifecycleEvent.Operation operation, String commandId, Supplier<EditorCommandResult> action);
    }

    /**
     * Binds the session-owned {@link MeshEditCommandLifecycle} interceptor for parameterized mesh commands.
     *
     * @param lifecycle the session mesh-edit command lifecycle interceptor
     */
    public void bindMeshEditCommandLifecycle(final MeshEditCommandLifecycle lifecycle) {
        Objects.requireNonNull(lifecycle, "lifecycle");
        synchronized (initLock) {
            this.boundMeshEditLifecycle = lifecycle;
            if (typed != null) {
                typed.bindMeshEditCommandLifecycle(lifecycle);
            }
            if (typedFileCommands != null) {
                typedFileCommands.bindMeshEditCommandLifecycle(lifecycle);
            }
        }
    }

    @Override
    public EditorCommandResult execute(final EditorCommand command) {
        Objects.requireNonNull(command, "command");
        if (!supported.contains(command)) return result(command, EditorCommandResult.Status.UNSUPPORTED_VERSION);
        try {
            return onEdt(() -> invoke(command));
        } catch (RuntimeException exception) {
            return result(command, EditorCommandResult.Status.FAILED);
        }
    }

    @Override
    public Set<EditorCommand> available() {
        try {
            return onEdt(this::availableOnEdt);
        } catch (RuntimeException exception) {
            return Set.of();
        }
    }

    @Override
    public EditorCommandResult execute(final ResolvedEditorFileCommand command) {
        Objects.requireNonNull(command, "command");
        // File commands bind the dedicated file-command record, so a host without the top-menu
        // selectors still admits save and open.
        final VerifiedMemberResolver fileResolver = fileCommandResolver != null ? fileCommandResolver : resolver;
        if (fileResolver == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }
        if (!command.command().supports(fileResolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, command.commandId());
        }
        try {
            final VerifiedTypedEditorCommandOperations operations =
                    fileCommandResolver != null ? typedFileCommandOperations() : typedOperations();
            if (operations == null) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
            }
            if (command.command() == EditorFileCommand.REIMPORT_PSD) {
                // REIMPORT_PSD stages and parses potentially large PSDs on the calling worker thread
                // and brackets only host pre-checks, native mutation, and palette refreshes on the EDT.
                return operations.execute(command);
            }
            if (command.command() == EditorFileCommand.IMPORT_MOTION) {
                // IMPORT_MOTION reads, normalizes, and preflights up to MAX_MOTION_IMPORT_BYTES of
                // motion data on the calling worker thread; the operation itself brackets only the
                // scene pre-check and the native import on the EDT.
                return operations.execute(command);
            }
            if (command.command() == EditorFileCommand.EXPORT_MODEL_PART_PACKAGE
                    || command.command() == EditorFileCommand.IMPORT_MODEL_PART_PACKAGE) {
                // Part package export/import preflights file bounds, extension, and format build
                // version off the EDT, brackets only host model reads/snapshot creation (export) or
                // GroupUndo mutation and texture-input reset (import) on the EDT, and runs .cmp3
                // serialization/deserialization, compression, and disk I/O off the EDT.
                return operations.execute(command);
            }
            if (command.command() == EditorFileCommand.EXPORT_VIDEO) {
                final VerifiedEditorFileCommandOperations.VideoRenderStaging staging =
                        onEdt(() -> operations.renderVideoFramesOnEdt(command));
                if (staging.immediateResult() != null) {
                    return staging.immediateResult();
                }
                return operations.encodeRenderedVideoOffEdt(command, staging);
            }
            if (command.command() == EditorFileCommand.EXPORT_COLLECTED_ANIMATION) {
                return executeCollectedAnimation(
                        () -> operations.prepareCollectedAnimationOnEdt(command),
                        staging -> operations.exportCollectedAnimationOffEdt(command, staging));
            }
            return onEdt(() -> operations.execute(command));
        } catch (RuntimeException exception) {
            reportFailure(command.commandId(), exception);
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
        }
    }

    @Override
    public dev.turboism.sdk.cubism.model.PartPackageSummary inspectModelPartPackage(final Path sourceFile) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        final VerifiedMemberResolver fileResolver = fileCommandResolver != null ? fileCommandResolver : resolver;
        if (fileResolver == null) {
            throw new UnsupportedOperationException("Part package inspection is not available");
        }
        if (!EditorFileCommand.IMPORT_MODEL_PART_PACKAGE.supports(fileResolver.cubismVersion())) {
            throw new UnsupportedOperationException("Part package inspection is not supported on this Cubism version");
        }
        final VerifiedTypedEditorCommandOperations operations =
                fileCommandResolver != null ? typedFileCommandOperations() : typedOperations();
        if (operations == null) {
            throw new UnsupportedOperationException("Part package inspection is not available");
        }
        return operations.inspectModelPartPackage(sourceFile);
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest command) {
        return execute(command, null);
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest command, final Path resolvedFile) {
        Objects.requireNonNull(command, "command");
        if (resolver == null)
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        if (!command.command().supports(resolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, command.commandId());
        }
        try {
            final VerifiedTypedEditorCommandOperations operations = typedOperations();
            return onEdt(() -> operations.execute(command, resolvedFile));
        } catch (VerifiedTypedEditorCommandOperations.InvalidState invalidState) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId());
        } catch (RuntimeException exception) {
            reportFailure(command.commandId(), exception);
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
        }
    }

    @Override
    public EditorModelingStatisticsResult executeModelingStatistics(final EditorModelingStatisticsRequest request) {
        Objects.requireNonNull(request, "request");
        if (resolver == null) {
            return new EditorModelingStatisticsResult(
                    new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId()),
                    Optional.empty());
        }
        if (!request.command().supports(resolver.cubismVersion())) {
            return new EditorModelingStatisticsResult(
                    new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId()),
                    Optional.empty());
        }
        try {
            final VerifiedTypedEditorCommandOperations operations = typedOperations();
            return onEdt(() -> operations.executeModelingStatistics(request));
        } catch (VerifiedTypedEditorCommandOperations.InvalidState invalidState) {
            return new EditorModelingStatisticsResult(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId()),
                    Optional.empty());
        } catch (RuntimeException exception) {
            reportFailure(request.commandId(), exception);
            return new EditorModelingStatisticsResult(
                    new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId()), Optional.empty());
        }
    }

    @Override
    public EditorDeformerValidationResult executeDeformerValidation(final EditorValidateDeformerDialogRequest request) {
        Objects.requireNonNull(request, "request");
        if (resolver == null) {
            return new EditorDeformerValidationResult(
                    new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId()),
                    Optional.empty());
        }
        if (!request.command().supports(resolver.cubismVersion())) {
            return new EditorDeformerValidationResult(
                    new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId()),
                    Optional.empty());
        }
        try {
            final VerifiedTypedEditorCommandOperations operations = typedOperations();
            return onEdt(() -> operations.executeDeformerValidation(request));
        } catch (VerifiedTypedEditorCommandOperations.InvalidState invalidState) {
            return new EditorDeformerValidationResult(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId()),
                    Optional.empty());
        } catch (RuntimeException exception) {
            reportFailure(request.commandId(), exception);
            return new EditorDeformerValidationResult(
                    new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId()), Optional.empty());
        }
    }

    @Override
    public EditorParameterMappingValidationResult executeParameterMappingValidation(
            final EditorValidateParameterMappingDialogRequest request) {
        Objects.requireNonNull(request, "request");
        if (resolver == null) {
            return new EditorParameterMappingValidationResult(
                    new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId()),
                    Optional.empty());
        }
        if (!request.command().supports(resolver.cubismVersion())) {
            return new EditorParameterMappingValidationResult(
                    new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId()),
                    Optional.empty());
        }
        try {
            final VerifiedTypedEditorCommandOperations operations = typedOperations();
            return onEdt(() -> operations.executeParameterMappingValidation(request));
        } catch (VerifiedTypedEditorCommandOperations.InvalidState invalidState) {
            return new EditorParameterMappingValidationResult(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId()),
                    Optional.empty());
        } catch (RuntimeException exception) {
            reportFailure(request.commandId(), exception);
            return new EditorParameterMappingValidationResult(
                    new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId()), Optional.empty());
        }
    }

    @Override
    public EditorCommandResult executeCreateSceneFromSounds(
            final java.util.List<java.io.File> soundFiles, final java.util.Optional<String> targetModelName) {
        Objects.requireNonNull(soundFiles, "soundFiles");
        Objects.requireNonNull(targetModelName, "targetModelName");
        final String commandId =
                dev.turboism.sdk.cubism.command.EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS.id();
        final VerifiedMemberResolver fileResolver = fileCommandResolver != null ? fileCommandResolver : resolver;
        if (fileResolver == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        if (!dev.turboism.sdk.cubism.command.EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS.supports(
                fileResolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, commandId);
        }
        try {
            final VerifiedTypedEditorCommandOperations operations =
                    fileCommandResolver != null ? typedFileCommandOperations() : typedOperations();
            if (operations == null) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
            }
            return onEdt(() -> operations.executeCreateSceneFromSounds(soundFiles, targetModelName));
        } catch (RuntimeException exception) {
            reportFailure(commandId, exception);
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
    }

    private Set<EditorCommand> availableOnEdt() {
        if (resolver == null) return Set.of();
        final JMenuBar bar = menuBar();
        if (bar == null) return Set.of();
        final EnumSet<EditorCommand> result = EnumSet.noneOf(EditorCommand.class);
        for (EditorCommand command : supported) {
            final JMenuItem item = find(bar, NativeEditorCommandIds.id(command));
            if (item != null && item.isEnabled()) result.add(command);
        }
        return Set.copyOf(result);
    }

    private EditorCommandResult invoke(final EditorCommand command) {
        final JMenuBar bar = menuBar();
        if (bar == null) return result(command, EditorCommandResult.Status.UNAVAILABLE);
        final JMenuItem item = find(bar, NativeEditorCommandIds.id(command));
        if (item == null) return result(command, EditorCommandResult.Status.UNAVAILABLE);
        if (!item.isEnabled()) return result(command, EditorCommandResult.Status.INVALID_STATE);
        item.doClick(0);
        return result(command, EditorCommandResult.Status.EXECUTED);
    }

    private JMenuBar menuBar() {
        final VerifiedCommandCallSites sites = requireCallSites();
        final Object app = sites.appControllerInstanceStatic3().invokeStatic();
        final Object mainFrame = sites.appControllerMainFrame().invoke(app);
        if (mainFrame == null) return null;
        final Object window = sites.mainFrameWindow().invoke(mainFrame);
        if (window == null) return null;
        final Object value = sites.windowMenuBar().invoke(window);
        final Object swing = value == null ? null : sites.menuBarSwing().invoke(value);
        return swing instanceof JMenuBar bar ? bar : null;
    }

    private static JMenuItem find(final JMenuBar bar, final String nativeId) {
        for (int index = 0; index < bar.getMenuCount(); index++) {
            final JMenuItem found = find(bar.getMenu(index), nativeId);
            if (found != null) return found;
        }
        return null;
    }

    private static JMenuItem find(final JMenuItem item, final String nativeId) {
        if (item == null) return null;
        if (nativeId.equals(item.getActionCommand())) return item;
        if (item instanceof JMenu menu) {
            for (Component child : menu.getMenuComponents()) {
                if (child instanceof JMenuItem menuItem) {
                    final JMenuItem found = find(menuItem, nativeId);
                    if (found != null) return found;
                }
            }
        }
        return null;
    }

    private static EditorCommandResult result(final EditorCommand command, final EditorCommandResult.Status status) {
        return new EditorCommandResult(status, command.id());
    }

    /**
     * The sanitized {@code FAILED} result carries no detail by design; the root cause is still
     * reported to {@code System.err} so host-validation evidence (cubism-console.txt) keeps it.
     */
    private static void reportFailure(final String commandId, final RuntimeException exception) {
        System.err.println("TURBOISM_EDITOR_COMMAND_FAILED command=" + commandId
                + " cause=" + exception.getClass().getName()
                + " message=" + exception.getMessage());
    }

    EditorCommandResult executeCollectedAnimation(
            final Operation<CollectedAnimationExporter.CollectedAnimationStaging> prepareOnEdt,
            final java.util.function.Function<CollectedAnimationExporter.CollectedAnimationStaging, EditorCommandResult>
                    exportOffEdt) {
        final CollectedAnimationExporter.CollectedAnimationStaging staging = onEdt(prepareOnEdt);
        if (staging.immediateResult() != null) {
            return staging.immediateResult();
        }
        return exportOffEdt.apply(staging);
    }

    private static <T> T onEdt(final Operation<T> operation) {
        return EdtDispatch.call("editor command EDT operation", operation::run);
    }

    @FunctionalInterface
    interface Operation<T> {
        T run();
    }

    @Override
    public void close() {
        final VerifiedCommandCallSites currentCallSites;
        final VerifiedTypedEditorCommandOperations currentTyped;
        final VerifiedTypedEditorCommandOperations currentTypedFileCommands;
        synchronized (initLock) {
            closed = true;
            currentCallSites = callSites;
            callSites = null;
            currentTyped = typed;
            typed = null;
            currentTypedFileCommands = typedFileCommands;
            typedFileCommands = null;
            boundPsdLifecycleEvents = null;
            boundPsdModelIdentitySupplier = null;
            boundMeshEditLifecycle = null;
        }
        RuntimeException first = null;
        if (currentCallSites != null) {
            try {
                currentCallSites.close();
            } catch (RuntimeException failure) {
                first = failure;
            }
        }
        if (currentTyped != null) {
            try {
                currentTyped.close();
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        if (currentTypedFileCommands != null) {
            try {
                currentTypedFileCommands.close();
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        if (first != null) {
            throw first;
        }
    }
}
