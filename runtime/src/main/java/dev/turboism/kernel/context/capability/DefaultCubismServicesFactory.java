package dev.turboism.kernel.context.capability;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.CubismReadPermissionGate;
import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.backup.AutoBackupAdapter;
import dev.turboism.adapter.cubism.backup.AutoBackupCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.physics.PhysicsEditorCoordinator;
import dev.turboism.adapter.cubism.service.clipmask.CubismClipMaskServiceImpl;
import dev.turboism.adapter.cubism.service.query.ModelHierarchyQueryServiceImpl;
import dev.turboism.adapter.cubism.service.query.SelectionQueryServiceImpl;
import dev.turboism.adapter.cubism.service.read.CubismReadCapabilityServiceImpl;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.adapter.host.PluginScopedCubismModelAccess;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.psd.RuntimePsdExportService;
import dev.turboism.psd.RuntimePsdReplaceService;
import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.ui.appearance.control.PaletteAppearanceCoordinator;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Default factory assembling core Cubism SDK capability services for a plugin context.
 */
public final class DefaultCubismServicesFactory {

    private static final CubismModelAccess UNAVAILABLE_MODEL_ACCESS = CubismModelAccess.unavailable();

    private static final CoreRuntimeInfo UNAVAILABLE_CORE_RUNTIME = CoreRuntimeInfo.unavailable();

    private final RuntimeHostAdapters hostAdapters;
    private final java.util.function.Supplier<java.util.Optional<String>> cubismEditorVersion;
    private final java.util.function.Supplier<java.util.Set<String>> admittedCubismCapabilities;
    private final java.util.function.Supplier<java.util.Optional<String>> admittedCubismGeneration;
    private final CubismModelAccess modelAccess;
    private final HostSnapshotSource appearanceSource;
    private final CoreRuntimeInfo coreRuntimeInfo;
    private final ParameterLifecycleCoordinator parameterLifecycle;
    private final PartLifecycleCoordinator partLifecycle;
    private final EditorObjectLifecycleCoordinator editorObjectLifecycle;
    private final dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents;
    private final dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
            animationParameterBookmarkLifecycleEvents;
    private final PhysicsEditorCoordinator physicsEditorCoordinator;
    private final CubismHistory history;
    private final PaletteAppearanceCoordinator paletteAppearanceCoordinator;
    private final TextureAtlasLayoutCoordinator textureAtlasLayouts;
    private final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator
            textureAtlasNativeInvocations;
    private final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi textureAtlasEditorUi;
    private final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession textureAtlasEditorSession;
    private final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry
            textureAtlasAlgorithms;
    private final dev.turboism.adapter.cubism.command.EditorCommandAdapter editorCommands;
    private final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink;
    private final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste;
    private final dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush;
    private final dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService tempSnapshots;
    private final dev.turboism.adapter.cubism.command.EditorFileCommandResolver editorFiles;
    private final AutoBackupAdapter autoBackup;
    private final java.util.function.Supplier<
                    java.util.Optional<dev.turboism.mapping.verification.resolver.VerifiedMemberResolver>>
            editorModelResolver;

    private DefaultCubismServicesFactory(final Builder builder) {
        this.hostAdapters = builder.hostAdapters;
        this.cubismEditorVersion = builder.cubismEditorVersion;
        this.admittedCubismCapabilities = builder.admittedCubismCapabilities;
        this.admittedCubismGeneration = builder.admittedCubismGeneration;
        this.modelAccess = builder.modelAccess;
        this.appearanceSource = builder.appearanceSource != null
                ? builder.appearanceSource
                : PluginScopedCubismModelAccess.appearanceSource(
                        builder.hostAdapters.projectWorkspace(), UNAVAILABLE_MODEL_ACCESS);
        this.coreRuntimeInfo = builder.coreRuntimeInfo;
        this.parameterLifecycle = builder.parameterLifecycle;
        this.partLifecycle = builder.partLifecycle;
        this.editorObjectLifecycle = builder.editorObjectLifecycle;
        this.modelObjectLifecycleEvents = builder.modelObjectLifecycleEvents;
        this.animationParameterBookmarkLifecycleEvents = builder.animationParameterBookmarkLifecycleEvents;
        this.physicsEditorCoordinator = builder.physicsEditorCoordinator;
        this.paletteAppearanceCoordinator = builder.paletteAppearanceCoordinator;
        this.textureAtlasLayouts = builder.textureAtlasLayouts;
        this.textureAtlasNativeInvocations = builder.textureAtlasNativeInvocations;
        this.textureAtlasEditorUi = builder.textureAtlasEditorUi;
        this.textureAtlasEditorSession = builder.textureAtlasEditorSession;
        this.textureAtlasAlgorithms = builder.textureAtlasAlgorithms;
        this.editorCommands = builder.editorCommands;
        this.externalAppLink = builder.externalAppLink;
        this.shapeCopyPaste = builder.shapeCopyPaste;
        this.deformBrush = builder.deformBrush;
        this.tempSnapshots = builder.tempSnapshots;
        this.editorFiles = builder.editorFiles;
        this.autoBackup = builder.autoBackup;
        this.history = builder.history;
        this.editorModelResolver = builder.editorModelResolver;
    }

