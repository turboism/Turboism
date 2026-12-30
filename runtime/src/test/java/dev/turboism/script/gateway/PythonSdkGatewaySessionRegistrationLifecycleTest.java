package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.failure.ExceptionAdvice;
import dev.turboism.core.event.failure.FailureContext;
import dev.turboism.core.event.failure.HandlesException;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.mesh.MeshCanvasSession;
import dev.turboism.sdk.cubism.mesh.MeshToolRegistry;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.modeling.ModelingToolRegistry;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformToolRegistry;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.hostread.AsyncHostReadHandle;
import dev.turboism.sdk.io.BoundedLineReader;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.ui.CanvasHintHandle;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.File;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies that every {@link Registration} a gateway session exports to the Python worker is
 * released by the session lifecycle instead of leaking a live subscription, action registration, or
 * panel mount into the host after the guest that created it is gone.
 *
 * <p>The suite covers each release path the host drives: one-shot script completion (success,
 * exception, and cancellation all funnel through the execution scope close), plugin disable
 * (enable-phase drain), plugin shutdown, and Python worker crash teardown (owner bucket release).
 * It also pins the two invariants that make the drain safe: CPython's {@code weakref.finalize}
 * handle release must never unregister a live subscription, and a registration exported while the
 * session is closing is released in place rather than left behind.
 */
final class PythonSdkGatewaySessionRegistrationLifecycleTest {

    private static final String OWNER_ID = "exec:registration-lifecycle";
    private static final String PLUGIN_ID = "dev.test.registration-lifecycle";

