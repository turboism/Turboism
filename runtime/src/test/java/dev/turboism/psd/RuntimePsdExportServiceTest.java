package dev.turboism.psd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.psd.PsdExportResult;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimePsdExportServiceTest {
    private static final RawImageId SOURCE = new RawImageId("raw-source");
    private static final List<String> REQUIRED_PERMISSIONS = List.of(
            PermissionIds.TURBOISM_CUBISM_MODEL_READ,
            PermissionIds.TURBOISM_FILE_WRITE,
            PermissionIds.TURBOISM_FILE_READ);

    @TempDir
    Path temporaryRoot;

    @Test
    void readableObservationWithoutSessionBindingFailsClosedWithoutHandle() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(true);
        final List<String> permissionCalls = new ArrayList<>();
        final AtomicReference<Path> destination = new AtomicReference<>();
        final AtomicInteger hostCalls = new AtomicInteger();
        final RuntimePsdExportService service =
                service(active, permissionChecker(new AtomicBoolean(true), permissionCalls), Runnable::run);
        try {
            final PsdExportHost host = (source, path, admission) -> {
                destination.set(path);
                hostCalls.incrementAndGet();
                admission.run();
                return new PsdExportHost.Observation("EXPORTED", "MATCHED", true, true);
            };

            final PsdExportResult result = awaitCompletion(service.exportRawImagePsd(host, SOURCE));

            assertEquals(PsdExportResult.Status.FAILED, result.status());
            assertEquals(SOURCE, result.source());
            assertTrue(result.file().isEmpty());
            assertTrue(result.initialRevision().isEmpty());
            assertEquals(
                    "PSD_NATIVE_EXPORT;status=EXPORTED_UNBOUND;integrity=MATCHED;readable=true;structure=true",
                    result.diagnostic());
            assertEquals(1, hostCalls.get());
            for (String permission : REQUIRED_PERMISSIONS) {
                assertEquals(
                        5L, permissionCalls.stream().filter(permission::equals).count());
            }
            assertNotNull(destination.get());
            assertEquals("external-edit.psd", destination.get().getFileName().toString());
        } finally {
            service.close();
        }
    }

    @Test
    void readableObservationFromSessionBoundPortIssuesHandleAndBaseline() throws Exception {
        final AtomicReference<Path> exportedPath = new AtomicReference<>();
        final AtomicBoolean active = new AtomicBoolean(true);
        final RuntimePsdExportService service = service(active, allowAll(), Runnable::run);
        try {
            final SessionBoundExportHost host = new SessionBoundExportHost() {
                @Override
                public String sessionIdentity() {
                    return "session-1";
                }

                @Override
                public long generation() {
                    return 7L;
                }

                @Override
                public PsdExportHost.Observation exportPsdTo(
                        final RawImageId source, final Path destination, final Runnable admission) {
                    admission.run();
                    try {
                        exportedPath.set(destination);
                        Files.writeString(destination, "runtime PSD export fixture");
                    } catch (IOException failure) {
                        throw new IllegalStateException(failure);
                    }
                    return new PsdExportHost.Observation(
                            "EXPORTED", "MATCHED", true, true, java.util.Optional.empty(), "原本 PSD.PSD");
                }
            };

            final PsdExportResult result = awaitCompletion(service.exportRawImagePsd(host, SOURCE));

            assertFalse(Files.exists(exportedPath.get()));
            assertEquals(
                    "runtime PSD export fixture",
                    Files.readString(exportedPath.get().resolveSibling("原本 PSD.PSD")));
            assertEquals(PsdExportResult.Status.EXPORTED, result.status());
            assertTrue(result.file().isPresent());
            assertTrue(result.initialRevision().isPresent());
            assertEquals(
                    "PSD_NATIVE_EXPORT;status=EXPORTED;integrity=MATCHED;readable=true;structure=true",
                    result.diagnostic());
        } finally {
            service.close();
        }
    }

    @Test
    void nativeUnavailableIsTypedUnavailable() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(true);
        final AtomicInteger hostCalls = new AtomicInteger();
        final RuntimePsdExportService service = service(active, allowAll(), Runnable::run);
        try {
            final PsdExportHost host = (source, destination, admission) -> {
                hostCalls.incrementAndGet();
                admission.run();
                return PsdExportHost.Observation.unavailable();
            };

            final PsdExportResult result = awaitCompletion(service.exportRawImagePsd(host, SOURCE));

            assertEquals(PsdExportResult.Status.UNAVAILABLE, result.status());
            assertTrue(result.file().isEmpty());
            assertTrue(result.initialRevision().isEmpty());
            assertEquals(
                    "PSD_NATIVE_EXPORT;status=UNAVAILABLE;integrity=UNAVAILABLE;readable=false;structure=false",
                    result.diagnostic());
            assertEquals(1, hostCalls.get());
        } finally {
            service.close();
        }
    }

    @Test
    void permissionDenialStopsBeforeNative() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(true);
        final AtomicBoolean allowed = new AtomicBoolean(false);
        final List<String> permissionCalls = new ArrayList<>();
        final AtomicInteger hostCalls = new AtomicInteger();
        final RuntimePsdExportService service =
                service(active, permissionChecker(allowed, permissionCalls), Runnable::run);
        try {
            final PsdExportHost host = (source, destination, admission) -> {
                hostCalls.incrementAndGet();
                return PsdExportHost.Observation.unavailable();
            };

            final PsdExportResult result = awaitCompletion(service.exportRawImagePsd(host, SOURCE));

            assertEquals(PsdExportResult.Status.REJECTED, result.status());
            assertTrue(result.file().isEmpty());
            assertTrue(result.initialRevision().isEmpty());
            assertEquals(0, hostCalls.get());
            assertEquals(
                    List.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    permissionCalls);
        } finally {
            service.close();
        }
    }

    @Test
    void nativeAdmissionRechecksPermissionBeforeNativeEntry() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(true);
        final AtomicBoolean allowed = new AtomicBoolean(true);
        final AtomicBoolean admissionRejected = new AtomicBoolean(false);
        final AtomicInteger hostCalls = new AtomicInteger();
        final AtomicInteger nativeCalls = new AtomicInteger();
        final RuntimePsdExportService service =
                service(active, permissionChecker(allowed, new ArrayList<>()), Runnable::run);
        try {
            final PsdExportHost host = (source, destination, admission) -> {
                hostCalls.incrementAndGet();
                allowed.set(false);
                try {
                    admission.run();
                } catch (CubismPermissionException expected) {
                    admissionRejected.set(true);
                    return PsdExportHost.Observation.unavailable();
                }
                nativeCalls.incrementAndGet();
                return PsdExportHost.Observation.unavailable();
            };

            final PsdExportResult result = awaitCompletion(service.exportRawImagePsd(host, SOURCE));

            assertEquals(PsdExportResult.Status.REJECTED, result.status());
            assertTrue(admissionRejected.get());
            assertEquals(1, hostCalls.get());
            assertEquals(0, nativeCalls.get());
        } finally {
            service.close();
        }
    }

    @Test
    void scopeRevocationBeforeWorkerSkipsNativeAndTemporaryAllocation() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(false);
        final AtomicInteger hostCalls = new AtomicInteger();
        final AtomicInteger allocations = new AtomicInteger();
        final RuntimePsdExportService service = new RuntimePsdExportService(
                "test.plugin",
                allowAll(),
                active::get,
                Runnable::run,
                () -> {
                    allocations.incrementAndGet();
                    return PsdTemporaryFile.createIn(temporaryRoot);
                },
                file -> {});
        try {
            final PsdExportHost host = (source, destination, admission) -> {
                hostCalls.incrementAndGet();
                return PsdExportHost.Observation.unavailable();
            };

            final PsdExportResult result = awaitCompletion(service.exportRawImagePsd(host, SOURCE));

            assertEquals(PsdExportResult.Status.UNAVAILABLE, result.status());
            assertEquals(0, hostCalls.get());
            assertEquals(0, allocations.get());
            assertTrue(result.file().isEmpty());
            assertTrue(result.initialRevision().isEmpty());
        } finally {
            service.close();
        }
    }

    @Test
    void queueIsBoundedAtOneWorkerAndEightPendingRequests() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(true);
        final AtomicInteger hostCalls = new AtomicInteger();
        final CountDownLatch running = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final RuntimePsdExportService service = service(active, allowAll(), Runnable::run);
        try {
            final PsdExportHost host = (source, destination, admission) -> {
                final int call = hostCalls.incrementAndGet();
                admission.run();
                if (call == 1) {
                    running.countDown();
                    awaitLatchUnchecked(release);
                }
                return PsdExportHost.Observation.unavailable();
            };

            final CompletionStage<PsdExportResult> first = service.exportRawImagePsd(host, SOURCE);
            awaitLatch(running);
            final List<CompletionStage<PsdExportResult>> queued = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                queued.add(service.exportRawImagePsd(host, SOURCE));
            }
            final CompletionStage<PsdExportResult> overflow = service.exportRawImagePsd(host, SOURCE);

            assertEquals(
                    PsdExportResult.Status.REJECTED, awaitCompletion(overflow).status());
            release.countDown();
            assertEquals(
                    PsdExportResult.Status.UNAVAILABLE, awaitCompletion(first).status());
            for (CompletionStage<PsdExportResult> request : queued) {
                assertEquals(
                        PsdExportResult.Status.UNAVAILABLE,
                        awaitCompletion(request).status());
            }
            assertEquals(9, hostCalls.get());
        } finally {
            release.countDown();
            service.close();
        }
    }

    @Test
    void closeDoesNotInterruptNativeAndQueuedWorkFailsClosed() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(true);
        final AtomicInteger hostCalls = new AtomicInteger();
        final AtomicBoolean interrupted = new AtomicBoolean(false);
        final CountDownLatch running = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final RuntimePsdExportService service = service(active, allowAll(), Runnable::run);
        try {
            final PsdExportHost host = (source, destination, admission) -> {
                hostCalls.incrementAndGet();
                admission.run();
                running.countDown();
                awaitLatchUnchecked(release);
                interrupted.set(Thread.currentThread().isInterrupted());
                return PsdExportHost.Observation.unavailable();
            };

            final CompletionStage<PsdExportResult> runningRequest = service.exportRawImagePsd(host, SOURCE);
            awaitLatch(running);
            final CompletionStage<PsdExportResult> queuedRequest = service.exportRawImagePsd(host, SOURCE);

            final long closeStarted = System.nanoTime();
            service.close();
            final long closeMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - closeStarted);
            assertTrue(closeMillis < 1_000, "close waited for the native worker: " + closeMillis + "ms");

            release.countDown();
            assertEquals(
                    PsdExportResult.Status.UNAVAILABLE,
                    awaitCompletion(runningRequest).status());
            assertEquals(
                    PsdExportResult.Status.UNAVAILABLE,
                    awaitCompletion(queuedRequest).status());
            assertFalse(interrupted.get());
            assertEquals(1, hostCalls.get());
        } finally {
            release.countDown();
            service.close();
        }
    }

    @Test
    void scopeRevocationBeforeCompletionReclassifiesObservation() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(true);
        final Queue<Runnable> pendingPublications = new ConcurrentLinkedQueue<>();
        final CountDownLatch publicationQueued = new CountDownLatch(1);
        final RuntimePsdExportService service = service(active, allowAll(), publication -> {
            pendingPublications.add(publication);
            publicationQueued.countDown();
        });
        try {
            final PsdExportHost host = (source, destination, admission) -> {
                admission.run();
                return new PsdExportHost.Observation("EXPORTED", "MATCHED", true, true);
            };

            final CompletionStage<PsdExportResult> stage = service.exportRawImagePsd(host, SOURCE);
            awaitLatch(publicationQueued);
            active.set(false);
            pendingPublications.remove().run();

            final PsdExportResult result = awaitCompletion(stage);
            assertEquals(PsdExportResult.Status.UNAVAILABLE, result.status());
            assertTrue(result.file().isEmpty());
            assertTrue(result.initialRevision().isEmpty());
        } finally {
            service.close();
        }
    }

    @Test
    void completionRunsOnPluginDispatcher() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(true);
        final ExecutorService pluginLane = Executors.newSingleThreadExecutor(named("plugin.tasks.test"));
        final RuntimePsdExportService service = service(active, allowAll(), pluginLane::execute);
        try {
            final CountDownLatch callbackDone = new CountDownLatch(1);
            final AtomicReference<String> callbackThread = new AtomicReference<>();
            final AtomicReference<Throwable> callbackFailure = new AtomicReference<>();
            final PsdExportHost host = (source, destination, admission) -> {
                admission.run();
                return PsdExportHost.Observation.unavailable();
            };

            final CompletionStage<PsdExportResult> stage = service.exportRawImagePsd(host, SOURCE);
            stage.whenComplete((result, failure) -> {
                callbackThread.set(Thread.currentThread().getName());
                callbackFailure.set(failure);
                callbackDone.countDown();
            });

            awaitLatch(callbackDone);
            assertEquals(
                    PsdExportResult.Status.UNAVAILABLE, awaitCompletion(stage).status());
            assertEquals("plugin.tasks.test", callbackThread.get());
            assertEquals(null, callbackFailure.get());
            assertFalse(Thread.currentThread().getName().equals(callbackThread.get()));
        } finally {
            service.close();
            pluginLane.shutdown();
            assertTrue(pluginLane.awaitTermination(2, TimeUnit.SECONDS));
        }
    }

    @Test
    void diagnosticSanitizesNativeStatusAndIntegrity() throws Exception {
        final AtomicBoolean active = new AtomicBoolean(true);
        final RuntimePsdExportService service = service(active, allowAll(), Runnable::run);
        try {
            final PsdExportHost host = (source, destination, admission) -> {
                admission.run();
                return new PsdExportHost.Observation(
                        "/tmp/private.psd", "exception: /secret/native-message", false, false);
            };

            final PsdExportResult result = awaitCompletion(service.exportRawImagePsd(host, SOURCE));

            assertEquals(PsdExportResult.Status.FAILED, result.status());
            assertEquals(
                    "PSD_NATIVE_EXPORT;status=UNKNOWN;integrity=UNKNOWN;readable=false;structure=false",
                    result.diagnostic());
            assertFalse(result.diagnostic().contains("/tmp/private.psd"));
            assertFalse(result.diagnostic().contains("/secret/native-message"));
        } finally {
            service.close();
        }
    }

    private interface SessionBoundExportHost extends PsdExportHost, PsdSessionBoundHost {}

    @Test
    void publishesSafeFailureDetailsWithoutIssuingHandles() throws Exception {
        final var service = service(new AtomicBoolean(true), allowAll(), Runnable::run);
        try {
            for (final var detail : List.of(
                    new PsdExportHost.Failure("SAVE", "OUT_OF_MEMORY", false),
                    new PsdExportHost.Failure("PARSE", "IO", true),
                    new PsdExportHost.Failure("/private/path", "native.class: secret", false))) {
                final PsdExportHost host = (source, destination, admission) -> {
                    admission.run();
                    return new PsdExportHost.Observation(
                            "NATIVE_FAILURE", "UNAVAILABLE", false, false, java.util.Optional.of(detail));
                };
                final var result = awaitCompletion(service.exportRawImagePsd(host, SOURCE));
                assertEquals(PsdExportResult.Status.FAILED, result.status());
                assertTrue(result.file().isEmpty());
                assertTrue(result.initialRevision().isEmpty());
                final String phase = detail.phase().startsWith("/") ? "UNKNOWN" : detail.phase();
                final String category = phase.equals("UNKNOWN") ? "UNKNOWN" : detail.category();
                assertEquals(
                        "PSD_NATIVE_EXPORT;status=NATIVE_FAILURE;integrity=UNAVAILABLE;readable=false"
                                + ";structure=false;phase=" + phase + ";category=" + category
                                + ";saveReturned=" + detail.saveReturned(),
                        result.diagnostic());
            }
        } finally {
            service.close();
        }
    }

    @Test
    void publishesFourPhaseTexturePsdExportLifecycleHonorsBeforeVetoAndSkipsNestedScope() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final dev.turboism.core.event.RuntimeEventBroker broker =
                new dev.turboism.core.event.RuntimeEventBroker(scheduler);
        final dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator exportCoordinator =
                new dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator(broker);
        final AtomicBoolean shouldVeto = new AtomicBoolean(false);
        final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
        final AtomicReference<CountDownLatch> settled = new AtomicReference<>(new CountDownLatch(1));
        final var vetoOwner = broker.admit("psd.export.veto");
        final var obsOwner = broker.admit("psd.export.observe");
        broker.subscribe(vetoOwner.key(), dev.turboism.sdk.cubism.export.ExportLifecycleEvent.BeforeVeto.class, e -> {
            phases.add(
                    "BeforeVeto:" + e.descriptor().kind() + ":" + e.descriptor().origin());
            if (shouldVeto.get()) {
                e.cancel("psd export vetoed");
            }
        });
        broker.subscribe(obsOwner.key(), dev.turboism.sdk.cubism.export.ExportLifecycleEvent.Before.class, e -> {
            phases.add("Before:" + e.descriptor().kind());
        });
        broker.subscribe(obsOwner.key(), dev.turboism.sdk.cubism.export.ExportLifecycleEvent.On.class, e -> {
            phases.add("On:" + e.descriptor().targetName().orElse(""));
        });
        broker.subscribe(obsOwner.key(), dev.turboism.sdk.cubism.export.ExportLifecycleEvent.After.class, e -> {
            phases.add(
                    "After:" + e.succeeded() + ":" + e.descriptor().targetName().orElse("") + ":"
                            + e.failureSummary().orElse(""));
            settled.get().countDown();
        });
        vetoOwner.activate();
        obsOwner.activate();

        final PsdExportLifecyclePort lifecyclePort = new PsdExportLifecyclePort() {
            private final java.util.Map<
                            Invocation, dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator.Invocation>
                    delegates = new java.util.concurrent.ConcurrentHashMap<>();

            @Override
            public boolean isActiveOnCurrentThread() {
                return exportCoordinator.isActiveOnCurrentThread();
            }

            @Override
            public Identity activeIdentity() {
                return new Identity(java.util.Optional.of("doc-1"), java.util.Optional.of("model-1"));
            }

            @Override
            public Invocation begin(final dev.turboism.sdk.cubism.export.ExportLifecycleEvent.Descriptor descriptor) {
                final var delegate = exportCoordinator.begin(descriptor);
                final Invocation handle = delegate::isCancelled;
                delegates.put(handle, delegate);
                return handle;
            }

            @Override
            public <T> T runWithinActiveScope(final java.util.function.Supplier<T> action) {
                return exportCoordinator.runWithinActiveScope(action);
            }

            @Override
            public void complete(
                    final Invocation invocation,
                    final boolean succeeded,
                    final java.util.Optional<String> failureSummary,
                    final java.util.Optional<String> resolvedTargetName) {
                final var delegate = delegates.remove(invocation);
                if (delegate != null) {
                    exportCoordinator.complete(delegate, succeeded, failureSummary, resolvedTargetName);
                }
            }

            @Override
            public java.util.Optional<String> sanitizeTargetName(final Path path) {
                return dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator.sanitizeTargetName(path);
            }

            @Override
            public java.util.Optional<String> sanitizeTargetName(final String rawName) {
                return dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator.sanitizeTargetName(rawName);
            }
        };
        final AtomicBoolean active = new AtomicBoolean(true);
        final RuntimePsdExportService service = new RuntimePsdExportService(
                "test.plugin",
                allowAll(),
                active::get,
                Runnable::run,
                () -> PsdTemporaryFile.createIn(temporaryRoot),
                file -> {},
                new PsdWatchHub("test.plugin"),
                lifecyclePort);
        try {
            // 1. Failure (unbound host) -> BeforeVeto, Before, After(false, FAILED), no On.
            final PsdExportResult failed = awaitCompletion(service.exportRawImagePsd(
                    (source, destination, admit) -> {
                        admit.run();
                        try {
                            Files.writeString(destination, "psd");
                        } catch (IOException e) {
                            throw new IllegalStateException(e);
                        }
                        return new PsdExportHost.Observation(
                                "EXPORTED",
                                "MATCHED",
                                true,
                                true,
                                java.util.Optional.empty(),
                                "/secret/path/texture_00.psd");
                    },
                    SOURCE));
            assertEquals(PsdExportResult.Status.FAILED, failed.status());
            assertTrue(settled.get().await(3, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BeforeVeto:TEXTURE_PSD:SDK_PSD_EXPORT",
                            "Before:TEXTURE_PSD",
                            "After:false:texture_00.psd:FAILED"),
                    phases);

            // 2. Vetoed -> REJECTED, host never invoked, no Before/On/After.
            phases.clear();
            shouldVeto.set(true);
            final AtomicInteger hostCalls = new AtomicInteger();
            final PsdExportResult vetoed = awaitCompletion(service.exportRawImagePsd(
                    (source, destination, admit) -> {
                        hostCalls.incrementAndGet();
                        return new PsdExportHost.Observation(
                                "EXPORTED", "MATCHED", true, true, java.util.Optional.empty(), "ignored.psd");
                    },
                    SOURCE));
            assertEquals(PsdExportResult.Status.REJECTED, vetoed.status());
            assertEquals(0, hostCalls.get());
            assertEquals(List.of("BeforeVeto:TEXTURE_PSD:SDK_PSD_EXPORT"), phases);

            // 3. Success (session-bound host) -> BeforeVeto, Before, On, After(true) with sanitized targetName.
            phases.clear();
            shouldVeto.set(false);
            settled.set(new CountDownLatch(1));
            final SessionBoundExportHost sessionBoundHost = new SessionBoundExportHost() {
                @Override
                public String sessionIdentity() {
                    return "session-1";
                }

                @Override
                public long generation() {
                    return 1L;
                }

                @Override
                public PsdExportHost.Observation exportPsdTo(
                        final RawImageId source, final Path destination, final Runnable admit) {
                    admit.run();
                    try {
                        Files.writeString(destination, "psd-data");
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                    return new PsdExportHost.Observation(
                            "EXPORTED", "MATCHED", true, true, java.util.Optional.empty(), "/private/art/body.psd");
                }
            };
            final PsdExportResult exported = awaitCompletion(service.exportRawImagePsd(sessionBoundHost, SOURCE));
            assertEquals(PsdExportResult.Status.EXPORTED, exported.status());
            assertTrue(settled.get().await(3, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BeforeVeto:TEXTURE_PSD:SDK_PSD_EXPORT",
                            "Before:TEXTURE_PSD",
                            "On:body.psd",
                            "After:true:body.psd:"),
                    phases);

            // 4. Nested scope active on caller thread -> skips duplicate PSD export lifecycle events.
            phases.clear();
            final PsdExportResult nested = exportCoordinator.runWithinActiveScope(() -> {
                try {
                    return awaitCompletion(service.exportRawImagePsd(sessionBoundHost, SOURCE));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            assertEquals(PsdExportResult.Status.EXPORTED, nested.status());
            assertTrue(phases.isEmpty(), "nested export scope must suppress duplicate lifecycle events: " + phases);

            // 5. Post-export scope deactivation before completion revalidation -> After(false, UNAVAILABLE), no On.
            phases.clear();
            settled.set(new CountDownLatch(1));
            final Queue<Runnable> queuedPublications = new ConcurrentLinkedQueue<>();
            final CountDownLatch publicationQueued = new CountDownLatch(1);
            final AtomicBoolean revalidatedActive = new AtomicBoolean(true);
            final RuntimePsdExportService revalidatedService = new RuntimePsdExportService(
                    "test.plugin.revalidate",
                    allowAll(),
                    revalidatedActive::get,
                    task -> {
                        queuedPublications.add(task);
                        publicationQueued.countDown();
                    },
                    () -> PsdTemporaryFile.createIn(temporaryRoot),
                    file -> {},
                    new PsdWatchHub("test.plugin.revalidate"),
                    lifecyclePort);
            try {
                final CompletionStage<PsdExportResult> stage =
                        revalidatedService.exportRawImagePsd(sessionBoundHost, SOURCE);
                awaitLatch(publicationQueued);
                revalidatedActive.set(false);
                queuedPublications.remove().run();
                final PsdExportResult revalidated = awaitCompletion(stage);
                assertEquals(PsdExportResult.Status.UNAVAILABLE, revalidated.status());
                assertTrue(settled.get().await(3, TimeUnit.SECONDS));
                assertEquals(
                        List.of(
                                "BeforeVeto:TEXTURE_PSD:SDK_PSD_EXPORT",
                                "Before:TEXTURE_PSD",
                                "After:false:body.psd:UNAVAILABLE"),
                        phases);
            } finally {
                revalidatedService.close();
            }
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    private RuntimePsdExportService service(
            final AtomicBoolean active,
            final PermissionChecker permissionChecker,
            final Consumer<Runnable> dispatcher) {
        return new RuntimePsdExportService(
                "test.plugin",
                permissionChecker,
                active::get,
                dispatcher,
                () -> PsdTemporaryFile.createIn(temporaryRoot),
                file -> {});
    }

    private static PermissionChecker allowAll() {
        return (permission, operation) -> {};
    }

    private static PermissionChecker permissionChecker(final AtomicBoolean allowed, final List<String> calls) {
        return (permission, operation) -> {
            calls.add(permission);
            if (!allowed.get()) {
                throw new CubismPermissionException("permission denied");
            }
        };
    }

    private static PsdExportResult awaitCompletion(final CompletionStage<PsdExportResult> stage) throws Exception {
        return stage.toCompletableFuture().get(3, TimeUnit.SECONDS);
    }

    private static void awaitLatch(final CountDownLatch latch) throws Exception {
        assertTrue(latch.await(3, TimeUnit.SECONDS), "timed out waiting for test latch");
    }

    private static void awaitLatchUnchecked(final CountDownLatch latch) {
        try {
            if (!latch.await(3, TimeUnit.SECONDS)) {
                throw new AssertionError("timed out waiting for test latch");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("test latch was interrupted", interrupted);
        }
    }

    private static ThreadFactory named(final String name) {
        return task -> {
            final Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