    /**
     * Creates a new builder backed by the given host adapters.
     *
     * @param hostAdapters runtime host adapters
     * @return new factory builder
     */
    public static Builder builder(final RuntimeHostAdapters hostAdapters) {
        return new Builder(hostAdapters);
    }

    /**
     * Creates a new safe-mode builder backed by inert host adapters.
     *
     * @return new safe-mode factory builder
     */
    public static Builder safeMode() {
        return new Builder(RuntimeHostAdapters.safeMode());
    }

    /**
     * Builds a factory configured from a live {@link dev.turboism.adapter.host.RuntimeHostAdapterAccess}.
     *
     * @param hostAccess verified host adapter access
     * @param userFiles optional user file access service
     * @return configured factory
     */
    public static DefaultCubismServicesFactory fromHostAccess(
            final dev.turboism.adapter.host.RuntimeHostAdapterAccess hostAccess,
            final dev.turboism.sdk.ui.UserFileAccessService userFiles) {
        final dev.turboism.adapter.host.RuntimeHostAdapterAccess checkedHostAccess =
                java.util.Objects.requireNonNull(hostAccess, "hostAccess");
        return builder(checkedHostAccess.adapters())
                .cubismEditorVersion(checkedHostAccess::cubismEditorVersion)
                .admittedCubismCapabilities(checkedHostAccess::admittedCubismCapabilities)
                .admittedCubismGeneration(checkedHostAccess::admittedCubismGeneration)
                .modelAccess(checkedHostAccess.modelAccess())
                .coreRuntimeInfo(checkedHostAccess.coreRuntimeInfo())
                .parameterLifecycle(checkedHostAccess.parameterLifecycle())
                .partLifecycle(checkedHostAccess.partLifecycle())
                .editorObjectLifecycle(checkedHostAccess.editorObjectLifecycle())
                .modelObjectLifecycleEvents(checkedHostAccess.modelObjectLifecycleEvents())
                .animationParameterBookmarkLifecycleEvents(
                        checkedHostAccess.animationParameterBookmarkLifecycleEvents())
                .physicsEditorCoordinator(checkedHostAccess.physicsEditorCoordinator())
                .appearanceSource(checkedHostAccess.modelAppearanceSource())
                .paletteAppearanceCoordinator(checkedHostAccess.paletteAppearanceCoordinator())
                .textureAtlasLayouts(checkedHostAccess.textureAtlasLayouts())
                .textureAtlasNativeInvocations(checkedHostAccess.textureAtlasNativeInvocations())
                .textureAtlasEditorUi(checkedHostAccess.textureAtlasEditorUi())
                .textureAtlasEditorSession(checkedHostAccess.textureAtlasEditorSession())
                .textureAtlasAlgorithms(checkedHostAccess.textureAtlasAlgorithms())
                .editorCommands(checkedHostAccess.editorCommands())
                .externalAppLink(checkedHostAccess.externalAppLink())
                .shapeCopyPaste(checkedHostAccess.shapeCopyPaste())
                .deformBrush(checkedHostAccess.deformBrush())
                .tempSnapshots(checkedHostAccess.tempSnapshots())
                .editorFiles(
                        userFiles instanceof dev.turboism.adapter.cubism.command.EditorFileCommandResolver resolver
                                ? resolver
                                : dev.turboism.adapter.cubism.command.EditorFileCommandResolver.unavailable())
                .autoBackup(checkedHostAccess.adapters().autoBackup())
                .history(checkedHostAccess.history())
                .editorModelResolver(checkedHostAccess::editorModelResolverOptional)
                .build();
    }

    /** Fluent builder for {@link DefaultCubismServicesFactory}. */
    public static final class Builder {

