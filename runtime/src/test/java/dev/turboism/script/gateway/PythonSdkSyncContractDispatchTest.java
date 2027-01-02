package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeEventContractCatalog;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.appearance.AppearanceBase;
import dev.turboism.sdk.appearance.AppearanceChangedEvent;
import dev.turboism.sdk.appearance.AppearanceStatus;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.DeformerLockEvent;
import dev.turboism.sdk.cubism.event.DeformerOpacityEvent;
import dev.turboism.sdk.cubism.event.DeformerVisibilityEvent;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.DrawableLockEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.DrawableVisibilityEvent;
import dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerFormEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus;
import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.DeformerHooks;
import dev.turboism.sdk.cubism.hook.DrawableHooks;
import dev.turboism.sdk.cubism.hook.EditorLifecycleHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.cubism.hook.ParameterHooks;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying that {@link PythonSdkGatewaySession} dispatches immutable {@code Before}
 * observation events and the 46 observation {@code void} hooks asynchronously with telemetry
 * metadata, while keeping the 13 mutable object-state {@code Before} transforms,
 * {@link PluginConfigChangedEvent.Before}, the 13 synchronous {@code void} lifecycle/pre-operation
 * hooks, and the 13 non-{@code void} transform {@code before*} hooks synchronous.
 */
final class PythonSdkSyncContractDispatchTest {