    @Test
    void scriptExitReleasesEveryTypedSubscriptionDespiteDiscardedHandles() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final Harness harness = new Harness(broker, new RecordingDispatcher());
        try {
            final long busHandle = harness.handleFor(harness.bus);
            final long firstHandle = harness.handleOf(
                    harness.session.handleOverload(EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(1)));
            final long secondHandle = harness.handleOf(
                    harness.session.handleOverload(EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(2)));

            assertEquals(2, harness.session.liveRegistrationCount());
            assertTrue(broker.hasObserversFor(ScriptEvent.class), "both subscriptions must be live");

            // The guest discarded both returned handles, so CPython finalizes them while the script
            // keeps running: releasing the cross-language handle must not unregister anything.
            harness.handles.releaseMany(OWNER_ID, List.of(firstHandle, secondHandle));
            assertEquals(
                    2,
                    harness.session.liveRegistrationCount(),
                    "handle-table release must stay decoupled from Registration.close()");
            assertTrue(broker.hasObserversFor(ScriptEvent.class), "a discarded handle stays subscribed");

            // Script success, script exception, and script cancellation all close the execution scope.
            harness.session.close();

            assertEquals(0, harness.session.liveRegistrationCount(), "no tracked registration may survive");
            assertFalse(broker.hasObserversFor(ScriptEvent.class), "no live subscription may survive");
        } finally {
            harness.close();
        }
    }

    @Test
    void workerCrashTeardownReleasesRegistrationsThroughTheOwnerBucket() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final Harness harness = new Harness(broker, new RecordingDispatcher());
        try {
            final long busHandle = harness.handleFor(harness.bus);
            harness.session.handleOverload(EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(1));
            assertTrue(broker.hasObserversFor(ScriptEvent.class));

            // A crashed or shutting-down Python worker releases the owner bucket; the session is
            // registered on that bucket, so its remaining registrations must be released with it.
            harness.handles.releaseOwner(OWNER_ID);

            assertEquals(0, harness.session.liveRegistrationCount());
            assertFalse(broker.hasObserversFor(ScriptEvent.class), "crash teardown must not leak a listener");
        } finally {
            harness.close();
        }
    }

    @Test
    void pluginDisableReleasesOnlyEnablePhaseRegistrations() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final List<String> order = harness.closeOrder;
            final JournalledRegistration initPhase = harness.track(new JournalledRegistration("init", order));
            harness.session.beginEnablePhase();
            final JournalledRegistration firstEnable = harness.track(new JournalledRegistration("enable-1", order));
            final JournalledRegistration secondEnable = harness.track(new JournalledRegistration("enable-2", order));
            assertEquals(3, harness.session.liveRegistrationCount());

            harness.session.closeEnablePhaseRegistrations();

            assertEquals(1, secondEnable.closeCount());
            assertEquals(1, firstEnable.closeCount());
            assertEquals(List.of("enable-2", "enable-1"), order, "enable-phase drain must reverse creation order");
            assertEquals(0, initPhase.closeCount(), "init-phase registrations outlive a disable");
            assertEquals(1, harness.session.liveRegistrationCount());

            // Re-enabling must be able to register again without duplicating the earlier handles.
            order.clear();
            harness.session.beginEnablePhase();
            final JournalledRegistration reEnabled = harness.track(new JournalledRegistration("enable-3", order));
            harness.session.closeEnablePhaseRegistrations();
            assertEquals(1, reEnabled.closeCount());
            assertEquals(0, initPhase.closeCount());
            assertEquals(1, harness.session.liveRegistrationCount());

            // Plugin shutdown, worker crash, and one-shot script exit release the remainder.
            harness.session.close();
            assertEquals(1, initPhase.closeCount());
            assertEquals(0, harness.session.liveRegistrationCount());
            harness.session.close();
            assertEquals(1, initPhase.closeCount(), "closing a closed session must stay a no-op");
        } finally {
            harness.close();
        }
    }

    @Test
    void explicitCloseThroughResolvedMethodUntracksRegistration() throws Exception {
        final RecordingDispatcher dispatcher = new RecordingDispatcher();
        final Harness harness = new Harness(new RecordingGatewayEventBus(), dispatcher);
        try {
            final JournalledRegistration registration =
                    harness.track(new JournalledRegistration("resolved", harness.closeOrder));
            final long handle = harness.handleFor(registration);

            // Production path: the generated table resolves Registration#close to a method id.
            final int closeMethodId = dispatcher.registerMethod(Registration.class.getName(), "close");
            harness.session.handleInvoke(closeMethodId, handle, List.of());

            assertEquals(1, registration.closeCount());
            assertEquals(0, harness.session.liveRegistrationCount(), "an explicitly closed handle is untracked");

            harness.session.close();
            assertEquals(1, registration.closeCount(), "draining a closed handle must not close it twice");
        } finally {
            harness.close();
        }
    }

    @Test
    void explicitCloseThroughAutoCloseableFallbackUntracksRegistration() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final JournalledRegistration registration =
                    harness.track(new JournalledRegistration("fallback", harness.closeOrder));
            final long handle = harness.handleFor(registration);

            // Version-skew path: an unresolved member falls back to the AutoCloseable branch.
            harness.session.handleOverload(Registration.class.getName(), "close", handle, List.of());

            assertEquals(1, registration.closeCount());
            assertEquals(0, harness.session.liveRegistrationCount());

            harness.session.close();
            assertEquals(1, registration.closeCount());
            assertEquals(List.of("fallback"), harness.closeOrder);
        } finally {
            harness.close();
        }
    }

    @Test
    void registrationExportedWhileClosingIsReleasedInPlace() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            harness.session.close();

            final JournalledRegistration late = new JournalledRegistration("late", harness.closeOrder);
            assertNotNull(harness.session.toWire(late), "the handle envelope is still returned to the guest");
            assertEquals(1, late.closeCount(), "a registration exported after close must be closed at once");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void closeReversesCreationOrderAndContainsFailingHandles() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final List<String> order = harness.closeOrder;
            harness.track(new JournalledRegistration("first", order));
            harness.track(new JournalledRegistration("second", order, true));
            harness.track(new JournalledRegistration("third", order));

            harness.session.close();

            assertEquals(
                    List.of("third", "second", "first"),
                    order,
                    "a failing registration never blocks the remaining handles");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void subscribeCustomRegistrationIsTrackedAndReleased() throws Exception {
        final RecordingGatewayEventBus bus = new RecordingGatewayEventBus();
        final Harness harness = new Harness(bus, new RecordingDispatcher());
        try {
            final List<Object> wireArgs =
                    List.of("dev.test.provider", "demo.topic", Map.of("v", "NORMAL"), Map.of("$cb", 7));
            harness.session.handleOverload(
                    EventBus.class.getName(), "subscribeCustom", harness.handleFor(bus), wireArgs);

            assertEquals(1, bus.liveSubscriptions());
            assertEquals(1, harness.session.liveRegistrationCount());

            harness.session.close();

            assertEquals(0, bus.liveSubscriptions(), "a custom-event subscription must not survive the session");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void registrationExportedAfterOwnerBucketReleaseIsClosedBeforeThrowing() {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            harness.handles.releaseOwner(OWNER_ID);

            final JournalledRegistration late = new JournalledRegistration("bucket-closed", harness.closeOrder);
            assertThrows(
                    IllegalStateException.class,
                    () -> harness.session.toWire(late),
                    "registering against a released owner bucket must still fail");
            assertEquals(
                    1,
                    late.closeCount(),
                    "a registration exported after owner bucket release must be closed exactly once");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void concurrentExportDuringCloseNeverLeavesALiveRegistration() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        final int threadCount = 8;
        final int exportsPerThread = 16;
        final List<JournalledRegistration> exported = new CopyOnWriteArrayList<>();
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch firstExportStarted = new CountDownLatch(1);
        final CountDownLatch exportedAll = new CountDownLatch(threadCount);
        final List<Thread> threads = new CopyOnWriteArrayList<>();
        try {
            for (int thread = 0; thread < threadCount; thread++) {
                final Thread worker = new Thread(
                        () -> {
                            try {
                                start.await();
                                for (int index = 0; index < exportsPerThread; index++) {
                                    final JournalledRegistration registration =
                                            new JournalledRegistration("concurrent", harness.closeOrder);
                                    exported.add(registration);
                                    firstExportStarted.countDown();
                                    harness.session.toWire(registration);
                                }
                            } catch (Exception failure) {
                                throw new IllegalStateException(failure);
                            } finally {
                                exportedAll.countDown();
                            }
                        },
                        "registration-export-" + thread);
                worker.setDaemon(true);
                threads.add(worker);
                worker.start();
            }
            start.countDown();
            firstExportStarted.await();
            harness.session.close();
            exportedAll.await();

            assertEquals(threadCount * exportsPerThread, exported.size());
            for (JournalledRegistration registration : exported) {
                assertEquals(1, registration.closeCount(), "every exported registration must be released exactly once");
            }
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            for (Thread thread : threads) {
                thread.join();
            }
            harness.close();
        }
    }

    @Test
    void pluginDisableClosesGeneralizedEnablePhaseHandlesInLifoOrder() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final List<String> order = harness.closeOrder;
            final AtomicInteger cameraScaleCloses = new AtomicInteger();
            final AtomicBoolean cameraScaleClosedOnEdt = new AtomicBoolean();
            final AtomicInteger fileChooserUnregisters = new AtomicInteger();
            final AtomicBoolean fileChooserClosedOnEdt = new AtomicBoolean();
            final AtomicInteger hostViewCloses = new AtomicInteger();
            final AtomicBoolean hostViewClosedOnEdt = new AtomicBoolean();
            final AtomicInteger meshCanvasCloses = new AtomicInteger();
            final AtomicBoolean meshCanvasClosedOnEdt = new AtomicBoolean();

            final OwPreviewService.CameraScaleSubscription cameraScaleSub =
                    new OwPreviewService.CameraScaleSubscription() {
                        @Override
                        public boolean active() {
                            return cameraScaleCloses.get() == 0;
                        }

                        @Override
                        public String unavailableReason() {
                            return "";
                        }

                        @Override
                        public void close() {
                            cameraScaleClosedOnEdt.set(SwingUtilities.isEventDispatchThread());
                            cameraScaleCloses.incrementAndGet();
                            order.add("camera-scale");
                        }
                    };
            final FileChooserHistoryService.Registration fileChooserReg = () -> {
                fileChooserClosedOnEdt.set(SwingUtilities.isEventDispatchThread());
                fileChooserUnregisters.incrementAndGet();
                order.add("file-chooser");
            };
            final HostViewPanelHandle hostViewHandle = recordingCloseableProxy(
                    HostViewPanelHandle.class, "host-view", order, hostViewCloses, hostViewClosedOnEdt);
            final MeshCanvasSession meshCanvasSession = recordingCloseableProxy(
                    MeshCanvasSession.class, "mesh-canvas", order, meshCanvasCloses, meshCanvasClosedOnEdt);

            harness.session.beginEnablePhase();
            harness.session.toWire(cameraScaleSub);
            harness.session.toWire(fileChooserReg);
            harness.session.toWire(hostViewHandle);
            harness.session.toWire(meshCanvasSession);
            assertEquals(4, harness.session.liveRegistrationCount());

            harness.session.closeEnablePhaseRegistrations();

            assertEquals(1, cameraScaleCloses.get());
            assertEquals(1, fileChooserUnregisters.get());
            assertEquals(1, hostViewCloses.get());
            assertEquals(1, meshCanvasCloses.get());
            assertEquals(
                    List.of("mesh-canvas", "host-view", "file-chooser", "camera-scale"),
                    order,
                    "all enable-phase handles must close once in LIFO order");
            assertEquals(0, harness.session.liveRegistrationCount());
            assertTrue(cameraScaleClosedOnEdt.get(), "CameraScaleSubscription must close on the EDT");
            assertTrue(hostViewClosedOnEdt.get(), "HostViewPanelHandle must close on the EDT");
            assertTrue(meshCanvasClosedOnEdt.get(), "MeshCanvasSession must close on the EDT");
            assertFalse(fileChooserClosedOnEdt.get(), "FileChooserHistoryService.Registration closes off-EDT");
        } finally {
            harness.close();
        }
    }

    @Test
    void ownerBucketReleaseClosesOwnedModelStrictlyBeforeOwnedMocOffEdt() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final List<String> order = harness.closeOrder;
            final AtomicInteger mocCloses = new AtomicInteger();
            final AtomicBoolean mocClosedOnEdt = new AtomicBoolean(true);
            final AtomicInteger modelCloses = new AtomicInteger();
            final AtomicBoolean modelClosedOnEdt = new AtomicBoolean(true);

            final OwnedMoc ownedMoc =
                    recordingCloseableProxy(OwnedMoc.class, "owned-moc", order, mocCloses, mocClosedOnEdt);
            final OwnedModel ownedModel =
                    recordingCloseableProxy(OwnedModel.class, "owned-model", order, modelCloses, modelClosedOnEdt);

            harness.session.toWire(ownedMoc);
            harness.session.toWire(ownedModel);
            assertEquals(2, harness.session.liveRegistrationCount());

            harness.handles.releaseOwner(OWNER_ID);

            assertEquals(1, modelCloses.get());
            assertEquals(1, mocCloses.get());
            assertEquals(
                    List.of("owned-model", "owned-moc"),
                    order,
                    "OwnedModel must close strictly before its parent OwnedMoc");
            assertFalse(modelClosedOnEdt.get(), "OwnedModel must close directly on the cleanup thread");
            assertFalse(mocClosedOnEdt.get(), "OwnedMoc must close directly on the cleanup thread");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void sharedContainersAndRegistriesAreNeverTrackedOrClosedBySessionLifecycle() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final List<String> order = harness.closeOrder;
            final DisposableScope sharedScope = new DisposableScope();
            final AtomicInteger scopeEntryCloses = new AtomicInteger();
            sharedScope.register(scopeEntryCloses::incrementAndGet);

            final AtomicInteger meshRegCloses = new AtomicInteger();
            final AtomicInteger modelingRegCloses = new AtomicInteger();
            final AtomicInteger autoMeshRegCloses = new AtomicInteger();
            final AtomicInteger tempDeformRegCloses = new AtomicInteger();

            final MeshToolRegistry meshToolRegistry = recordingCloseableProxy(
                    MeshToolRegistry.class, "mesh-registry", order, meshRegCloses, new AtomicBoolean());
            final ModelingToolRegistry modelingToolRegistry = recordingCloseableProxy(
                    ModelingToolRegistry.class, "modeling-registry", order, modelingRegCloses, new AtomicBoolean());
            final AutoMeshAlgorithmRegistry autoMeshAlgorithmRegistry = recordingCloseableProxy(
                    AutoMeshAlgorithmRegistry.class,
                    "automesh-registry",
                    order,
                    autoMeshRegCloses,
                    new AtomicBoolean());
            final TemporaryDeformToolRegistry temporaryDeformToolRegistry = recordingCloseableProxy(
                    TemporaryDeformToolRegistry.class,
                    "tempdeform-registry",
                    order,
                    tempDeformRegCloses,
                    new AtomicBoolean());

            harness.session.beginEnablePhase();
            harness.session.toWire(sharedScope);
            harness.session.toWire(meshToolRegistry);
            harness.session.toWire(modelingToolRegistry);
            harness.session.toWire(autoMeshAlgorithmRegistry);
            harness.session.toWire(temporaryDeformToolRegistry);

            assertEquals(0, harness.session.liveRegistrationCount(), "shared containers must not be tracked");

            harness.session.closeEnablePhaseRegistrations();
            harness.session.close();

            assertEquals(0, scopeEntryCloses.get(), "shared DisposableScope must not be closed");
            assertEquals(0, meshRegCloses.get(), "MeshToolRegistry must not be closed");
            assertEquals(0, modelingRegCloses.get(), "ModelingToolRegistry must not be closed");
            assertEquals(0, autoMeshRegCloses.get(), "AutoMeshAlgorithmRegistry must not be closed");
            assertEquals(0, tempDeformRegCloses.get(), "TemporaryDeformToolRegistry must not be closed");
            assertTrue(order.isEmpty());
            sharedScope.close();
            assertEquals(1, scopeEntryCloses.get(), "shared DisposableScope remains intact until explicitly closed");
        } finally {
            harness.close();
        }
    }

    @Test
    void explicitCloseAndUnregisterUntrackGeneralizedHandlesAndPreventDoubleClose() throws Exception {
        final RecordingDispatcher dispatcher = new RecordingDispatcher();
        final Harness harness = new Harness(new RecordingGatewayEventBus(), dispatcher);
        try {
            final List<String> order = harness.closeOrder;
            final AtomicInteger cameraScaleCloses = new AtomicInteger();
            final AtomicInteger ownedModelCloses = new AtomicInteger();
            final AtomicInteger fileChooserUnregisters = new AtomicInteger();

            final OwPreviewService.CameraScaleSubscription cameraScaleSub =
                    new OwPreviewService.CameraScaleSubscription() {
                        @Override
                        public boolean active() {
                            return cameraScaleCloses.get() == 0;
                        }

                        @Override
                        public String unavailableReason() {
                            return "";
                        }

                        @Override
                        public void close() {
                            cameraScaleCloses.incrementAndGet();
                            order.add("camera-scale");
                        }
                    };
            final OwnedModel ownedModel = recordingCloseableProxy(
                    OwnedModel.class, "owned-model", order, ownedModelCloses, new AtomicBoolean());
            final FileChooserHistoryService.Registration fileChooserReg = () -> {
                fileChooserUnregisters.incrementAndGet();
                order.add("file-chooser");
            };

            final long cameraHandle = harness.handleFor(cameraScaleSub);
            final long modelHandle = harness.handleFor(ownedModel);
            final long fileChooserHandle = harness.handleFor(fileChooserReg);
            assertEquals(3, harness.session.liveRegistrationCount());

            final int cameraCloseId =
                    dispatcher.registerMethod(OwPreviewService.CameraScaleSubscription.class.getName(), "close");
            final int modelCloseId = dispatcher.registerMethod(OwnedModel.class.getName(), "close");
            final int unregisterId =
                    dispatcher.registerMethod(FileChooserHistoryService.Registration.class.getName(), "unregister");

            harness.session.handleInvoke(cameraCloseId, cameraHandle, List.of());
            assertEquals(1, cameraScaleCloses.get());
            assertEquals(2, harness.session.liveRegistrationCount());

            harness.session.handleInvoke(modelCloseId, modelHandle, List.of());
            assertEquals(1, ownedModelCloses.get());
            assertEquals(1, harness.session.liveRegistrationCount());

            harness.session.handleInvoke(unregisterId, fileChooserHandle, List.of());
            assertEquals(1, fileChooserUnregisters.get());
            assertEquals(0, harness.session.liveRegistrationCount());

            harness.session.close();
            assertEquals(1, cameraScaleCloses.get(), "session.close must not double-close CameraScaleSubscription");
            assertEquals(1, ownedModelCloses.get(), "session.close must not double-close OwnedModel");
            assertEquals(
                    1,
                    fileChooserUnregisters.get(),
                    "session.close must not double-close FileChooserHistoryService.Registration");
        } finally {
            harness.close();
        }
    }

    @Test
    void previewFrameSourceReadScopeAndUserFileHandleAreTrackedAndClosedOffEdt() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final List<String> order = harness.closeOrder;
            final AtomicInteger previewCloses = new AtomicInteger();
            final AtomicBoolean previewOnEdt = new AtomicBoolean(true);
            final AtomicInteger readScopeCloses = new AtomicInteger();
            final AtomicBoolean readScopeOnEdt = new AtomicBoolean(true);
            final AtomicInteger userFileCloses = new AtomicInteger();
            final AtomicBoolean userFileOnEdt = new AtomicBoolean(true);

            final PreviewFrameSource previewFrameSource = recordingCloseableProxy(
                    PreviewFrameSource.class, "preview-frame", order, previewCloses, previewOnEdt);
            final CubismModel.ReadScope readScope = recordingCloseableProxy(
                    CubismModel.ReadScope.class, "read-scope", order, readScopeCloses, readScopeOnEdt);
            final UserFileHandle userFileHandle =
                    recordingCloseableProxy(UserFileHandle.class, "user-file", order, userFileCloses, userFileOnEdt);

            harness.session.toWire(previewFrameSource);
            harness.session.toWire(readScope);
            harness.session.toWire(userFileHandle);
            assertEquals(3, harness.session.liveRegistrationCount());

            harness.session.close();

            assertEquals(1, previewCloses.get());
            assertEquals(1, readScopeCloses.get());
            assertEquals(1, userFileCloses.get());
            assertEquals(List.of("user-file", "read-scope", "preview-frame"), order);
            assertFalse(previewOnEdt.get());
            assertFalse(readScopeOnEdt.get());
            assertFalse(userFileOnEdt.get());
            assertEquals(0, harness.session.liveRegistrationCount());

            // Export after close must close immediately to prevent orphan handles.
            final AtomicInteger lateReadScopeCloses = new AtomicInteger();
            final CubismModel.ReadScope lateReadScope = recordingCloseableProxy(
                    CubismModel.ReadScope.class, "late-read-scope", order, lateReadScopeCloses, new AtomicBoolean());
            assertNotNull(harness.session.toWire(lateReadScope));
            assertEquals(1, lateReadScopeCloses.get());
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void closingRegistrationsNotifiesCallbackReleaseAcrossExplicitEnableAndSessionClose() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final Harness harness = new Harness(broker, new RecordingDispatcher());
        try {
            final long busHandle = harness.handleFor(harness.bus);
            harness.session.handleOverload(EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(101));
            harness.session.beginEnablePhase();
            final long enableHandle102 = harness.handleOf(harness.session.handleOverload(
                    EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(102)));
            harness.session.handleOverload(EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(103));

            assertTrue(harness.releasedCallbacks.isEmpty());

            // Explicit close via AutoCloseable fallback immediately notifies CB_RELEASE for 102
            harness.session.handleOverload(Registration.class.getName(), "close", enableHandle102, List.of());
            assertEquals(List.of(List.of(102)), harness.releasedCallbacks);

            // Enable-phase drain notifies CB_RELEASE for remaining enable callback 103
            harness.session.closeEnablePhaseRegistrations();
            assertEquals(List.of(List.of(102), List.of(103)), harness.releasedCallbacks);

            // Session close notifies CB_RELEASE for init-phase callback 101
            harness.session.close();
            assertEquals(List.of(List.of(102), List.of(103), List.of(101)), harness.releasedCallbacks);
        } finally {
            harness.close();
        }
    }

    @Test
    void subscribeDescriptorPreservesFailureBoundaryAndNoFailureInterceptionOnPluginEventBus() throws Exception {
        final List<RuntimeEventBroker.SubscriberFailure> recordedFailures = new CopyOnWriteArrayList<>();
        final List<FailureContext> adviceContexts = new CopyOnWriteArrayList<>();
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final RuntimeEventBroker broker =
                new RuntimeEventBroker(scheduler, 64, ignored -> {}, recordedFailures::add, Duration.ofMillis(75));
        final var owner = broker.admit(PLUGIN_ID);
        owner.activate();
        final DescriptorFailureAdvice advice = new DescriptorFailureAdvice(adviceContexts);
        broker.registerAnnotated(owner.key(), List.of(), List.of(advice));

        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final PythonSdkGatewaySession.CallbackSender failingSender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                    throw new IllegalStateException("handler boom " + callbackId);
                }

                @Override
                public void sendAsyncCallback(
                        final int callbackId,
                        final String methodName,
                        final long rootContextHandleId,
                        final List<Object> wireArgs,
                        final String eventTypeName,
                        final long slowThresholdNanos) {
                    throw new IllegalStateException("handler boom " + callbackId);
                }
            };
            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    FakePluginContext.builder()
                            .eventBus(bus)
                            .permissions(List.of(permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE)))
                            .build(),
                    null,
                    handles,
                    new RecordingDispatcher(),
                    null,
                    failingSender,
                    Duration.ofSeconds(5));

            final long busHandle = ((Number) ((Map<?, ?>) session.toWire(bus)).get("$h")).longValue();
            // Handler A: intercepted by @ExceptionAdvice (noFailureInterception = false)
            final Map<String, Object> descMapA = Map.of(
                    "eventType", ScriptEvent.class.getName(),
                    "priority", Map.of("v", "NORMAL"),
                    "threadAffinity", Map.of("v", "ASYNC"),
                    "failureBoundary", "boundary.intercepted",
                    "noFailureInterception", Boolean.FALSE,
                    "signature", "plugin#handler_a",
                    "listener", Map.of("$cb", 201));
            session.handleOverload(EventBus.class.getName(), "subscribeDescriptor", busHandle, List.of(descMapA));

            // Handler B: bypasses @ExceptionAdvice (noFailureInterception = true)
            final Map<String, Object> descMapB = Map.of(
                    "eventType", ScriptEvent.class.getName(),
                    "priority", Map.of("v", "NORMAL"),
                    "threadAffinity", Map.of("v", "ASYNC"),
                    "failureBoundary", "boundary.unintercepted",
                    "noFailureInterception", Boolean.TRUE,
                    "signature", "plugin#handler_b",
                    "listener", Map.of("$cb", 202));
            session.handleOverload(EventBus.class.getName(), "subscribeDescriptor", busHandle, List.of(descMapB));

            assertEquals(2, session.liveRegistrationCount());
            broker.publish(owner.key(), new ScriptEvent("trigger"));

            final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while ((adviceContexts.size() < 1 || recordedFailures.size() < 2) && System.nanoTime() < deadline) {
                Thread.sleep(10L);
            }

            assertEquals(1, adviceContexts.size(), "Only handler A should be intercepted by @ExceptionAdvice");
            assertEquals("boundary.intercepted", adviceContexts.get(0).operationId());
            assertEquals(2, recordedFailures.size());
            final long advisedCount = recordedFailures.stream()
                    .filter(RuntimeEventBroker.SubscriberFailure::advised)
                    .count();
            final long unadvisedCount =
                    recordedFailures.stream().filter(f -> !f.advised()).count();
            assertEquals(1L, advisedCount, "Handler A failure must be marked advised");
            assertEquals(1L, unadvisedCount, "Handler B failure must bypass @ExceptionAdvice");

            session.close();
            assertEquals(0, session.liveRegistrationCount());
            assertFalse(broker.hasObserversFor(ScriptEvent.class));
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @ExceptionAdvice
    public static final class DescriptorFailureAdvice {
        private final List<FailureContext> contexts;

        DescriptorFailureAdvice(final List<FailureContext> contexts) {
            this.contexts = contexts;
        }

        @HandlesException(IllegalStateException.class)
        public void onFailure(final IllegalStateException failure, final FailureContext context) {
            contexts.add(context);
        }
    }

    @Test
    void subscribeDescriptorFallsBackCleanlyForNonPluginEventBus() throws Exception {
        final RecordingGatewayEventBus bus = new RecordingGatewayEventBus();
        final Harness harness = new Harness(bus, new RecordingDispatcher());
        try {
            final long busHandle = harness.handleFor(bus);
            final Map<String, Object> customDesc = Map.of(
                    "providerId",
                    "dev.test.provider",
                    "eventId",
                    "demo.topic",
                    "priority",
                    Map.of("v", "NORMAL"),
                    "threadAffinity",
                    Map.of("v", "ASYNC"),
                    "failureBoundary",
                    "boundary.custom",
                    "noFailureInterception",
                    Boolean.TRUE,
                    "signature",
                    "plugin#on_custom",
                    "listener",
                    Map.of("$cb", 301));
            harness.session.handleOverload(
                    EventBus.class.getName(), "subscribeDescriptor", busHandle, List.of(customDesc));

            assertEquals(1, bus.liveSubscriptions());
            assertEquals(1, harness.session.liveRegistrationCount());

            harness.session.close();
            assertEquals(0, bus.liveSubscriptions());
            assertEquals(List.of(List.of(301)), harness.releasedCallbacks);
        } finally {
            harness.close();
        }
    }

    @Test
    void narrowedSessionSubscribeDescriptorFiltersRestrictedSubtypesOnRootEvent() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final PluginEventBus hostBus =
                new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll());
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        final List<Integer> deliveredCallbacks = new CopyOnWriteArrayList<>();
        final List<List<Integer>> releasedCallbacks = new CopyOnWriteArrayList<>();
        final PythonSdkGatewaySession.CallbackSender callbackSender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {
                deliveredCallbacks.add(callbackId);
            }

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                releasedCallbacks.add(List.copyOf(callbackIds));
            }
        };
        final PluginContext hostContext = FakePluginContext.builder()
                .eventBus(hostBus)
                .permissions(List.of(
                        permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                        permission(PermissionIds.TURBOISM_EVENT_PUBLISH),
                        permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ)))
                .build();
        final PythonSdkGatewaySession narrowedSession = new PythonSdkGatewaySession(
                OWNER_ID,
                hostContext,
                Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                handles,
                new RecordingDispatcher(),
                null,
                callbackSender,
                Duration.ofSeconds(5));
        try {
            final PluginContext effectiveContext =
                    (PluginContext) handles.resolve(OWNER_ID, narrowedSession.rootContextHandleId());
            final long narrowedBusHandle =
                    handles.register(OWNER_ID, effectiveContext.eventBus(), EventBus.class.getName());

            // Subscribing directly to a restricted Cubism event via subscribeDescriptor must fail closed
            // and release the wire callback ID allocated for that failed call.
            final Map<String, Object> deniedDesc = Map.of(
                    "eventType",
                    SelectionChangedEvent.class.getName(),
                    "priority",
                    Map.of("v", "NORMAL"),
                    "threadAffinity",
                    Map.of("v", "ASYNC"),
                    "listener",
                    Map.of("$cb", 401));
            assertThrows(
                    CubismPermissionException.class,
                    () -> narrowedSession.handleOverload(
                            EventBus.class.getName(), "subscribeDescriptor", narrowedBusHandle, List.of(deniedDesc)));
            assertEquals(List.of(List.of(401)), releasedCallbacks);

            // Subscribing to root EventBus.TurboismEvent via subscribeDescriptor must succeed,
            // deliver permitted events, and filter out restricted Cubism subtypes outside the narrowed grant.
            final Map<String, Object> rootDesc = Map.of(
                    "eventType",
                    EventBus.TurboismEvent.class.getName(),
                    "priority",
                    Map.of("v", "NORMAL"),
                    "threadAffinity",
                    Map.of("v", "ASYNC"),
                    "failureBoundary",
                    "narrowed.root.boundary",
                    "signature",
                    "script#on_root",
                    "listener",
                    Map.of("$cb", 402));
            narrowedSession.handleOverload(
                    EventBus.class.getName(), "subscribeDescriptor", narrowedBusHandle, List.of(rootDesc));

            // Publish a restricted Cubism event: must be filtered out by NarrowedEventBus per-event enforcement.
            final SelectionSummary emptySelection = new SelectionSummary(
                    Optional.empty(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), List.of());
            broker.publishRuntime(new SelectionChangedEvent(emptySelection, emptySelection));
            assertTrue(
                    deliveredCallbacks.isEmpty(),
                    "narrowed subscribeDescriptor on TurboismEvent must not receive restricted Cubism subtypes");

            // Publish an unrestricted runtime event: must still be delivered to root TurboismEvent subscriber.
            broker.publishRuntime(new ScriptEvent("allowed"));
            assertEquals(List.of(402), deliveredCallbacks);

            narrowedSession.close();
            assertEquals(List.of(List.of(401), List.of(402)), releasedCallbacks);
        } finally {
            narrowedSession.close();
            scope.close();
        }
    }

    @Test
    void failedInvokeAndOverloadCallsEmitCbReleaseForWireCallbacks() throws Exception {
        final RecordingDispatcher dispatcher = new RecordingDispatcher();
        final Harness harness = new Harness(new RecordingGatewayEventBus(), dispatcher);
        try {
            final long busHandle = harness.handleFor(harness.bus);
            final int failingMethodId = dispatcher.registerMethod(EventBus.class.getName(), "failingOp");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> harness.session.handleInvoke(
                            failingMethodId,
                            busHandle,
                            List.of(Map.of("$cb", 501), Map.of("$cbm", Map.of("onEvent", 502, "onError", 503)))));
            assertEquals(1, harness.releasedCallbacks.size());
            assertEquals(Set.of(501, 502, 503), Set.copyOf(harness.releasedCallbacks.get(0)));

            assertThrows(
                    IllegalArgumentException.class,
                    () -> harness.session.handleOverload(
                            EventBus.class.getName(), "unknownOverload", busHandle, List.of(Map.of("$cb", 504))));
            assertEquals(2, harness.releasedCallbacks.size());
            assertEquals(List.of(504), harness.releasedCallbacks.get(1));
        } finally {
            harness.close();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends AutoCloseable> T recordingCloseableProxy(
            final Class<T> iface,
            final String name,
            final List<String> journal,
            final AtomicInteger closes,
            final AtomicBoolean closedOnEdt) {
        return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> {
            if ("close".equals(method.getName()) && (args == null || args.length == 0)) {
                closedOnEdt.set(SwingUtilities.isEventDispatchThread());
                closes.incrementAndGet();
                journal.add(name);
                return null;
            }
            if ("toString".equals(method.getName())) {
                return name;
            }
            if ("hashCode".equals(method.getName())) {
                return System.identityHashCode(proxy);
            }
            if ("equals".equals(method.getName())) {
                return proxy == args[0];
            }
            throw new UnsupportedOperationException("Unexpected call: " + method.getName());
        });
    }

    @Test
    void synchronousOneShotCallbacksReleaseInlineOnInvAndOvlWhileAsyncAndTrackedStayAlive() throws Exception {
        final RecordingDispatcher dispatcher = new RecordingDispatcher();
        final int txExecuteId = dispatcher.registerMethod(AuthoringTransactionService.class.getName(), "execute");
        final int uiCallId = dispatcher.registerMethod(UiScheduler.class.getName(), "callOnUiThread");
        final int asyncFutureId = dispatcher.registerMethod("dev.turboism.sdk.test.AsyncService", "submitAsync");
        final int persistentId = dispatcher.registerMethod("dev.turboism.sdk.test.PersistentService", "attach");
        final Harness harness = new Harness(new RecordingGatewayEventBus(), dispatcher);
        try {
            final AuthoringTransactionService txService = AuthoringTransactionService.unavailable();
            final long txHandle = harness.handleFor(txService);
            final long busHandle = harness.handleFor(harness.bus);
            final UiScheduler uiScheduler = new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                    return () -> {};
                }
            };
            final long uiHandle = harness.handleFor(uiScheduler);

            // INV path: call-scoped synchronous one-shot callback returns inline relCbs
            final PythonSdkGatewaySession.InvokeResponse invResp = harness.session.handleInvokeWithMetadata(
                    txExecuteId, txHandle, List.of("label", Map.of("$cb", 501)));
            assertEquals(List.of(501), invResp.releasedCallbackIds());

            // OVL path: call-scoped synchronous one-shot callback returns inline relCbs
            final PythonSdkGatewaySession.InvokeResponse ovlResp = harness.session.handleOverloadWithMetadata(
                    UiScheduler.class.getName(), "callOnUiThread", uiHandle, List.of(Map.of("$cb", 502), 1000L));
            assertEquals(List.of(502), ovlResp.releasedCallbackIds());

            // Tracked Registration: owned by trackedRegistrations, never inline-released
            final PythonSdkGatewaySession.InvokeResponse subResp = harness.session.handleOverloadWithMetadata(
                    EventBus.class.getName(), "subscribe", busHandle, subscribeArgs(503));
            assertTrue(subResp.releasedCallbackIds().isEmpty());

            // Async CompletionStage return: never inline-released
            final PythonSdkGatewaySession.InvokeResponse asyncResp =
                    harness.session.handleInvokeWithMetadata(asyncFutureId, null, List.of(Map.of("$cb", 504)));
            assertTrue(asyncResp.releasedCallbackIds().isEmpty());

            // Unmanaged persistent method (not in call-scoped allowlist): never inline-released
            final PythonSdkGatewaySession.InvokeResponse persistentResp =
                    harness.session.handleInvokeWithMetadata(persistentId, null, List.of(Map.of("$cb", 505)));
            assertTrue(persistentResp.releasedCallbackIds().isEmpty());

            // Verify INV uiCallId also works directly
            final PythonSdkGatewaySession.InvokeResponse uiInvResp =
                    harness.session.handleInvokeWithMetadata(uiCallId, uiHandle, List.of(Map.of("$cb", 506), 1000L));
            assertEquals(List.of(506), uiInvResp.releasedCallbackIds());
        } finally {
            harness.close();
        }
    }

    @Test
    void runtimeExportPreflightEngineSyncCallbacksReleaseInlineOnInvAndOvlAndOnCancellation() throws Exception {
        final AtomicBoolean shouldCancel = new AtomicBoolean(false);
        final AtomicInteger materializedProxies = new AtomicInteger();
        final RecordingDispatcher dispatcher = new RecordingDispatcher() {
            @Override
            public boolean isStaticCall(final int methodId) {
                return RuntimeExportPreflightEngine.class.getName().equals(ownerBinaryName(methodId));
            }

            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                if (RuntimeExportPreflightEngine.class.getName().equals(ownerBinaryName(methodId))) {
                    try {
                        final Object callback = bridge.fromWire(args[args.length - 1], BooleanSupplier.class);
                        assertTrue(callback instanceof BooleanSupplier);
                        materializedProxies.incrementAndGet();
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                    if (shouldCancel.get()) {
                        throw new CancellationException("preflight cancelled");
                    }
                    return "ok";
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final String owner = RuntimeExportPreflightEngine.class.getName();
        final int evaluateId = dispatcher.registerMethod(owner, "evaluate");
        final int scanFidelityId = dispatcher.registerMethod(owner, "scanFidelity");
        final Harness harness = new Harness(
                new RecordingGatewayEventBus(),
                dispatcher,
                List.of(permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ)));
        try {
            // INV path for RuntimeExportPreflightEngine.evaluate (static call, receiver == null)
            final PythonSdkGatewaySession.InvokeResponse evalInvResp = harness.session.handleInvokeWithMetadata(
                    evaluateId, null, List.of("cubism", "options", Map.of("$cb", 601, "sync", true)));
            assertEquals(List.of(601), evalInvResp.releasedCallbackIds());
            assertTrue(harness.releasedCallbacks.isEmpty());

            // OVL path for RuntimeExportPreflightEngine.evaluate
            final PythonSdkGatewaySession.InvokeResponse evalOvlResp = harness.session.handleOverloadWithMetadata(
                    owner, "evaluate", null, List.of("cubism", "options", Map.of("$cb", 602, "sync", true)));
            assertEquals(List.of(602), evalOvlResp.releasedCallbackIds());
            assertTrue(harness.releasedCallbacks.isEmpty());

            // INV path for RuntimeExportPreflightEngine.scanFidelity
            final PythonSdkGatewaySession.InvokeResponse scanInvResp = harness.session.handleInvokeWithMetadata(
                    scanFidelityId, null, List.of("model", "V5_00_00", Map.of("$cb", 603, "sync", true)));
            assertEquals(List.of(603), scanInvResp.releasedCallbackIds());
            assertTrue(harness.releasedCallbacks.isEmpty());

            // OVL path for RuntimeExportPreflightEngine.scanFidelity
            final PythonSdkGatewaySession.InvokeResponse scanOvlResp = harness.session.handleOverloadWithMetadata(
                    owner, "scanFidelity", null, List.of("model", "V5_00_00", Map.of("$cb", 604, "sync", true)));
            assertEquals(List.of(604), scanOvlResp.releasedCallbackIds());
            assertTrue(harness.releasedCallbacks.isEmpty());

            // Exception path (CancellationException) still releases callbacks via existing catch cleanup
            shouldCancel.set(true);
            assertThrows(
                    CancellationException.class,
                    () -> harness.session.handleInvokeWithMetadata(
                            evaluateId, null, List.of("cubism", "options", Map.of("$cb", 605, "sync", true))));
            assertEquals(List.of(List.of(605)), harness.releasedCallbacks);

            assertThrows(
                    CancellationException.class,
                    () -> harness.session.handleOverloadWithMetadata(
                            owner,
                            "scanFidelity",
                            null,
                            List.of("model", "V5_00_00", Map.of("$cb", 606, "sync", true))));
            assertEquals(List.of(List.of(605), List.of(606)), harness.releasedCallbacks);
            assertEquals(6, materializedProxies.get());
        } finally {
            harness.close();
        }
    }

    @Test
    void unmanagedCallbackProxiesReleaseViaCleanerOnGcWhileTrackedRegistrationDisarmsCleaner() throws Exception {
        final CountDownLatch singleReleased = new CountDownLatch(1);
        final CountDownLatch multiReleased = new CountDownLatch(1);
        final List<List<Integer>> releasedBatches = new CopyOnWriteArrayList<>();
        final AtomicReference<Object> capturedProxy = new AtomicReference<>();

        final SdkDispatchTable dispatcher = new RecordingDispatcher() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                try {
                    if ("captureSingle".equals(memberName(methodId))) {
                        capturedProxy.set(bridge.fromWire(args[0], Runnable.class));
                        return "stored";
                    }
                    if ("captureMulti".equals(memberName(methodId))) {
                        capturedProxy.set(bridge.fromWire(args[0], MultiCallbackTarget.class));
                        return "stored";
                    }
                    if ("captureTracked".equals(memberName(methodId))) {
                        // Proxy is created and discarded immediately, but method returns a tracked Registration.
                        bridge.fromWire(args[0], Runnable.class);
                        return (Registration) () -> {};
                    }
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final RecordingDispatcher recDispatcher = (RecordingDispatcher) dispatcher;
        final int singleMethodId = recDispatcher.registerMethod("dev.turboism.sdk.test.Holder", "captureSingle");
        final int multiMethodId = recDispatcher.registerMethod("dev.turboism.sdk.test.Holder", "captureMulti");
        final int trackedMethodId = recDispatcher.registerMethod("dev.turboism.sdk.test.Holder", "captureTracked");

        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                final List<Integer> copy = List.copyOf(callbackIds);
                releasedBatches.add(copy);
                if (copy.contains(701)) {
                    singleReleased.countDown();
                }
                if (copy.contains(702) && copy.contains(703)) {
                    multiReleased.countDown();
                }
            }
        };
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                OWNER_ID,
                FakePluginContext.builder()
                        .eventBus(new RecordingGatewayEventBus())
                        .permissions(List.of(permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE)))
                        .build(),
                null,
                handles,
                dispatcher,
                null,
                sender,
                Duration.ofSeconds(5));
        try {
            // 1. Single-method unmanaged proxy
            final PythonSdkGatewaySession.InvokeResponse singleResp =
                    session.handleInvokeWithMetadata(singleMethodId, null, List.of(Map.of("$cb", 701)));
            assertTrue(singleResp.releasedCallbackIds().isEmpty());
            WeakReference<Object> singleWeak = new WeakReference<>(capturedProxy.getAndSet(null));
            assertNotNull(singleWeak.get());

            // 2. Multi-method unmanaged proxy
            final PythonSdkGatewaySession.InvokeResponse multiResp = session.handleInvokeWithMetadata(
                    multiMethodId, null, List.of(Map.of("$cbm", Map.of("onStart", 702, "onStop", 703))));
            assertTrue(multiResp.releasedCallbackIds().isEmpty());
            WeakReference<Object> multiWeak = new WeakReference<>(capturedProxy.getAndSet(null));
            assertNotNull(multiWeak.get());

            // 3. Tracked Registration proxy (Cleaner must be disarmed so GC does not release 704 prematurely)
            final PythonSdkGatewaySession.InvokeResponse trackedResp =
                    session.handleInvokeWithMetadata(trackedMethodId, null, List.of(Map.of("$cb", 704)));
            assertTrue(trackedResp.releasedCallbackIds().isEmpty());

            final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while ((singleReleased.getCount() > 0 || multiReleased.getCount() > 0)
                    && System.nanoTime() < deadlineNanos) {
                System.gc();
                if (singleReleased.getCount() > 0) {
                    singleReleased.await(50, TimeUnit.MILLISECONDS);
                } else {
                    multiReleased.await(50, TimeUnit.MILLISECONDS);
                }
            }
            assertEquals(0, singleReleased.getCount(), "Cleaner must send CB_RELEASE for GC'd single-method proxy");
            assertEquals(0, multiReleased.getCount(), "Cleaner must send CB_RELEASE for GC'd multi-method proxy");
            assertFalse(
                    releasedBatches.stream().anyMatch(batch -> batch.contains(704)),
                    "Tracked Registration must disarm Cleaner so callback 704 is not prematurely released on GC");
        } finally {
            scope.close();
        }
    }

    @Test
    void runUiTeardownDoesNotReleaseInlineAndStaysLiveForDeferredExecutionUntilGc() throws Exception {
        final AtomicReference<Runnable> deferredTeardown = new AtomicReference<>();
        final AtomicInteger syncDispatches = new AtomicInteger();
        final CountDownLatch cleanerReleased = new CountDownLatch(1);
        final List<List<Integer>> releasedBatches = new CopyOnWriteArrayList<>();

        final RecordingDispatcher dispatcher = new RecordingDispatcher() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                if ("runUiTeardown".equals(memberName(methodId))) {
                    try {
                        deferredTeardown.set(bridge.fromWire(args[0], Runnable.class));
                        return Boolean.FALSE;
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final int teardownMethodId = dispatcher.registerMethod(UiScheduler.class.getName(), "runUiTeardown");

        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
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
                if (callbackId == 801) {
                    syncDispatches.incrementAndGet();
                }
                return null;
            }

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout,
                    final PythonSdkGatewaySession.InlineRpcAcceptor inlineRpcAcceptor) {
                if (callbackId == 801) {
                    syncDispatches.incrementAndGet();
                }
                return CompletableFuture.completedFuture(null);
            }

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                final List<Integer> copy = List.copyOf(callbackIds);
                releasedBatches.add(copy);
                if (copy.contains(801)) {
                    cleanerReleased.countDown();
                }
            }
        };
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                OWNER_ID,
                FakePluginContext.builder()
                        .eventBus(new RecordingGatewayEventBus())
                        .permissions(List.of(permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE)))
                        .build(),
                null,
                handles,
                dispatcher,
                null,
                sender,
                Duration.ofSeconds(5));
        try {
            final UiScheduler uiScheduler = new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                    return () -> {};
                }
            };
            final long uiHandle = handles.register(OWNER_ID, uiScheduler, UiScheduler.class.getName());

            final PythonSdkGatewaySession.InvokeResponse response =
                    session.handleInvokeWithMetadata(teardownMethodId, uiHandle, List.of(Map.of("$cb", 801), 50L));
            assertEquals(Boolean.FALSE, response.wireValue());
            assertTrue(
                    response.releasedCallbackIds().isEmpty(),
                    "UiScheduler.runUiTeardown must not release callbacks inline because cleanup may run later");
            assertTrue(releasedBatches.isEmpty(), "Deferred teardown callback must not be released before running");

            Runnable queuedCleanup = deferredTeardown.getAndSet(null);
            assertNotNull(queuedCleanup);
            queuedCleanup.run();
            assertEquals(1, syncDispatches.get(), "Deferred teardown runnable must execute cleanly after RES");

            final WeakReference<Runnable> weakCleanup = new WeakReference<>(queuedCleanup);
            queuedCleanup = null;
            assertNotNull(weakCleanup);

            final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (cleanerReleased.getCount() > 0 && System.nanoTime() < deadlineNanos) {
                System.gc();
                cleanerReleased.await(50, TimeUnit.MILLISECONDS);
            }
            assertEquals(
                    0,
                    cleanerReleased.getCount(),
                    "Cleaner must release deferred runUiTeardown callback after execution and GC");
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void callScopedMethodReturningCompletionStageArmsCleanerInsteadOfReleasingInline() throws Exception {
        final AtomicReference<Object> capturedProxy = new AtomicReference<>();
        final CountDownLatch cleanerReleased = new CountDownLatch(1);

        final RecordingDispatcher dispatcher = new RecordingDispatcher() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                if ("callOnUiThread".equals(memberName(methodId))) {
                    try {
                        capturedProxy.set(bridge.fromWire(args[0], Runnable.class));
                        return CompletableFuture.completedFuture("async-result");
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final int uiCallId = dispatcher.registerMethod(UiScheduler.class.getName(), "callOnUiThread");

        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                if (callbackIds.contains(802)) {
                    cleanerReleased.countDown();
                }
            }
        };
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                OWNER_ID,
                FakePluginContext.builder()
                        .eventBus(new RecordingGatewayEventBus())
                        .permissions(List.of(permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE)))
                        .build(),
                null,
                handles,
                dispatcher,
                null,
                sender,
                Duration.ofSeconds(5));
        try {
            final UiScheduler uiScheduler = new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                    return () -> {};
                }
            };
            final long uiHandle = handles.register(OWNER_ID, uiScheduler, UiScheduler.class.getName());

            final PythonSdkGatewaySession.InvokeResponse response =
                    session.handleInvokeWithMetadata(uiCallId, uiHandle, List.of(Map.of("$cb", 802), 50L));
            assertTrue(response.releasedCallbackIds().isEmpty(), "CompletionStage return must withhold inline relCbs");
            capturedProxy.set(null);

            final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (cleanerReleased.getCount() > 0 && System.nanoTime() < deadlineNanos) {
                System.gc();
                cleanerReleased.await(50, TimeUnit.MILLISECONDS);
            }
            assertEquals(
                    0,
                    cleanerReleased.getCount(),
                    "Call-scoped method returning CompletionStage must arm Cleaner fallback");
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void edtCallScopedSyncCallbackReleasesInlineWithoutOrphanCleanerAfterGc() throws Exception {
        final AtomicReference<WeakReference<Object>> weakProxyRef = new AtomicReference<>();
        final AtomicBoolean ranOnEdt = new AtomicBoolean(false);
        final List<List<Integer>> releasedBatches = new CopyOnWriteArrayList<>();

        final RecordingDispatcher dispatcher = new RecordingDispatcher() {
            @Override
            public boolean requiresUiThread(final int methodId) {
                return "filter".equals(memberName(methodId));
            }

            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                if ("filter".equals(memberName(methodId))) {
                    ranOnEdt.set(SwingUtilities.isEventDispatchThread());
                    try {
                        final Object proxy = bridge.fromWire(args[0], Predicate.class);
                        weakProxyRef.set(new WeakReference<>(proxy));
                        return List.of();
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final int filterMethodId = dispatcher.registerMethod(Parameters.class.getName(), "filter");

        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                releasedBatches.add(List.copyOf(callbackIds));
            }
        };
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                OWNER_ID,
                FakePluginContext.builder()
                        .eventBus(new RecordingGatewayEventBus())
                        .permissions(List.of(permission(PermissionIds.TURBOISM_CUBISM_PARAMETER_READ)))
                        .build(),
                null,
                handles,
                dispatcher,
                null,
                sender,
                Duration.ofSeconds(5));
        try {
            final PythonSdkGatewaySession.InvokeResponse response =
                    session.handleInvokeWithMetadata(filterMethodId, null, List.of(Map.of("$cb", 901)));
            assertTrue(ranOnEdt.get(), "Parameters#filter must execute on Swing EDT");
            assertEquals(List.of(901), response.releasedCallbackIds(), "One-shot callback must release inline");

            final WeakReference<Object> weakProxy = weakProxyRef.get();
            assertNotNull(weakProxy);
            final CountDownLatch gcWait = new CountDownLatch(1);
            final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (weakProxy.get() != null && System.nanoTime() < deadlineNanos) {
                System.gc();
                gcWait.await(25, TimeUnit.MILLISECONDS);
            }
            System.gc();
            gcWait.await(50, TimeUnit.MILLISECONDS);
            assertTrue(
                    releasedBatches.isEmpty(),
                    () -> "No orphan Cleaner may emit duplicate CB_RELEASE after inline relCbs: " + releasedBatches);
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void edtRegistrationReturnTracksCallbackAndDisarmsOrphanCleanerAcrossGc() throws Exception {
        final AtomicReference<WeakReference<Object>> weakProxyRef = new AtomicReference<>();
        final AtomicBoolean ranOnEdt = new AtomicBoolean(false);
        final List<List<Integer>> releasedBatches = new CopyOnWriteArrayList<>();
        final List<String> closeOrder = new CopyOnWriteArrayList<>();
        final JournalledRegistration reg = new JournalledRegistration("edt-reg", closeOrder);

        final RecordingDispatcher dispatcher = new RecordingDispatcher() {
            @Override
            public boolean requiresUiThread(final int methodId) {
                return "runOnUiThread".equals(memberName(methodId));
            }

            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                if ("runOnUiThread".equals(memberName(methodId))) {
                    ranOnEdt.set(SwingUtilities.isEventDispatchThread());
                    try {
                        final Object proxy = bridge.fromWire(args[0], Runnable.class);
                        weakProxyRef.set(new WeakReference<>(proxy));
                        return reg;
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final int uiRegMethodId = dispatcher.registerMethod(UiScheduler.class.getName(), "runOnUiThread");
        final int closeMethodId = dispatcher.registerMethod(Registration.class.getName(), "close");

        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                releasedBatches.add(List.copyOf(callbackIds));
            }
        };
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                OWNER_ID,
                FakePluginContext.builder()
                        .eventBus(new RecordingGatewayEventBus())
                        .permissions(List.of(permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE)))
                        .build(),
                null,
                handles,
                dispatcher,
                null,
                sender,
                Duration.ofSeconds(5));
        try {
            final PythonSdkGatewaySession.InvokeResponse response =
                    session.handleInvokeWithMetadata(uiRegMethodId, null, List.of(Map.of("$cb", 902)));
            assertTrue(ranOnEdt.get(), "Registration factory must execute on Swing EDT");
            assertTrue(response.releasedCallbackIds().isEmpty(), "Registration callback must not release inline");
            assertEquals(1, session.liveRegistrationCount());

            // Force GC of the callback proxy: disarmed Cleaner must NOT prematurely evict callback 902.
            final WeakReference<Object> weakProxy = weakProxyRef.get();
            assertNotNull(weakProxy);
            final CountDownLatch gcWait = new CountDownLatch(1);
            final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (weakProxy.get() != null && System.nanoTime() < deadlineNanos) {
                System.gc();
                gcWait.await(25, TimeUnit.MILLISECONDS);
            }
            System.gc();
            gcWait.await(50, TimeUnit.MILLISECONDS);
            assertTrue(
                    releasedBatches.isEmpty(),
                    () -> "GC of proxy must not prematurely release tracked registration callback: " + releasedBatches);

            // Explicit close releases callback 902 exactly once.
            final long regHandle = ((Number) ((Map<?, ?>) response.wireValue()).get("$h")).longValue();
            session.handleInvoke(closeMethodId, regHandle, List.of());
            assertEquals(1, reg.closeCount());
            assertEquals(0, session.liveRegistrationCount());
            assertEquals(List.of(List.of(902)), releasedBatches);

            session.close();
            assertEquals(List.of(List.of(902)), releasedBatches, "Session close must not duplicate callback release");
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void scopedTurnPropagatesCallCallbackContextForOneShotAndRegistrationCalls() throws Exception {
        final AtomicReference<WeakReference<Object>> oneShotWeakProxy = new AtomicReference<>();
        final AtomicReference<WeakReference<Object>> regWeakProxy = new AtomicReference<>();
        final AtomicReference<Thread> ownerThreadRef = new AtomicReference<>();
        final AtomicReference<Thread> oneShotExecThread = new AtomicReference<>();
        final AtomicReference<Thread> regExecThread = new AtomicReference<>();
        final List<List<Integer>> releasedBatches = new CopyOnWriteArrayList<>();
        final List<String> closeOrder = new CopyOnWriteArrayList<>();
        final JournalledRegistration scopedReg = new JournalledRegistration("scoped-reg", closeOrder);

        final RecordingDispatcher dispatcher = new RecordingDispatcher() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                if ("filter".equals(memberName(methodId))) {
                    oneShotExecThread.set(Thread.currentThread());
                    try {
                        oneShotWeakProxy.set(new WeakReference<>(bridge.fromWire(args[0], Predicate.class)));
                        return List.of();
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }
                if ("attachListener".equals(memberName(methodId))) {
                    regExecThread.set(Thread.currentThread());
                    try {
                        regWeakProxy.set(new WeakReference<>(bridge.fromWire(args[0], Runnable.class)));
                        return scopedReg;
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final int filterMethodId = dispatcher.registerMethod(Parameters.class.getName(), "filter");
        final int attachMethodId = dispatcher.registerMethod(SyncScriptEvent.class.getName(), "attachListener");

        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        final CountDownLatch syncStarted = new CountDownLatch(1);
        final AtomicReference<CompletableFuture<Object>> syncFutureRef = new AtomicReference<>();
        final AtomicReference<Object> encodedEventWireRef = new AtomicReference<>();
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout) {
                encodedEventWireRef.set(wireArgs.get(0));
                final CompletableFuture<Object> future = new CompletableFuture<>();
                syncFutureRef.set(future);
                syncStarted.countDown();
                return future;
            }

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                releasedBatches.add(List.copyOf(callbackIds));
            }
        };
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                OWNER_ID,
                FakePluginContext.builder()
                        .eventBus(new RecordingGatewayEventBus())
                        .permissions(List.of(permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE)))
                        .build(),
                null,
                handles,
                dispatcher,
                null,
                sender,
                Duration.ofSeconds(5));
        try {
            @SuppressWarnings("unchecked")
            final Consumer<SyncScriptEvent> syncConsumer = session.fromWire(Map.of("$cb", 903), Consumer.class);
            final SyncScriptEvent scopedEvent = new SyncScriptEvent("scoped");
            final CountDownLatch ownerDone = new CountDownLatch(1);
            final AtomicReference<Throwable> ownerFailure = new AtomicReference<>();
            final Thread ownerThread = new Thread(
                    () -> {
                        ownerThreadRef.set(Thread.currentThread());
                        try {
                            syncConsumer.accept(scopedEvent);
                        } catch (Throwable failure) {
                            ownerFailure.set(failure);
                        } finally {
                            ownerDone.countDown();
                        }
                    },
                    "scoped-turn-owner");
            ownerThread.start();
            assertTrue(syncStarted.await(5, TimeUnit.SECONDS), "Scoped sync callback must start");

            final long eventHandle = ((Number) ((Map<?, ?>) encodedEventWireRef.get()).get("$h")).longValue();
            final PythonSdkGatewaySession.InvokeResponse oneShotResp =
                    session.handleInvokeWithMetadata(filterMethodId, eventHandle, List.of(Map.of("$cb", 904)));
            final PythonSdkGatewaySession.InvokeResponse regResp =
                    session.handleInvokeWithMetadata(attachMethodId, eventHandle, List.of(Map.of("$cb", 905)));

            syncFutureRef.get().complete(null);
            assertTrue(ownerDone.await(5, TimeUnit.SECONDS), "Owner thread must exit cleanly");
            assertEquals(null, ownerFailure.get());

            assertEquals(ownerThreadRef.get(), oneShotExecThread.get(), "One-shot call must run on scopedTurn thread");
            assertEquals(ownerThreadRef.get(), regExecThread.get(), "Registration call must run on scopedTurn thread");
            assertEquals(List.of(904), oneShotResp.releasedCallbackIds());
            assertTrue(regResp.releasedCallbackIds().isEmpty());
            assertEquals(1, session.liveRegistrationCount());

            final CountDownLatch gcWait = new CountDownLatch(1);
            final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while ((oneShotWeakProxy.get().get() != null || regWeakProxy.get().get() != null)
                    && System.nanoTime() < deadlineNanos) {
                System.gc();
                gcWait.await(25, TimeUnit.MILLISECONDS);
            }
            System.gc();
            gcWait.await(50, TimeUnit.MILLISECONDS);
            assertTrue(
                    releasedBatches.isEmpty(),
                    () -> "No orphan Cleaner may release 904 or prematurely evict 905: " + releasedBatches);

            session.close();
            assertEquals(1, scopedReg.closeCount());
            assertEquals(List.of(List.of(905)), releasedBatches);
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void transactionBatchBindsPerOpCallbacksReleasesOneShotDecodesPublishCustomAndCleansUpOnRollback()
            throws Exception {
        final List<String> closeOrder = new CopyOnWriteArrayList<>();
        final JournalledRegistration regA = new JournalledRegistration("batch-reg-a", closeOrder);
        final JournalledRegistration regB = new JournalledRegistration("batch-reg-b", closeOrder);
        final JournalledRegistration regRollback = new JournalledRegistration("batch-reg-rb", closeOrder);
        final AtomicReference<WeakReference<Object>> rollbackWeakProxy = new AtomicReference<>();

        final RecordingDispatcher dispatcher = new RecordingDispatcher() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                final String member = memberName(methodId);
                try {
                    if ("registerA".equals(member)) {
                        bridge.fromWire(args[0], Runnable.class);
                        return regA;
                    }
                    if ("filter".equals(member)) {
                        bridge.fromWire(args[0], Predicate.class);
                        return List.of();
                    }
                    if ("registerB".equals(member)) {
                        bridge.fromWire(args[0], Runnable.class);
                        return regB;
                    }
                    if ("registerRollback".equals(member)) {
                        rollbackWeakProxy.set(new WeakReference<>(bridge.fromWire(args[0], Runnable.class)));
                        return regRollback;
                    }
                    if ("failBatch".equals(member)) {
                        bridge.fromWire(args[0], Runnable.class);
                        throw new IllegalStateException("mid-batch boom");
                    }
                } catch (RuntimeException re) {
                    throw re;
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final int regAId = dispatcher.registerMethod(UiScheduler.class.getName(), "registerA");
        final int filterId = dispatcher.registerMethod(Parameters.class.getName(), "filter");
        final int regBId = dispatcher.registerMethod(UiScheduler.class.getName(), "registerB");
        final int regRbId = dispatcher.registerMethod(UiScheduler.class.getName(), "registerRollback");
        final int failId = dispatcher.registerMethod(UiScheduler.class.getName(), "failBatch");
        final int closeId = dispatcher.registerMethod(Registration.class.getName(), "close");

        final RecordingGatewayEventBus bus = new RecordingGatewayEventBus();
        final AuthoringTransactionService txService = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                try {
                    final T value = work.run();
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-1",
                            options.label(),
                            HistorySnapshot.unavailable(),
                            HistorySnapshot.unavailable(),
                            Optional.of("hist-1"));
                    return AuthoringTransactionResult.committed(value, receipt);
                } catch (Exception failure) {
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-rb",
                            options.label(),
                            HistorySnapshot.unavailable(),
                            HistorySnapshot.unavailable(),
                            Optional.empty());
                    return AuthoringTransactionResult.rolledBack(receipt, "tx.rolled_back");
                }
            }
        };

        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        final List<List<Integer>> releasedCallbacks = new CopyOnWriteArrayList<>();
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                releasedCallbacks.add(List.copyOf(callbackIds));
            }
        };
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                OWNER_ID,
                FakePluginContext.builder()
                        .eventBus(bus)
                        .service(AuthoringTransactionService.class, txService)
                        .permissions(List.of(
                                permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                                permission(PermissionIds.TURBOISM_EVENT_PUBLISH),
                                permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE)))
                        .build(),
                null,
                handles,
                dispatcher,
                null,
                sender,
                Duration.ofSeconds(5));
        try {
            final long busHandle = ((Number) ((Map<?, ?>) session.toWire(bus)).get("$h")).longValue();
            final List<Map<String, Object>> mixedOps = List.of(
                    Map.of("kind", "id", "m", regAId, "a", List.of(Map.of("$cb", 910))),
                    Map.of("kind", "id", "m", filterId, "a", List.of(Map.of("$cb", 911))),
                    Map.of("kind", "id", "m", regBId, "a", List.of(Map.of("$cb", 912))),
                    Map.of(
                            "kind",
                            "ov",
                            "o",
                            EventBus.class.getName(),
                            "n",
                            "publishCustom",
                            "h",
                            busHandle,
                            "a",
                            List.of("demo.batch", Map.of("count", 7, "nested", Map.of("ok", true)))));

            final PythonSdkGatewaySession.InvokeResponse batchResp =
                    session.handleTransactionBatchWithMetadata("Mixed Batch", mixedOps);
            assertEquals(
                    List.of(911),
                    batchResp.releasedCallbackIds(),
                    "Only the one-shot callback must be returned in RES.relCbs");
            assertEquals(2, session.liveRegistrationCount());
            assertEquals(1, bus.publishedCustomEvents().size());
            assertEquals("demo.batch", bus.publishedCustomEvents().get(0).getKey());
            assertEquals(
                    Map.of("count", 7, "nested", Map.of("ok", true)),
                    bus.publishedCustomEvents().get(0).getValue());

            // Closing regA must release ONLY callback 910, leaving 912 bound to regB.
            final long regAHandle = ((Number) ((Map<?, ?>) session.toWire(regA)).get("$h")).longValue();
            session.handleInvoke(closeId, regAHandle, List.of());
            assertEquals(List.of(List.of(910)), releasedCallbacks);
            assertEquals(1, session.liveRegistrationCount());

            final long regBHandle = ((Number) ((Map<?, ?>) session.toWire(regB)).get("$h")).longValue();
            session.handleInvoke(closeId, regBHandle, List.of());
            assertEquals(List.of(List.of(910), List.of(912)), releasedCallbacks);
            assertEquals(0, session.liveRegistrationCount());

            // Mid-batch failure causing rollback must close intermediate registration, disarm cleaners,
            // and carry all batch callback IDs deterministically in RES.relCbs without racing CB_RELEASE.
            releasedCallbacks.clear();
            final List<Map<String, Object>> failingOps = List.of(
                    Map.of("kind", "id", "m", regRbId, "a", List.of(Map.of("$cb", 920))),
                    Map.of("kind", "id", "m", failId, "a", List.of(Map.of("$cb", 921))));
            final PythonSdkGatewaySession.InvokeResponse rbResp =
                    session.handleTransactionBatchWithMetadata("Rollback Batch", failingOps);
            assertEquals(
                    List.of(920, 921),
                    rbResp.releasedCallbackIds(),
                    "Rollback RES frame must carry all batch callback IDs in relCbs");
            assertTrue(
                    releasedCallbacks.isEmpty(),
                    "Rollback must not send async CB_RELEASE via writer lane when carried in RES.relCbs");
            assertEquals(1, regRollback.closeCount(), "Intermediate registration must be closed on rollback");
            assertEquals(0, session.liveRegistrationCount());

            final CountDownLatch gcWait = new CountDownLatch(1);
            final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (rollbackWeakProxy.get().get() != null && System.nanoTime() < deadlineNanos) {
                System.gc();
                gcWait.await(25, TimeUnit.MILLISECONDS);
            }
            System.gc();
            gcWait.await(50, TimeUnit.MILLISECONDS);
            assertTrue(
                    releasedCallbacks.isEmpty(),
                    "Disarmed cleaners must not emit duplicate or ordered-after CB_RELEASE after rollback");
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void handleTransactionBatchWithMetadataDoesNotCleanUpSuccessfulEmptyNoChangeResult() throws Exception {
        final List<String> closeOrder = new CopyOnWriteArrayList<>();
        final JournalledRegistration regNoChange = new JournalledRegistration("batch-reg-no-change", closeOrder);
        final RecordingDispatcher dispatcher = new RecordingDispatcher() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                try {
                    bridge.fromWire(args[0], Runnable.class);
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
                return regNoChange;
            }
        };
        final int regId = dispatcher.registerMethod(UiScheduler.class.getName(), "registerNoChange");
        final AuthoringTransactionService txService = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                try {
                    work.run();
                } catch (Exception failure) {
                    throw new RuntimeException(failure);
                }
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-no-change",
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.empty());
                return new AuthoringTransactionResult<>(
                        AuthoringTransactionOutcome.NO_CHANGE,
                        Optional.empty(),
                        Optional.of(receipt),
                        Optional.empty());
            }
        };

        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket(OWNER_ID, scope);
        final List<List<Integer>> releasedCallbacks = new CopyOnWriteArrayList<>();
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                releasedCallbacks.add(List.copyOf(callbackIds));
            }
        };
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                OWNER_ID,
                FakePluginContext.builder()
                        .service(AuthoringTransactionService.class, txService)
                        .permissions(List.of(permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)))
                        .build(),
                null,
                handles,
                dispatcher,
                null,
                sender,
                Duration.ofSeconds(5));
        try {
            final List<Map<String, Object>> ops =
                    List.of(Map.of("kind", "id", "m", regId, "a", List.of(Map.of("$cb", 930))));
            final PythonSdkGatewaySession.InvokeResponse resp =
                    session.handleTransactionBatchWithMetadata("Empty No-Change Batch", ops);
            assertTrue(
                    resp.releasedCallbackIds().isEmpty(),
                    "Successful empty NO_CHANGE result must not release batch callbacks as failed");
            assertTrue(releasedCallbacks.isEmpty(), "Successful empty NO_CHANGE result must not send CB_RELEASE");
            assertEquals(
                    0,
                    regNoChange.closeCount(),
                    "Successful empty NO_CHANGE result must not close intermediate handles");
        } finally {
            session.close();
            scope.close();
        }
    }

    @Test
    void pluginDisableClosesTaskAsyncReadScriptRunAndBoundedLineReaderHandlesOffEdt() throws Exception {
        final Harness harness = new Harness(new RecordingGatewayEventBus(), new RecordingDispatcher());
        try {
            final List<String> order = harness.closeOrder;
            final AtomicInteger initTaskCloses = new AtomicInteger();
            final AtomicBoolean initTaskOnEdt = new AtomicBoolean(true);
            final AtomicInteger enableTaskCloses = new AtomicInteger();
            final AtomicBoolean enableTaskOnEdt = new AtomicBoolean(true);
            final AtomicInteger asyncReadCloses = new AtomicInteger();
            final AtomicBoolean asyncReadOnEdt = new AtomicBoolean(true);
            final AtomicInteger scriptRunCloses = new AtomicInteger();
            final AtomicBoolean scriptRunOnEdt = new AtomicBoolean(true);
            final AtomicInteger lineReaderCloses = new AtomicInteger();
            final AtomicBoolean lineReaderOnEdt = new AtomicBoolean(true);

            final TaskHandle initTaskHandle =
                    recordingCloseableProxy(TaskHandle.class, "init-task", order, initTaskCloses, initTaskOnEdt);
            final TaskHandle enableTaskHandle =
                    recordingCloseableProxy(TaskHandle.class, "enable-task", order, enableTaskCloses, enableTaskOnEdt);
            final AsyncHostReadHandle asyncReadHandle = recordingCloseableProxy(
                    AsyncHostReadHandle.class, "async-host-read", order, asyncReadCloses, asyncReadOnEdt);
            final ScriptRunHandle scriptRunHandle = recordingCloseableProxy(
                    ScriptRunHandle.class, "script-run", order, scriptRunCloses, scriptRunOnEdt);
            final Reader recordingReader = new StringReader("line1\n") {
                @Override
                public void close() {
                    lineReaderOnEdt.set(SwingUtilities.isEventDispatchThread());
                    lineReaderCloses.incrementAndGet();
                    order.add("bounded-line-reader");
                    super.close();
                }
            };
            final BoundedLineReader lineReader = new BoundedLineReader(recordingReader, 128);

            // Export one handle in init phase before entering enable phase.
            harness.session.toWire(initTaskHandle);
            harness.session.beginEnablePhase();
            harness.session.toWire(enableTaskHandle);
            harness.session.toWire(asyncReadHandle);
            harness.session.toWire(scriptRunHandle);
            harness.session.toWire(lineReader);
            assertEquals(5, harness.session.liveRegistrationCount());

            harness.session.closeEnablePhaseRegistrations();

            assertEquals(1, enableTaskCloses.get());
            assertEquals(1, asyncReadCloses.get());
            assertEquals(1, scriptRunCloses.get());
            assertEquals(1, lineReaderCloses.get());
            assertEquals(
                    List.of("bounded-line-reader", "script-run", "async-host-read", "enable-task"),
                    order,
                    "all four enable-phase non-UI handles must close in LIFO order");
            assertFalse(enableTaskOnEdt.get(), "TaskHandle must close off-EDT");
            assertFalse(asyncReadOnEdt.get(), "AsyncHostReadHandle must close off-EDT");
            assertFalse(scriptRunOnEdt.get(), "ScriptRunHandle must close off-EDT");
            assertFalse(lineReaderOnEdt.get(), "BoundedLineReader must close off-EDT");
            assertEquals(0, initTaskCloses.get(), "init-phase TaskHandle must survive disablePlugin()");
            assertEquals(1, harness.session.liveRegistrationCount());

            harness.session.close();
            assertEquals(1, initTaskCloses.get(), "init-phase TaskHandle must close on session close");
            assertFalse(initTaskOnEdt.get(), "init-phase TaskHandle must close off-EDT");
            assertEquals(0, harness.session.liveRegistrationCount());
        } finally {
            harness.close();
        }
    }

    @Test
    void dismissOnProgressDialogHandleAndCanvasHintHandleUntracksAndReleasesCallbacksImmediately() throws Exception {
        final AtomicReference<Object> nextReturn = new AtomicReference<>();
        final RecordingDispatcher resolvedDispatcher = new RecordingDispatcher() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                if ("openDialog".equals(memberName(methodId))) {
                    return nextReturn.get();
                }
                if ("dismiss".equals(memberName(methodId)) && receiver instanceof ProgressDialogHandle dialog) {
                    dialog.dismiss();
                    return null;
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final int openDialogId =
                resolvedDispatcher.registerMethod("dev.turboism.sdk.ui.UiHostCapabilityService", "openDialog");
        final int resolvedDialogDismissId =
                resolvedDispatcher.registerMethod(ProgressDialogHandle.class.getName(), "dismiss");

        final Harness resolvedHarness = new Harness(new RecordingGatewayEventBus(), resolvedDispatcher);
        try {
            final AtomicInteger dialog1Closes = new AtomicInteger();
            final AtomicBoolean dialog1OnEdt = new AtomicBoolean();
            final ProgressDialogHandle dialog1 = recordingDismissableProgressDialog(dialog1Closes, dialog1OnEdt);

            nextReturn.set(dialog1);
            final long dialog1Handle = resolvedHarness.handleOf(resolvedHarness
                    .session
                    .handleInvokeWithMetadata(openDialogId, null, List.of(Map.of("$cb", 901)))
                    .wireValue());
            assertEquals(1, resolvedHarness.session.liveRegistrationCount());
            assertTrue(resolvedHarness.releasedCallbacks.isEmpty());

            // 1. Resolved handleInvoke path for ProgressDialogHandle#dismiss
            resolvedHarness.session.handleInvoke(resolvedDialogDismissId, dialog1Handle, List.of());
            assertEquals(1, dialog1Closes.get());
            assertEquals(0, resolvedHarness.session.liveRegistrationCount());
            assertEquals(List.of(List.of(901)), resolvedHarness.releasedCallbacks);

            // Closing the session afterwards must not double-close the dismissed handle.
            resolvedHarness.session.close();
            assertEquals(1, dialog1Closes.get());
        } finally {
            resolvedHarness.close();
        }

        // 2. Unresolved handleOverload fallback path for ProgressDialogHandle#dismiss and CanvasHintHandle#dismiss
        final RecordingDispatcher fallbackDispatcher = new RecordingDispatcher() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
                if ("openDialog".equals(memberName(methodId)) || "showHint".equals(memberName(methodId))) {
                    return nextReturn.get();
                }
                return super.invoke(methodId, receiver, args, bridge);
            }
        };
        final int fallbackOpenDialogId =
                fallbackDispatcher.registerMethod("dev.turboism.sdk.ui.UiHostCapabilityService", "openDialog");
        final int fallbackShowHintId =
                fallbackDispatcher.registerMethod("dev.turboism.sdk.ui.UiHostCapabilityService", "showHint");

        final Harness fallbackHarness = new Harness(new RecordingGatewayEventBus(), fallbackDispatcher);
        try {
            final AtomicInteger dialog2Closes = new AtomicInteger();
            final AtomicBoolean dialog2OnEdt = new AtomicBoolean();
            final AtomicInteger hintCloses = new AtomicInteger();
            final AtomicBoolean hintOnEdt = new AtomicBoolean();

            final ProgressDialogHandle dialog2 = recordingDismissableProgressDialog(dialog2Closes, dialog2OnEdt);
            final CanvasHintHandle hint = recordingDismissableCanvasHint(hintCloses, hintOnEdt);

            nextReturn.set(dialog2);
            final long dialog2Handle = fallbackHarness.handleOf(fallbackHarness
                    .session
                    .handleInvokeWithMetadata(fallbackOpenDialogId, null, List.of(Map.of("$cb", 902)))
                    .wireValue());
            nextReturn.set(hint);
            final long hintHandle = fallbackHarness.handleOf(fallbackHarness
                    .session
                    .handleInvokeWithMetadata(fallbackShowHintId, null, List.of(Map.of("$cb", 903)))
                    .wireValue());
            assertEquals(2, fallbackHarness.session.liveRegistrationCount());

            fallbackHarness.session.handleOverload(
                    ProgressDialogHandle.class.getName(), "dismiss", dialog2Handle, List.of());
            assertEquals(1, dialog2Closes.get());
            assertTrue(dialog2OnEdt.get(), "ProgressDialogHandle.dismiss() fallback must run on the EDT");
            assertEquals(1, fallbackHarness.session.liveRegistrationCount());
            assertEquals(List.of(List.of(902)), fallbackHarness.releasedCallbacks);

            fallbackHarness.session.handleOverload(CanvasHintHandle.class.getName(), "dismiss", hintHandle, List.of());
            assertEquals(1, hintCloses.get());
            assertTrue(hintOnEdt.get(), "CanvasHintHandle.dismiss() fallback must run on the EDT");
            assertEquals(0, fallbackHarness.session.liveRegistrationCount());
            assertEquals(List.of(List.of(902), List.of(903)), fallbackHarness.releasedCallbacks);

            fallbackHarness.session.close();
            assertEquals(1, dialog2Closes.get());
            assertEquals(1, hintCloses.get());
        } finally {
            fallbackHarness.close();
        }
    }

    @Test
    void allPublicSdkReturnedAutoCloseableTypesAreExplicitlyClassified() throws Exception {
        final List<Class<?>> publicSdkTypes = discoverPublicSdkTypes();
        assertFalse(publicSdkTypes.isEmpty(), "expected public SDK types under dev.turboism.sdk");

        final Set<Class<?>> discoveredCloseables = new LinkedHashSet<>();
        final Set<Class<?>> visitedRecords = new HashSet<>();
        for (final Class<?> sdkType : publicSdkTypes) {
            if (AutoCloseable.class.isAssignableFrom(sdkType)) {
                for (final Constructor<?> ctor : sdkType.getConstructors()) {
                    if (Modifier.isPublic(ctor.getModifiers())) {
                        discoveredCloseables.add(sdkType);
                    }
                }
            }
            for (final Method method : sdkType.getMethods()) {
                if (Modifier.isPublic(method.getModifiers()) && !method.isSynthetic() && !method.isBridge()) {
                    collectReturnedAutoCloseables(method.getGenericReturnType(), discoveredCloseables, visitedRecords);
                }
            }
        }

        assertFalse(discoveredCloseables.isEmpty(), "expected SDK AutoCloseable return types");
        final List<String> unclassified = new ArrayList<>();
        final List<String> bothClassified = new ArrayList<>();
        for (final Class<?> closeableType : discoveredCloseables) {
            if (closeableType == AutoCloseable.class
                    || InputStream.class.isAssignableFrom(closeableType)
                    || isRuntimeOwnedEventCallbackScope(closeableType)) {
                continue;
            }
            final boolean sessionOwned = PythonSdkGatewaySession.isSessionOwnedCloseableType(closeableType);
            final boolean excluded = PythonSdkGatewaySession.isExplicitlyExcludedCloseableType(closeableType);
            if (!sessionOwned && !excluded) {
                unclassified.add(closeableType.getName());
            } else if (sessionOwned && excluded) {
                bothClassified.add(closeableType.getName());
            }
        }
        assertTrue(
                bothClassified.isEmpty(),
                "AutoCloseable types must not be both session-owned and excluded: " + bothClassified);
        assertTrue(
                unclassified.isEmpty(),
                "Every public SDK AutoCloseable return type must be explicitly classified as session-owned or "
                        + "explicitly excluded in PythonSdkGatewaySession: "
                        + unclassified);
    }

    private static boolean isRuntimeOwnedEventCallbackScope(final Class<?> type) {
        if (!type.getName().startsWith("dev.turboism.sdk.") || !"Callback".equals(type.getSimpleName())) {
            return false;
        }
        final Class<?> enclosing = type.getEnclosingClass();
        return enclosing != null
                && ("Before".equals(enclosing.getSimpleName()) || "BeforeVeto".equals(enclosing.getSimpleName()));
    }

    private static void collectReturnedAutoCloseables(
            final Type type, final Set<Class<?>> out, final Set<Class<?>> visitedRecords) {
        if (type instanceof Class<?> cls) {
            if (cls.isArray()) {
                collectReturnedAutoCloseables(cls.getComponentType(), out, visitedRecords);
                return;
            }
            if (AutoCloseable.class.isAssignableFrom(cls)) {
                out.add(cls);
                return;
            }
            if (cls.isRecord() && cls.getName().startsWith("dev.turboism.sdk.") && visitedRecords.add(cls)) {
                for (final RecordComponent component : cls.getRecordComponents()) {
                    collectReturnedAutoCloseables(component.getGenericType(), out, visitedRecords);
                }
            }
        } else if (type instanceof ParameterizedType pt) {
            collectReturnedAutoCloseables(pt.getRawType(), out, visitedRecords);
            for (final Type arg : pt.getActualTypeArguments()) {
                collectReturnedAutoCloseables(arg, out, visitedRecords);
            }
        } else if (type instanceof WildcardType wt) {
            for (final Type upper : wt.getUpperBounds()) {
                collectReturnedAutoCloseables(upper, out, visitedRecords);
            }
        } else if (type instanceof GenericArrayType gat) {
            collectReturnedAutoCloseables(gat.getGenericComponentType(), out, visitedRecords);
        }
    }

    private static List<Class<?>> discoverPublicSdkTypes() throws Exception {
        final String packagePath = "dev/turboism/sdk/";
        final URI codeLocation = PluginContext.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI();
        final Path root = Path.of(codeLocation);
        final List<String> classNames = new ArrayList<>();
        if (Files.isDirectory(root)) {
            final Path pkgDir = root.resolve(packagePath);
            try (var stream = Files.walk(pkgDir)) {
                stream.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                    final String rel = root.relativize(p).toString().replace(File.separatorChar, '/');
                    if (rel.startsWith(packagePath) && !rel.endsWith("/package-info.class")) {
                        classNames.add(rel.substring(0, rel.length() - ".class".length())
                                .replace('/', '.'));
                    }
                });
            }
        } else {
            try (JarFile jar = new JarFile(root.toFile())) {
                final Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    final String name = entries.nextElement().getName();
                    if (name.startsWith(packagePath)
                            && name.endsWith(".class")
                            && !name.endsWith("/package-info.class")) {
                        classNames.add(name.substring(0, name.length() - ".class".length())
                                .replace('/', '.'));
                    }
                }
            }
        }
        classNames.sort(String::compareTo);
        final List<Class<?>> types = new ArrayList<>();
        final ClassLoader loader = PluginContext.class.getClassLoader();
        for (final String className : classNames) {
            final Class<?> cls = Class.forName(className, false, loader);
            if (!cls.isAnnotation() && !cls.isSynthetic() && isGloballyPublic(cls)) {
                types.add(cls);
            }
        }
        return types;
    }

    private static boolean isGloballyPublic(final Class<?> cls) {
        Class<?> current = cls;
        while (current != null) {
            if (!Modifier.isPublic(current.getModifiers())) {
                return false;
            }
            current = current.getEnclosingClass();
        }
        return true;
    }

    private static ProgressDialogHandle recordingDismissableProgressDialog(
            final AtomicInteger closes, final AtomicBoolean closedOnEdt) {
        return new ProgressDialogHandle() {
            @Override
            public void setMessage(final String message) {}

            @Override
            public void setProgress(final int value, final int maximum) {}

            @Override
            public void setIndeterminate() {}

            @Override
            public void focus() {}

            @Override
            public boolean isCancelled() {
                return false;
            }

            @Override
            public void close() {
                closedOnEdt.set(SwingUtilities.isEventDispatchThread());
                closes.incrementAndGet();
            }
        };
    }

    private static CanvasHintHandle recordingDismissableCanvasHint(
            final AtomicInteger closes, final AtomicBoolean closedOnEdt) {
        return new CanvasHintHandle() {
            @Override
            public void renew() {}

            @Override
            public void close() {
                closedOnEdt.set(SwingUtilities.isEventDispatchThread());
                closes.incrementAndGet();
            }
        };
    }

    interface MultiCallbackTarget {
        void onStart();

        void onStop();
    }

    private static List<Object> subscribeArgs(final int callbackId) {
        return List.of(Map.of("$cls", ScriptEvent.class.getName()), Map.of("v", "NORMAL"), Map.of("$cb", callbackId));
    }

    /** Event type used to observe broker subscription demand. */
    record ScriptEvent(String name) implements EventBus.TurboismEvent {}

    @dev.turboism.sdk.event.TurboismEvent.Delivery(
            dev.turboism.sdk.event.TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    record SyncScriptEvent(String name) implements EventBus.TurboismEvent {}

    /** Recording {@link Registration} that journals its close order and can fail on purpose. */
    private static final class JournalledRegistration implements Registration {
        private final String name;
        private final List<String> journal;
        private final boolean failing;
        private final AtomicInteger closes = new AtomicInteger();

        private JournalledRegistration(final String name, final List<String> journal) {
            this(name, journal, false);
        }

        private JournalledRegistration(final String name, final List<String> journal, final boolean failing) {
            this.name = name;
            this.journal = journal;
            this.failing = failing;
        }

        @Override
        public void close() {
            closes.incrementAndGet();
            journal.add(name);
            if (failing) {
                throw new IllegalStateException("close failed: " + name);
            }
        }

        private int closeCount() {
            return closes.get();
        }
    }

    /** {@link RecordingEventBus} that also records programmatic custom-event subscriptions and publishes. */
    private static final class RecordingGatewayEventBus extends RecordingEventBus {
        private final List<Object> customSubscriptions = new CopyOnWriteArrayList<>();
        private final List<Map.Entry<String, Map<String, ?>>> customPublished = new CopyOnWriteArrayList<>();

        @Override
        public void publishCustom(final String eventId, final Map<String, ?> payload) {
            customPublished.add(Map.entry(eventId, payload == null ? Map.of() : Map.copyOf(payload)));
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventPriority priority,
                final Consumer<PluginCustomEvent> listener) {
            final Object token = new Object();
            customSubscriptions.add(token);
            return () -> customSubscriptions.remove(token);
        }

        private int liveSubscriptions() {
            return customSubscriptions.size();
        }

        private List<Map.Entry<String, Map<String, ?>>> publishedCustomEvents() {
            return customPublished;
        }
    }

    /** One gateway session bound to a fresh handle bucket, with the lifecycle scope that owns it. */
    private static final class Harness implements AutoCloseable {
        private final DisposableScope scope;
        private final ObjectHandleRegistry handles;
        private final EventBus bus;
        private final PythonSdkGatewaySession session;
        private final List<String> closeOrder = new CopyOnWriteArrayList<>();
        private final List<List<Integer>> releasedCallbacks = new CopyOnWriteArrayList<>();

        private Harness(final RuntimeEventBroker broker, final RecordingDispatcher dispatcher) {
            this(new PluginEventBus(broker, broker.pluginOwner(PLUGIN_ID), PermissionChecker.allowAll()), dispatcher);
        }

        private Harness(final EventBus bus, final RecordingDispatcher dispatcher) {
            this(bus, dispatcher, List.of());
        }

        private Harness(
                final EventBus bus,
                final RecordingDispatcher dispatcher,
                final List<PluginPermission> extraPermissions) {
            this.scope = new DisposableScope();
            this.handles = new ObjectHandleRegistry();
            this.handles.openBucket(OWNER_ID, scope);
            this.bus = bus;
            final PythonSdkGatewaySession.CallbackSender callbackSender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                    releasedCallbacks.add(List.copyOf(callbackIds));
                }
            };
            final List<PluginPermission> permissions = new ArrayList<>(List.of(
                    permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                    permission(PermissionIds.TURBOISM_EVENT_PUBLISH),
                    permission(PermissionIds.TURBOISM_ACTION_REGISTER),
                    permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)));
            permissions.addAll(extraPermissions);
            this.session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    FakePluginContext.builder()
                            .eventBus(bus)
                            .permissions(List.copyOf(permissions))
                            .build(),
                    null,
                    handles,
                    dispatcher,
                    null,
                    callbackSender,
                    Duration.ofSeconds(5));
        }

        private <T extends Registration> T track(final T registration) throws Exception {
            session.toWire(registration);
            return registration;
        }

        private long handleFor(final Object target) throws Exception {
            return handleOf(session.toWire(target));
        }

        private long handleOf(final Object wireValue) {
            assertTrue(wireValue instanceof Map<?, ?>, "expected a wire handle envelope");
            final Object handleId = ((Map<?, ?>) wireValue).get("$h");
            assertNotNull(handleId, "expected a handle id in the wire envelope");
            return ((Number) handleId).longValue();
        }

        @Override
        public void close() {
            try {
                scope.close();
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }
    }

    private static PluginPermission permission(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    /** Minimal dispatch table that resolves only explicitly registered members. */
    private static class RecordingDispatcher implements SdkDispatchTable {
        private final Map<String, Integer> idsByKey = new LinkedHashMap<>();
        private final Map<Integer, String> ownerById = new LinkedHashMap<>();
        private final Map<Integer, String> memberById = new LinkedHashMap<>();
        private int nextId = 1;

        protected int registerMethod(final String owner, final String member) {
            final String key = owner + "#" + member;
            final Integer existing = idsByKey.get(key);
            if (existing != null) {
                return existing;
            }
            final int assigned = nextId++;
            idsByKey.put(key, assigned);
            ownerById.put(assigned, owner);
            memberById.put(assigned, member);
            return assigned;
        }

        @Override
        public Object invoke(
                final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
            if ("close".equals(memberName(methodId)) && receiver instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            } else if ("unregister".equals(memberName(methodId))
                    && receiver instanceof FileChooserHistoryService.Registration registration) {
                registration.unregister();
            } else if ("failingOp".equals(memberName(methodId))) {
                throw new IllegalArgumentException("simulated host rejection");
            } else if ("submitAsync".equals(memberName(methodId))) {
                return new CompletableFuture<String>();
            }
            return null;
        }

        @Override
        public boolean requiresUiThread(final int methodId) {
            return false;
        }

        @Override
        public boolean isReadOnly(final int methodId) {
            return true;
        }

        @Override
        public String ownerBinaryName(final int methodId) {
            return ownerById.getOrDefault(methodId, "");
        }

        @Override
        public String memberName(final int methodId) {
            return memberById.getOrDefault(methodId, "");
        }

        @Override
        public int resolveMethodId(
                final String ownerBinaryName,
                final String memberName,
                final Object[] args,
                final SdkValueBridge bridge) {
            final Integer existing = idsByKey.get(ownerBinaryName + "#" + memberName);
            return existing != null ? existing : -1;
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
            } catch (ClassNotFoundException missing) {
                throw new IllegalArgumentException("Unknown SDK class: " + binaryName, missing);
            }
        }
    }
}