        private final RuntimeHostAdapters hostAdapters;
        private java.util.function.Supplier<java.util.Optional<String>> cubismEditorVersion = java.util.Optional::empty;
        private java.util.function.Supplier<java.util.Set<String>> admittedCubismCapabilities = java.util.Set::of;
        private java.util.function.Supplier<java.util.Optional<String>> admittedCubismGeneration =
                java.util.Optional::empty;
        private CubismModelAccess modelAccess = UNAVAILABLE_MODEL_ACCESS;
        private HostSnapshotSource appearanceSource;
        private CoreRuntimeInfo coreRuntimeInfo = UNAVAILABLE_CORE_RUNTIME;
        private ParameterLifecycleCoordinator parameterLifecycle = new ParameterLifecycleCoordinator();
        private PartLifecycleCoordinator partLifecycle = new PartLifecycleCoordinator();
        private EditorObjectLifecycleCoordinator editorObjectLifecycle = new EditorObjectLifecycleCoordinator();
        private dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents =
                new dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents();
        private dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
                animationParameterBookmarkLifecycleEvents =
                        new dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents();
        private PhysicsEditorCoordinator physicsEditorCoordinator = new PhysicsEditorCoordinator();
        private PaletteAppearanceCoordinator paletteAppearanceCoordinator = new PaletteAppearanceCoordinator();
        private TextureAtlasLayoutCoordinator textureAtlasLayouts = new TextureAtlasLayoutCoordinator();
        private dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator
                textureAtlasNativeInvocations =
                        new dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator();
        private dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi textureAtlasEditorUi =
                new dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi();
        private dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession textureAtlasEditorSession =
                dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession.unavailable();
        private dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry
                textureAtlasAlgorithms =
                        new dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry();
        private dev.turboism.adapter.cubism.command.EditorCommandAdapter editorCommands =
                dev.turboism.adapter.cubism.command.EditorCommandAdapter.unavailable();
        private dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink =
                dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService.unavailable();
        private dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste =
                dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.unavailable();
        private dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush =
                dev.turboism.sdk.cubism.deformbrush.DeformBrushService.unavailable();
        private dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService tempSnapshots =
                dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService.unavailable();
        private dev.turboism.adapter.cubism.command.EditorFileCommandResolver editorFiles =
                dev.turboism.adapter.cubism.command.EditorFileCommandResolver.unavailable();
        private AutoBackupAdapter autoBackup;
        private CubismHistory history = CubismHistory.unavailable();
        private java.util.function.Supplier<
                        java.util.Optional<dev.turboism.mapping.verification.resolver.VerifiedMemberResolver>>
                editorModelResolver = java.util.Optional::empty;

        private Builder(final RuntimeHostAdapters hostAdapters) {
            this.hostAdapters = java.util.Objects.requireNonNull(hostAdapters, "hostAdapters");
            this.autoBackup = java.util.Objects.requireNonNull(hostAdapters.autoBackup(), "autoBackup");
        }

        /**
         * Configures {@code cubismEditorVersion}.
         *
         * @param cubismEditorVersion configured value
         * @return this builder
         */
        public Builder cubismEditorVersion(
                final java.util.function.Supplier<java.util.Optional<String>> cubismEditorVersion) {
            this.cubismEditorVersion = java.util.Objects.requireNonNull(cubismEditorVersion, "cubismEditorVersion");
            return this;
        }

        /**
         * Configures {@code editorModelResolver}.
         *
         * @param editorModelResolver configured value
         * @return this builder
         */
        public Builder editorModelResolver(
                final java.util.function.Supplier<
                                java.util.Optional<dev.turboism.mapping.verification.resolver.VerifiedMemberResolver>>
                        editorModelResolver) {
            this.editorModelResolver = java.util.Objects.requireNonNull(editorModelResolver, "editorModelResolver");
            return this;
        }

        /**
         * Configures {@code admittedCubismCapabilities}.
         *
         * @param admittedCubismCapabilities configured value
         * @return this builder
         */
        public Builder admittedCubismCapabilities(
                final java.util.function.Supplier<java.util.Set<String>> admittedCubismCapabilities) {
            this.admittedCubismCapabilities =
                    java.util.Objects.requireNonNull(admittedCubismCapabilities, "admittedCubismCapabilities");
            return this;
        }

        /**
         * Configures {@code admittedCubismGeneration}.
         *
         * @param admittedCubismGeneration configured value
         * @return this builder
         */
        public Builder admittedCubismGeneration(
                final java.util.function.Supplier<java.util.Optional<String>> admittedCubismGeneration) {
            this.admittedCubismGeneration =
                    java.util.Objects.requireNonNull(admittedCubismGeneration, "admittedCubismGeneration");
            return this;
        }

        /**
         * Configures {@code modelAccess}.
         *
         * @param modelAccess configured value
         * @return this builder
         */
        public Builder modelAccess(final CubismModelAccess modelAccess) {
            this.modelAccess = java.util.Objects.requireNonNull(modelAccess, "modelAccess");
            return this;
        }

        /**
         * Configures {@code appearanceSource}.
         *
         * @param appearanceSource configured value
         * @return this builder
         */
        public Builder appearanceSource(final HostSnapshotSource appearanceSource) {
            this.appearanceSource = java.util.Objects.requireNonNull(appearanceSource, "appearanceSource");
            return this;
        }

        /**
         * Configures {@code coreRuntimeInfo}.
         *
         * @param coreRuntimeInfo configured value
         * @return this builder
         */
        public Builder coreRuntimeInfo(final CoreRuntimeInfo coreRuntimeInfo) {
            this.coreRuntimeInfo = java.util.Objects.requireNonNull(coreRuntimeInfo, "coreRuntimeInfo");
            return this;
        }

        /**
         * Configures {@code parameterLifecycle}.
         *
         * @param parameterLifecycle configured value
         * @return this builder
         */
        public Builder parameterLifecycle(final ParameterLifecycleCoordinator parameterLifecycle) {
            this.parameterLifecycle = java.util.Objects.requireNonNull(parameterLifecycle, "parameterLifecycle");
            return this;
        }

