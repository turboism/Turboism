package dev.turboism.adapter.cubism.permission;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.psd.RuntimePsdExportService;
import dev.turboism.psd.RuntimePsdReplaceService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.model.PartPackageService;
import dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelSettingsLifecycleEvent;
import java.util.function.Supplier;

/**
 * Internal runtime bridge composing {@link CubismDomainPermissionSupport},
 * {@link CubismSemanticLifecycleSupport}, and facade-scoped service accessors for the
 * {@code PermissionChecked*} wrapper family across {@code adapter.cubism} and
 * {@code adapter.cubism.permission}. Not part of the public SDK contract.
 */
public interface PermissionCheckedFacadeSupport extends CubismDomainPermissionSupport, CubismSemanticLifecycleSupport {

    /**
     * Returns the owning plugin identifier for grant-bridge attribution.
     *
     * @return plugin identifier
     */
    String pluginId();

    /**
     * Returns the ownership token shared by animation wrapper instances under this facade.
     *
     * @return animation graph ownership token
     */
    Object animationGraphOwner();

    /**
     * Returns whether the facade's snapshot source is currently executing inside a batch scope.
     *
     * @return {@code true} if inside a source batch
     */
    boolean inSourceBatch();

    /**
     * Returns the editor object lifecycle coordinator.
     *
     * @return editor object lifecycle coordinator
     */
    EditorObjectLifecycleCoordinator editorObjectLifecycle();

    /**
     * Returns the part lifecycle coordinator.
     *
     * @return part lifecycle coordinator
     */
    PartLifecycleCoordinator partLifecycle();

    /**
     * Returns the parameter lifecycle coordinator.
     *
     * @return parameter lifecycle coordinator
     */
    ParameterLifecycleCoordinator parameterLifecycle();

    /**
     * Returns the permission-checked part package service for the facade.
     *
     * @return part package service
     */
    PartPackageService partPackages();

    /**
     * Returns the runtime PSD export service backing {@code model.psd()}.
     *
     * @return runtime PSD export service
     */
    RuntimePsdExportService psdExportService();

    /**
     * Returns the runtime PSD replace service backing {@code model.psd()}.
     *
     * @return runtime PSD replace service
     */
    RuntimePsdReplaceService psdReplaceService();

    /**
     * Runs an entity rendering/metadata property write through the session's
     * {@link EntityRenderingPropertyLifecycleEvent} coordinator when present.
     *
     * @param entityKind target entity kind
     * @param operation property write operation
     * @param targetId target entity identifier
     * @param writeAction underlying write action
     */
    default void runEntityRenderingPropertyWrite(
            final EntityRenderingPropertyLifecycleEvent.EntityKind entityKind,
            final EntityRenderingPropertyLifecycleEvent.Operation operation,
            final String targetId,
            final Runnable writeAction) {
        final EditorObjectLifecycleCoordinator lifecycle = editorObjectLifecycle();
        if (lifecycle == null) {
            writeAction.run();
            return;
        }
        lifecycle.entityRenderingProperties().run(entityKind, operation, targetId, writeAction);
    }

    /**
     * Runs a confirmed drawable rendering-property write through both
     * {@link EntityRenderingPropertyLifecycleEvent} and {@link CubismOperation} lifecycles.
     *
     * @param operation property write operation
     * @param semanticOperation semantic operation id
     * @param targetId target drawable identifier
     * @param writeAction underlying write action
     */
    default void runDrawableConfirmedPropertyWrite(
            final EntityRenderingPropertyLifecycleEvent.Operation operation,
            final CubismOperation semanticOperation,
            final String targetId,
            final Runnable writeAction) {
        runEntityRenderingPropertyWrite(
                EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                operation,
                targetId,
                () -> runSemanticConfirmed(semanticOperation, targetId, writeAction));
    }

    /**
     * Runs a state-compared drawable rendering-property write through both
     * {@link EntityRenderingPropertyLifecycleEvent} and {@link CubismOperation} lifecycles.
     *
     * @param operation property write operation
     * @param semanticOperation semantic Cubism operation
     * @param targetId target drawable identifier
     * @param stateReader snapshot reader used to detect changes
     * @param writeAction underlying write action
     */
    default void runDrawableSemanticPropertyWrite(
            final EntityRenderingPropertyLifecycleEvent.Operation operation,
            final CubismOperation semanticOperation,
            final String targetId,
            final Supplier<?> stateReader,
            final Runnable writeAction) {
        runEntityRenderingPropertyWrite(
                EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                operation,
                targetId,
                () -> runSemantic(semanticOperation, targetId, stateReader, writeAction));
    }

    /**
     * Creates a scoped drawable property writer for the given semantic operation and target id.
     *
     * @param semanticOperation semantic Cubism operation
     * @param targetId target drawable identifier
     * @return scoped drawable property writer
     */
    default DrawablePropertyWriter drawablePropertyWriter(
            final CubismOperation semanticOperation, final String targetId) {
        return new DrawablePropertyWriter(this, semanticOperation, targetId);
    }

    /**
     * Scoped helper for dispatching drawable property writes through both
     * {@link EntityRenderingPropertyLifecycleEvent} and {@link CubismOperation} lifecycles.
     *
     * @param facade backing facade support
     * @param semanticOperation semantic Cubism operation
     * @param targetId target drawable identifier
     */
    record DrawablePropertyWriter(
            PermissionCheckedFacadeSupport facade, CubismOperation semanticOperation, String targetId) {
        void confirmed(final EntityRenderingPropertyLifecycleEvent.Operation operation, final Runnable writeAction) {
            facade.runDrawableConfirmedPropertyWrite(operation, semanticOperation, targetId, writeAction);
        }

        void semantic(
                final EntityRenderingPropertyLifecycleEvent.Operation operation,
                final Supplier<?> stateReader,
                final Runnable writeAction) {
            facade.runDrawableSemanticPropertyWrite(operation, semanticOperation, targetId, stateReader, writeAction);
        }
    }

    /**
     * Runs a model settings write through the session's {@link ModelSettingsLifecycleEvent}
     * coordinator when present.
     *
     * @param operation model settings operation
     * @param targetId target model identifier
     * @param writeAction underlying write action
     */
    default void runModelSettingsWrite(
            final ModelSettingsLifecycleEvent.Operation operation, final String targetId, final Runnable writeAction) {
        final EditorObjectLifecycleCoordinator lifecycle = editorObjectLifecycle();
        if (lifecycle == null) {
            writeAction.run();
            return;
        }
        lifecycle.modelSettings().run(operation, targetId, writeAction);
    }
}
