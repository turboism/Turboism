package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.model.CubismModel;
import java.awt.Component;
import java.io.File;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;

/**
 * Domain-scoped executor for a cohesive family of verified parameterized Editor commands.
 *
 * <p>Each executor owns its selector verification, precondition checks, mutation sequence,
 * and rollback readback so independent command domains stay isolated and fail closed when
 * their verification slice is absent or unverified.</p>
 */
interface VerifiedParameterizedCommandExecutor {

    /**
     * Returns the parameterized commands handled by this domain executor.
     *
     * @return non-empty immutable set of supported commands
     */
    Set<EditorParameterizedCommand> supportedCommands();

    /**
     * Executes a typed parameterized command request on the Swing EDT.
     *
     * @param request the validated parameterized request
     * @param resolvedFile pre-resolved target path for file-backed requests, or {@code null}
     * @return the sanitized command result
     */
    EditorCommandResult execute(EditorParameterizedRequest request, Path resolvedFile);

    final class LazyOperationsState implements AutoCloseable {
        private final VerifiedMemberResolver resolver;
        private final VerifiedMemberResolver editorModelResolver;
        private final String appInstanceAlias;
        private final VerifiedMemberResolver externalAppResolver;
        private final VerifiedMemberResolver modelingCommandResolver;
        private final VerifiedMemberResolver animationCommandResolver;
        private final VerifiedMemberResolver exportCommandResolver;
        private final VerifiedMemberResolver extendedCommandResolver;
        private final Supplier<CubismModel> activeModelSupplier;
        private final BooleanSupplier headlessChecker;
        private final Function<
                        Map<dev.turboism.sdk.cubism.id.ArtMeshId, dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                        dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                autoDeformerCreator;
        private final Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier;
        private final Object initLock = new Object();
        private volatile boolean closed;
        private volatile VerifiedCommandSupport support;
        private volatile VerifiedExternalAppCommandExecutor externalAppExecutor;
        private volatile VerifiedValidationAndToolsCommandExecutor validationAndToolsExecutor;
        private volatile VerifiedModelingCommandExecutor modelingCommandExecutor;
        private volatile VerifiedModelingMeshCommandExecutor modelingMeshExecutor;
        private volatile VerifiedModelingKeyformCommandExecutor modelingKeyformExecutor;
        private volatile VerifiedParameterSettingsCommandExecutor parameterSettingsExecutor;
        private volatile VerifiedWave2ModelingCommandExecutor wave2ModelingExecutor;
        private volatile Map<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> parameterizedExecutors;
        private volatile VerifiedEditorCommandAdapter.ExternalAppStartDelegate boundExternalAppStartDelegate;
        private volatile VerifiedEditorCommandAdapter.MeshEditCommandLifecycle boundMeshEditLifecycle;
        private volatile ParameterStructureLifecycleEvents boundParameterStructureLifecycleEvents;
        private volatile Supplier<String> boundParameterStructureModelIdentitySupplier;
        private volatile TextureAtlasLifecycleEvents boundTextureAtlasLifecycleEvents;
        private volatile ModelObjectLifecycleEvents boundModelObjectLifecycleEvents;
        private volatile ShapeCopyPasteLifecycleEvents boundShapeCopyPasteLifecycleEvents;
        private volatile ModelingCommandLifecycleEvents boundModelingCommandLifecycleEvents;

        LazyOperationsState(
                final VerifiedMemberResolver resolver,
                final VerifiedMemberResolver editorModelResolver,
                final String appInstanceAlias,
                final VerifiedMemberResolver externalAppResolver,
                final VerifiedMemberResolver modelingCommandResolver,
                final VerifiedMemberResolver animationCommandResolver,
                final VerifiedMemberResolver exportCommandResolver,
                final VerifiedMemberResolver extendedCommandResolver,
                final Supplier<CubismModel> activeModelSupplier,
                final BooleanSupplier headlessChecker,
                final Function<
                                Map<
                                        dev.turboism.sdk.cubism.id.ArtMeshId,
                                        dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                                dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                        autoDeformerCreator,
                final Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier) {
            this.resolver = resolver;
            this.editorModelResolver = editorModelResolver;
            this.appInstanceAlias = appInstanceAlias;
            this.externalAppResolver = externalAppResolver;
            this.modelingCommandResolver = modelingCommandResolver;
            this.animationCommandResolver = animationCommandResolver;
            this.exportCommandResolver = exportCommandResolver;
            this.extendedCommandResolver = extendedCommandResolver;
            this.activeModelSupplier = activeModelSupplier;
            this.headlessChecker = headlessChecker;
            this.autoDeformerCreator = autoDeformerCreator;
            this.autoYureApplier = autoYureApplier;
        }

