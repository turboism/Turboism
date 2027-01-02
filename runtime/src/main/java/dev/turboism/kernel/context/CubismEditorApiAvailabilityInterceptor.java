package dev.turboism.kernel.context;

import dev.turboism.kernel.context.capability.CubismServicesBundle;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Applies exact Cubism Editor availability policy to one plugin's SDK object graph by delegating
 * to {@link SdkBoundaryProxy}.
 */
final class CubismEditorApiAvailabilityInterceptor {

    private final SdkBoundaryProxy boundaryProxy;

    CubismEditorApiAvailabilityInterceptor(final Supplier<Optional<String>> activeVersion) {
        this(activeVersion, Set::of, activeVersion);
    }

    CubismEditorApiAvailabilityInterceptor(
            final Supplier<Optional<String>> activeVersion, final Supplier<Set<String>> admittedCapabilities) {
        this(activeVersion, admittedCapabilities, activeVersion);
    }

    /**
     * @param activeVersion the host-declared version used for all version restrictions
     * @param admittedCapabilities the capability ids the active session admitted; an empty set
     *     fails every gated surface closed
     * @param admittedGeneration contract provenance supplied by the session; it cannot substitute
     *     for the host version in SDK restrictions
     */
    CubismEditorApiAvailabilityInterceptor(
            final Supplier<Optional<String>> activeVersion,
            final Supplier<Set<String>> admittedCapabilities,
            final Supplier<Optional<String>> admittedGeneration) {
        this.boundaryProxy = new SdkBoundaryProxy(BoundaryPolicy.forAvailability(
                new BoundaryPolicy.AvailabilityPolicy(activeVersion, admittedCapabilities, admittedGeneration)));
    }

    CubismContextServices intercept(final CubismContextServices services) {
        return intercept(services, boundaryProxy);
    }

    @SuppressWarnings("deprecation") // Retains deprecated PhysicsEditorService interception for plugin compatibility
    static CubismContextServices intercept(final CubismContextServices services, final SdkBoundaryProxy boundaryProxy) {
        Objects.requireNonNull(services, "services");
        Objects.requireNonNull(boundaryProxy, "boundaryProxy");
        return CubismContextServices.fromBundle(new CubismServicesBundle(
                boundaryProxy.wrap(services.cubismFacade(), dev.turboism.sdk.cubism.CubismFacade.class),
                boundaryProxy.wrap(
                        services.selectionQueryService(),
                        dev.turboism.sdk.cubism.service.query.SelectionQueryService.class),
                boundaryProxy.wrap(
                        services.modelHierarchyQueryService(),
                        dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService.class),
                boundaryProxy.wrap(
                        services.cubismReadCapabilityService(),
                        dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService.class),
                boundaryProxy.wrap(
                        services.modelObjectService(), dev.turboism.sdk.cubism.model.ModelObjectService.class),
                boundaryProxy.wrap(
                        services.modelSelectionService(), dev.turboism.sdk.cubism.model.ModelSelectionService.class),
                boundaryProxy.wrap(
                        services.bundle().physicsEditorService(),
                        dev.turboism.sdk.cubism.physics.PhysicsEditorService.class),
                boundaryProxy.wrap(
                        services.hostTableSurfaceService(), dev.turboism.sdk.ui.table.HostTableSurfaceService.class),
                boundaryProxy.wrap(
                        services.hostPanelSurfaceService(), dev.turboism.sdk.ui.surface.HostPanelSurfaceService.class),
                boundaryProxy.wrap(
                        services.cubismClipMaskService(),
                        dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.class),
                boundaryProxy.wrap(
                        services.editorCommandService(), dev.turboism.sdk.cubism.command.EditorCommandService.class),
                boundaryProxy.wrap(
                        services.backupService(), dev.turboism.sdk.cubism.backup.EditorAutoBackupService.class)));
    }

    <T> T wrapForTesting(final T value, final Class<T> sdkInterface) {
        return boundaryProxy.wrap(value, sdkInterface);
    }

    /**
     * Returns the delegate behind a boundary proxy, or the input unchanged.
     */
    static Object unwrap(final Object value) {
        return SdkBoundaryProxy.unwrap(value);
    }
}