        /**
         * Configures {@code partLifecycle}.
         *
         * @param partLifecycle configured value
         * @return this builder
         */
        public Builder partLifecycle(final PartLifecycleCoordinator partLifecycle) {
            this.partLifecycle = java.util.Objects.requireNonNull(partLifecycle, "partLifecycle");
            return this;
        }

        /**
         * Configures {@code editorObjectLifecycle}.
         *
         * @param editorObjectLifecycle configured value
         * @return this builder
         */
        public Builder editorObjectLifecycle(final EditorObjectLifecycleCoordinator editorObjectLifecycle) {
            this.editorObjectLifecycle =
                    java.util.Objects.requireNonNull(editorObjectLifecycle, "editorObjectLifecycle");
            return this;
        }

        /**
         * Configures {@code modelObjectLifecycleEvents}.
         *
         * @param modelObjectLifecycleEvents configured value
         * @return this builder
         */
        public Builder modelObjectLifecycleEvents(
                final dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents modelObjectLifecycleEvents) {
            this.modelObjectLifecycleEvents =
                    java.util.Objects.requireNonNull(modelObjectLifecycleEvents, "modelObjectLifecycleEvents");
            return this;
        }

        /**
         * Configures {@code animationParameterBookmarkLifecycleEvents}.
         *
         * @param animationParameterBookmarkLifecycleEvents configured value
         * @return this builder
         */
        public Builder animationParameterBookmarkLifecycleEvents(
                final dev.turboism.adapter.cubism.editor.timeline.AnimationParameterBookmarkLifecycleEvents
                        animationParameterBookmarkLifecycleEvents) {
            this.animationParameterBookmarkLifecycleEvents = java.util.Objects.requireNonNull(
                    animationParameterBookmarkLifecycleEvents, "animationParameterBookmarkLifecycleEvents");
            return this;
        }

        /**
         * Configures {@code physicsEditorCoordinator}.
         *
         * @param physicsEditorCoordinator configured value
         * @return this builder
         */
        public Builder physicsEditorCoordinator(final PhysicsEditorCoordinator physicsEditorCoordinator) {
            this.physicsEditorCoordinator =
                    java.util.Objects.requireNonNull(physicsEditorCoordinator, "physicsEditorCoordinator");
            return this;
        }

        /**
         * Configures {@code paletteAppearanceCoordinator}.
         *
         * @param paletteAppearanceCoordinator configured value
         * @return this builder
         */
        public Builder paletteAppearanceCoordinator(final PaletteAppearanceCoordinator paletteAppearanceCoordinator) {
            this.paletteAppearanceCoordinator =
                    java.util.Objects.requireNonNull(paletteAppearanceCoordinator, "paletteAppearanceCoordinator");
            return this;
        }

        /**
         * Configures {@code textureAtlasLayouts}.
         *
         * @param textureAtlasLayouts configured value
         * @return this builder
         */
        public Builder textureAtlasLayouts(final TextureAtlasLayoutCoordinator textureAtlasLayouts) {
            this.textureAtlasLayouts = java.util.Objects.requireNonNull(textureAtlasLayouts, "textureAtlasLayouts");
            return this;
        }

        /**
         * Configures {@code textureAtlasNativeInvocations}.
         *
         * @param textureAtlasNativeInvocations configured value
         * @return this builder
         */
        public Builder textureAtlasNativeInvocations(
                final dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinator
                        textureAtlasNativeInvocations) {
            this.textureAtlasNativeInvocations =
                    java.util.Objects.requireNonNull(textureAtlasNativeInvocations, "textureAtlasNativeInvocations");
            return this;
        }

        /**
         * Configures {@code textureAtlasEditorUi}.
         *
         * @param textureAtlasEditorUi configured value
         * @return this builder
         */
        public Builder textureAtlasEditorUi(
                final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi textureAtlasEditorUi) {
            this.textureAtlasEditorUi = java.util.Objects.requireNonNull(textureAtlasEditorUi, "textureAtlasEditorUi");
            return this;
        }

        /**
         * Configures {@code textureAtlasEditorSession}.
         *
         * @param textureAtlasEditorSession configured value
         * @return this builder
         */
        public Builder textureAtlasEditorSession(
                final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorSession
                        textureAtlasEditorSession) {
            this.textureAtlasEditorSession =
                    java.util.Objects.requireNonNull(textureAtlasEditorSession, "textureAtlasEditorSession");
            return this;
        }

        /**
         * Configures {@code textureAtlasAlgorithms}.
         *
         * @param textureAtlasAlgorithms configured value
         * @return this builder
         */
        public Builder textureAtlasAlgorithms(
                final dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasLayoutAlgorithmRegistry
                        textureAtlasAlgorithms) {
            this.textureAtlasAlgorithms =
                    java.util.Objects.requireNonNull(textureAtlasAlgorithms, "textureAtlasAlgorithms");
            return this;
        }