        boolean isSupportInitialized() {
            return support != null;
        }

        VerifiedCommandSupport requireSupport() {
            if (closed) throw new IllegalStateException("VerifiedTypedEditorCommandOperations has been closed.");
            VerifiedCommandSupport current = support;
            if (current != null) return current;
            synchronized (initLock) {
                if (closed) throw new IllegalStateException("VerifiedTypedEditorCommandOperations has been closed.");
                current = support;
                if (current == null) {
                    current = new VerifiedCommandSupport(resolver, appInstanceAlias);
                    support = current;
                }
                return current;
            }
        }

        Map<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> parameterizedExecutors() {
            ensureExecutorsInitialized();
            return parameterizedExecutors;
        }

        VerifiedValidationAndToolsCommandExecutor validationAndToolsExecutor() {
            ensureExecutorsInitialized();
            return validationAndToolsExecutor;
        }

        private void ensureExecutorsInitialized() {
            if (closed) throw new IllegalStateException("VerifiedTypedEditorCommandOperations has been closed.");
            if (parameterizedExecutors != null) return;
            synchronized (initLock) {
                if (closed) throw new IllegalStateException("VerifiedTypedEditorCommandOperations has been closed.");
                if (parameterizedExecutors != null) return;
                final VerifiedCommandSupport currentSupport = requireSupport();
                final VerifiedValidationAndToolsCommandExecutor validationExecutor =
                        new VerifiedValidationAndToolsCommandExecutor(
                                currentSupport, extendedCommandResolver, activeModelSupplier, headlessChecker);
                final VerifiedModelingCommandExecutor modelingExecutor = new VerifiedModelingCommandExecutor(
                        currentSupport, editorModelResolver, modelingCommandResolver);
                final VerifiedModelingMeshCommandExecutor meshExecutor =
                        new VerifiedModelingMeshCommandExecutor(currentSupport, modelingCommandResolver);
                final VerifiedModelingKeyformCommandExecutor keyformExecutor =
                        new VerifiedModelingKeyformCommandExecutor(
                                currentSupport, modelingCommandResolver, autoDeformerCreator);
                final VerifiedEditorCommandAdapter.MeshEditCommandLifecycle meshLifecycle = boundMeshEditLifecycle;
                if (meshLifecycle != null) meshExecutor.bindMeshEditCommandLifecycle(meshLifecycle);
                final VerifiedParameterSettingsCommandExecutor settingsExecutor =
                        new VerifiedParameterSettingsCommandExecutor(
                                currentSupport,
                                extendedCommandResolver,
                                modelingCommandResolver,
                                editorModelResolver,
                                activeModelSupplier);
                final ParameterStructureLifecycleEvents paramStructureEvents = boundParameterStructureLifecycleEvents;
                if (paramStructureEvents != null) {
                    settingsExecutor.bindParameterStructureLifecycleEvents(
                            paramStructureEvents, boundParameterStructureModelIdentitySupplier);
                    validationExecutor.bindParameterStructureLifecycleEvents(
                            paramStructureEvents, boundParameterStructureModelIdentitySupplier);
                    keyformExecutor.bindParameterStructureLifecycleEvents(
                            paramStructureEvents, boundParameterStructureModelIdentitySupplier);
                }
                final ModelObjectLifecycleEvents modelObjectEvents = boundModelObjectLifecycleEvents;
                if (modelObjectEvents != null) {
                    validationExecutor.bindModelObjectLifecycleEvents(modelObjectEvents);
                }
                final ShapeCopyPasteLifecycleEvents shapeCopyPasteEvents = boundShapeCopyPasteLifecycleEvents;
                if (shapeCopyPasteEvents != null) {
                    settingsExecutor.bindShapeCopyPasteLifecycleEvents(shapeCopyPasteEvents);
                }
                final ModelingCommandLifecycleEvents modelingCommandEvents = boundModelingCommandLifecycleEvents;
                if (modelingCommandEvents != null) {
                    modelingExecutor.bindModelingCommandLifecycleEvents(modelingCommandEvents);
                    keyformExecutor.bindModelingCommandLifecycleEvents(modelingCommandEvents);
                    settingsExecutor.bindModelingCommandLifecycleEvents(modelingCommandEvents);
                    validationExecutor.bindModelingCommandLifecycleEvents(modelingCommandEvents);
                }
                final VerifiedExternalAppCommandExecutor externalExecutor =
                        new VerifiedExternalAppCommandExecutor(currentSupport, externalAppResolver);
                final VerifiedEditorCommandAdapter.ExternalAppStartDelegate externalStartDelegate =
                        boundExternalAppStartDelegate;
                if (externalStartDelegate != null) {
                    externalExecutor.bindExternalAppStartDelegate(externalStartDelegate);
                }
                final VerifiedWave2ModelingCommandExecutor wave2Executor = new VerifiedWave2ModelingCommandExecutor(
                        currentSupport, extendedCommandResolver, modelingCommandResolver, autoYureApplier);
                final TextureAtlasLifecycleEvents textureAtlasEvents = boundTextureAtlasLifecycleEvents;
                if (textureAtlasEvents != null) {
                    wave2Executor.bindTextureAtlasLifecycleEvents(textureAtlasEvents);
                }
                final EnumMap<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> map =
                        new EnumMap<>(EditorParameterizedCommand.class);
                for (VerifiedParameterizedCommandExecutor executor : List.of(
                        externalExecutor,
                        new VerifiedGridSettingsCommandExecutor(currentSupport),
                        new VerifiedParamControllerDisplaySettingsCommandExecutor(currentSupport),
                        modelingExecutor,
                        meshExecutor,
                        keyformExecutor,
                        new VerifiedAnimationCommandExecutor(currentSupport, animationCommandResolver),
                        new VerifiedAnimationEffectCommandExecutor(currentSupport, animationCommandResolver),
                        new VerifiedExportCommandExecutor(currentSupport, exportCommandResolver),
                        wave2Executor,
                        settingsExecutor,
                        validationExecutor)) {
                    for (EditorParameterizedCommand command : executor.supportedCommands()) {
                        if (map.put(command, executor) != null) {
                            throw new IllegalStateException(
                                    "Duplicate parameterized command executor registered: " + command);
                        }
                    }
                }
                externalAppExecutor = externalExecutor;
                validationAndToolsExecutor = validationExecutor;
                modelingCommandExecutor = modelingExecutor;
                modelingMeshExecutor = meshExecutor;
                modelingKeyformExecutor = keyformExecutor;
                parameterSettingsExecutor = settingsExecutor;
                wave2ModelingExecutor = wave2Executor;
                parameterizedExecutors = Map.copyOf(map);
            }
        }

