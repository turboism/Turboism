package dev.turboism.adapter.cubism.command;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.model.CubismModel;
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
        private volatile VerifiedValidationAndToolsCommandExecutor validationAndToolsExecutor;
        private volatile VerifiedModelingMeshCommandExecutor modelingMeshExecutor;
        private volatile Map<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> parameterizedExecutors;
        private volatile VerifiedEditorCommandAdapter.MeshEditCommandLifecycle boundMeshEditLifecycle;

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
                final EnumMap<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> map =
                        new EnumMap<>(EditorParameterizedCommand.class);
                for (VerifiedParameterizedCommandExecutor executor : List.of(
                        new VerifiedExternalAppCommandExecutor(currentSupport, externalAppResolver),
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
                        new VerifiedParameterSettingsCommandExecutor(
                                currentSupport,
                                extendedCommandResolver,
                                modelingCommandResolver,
                                editorModelResolver,
                                activeModelSupplier),
                        validationExecutor)) {
                    for (EditorParameterizedCommand command : executor.supportedCommands()) {
                        if (map.put(command, executor) != null) {
                            throw new IllegalStateException(
                                    "Duplicate parameterized command executor registered: " + command);
                        }
                    }
                }
                validationAndToolsExecutor = validationExecutor;
                modelingMeshExecutor = meshExecutor;
                parameterizedExecutors = Map.copyOf(map);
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

        @Override
        public void close() {
            final VerifiedCommandSupport currentSupport;
            synchronized (initLock) {
                closed = true;
                currentSupport = support;
                support = null;
                validationAndToolsExecutor = null;
                modelingMeshExecutor = null;
                parameterizedExecutors = null;
                boundMeshEditLifecycle = null;
            }
            if (currentSupport != null) currentSupport.close();
        }
    }
}