        /**
         * Configures {@code editorCommands}.
         *
         * @param editorCommands configured value
         * @return this builder
         */
        public Builder editorCommands(final dev.turboism.adapter.cubism.command.EditorCommandAdapter editorCommands) {
            this.editorCommands = java.util.Objects.requireNonNull(editorCommands, "editorCommands");
            return this;
        }

        /**
         * Configures {@code externalAppLink}.
         *
         * @param externalAppLink configured value
         * @return this builder
         */
        public Builder externalAppLink(
                final dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService externalAppLink) {
            this.externalAppLink = java.util.Objects.requireNonNull(externalAppLink, "externalAppLink");
            return this;
        }

        /**
         * Configures {@code shapeCopyPaste}.
         *
         * @param shapeCopyPaste configured value
         * @return this builder
         */
        public Builder shapeCopyPaste(
                final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService shapeCopyPaste) {
            this.shapeCopyPaste = java.util.Objects.requireNonNull(shapeCopyPaste, "shapeCopyPaste");
            return this;
        }

        /**
         * Configures {@code deformBrush}.
         *
         * @param deformBrush configured value
         * @return this builder
         */
        public Builder deformBrush(final dev.turboism.sdk.cubism.deformbrush.DeformBrushService deformBrush) {
            this.deformBrush = java.util.Objects.requireNonNull(deformBrush, "deformBrush");
            return this;
        }

        /**
         * Configures {@code tempSnapshots}.
         *
         * @param tempSnapshots configured value
         * @return this builder
         */
        public Builder tempSnapshots(
                final dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService tempSnapshots) {
            this.tempSnapshots = java.util.Objects.requireNonNull(tempSnapshots, "tempSnapshots");
            return this;
        }

        /**
         * Configures {@code editorFiles}.
         *
         * @param editorFiles configured value
         * @return this builder
         */
        public Builder editorFiles(final dev.turboism.adapter.cubism.command.EditorFileCommandResolver editorFiles) {
            this.editorFiles = java.util.Objects.requireNonNull(editorFiles, "editorFiles");
            return this;
        }

        /**
         * Configures {@code autoBackup}.
         *
         * @param autoBackup configured value
         * @return this builder
         */
        public Builder autoBackup(final AutoBackupAdapter autoBackup) {
            this.autoBackup = java.util.Objects.requireNonNull(autoBackup, "autoBackup");
            return this;
        }

        /**
         * Configures {@code history}.
         *
         * @param history configured value
         * @return this builder
         */
        public Builder history(final CubismHistory history) {
            this.history = java.util.Objects.requireNonNull(history, "history");
            return this;
        }

        /**
         * Builds the configured {@link DefaultCubismServicesFactory}.
         *
         * @return assembled factory
         */
        public DefaultCubismServicesFactory build() {
            return new DefaultCubismServicesFactory(this);
        }
    }

    /**
     * Returns the supplier for the resolved Cubism Editor version.
     *
     * @return editor version supplier
     */
    public java.util.function.Supplier<java.util.Optional<String>> cubismEditorVersion() {
        return cubismEditorVersion;
    }

    /**
     * Returns the supplier for admitted Cubism capability identifiers.
     *
     * @return admitted capabilities supplier
     */
    public java.util.function.Supplier<java.util.Set<String>> admittedCubismCapabilities() {
        return admittedCubismCapabilities;
    }

    /**
     * Returns the supplier for the admitted Cubism generation identifier.
     *
     * @return admitted generation supplier
     */
    public java.util.function.Supplier<java.util.Optional<String>> admittedCubismGeneration() {
        return admittedCubismGeneration;
    }

    /**
     * Wiring seam for tests: the adapter this factory forwards to the backup coordinator.
     *
     * @return configured auto-backup adapter
     */
    public AutoBackupAdapter autoBackupAdapter() {
        return autoBackup;
    }

