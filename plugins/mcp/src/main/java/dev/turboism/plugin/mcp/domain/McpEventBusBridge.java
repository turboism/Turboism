package dev.turboism.plugin.mcp.domain;

import dev.turboism.plugin.mcp.domain.session.McpDiagnosticsDomain;
import dev.turboism.plugin.mcp.domain.session.McpPluginDevDomain;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.plugin.mcp.domain.session.command.McpHistoryCommandDomain;
import dev.turboism.plugin.mcp.domain.session.document.McpExternalAppLinkDomain;
import dev.turboism.plugin.mcp.domain.session.modeling.McpModelingSoloDomain;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain;
import dev.turboism.plugin.mcp.transport.McpEventBroker;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bridges typed Turboism {@link EventBus} callbacks directly into {@link McpEventBroker} resource
 * update notifications without timers or polling loops.
 */
public final class McpEventBusBridge implements AutoCloseable {

    private static final Set<String> DOCUMENT_RESOURCES = Set.of(
            McpProductionDomainCatalog.ACTIVE_DOCUMENT,
            McpProductionDomainCatalog.CANVAS_HINTS,
            McpProductionDomainCatalog.MODEL_OVERVIEW,
            McpProductionDomainCatalog.MODEL_HIERARCHY,
            McpProductionDomainCatalog.CLIP_MASKS,
            McpHistoryCommandDomain.HISTORY_RESOURCE,
            McpParameterDomain.PARAMETERS_URI,
            McpDiagnosticsDomain.MODEL_STATISTICS,
            McpDiagnosticsDomain.MODEL_TEXTURES,
            McpDiagnosticsDomain.PARAMETER_BINDINGS,
            McpModelingSoloDomain.SOLO_RESOURCE);

    private static final Set<String> HISTORY_RESOURCES = Set.of(
            McpHistoryCommandDomain.HISTORY_RESOURCE,
            McpProductionDomainCatalog.ACTIVE_DOCUMENT,
            McpProductionDomainCatalog.MODEL_OVERVIEW,
            McpProductionDomainCatalog.MODEL_HIERARCHY,
            McpProductionDomainCatalog.CLIP_MASKS,
            McpParameterDomain.PARAMETERS_URI,
            McpDiagnosticsDomain.MODEL_STATISTICS,
            McpDiagnosticsDomain.PARAMETER_BINDINGS);

    private static final Set<String> MODEL_UPDATE_RESOURCES = Set.of(
            McpProductionDomainCatalog.ACTIVE_DOCUMENT,
            McpProductionDomainCatalog.MODEL_OVERVIEW,
            McpProductionDomainCatalog.MODEL_HIERARCHY,
            McpProductionDomainCatalog.CLIP_MASKS,
            McpParameterDomain.PARAMETERS_URI,
            McpDiagnosticsDomain.MODEL_STATISTICS,
            McpDiagnosticsDomain.PARAMETER_BINDINGS);

    private static final Set<String> SELECTION_RESOURCES =
            Set.of(McpProductionDomainCatalog.ACTIVE_DOCUMENT, McpProductionDomainCatalog.MODEL_OVERVIEW);

    private static final Set<String> ATLAS_RESOURCES = Set.of(
            McpDiagnosticsDomain.MODEL_TEXTURES,
            McpDiagnosticsDomain.MODEL_STATISTICS,
            McpProductionDomainCatalog.ACTIVE_DOCUMENT);

    private static final Set<String> EXTERNAL_APP_RESOURCES = Set.of(McpExternalAppLinkDomain.STATUS_RESOURCE);

    private static final Set<String> PLUGIN_CATALOG_RESOURCES = Set.of(McpPluginDevDomain.CATALOG_RESOURCE);

    private static final Set<String> OW_VIEWER_RESOURCES = Set.of(McpProductionDomainCatalog.ACTIVE_DOCUMENT);

    private static final Set<String> MODELING_SOLO_RESOURCES = Set.of(McpModelingSoloDomain.SOLO_RESOURCE);

    private final List<Registration> registrations;
    private final AtomicBoolean closed = new AtomicBoolean();

    private McpEventBusBridge(final List<Registration> registrations) {
        this.registrations = List.copyOf(registrations);
    }