    @Test
    void immutableBeforeObservationEventsDispatchAsynchronouslyWithTelemetryMetadataAndAreEdtSafe() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {}, Duration.ofMillis(75));
            final var owner = broker.admit("test.async.before");
            owner.activate();
            final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, eventBus, asyncCalls, syncCalls);

            @SuppressWarnings("unchecked")
            final Consumer<EventBus.TurboismEvent> listener = session.fromWire(Map.of("$cb", 501), Consumer.class);

            final CubismOperationEvent op = new CubismOperationEvent(
                    1L, CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
            final List<EventBus.TurboismEvent> immutableBeforeEvents = allReadOnlyBeforeObservationEvents();
            final Set<Class<? extends EventBus.TurboismEvent>> testedBeforeTypes = immutableBeforeEvents.stream()
                    .map(EventBus.TurboismEvent::getClass)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            assertEquals(RuntimeEventContractCatalog.readOnlyBeforeObservationTypes(), testedBeforeTypes);

            for (final EventBus.TurboismEvent event : immutableBeforeEvents) {
                listener.accept(event);
            }

            assertEquals(0, syncCalls.get(), "Immutable Before observation events must never invoke sync dispatch");
            assertEquals(immutableBeforeEvents.size(), asyncCalls.size());
            for (int i = 0; i < immutableBeforeEvents.size(); i++) {
                final AsyncCall call = asyncCalls.get(i);
                assertEquals(immutableBeforeEvents.get(i).getClass().getName(), call.eventTypeName());
                assertEquals(Duration.ofMillis(75).toNanos(), call.slowThresholdNanos());
            }

            // Dispatching an immutable Before observation on Swing EDT must succeed without throwing.
            final AtomicReference<Throwable> edtError = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    listener.accept(new CubismOperationLifecycleEvent.Before(op));
                } catch (Throwable failure) {
                    edtError.set(failure);
                }
            });
            assertNull(edtError.get());
            assertEquals(0, syncCalls.get());
            assertEquals(immutableBeforeEvents.size() + 1, asyncCalls.size());
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void allThirteenSyncVoidAndTransformHooksDispatchSynchronouslyAndFortySixObserveHooksDispatchAsyncWithTelemetry()
            throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {}, Duration.ofMillis(75));
            final var owner = broker.admit("test.sync.void.hooks");
            owner.activate();
            final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, eventBus, asyncCalls, syncCalls);

            final List<Method> syncVoidHooks = new ArrayList<>();
            final List<Method> asyncObserveHooks = new ArrayList<>();
            for (final Class<?> hookInterface : List.of(
                    SemanticOperationHooks.class,
                    ModelFileHooks.class,
                    AnimationFileHooks.class,
                    EditorLifecycleHooks.class,
                    ParameterHooks.class,
                    PartHooks.class,
                    DrawableHooks.class,
                    DeformerHooks.class)) {
                for (final Method m : hookInterface.getMethods()) {
                    final CubismHookDispatchCatalog.DispatchMode mode = CubismHookDispatchCatalog.classify(m);
                    if (mode == CubismHookDispatchCatalog.DispatchMode.SYNC_VOID) {
                        syncVoidHooks.add(m);
                    } else if (mode == CubismHookDispatchCatalog.DispatchMode.ASYNC_OBSERVE) {
                        asyncObserveHooks.add(m);
                    }
                }
            }
            assertEquals(13, syncVoidHooks.size());
            assertEquals(46, asyncObserveHooks.size());

            for (int i = 0; i < syncVoidHooks.size(); i++) {
                final Method hook = syncVoidHooks.get(i);
                final Object result = session.invokeHookCallback(hook, 600 + i, new Object[hook.getParameterCount()]);
                assertNull(result);
            }
            assertEquals(13, syncCalls.get(), "All 13 synchronous void hooks must dispatch synchronously");
            assertEquals(0, asyncCalls.size());

            for (int i = 0; i < asyncObserveHooks.size(); i++) {
                final Method hook = asyncObserveHooks.get(i);
                final Object result = session.invokeHookCallback(hook, 650 + i, new Object[hook.getParameterCount()]);
                assertNull(result);
            }
            assertEquals(13, syncCalls.get());
            assertEquals(46, asyncCalls.size(), "All 46 async observation void hooks must dispatch asynchronously");
            for (int i = 0; i < asyncObserveHooks.size(); i++) {
                final AsyncCall call = asyncCalls.get(i);
                assertEquals(CubismHookDispatchCatalog.diagnosticName(asyncObserveHooks.get(i)), call.eventTypeName());
                assertEquals(Duration.ofMillis(75).toNanos(), call.slowThresholdNanos());
            }

            // Collect all 13 non-void transform before* hooks across Parameter/Part/Drawable/Deformer hook interfaces.
            final List<Method> transformBeforeHooks = new ArrayList<>();
            for (final Class<?> hookInterface :
                    List.of(ParameterHooks.class, PartHooks.class, DrawableHooks.class, DeformerHooks.class)) {
                for (final Method m : hookInterface.getMethods()) {
                    if (m.getName().startsWith("before")) {
                        transformBeforeHooks.add(m);
                    }
                }
            }
            assertEquals(13, transformBeforeHooks.size());

            for (int i = 0; i < transformBeforeHooks.size(); i++) {
                final Method hook = transformBeforeHooks.get(i);
                final Object[] args = new Object[hook.getParameterCount()];
                final Object returned = session.invokeHookCallback(hook, 700 + i, args);
                if (hook.getReturnType() == float.class) {
                    assertEquals(0.42f, ((Float) returned).floatValue(), 1e-5f);
                } else if (hook.getReturnType() == boolean.class) {
                    assertEquals(Boolean.TRUE, returned);
                } else if (hook.getReturnType() == String.class) {
                    assertEquals("renamed", returned);
                }
            }
            assertEquals(
                    26,
                    syncCalls.get(),
                    "All 13 sync void hooks and 13 non-void transform before* hooks must dispatch synchronously");
            assertEquals(46, asyncCalls.size());
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void allThirteenTransformBeforeEventsAndCancellableEventDispatchSynchronously() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, null, asyncCalls, syncCalls);

            // Verify all 13 object-state Before transform types trigger sync dispatch on a typed callback interface.
            final List<Class<? extends EventBus.TurboismEvent>> syncTypes = List.of(
                    ParameterValueEvent.Before.class,
                    PartOpacityEvent.Before.class,
                    PartNameEvent.Before.class,
                    DrawableOpacityEvent.Before.class,
                    DrawableVisibilityEvent.Before.class,
                    DrawableLockEvent.Before.class,
                    DrawableGeometryEvent.Before.class,
                    DeformerOpacityEvent.Before.class,
                    DeformerVisibilityEvent.Before.class,
                    DeformerLockEvent.Before.class,
                    WarpDeformerGridEvent.Before.class,
                    RotationDeformerBaseAngleEvent.Before.class,
                    RotationDeformerFormEvent.Before.class);
            assertEquals(RuntimeEventContractCatalog.synchronousTransformBeforeTypes(), Set.copyOf(syncTypes));

            // Test via Consumer<EventBus.TurboismEvent> with real PluginConfigChangedEvent.Before and
            // ParameterValueEvent.Before
            @SuppressWarnings("unchecked")
            final Consumer<EventBus.TurboismEvent> consumer = session.fromWire(Map.of("$cb", 801), Consumer.class);
            final PluginConfigChangedEvent.Before configBefore =
                    new PluginConfigChangedEvent.Before("test.plugin", "config.json", Optional.empty());
            consumer.accept(configBefore);
            assertEquals(1, syncCalls.get());
            assertEquals(0, asyncCalls.size());

            // Test every one of the 13 transform Before types via ParameterValueEvent.Before & typed sink proxies
            final Object paramProxy = Proxy.newProxyInstance(
                    dev.turboism.sdk.cubism.model.Parameter.class.getClassLoader(),
                    new Class<?>[] {dev.turboism.sdk.cubism.model.Parameter.class},
                    (proxy, method, args) -> null);
            final ParameterValueEvent.Before paramBefore =
                    new ParameterValueEvent.Before((dev.turboism.sdk.cubism.model.Parameter) paramProxy, 0.25f, 0.5f);
            consumer.accept(paramBefore);
            assertEquals(2, syncCalls.get());
            assertEquals(0, asyncCalls.size());

            // Verify every transform Before type is classified synchronous by the authoritative catalog.
            for (final Class<? extends EventBus.TurboismEvent> syncType : syncTypes) {
                assertTrue(
                        RuntimeEventContractCatalog.isSynchronousEventType(syncType),
                        () -> "Expected synchronous classification for " + syncType.getName());
            }
            assertNotNull(session);
        } finally {
            scope.close();
        }
    }

    @Test
    void allBeforeVetoEventsDispatchSynchronouslyWithinCallbackScopeAndRejectPostCloseCancel() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket("owner-veto-sync", scope);
            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final AtomicReference<Thread> callbackThread = new AtomicReference<>();
            final AtomicReference<dev.turboism.sdk.event.CancellableEvent> capturedEvent = new AtomicReference<>();
            final AtomicReference<String> cancelReasonToApply = new AtomicReference<>();

            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                    asyncCalls.add(new AsyncCall(callbackId, null, null, 0L));
                }

                @Override
                public Object sendSyncCallback(
                        final int callbackId,
                        final String methodName,
                        final long rootContextHandleId,
                        final List<Object> wireArgs,
                        final Duration timeout) {
                    syncCalls.incrementAndGet();
                    callbackThread.set(Thread.currentThread());
                    final Map<?, ?> ref = (Map<?, ?>) wireArgs.get(0);
                    final long handleId = ((Number) ref.get("$h")).longValue();
                    final dev.turboism.sdk.event.CancellableEvent event =
                            (dev.turboism.sdk.event.CancellableEvent) handles.resolve("owner-veto-sync", handleId);
                    capturedEvent.set(event);
                    event.cancel(cancelReasonToApply.get());
                    return null;
                }
            };

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of())
                    .build();
            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    "owner-veto-sync",
                    context,
                    Set.of(),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    sender,
                    Duration.ofSeconds(3),
                    Duration.ofMillis(250));

            @SuppressWarnings("unchecked")
            final Consumer<EventBus.TurboismEvent> consumer = session.fromWire(Map.of("$cb", 901), Consumer.class);
            final Set<Class<? extends EventBus.TurboismEvent>> testedVetoTypes = new java.util.LinkedHashSet<>();
            final Thread callerThread = Thread.currentThread();

            // 1. ProjectFileLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.class);
            final var projectOp = new dev.turboism.sdk.cubism.ProjectFileOperation(
                    dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                    dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                    Optional.empty(),
                    "ModelA",
                    Optional.empty());
            cancelReasonToApply.set("project-save-vetoed");
            try (var cb = dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.openCallback(projectOp)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("project-save-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 2. EditorExitEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.class);
            final var editorSnapshot = new EditorLifecycleSnapshot("test-host", java.time.Instant.EPOCH);
            cancelReasonToApply.set("editor-exit-vetoed");
            try (var cb = dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.openCallback(editorSnapshot)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("editor-exit-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 3. BackupLifecycleEvent.BeforeVeto
            testedVetoTypes.add(BackupLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("backup-pass-vetoed");
            try (var cb = BackupLifecycleEvent.BeforeVeto.openCallback("backupNow")) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("backup-pass-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 4. ActionInvocationEvent.BeforeVeto
            testedVetoTypes.add(ActionInvocationEvent.BeforeVeto.class);
            final var actionInvocation =
                    new ActionInvocationEvent("dev.example.p", "act.1", Optional.empty(), false, false);
            cancelReasonToApply.set("action-invoke-vetoed");
            try (var cb = ActionInvocationEvent.BeforeVeto.openCallback(actionInvocation)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("action-invoke-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 5. EditSessionLifecycleEvent.BeforeVeto
            testedVetoTypes.add(EditSessionLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("edit-session-vetoed");
            try (var cb = EditSessionLifecycleEvent.BeforeVeto.openCallback(
                    EditSessionLifecycleEvent.Kind.OPEN, new DocumentId("doc-1"), "dev.example.p", Optional.empty())) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("edit-session-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 6. TemporaryDeformLifecycleEvent.BeforeVeto
            testedVetoTypes.add(TemporaryDeformLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("temporary-deform-vetoed");
            try (var cb = TemporaryDeformLifecycleEvent.BeforeVeto.openCallback(
                    TemporaryDeformLifecycleEvent.Kind.ACTIVATE, "dev.example.p", "brush", "dev.example.p#1:brush")) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("temporary-deform-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 7. ExportLifecycleEvent.BeforeVeto
            testedVetoTypes.add(ExportLifecycleEvent.BeforeVeto.class);
            final var exportDescriptor = new ExportLifecycleEvent.Descriptor(
                    ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                    ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    Optional.of("doc-1"),
                    Optional.of("model-1"),
                    Optional.of("hero.moc3"),
                    Optional.empty());
            cancelReasonToApply.set("export-vetoed");
            try (var cb = ExportLifecycleEvent.BeforeVeto.openCallback(exportDescriptor)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("export-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 7b. ImportLifecycleEvent.BeforeVeto
            testedVetoTypes.add(ImportLifecycleEvent.BeforeVeto.class);
            final var importDescriptor = new ImportLifecycleEvent.Descriptor(
                    ImportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                    ImportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                    Optional.of("doc-1"),
                    Optional.of("model-1"),
                    Optional.of("eyes.cmp3"),
                    Optional.empty(),
                    false);
            cancelReasonToApply.set("import-vetoed");
            try (var cb = ImportLifecycleEvent.BeforeVeto.openCallback(importDescriptor)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("import-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 8. ExternalAppLinkLifecycleEvent.BeforeVeto
            testedVetoTypes.add(ExternalAppLinkLifecycleEvent.BeforeVeto.class);
            final var externalAppDescriptor =
                    ExternalAppLinkLifecycleEvent.Descriptor.simple(ExternalAppLinkLifecycleEvent.Operation.STOP);
            cancelReasonToApply.set("external-app-link-vetoed");
            try (var cb = ExternalAppLinkLifecycleEvent.BeforeVeto.openCallback(
                    externalAppDescriptor, ExternalAppLinkStatus.unavailable())) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("external-app-link-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 9. HistoryLifecycleEvent.BeforeVeto
            testedVetoTypes.add(HistoryLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("history-vetoed");
            try (var cb =
                    HistoryLifecycleEvent.BeforeVeto.openCallback(HistoryLifecycleEvent.Kind.UNDO, Optional.empty())) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("history-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 10. EditorClipboardLifecycleEvent.BeforeVeto
            testedVetoTypes.add(EditorClipboardLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("clipboard-vetoed");
            try (var cb = EditorClipboardLifecycleEvent.BeforeVeto.openCallback(
                    EditorClipboardLifecycleEvent.Operation.COPY)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("clipboard-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 11. TextureAtlasLifecycleEvent.BeforeVeto
            testedVetoTypes.add(TextureAtlasLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("texture-atlas-vetoed");
            try (var cb = TextureAtlasLifecycleEvent.BeforeVeto.openCallback(
                    TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, Optional.empty())) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("texture-atlas-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 12. ModelObjectLifecycleEvent.BeforeVeto
            testedVetoTypes.add(ModelObjectLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("model-object-vetoed");
            try (var cb = ModelObjectLifecycleEvent.BeforeVeto.openCallback(
                    ModelObjectLifecycleEvent.Operation.CREATE,
                    ModelObjectKind.PART,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty())) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("model-object-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 13. AuthoringTransactionLifecycleEvent.BeforeVeto
            testedVetoTypes.add(AuthoringTransactionLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("authoring-tx-vetoed");
            try (var cb = AuthoringTransactionLifecycleEvent.BeforeVeto.openCallback(
                    AuthoringTransactionLifecycleEvent.Kind.EXECUTE, "dev.example.p", "tx-1")) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("authoring-tx-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 14. PhysicsSettingsLifecycleEvent.BeforeVeto
            testedVetoTypes.add(PhysicsSettingsLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("physics-settings-vetoed");
            try (var cb = PhysicsSettingsLifecycleEvent.BeforeVeto.openCallback(
                    PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 1, 60)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("physics-settings-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 14b. PhysicsSimulatorLifecycleEvent.BeforeVeto
            testedVetoTypes.add(PhysicsSimulatorLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("physics-simulator-vetoed");
            try (var cb = PhysicsSimulatorLifecycleEvent.BeforeVeto.openCallback(
                    PhysicsSimulatorLifecycleEvent.Operation.CREATE_PRESET, Optional.of("PresetA"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("physics-simulator-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 15. PhysicsBakeLifecycleEvent.BeforeVeto
            testedVetoTypes.add(PhysicsBakeLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("physics-bake-vetoed");
            try (var cb = PhysicsBakeLifecycleEvent.BeforeVeto.openCallback(
                    PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.empty())) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("physics-bake-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 16. ModelTemplateLifecycleEvent.BeforeVeto
            testedVetoTypes.add(ModelTemplateLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("model-template-vetoed");
            try (var cb = ModelTemplateLifecycleEvent.BeforeVeto.openCallback(
                    ModelTemplateLifecycleEvent.Operation.APPLY, "tpl-1")) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("model-template-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 17. MeshEditLifecycleEvent.BeforeVeto
            testedVetoTypes.add(MeshEditLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("mesh-edit-vetoed");
            try (var cb =
                    MeshEditLifecycleEvent.BeforeVeto.openCallback(MeshEditLifecycleEvent.Operation.ADD_POINTS, 2)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("mesh-edit-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 18. PsdTextureReplaceLifecycleEvent.BeforeVeto
            testedVetoTypes.add(PsdTextureReplaceLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("psd-replace-vetoed");
            try (var cb = PsdTextureReplaceLifecycleEvent.BeforeVeto.openCallback(
                    PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                    "model-1",
                    new RawImageId("raw-1"),
                    "source.psd")) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("psd-replace-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 18b. ModelImageLifecycleEvent.BeforeVeto
            testedVetoTypes.add(ModelImageLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("model-image-vetoed");
            try (var cb = ModelImageLifecycleEvent.BeforeVeto.openCallback(
                    ModelImageLifecycleEvent.Operation.ADD_MODEL_IMAGE_GROUP,
                    "model-1",
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of("Head"),
                    Optional.empty(),
                    Optional.empty())) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("model-image-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 19. AnimationResourceLifecycleEvent.BeforeVeto
            testedVetoTypes.add(AnimationResourceLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("animation-resource-vetoed");
            try (var cb = AnimationResourceLifecycleEvent.BeforeVeto.openCallback(
                    AnimationResourceLifecycleEvent.Operation.RENAME_RESOURCE,
                    Optional.of("res-guid-1"),
                    Optional.empty(),
                    Optional.of("Hero.cmo3"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(
                        Optional.of("animation-resource-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 20. ParameterStructureLifecycleEvent.BeforeVeto
            testedVetoTypes.add(ParameterStructureLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("parameter-structure-vetoed");
            try (var cb = ParameterStructureLifecycleEvent.BeforeVeto.openCallback(
                    ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                    "model-1",
                    List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamNew")),
                    Optional.empty(),
                    Optional.empty())) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(
                        Optional.of("parameter-structure-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // ParameterControllerLifecycleEvent.BeforeVeto
            testedVetoTypes.add(ParameterControllerLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("parameter-controller-vetoed");
            try (var cb = ParameterControllerLifecycleEvent.BeforeVeto.openCallback(
                    ParameterControllerLifecycleEvent.Operation.UPSERT_CONTROLLER,
                    "model-1",
                    ParameterControllerLifecycleEvent.ScopeKind.MODEL,
                    "model-1",
                    List.of("ctrl-1"),
                    Optional.empty(),
                    Optional.empty())) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(
                        Optional.of("parameter-controller-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 21. ShapeCopyPasteLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("shape-copy-paste-vetoed");
            try (var cb = dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent.Operation.BLEND_PASTE,
                    Optional.of("blend"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("shape-copy-paste-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 22. AnimationParameterBookmarkLifecycleEvent.BeforeVeto
            testedVetoTypes.add(
                    dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("animation-parameter-bookmark-vetoed");
            try (var cb =
                    dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent.BeforeVeto.openCallback(
                            dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent.Operation
                                    .CREATE_LABEL,
                            Optional.of("bm-1"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(
                        Optional.of("animation-parameter-bookmark-vetoed"),
                        cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 22b. AnimationParameterGroupLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("animation-parameter-group-vetoed");
            try (var cb = dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent.Operation
                            .CREATE_FRAME_STEP_ATTRIBUTE,
                    Optional.of("track-1"),
                    Optional.of("ParamGroup1"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(
                        Optional.of("animation-parameter-group-vetoed"),
                        cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 23. OwViewerLifecycleEvent.BeforeVeto
            testedVetoTypes.add(OwViewerLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("ow-viewer-vetoed");
            try (var cb = OwViewerLifecycleEvent.BeforeVeto.openCallback(
                    OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT, Optional.of("model.model3.json"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("ow-viewer-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 24. MirrorRelationLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("mirror-relation-vetoed");
            try (var cb = dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent.Operation.SYNC_NOW,
                    "model-1",
                    Optional.of("rel-1"),
                    Optional.of("sync"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("mirror-relation-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 25. DocumentArchiveLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("archive-vetoed");
            final var archiveDescriptor = new dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.Descriptor(
                    dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.Operation.WRITE,
                    Optional.of("doc-1"),
                    Optional.of("test.ns"),
                    Optional.of("hero.cmo3"),
                    Optional.empty(),
                    Optional.empty());
            try (var cb = dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.BeforeVeto.openCallback(
                    archiveDescriptor)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("archive-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 26. WorkspaceLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("workspace-vetoed");
            final var workspaceTransition = new dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent(
                    dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.Operation.SWITCH,
                    Optional.of(new dev.turboism.sdk.ui.workspace.WorkspaceId("animation")),
                    new dev.turboism.sdk.ui.workspace.WorkspaceStatus(
                            dev.turboism.sdk.ui.workspace.WorkspaceStatus.Availability.UNAVAILABLE,
                            Optional.empty(),
                            List.of(),
                            Optional.empty()));
            try (var cb = dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.BeforeVeto.openCallback(
                    workspaceTransition)) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("workspace-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 27. DeformBrushLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("deform-brush-vetoed");
            try (var cb = dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.Operation.UPDATE_SETTINGS,
                    dev.turboism.sdk.cubism.deformbrush.DeformBrushKind.DEFORM,
                    Optional.of("radius"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("deform-brush-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 28. ModelingGuideLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("modeling-guide-vetoed");
            try (var cb = dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.Operation.SET_ANGLE,
                    Optional.of(dev.turboism.sdk.cubism.guide.GuideId.of("guide-1")),
                    Optional.of(45.0f),
                    Optional.empty(),
                    Optional.of("angle"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("modeling-guide-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 29. ArtMeshMirrorLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("art-mesh-mirror-vetoed");
            try (var cb = dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.Operation.SET_ENABLED,
                    Optional.of(Boolean.TRUE),
                    Optional.of("enable"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("art-mesh-mirror-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 30. ModelingTempSnapshotLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("temp-snapshot-vetoed");
            try (var cb = dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.Operation.SAVE,
                    0,
                    Optional.of("slot=0"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("temp-snapshot-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 31. ModelingSoloLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("modeling-solo-vetoed");
            try (var cb = dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.Operation.SET_ACTIVE,
                    Optional.of("active=true"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("modeling-solo-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 32. DeformPathLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("deform-path-vetoed");
            try (var cb = dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.Operation.UPDATE_POINTS,
                    dev.turboism.sdk.cubism.deformpath.DeformPathService.TargetType.ART_MESH,
                    "ArtMeshHair",
                    Optional.of("curve-1"),
                    4,
                    true,
                    Optional.of("points"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("deform-path-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 33. ModelExtensionLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("model-extension-vetoed");
            try (var cb = dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.Operation.APPLY_AUTO_YURE_BINDING,
                    "model-1",
                    dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.ExtensionKind.AUTO_YURE,
                    Optional.of("D_HAIR:ParamHair"),
                    Optional.of("apply"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("model-extension-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 34. BlendShapeLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("blend-shape-vetoed");
            try (var cb = dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.Operation.WRITE_GEOMETRY,
                    "model-1",
                    dev.turboism.sdk.cubism.model.ParameterBindingTarget.artMesh(
                            new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshFace")),
                    new dev.turboism.sdk.cubism.id.ParameterId("ParamSmile"),
                    Optional.of(1.0F))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("blend-shape-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            // 35. ModelingCommandLifecycleEvent.BeforeVeto
            testedVetoTypes.add(dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.BeforeVeto.class);
            cancelReasonToApply.set("modeling-command-vetoed");
            try (var cb = dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.BeforeVeto.openCallback(
                    dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Operation.MODEL_SETTING,
                    Optional.of("1024x1024"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("modeling-command-vetoed"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            for (final Class<? extends EventBus.TurboismEvent> vetoType : testedVetoTypes) {
                assertTrue(
                        RuntimeEventContractCatalog.isSynchronousEventType(vetoType),
                        () -> "Expected synchronous classification for " + vetoType.getName());
            }
            assertEquals(RuntimeEventContractCatalog.beforeVetoEventTypes(), testedVetoTypes);
            assertEquals(testedVetoTypes.size(), syncCalls.get(), "All BeforeVeto events must dispatch synchronously");
            assertEquals(0, asyncCalls.size(), "BeforeVeto events must never dispatch asynchronously");
        } finally {
            scope.close();
        }
    }

    @Test
    void newModelObjectAndParameterRenameBeforeVetoOperationsDispatchSynchronously() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final AtomicReference<String> cancelReasonToApply = new AtomicReference<>("vetoed");
            final AtomicReference<dev.turboism.sdk.event.CancellableEvent> capturedEvent = new AtomicReference<>();
            final AtomicReference<Thread> callbackThread = new AtomicReference<>();
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket("owner-new-veto-ops", scope);
            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                    asyncCalls.add(new AsyncCall(callbackId, null, null, 0L));
                }

                @Override
                public Object sendSyncCallback(
                        final int callbackId,
                        final String methodName,
                        final long rootContextHandleId,
                        final List<Object> wireArgs,
                        final Duration timeout) {
                    syncCalls.incrementAndGet();
                    callbackThread.set(Thread.currentThread());
                    final Map<?, ?> ref = (Map<?, ?>) wireArgs.get(0);
                    final long handleId = ((Number) ref.get("$h")).longValue();
                    final dev.turboism.sdk.event.CancellableEvent event =
                            (dev.turboism.sdk.event.CancellableEvent) handles.resolve("owner-new-veto-ops", handleId);
                    capturedEvent.set(event);
                    event.cancel(cancelReasonToApply.get());
                    return null;
                }
            };
            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of())
                    .build();
            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    "owner-new-veto-ops",
                    context,
                    Set.of(),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    sender,
                    Duration.ofSeconds(3),
                    Duration.ofMillis(250));

            @SuppressWarnings("unchecked")
            final Consumer<EventBus.TurboismEvent> consumer = session.fromWire(Map.of("$cb", 902), Consumer.class);
            final Thread callerThread = Thread.currentThread();

            for (final ModelObjectLifecycleEvent.Operation op : List.of(
                    ModelObjectLifecycleEvent.Operation.SET_ID,
                    ModelObjectLifecycleEvent.Operation.REPLACE_CLIP_MASKS,
                    ModelObjectLifecycleEvent.Operation.SHIFT_DRAW_ORDERS)) {
                cancelReasonToApply.set("vetoed-" + op);
                try (var cb = ModelObjectLifecycleEvent.BeforeVeto.openCallback(
                        op,
                        ModelObjectKind.ART_MESH,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())) {
                    consumer.accept(cb.event());
                    assertEquals(callerThread, callbackThread.get());
                    assertTrue(cb.event().isCancelled());
                    assertEquals(Optional.of("vetoed-" + op), cb.event().cancellationReason());
                }
                assertThrows(
                        IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));
            }

            cancelReasonToApply.set("vetoed-RENAME_PARAMETER");
            try (var cb = ParameterStructureLifecycleEvent.BeforeVeto.openCallback(
                    ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                    "model-1",
                    List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX")),
                    Optional.empty(),
                    Optional.of("Angle X_R"))) {
                consumer.accept(cb.event());
                assertEquals(callerThread, callbackThread.get());
                assertTrue(cb.event().isCancelled());
                assertEquals(Optional.of("vetoed-RENAME_PARAMETER"), cb.event().cancellationReason());
            }
            assertThrows(IllegalStateException.class, () -> capturedEvent.get().cancel("too-late"));

            assertEquals(4, syncCalls.get());
            assertEquals(0, asyncCalls.size());
        } finally {
            scope.close();
        }
    }

    @Test
    void eventSubscriberCallbackDispatchesReadOnlyBeforeEventsAsynchronouslyWithTelemetryAndAllowsNestedEdtDispatch()
            throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {}, Duration.ofMillis(75));
            final var owner = broker.admit("test.subscribe.async.before");
            owner.activate();
            final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final AtomicReference<Runnable> onAsyncSend = new AtomicReference<>();
            final PythonSdkGatewaySession session = createSession(scope, eventBus, asyncCalls, syncCalls, onAsyncSend);

            final CubismOperationEvent op = new CubismOperationEvent(
                    1L, CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
            final CubismOperationEvent updateOp = new CubismOperationEvent(
                    2L,
                    CubismOperation.UPDATE_MODEL,
                    CubismOperationOrigin.UNKNOWN,
                    Optional.empty(),
                    Optional.empty());
            final List<EventBus.TurboismEvent> immutableBeforeEvents = allReadOnlyBeforeObservationEvents();
            final Set<Class<? extends EventBus.TurboismEvent>> testedBeforeTypes = immutableBeforeEvents.stream()
                    .map(EventBus.TurboismEvent::getClass)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            assertEquals(RuntimeEventContractCatalog.readOnlyBeforeObservationTypes(), testedBeforeTypes);

            for (int i = 0; i < immutableBeforeEvents.size(); i++) {
                session.invokeEventSubscriberCallback(900 + i, "plugin#on_before_" + i, immutableBeforeEvents.get(i));
            }

            assertEquals(0, syncCalls.get(), "Read-only Before events must never invoke sync dispatch");
            assertEquals(immutableBeforeEvents.size(), asyncCalls.size());
            for (int i = 0; i < immutableBeforeEvents.size(); i++) {
                final AsyncCall call = asyncCalls.get(i);
                assertEquals(900 + i, call.callbackId());
                assertEquals("accept", call.methodName());
                assertEquals(immutableBeforeEvents.get(i).getClass().getName(), call.eventTypeName());
                assertEquals(Duration.ofMillis(75).toNanos(), call.slowThresholdNanos());
            }

            // Single and nested read-only Before dispatch on Swing EDT must succeed without throwing or blocking.
            final AtomicReference<Throwable> edtError = new AtomicReference<>();
            final HistoryLifecycleEvent.Before nestedBefore =
                    new HistoryLifecycleEvent.Before(HistoryLifecycleEvent.Kind.UNDO, Optional.empty());
            SwingUtilities.invokeAndWait(() -> {
                try {
                    onAsyncSend.set(() -> {
                        onAsyncSend.set(null);
                        try {
                            session.invokeEventSubscriberCallback(951, "plugin#on_nested_edt", nestedBefore);
                        } catch (Exception nestedFailure) {
                            throw new RuntimeException(nestedFailure);
                        }
                    });
                    session.invokeEventSubscriberCallback(
                            950, "plugin#on_outer_edt", new CubismOperationLifecycleEvent.Before(op));
                    session.invokeEventSubscriberCallback(
                            952, "plugin#on_second_edt", new ModelUpdateEvent.Before(updateOp));
                } catch (Throwable failure) {
                    edtError.set(failure);
                } finally {
                    onAsyncSend.set(null);
                }
            });
            assertNull(edtError.get(), "Nested and sequential read-only Before events on EDT must not throw");
            assertEquals(0, syncCalls.get());
            assertEquals(immutableBeforeEvents.size() + 3, asyncCalls.size());
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void eventSubscriberCallbackDispatchesHighFrequencyAfterAndCustomEventsAsynchronously() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {}, Duration.ofMillis(60));
            final var owner = broker.admit("test.subscribe.async.highfreq");
            owner.activate();
            final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, eventBus, asyncCalls, syncCalls);

            final Parameter parameter = stubProxy(Parameter.class);
            final Drawable drawable = stubProxy(Drawable.class);
            final ArtMeshGeometry geometry = new ArtMeshGeometry(List.of(), List.of(), List.of());
            final List<EventBus.TurboismEvent> asyncEvents = List.of(
                    new ParameterValueEvent.After(parameter, 0.75f),
                    new DrawableGeometryEvent.After(drawable, geometry),
                    new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()),
                    new PluginCustomEvent("dev.example.provider", "demo.tick", "1.0.0", Map.of("seq", 1)));

            for (int i = 0; i < asyncEvents.size(); i++) {
                session.invokeEventSubscriberCallback(1000 + i, "plugin#on_async_" + i, asyncEvents.get(i));
            }

            assertEquals(0, syncCalls.get(), "High-frequency After/selection/custom events must not dispatch sync");
            assertEquals(asyncEvents.size(), asyncCalls.size());
            for (int i = 0; i < asyncEvents.size(); i++) {
                final AsyncCall call = asyncCalls.get(i);
                assertEquals(1000 + i, call.callbackId());
                assertEquals("accept", call.methodName());
                assertEquals(asyncEvents.get(i).getClass().getName(), call.eventTypeName());
                assertEquals(Duration.ofMillis(60).toNanos(), call.slowThresholdNanos());
            }

            // Without a backing PluginEventBus, async dispatch still succeeds without telemetry metadata.
            final List<AsyncCall> noBusAsyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger noBusSyncCalls = new AtomicInteger();
            final PythonSdkGatewaySession noBusSession = createSession(scope, null, noBusAsyncCalls, noBusSyncCalls);
            noBusSession.invokeEventSubscriberCallback(
                    1099, "", new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
            assertEquals(0, noBusSyncCalls.get());
            assertEquals(1, noBusAsyncCalls.size());
            assertEquals("accept", noBusAsyncCalls.get(0).methodName());
            assertNull(noBusAsyncCalls.get(0).eventTypeName());
            assertEquals(0L, noBusAsyncCalls.get(0).slowThresholdNanos());
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void eventSubscriberCallbackDispatchesAllThirteenTransformBeforeEventsAndCancellableEventSynchronously()
            throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, null, asyncCalls, syncCalls);

            final Parameter parameter = stubProxy(Parameter.class);
            final Part part = stubProxy(Part.class);
            final Drawable drawable = stubProxy(Drawable.class);
            final Deformer deformer = stubProxy(Deformer.class);
            final WarpDeformer warpDeformer = stubProxy(WarpDeformer.class);
            final RotationDeformer rotationDeformer = stubProxy(RotationDeformer.class);
            final ArtMeshGeometry geometry = new ArtMeshGeometry(List.of(), List.of(), List.of());
            final WarpGrid warpGrid = new WarpGrid(
                    1,
                    1,
                    false,
                    List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(0f, 1f), new Point2(1f, 1f)));
            final RotationDeformerForm form = new RotationDeformerForm(0f, 0f, 0f, 1f, false, false);

            final List<EventBus.TurboismEvent> transformBeforeEvents = List.of(
                    new ParameterValueEvent.Before(parameter, 0.25f, 0.5f),
                    new PartOpacityEvent.Before(part, 0.5f, 0.8f),
                    new PartNameEvent.Before(part, "Old", "New"),
                    new DrawableOpacityEvent.Before(drawable, 0.5f, 0.9f),
                    new DrawableVisibilityEvent.Before(drawable, true, false),
                    new DrawableLockEvent.Before(drawable, false, true),
                    new DrawableGeometryEvent.Before(drawable, geometry, geometry),
                    new DeformerOpacityEvent.Before(deformer, 0.5f, 0.7f),
                    new DeformerVisibilityEvent.Before(deformer, true, false),
                    new DeformerLockEvent.Before(deformer, false, true),
                    new WarpDeformerGridEvent.Before(warpDeformer, warpGrid, warpGrid),
                    new RotationDeformerBaseAngleEvent.Before(rotationDeformer, 10f, 20f),
                    new RotationDeformerFormEvent.Before(rotationDeformer, form, form));

            final Set<Class<? extends EventBus.TurboismEvent>> testedTransformTypes = transformBeforeEvents.stream()
                    .map(EventBus.TurboismEvent::getClass)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            assertEquals(RuntimeEventContractCatalog.synchronousTransformBeforeTypes(), testedTransformTypes);

            for (int i = 0; i < transformBeforeEvents.size(); i++) {
                session.invokeEventSubscriberCallback(
                        1100 + i, "plugin#on_transform_" + i, transformBeforeEvents.get(i));
            }
            session.invokeEventSubscriberCallback(
                    1199,
                    "plugin#on_config_before",
                    new PluginConfigChangedEvent.Before("test.plugin", "config.json", Optional.empty()));

            assertEquals(transformBeforeEvents.size() + 1, syncCalls.get());
            assertEquals(0, asyncCalls.size(), "Synchronous contract events must never dispatch asynchronously");
        } finally {
            scope.close();
        }
    }

    @Test
    void eventSubscriberCallbackDispatchesLifecycleBarriersSynchronouslyAndObservationsAsynchronously()
            throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, null, asyncCalls, syncCalls);

            final dev.turboism.sdk.cubism.EditorLifecycleSnapshot snapshot =
                    new dev.turboism.sdk.cubism.EditorLifecycleSnapshot("5.3.05", java.time.Instant.EPOCH);
            final dev.turboism.sdk.cubism.ProjectFileOperation fileOp =
                    new dev.turboism.sdk.cubism.ProjectFileOperation(
                            dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                            dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                            Optional.of("doc-1"),
                            "Hero.cmo3",
                            Optional.of("Hero.cmo3"));
            final dev.turboism.sdk.cubism.ProjectFileOperationResult fileResult =
                    new dev.turboism.sdk.cubism.ProjectFileOperationResult(
                            fileOp, Optional.empty(), true, Optional.empty());
            final dev.turboism.sdk.cubism.EditorExitResult exitResult =
                    new dev.turboism.sdk.cubism.EditorExitResult(snapshot, true, Optional.empty());

            final dev.turboism.sdk.cubism.ProjectContentSnapshot contentSnapshot =
                    new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                            "content-1",
                            "Hero.cmo3",
                            dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                            Optional.empty(),
                            List.of("doc-1"),
                            List.of());
            final List<EventBus.TurboismEvent> lifecycleBarriers = List.of(
                    new dev.turboism.sdk.cubism.event.EditorExitEvent.Before(snapshot),
                    new dev.turboism.sdk.cubism.event.EditorExitEvent.On(snapshot),
                    new dev.turboism.sdk.cubism.event.EditorExitEvent.After(exitResult),
                    new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.Before(fileOp),
                    new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.On(fileOp, contentSnapshot),
                    new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(fileResult));

            for (int i = 0; i < lifecycleBarriers.size(); i++) {
                session.invokeEventSubscriberCallback(1200 + i, "plugin#barrier_" + i, lifecycleBarriers.get(i));
            }
            assertEquals(6, syncCalls.get(), "All 6 lifecycle barrier phases must dispatch synchronously to Python");
            assertEquals(0, asyncCalls.size());

            final dev.turboism.sdk.cubism.event.CubismOperationEvent opEvent =
                    new dev.turboism.sdk.cubism.event.CubismOperationEvent(
                            1L,
                            dev.turboism.sdk.cubism.event.CubismOperation.UNDO,
                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.UNDO,
                            Optional.empty(),
                            Optional.empty());
            final dev.turboism.sdk.cubism.event.CubismOperationEvent modelUpdateOpEvent =
                    new dev.turboism.sdk.cubism.event.CubismOperationEvent(
                            2L,
                            dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_MODEL,
                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.UNKNOWN,
                            Optional.empty(),
                            Optional.empty());
            session.invokeEventSubscriberCallback(
                    1300,
                    "plugin#obs_op",
                    new dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.Before(opEvent));
            session.invokeEventSubscriberCallback(
                    1301,
                    "plugin#obs_model",
                    new dev.turboism.sdk.cubism.event.ModelUpdateEvent.Before(modelUpdateOpEvent));

            assertEquals(6, syncCalls.get(), "SYNCHRONOUS_OBSERVATION events must remain one-way async for Python");
            assertEquals(2, asyncCalls.size());
        } finally {
            scope.close();
        }
    }

    @Test
    void closingGatewaySessionAbortsInFlightSynchronousLifecycleBarrierImmediately() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket("owner-abort-barrier", scope);
            final java.util.concurrent.CountDownLatch callbackStarted = new java.util.concurrent.CountDownLatch(1);
            final PythonSdkGatewaySession.CallbackSender blockingSender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public Object sendSyncCallback(
                        final int callbackId,
                        final String methodName,
                        final long rootContextHandleId,
                        final List<Object> wireArgs,
                        final Duration timeout) {
                    throw new AssertionError("startSyncCallback should be used");
                }

                @Override
                public java.util.concurrent.CompletableFuture<Object> startSyncCallback(
                        final int callbackId,
                        final String methodName,
                        final long rootContextHandleId,
                        final List<Object> wireArgs,
                        final Duration timeout,
                        final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                    callbackStarted.countDown();
                    return new java.util.concurrent.CompletableFuture<>();
                }
            };
            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of())
                    .build();
            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    "owner-abort-barrier",
                    context,
                    Set.of(),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    blockingSender,
                    Duration.ofSeconds(10),
                    Duration.ofMillis(250));

            final dev.turboism.sdk.cubism.EditorLifecycleSnapshot snapshot =
                    new dev.turboism.sdk.cubism.EditorLifecycleSnapshot("5.3.05", java.time.Instant.EPOCH);
            final AtomicReference<Throwable> thrown = new AtomicReference<>();
            final java.util.concurrent.CountDownLatch finished = new java.util.concurrent.CountDownLatch(1);
            final Thread caller = new Thread(() -> {
                try {
                    session.invokeEventSubscriberCallback(
                            1400, "plugin#on_exit", new dev.turboism.sdk.cubism.event.EditorExitEvent.Before(snapshot));
                } catch (Throwable failure) {
                    thrown.set(failure);
                } finally {
                    finished.countDown();
                }
            });
            caller.start();

            assertTrue(callbackStarted.await(2, java.util.concurrent.TimeUnit.SECONDS));
            final long closeStartNanos = System.nanoTime();
            session.close();
            assertTrue(
                    finished.await(2, java.util.concurrent.TimeUnit.SECONDS),
                    "Closing gateway session must immediately abort in-flight synchronous barrier");
            final long elapsedMs =
                    java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - closeStartNanos);
            assertTrue(elapsedMs < 2000L, "Abort should not wait for 10s timeout; took " + elapsedMs + "ms");
            assertTrue(thrown.get() instanceof IllegalStateException, () -> "Unexpected failure: " + thrown.get());

            assertThrows(
                    IllegalStateException.class,
                    () -> session.invokeEventSubscriberCallback(
                            1401,
                            "plugin#on_exit_after_close",
                            new dev.turboism.sdk.cubism.event.EditorExitEvent.Before(snapshot)));
        } finally {
            scope.close();
        }
    }

    private static List<EventBus.TurboismEvent> allReadOnlyBeforeObservationEvents() {
        final CubismOperationEvent op = new CubismOperationEvent(
                1L, CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
        final CubismOperationEvent updateOp = new CubismOperationEvent(
                2L, CubismOperation.UPDATE_MODEL, CubismOperationOrigin.UNKNOWN, Optional.empty(), Optional.empty());
        final ExportLifecycleEvent.Descriptor exportDescriptor = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                Optional.of("doc-1"),
                Optional.of("model-1"),
                Optional.of("hero.moc3"),
                Optional.empty());
        final ImportLifecycleEvent.Descriptor importDescriptor = new ImportLifecycleEvent.Descriptor(
                ImportLifecycleEvent.Kind.MODEL_PART_PACKAGE,
                ImportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                Optional.of("doc-1"),
                Optional.of("model-1"),
                Optional.of("eyes.cmp3"),
                Optional.empty(),
                false);
        final ExternalAppLinkLifecycleEvent.Descriptor externalAppDescriptor =
                ExternalAppLinkLifecycleEvent.Descriptor.simple(ExternalAppLinkLifecycleEvent.Operation.STOP);
        final EditorLifecycleSnapshot editorSnapshot = new EditorLifecycleSnapshot("5.3.05", java.time.Instant.EPOCH);
        final AppearanceStatus nativeAppearance = new AppearanceStatus(
                AppearanceStatus.Availability.AVAILABLE,
                AppearanceStatus.Source.NATIVE,
                Optional.empty(),
                AppearanceBase.DARK,
                0L,
                Optional.empty());
        final AppearanceStatus overlayAppearance = new AppearanceStatus(
                AppearanceStatus.Availability.AVAILABLE,
                AppearanceStatus.Source.PLUGIN_OVERLAY,
                Optional.of("test.theme"),
                AppearanceBase.LIGHT,
                1L,
                Optional.empty());
        return List.of(
                new CubismOperationLifecycleEvent.Before(op),
                new ModelUpdateEvent.Before(updateOp),
                new PluginLifecycleEvent.Before("test.plugin", 1L, PluginLifecycleEvent.Phase.ENABLE),
                new BackupLifecycleEvent.Before("manual"),
                new HistoryLifecycleEvent.Before(HistoryLifecycleEvent.Kind.UNDO, Optional.empty()),
                new EditSessionLifecycleEvent.Before(
                        EditSessionLifecycleEvent.Kind.OPEN, new DocumentId("doc-1"), "test.plugin", Optional.empty()),
                new TemporaryDeformLifecycleEvent.Before(
                        TemporaryDeformLifecycleEvent.Kind.ACTIVATE, "test.plugin", "brush", "test.plugin#1:brush"),
                new ActionInvocationEvent.Before(
                        new ActionInvocationEvent("action.id", "ctx", Optional.empty(), true, false)),
                new ExportLifecycleEvent.Before(exportDescriptor),
                new ImportLifecycleEvent.Before(importDescriptor),
                new ExternalAppLinkLifecycleEvent.Before(externalAppDescriptor, ExternalAppLinkStatus.unavailable()),
                new EditorClipboardLifecycleEvent.Before(EditorClipboardLifecycleEvent.Operation.COPY),
                new TextureAtlasLifecycleEvent.Before(
                        TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, Optional.empty()),
                new ProjectDocumentLifecycleEvent.Before(
                        ProjectDocumentLifecycleEvent.Operation.OPEN, Optional.of("doc-1"), Optional.empty()),
                new EditorStartupEvent.Before(editorSnapshot),
                new AppearanceChangedEvent.Before(nativeAppearance, overlayAppearance),
                new ModelObjectLifecycleEvent.Before(
                        ModelObjectLifecycleEvent.Operation.CREATE,
                        ModelObjectKind.PART,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()),
                new AuthoringTransactionLifecycleEvent.Before(
                        AuthoringTransactionLifecycleEvent.Kind.EXECUTE, "test.plugin", "tx-1", "tx-id-1"),
                new PhysicsSettingsLifecycleEvent.Before(
                        PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 1, 60),
                new PhysicsSimulatorLifecycleEvent.Before(
                        PhysicsSimulatorLifecycleEvent.Operation.CREATE_PRESET, Optional.of("PresetA")),
                new PhysicsBakeLifecycleEvent.Before(PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.empty()),
                new ModelTemplateLifecycleEvent.Before(ModelTemplateLifecycleEvent.Operation.APPLY, "tpl-1"),
                new MeshEditLifecycleEvent.Before(MeshEditLifecycleEvent.Operation.ADD_POINTS, 2),
                new PsdTextureReplaceLifecycleEvent.Before(
                        PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                        "model-1",
                        new RawImageId("raw-1"),
                        "source.psd"),
                new ModelImageLifecycleEvent.Before(
                        ModelImageLifecycleEvent.Operation.ADD_MODEL_IMAGE_GROUP,
                        "model-1",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("Head"),
                        Optional.empty(),
                        Optional.empty()),
                new AnimationResourceLifecycleEvent.Before(
                        AnimationResourceLifecycleEvent.Operation.RENAME_RESOURCE,
                        Optional.of("res-guid-1"),
                        Optional.empty(),
                        Optional.of("Hero.cmo3")),
                new ParameterControllerLifecycleEvent.Before(
                        ParameterControllerLifecycleEvent.Operation.UPSERT_CONTROLLER,
                        "model-1",
                        ParameterControllerLifecycleEvent.ScopeKind.MODEL,
                        "model-1",
                        List.of("ctrl-1"),
                        Optional.empty(),
                        Optional.empty()),
                new ParameterStructureLifecycleEvent.Before(
                        ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                        "model-1",
                        List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamNew")),
                        Optional.empty(),
                        Optional.empty()),
                new dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent.Operation.BLEND_PASTE,
                        Optional.of("blend")),
                new dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent.Operation.CREATE_LABEL,
                        Optional.of("bm-1")),
                new dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent.Operation
                                .CREATE_FRAME_STEP_ATTRIBUTE,
                        Optional.of("track-1"),
                        Optional.of("ParamGroup1")),
                new OwViewerLifecycleEvent.Before(
                        OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT, Optional.of("model.model3.json")),
                new dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent.Operation.SYNC_NOW,
                        "model-1",
                        Optional.of("rel-1"),
                        Optional.of("sync")),
                new dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.Before(
                        new dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.Descriptor(
                                dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent.Operation.WRITE,
                                Optional.of("doc-1"),
                                Optional.of("test.ns"),
                                Optional.of("hero.cmo3"),
                                Optional.empty(),
                                Optional.empty())),
                new dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.Before(
                        new dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent(
                                dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent.Operation.SWITCH,
                                Optional.of(new dev.turboism.sdk.ui.workspace.WorkspaceId("animation")),
                                new dev.turboism.sdk.ui.workspace.WorkspaceStatus(
                                        dev.turboism.sdk.ui.workspace.WorkspaceStatus.Availability.UNAVAILABLE,
                                        Optional.empty(),
                                        List.of(),
                                        Optional.empty()))),
                new dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent.Operation.UPDATE_SETTINGS,
                        dev.turboism.sdk.cubism.deformbrush.DeformBrushKind.DEFORM,
                        Optional.of("radius")),
                new dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent.Operation.SET_ANGLE,
                        Optional.of(dev.turboism.sdk.cubism.guide.GuideId.of("guide-1")),
                        Optional.of(45.0f),
                        Optional.empty(),
                        Optional.of("angle")),
                new dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent.Operation.SET_ENABLED,
                        Optional.of(Boolean.TRUE),
                        Optional.of("enable")),
                new dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent.Operation.SAVE,
                        0,
                        Optional.of("slot=0")),
                new dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent.Operation.SET_ACTIVE,
                        Optional.of("active=true")),
                new dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent.Operation.UPDATE_POINTS,
                        dev.turboism.sdk.cubism.deformpath.DeformPathService.TargetType.ART_MESH,
                        "ArtMeshHair",
                        Optional.of("curve-1"),
                        4,
                        true,
                        Optional.of("points")),
                new dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.Operation.APPLY_AUTO_YURE_BINDING,
                        "model-1",
                        dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent.ExtensionKind.AUTO_YURE,
                        Optional.of("D_HAIR:ParamHair"),
                        Optional.of("apply")),
                new dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent.Operation.WRITE_GEOMETRY,
                        "model-1",
                        dev.turboism.sdk.cubism.model.ParameterBindingTarget.artMesh(
                                new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshFace")),
                        new dev.turboism.sdk.cubism.id.ParameterId("ParamSmile"),
                        Optional.of(1.0F)),
                new dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Before(
                        dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent.Operation.MODEL_SETTING,
                        Optional.of("model-setting")));
    }

    @SuppressWarnings("unchecked")
    private static <T> T stubProxy(final Class<T> iface) {
        return (T)
                Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> null);
    }

    private static PythonSdkGatewaySession createSession(
            final DisposableScope scope,
            final PluginEventBus eventBus,
            final List<AsyncCall> asyncCalls,
            final AtomicInteger syncCalls) {
        return createSession(scope, eventBus, asyncCalls, syncCalls, null);
    }

    private static PythonSdkGatewaySession createSession(
            final DisposableScope scope,
            final PluginEventBus eventBus,
            final List<AsyncCall> asyncCalls,
            final AtomicInteger syncCalls,
            final AtomicReference<Runnable> onAsyncSend) {
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket("owner-sync-contract", scope);
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                asyncCalls.add(new AsyncCall(callbackId, null, null, 0L));
                triggerHook();
            }

            @Override
            public void sendAsyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs) {
                asyncCalls.add(new AsyncCall(callbackId, methodName, null, 0L));
                triggerHook();
            }

            @Override
            public void sendAsyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final String eventTypeName,
                    final long slowThresholdNanos) {
                asyncCalls.add(new AsyncCall(callbackId, methodName, eventTypeName, slowThresholdNanos));
                triggerHook();
            }

            private void triggerHook() {
                if (onAsyncSend != null) {
                    final Runnable hook = onAsyncSend.get();
                    if (hook != null) {
                        hook.run();
                    }
                }
            }

            @Override
            public Object sendSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout) {
                syncCalls.incrementAndGet();
                if (methodName != null) {
                    if (methodName.contains("Opacity")
                            || methodName.contains("Value")
                            || methodName.contains("Angle")) {
                        return 0.42f;
                    }
                    if (methodName.contains("Visible") || methodName.contains("Locked")) {
                        return Boolean.TRUE;
                    }
                    if (methodName.contains("Name")) {
                        return "renamed";
                    }
                }
                return null;
            }
        };
        final FakePluginContext.Builder ctxBuilder =
                FakePluginContext.builder().disposableScope(scope).permissions(List.of());
        if (eventBus != null) {
            ctxBuilder.eventBus(eventBus);
        }
        final PluginContext context = ctxBuilder.build();
        return new PythonSdkGatewaySession(
                "owner-sync-contract",
                context,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                sender,
                Duration.ofSeconds(3),
                Duration.ofMillis(250));
    }

    @Test
    void allSevenPhysicsSettingsOperationsDispatchSynchronouslyOnBeforeVetoAndAsyncOnBefore() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {}, Duration.ofMillis(75));
            final var owner = broker.admit("test.physics.operations.python");
            owner.activate();
            final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<AsyncCall> asyncCalls = new CopyOnWriteArrayList<>();
            final AtomicInteger syncCalls = new AtomicInteger();
            final PythonSdkGatewaySession session = createSession(scope, eventBus, asyncCalls, syncCalls);

            @SuppressWarnings("unchecked")
            final Consumer<EventBus.TurboismEvent> consumer = session.fromWire(Map.of("$cb", 910), Consumer.class);

            final PhysicsSettingsLifecycleEvent.Operation[] operations =
                    PhysicsSettingsLifecycleEvent.Operation.values();
            assertEquals(8, operations.length);
            for (final PhysicsSettingsLifecycleEvent.Operation op : operations) {
                try (var cb = PhysicsSettingsLifecycleEvent.BeforeVeto.openCallback(op, "model-py", 2, 60)) {
                    consumer.accept(cb.event());
                }
                consumer.accept(new PhysicsSettingsLifecycleEvent.Before(op, "model-py", 2, 60));
            }
            assertEquals(8, syncCalls.get(), "All 8 BeforeVeto physics operations must dispatch synchronously");
            assertEquals(8, asyncCalls.size(), "All 8 Before physics operations must dispatch asynchronously");

            final PhysicsSimulatorLifecycleEvent.Operation[] simOperations =
                    PhysicsSimulatorLifecycleEvent.Operation.values();
            assertEquals(14, simOperations.length);
            for (final PhysicsSimulatorLifecycleEvent.Operation op : simOperations) {
                try (var cb = PhysicsSimulatorLifecycleEvent.BeforeVeto.openCallback(op, Optional.of("subject"))) {
                    consumer.accept(cb.event());
                }
                consumer.accept(new PhysicsSimulatorLifecycleEvent.Before(op, Optional.of("subject")));
            }
            assertEquals(
                    8 + 14,
                    syncCalls.get(),
                    "All 14 BeforeVeto physics simulator operations must dispatch synchronously");
            assertEquals(
                    8 + 14,
                    asyncCalls.size(),
                    "All 14 Before physics simulator operations must dispatch asynchronously");
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    private record AsyncCall(int callbackId, String methodName, String eventTypeName, long slowThresholdNanos) {}
}