    /**
     * Assembles the core Cubism SDK service bundle for one plugin context.
     *
     * @param dependencies plugin capability inputs
     * @param pluginTasks optional plugin task scheduler
     * @param generationAdmission supplier reporting whether the owning generation is still admitted
     * @param boundaryProxy shared SDK boundary service gateway
     * @param hostSurfaces factory for plugin-scoped host table and panel surface services
     * @return unintercepted bundle of assembled Cubism services
     */
    @SuppressWarnings("deprecation") // Retains deprecated PhysicsEditorService wiring for plugin compatibility
    public CubismServicesBundle create(
            final CapabilityBundleInputs dependencies,
            final dev.turboism.task.RuntimePluginTaskScheduler pluginTasks,
            final java.util.function.BooleanSupplier generationAdmission,
            final BoundaryServiceGateway boundaryProxy,
            final HostSurfaceServiceFactory hostSurfaces) {
        final BoundaryServiceGateway effectiveBoundaryProxy =
                java.util.Objects.requireNonNull(boundaryProxy, "boundaryProxy");
        final HostSurfaceServiceFactory effectiveHostSurfaces =
                java.util.Objects.requireNonNull(hostSurfaces, "hostSurfaces");
        final java.util.function.BooleanSupplier checkedGenerationAdmission =
                java.util.Objects.requireNonNull(generationAdmission, "generationAdmission");
        final CubismPermissionGate permissionGate = new CubismPermissionGate(
                dependencies.descriptor().id(),
                dependencies.permissions(),
                dependencies.cubismAuditSink(),
                dependencies.clock());
        final PermissionChecker permissionChecker = PermissionChecker.from(permissionGate);
        final AtomicBoolean scopeClosed = new AtomicBoolean(false);
        dependencies.disposableScope().register(() -> scopeClosed.set(true));
        final java.util.function.BooleanSupplier activeScope = () -> !scopeClosed.get()
                && !dependencies.disposableScope().isSealed()
                && checkedGenerationAdmission.getAsBoolean();
        final dev.turboism.core.event.PluginEventOwnerKey pluginEventOwner =
                dependencies.eventBus() instanceof dev.turboism.core.event.PluginEventBus pluginEventBus
                        ? pluginEventBus.owner()
                        : dependencies
                                .eventBroker()
                                .pluginOwner(dependencies.descriptor().id());
        final ModelAccessCapabilityResolver.ResolvedCapabilities capabilities = ModelAccessCapabilityResolver.resolve(
                modelAccess,
                dependencies.descriptor().id(),
                pluginEventOwner,
                dependencies.disposableScope(),
                () -> activeDocumentId(hostAdapters.projectWorkspace()));
        final CubismModelAccess pluginModelAccess = PluginScopedCubismModelAccess.bind(
                modelAccess,
                dependencies.disposableScope(),
                dependencies.descriptor().id(),
                permissionChecker,
                appearanceSource,
                paletteAppearanceCoordinator,
                capabilities.labelColorAuthoring());
        final RuntimePsdExportService psdExportService;
        if (pluginTasks == null) {
            psdExportService = null;
        } else {
            psdExportService = new RuntimePsdExportService(
                    dependencies.descriptor().id(),
                    permissionChecker,
                    activeScope,
                    pluginTasks,
                    psdExportLifecycle(editorObjectLifecycle.exportLifecycle(), hostAdapters.projectWorkspace()),
                    dependencies.eventBroker(),
                    pluginEventOwner);
            dependencies.disposableScope().register(psdExportService);
        }
        final RuntimePsdReplaceService psdReplaceService;
        if (psdExportService == null || pluginTasks == null) {
            psdReplaceService = null;
        } else {
            // Shares the export service's registry so only handles issued here can be replaced.
            psdReplaceService = new RuntimePsdReplaceService(
                    dependencies.descriptor().id(), permissionChecker, activeScope, pluginTasks, psdExportService);
            dependencies.disposableScope().register(psdReplaceService);
        }
        final java.util.function.Supplier<
                        dev.turboism.adapter.cubism.command.RuntimeEditorCommandService.ExportIdentity>
                activeIdentitySupplier = () -> activeExportIdentity(hostAdapters.projectWorkspace());
        final dev.turboism.adapter.cubism.command.RuntimeEditorCommandService editorCommandService =
                new dev.turboism.adapter.cubism.command.RuntimeEditorCommandService(
                        editorCommands,
                        permissionGate,
                        editorFiles,
                        () -> !scopeClosed.get(),
                        editorObjectLifecycle.semantic(),
                        editorObjectLifecycle.exportLifecycle(),
                        editorObjectLifecycle.importLifecycle(),
                        activeIdentitySupplier);
        final dev.turboism.sdk.cubism.model.PartPackageService partPackageService =
                new dev.turboism.adapter.cubism.command.RuntimePartPackageService(
                        editorCommandService,
                        editorCommands,
                        editorFiles,
                        permissionGate,
                        () -> !scopeClosed.get(),
                        editorObjectLifecycle.importLifecycle(),
                        activeIdentitySupplier);
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(dependencies.hostSnapshotSource(), permissionGate)
                .modelAccess(pluginModelAccess)
                .coreRuntime(coreRuntimeInfo)
                .parameterLifecycle(parameterLifecycle)
                .partLifecycle(partLifecycle)
                .textureAtlasLayouts(textureAtlasLayouts)
                .nativeInvocations(textureAtlasNativeInvocations)
                .editorObjectLifecycle(editorObjectLifecycle)
                .activeScope(() -> !scopeClosed.get())
                .textureAtlasEditorUi(textureAtlasEditorUi)
                .textureAtlasEditorSession(textureAtlasEditorSession)
                .textureAtlasAlgorithms(textureAtlasAlgorithms)
                .history(history)
                .authoringTransactions(capabilities.authoringTransactions())
                .psdExportService(psdExportService)
                .psdReplaceService(psdReplaceService)
                .pluginScope(dependencies.disposableScope())
                .pluginEventOwner(pluginEventOwner)
                .pluginSealed(dependencies.disposableScope()::isSealed)
                .editSessions(capabilities.editSessions())
                .warpMirror(capabilities.warpMirror())
                .skinningService(capabilities.skinningService())
                .modelTemplateService(capabilities.modelTemplateService())
                .deformPathService(capabilities.deformPathService())
                .partPackageService(partPackageService)
                .externalAppLink(externalAppLink)
                .shapeCopyPaste(shapeCopyPaste)
                .deformBrush(deformBrush)
                .tempSnapshots(tempSnapshots)
                .editorBridgeServices(dev.turboism.adapter.cubism.editor.NativeCubismEditorBridgePort.forSession(
                        animationParameterBookmarkLifecycleEvents))
                .build();
        final CubismReadCapabilityServiceImpl readCapabilityService = new CubismReadCapabilityServiceImpl(
                facade,
                dependencies.m12ReadSnapshotSource(),
                hostAdapters.themeStatus(),
                hostAdapters.renderStatus(),
                hostAdapters.projectWorkspace(),
                hostAdapters.clipMaskRead(),
                dependencies.descriptor().id(),
                CubismReadPermissionGate.from(permissionGate),
                () -> !scopeClosed.get());
        final AutoBackupCoordinator backupCoordinator = new AutoBackupCoordinator(
                autoBackup,
                dependencies.eventBroker(),
                dependencies.clock(),
                AutoBackupCoordinator.DEFAULT_POLL_TIMEOUT_MILLIS,
                reason -> dependencies.logger().warn("auto-backup " + reason),
                pluginTasks,
                permissionChecker);
        dependencies.disposableScope().register(backupCoordinator::close);
        final boolean hasModelWritePermission = dependencies.permissions().stream()
                .anyMatch(permission -> CubismFacadeImpl.MODEL_WRITE_PERMISSION.equals(permission.id()));
        if (hasModelWritePermission) {
            final java.util.function.BooleanSupplier scopeLive = () -> !scopeClosed.get();
            final Class<dev.turboism.sdk.cubism.physics.PhysicsEditorService> physicsApi =
                    dev.turboism.sdk.cubism.physics.PhysicsEditorService.class;
            effectiveBoundaryProxy.registerServiceGate(
                    physicsApi,
                    permissionChecker,
                    dependencies.disposableScope(),
                    scopeLive,
                    ServiceGateInstaller.rowsFor(physicsApi));
            effectiveBoundaryProxy.registerServiceGate(
                    dev.turboism.sdk.ui.table.HostTableSurfaceService.class,
                    permissionChecker,
                    dependencies.disposableScope(),
                    scopeLive,
                    ServiceGateInstaller.rowsFor(dev.turboism.sdk.ui.table.HostTableSurfaceService.class));
            effectiveBoundaryProxy.registerServiceGate(
                    dev.turboism.sdk.ui.surface.HostPanelSurfaceService.class,
                    permissionChecker,
                    dependencies.disposableScope(),
                    scopeLive,
                    ServiceGateInstaller.rowsFor(dev.turboism.sdk.ui.surface.HostPanelSurfaceService.class));
        }
        final SelectionQueryServiceImpl selectionQueryService = new SelectionQueryServiceImpl(
                facade,
                permissionGate,
                dependencies.eventBroker(),
                dependencies
                        .eventBroker()
                        .observationBaseline(dev.turboism.adapter.cubism.workspace.SelectionObservation.class),
                dependencies.hostSnapshotSource());
        return new CubismServicesBundle(
                facade,
                selectionQueryService,
                new ModelHierarchyQueryServiceImpl(facade, permissionGate),
                readCapabilityService,
                new dev.turboism.adapter.cubism.model.RuntimeModelObjectService(
                        pluginModelAccess,
                        permissionChecker,
                        () -> !scopeClosed.get(),
                        modelObjectLifecycleEvents,
                        () -> captureModelObjectStateToken(facade)),
                new dev.turboism.adapter.cubism.model.RuntimeModelSelectionService(
                        new dev.turboism.adapter.cubism.editor.object.selection.EditorSelectionWriteAccess(
                                editorModelResolver),
                        editorCommandService,
                        selectionQueryService,
                        permissionChecker,
                        () -> !scopeClosed.get(),
                        editorObjectLifecycle.semantic() != null
                                ? editorObjectLifecycle.semantic()::runWithOutcome
                                : null),
                hasModelWritePermission
                        ? physicsEditorCoordinator.asPhysicsEditorService()
                        : dev.turboism.sdk.cubism.physics.PhysicsEditorService.unavailable(),
                hasModelWritePermission
                        ? effectiveHostSurfaces.tableService(
                                physicsEditorCoordinator, pluginEventOwner, dependencies.disposableScope())
                        : dev.turboism.sdk.ui.table.HostTableSurfaceService.unavailable(),
                hasModelWritePermission
                        ? effectiveHostSurfaces.panelService(
                                physicsEditorCoordinator, pluginEventOwner, dependencies.disposableScope())
                        : dev.turboism.sdk.ui.surface.HostPanelSurfaceService.unavailable(),
                new CubismClipMaskServiceImpl(readCapabilityService, pluginModelAccess),
                editorCommandService,
                backupCoordinator);
    }

