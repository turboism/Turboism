package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.model.CubismModel;
import java.awt.Component;
import java.io.File;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
        private volatile VerifiedModelingMeshCommandExecutor modelingMeshExecutor;
        private volatile VerifiedParameterSettingsCommandExecutor parameterSettingsExecutor;
        private volatile Map<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> parameterizedExecutors;
        private volatile VerifiedEditorCommandAdapter.ExternalAppStartDelegate boundExternalAppStartDelegate;
        private volatile VerifiedEditorCommandAdapter.MeshEditCommandLifecycle boundMeshEditLifecycle;
        private volatile ParameterStructureLifecycleEvents boundParameterStructureLifecycleEvents;
        private volatile Supplier<String> boundParameterStructureModelIdentitySupplier;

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
                final VerifiedModelingMeshCommandExecutor meshExecutor =
                        new VerifiedModelingMeshCommandExecutor(currentSupport, modelingCommandResolver);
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
                }
                final VerifiedExternalAppCommandExecutor externalExecutor =
                        new VerifiedExternalAppCommandExecutor(currentSupport, externalAppResolver);
                final VerifiedEditorCommandAdapter.ExternalAppStartDelegate externalStartDelegate =
                        boundExternalAppStartDelegate;
                if (externalStartDelegate != null) {
                    externalExecutor.bindExternalAppStartDelegate(externalStartDelegate);
                }
                final EnumMap<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> map =
                        new EnumMap<>(EditorParameterizedCommand.class);
                for (VerifiedParameterizedCommandExecutor executor : List.of(
                        externalExecutor,
                        new VerifiedGridSettingsCommandExecutor(currentSupport),
                        new VerifiedParamControllerDisplaySettingsCommandExecutor(currentSupport),
                        new VerifiedModelingCommandExecutor(
                                currentSupport, editorModelResolver, modelingCommandResolver),
                        meshExecutor,
                        new VerifiedModelingKeyformCommandExecutor(
                                currentSupport, modelingCommandResolver, autoDeformerCreator),
                        new VerifiedAnimationCommandExecutor(currentSupport, animationCommandResolver),
                        new VerifiedAnimationEffectCommandExecutor(currentSupport, animationCommandResolver),
                        new VerifiedExportCommandExecutor(currentSupport, exportCommandResolver),
                        new VerifiedWave2ModelingCommandExecutor(
                                currentSupport, extendedCommandResolver, modelingCommandResolver, autoYureApplier),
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
                modelingMeshExecutor = meshExecutor;
                parameterSettingsExecutor = settingsExecutor;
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
                modelingMeshExecutor = null;
                parameterSettingsExecutor = null;
                parameterizedExecutors = null;
                boundExternalAppStartDelegate = null;
                boundMeshEditLifecycle = null;
                boundParameterStructureLifecycleEvents = null;
                boundParameterStructureModelIdentitySupplier = null;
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
        private volatile VerifiedCommandCallSites callSites;
        private volatile VerifiedTypedEditorCommandOperations typed;
        private volatile VerifiedTypedEditorCommandOperations typedFileCommands;
        private volatile PsdTextureReplaceLifecycleEvents boundPsdLifecycleEvents;
        private volatile Supplier<String> boundPsdModelIdentitySupplier;
        private volatile VerifiedEditorCommandAdapter.ExternalAppStartDelegate boundExternalAppStartDelegate;
        private volatile VerifiedEditorCommandAdapter.MeshEditCommandLifecycle boundMeshEditLifecycle;
        private volatile ParameterStructureLifecycleEvents boundParameterStructureLifecycleEvents;
        private volatile Supplier<String> boundParameterStructureModelIdentitySupplier;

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

        VerifiedCommandCallSites requireCallSites() {
            if (closed) {
                throw new VerifiedAccessException(
                        appInstanceAlias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "VerifiedEditorCommandAdapter has been closed.",
                        null);
            }
            VerifiedCommandCallSites current = callSites;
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
                    current = VerifiedCommandCallSites.open(resolver);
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
                boundExternalAppStartDelegate = null;
                boundMeshEditLifecycle = null;
                boundParameterStructureLifecycleEvents = null;
                boundParameterStructureModelIdentitySupplier = null;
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

        static JMenuBar menuBar(final VerifiedCommandCallSites sites) {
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
        private static final Set<String> PASTE_BLEND_V50_ALIASES = Set.of(
                Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_CLASS,
                Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_CTOR,
                Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_LOAD,
                Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_SAVE,
                Aliases.EXTENDED_PASTE_BLEND_V50_GET_BLEND_SETTING,
                Aliases.EXTENDED_PASTE_BLEND_V50_GET_WEIGHT100,
                Aliases.EXTENDED_PASTE_BLEND_V50_SET_WEIGHT100);

        private static final Set<String> PASTE_BLEND_V52_ALIASES = Set.of(
                Aliases.EXTENDED_PASTE_BLEND_V52_MANAGER_INSTANCE,
                Aliases.EXTENDED_PASTE_BLEND_V52_MANAGER_GET_DATA,
                Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_WEIGHT,
                Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_WEIGHT,
                Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_OVERWRITE,
                Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_OVERWRITE,
                Aliases.EXTENDED_PASTE_BLEND_V52_STATE_FIELD,
                Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_WEIGHT,
                Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_WEIGHT,
                Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_FLAG,
                Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_FLAG);

        private static final float WEIGHT_EPSILON = 1e-4f;
        private static final float WEIGHT100_EPSILON = 0.01f;

        private PasteBlendSettingHandler() {}

        static EditorCommandResult execute(
                final VerifiedCommandSupport support,
                final VerifiedMemberResolver extended,
                final EditorPasteBlendSettingRequest request) {
            if (extended == null) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
            }
            if (!request.command().supports(extended.cubismVersion())) {
                return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
            }
            final boolean hasV52 = extended.authorizesFeature(
                    EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                    EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                    PASTE_BLEND_V52_ALIASES);
            final boolean hasV50 = !hasV52
                    && extended.authorizesFeature(
                            EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                            EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                            PASTE_BLEND_V50_ALIASES);
            if (!hasV52 && !hasV50) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
            }
            final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
            final VerifiedMemberResolver resolver = support.resolver();
            if ((Boolean) support.callSites(resolver).canvasIsEditing().invoke(context.editMode())) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            if (hasV52) {
                return applyV52(support, extended, request);
            }
            return applyV50(support, extended, request);
        }

        private static EditorCommandResult applyV52(
                final VerifiedCommandSupport support,
                final VerifiedMemberResolver extended,
                final EditorPasteBlendSettingRequest request) {
            final GeneratedCommandExtendedCallSites ext = support.extendedCallSites(extended);
            final Object manager = ext.extendedPasteBlendV52ManagerInstance().readStatic();
            if (manager == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final Object data = ext.extendedPasteBlendV52ManagerGetData().invoke(manager);
            final Object state = ext.extendedPasteBlendV52StateField().readStatic();
            if (data == null || state == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final float prevWeight =
                    (Float) ext.extendedPasteBlendV52DataGetWeight().invoke(data);
            final boolean prevOverwrite =
                    (Boolean) ext.extendedPasteBlendV52DataGetOverwrite().invoke(data);
            final float prevStateWeight =
                    (Float) ext.extendedPasteBlendV52StateGetWeight().invoke(state);
            final boolean prevStateFlag =
                    (Boolean) ext.extendedPasteBlendV52StateGetFlag().invoke(state);
            try {
                ext.extendedPasteBlendV52DataSetWeight().invoke(data, request.blendWeight());
                ext.extendedPasteBlendV52DataSetOverwrite().invoke(data, request.overwriteKeyform());
                ext.extendedPasteBlendV52StateSetWeight().invoke(state, request.blendWeight());
                ext.extendedPasteBlendV52StateSetFlag().invoke(state, request.overwriteKeyform());

                final float actualWeight =
                        (Float) ext.extendedPasteBlendV52DataGetWeight().invoke(data);
                final boolean actualOverwrite =
                        (Boolean) ext.extendedPasteBlendV52DataGetOverwrite().invoke(data);
                final float actualStateWeight =
                        (Float) ext.extendedPasteBlendV52StateGetWeight().invoke(state);
                final boolean actualStateFlag =
                        (Boolean) ext.extendedPasteBlendV52StateGetFlag().invoke(state);
                if (Math.abs(actualWeight - request.blendWeight()) > WEIGHT_EPSILON
                        || actualOverwrite != request.overwriteKeyform()
                        || Math.abs(actualStateWeight - request.blendWeight()) > WEIGHT_EPSILON
                        || actualStateFlag != request.overwriteKeyform()) {
                    throw new IllegalStateException("Paste-blend setting readback mismatch: weight=" + actualWeight
                            + ", overwrite=" + actualOverwrite + ", stateWeight=" + actualStateWeight + ", stateFlag="
                            + actualStateFlag);
                }
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: restore previous paste-blend state on failure
                try {
                    ext.extendedPasteBlendV52DataSetWeight().invoke(data, prevWeight);
                    ext.extendedPasteBlendV52DataSetOverwrite().invoke(data, prevOverwrite);
                    ext.extendedPasteBlendV52StateSetWeight().invoke(state, prevStateWeight);
                    ext.extendedPasteBlendV52StateSetFlag().invoke(state, prevStateFlag);
                } catch (RuntimeException | Error rollbackFailure) {
                    // @containment-exempt: fatal prioritized before rethrow
                    throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
                }
                throw failure;
            }
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }

        private static EditorCommandResult applyV50(
                final VerifiedCommandSupport support,
                final VerifiedMemberResolver extended,
                final EditorPasteBlendSettingRequest request) {
            if (request.overwriteKeyform()) {
                return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
            }
            final GeneratedCommandExtendedCallSites ext = support.extendedCallSites(extended);
            final Object setting = ext.extendedPasteBlendV50SettingCtor().construct();
            ext.extendedPasteBlendV50SettingLoad().invoke(setting);
            final Object blendSetting =
                    ext.extendedPasteBlendV50GetBlendSetting().invoke(setting);
            if (blendSetting == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final float prevWeight100 =
                    (Float) ext.extendedPasteBlendV50GetWeight100().invoke(blendSetting);
            final float targetWeight100 = request.blendWeight() * 100.0f;
            try {
                ext.extendedPasteBlendV50SetWeight100().invoke(blendSetting, targetWeight100);
                ext.extendedPasteBlendV50SettingSave().invoke(setting);

                final Object readbackSetting =
                        ext.extendedPasteBlendV50SettingCtor().construct();
                ext.extendedPasteBlendV50SettingLoad().invoke(readbackSetting);
                final Object readbackBlend =
                        ext.extendedPasteBlendV50GetBlendSetting().invoke(readbackSetting);
                if (readbackBlend == null) {
                    throw new IllegalStateException("Paste-blend setting readback returned null blendSetting");
                }
                final float actualWeight100 =
                        (Float) ext.extendedPasteBlendV50GetWeight100().invoke(readbackBlend);
                if (Math.abs(actualWeight100 - targetWeight100) > WEIGHT100_EPSILON) {
                    throw new IllegalStateException(
                            "Paste-blend setting readback mismatch: weight100=" + actualWeight100);
                }
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: restore previous paste-blend config on failure
                try {
                    ext.extendedPasteBlendV50SetWeight100().invoke(blendSetting, prevWeight100);
                    ext.extendedPasteBlendV50SettingSave().invoke(setting);
                } catch (RuntimeException | Error rollbackFailure) {
                    // @containment-exempt: fatal prioritized before rethrow
                    throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
                }
                throw failure;
            }
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
    }
}