        void bindExternalAppStartDelegate(final VerifiedEditorCommandAdapter.ExternalAppStartDelegate delegate) {
            final VerifiedEditorCommandAdapter.ExternalAppStartDelegate checked =
                    Objects.requireNonNull(delegate, "delegate");
            synchronized (initLock) {
                boundExternalAppStartDelegate = checked;
                if (externalAppExecutor != null) externalAppExecutor.bindExternalAppStartDelegate(checked);
            }
        }

        void bindMeshEditCommandLifecycle(final VerifiedEditorCommandAdapter.MeshEditCommandLifecycle lifecycle) {
            final VerifiedEditorCommandAdapter.MeshEditCommandLifecycle checked =
                    Objects.requireNonNull(lifecycle, "lifecycle");
            synchronized (initLock) {
                boundMeshEditLifecycle = checked;
                if (modelingMeshExecutor != null) modelingMeshExecutor.bindMeshEditCommandLifecycle(checked);
            }
        }

        void bindParameterStructureLifecycleEvents(
                final ParameterStructureLifecycleEvents events, final Supplier<String> modelIdentitySupplier) {
            final ParameterStructureLifecycleEvents checked = Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundParameterStructureLifecycleEvents = checked;
                boundParameterStructureModelIdentitySupplier = modelIdentitySupplier;
                if (parameterSettingsExecutor != null) {
                    parameterSettingsExecutor.bindParameterStructureLifecycleEvents(checked, modelIdentitySupplier);
                }
                if (validationAndToolsExecutor != null) {
                    validationAndToolsExecutor.bindParameterStructureLifecycleEvents(checked, modelIdentitySupplier);
                }
                if (modelingKeyformExecutor != null) {
                    modelingKeyformExecutor.bindParameterStructureLifecycleEvents(checked, modelIdentitySupplier);
                }
            }
        }