    private static dev.turboism.psd.PsdExportLifecyclePort psdExportLifecycle(
            final dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator coordinator,
            final dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter projectWorkspace) {
        if (coordinator == null) {
            return null;
        }
        return new dev.turboism.psd.PsdExportLifecyclePort() {
            @Override
            public boolean isActiveOnCurrentThread() {
                return coordinator.isActiveOnCurrentThread();
            }

            @Override
            public Identity activeIdentity() {
                final dev.turboism.adapter.cubism.command.RuntimeEditorCommandService.ExportIdentity identity =
                        activeExportIdentity(projectWorkspace);
                return new Identity(identity.documentId(), identity.modelId());
            }

            @Override
            public Invocation begin(final dev.turboism.sdk.cubism.export.ExportLifecycleEvent.Descriptor descriptor) {
                final dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator.Invocation delegate =
                        coordinator.begin(descriptor);
                return new ExportLifecycleInvocationAdapter(delegate);
            }

            @Override
            public <T> T runWithinActiveScope(final java.util.function.Supplier<T> action) {
                return coordinator.runWithinActiveScope(action);
            }

            @Override
            public void complete(
                    final Invocation invocation,
                    final boolean succeeded,
                    final java.util.Optional<String> failureSummary,
                    final java.util.Optional<String> resolvedTargetName) {
                if (invocation instanceof ExportLifecycleInvocationAdapter adapter) {
                    coordinator.complete(adapter.delegate(), succeeded, failureSummary, resolvedTargetName);
                }
            }

            @Override
            public java.util.Optional<String> sanitizeTargetName(final java.nio.file.Path path) {
                return dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator.sanitizeTargetName(path);
            }

            @Override
            public java.util.Optional<String> sanitizeTargetName(final String rawName) {
                return dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator.sanitizeTargetName(rawName);
            }
        };
    }