    /**
     * Subscribes the bridge to every event it mirrors into {@code broker}.
     *
     * <p>Each subscription is collected as soon as it is created, so a subscription that fails
     * partway through the sequence (permission denied, owner closing) closes the registrations
     * already created before the failure propagates.</p>
     *
     * @param eventBus the event bus
     * @param broker the broker
     * @return the attached bridge, whose {@link #close()} releases every subscription
     */
    public static McpEventBusBridge attach(final EventBus eventBus, final McpEventBroker broker) {
        Objects.requireNonNull(eventBus, "eventBus");
        Objects.requireNonNull(broker, "broker");
        final List<Registration> registrations = new ArrayList<>();
        try {
            registrations.add(eventBus.subscribe(ProjectDocumentLifecycleEvent.After.class, event -> {
                if (!event.succeeded()) {
                    return;
                }
                broker.publishResourceUpdated(DOCUMENT_RESOURCES);
                if (event.operation() != ProjectDocumentLifecycleEvent.Operation.SAVE) {
                    broker.publishResourceListChanged();
                }
            }));
            registrations.add(eventBus.subscribe(
                    HistoryLifecycleEvent.After.class, event -> broker.publishResourceUpdated(HISTORY_RESOURCES)));
            registrations.add(eventBus.subscribe(ModelUpdateEvent.After.class, event -> {
                if (!event.confirmed()) {
                    return;
                }
                broker.publishResourceUpdated(MODEL_UPDATE_RESOURCES);
            }));
            registrations.add(eventBus.subscribe(
                    SelectionChangedEvent.class, event -> broker.publishResourceUpdated(SELECTION_RESOURCES)));
            registrations.add(eventBus.subscribe(TextureAtlasLifecycleEvent.class, event -> {
                if (event instanceof TextureAtlasLifecycleEvent.After
                        || event.operation() == TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED) {
                    broker.publishResourceUpdated(ATLAS_RESOURCES);
                }
            }));
            registrations.add(eventBus.subscribe(
                    ExternalAppLinkStateChangedEvent.class,
                    event -> broker.publishResourceUpdated(EXTERNAL_APP_RESOURCES)));
            registrations.add(eventBus.subscribe(ExternalAppLinkLifecycleEvent.After.class, event -> {
                if (event.succeeded()) {
                    broker.publishResourceUpdated(EXTERNAL_APP_RESOURCES);
                }
            }));
            registrations.add(eventBus.subscribe(PluginLifecycleEvent.class, event -> {
                if (event.phase() == PluginLifecycleEvent.Phase.LOAD
                        || event.phase() == PluginLifecycleEvent.Phase.UNLOAD) {
                    broker.publishResourceUpdated(PLUGIN_CATALOG_RESOURCES);
                }
            }));
            registrations.add(eventBus.subscribe(OwViewerLifecycleEvent.After.class, event -> {
                if (event.succeeded()) {
                    broker.publishResourceUpdated(OW_VIEWER_RESOURCES);
                }
            }));
            registrations.add(eventBus.subscribe(
                    ModelingSoloStateChangedEvent.class,
                    event -> broker.publishResourceUpdated(MODELING_SOLO_RESOURCES)));
            return new McpEventBusBridge(registrations);
        } catch (Throwable failure) {
            closeAfterFailure(registrations, failure);
            throw failure;
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        closeBestEffort(registrations);
    }

    private static void closeAfterFailure(final List<? extends Registration> created, final Throwable failure) {
        Throwable primary = failure;
        for (int index = created.size() - 1; index >= 0; index--) {
            try {
                created.get(index).close();
            } catch (RuntimeException | Error cleanup) {
                // @containment-exempt: every remaining registration still closes below, and a fatal
                // cleanup failure is thrown as the primary failure instead of being swallowed.
                if (cleanup == primary) {
                    continue;
                }
                if (isFatal(cleanup) && !isFatal(primary)) {
                    cleanup.addSuppressed(primary);
                    primary = cleanup;
                } else {
                    primary.addSuppressed(cleanup);
                }
            }
        }
        if (primary instanceof Error fatal && primary != failure) {
            throw fatal;
        }
    }

    private static void closeBestEffort(final List<? extends Registration> registrations) {
        for (int index = registrations.size() - 1; index >= 0; index--) {
            try {
                registrations.get(index).close();
            } catch (RuntimeException ignored) {
                // Best-effort unsubscribe during transport shutdown.
            }
        }
    }

    private static boolean isFatal(final Throwable failure) {
        return failure instanceof VirtualMachineError || failure instanceof ThreadDeath;
    }
}