        void bindTextureAtlasLifecycleEvents(final TextureAtlasLifecycleEvents events) {
            final TextureAtlasLifecycleEvents checked = Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundTextureAtlasLifecycleEvents = checked;
                if (wave2ModelingExecutor != null) {
                    wave2ModelingExecutor.bindTextureAtlasLifecycleEvents(checked);
                }
            }
        }

        void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
            final ModelObjectLifecycleEvents checked = Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundModelObjectLifecycleEvents = checked;
                if (validationAndToolsExecutor != null) {
                    validationAndToolsExecutor.bindModelObjectLifecycleEvents(checked);
                }
            }
        }

        void bindShapeCopyPasteLifecycleEvents(final ShapeCopyPasteLifecycleEvents events) {
            final ShapeCopyPasteLifecycleEvents checked = Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundShapeCopyPasteLifecycleEvents = checked;
                if (parameterSettingsExecutor != null) {
                    parameterSettingsExecutor.bindShapeCopyPasteLifecycleEvents(checked);
                }
            }
        }

        void bindModelingCommandLifecycleEvents(final ModelingCommandLifecycleEvents events) {
            final ModelingCommandLifecycleEvents checked = Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundModelingCommandLifecycleEvents = checked;
                if (modelingCommandExecutor != null) {
                    modelingCommandExecutor.bindModelingCommandLifecycleEvents(checked);
                }
                if (modelingKeyformExecutor != null) {
                    modelingKeyformExecutor.bindModelingCommandLifecycleEvents(checked);
                }
                if (parameterSettingsExecutor != null) {
                    parameterSettingsExecutor.bindModelingCommandLifecycleEvents(checked);
                }
                if (validationAndToolsExecutor != null) {
                    validationAndToolsExecutor.bindModelingCommandLifecycleEvents(checked);
                }
            }
        }

        @Override
        public void close() {
            final VerifiedCommandSupport currentSupport;
            synchronized (initLock) {
                closed = true;
                currentSupport = support;
                support = null;
                externalAppExecutor = null;
                validationAndToolsExecutor = null;
                modelingCommandExecutor = null;
                modelingMeshExecutor = null;
                modelingKeyformExecutor = null;
                parameterSettingsExecutor = null;
                wave2ModelingExecutor = null;
                parameterizedExecutors = null;
                boundExternalAppStartDelegate = null;
                boundMeshEditLifecycle = null;
                boundParameterStructureLifecycleEvents = null;
                boundParameterStructureModelIdentitySupplier = null;
                boundTextureAtlasLifecycleEvents = null;
                boundModelObjectLifecycleEvents = null;
                boundShapeCopyPasteLifecycleEvents = null;
                boundModelingCommandLifecycleEvents = null;
            }
            if (currentSupport != null) currentSupport.close();
        }
    }

    final class LazyAdapterState implements AutoCloseable {
        private final String appInstanceAlias;
        private final VerifiedMemberResolver resolver;
        private final VerifiedMemberResolver fileCommandResolver;
        private final VerifiedMemberResolver editorModelResolver;
        private final VerifiedMemberResolver externalAppResolver;
        private final VerifiedMemberResolver modelingCommandResolver;
        private final VerifiedMemberResolver animationCommandResolver;
        private final VerifiedMemberResolver exportCommandResolver;
        private final VerifiedMemberResolver extendedCommandResolver;
        private final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter;
        private final Consumer<File> templateApplier;
        private final Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter;
        private final Supplier<CubismModel> activeModelSupplier;
        private final BooleanSupplier headlessChecker;
        private final Function<
                        Map<dev.turboism.sdk.cubism.id.ArtMeshId, dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                        dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                autoDeformerCreator;
        private final Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier;
        private final Supplier<dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
                animationResourceLifecycleEventsSupplier;
        private final Object initLock = new Object();
        private volatile boolean closed;
        private volatile GeneratedCommandCallSites callSites;
        private volatile VerifiedTypedEditorCommandOperations typed;
        private volatile VerifiedTypedEditorCommandOperations typedFileCommands;
        private volatile PsdTextureReplaceLifecycleEvents boundPsdLifecycleEvents;
        private volatile Supplier<String> boundPsdModelIdentitySupplier;
        private volatile VerifiedEditorCommandAdapter.ExternalAppStartDelegate boundExternalAppStartDelegate;
        private volatile VerifiedEditorCommandAdapter.MeshEditCommandLifecycle boundMeshEditLifecycle;
        private volatile ParameterStructureLifecycleEvents boundParameterStructureLifecycleEvents;
        private volatile Supplier<String> boundParameterStructureModelIdentitySupplier;
        private volatile TextureAtlasLifecycleEvents boundTextureAtlasLifecycleEvents;
        private volatile ModelObjectLifecycleEvents boundModelObjectLifecycleEvents;
        private volatile ShapeCopyPasteLifecycleEvents boundShapeCopyPasteLifecycleEvents;
        private volatile ModelingCommandLifecycleEvents boundModelingCommandLifecycleEvents;

        LazyAdapterState(
                final String appInstanceAlias,
                final VerifiedMemberResolver resolver,
                final VerifiedMemberResolver editorModelResolver,
                final VerifiedMemberResolver fileCommandResolver,
                final VerifiedMemberResolver externalAppResolver,
                final VerifiedMemberResolver modelingCommandResolver,
                final VerifiedMemberResolver animationCommandResolver,
                final VerifiedMemberResolver exportCommandResolver,
                final VerifiedMemberResolver extendedCommandResolver,
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
                final Consumer<File> templateApplier,
                final Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
                final Supplier<CubismModel> activeModelSupplier,
                final BooleanSupplier headlessChecker,
                final Function<
                                Map<
                                        dev.turboism.sdk.cubism.id.ArtMeshId,
                                        dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                                dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                        autoDeformerCreator,
                final Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier,
                final Supplier<dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
                        animationResourceLifecycleEventsSupplier) {
            this.appInstanceAlias = appInstanceAlias;
            this.resolver = resolver;
            this.editorModelResolver = editorModelResolver;
            this.fileCommandResolver = fileCommandResolver;
            this.externalAppResolver = externalAppResolver;
            this.modelingCommandResolver = modelingCommandResolver;
            this.animationCommandResolver = animationCommandResolver;
            this.exportCommandResolver = exportCommandResolver;
            this.extendedCommandResolver = extendedCommandResolver;
            this.authoringWriter = authoringWriter;
            this.templateApplier = templateApplier;
            this.templateExporter = templateExporter;
            this.activeModelSupplier = activeModelSupplier;
            this.headlessChecker = headlessChecker;
            this.autoDeformerCreator = autoDeformerCreator;
            this.autoYureApplier = autoYureApplier;
            this.animationResourceLifecycleEventsSupplier = animationResourceLifecycleEventsSupplier;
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

        GeneratedCommandCallSites requireCallSites() {
            if (closed) {
                throw new VerifiedAccessException(
                        appInstanceAlias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "VerifiedEditorCommandAdapter has been closed.",
                        null);
            }
            GeneratedCommandCallSites current = callSites;
            if (current != null) return current;
            synchronized (initLock) {
                if (closed) {
                    throw new VerifiedAccessException(
                            appInstanceAlias,
                            VerifiedAccessException.FailureKind.RESOLUTION,
                            "VerifiedEditorCommandAdapter has been closed.",
                            null);
                }
                current = callSites;
                if (current == null) {
                    current = GeneratedCommandCallSites.bind(resolver);
                    callSites = current;
                }
                return current;
            }
        }

        VerifiedTypedEditorCommandOperations typedOperations() {
            if (resolver == null) return null;
            if (closed) throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
            VerifiedTypedEditorCommandOperations current = typed;
            if (current != null) return current;
            synchronized (initLock) {
                if (closed) throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
                current = typed;
                if (current == null) {
                    current = new VerifiedTypedEditorCommandOperations(
                            resolver,
                            editorModelResolver,
                            appInstanceAlias,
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
                    applyBoundLifecycleEvents(current);
                    typed = current;
                }
                return current;
            }
        }

        VerifiedTypedEditorCommandOperations typedFileCommandOperations() {
            if (fileCommandResolver == null) return null;
            if (closed) throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
            VerifiedTypedEditorCommandOperations current = typedFileCommands;
            if (current != null) return current;
            synchronized (initLock) {
                if (closed) throw new IllegalStateException("VerifiedEditorCommandAdapter has been closed.");
                current = typedFileCommands;
                if (current == null) {
                    current = new VerifiedTypedEditorCommandOperations(
                            fileCommandResolver,
                            editorModelResolver,
                            Aliases.FILE_APP_INSTANCE,
                            null,
                            null,
                            null,
                            null,
                            null,
                            authoringWriter,
                            templateApplier,
                            templateExporter,
                            activeModelSupplier,
                            headlessChecker,
                            autoDeformerCreator,
                            autoYureApplier,
                            animationResourceLifecycleEventsSupplier);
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
            final VerifiedEditorCommandAdapter.ExternalAppStartDelegate externalStartDelegate =
                    boundExternalAppStartDelegate;
            if (externalStartDelegate != null) {
                operations.bindExternalAppStartDelegate(externalStartDelegate);
            }
            final VerifiedEditorCommandAdapter.MeshEditCommandLifecycle meshLifecycle = boundMeshEditLifecycle;
            if (meshLifecycle != null) {
                operations.bindMeshEditCommandLifecycle(meshLifecycle);
            }
            final ParameterStructureLifecycleEvents paramStructureEvents = boundParameterStructureLifecycleEvents;
            if (paramStructureEvents != null) {
                operations.bindParameterStructureLifecycleEvents(
                        paramStructureEvents, boundParameterStructureModelIdentitySupplier);
            }
            final TextureAtlasLifecycleEvents textureAtlasEvents = boundTextureAtlasLifecycleEvents;
            if (textureAtlasEvents != null) {
                operations.bindTextureAtlasLifecycleEvents(textureAtlasEvents);
            }
            final ModelObjectLifecycleEvents modelObjectEvents = boundModelObjectLifecycleEvents;
            if (modelObjectEvents != null) {
                operations.bindModelObjectLifecycleEvents(modelObjectEvents);
            }
            final ShapeCopyPasteLifecycleEvents shapeCopyPasteEvents = boundShapeCopyPasteLifecycleEvents;
            if (shapeCopyPasteEvents != null) {
                operations.bindShapeCopyPasteLifecycleEvents(shapeCopyPasteEvents);
            }
            final ModelingCommandLifecycleEvents modelingCommandEvents = boundModelingCommandLifecycleEvents;
            if (modelingCommandEvents != null) {
                operations.bindModelingCommandLifecycleEvents(modelingCommandEvents);
            }
        }

        void bindPsdTextureReplaceLifecycleEvents(
                final PsdTextureReplaceLifecycleEvents events, final Supplier<String> modelIdentitySupplier) {
            Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundPsdLifecycleEvents = events;
                boundPsdModelIdentitySupplier = modelIdentitySupplier;
                if (typed != null) typed.bindPsdTextureReplaceLifecycleEvents(events, modelIdentitySupplier);
                if (typedFileCommands != null) {
                    typedFileCommands.bindPsdTextureReplaceLifecycleEvents(events, modelIdentitySupplier);
                }
            }
        }

        void bindExternalAppStartDelegate(final VerifiedEditorCommandAdapter.ExternalAppStartDelegate delegate) {
            Objects.requireNonNull(delegate, "delegate");
            synchronized (initLock) {
                boundExternalAppStartDelegate = delegate;
                if (typed != null) typed.bindExternalAppStartDelegate(delegate);
                if (typedFileCommands != null) typedFileCommands.bindExternalAppStartDelegate(delegate);
            }
        }

        void bindMeshEditCommandLifecycle(final VerifiedEditorCommandAdapter.MeshEditCommandLifecycle lifecycle) {
            Objects.requireNonNull(lifecycle, "lifecycle");
            synchronized (initLock) {
                boundMeshEditLifecycle = lifecycle;
                if (typed != null) typed.bindMeshEditCommandLifecycle(lifecycle);
                if (typedFileCommands != null) typedFileCommands.bindMeshEditCommandLifecycle(lifecycle);
            }
        }

        void bindParameterStructureLifecycleEvents(
                final ParameterStructureLifecycleEvents events, final Supplier<String> modelIdentitySupplier) {
            Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundParameterStructureLifecycleEvents = events;
                boundParameterStructureModelIdentitySupplier = modelIdentitySupplier;
                if (typed != null) typed.bindParameterStructureLifecycleEvents(events, modelIdentitySupplier);
                if (typedFileCommands != null) {
                    typedFileCommands.bindParameterStructureLifecycleEvents(events, modelIdentitySupplier);
                }
            }
        }

        void bindTextureAtlasLifecycleEvents(final TextureAtlasLifecycleEvents events) {
            Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundTextureAtlasLifecycleEvents = events;
                if (typed != null) typed.bindTextureAtlasLifecycleEvents(events);
                if (typedFileCommands != null) typedFileCommands.bindTextureAtlasLifecycleEvents(events);
            }
        }

        void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
            Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundModelObjectLifecycleEvents = events;
                if (typed != null) typed.bindModelObjectLifecycleEvents(events);
                if (typedFileCommands != null) typedFileCommands.bindModelObjectLifecycleEvents(events);
            }
        }

        void bindShapeCopyPasteLifecycleEvents(final ShapeCopyPasteLifecycleEvents events) {
            Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundShapeCopyPasteLifecycleEvents = events;
                if (typed != null) typed.bindShapeCopyPasteLifecycleEvents(events);
                if (typedFileCommands != null) typedFileCommands.bindShapeCopyPasteLifecycleEvents(events);
            }
        }

        void bindModelingCommandLifecycleEvents(final ModelingCommandLifecycleEvents events) {
            Objects.requireNonNull(events, "events");
            synchronized (initLock) {
                boundModelingCommandLifecycleEvents = events;
                if (typed != null) typed.bindModelingCommandLifecycleEvents(events);
                if (typedFileCommands != null) typedFileCommands.bindModelingCommandLifecycleEvents(events);
            }
        }

        @Override
        public void close() {
            final GeneratedCommandCallSites currentCallSites;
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
                boundExternalAppStartDelegate = null;
                boundMeshEditLifecycle = null;
                boundParameterStructureLifecycleEvents = null;
                boundParameterStructureModelIdentitySupplier = null;
                boundTextureAtlasLifecycleEvents = null;
                boundModelObjectLifecycleEvents = null;
                boundShapeCopyPasteLifecycleEvents = null;
                boundModelingCommandLifecycleEvents = null;
            }
            RuntimeException first = null;
            for (AutoCloseable resource :
                    new AutoCloseable[] {currentCallSites, currentTyped, currentTypedFileCommands}) {
                if (resource == null) continue;
                try {
                    resource.close();
                } catch (RuntimeException failure) {
                    if (first == null) first = failure;
                    else first.addSuppressed(failure);
                } catch (Exception checked) {
                    final RuntimeException wrapped =
                            new IllegalStateException("Failed closing command adapter", checked);
                    if (first == null) first = wrapped;
                    else first.addSuppressed(wrapped);
                }
            }
            if (first != null) throw first;
        }
    }

    final class MenuSupport {
        private MenuSupport() {}

        static Set<EditorCommand> available(final GeneratedCommandCallSites sites, final Set<EditorCommand> supported) {
            final JMenuBar bar = menuBar(sites);
            if (bar == null) return Set.of();
            final EnumSet<EditorCommand> result = EnumSet.noneOf(EditorCommand.class);
            for (EditorCommand command : supported) {
                final JMenuItem item = find(bar, NativeEditorCommandIds.id(command));
                if (item != null && item.isEnabled()) result.add(command);
            }
            return Set.copyOf(result);
        }

        static EditorCommandResult invoke(final GeneratedCommandCallSites sites, final EditorCommand command) {
            final JMenuBar bar = menuBar(sites);
            if (bar == null) return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
            final JMenuItem item = find(bar, NativeEditorCommandIds.id(command));
            if (item == null) return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
            if (!item.isEnabled()) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.id());
            }
            item.doClick(0);
            return new EditorCommandResult(RuntimeEditorCommandService.executedOrRejected(), command.id());
        }

        static JMenuBar menuBar(final GeneratedCommandCallSites sites) {
            final Object app = sites.appControllerInstanceStatic3().invokeStatic();
            final Object mainFrame = sites.appControllerMainFrame().invoke(app);
            if (mainFrame == null) return null;
            final Object window = sites.mainFrameWindow().invoke(mainFrame);
            if (window == null) return null;
            final Object value = sites.windowMenuBar().invoke(window);
            final Object swing = value == null ? null : sites.menuBarSwing().invoke(value);
            return swing instanceof JMenuBar bar ? bar : null;
        }

        static JMenuItem find(final JMenuBar bar, final String nativeId) {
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
    }

    final class PasteBlendSettingHandler {
        private PasteBlendSettingHandler() {}

        static EditorCommandResult execute(
                final VerifiedCommandSupport support,
                final VerifiedMemberResolver extended,
                final EditorPasteBlendSettingRequest request,
                final ShapeCopyPasteLifecycleEvents lifecycleEvents) {
            return VerifiedPasteBlendSettingHandler.execute(support, extended, request, lifecycleEvents);
        }
    }

    final class TextureAtlasSupport {
        private TextureAtlasSupport() {}

        static EditorCommandResult runWithLifecycle(
                final TextureAtlasLifecycleEvents events,
                final TextureAtlasLifecycleEvent.Operation operation,
                final String commandId,
                final Supplier<EditorCommandResult> writeAction) {
            if (events != null && events.veto(operation, Optional.empty()).isPresent()) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        if (events != null) {
                            events.before(operation, Optional.empty());
                        }
                        boolean succeeded = false;
                        try {
                            final EditorCommandResult result = writeAction.get();
                            succeeded = result != null && result.executed();
                            if (succeeded && events != null) {
                                events.on(operation);
                            }
                            return result;
                        } finally {
                            if (events != null) {
                                events.after(operation, succeeded, Optional.empty());
                            }
                        }
                    },
                    result -> result != null && result.executed());
        }

        static void rebuildAtlasCache(final GeneratedCommandExtendedCallSites ext, final Object atlas) {
            ext.extendedTextureAtlasSetDirtyCachedAtlasImage().invoke(atlas, Boolean.TRUE);
            ext.extendedTextureAtlasSetupCacheImage().invoke(atlas, Boolean.TRUE, null);
            ext.extendedTextureAtlasUpdateTexture().invoke(atlas, Boolean.FALSE, Boolean.TRUE, null);
        }

        static void rebuildAtlasCachePreservingLock(final GeneratedCommandExtendedCallSites ext, final Object atlas) {
            final boolean locked = Boolean.TRUE.equals(
                    ext.extendedTextureAtlasGetLockCachedAtlasImage().invoke(atlas));
            if (locked) {
                ext.extendedTextureAtlasSetLockCachedAtlasImage().invoke(atlas, Boolean.FALSE);
            }
            try {
                rebuildAtlasCache(ext, atlas);
            } finally {
                if (locked) {
                    ext.extendedTextureAtlasSetLockCachedAtlasImage().invoke(atlas, Boolean.TRUE);
                }
            }
        }

        static void refreshModelAndCanvas(
                final GeneratedCommandExtendedCallSites ext, final VerifiedCommandSupport.ModelingContext context) {
            ext.extendedModelSourceUpdateInstances().invoke(context.modelSource());
            final Object completePack = ext.extendedViewContextGetCompletePack().invoke(context.viewContext());
            if (completePack != null) {
                ext.extendedCompletePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
            }
        }

        static void registerCreateUndoRedoListener(
                final VerifiedMemberResolver extended,
                final GeneratedCommandExtendedCallSites ext,
                final VerifiedCommandSupport.ModelingContext context,
                final Object textureManager,
                final Object undoable) {
            final Object listener = extended.createFunctionalProxy(
                    VerifiedWave2ModelingCommandExecutor.UNDO_LISTENER_CLASS, ignored -> {
                        final Object raw =
                                ext.extendedTextureManagerGetTextureAtlases().invoke(textureManager);
                        if (raw instanceof List<?> current && !current.isEmpty()) {
                            for (final Object atlas : current) {
                                if (atlas != null
                                        && ext.extendedTextureAtlasClass().isInstance(atlas)) {
                                    rebuildAtlasCachePreservingLock(ext, atlas);
                                }
                            }
                            ext.extendedTextureManagerChangeInputToAtlas().invoke(textureManager);
                        } else {
                            ext.extendedTextureManagerChangeInputToModelImage().invoke(textureManager);
                        }
                        ext.extendedTextureManagerReinitInput().invoke(textureManager);
                        refreshModelAndCanvas(ext, context);
                        return null;
                    });
            ext.extendedUndoableAddListener().invoke(undoable, listener);
        }

        static void registerUpdateUndoRedoListener(
                final VerifiedMemberResolver extended,
                final GeneratedCommandExtendedCallSites ext,
                final VerifiedCommandSupport.ModelingContext context,
                final Object atlas,
                final Object undoable) {
            final Object listener = extended.createFunctionalProxy(
                    VerifiedWave2ModelingCommandExecutor.UNDO_LISTENER_CLASS, ignored -> {
                        rebuildAtlasCachePreservingLock(ext, atlas);
                        refreshModelAndCanvas(ext, context);
                        return null;
                    });
            ext.extendedUndoableAddListener().invoke(undoable, listener);
        }

        static void verifyAtlasReadback(
                final GeneratedCommandExtendedCallSites ext,
                final Object atlas,
                final String expectedName,
                final int expectedWidth,
                final int expectedHeight) {
            final String actualName = (String) ext.extendedTextureAtlasGetName().invoke(atlas);
            final int actualWidth = (Integer) ext.extendedTextureAtlasGetWidth().invoke(atlas);
            final int actualHeight =
                    (Integer) ext.extendedTextureAtlasGetHeight().invoke(atlas);
            if (!expectedName.equals(actualName) || actualWidth != expectedWidth || actualHeight != expectedHeight) {
                throw new IllegalStateException("Texture atlas readback mismatch");
            }
        }

        static Object resolveTargetAtlas(
                final GeneratedCommandExtendedCallSites ext,
                final List<?> atlases,
                final EditorTextureAtlasRequest request) {
            if (request.targetAtlasName() != null) {
                for (Object candidate : atlases) {
                    if (candidate != null && ext.extendedTextureAtlasClass().isInstance(candidate)) {
                        final Object name = ext.extendedTextureAtlasGetName().invoke(candidate);
                        if (request.targetAtlasName().equals(name)) {
                            return candidate;
                        }
                    }
                }
                return null;
            }
            if (request.targetAtlasIndex() != null) {
                final int index = request.targetAtlasIndex();
                return index >= 0 && index < atlases.size() ? atlases.get(index) : null;
            }
            return atlases.get(0);
        }
    }
}