    private record ExportLifecycleInvocationAdapter(
            dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator.Invocation delegate)
            implements dev.turboism.psd.PsdExportLifecyclePort.Invocation {
        @Override
        public boolean isCancelled() {
            return delegate.isCancelled();
        }
    }

    private static dev.turboism.adapter.cubism.command.RuntimeEditorCommandService.ExportIdentity activeExportIdentity(
            final dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter projectWorkspace) {
        final dev.turboism.diagnostics.AdapterResult<java.util.Optional<dev.turboism.sdk.cubism.DocumentSnapshot>>
                result = projectWorkspace.activeDocument();
        if (!result.isAvailable() || result.value().isEmpty()) {
            return dev.turboism.adapter.cubism.command.RuntimeEditorCommandService.ExportIdentity.EMPTY;
        }
        return result.value()
                .orElseThrow()
                .map(snapshot -> new dev.turboism.adapter.cubism.command.RuntimeEditorCommandService.ExportIdentity(
                        java.util.Optional.ofNullable(snapshot.documentId()),
                        snapshot.model().map(dev.turboism.sdk.cubism.ModelSnapshot::modelId)))
                .orElse(dev.turboism.adapter.cubism.command.RuntimeEditorCommandService.ExportIdentity.EMPTY);
    }

    /**
     * Resolves the host's active-document identity for edit-session admission; empty when no
     * document is active or the workspace cannot report it.
     */
    private static java.util.Optional<dev.turboism.sdk.cubism.id.DocumentId> activeDocumentId(
            final dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter projectWorkspace) {
        final dev.turboism.diagnostics.AdapterResult<java.util.Optional<dev.turboism.sdk.cubism.DocumentSnapshot>>
                result = projectWorkspace.activeDocument();
        if (!result.isAvailable() || result.value().isEmpty()) {
            return java.util.Optional.empty();
        }
        return result.value()
                .orElseThrow()
                .map(snapshot -> new dev.turboism.sdk.cubism.id.DocumentId(snapshot.documentId()));
    }

    private static java.util.Optional<dev.turboism.sdk.cubism.service.query.ModelObjectStateToken>
            captureModelObjectStateToken(final dev.turboism.sdk.cubism.CubismFacade facade) {
        final java.util.Optional<dev.turboism.sdk.cubism.DocumentSnapshot> document = facade.activeDocument();
        if (document.isEmpty() || !document.orElseThrow().isModelDocument()) {
            return java.util.Optional.empty();
        }
        final dev.turboism.sdk.cubism.DocumentSnapshot doc = document.orElseThrow();
        final java.util.Optional<dev.turboism.sdk.cubism.ModelSnapshot> model = doc.model();
        if (model.isEmpty()) {
            return java.util.Optional.empty();
        }
        try {
            final dev.turboism.sdk.cubism.history.HistorySnapshot history =
                    facade.history().snapshot();
            if (history == null
                    || history.availability()
                            != dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE) {
                return java.util.Optional.empty();
            }
            return java.util.Optional.of(new dev.turboism.sdk.cubism.service.query.ModelObjectStateToken(
                    doc.documentId(), model.orElseThrow().modelId(), history.generation(), history.revision()));
        } catch (RuntimeException unavailable) {
            return java.util.Optional.empty();
        }
    }
}
