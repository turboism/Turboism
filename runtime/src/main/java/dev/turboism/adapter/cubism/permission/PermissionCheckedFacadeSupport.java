package dev.turboism.adapter.cubism.permission;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.psd.RuntimePsdExportService;
import dev.turboism.psd.RuntimePsdReplaceService;
import dev.turboism.sdk.cubism.event.EntityRenderingPropertyLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.model.PartPackageService;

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
     * Runs a model settings write through the session's {@link ModelSettingsLifecycleEvent}
     * coordinator when present.
     *
     * @param operation model settings operation
     * @param targetId target model identifier
     * @param writeAction underlying write action
     */
    default void runModelSettingsWrite(
            final ModelSettingsLifecycleEvent.Operation operation,
            final String targetId,
            final Runnable writeAction) {
        final EditorObjectLifecycleCoordinator lifecycle = editorObjectLifecycle();
        if (lifecycle == null) {
            writeAction.run();
            return;
        }
        lifecycle.modelSettings().run(operation, targetId, writeAction);
    }
}
