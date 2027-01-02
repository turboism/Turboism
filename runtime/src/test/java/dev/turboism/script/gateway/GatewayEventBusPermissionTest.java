package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.diagnostics.PluginWorkBudgetEvent;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.kernel.context.BoundaryPolicy;
import dev.turboism.kernel.context.SdkBoundaryProxy;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableRow;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.test.plugin.FakePluginContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class GatewayEventBusPermissionTest {

    private static final String OWNER_ID = "exec:eventbus-perm-test";
    private static final String PLUGIN_ID = "dev.turboism.plugin.host";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);

    private static final List<String> HOST_PERMISSIONS = List.of(
            PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
            PermissionIds.TURBOISM_EVENT_PUBLISH,
            PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT,
            PermissionIds.TURBOISM_CUBISM_EDITOR_INTERCEPT,
            PermissionIds.TURBOISM_CUBISM_BACKUP_INTERCEPT,
            PermissionIds.TURBOISM_ACTION_INVOCATION_INTERCEPT,
            PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE,
            PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
            PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
            PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE,
            PermissionIds.TURBOISM_CUBISM_SELECTION_OBSERVE);

    private RuntimeScheduler scheduler;

    @AfterEach
    void shutdownScheduler() {
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    @Test
    void narrowContextReturnsNarrowedEventBusProxyNotHostPluginEventBus() {
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler());
        final PluginEventBus hostBus = createHostEventBus(broker);
        final PluginContext hostContext = hostContext(hostBus);

        final PluginContext narrowed =
                GatewayPermissionPolicy.narrowContext(hostContext, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE));

        final EventBus narrowedBus = narrowed.eventBus();
        assertNotSame(hostBus, narrowedBus, "narrowContext must not pass through host PluginEventBus");
        assertFalse(narrowedBus instanceof PluginEventBus, "narrowed EventBus must be a proxy wrapper");
        assertSame(narrowedBus, narrowed.eventBus(), "repeated eventBus() calls should return the same narrowed proxy");
    }

    @Test
    void narrowContextThroughSdkBoundaryNarrowableAlsoNarrowsEventBus() {
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler());
        final PluginEventBus hostBus = createHostEventBus(broker);
        final PluginContext boundaryContext =
                new SdkBoundaryProxy(BoundaryPolicy.create(null, null)).wrap(hostContext(hostBus), PluginContext.class);

        final PluginContext narrowed =
                GatewayPermissionPolicy.narrowContext(boundaryContext, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE));

        final EventBus narrowedBus = narrowed.eventBus();
        assertNotSame(hostBus, narrowedBus, "SdkBoundaryNarrowable narrowing must not pass through host EventBus");
        assertNotSame(
                hostBus,
                SdkBoundaryProxy.unwrap(narrowedBus),
                "unwrapping narrowed SdkBoundaryProxy EventBus must not expose raw host PluginEventBus");
        assertSame(narrowedBus, narrowed.eventBus(), "repeated eventBus() calls should return the same narrowed proxy");
        assertThrows(
                CubismPermissionException.class,
                () -> narrowedBus.subscribe(ProjectFileLifecycleEvent.BeforeVeto.class, e -> {}),
                "narrowed SdkBoundaryProxy EventBus must reject unauthorized BeforeVeto subscriptions");
    }

    @Test
    void narrowedEventBusRejectsUnauthorizedBeforeVetoAndDomainSubscriptionsAcrossOverloads() {
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler());
        final PluginEventBus hostBus = createHostEventBus(broker);
        final PluginContext hostContext = hostContext(hostBus);

        final EventBus subscribeOnlyBus = GatewayPermissionPolicy.narrowContext(
                        hostContext, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE))
                .eventBus();

        final List<Class<? extends EventBus.TurboismEvent>> protectedTypes = List.of(
                ProjectFileLifecycleEvent.BeforeVeto.class,
                EditorExitEvent.BeforeVeto.class,
                BackupLifecycleEvent.BeforeVeto.class,
                ActionInvocationEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.modeling.ArtPathLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.modeling.AliasLifecycleEvent.BeforeVeto.class,
                dev.turboism.sdk.cubism.modeling.GlueLifecycleEvent.BeforeVeto.class,
                PluginConfigChangedEvent.Before.class,
                SelectionChangedEvent.class,
                BackupCompletedEvent.class);

        for (final Class<? extends EventBus.TurboismEvent> type : protectedTypes) {
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlyBus.subscribe(type, ignored -> {}),
                    "2-arg subscribe must reject " + type.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlyBus.subscribe(type, EventPriority.HIGH, ignored -> {}),
                    "3-arg priority subscribe must reject " + type.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlyBus.subscribe(type, EventThreadAffinity.ASYNC, ignored -> {}),
                    "3-arg affinity subscribe must reject " + type.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlyBus.subscribe(
                            type, EventPriority.HIGH, EventThreadAffinity.ASYNC, ignored -> {}),
                    "4-arg subscribe must reject " + type.getName());
        }

        // Publish and publishCustom must be rejected without TURBOISM_EVENT_PUBLISH
        assertThrows(CubismPermissionException.class, () -> subscribeOnlyBus.publish(new UnprivilegedEvent("probe")));
        assertThrows(CubismPermissionException.class, () -> subscribeOnlyBus.publishCustom("demo", Map.of()));

        // Without TURBOISM_EVENT_SUBSCRIBE, root subscribe and subscribeCustom must also be rejected
        final EventBus noPermBus =
                GatewayPermissionPolicy.narrowContext(hostContext, Set.of()).eventBus();
        assertThrows(
                CubismPermissionException.class,
                () -> noPermBus.subscribe(EventBus.TurboismEvent.class, ignored -> {}));
        assertThrows(
                CubismPermissionException.class,
                () -> noPermBus.subscribeCustom("dev.example.provider", "demo", ignored -> {}));
        assertThrows(
                CubismPermissionException.class,
                () -> noPermBus.subscribeCustom("dev.example.provider", "demo", EventPriority.NORMAL, ignored -> {}));
        assertThrows(
                CubismPermissionException.class,
                () -> noPermBus.subscribeCustom(
                        "dev.example.provider", "demo", EventThreadAffinity.ASYNC, ignored -> {}));
        assertThrows(
                CubismPermissionException.class,
                () -> noPermBus.subscribeCustom(
                        "dev.example.provider",
                        "demo",
                        EventPriority.NORMAL,
                        EventThreadAffinity.ASYNC,
                        ignored -> {}));
    }

    @Test
    void narrowedSupertypeSubscriptionsFilterUnauthorizedBeforeVetoAndDomainEvents() throws Exception {
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler());
        final PluginEventOwnerKey owner = broker.pluginOwner(PLUGIN_ID);
        final PluginEventBus hostBus = new PluginEventBus(broker, owner, hostPermissionChecker());
        final PluginContext hostContext = hostContext(hostBus);

        final EventBus narrowedBus = GatewayPermissionPolicy.narrowContext(
                        hostContext, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE))
                .eventBus();

        final List<EventBus.TurboismEvent> rootObserved = new CopyOnWriteArrayList<>();
        final List<CancellableEvent> cancellableObserved = new CopyOnWriteArrayList<>();
        final CountDownLatch unprivilegedDelivered = new CountDownLatch(1);

        final Registration rootReg = narrowedBus.subscribe(EventBus.TurboismEvent.class, event -> {
            rootObserved.add(event);
            if (event instanceof CancellableEvent cancellable) {
                cancellable.cancel("should never run");
            }
            if (event instanceof UnprivilegedEvent) {
                unprivilegedDelivered.countDown();
            }
        });
        final Registration cancellableReg = narrowedBus.subscribe(CancellableEvent.class, event -> {
            cancellableObserved.add(event);
            event.cancel("should never run");
        });

        try {
            assertTrue(publishProjectVeto(broker).isEmpty(), "unauthorized narrowed listener must not veto project");
            assertTrue(publishEditorExitVeto(broker).isEmpty(), "unauthorized narrowed listener must not veto exit");
            assertTrue(publishBackupVeto(broker).isEmpty(), "unauthorized narrowed listener must not veto backup");
            assertTrue(publishActionVeto(broker).isEmpty(), "unauthorized narrowed listener must not veto action");
            assertTrue(
                    publishConfigBeforeVeto(broker).isEmpty(), "unauthorized narrowed listener must not veto config");

            broker.publishRuntime(new BackupCompletedEvent(42L, List.of(), List.of()));
            final UnprivilegedEvent allowed = new UnprivilegedEvent("ok");
            broker.publishRuntime(allowed);

            assertTrue(unprivilegedDelivered.await(5, TimeUnit.SECONDS), "unprivileged event must still be delivered");
            awaitMailbox(broker, owner);

            assertEquals(List.of(allowed), rootObserved, "root listener must receive only permitted events");
            assertTrue(cancellableObserved.isEmpty(), "CancellableEvent listener must receive no unauthorized vetoes");
        } finally {
            rootReg.close();
            cancellableReg.close();
        }
    }

    @Test
    void authorizedNarrowedSessionCanVetoPermittedBeforeVetoOnly() {
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler());
        final PluginEventBus hostBus = createHostEventBus(broker);
        final PluginContext hostContext = hostContext(hostBus);

        final EventBus projectInterceptBus = GatewayPermissionPolicy.narrowContext(
                        hostContext,
                        Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT))
                .eventBus();

        final List<Class<?>> cancellableSeen = new CopyOnWriteArrayList<>();
        final Registration broadReg =
                projectInterceptBus.subscribe(CancellableEvent.class, event -> cancellableSeen.add(event.getClass()));
        final Registration projectReg = projectInterceptBus.subscribe(
                ProjectFileLifecycleEvent.BeforeVeto.class, event -> event.cancel("compliance policy"));

        try {
            final Optional<String> projectVeto = publishProjectVeto(broker);
            assertEquals(Optional.of("compliance policy"), projectVeto);

            // Other three BeforeVeto types must remain denied on direct subscription and filtered on broad subscription
            assertThrows(
                    CubismPermissionException.class,
                    () -> projectInterceptBus.subscribe(EditorExitEvent.BeforeVeto.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> projectInterceptBus.subscribe(BackupLifecycleEvent.BeforeVeto.class, ignored -> {}));
            assertThrows(
                    CubismPermissionException.class,
                    () -> projectInterceptBus.subscribe(ActionInvocationEvent.BeforeVeto.class, ignored -> {}));

            assertTrue(publishEditorExitVeto(broker).isEmpty());
            assertTrue(publishBackupVeto(broker).isEmpty());
            assertTrue(publishActionVeto(broker).isEmpty());
            assertEquals(List.of(ProjectFileLifecycleEvent.BeforeVeto.class), cancellableSeen);
        } finally {
            projectReg.close();
            broadReg.close();
        }
    }

    @Test
    void checkReceiverPermissionsEnforcesCancelAndMutatorPermissionsViaCatalog() {
        final ProjectFileLifecycleEvent.BeforeVeto projectVeto =
                new ProjectFileLifecycleEvent.BeforeVeto(sampleProjectOp());
        final EditorExitEvent.BeforeVeto editorVeto = new EditorExitEvent.BeforeVeto(sampleEditorSnapshot());
        final BackupLifecycleEvent.BeforeVeto backupVeto = new BackupLifecycleEvent.BeforeVeto("backupNow");
        final ActionInvocationEvent.BeforeVeto actionVeto = new ActionInvocationEvent.BeforeVeto(
                new ActionInvocationEvent("dev.example.p", "act.1", Optional.empty(), false, false));
        final PluginConfigChangedEvent.Before configBefore =
                new PluginConfigChangedEvent.Before("dev.example.p", "config.json", Optional.empty());
        final ParameterValueEvent.Before paramBefore = new ParameterValueEvent.Before(new TestParameter(), 0.5F, 0.5F);

        // Even holding MODEL_WRITE + EVENT_SUBSCRIBE must NOT permit cancel on the four BeforeVeto events
        final Set<String> basePlusModelWrite =
                Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);

        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        projectVeto, "cancel", 1, false, basePlusModelWrite, true));
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        editorVeto, "cancel", 1, false, basePlusModelWrite, true));
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        backupVeto, "cancel", 1, false, basePlusModelWrite, true));
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        actionVeto, "cancel", 1, false, basePlusModelWrite, true));
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        configBefore, "cancel", 1, false, basePlusModelWrite, true));

        // Each event allows cancel() when granted its exact catalog permission
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                projectVeto, "cancel", 1, false, Set.of(PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT), true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                editorVeto, "cancel", 1, false, Set.of(PermissionIds.TURBOISM_CUBISM_EDITOR_INTERCEPT), true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                backupVeto, "cancel", 1, false, Set.of(PermissionIds.TURBOISM_CUBISM_BACKUP_INTERCEPT), true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                actionVeto, "cancel", 1, false, Set.of(PermissionIds.TURBOISM_ACTION_INVOCATION_INTERCEPT), true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                configBefore, "cancel", 1, false, Set.of(PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE), true));

        // Cubism transform events preserve MODEL_INTERCEPT or MODEL_WRITE compatibility for both set* and cancel
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        paramBefore, "setValue", 1, false, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE), true));
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        paramBefore, "cancel", 1, false, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE), true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                paramBefore, "setValue", 1, false, Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT), true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                paramBefore, "setValue", 1, false, Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE), true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                paramBefore, "cancel", 1, false, Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT), true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                paramBefore, "cancel", 1, false, Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE), true));

        // Read-only methods on BeforeVeto payloads remain allowed
        assertDoesNotThrow(() ->
                GatewayPermissionPolicy.checkReceiverPermissions(projectVeto, "isCancelled", 0, true, Set.of(), true));
        assertDoesNotThrow(() -> GatewayPermissionPolicy.checkReceiverPermissions(
                projectVeto, "cancellationReason", 0, true, Set.of(), true));
    }

    @Test
    void hostJavaPluginPermissionsAndDeliveryAreNotPollutedByNarrowedSession() throws Exception {
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler());
        final PluginEventOwnerKey owner = broker.pluginOwner(PLUGIN_ID);
        final PluginEventBus hostBus = new PluginEventBus(broker, owner, hostPermissionChecker());
        final PluginContext hostContext = hostContext(hostBus);

        final AtomicInteger hostProjectVetoCount = new AtomicInteger();
        final CountDownLatch hostBackupReceived = new CountDownLatch(1);
        final Registration hostVetoReg = hostBus.subscribe(
                ProjectFileLifecycleEvent.BeforeVeto.class, ignored -> hostProjectVetoCount.incrementAndGet());
        final Registration hostWildcardReg = hostBus.subscribe(EventBus.TurboismEvent.class, event -> {
            if (event instanceof BackupCompletedEvent) {
                hostBackupReceived.countDown();
            }
        });

        // Open a narrowed session on the same host context / owner key
        final EventBus narrowedBus = GatewayPermissionPolicy.narrowContext(
                        hostContext, Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE))
                .eventBus();
        final AtomicInteger narrowedHits = new AtomicInteger();
        final Registration narrowedRootReg =
                narrowedBus.subscribe(EventBus.TurboismEvent.class, ignored -> narrowedHits.incrementAndGet());
        final Registration narrowedCancellableReg =
                narrowedBus.subscribe(CancellableEvent.class, ignored -> narrowedHits.incrementAndGet());

        Registration hostEditorReg = null;
        try {
            // Host plugin must still be able to subscribe to protected events after narrowed session creation
            hostEditorReg = hostBus.subscribe(EditorExitEvent.BeforeVeto.class, ignored -> {});

            publishProjectVeto(broker);
            broker.publishRuntime(new BackupCompletedEvent(99L, List.of(), List.of()));

            assertTrue(
                    hostBackupReceived.await(5, TimeUnit.SECONDS), "host wildcard listener must still receive backup");
            awaitMailbox(broker, owner);

            assertEquals(1, hostProjectVetoCount.get(), "host BeforeVeto listener must still receive project veto");
            assertEquals(0, narrowedHits.get(), "narrowed listeners must not receive unauthorized events");
        } finally {
            if (hostEditorReg != null) {
                hostEditorReg.close();
            }
            narrowedCancellableReg.close();
            narrowedRootReg.close();
            hostWildcardReg.close();
            hostVetoReg.close();
        }
    }

    @Test
    void gatewaySessionHandleOverloadEnforcesNarrowedEventBusAndCancelPermissions() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler());
            final PluginEventBus hostBus = createHostEventBus(broker);
            final PluginContext hostContext = hostContext(hostBus, scope);

            final RecordingDispatchTable dispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final PythonSdkGatewaySession narrowedSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    hostContext,
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));

            final PluginContext effectiveContext =
                    (PluginContext) handles.resolve(OWNER_ID, narrowedSession.rootContextHandleId());
            final EventBus narrowedBus = effectiveContext.eventBus();
            assertNotSame(hostBus, narrowedBus);

            final long narrowedBusHandle = handles.register(OWNER_ID, narrowedBus, EventBus.class.getName());
            final long rawHostBusHandle = handles.register(OWNER_ID, hostBus, EventBus.class.getName());
            final Map<String, Object> vetoClassWire =
                    Map.of("$cls", ProjectFileLifecycleEvent.BeforeVeto.class.getName());
            final Map<String, Object> callbackWire = Map.of("$cb", 1L);

            // Both narrowed and directly registered raw EventBus handles must reject unauthorized BeforeVeto subscribe
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedSession.handleOverload(
                            EventBus.class.getName(),
                            "subscribe",
                            narrowedBusHandle,
                            List.of(
                                    vetoClassWire,
                                    Map.of("$e", EventPriority.class.getName(), "v", "NORMAL"),
                                    callbackWire)));
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedSession.handleOverload(
                            EventBus.class.getName(),
                            "subscribe",
                            rawHostBusHandle,
                            List.of(
                                    vetoClassWire,
                                    Map.of("$e", EventPriority.class.getName(), "v", "NORMAL"),
                                    callbackWire)));

            // Direct handleInvoke (2-arg subscribe) must also reject unauthorized BeforeVeto subscribe
            final int subscribeMethodId =
                    dispatcher.resolveMethodId(EventBus.class.getName(), "subscribe", new Object[0], narrowedSession);
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedSession.handleInvoke(
                            subscribeMethodId, rawHostBusHandle, List.of(vetoClassWire, callbackWire)));

            // Unmapped EventBus method must fail closed on narrowed session
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedSession.handleOverload(
                            EventBus.class.getName(), "reportAsyncSubscriberFailure", narrowedBusHandle, List.of("x")));

            // Calling cancel() on a BeforeVeto event handle without *_INTERCEPT must fail closed
            final ProjectFileLifecycleEvent.BeforeVeto projectVeto =
                    new ProjectFileLifecycleEvent.BeforeVeto(sampleProjectOp());
            final long vetoHandle =
                    handles.register(OWNER_ID, projectVeto, ProjectFileLifecycleEvent.BeforeVeto.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedSession.handleOverload(
                            ProjectFileLifecycleEvent.BeforeVeto.class.getName(),
                            "cancel",
                            vetoHandle,
                            List.of("unauthorized veto")));
            assertEquals(0, dispatcher.invocations.size(), "denied calls must never reach dispatcher");

            // A narrowed session granted TURBOISM_CUBISM_PROJECT_INTERCEPT may invoke cancel()
            final RecordingDispatchTable allowedDispatcher = new RecordingDispatchTable();
            final ObjectHandleRegistry allowedHandles = new ObjectHandleRegistry();
            allowedHandles.openBucket(OWNER_ID, scope);
            final PythonSdkGatewaySession allowedSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    hostContext,
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT),
                    allowedHandles,
                    allowedDispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long allowedVetoHandle = allowedHandles.register(
                    OWNER_ID, projectVeto, ProjectFileLifecycleEvent.BeforeVeto.class.getName());
            assertEquals(
                    "ok:cancel",
                    allowedSession.handleOverload(
                            ProjectFileLifecycleEvent.BeforeVeto.class.getName(),
                            "cancel",
                            allowedVetoHandle,
                            List.of("authorized veto")));
        } finally {
            scope.close();
        }
    }

    @Test
    void narrowedEventBusSurfaceDeliveryEnforcesSessionModelWriteNotHostPluginGrant() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler());
            final PluginEventBus hostBus = createHostEventBus(broker);
            final PluginContext hostContext = hostContext(hostBus, scope);

            final AtomicInteger tableWrites = new AtomicInteger();
            final AtomicInteger panelWrites = new AtomicInteger();
            final HostTableSurface rawTable = recordingTableSurface("physics-groups", tableWrites);
            final HostPanelSurface rawPanel = recordingPanelSurface("physics-sim-params", panelWrites);

            // (a) Narrowed EVENT_SUBSCRIBE + MODEL_OBSERVE session must allow reads and deny writes
            // even though the hosting plugin holds TURBOISM_CUBISM_MODEL_WRITE.
            final String observeOwner = "exec:surface-observe-only";
            final ObjectHandleRegistry observeHandles = new ObjectHandleRegistry();
            observeHandles.openBucket(observeOwner, scope);
            final AtomicReference<Map<?, ?>> observeTableEventWire = new AtomicReference<>();
            final AtomicReference<Map<?, ?>> observePanelEventWire = new AtomicReference<>();
            final CountDownLatch observeDelivered = new CountDownLatch(2);
            final PythonSdkGatewaySession observeSession = new PythonSdkGatewaySession(
                    observeOwner,
                    hostContext,
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE),
                    observeHandles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {
                        if (cb == 101) {
                            observeTableEventWire.set((Map<?, ?>) args.get(0));
                            observeDelivered.countDown();
                        } else if (cb == 102) {
                            observePanelEventWire.set((Map<?, ?>) args.get(0));
                            observeDelivered.countDown();
                        }
                    },
                    Duration.ofSeconds(3));

            final PluginContext observeContext =
                    (PluginContext) observeHandles.resolve(observeOwner, observeSession.rootContextHandleId());
            final long observeBusHandle =
                    observeHandles.register(observeOwner, observeContext.eventBus(), EventBus.class.getName());
            observeSession.handleOverload(
                    EventBus.class.getName(),
                    "subscribe",
                    observeBusHandle,
                    List.of(Map.of("$cls", HostTableEvent.class.getName()), Map.of("$cb", 101)));
            observeSession.handleOverload(
                    EventBus.class.getName(),
                    "subscribe",
                    observeBusHandle,
                    List.of(Map.of("$cls", HostPanelSurfaceEvent.class.getName()), Map.of("$cb", 102)));

            // (b) Narrowed session with MODEL_WRITE is allowed to read and mutate surfaces.
            final String writeOwner = "exec:surface-observe-and-write";
            final ObjectHandleRegistry writeHandles = new ObjectHandleRegistry();
            writeHandles.openBucket(writeOwner, scope);
            final AtomicReference<Map<?, ?>> writeTableEventWire = new AtomicReference<>();
            final AtomicReference<Map<?, ?>> writePanelEventWire = new AtomicReference<>();
            final CountDownLatch writeDelivered = new CountDownLatch(2);
            final PythonSdkGatewaySession writeSession = new PythonSdkGatewaySession(
                    writeOwner,
                    hostContext,
                    Set.of(
                            PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                            PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    writeHandles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {
                        if (cb == 201) {
                            writeTableEventWire.set((Map<?, ?>) args.get(0));
                            writeDelivered.countDown();
                        } else if (cb == 202) {
                            writePanelEventWire.set((Map<?, ?>) args.get(0));
                            writeDelivered.countDown();
                        }
                    },
                    Duration.ofSeconds(3));

            final PluginContext writeContext =
                    (PluginContext) writeHandles.resolve(writeOwner, writeSession.rootContextHandleId());
            final long writeBusHandle =
                    writeHandles.register(writeOwner, writeContext.eventBus(), EventBus.class.getName());
            writeSession.handleOverload(
                    EventBus.class.getName(),
                    "subscribe",
                    writeBusHandle,
                    List.of(Map.of("$cls", HostTableEvent.class.getName()), Map.of("$cb", 201)));
            writeSession.handleOverload(
                    EventBus.class.getName(),
                    "subscribe",
                    writeBusHandle,
                    List.of(Map.of("$cls", HostPanelSurfaceEvent.class.getName()), Map.of("$cb", 202)));

            broker.publishRuntime(new HostTableEvent(HostTableEvent.Kind.OPENED, rawTable));
            broker.publishRuntime(new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, rawPanel));

            assertTrue(observeDelivered.await(5, TimeUnit.SECONDS), "observe session must receive surface events");
            assertTrue(writeDelivered.await(5, TimeUnit.SECONDS), "write session must receive surface events");

            final long observeTableHandle = extractSurfaceHandleId(observeTableEventWire.get());
            final long observePanelHandle = extractSurfaceHandleId(observePanelEventWire.get());
            assertNotSame(rawTable, observeHandles.resolve(observeOwner, observeTableHandle));
            assertNotSame(rawPanel, observeHandles.resolve(observeOwner, observePanelHandle));

            // Observe-only session reads succeed.
            assertEquals(
                    "physics-groups",
                    observeSession.handleOverload(
                            HostTableSurface.class.getName(), "tableId", observeTableHandle, List.of()));
            assertEquals(
                    "scope-1",
                    observeSession.handleOverload(
                            HostTableSurface.class.getName(), "scopeId", observeTableHandle, List.of()));
            assertEquals(
                    List.of(),
                    observeSession.handleOverload(
                            HostTableSurface.class.getName(), "rows", observeTableHandle, List.of()));
            assertEquals(
                    "physics-sim-params",
                    observeSession.handleOverload(
                            HostPanelSurface.class.getName(), "surfaceId", observePanelHandle, List.of()));
            assertEquals(
                    null,
                    observeSession.handleOverload(
                            HostPanelSurface.class.getName(), "physicsParameterState", observePanelHandle, List.of()));

            // Observe-only session writes are denied against session permissions (no host-grant bypass).
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeSession.handleOverload(
                            HostTableSurface.class.getName(),
                            "applyRowEnabledStates",
                            observeTableHandle,
                            List.of(Map.of("row-1", Boolean.TRUE))));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeSession.handleOverload(
                            HostTableSurface.class.getName(),
                            "setColumnHeaderCheckBox",
                            observeTableHandle,
                            List.of(
                                    0,
                                    Map.of("$e", HeaderCheckState.class.getName(), "v", "SELECTED"),
                                    Map.of("$cb", 301))));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeSession.handleOverload(
                            HostTableSurface.class.getName(),
                            "updateColumnHeaderCheckBox",
                            observeTableHandle,
                            List.of(0, Map.of("$e", HeaderCheckState.class.getName(), "v", "UNSELECTED"))));
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeSession.handleOverload(
                            HostPanelSurface.class.getName(),
                            "attachSectionedContent",
                            observePanelHandle,
                            List.of(
                                    Map.of("$e", SlotPosition.class.getName(), "v", "TOP"),
                                    List.of(),
                                    Map.of("$cb", 302))));
            final long dummyRegHandle =
                    observeHandles.register(observeOwner, (Registration) () -> {}, Registration.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> observeSession.handleOverload(
                            HostPanelSurface.class.getName(),
                            "updateSectionedContent",
                            observePanelHandle,
                            List.of(Map.of("$h", dummyRegHandle), List.of())));
            assertEquals(0, tableWrites.get(), "denied observe-only writes must not reach HostTableSurface");
            assertEquals(0, panelWrites.get(), "denied observe-only writes must not reach HostPanelSurface");

            // Session with MODEL_WRITE may read and execute mutating surface methods.
            final long writeTableHandle = extractSurfaceHandleId(writeTableEventWire.get());
            final long writePanelHandle = extractSurfaceHandleId(writePanelEventWire.get());
            assertEquals(
                    "physics-groups",
                    writeSession.handleOverload(
                            HostTableSurface.class.getName(), "tableId", writeTableHandle, List.of()));
            writeSession.handleOverload(
                    HostTableSurface.class.getName(),
                    "applyRowEnabledStates",
                    writeTableHandle,
                    List.of(Map.of("row-1", Boolean.TRUE)));
            writeSession.handleOverload(
                    HostTableSurface.class.getName(),
                    "updateColumnHeaderCheckBox",
                    writeTableHandle,
                    List.of(0, Map.of("$e", HeaderCheckState.class.getName(), "v", "SELECTED")));
            final Map<?, ?> attachedRegWire = (Map<?, ?>) writeSession.handleOverload(
                    HostPanelSurface.class.getName(),
                    "attachSectionedContent",
                    writePanelHandle,
                    List.of(Map.of("$e", SlotPosition.class.getName(), "v", "TOP"), List.of(), Map.of("$cb", 303)));
            writeSession.handleOverload(
                    HostPanelSurface.class.getName(),
                    "updateSectionedContent",
                    writePanelHandle,
                    List.of(attachedRegWire, List.of()));
            assertEquals(2, tableWrites.get());
            assertEquals(2, panelWrites.get());
        } finally {
            scope.close();
        }
    }

    @Test
    void standaloneEventSubscriberPropagatesScopeAndSessionGatesHostSurfaceWrites() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler());
            final PluginEventBus hostBus = createHostEventBus(broker);
            final PluginContext hostContext = hostContext(hostBus, scope);

            final AtomicInteger tableWrites = new AtomicInteger();
            final HostTableSurface rawTable = recordingTableSurface("physics-groups", tableWrites);

            // Observe-only standalone @subscribe_event session (host plugin holds MODEL_WRITE).
            final String observeOwner = "plugin:standalone-observe";
            final ObjectHandleRegistry observeHandles = new ObjectHandleRegistry();
            observeHandles.openBucket(observeOwner, scope);
            final AtomicReference<Map<?, ?>> observeEventWire = new AtomicReference<>();
            final CountDownLatch observeDelivered = new CountDownLatch(1);
            final PythonSdkGatewaySession observeSession = new PythonSdkGatewaySession(
                    observeOwner,
                    hostContext,
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE),
                    observeHandles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {
                        observeEventWire.set((Map<?, ?>) args.get(0));
                        observeDelivered.countDown();
                    },
                    Duration.ofSeconds(3));

            // Observe + write standalone @subscribe_event session.
            final String writeOwner = "plugin:standalone-write";
            final ObjectHandleRegistry writeHandles = new ObjectHandleRegistry();
            writeHandles.openBucket(writeOwner, scope);
            final AtomicReference<Map<?, ?>> writeEventWire = new AtomicReference<>();
            final CountDownLatch writeDelivered = new CountDownLatch(1);
            final PythonSdkGatewaySession writeSession = new PythonSdkGatewaySession(
                    writeOwner,
                    hostContext,
                    Set.of(
                            PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                            PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                            PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    writeHandles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {
                        writeEventWire.set((Map<?, ?>) args.get(0));
                        writeDelivered.countDown();
                    },
                    Duration.ofSeconds(3));

            // Mirror PythonHostManager.registerStandaloneEventSubscribers delivering via hostBus.
            final Registration observeReg = hostBus.subscribe(HostTableEvent.class, event -> {
                try {
                    observeSession.invokeEventSubscriberCallback(1, "standalone.on_table_observe", event);
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            });
            final Registration writeReg = hostBus.subscribe(HostTableEvent.class, event -> {
                try {
                    writeSession.invokeEventSubscriberCallback(2, "standalone.on_table_write", event);
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            });
            try {
                broker.publishRuntime(new HostTableEvent(HostTableEvent.Kind.OPENED, rawTable));

                assertTrue(observeDelivered.await(5, TimeUnit.SECONDS), "standalone observe subscriber must fire");
                assertTrue(writeDelivered.await(5, TimeUnit.SECONDS), "standalone write subscriber must fire");

                final long observeSurfaceHandle = extractSurfaceHandleId(observeEventWire.get());
                assertNotNull(
                        observeHandles.capabilityScopeOf(observeOwner, observeSurfaceHandle),
                        "standalone @subscribe_event must propagate capability scope to surface handles");
                assertEquals(
                        "physics-groups",
                        observeSession.handleOverload(
                                HostTableSurface.class.getName(), "tableId", observeSurfaceHandle, List.of()));
                assertEquals(
                        List.of(),
                        observeSession.handleOverload(
                                HostTableSurface.class.getName(), "rows", observeSurfaceHandle, List.of()));
                assertThrows(
                        CubismPermissionException.class,
                        () -> observeSession.handleOverload(
                                HostTableSurface.class.getName(),
                                "applyRowEnabledStates",
                                observeSurfaceHandle,
                                List.of(Map.of("row-1", Boolean.TRUE))));
                assertEquals(0, tableWrites.get(), "standalone observe-only session must not mutate HostTableSurface");

                final long writeSurfaceHandle = extractSurfaceHandleId(writeEventWire.get());
                assertNotNull(
                        writeHandles.capabilityScopeOf(writeOwner, writeSurfaceHandle),
                        "standalone @subscribe_event must propagate capability scope to surface handles");
                assertEquals(
                        "physics-groups",
                        writeSession.handleOverload(
                                HostTableSurface.class.getName(), "tableId", writeSurfaceHandle, List.of()));
                writeSession.handleOverload(
                        HostTableSurface.class.getName(),
                        "applyRowEnabledStates",
                        writeSurfaceHandle,
                        List.of(Map.of("row-1", Boolean.TRUE)));
                assertEquals(1, tableWrites.get(), "standalone session with MODEL_WRITE may mutate HostTableSurface");
            } finally {
                writeReg.close();
                observeReg.close();
            }
        } finally {
            scope.close();
        }
    }

    private static long extractSurfaceHandleId(final Map<?, ?> encodedEventRecord) {
        assertNotNull(encodedEventRecord, "encoded event record must not be null");
        final Map<?, ?> fields = (Map<?, ?>) encodedEventRecord.get("f");
        assertNotNull(fields, "encoded event record must contain fields map");
        final Map<?, ?> surfaceWire = (Map<?, ?>) fields.get("surface");
        assertNotNull(surfaceWire, "encoded event record must contain surface handle");
        return ((Number) surfaceWire.get("$h")).longValue();
    }

    private static HostTableSurface recordingTableSurface(final String tableId, final AtomicInteger writeCount) {
        return new HostTableSurface() {
            @Override
            public String tableId() {
                return tableId;
            }

            @Override
            public String scopeId() {
                return "scope-1";
            }

            @Override
            public List<HostTableRow> rows() {
                return List.of();
            }

            @Override
            public Registration setColumnHeaderCheckBox(
                    final int columnIndex, final HeaderCheckState state, final Runnable onClick) {
                writeCount.incrementAndGet();
                return () -> {};
            }

            @Override
            public void updateColumnHeaderCheckBox(final int columnIndex, final HeaderCheckState state) {
                writeCount.incrementAndGet();
            }

            @Override
            public Registration subscribeRowChanges(final Consumer<List<HostTableRow>> listener) {
                return () -> {};
            }

            @Override
            public void applyRowEnabledStates(final Map<String, Boolean> desiredStates) {
                writeCount.incrementAndGet();
            }
        };
    }

    private static HostPanelSurface recordingPanelSurface(final String surfaceId, final AtomicInteger writeCount) {
        return new HostPanelSurface() {
            @Override
            public String surfaceId() {
                return surfaceId;
            }

            @Override
            public Registration attachSectionedContent(
                    final SlotPosition position,
                    final List<HostPanelSection> sections,
                    final Consumer<String> onSectionHeaderClick) {
                writeCount.incrementAndGet();
                return () -> {};
            }

            @Override
            public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {
                writeCount.incrementAndGet();
            }

            @Override
            public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
                return Optional.empty();
            }

            @Override
            public Registration subscribePhysicsParameterState(
                    final Consumer<PhysicsSimulatorParameterState> listener) {
                return () -> {};
            }
        };
    }

    private PluginEventBus createHostEventBus(final RuntimeEventBroker broker) {
        return new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), hostPermissionChecker());
    }

    private static PermissionChecker hostPermissionChecker() {
        return GatewayPermissionPolicy.checkerForPermissionIds(Set.copyOf(HOST_PERMISSIONS));
    }

    private static PluginContext hostContext(final PluginEventBus hostBus) {
        return FakePluginContext.builder()
                .eventBus(hostBus)
                .permissions(HOST_PERMISSIONS.stream()
                        .map(GatewayEventBusPermissionTest::perm)
                        .toList())
                .build();
    }

    private static PluginContext hostContext(final PluginEventBus hostBus, final DisposableScope scope) {
        return FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(hostBus)
                .permissions(HOST_PERMISSIONS.stream()
                        .map(GatewayEventBusPermissionTest::perm)
                        .toList())
                .build();
    }

    private static PluginPermission perm(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "application";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    private static ProjectFileOperation sampleProjectOp() {
        return new ProjectFileOperation(
                ProjectContentKind.MODEL, ProjectFileOperationType.SAVE, Optional.empty(), "ModelA", Optional.empty());
    }

    private static EditorLifecycleSnapshot sampleEditorSnapshot() {
        return new EditorLifecycleSnapshot("0.0.0-test", CLOCK.instant());
    }

    private static Optional<String> publishProjectVeto(final RuntimeEventBroker broker) {
        return broker.publishRuntimeCancellableScoped(ProjectFileLifecycleEvent.BeforeVeto.class, () -> {
            final ProjectFileLifecycleEvent.BeforeVeto.Callback cb =
                    ProjectFileLifecycleEvent.BeforeVeto.openCallback(sampleProjectOp());
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public CancellableEvent event() {
                    return cb.event();
                }

                @Override
                public void close() {
                    cb.close();
                }
            };
        });
    }

    private static Optional<String> publishEditorExitVeto(final RuntimeEventBroker broker) {
        return broker.publishRuntimeCancellableScoped(EditorExitEvent.BeforeVeto.class, () -> {
            final EditorExitEvent.BeforeVeto.Callback cb =
                    EditorExitEvent.BeforeVeto.openCallback(sampleEditorSnapshot());
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public CancellableEvent event() {
                    return cb.event();
                }

                @Override
                public void close() {
                    cb.close();
                }
            };
        });
    }

    private static Optional<String> publishBackupVeto(final RuntimeEventBroker broker) {
        return broker.publishRuntimeCancellableScoped(BackupLifecycleEvent.BeforeVeto.class, () -> {
            final BackupLifecycleEvent.BeforeVeto.Callback cb =
                    BackupLifecycleEvent.BeforeVeto.openCallback("backupNow");
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public CancellableEvent event() {
                    return cb.event();
                }

                @Override
                public void close() {
                    cb.close();
                }
            };
        });
    }

    private static Optional<String> publishActionVeto(final RuntimeEventBroker broker) {
        return broker.publishRuntimeCancellableScoped(ActionInvocationEvent.BeforeVeto.class, () -> {
            final ActionInvocationEvent.BeforeVeto.Callback cb = ActionInvocationEvent.BeforeVeto.openCallback(
                    new ActionInvocationEvent("dev.example.p", "act.1", Optional.empty(), false, false));
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public CancellableEvent event() {
                    return cb.event();
                }

                @Override
                public void close() {
                    cb.close();
                }
            };
        });
    }

    private static Optional<String> publishConfigBeforeVeto(final RuntimeEventBroker broker) {
        return broker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
            final PluginConfigChangedEvent.Before.Callback cb =
                    PluginConfigChangedEvent.Before.openCallback("dev.example.target", "config.json", Optional.empty());
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public CancellableEvent event() {
                    return cb.event();
                }

                @Override
                public void close() {
                    cb.close();
                }
            };
        });
    }

    private void awaitMailbox(final RuntimeEventBroker broker, final PluginEventOwnerKey owner)
            throws InterruptedException {
        final CountDownLatch drained = new CountDownLatch(1);
        final Registration barrier = broker.subscribe(owner, Barrier.class, ignored -> drained.countDown());
        try {
            broker.publish(owner, new Barrier());
            assertTrue(drained.await(5, TimeUnit.SECONDS), "owner mailbox must drain");
        } finally {
            barrier.close();
        }
    }

    private RuntimeScheduler scheduler() {
        final List<PluginWorkBudgetEvent> events = new CopyOnWriteArrayList<>();
        scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(), new PluginWorkExecutorRegistry(1, 4, events::add, CLOCK), events::add);
        return scheduler;
    }

    private static final class RecordingDispatchTable implements SdkDispatchTable {
        final List<String> invocations = new CopyOnWriteArrayList<>();
        private final List<String> registeredMembers = new CopyOnWriteArrayList<>();

        @Override
        public String memberName(final int methodId) {
            return registeredMembers.get(methodId);
        }

        @Override
        public boolean requiresUiThread(final int methodId) {
            return false;
        }

        @Override
        public boolean isReadOnly(final int methodId) {
            return false;
        }

        @Override
        public Object invoke(
                final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge) {
            final String member = registeredMembers.get(methodId);
            invocations.add(member);
            return "ok:" + member;
        }

        @Override
        public int resolveMethodId(
                final String ownerBinaryName,
                final String memberName,
                final Object[] wireArgs,
                final SdkValueBridge bridge) {
            int idx = registeredMembers.indexOf(memberName);
            if (idx < 0) {
                idx = registeredMembers.size();
                registeredMembers.add(memberName);
            }
            return idx;
        }

        @Override
        public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) {
            return null;
        }

        @Override
        public Object decodeValueType(
                final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge) {
            return wirePayload;
        }

        @Override
        public Class<?> resolveSdkClass(final String binaryName) {
            try {
                return Class.forName(binaryName);
            } catch (ClassNotFoundException e) {
                return Object.class;
            }
        }
    }

    private static final class TestParameter implements Parameter {
        @Override
        public ParameterId id() {
            return new ParameterId("ParamAngleX");
        }

        @Override
        public float getValue() {
            return 0.5F;
        }

        @Override
        public float getMinimumValue() {
            return -30.0F;
        }

        @Override
        public float getMaximumValue() {
            return 30.0F;
        }

        @Override
        public float getDefaultValue() {
            return 0.0F;
        }

        @Override
        public void setValue(final float value) {}
    }

    public record UnprivilegedEvent(String value) implements EventBus.TurboismEvent {}

    public record Barrier() implements EventBus.TurboismEvent {}
}
