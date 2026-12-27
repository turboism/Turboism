package dev.turboism.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RuntimeUpdateServiceTest {
    private static final Instant NOW = Instant.parse("2026-09-07T00:00:00Z");

    @Test
    void currentReleaseKeepsItsNotesButAnOlderFeedCannotMasqueradeAsInstalledNotes(@TempDir final Path home)
            throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ofDays(1), Duration.ofDays(1));
        try {
            for (String version : List.of("1.0.0", "0.9.0")) {
                final var check = service.checkManual();
                assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
                transport.completeWithDocument("{\"schemaVersion\":1,\"channel\":\"stable\",\"status\":\"ready\","
                        + "\"release\":{\"version\":\"" + version + "\",\"notes\":\"Release notes\"}}");
                final var state = check.toCompletableFuture().get(2, TimeUnit.SECONDS);
                assertEquals(CoreUpdateService.Status.UP_TO_DATE, state.status());
                assertEquals(version.equals("1.0.0") ? "Release notes" : "", state.notesFor(java.util.Locale.ENGLISH));
            }
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void startsAutomaticallyOnlyAfterTheConfiguredDelayAndPersistsTheAttempt(@TempDir final Path home)
            throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = service(
                home, scheduler, new MutableSettings(false), transport, Duration.ofMillis(150), Duration.ofDays(1));
        try {
            service.start();
            assertFalse(transport.requested.await(20, TimeUnit.MILLISECONDS));
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            assertEquals(Optional.of(NOW), new UpdateStateStore(home).read().lastAutomaticAttempt());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void everyLaunchChecksOnceEvenWithinThePreviousInterval(@TempDir final Path home) throws Exception {
        // A previous session checked a minute ago. Opening the editor again must still check, because
        // the user who just started the editor is exactly the one who should hear about a release.
        new UpdateStateStore(home)
                .save(new UpdateStateStore.State(
                        Optional.of(NOW.minusSeconds(60)), Optional.empty(), Optional.empty()));
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = service(
                home, scheduler, new MutableSettings(false), transport, Duration.ofMillis(20), Duration.ofDays(1));
        try {
            service.start();
            assertTrue(
                    transport.requested.await(2, TimeUnit.SECONDS),
                    "a session start must check instead of waiting out the interval");
            assertEquals(1, transport.calls.get());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void aSecondAutomaticCheckWithinTheSessionWaitsForTheInterval(@TempDir final Path home) throws Exception {
        // The interval still governs the session: one check at launch, not one per timer tick.
        new UpdateStateStore(home)
                .save(new UpdateStateStore.State(
                        Optional.of(NOW.minusSeconds(60)), Optional.empty(), Optional.empty()));
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ZERO, Duration.ofHours(24));
        try {
            service.start();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithDocument(
                    "{\"schemaVersion\":1,\"channel\":\"stable\",\"status\":\"not_published\",\"release\":null}");
            TimeUnit.MILLISECONDS.sleep(300);
            assertEquals(1, transport.calls.get(), "the session must not poll the service");
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void coalescesManualChecksAndEmitsOneReminderForOneVersion(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ofDays(1), Duration.ofDays(1));
        final List<CoreUpdateService.Snapshot> snapshots = new ArrayList<>();
        service.subscribe(snapshots::add);
        try {
            service.start();
            final CompletionStage<CoreUpdateService.Snapshot> first = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            final CompletionStage<CoreUpdateService.Snapshot> second = service.checkManual();
            assertSame(first, second);

            transport.completeWithVersion("1.2.3");
            final CoreUpdateService.Snapshot result =
                    first.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, result.status());
            assertTrue(result.reminder());
            assertEquals(1, transport.calls.get());
            assertTrue(snapshots.stream().anyMatch(value -> value.status() == CoreUpdateService.Status.CHECKING));

            final CompletionStage<CoreUpdateService.Snapshot> repeated = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithVersion("1.2.3");
            assertFalse(repeated.toCompletableFuture().get(2, TimeUnit.SECONDS).reminder());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void automaticChecksCanBeDisabledWithoutDisablingAnExplicitManualCheck(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ofDays(1), Duration.ofDays(1));
        try {
            assertTrue(service.savePreferences(new CoreUpdateService.Preferences(false))
                    .saved());
            service.start();
            assertEquals(CoreUpdateService.Status.DISABLED, service.snapshot().status());
            assertEquals(0, transport.calls.get());

            final CompletionStage<CoreUpdateService.Snapshot> manual = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithVersion("0.9.0");
            assertEquals(
                    CoreUpdateService.Status.UP_TO_DATE,
                    manual.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void safeModeMakesBothAutomaticAndManualRequestsUnavailable(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(true), transport, Duration.ZERO, Duration.ofDays(1));
        try {
            service.start();
            assertEquals(
                    CoreUpdateService.Status.UNAVAILABLE, service.snapshot().status());
            assertEquals(
                    CoreUpdateService.Status.UNAVAILABLE,
                    service.checkManual()
                            .toCompletableFuture()
                            .get(2, TimeUnit.SECONDS)
                            .status());
            assertEquals(0, transport.calls.get());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void reportsNetworkFailureAndRejectsAResponseThatArrivesAfterClose(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final List<String> diagnostics = new ArrayList<>();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = new RuntimeUpdateService(
                home,
                scheduler,
                new MutableSettings(false),
                transport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                installed("1.0.0"),
                Duration.ofDays(1),
                Duration.ofDays(1),
                diagnostics::add);
        try {
            final CompletionStage<CoreUpdateService.Snapshot> failed = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.fail(new IllegalStateException("offline"));
            assertEquals(
                    CoreUpdateService.Status.UNAVAILABLE,
                    failed.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertTrue(diagnostics.contains("UPDATE_NETWORK_UNAVAILABLE"));

            final CompletionStage<CoreUpdateService.Snapshot> late = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            service.close();
            assertEquals(
                    CoreUpdateService.Status.CLOSED,
                    late.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            transport.completeWithVersion("9.9.9");
            assertEquals(CoreUpdateService.Status.CLOSED, service.snapshot().status());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void recoversFromAClockFutureAttemptBySchedulingABoundedFreshCheck(@TempDir final Path home) throws Exception {
        new UpdateStateStore(home)
                .save(new UpdateStateStore.State(Optional.of(NOW.plusSeconds(1)), Optional.empty(), Optional.empty()));
        final DeferredTransport transport = new DeferredTransport();
        final List<String> diagnostics = new ArrayList<>();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = new RuntimeUpdateService(
                home,
                scheduler,
                new MutableSettings(false),
                transport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                installed("1.0.0"),
                Duration.ofMillis(20),
                Duration.ofDays(1),
                diagnostics::add);
        try {
            assertTrue(diagnostics.contains("UPDATE_STATE_FUTURE_TIMESTAMP"));
            service.start();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void unknownOrDevelopmentLocalVersionNeverStartsNetworkRequests(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = new RuntimeUpdateService(
                home,
                scheduler,
                new MutableSettings(false),
                transport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                installed("dev"),
                Duration.ZERO,
                Duration.ofDays(1),
                ignored -> {});
        try {
            final CoreUpdateService.Snapshot result =
                    service.checkManual().toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UNAVAILABLE, result.status());
            assertEquals(0, transport.calls.get());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void closeDuringTransportStartupCancelsTheLateCreatedStage(@TempDir final Path home) throws Exception {
        final LateStageTransport transport = new LateStageTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ofDays(1), Duration.ofDays(1));
        try {
            final CompletionStage<CoreUpdateService.Snapshot> request = service.checkManual();
            assertTrue(transport.entered.await(2, TimeUnit.SECONDS));
            service.close();
            transport.release.countDown();
            assertTrue(transport.cancelled.await(2, TimeUnit.SECONDS));
            assertEquals(
                    CoreUpdateService.Status.CLOSED,
                    request.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void disablingAutomaticChecksDuringTransportStartupCancelsTheLateCreatedStage(@TempDir final Path home)
            throws Exception {
        final LateStageTransport transport = new LateStageTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ZERO, Duration.ofDays(1));
        try {
            service.start();
            assertTrue(transport.entered.await(2, TimeUnit.SECONDS));
            assertTrue(service.savePreferences(new CoreUpdateService.Preferences(false))
                    .saved());
            transport.release.countDown();
            assertTrue(transport.cancelled.await(2, TimeUnit.SECONDS));
            assertEquals(CoreUpdateService.Status.DISABLED, service.snapshot().status());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void closeCancelsTheActualHttpConnectionRead(@TempDir final Path home) throws Exception {
        final BlockingHttpInputStream body = new BlockingHttpInputStream();
        final TrackingHttpConnection connection = new TrackingHttpConnection(body);
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = service(
                home,
                scheduler,
                new MutableSettings(false),
                new HttpUpdateTransport(Duration.ofSeconds(2), ignored -> connection),
                Duration.ofDays(1),
                Duration.ofDays(1));
        try {
            final CompletionStage<CoreUpdateService.Snapshot> request = service.checkManual();
            assertTrue(body.readStarted.await(2, TimeUnit.SECONDS));
            service.close();
            assertTrue(body.closed.await(2, TimeUnit.SECONDS));
            assertTrue(connection.disconnected.get());
            assertEquals(
                    CoreUpdateService.Status.CLOSED,
                    request.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void disablingAutomaticChecksClosesTheActualHttpConnectionRead(@TempDir final Path home) throws Exception {
        final BlockingHttpInputStream body = new BlockingHttpInputStream();
        final TrackingHttpConnection connection = new TrackingHttpConnection(body);
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = service(
                home,
                scheduler,
                new MutableSettings(false),
                new HttpUpdateTransport(Duration.ofSeconds(2), ignored -> connection),
                Duration.ZERO,
                Duration.ofDays(1));
        try {
            service.start();
            assertTrue(body.readStarted.await(2, TimeUnit.SECONDS));
            assertTrue(service.savePreferences(new CoreUpdateService.Preferences(false))
                    .saved());
            assertTrue(body.closed.await(2, TimeUnit.SECONDS));
            assertTrue(connection.disconnected.get());
            assertEquals(CoreUpdateService.Status.DISABLED, service.snapshot().status());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void closeReturnsBeforeABlockingConnectionDisconnectCompletes(@TempDir final Path home) throws Exception {
        final BlockingHttpInputStream body = new BlockingHttpInputStream();
        final CountDownLatch disconnectStarted = new CountDownLatch(1);
        final CountDownLatch releaseDisconnect = new CountDownLatch(1);
        final TrackingHttpConnection connection =
                new TrackingHttpConnection(body, disconnectStarted, releaseDisconnect);
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = service(
                home,
                scheduler,
                new MutableSettings(false),
                new HttpUpdateTransport(Duration.ofSeconds(2), ignored -> connection),
                Duration.ofDays(1),
                Duration.ofDays(1));
        Thread closer = null;
        try {
            final CompletionStage<CoreUpdateService.Snapshot> request = service.checkManual();
            assertTrue(body.readStarted.await(2, TimeUnit.SECONDS));
            final CountDownLatch closeReturned = new CountDownLatch(1);
            closer = new Thread(
                    () -> {
                        service.close();
                        closeReturned.countDown();
                    },
                    "update-service-close");
            closer.setDaemon(true);
            closer.start();
            assertTrue(
                    closeReturned.await(500, TimeUnit.MILLISECONDS),
                    "service.close must not wait for connection teardown");
            assertTrue(disconnectStarted.await(2, TimeUnit.SECONDS));
            releaseDisconnect.countDown();
            assertTrue(body.closed.await(2, TimeUnit.SECONDS));
            assertTrue(connection.disconnected.get());
            assertEquals(
                    CoreUpdateService.Status.CLOSED,
                    request.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
        } finally {
            releaseDisconnect.countDown();
            if (closer != null) closer.join(2_000);
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void disablingAutomaticChecksReturnsBeforeABlockingConnectionDisconnectCompletes(@TempDir final Path home)
            throws Exception {
        final BlockingHttpInputStream body = new BlockingHttpInputStream();
        final CountDownLatch disconnectStarted = new CountDownLatch(1);
        final CountDownLatch releaseDisconnect = new CountDownLatch(1);
        final TrackingHttpConnection connection =
                new TrackingHttpConnection(body, disconnectStarted, releaseDisconnect);
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = service(
                home,
                scheduler,
                new MutableSettings(false),
                new HttpUpdateTransport(Duration.ofSeconds(2), ignored -> connection),
                Duration.ZERO,
                Duration.ofDays(1));
        Thread disabler = null;
        try {
            service.start();
            assertTrue(body.readStarted.await(2, TimeUnit.SECONDS));
            final CountDownLatch disableReturned = new CountDownLatch(1);
            final AtomicBoolean saved = new AtomicBoolean();
            disabler = new Thread(
                    () -> {
                        saved.set(service.savePreferences(new CoreUpdateService.Preferences(false))
                                .saved());
                        disableReturned.countDown();
                    },
                    "update-service-disable");
            disabler.setDaemon(true);
            disabler.start();
            assertTrue(
                    disableReturned.await(500, TimeUnit.MILLISECONDS),
                    "disabling automatic checks must not wait for connection teardown");
            assertTrue(disconnectStarted.await(2, TimeUnit.SECONDS));
            releaseDisconnect.countDown();
            assertTrue(body.closed.await(2, TimeUnit.SECONDS));
            assertTrue(connection.disconnected.get());
            assertTrue(saved.get());
            assertEquals(CoreUpdateService.Status.DISABLED, service.snapshot().status());
        } finally {
            releaseDisconnect.countDown();
            if (disabler != null) disabler.join(2_000);
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void incrementalMetadataNeverMixesFailedResponsesWithCachedIdentity(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ofDays(1), Duration.ofDays(1));
        try {
            assertTrue(service.incrementalCandidate().isEmpty());
            final var first = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithDocument(
                    UpdateDiscoveryParserTest.incrementalDocument().toString());
            assertEquals(
                    CoreUpdateService.Status.UPDATE_AVAILABLE,
                    first.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            final var candidate = service.incrementalCandidate().orElseThrow();
            assertEquals(Optional.of("a".repeat(40)), candidate.sourceRevision());
            final var failed = service.checkManual();
            assertTrue(service.incrementalCandidate().isEmpty());
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.fail(new IOException("offline"));
            assertEquals(
                    CoreUpdateService.Status.UNAVAILABLE,
                    failed.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertTrue(service.incrementalCandidate().isEmpty());
            assertEquals(
                    Optional.of(candidate),
                    new UpdateStateStore(home).read().cachedResult().flatMap(UpdateDiscovery::candidate));
            final var malformed = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            final var mixed = UpdateDiscoveryParserTest.incrementalDocument();
            ((com.fasterxml.jackson.databind.node.ObjectNode) mixed.get("release"))
                    .put("sourceRevision", "f".repeat(40));
            transport.completeWithDocument(mixed.toString());
            assertEquals(
                    CoreUpdateService.Status.UNAVAILABLE,
                    malformed.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertTrue(service.incrementalCandidate().isEmpty());
            assertEquals(
                    Optional.of(candidate),
                    new UpdateStateStore(home).read().cachedResult().flatMap(UpdateDiscovery::candidate));
            final var legacy = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithVersion("3.0.0");
            assertEquals(
                    CoreUpdateService.Status.UPDATE_AVAILABLE,
                    legacy.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertTrue(service.incrementalCandidate().isEmpty());
            assertTrue(new UpdateStateStore(home)
                    .read()
                    .cachedResult()
                    .orElseThrow()
                    .candidate()
                    .orElseThrow()
                    .sourceRevision()
                    .isEmpty());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void restartUsesWholeIncrementalCandidateOnlyAfterAConditionalSuccess(@TempDir final Path home) throws Exception {
        final var document = UpdateDiscoveryParserTest.incrementalDocument();
        ((com.fasterxml.jackson.databind.node.ObjectNode) document.get("release"))
                .putObject("notesByLanguage")
                .put("en", "Update notes")
                .put("zh", "更新日志");
        final var discovery = new UpdateDiscoveryParser().parseNode(document);
        new UpdateStateStore(home)
                .save(new UpdateStateStore.State(Optional.empty(), Optional.of(discovery), Optional.of("\"v50\"")));
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ofDays(1), Duration.ofDays(1));
        try {
            assertTrue(service.incrementalCandidate().isEmpty());
            final var check = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeNotModified();
            assertEquals(
                    CoreUpdateService.Status.UPDATE_AVAILABLE,
                    check.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertEquals(discovery.candidate(), service.incrementalCandidate());
            assertEquals("更新日志", service.snapshot().notesFor(java.util.Locale.SIMPLIFIED_CHINESE));
            assertEquals("Update notes", service.snapshot().notesFor(java.util.Locale.GERMAN));
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    private static RuntimeUpdateService service(
            final Path home,
            final RuntimeScheduler scheduler,
            final MutableSettings settings,
            final UpdateTransport transport,
            final Duration startupDelay,
            final Duration interval) {
        return service(home, scheduler, settings, transport, startupDelay, interval, installed("1.0.0"));
    }

    private static RuntimeUpdateService service(
            final Path home,
            final RuntimeScheduler scheduler,
            final MutableSettings settings,
            final UpdateTransport transport,
            final Duration startupDelay,
            final Duration interval,
            final InstalledBuild installed) {
        return new RuntimeUpdateService(
                home,
                scheduler,
                settings,
                transport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                installed,
                startupDelay,
                interval,
                ignored -> {});
    }

    @Test
    void installableVersionsExposeOnlyNewerReleasesAndDropLegacyOnes(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = service(
                home,
                scheduler,
                new MutableSettings(false),
                transport,
                Duration.ofDays(1),
                Duration.ofDays(1),
                InstalledBuild.of("1.0.0", OptionalLong.of(10), "1.0.0"));
        try {
            final var check = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            final var root = UpdateDiscoveryParserTest.incrementalDocument();
            final var versions = root.putArray("versions");
            for (final var entry : List.of(new String[] {"1.9.0", "49"}, new String[] {"1.5.0", "5"})) {
                final var item = versions.addObject();
                item.put("version", entry[0])
                        .put("buildNumber", Long.parseLong(entry[1]))
                        .put("sourceRevision", "e".repeat(40))
                        .put("objectsSha256", "3".repeat(64));
                item.putObject("manifest").put("bytes", 1024).put("sha256", "1".repeat(64));
                item.putObject("envelope").put("bytes", 512).put("sha256", "2".repeat(64));
            }
            transport.completeWithDocument(root.toString());
            assertEquals(
                    CoreUpdateService.Status.UPDATE_AVAILABLE,
                    check.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertEquals(
                    List.of(
                            new CoreUpdateService.VersionOption("2.0.0", 50),
                            new CoreUpdateService.VersionOption("1.9.0", 49)),
                    service.installableVersions());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void aLargerRecordedBuildNumberIsOfferedAsAnUpdate(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final List<String> diagnostics = new ArrayList<>();
        final RuntimeUpdateService service = installedService(
                home,
                scheduler,
                transport,
                InstalledBuild.of("0.43.10", java.util.OptionalLong.of(4L), "0.43.10 (stable, Build 4)"),
                diagnostics::add);
        try {
            final CompletionStage<CoreUpdateService.Snapshot> request = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithBuild("0.43.10", 5L);
            final CoreUpdateService.Snapshot result =
                    request.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, result.status());
            assertEquals(Optional.of("0.43.10"), result.availableVersion());
            assertEquals(java.util.OptionalLong.of(5L), result.availableBuildNumber());
            assertEquals(Optional.of("0.43.10 (Build 5)"), result.availableIdentity());
            assertEquals("0.43.10 (stable, Build 4)", result.localVersion());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void aLowerBuildNumberIsNeverAdvertisedAsAnUpdateAcrossVersionOrdering(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = installedService(
                home,
                scheduler,
                transport,
                InstalledBuild.of("0.43.10", java.util.OptionalLong.of(5L), "0.43.10 (stable, Build 5)"),
                ignored -> {});
        try {
            final CompletionStage<CoreUpdateService.Snapshot> request = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithBuild("0.43.11", 4L);
            assertEquals(
                    CoreUpdateService.Status.UP_TO_DATE,
                    request.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertEquals(1, transport.calls.get());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void anEqualBuildNumberWithADifferentVersionIsAConflictNotAnUpdate(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final List<String> diagnostics = new ArrayList<>();
        final RuntimeUpdateService service = installedService(
                home,
                scheduler,
                transport,
                InstalledBuild.of("0.43.10", java.util.OptionalLong.of(4L), "0.43.10 (stable, Build 4)"),
                diagnostics::add);
        try {
            final CompletionStage<CoreUpdateService.Snapshot> request = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithBuild("0.43.11", 4L);
            assertEquals(
                    CoreUpdateService.Status.UP_TO_DATE,
                    request.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertTrue(diagnostics.contains("UPDATE_BUILD_IDENTITY_CONFLICT"));
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void unnumberedLegacyInstallationsCompareByNumericVersion(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service = installedService(
                home,
                scheduler,
                transport,
                InstalledBuild.of("0.43.9", java.util.OptionalLong.empty(), "0.43.9"),
                ignored -> {});
        try {
            final CompletionStage<CoreUpdateService.Snapshot> request = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithBuild("0.43.10", 4L);
            final CoreUpdateService.Snapshot result =
                    request.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, result.status());
            assertEquals(Optional.of("0.43.10 (Build 4)"), result.availableIdentity());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void aChannelWithoutAPublishedBuildIsUpToDateWhileAnUnavailableServiceIsNot(@TempDir final Path home)
            throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ofDays(1), Duration.ofDays(1));
        try {
            final CompletionStage<CoreUpdateService.Snapshot> notPublished = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithDocument(
                    "{\"schemaVersion\":1,\"channel\":\"stable\",\"status\":\"not_published\",\"release\":null}");
            assertEquals(
                    CoreUpdateService.Status.UP_TO_DATE,
                    notPublished.toCompletableFuture().get(2, TimeUnit.SECONDS).status());

            final CompletionStage<CoreUpdateService.Snapshot> unavailable = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithDocument(
                    "{\"schemaVersion\":1,\"channel\":\"stable\",\"status\":\"unavailable\",\"release\":null}");
            assertEquals(
                    CoreUpdateService.Status.UNAVAILABLE,
                    unavailable.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void anInvalidDocumentIsUnavailableAndNeverUpToDate(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final List<String> diagnostics = new ArrayList<>();
        final RuntimeUpdateService service = installedService(
                home,
                scheduler,
                transport,
                InstalledBuild.of("0.43.10", java.util.OptionalLong.empty(), "0.43.10"),
                diagnostics::add);
        try {
            final CompletionStage<CoreUpdateService.Snapshot> request = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithDocument("{\"schemaVersion\":1,\"channel\":\"nightly\",\"status\":\"ready\"}");
            assertEquals(
                    CoreUpdateService.Status.UNAVAILABLE,
                    request.toCompletableFuture().get(2, TimeUnit.SECONDS).status());
            assertTrue(diagnostics.contains("UPDATE_DISCOVERY_INVALID"));
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    @Test
    void betaAndNightlyBuildsQueryTheirOwnChannelAndPersistIndependentPluginUpdatePreference(@TempDir final Path home)
            throws Exception {
        final UpdatePreferencesStore prefs = new UpdatePreferencesStore(home);
        assertTrue(prefs.read().automaticChecksEnabled());
        assertTrue(prefs.automaticPluginUpdatesEnabled());
        assertTrue(prefs.saveAutomaticPluginUpdatesEnabled(false).saved());
        assertTrue(prefs.read().automaticChecksEnabled());
        assertFalse(prefs.automaticPluginUpdatesEnabled());
        assertTrue(prefs.save(new CoreUpdateService.Preferences(false)).saved());
        assertFalse(prefs.read().automaticChecksEnabled());
        assertFalse(prefs.automaticPluginUpdatesEnabled());

        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService betaService = installedService(
                home,
                scheduler,
                transport,
                InstalledBuild.of(
                        "0.67.0-beta.1",
                        UpdateDiscovery.CHANNEL_BETA,
                        java.util.OptionalLong.of(10L),
                        "0.67.0-beta.1 (beta, Build 10)"),
                ignored -> {});
        try {
            final CompletionStage<CoreUpdateService.Snapshot> check = betaService.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithDocument("{\"schemaVersion\":1,\"channel\":\"beta\",\"status\":\"ready\","
                    + "\"release\":{\"version\":\"0.67.0-beta.2\",\"buildNumber\":11,"
                    + "\"publishedAt\":\"2026-10-01T00:00:00Z\"}}");
            final CoreUpdateService.Snapshot snapshot =
                    check.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, snapshot.status());
            assertEquals(Optional.of("0.67.0-beta.2"), snapshot.availableVersion());
            assertEquals(Optional.of("0.67.0-beta.2 (Build 11)"), snapshot.availableIdentity());
        } finally {
            betaService.close();
            scheduler.shutdown();
        }
    }

    @Test
    void automaticChecksToggleDoesNotSelectAChannel(@TempDir final Path home) {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final InstalledBuild installed = InstalledBuild.of(
                "0.67.0-beta.1", UpdateDiscovery.CHANNEL_BETA, java.util.OptionalLong.of(10L), "0.67.0-beta.1");
        try (RuntimeUpdateService service =
                installedService(home, scheduler, new DeferredTransport(), installed, ignored -> {})) {
            assertTrue(service.saveAutomaticChecksEnabled(false).saved());
            assertFalse(service.preferences().automaticChecksEnabled());
            assertEquals(
                    Optional.empty(), new UpdatePreferencesStore(home).readAll().updateChannel());
            assertEquals(Optional.empty(), service.preferences().selectedChannel());
            assertEquals(CoreUpdateService.CHANNEL_BETA, service.updateChannel());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void infersInstalledVariantAndPicksMatchingInstallerAsset(@TempDir final Path home) throws Exception {
        // 1. Inferred from installed-build.json
        final Path metadata = home.resolve("installed-build.json");
        java.nio.file.Files.writeString(metadata, "{\"schemaVersion\":1,\"variant\":\"thin\",\"version\":\"0.43.9\"}");
        final InstalledBuild thinBuild = InstalledBuild.forHome(home);
        assertEquals("thin", thinBuild.variant());

        java.nio.file.Files.writeString(metadata, "{\"schemaVersion\":1,\"variant\":\"full\",\"version\":\"0.43.9\"}");
        final InstalledBuild fullBuild = InstalledBuild.forHome(home);
        assertEquals("full", fullBuild.variant());

        // 2. When absent, infer full if first-party plugins present
        java.nio.file.Files.delete(metadata);
        final Path plugins = home.resolve("plugins");
        java.nio.file.Files.createDirectories(plugins);
        java.nio.file.Files.writeString(plugins.resolve("mcp.jar"), "dummy");
        final InstalledBuild inferredFull = InstalledBuild.forHome(home);
        assertEquals("full", inferredFull.variant());

        // 2b. Plugins added after the original hard-coded list still count as first-party
        java.nio.file.Files.delete(plugins.resolve("mcp.jar"));
        for (final String newer : List.of(
                "atlas-bitmask-nesting.jar",
                "atlas-dalsoo-polygon.jar",
                "atlas-folder-layout.jar",
                "deformer-batch-rename.jar",
                "frame-animation-import.jar",
                "parameter-sync.jar")) {
            java.nio.file.Files.writeString(plugins.resolve(newer), "dummy");
            assertEquals("full", InstalledBuild.forHome(home).variant(), newer);
            java.nio.file.Files.delete(plugins.resolve(newer));
        }
        java.nio.file.Files.writeString(plugins.resolve("mcp.jar"), "dummy");

        // 3. When absent and no first-party plugins, infer thin
        java.nio.file.Files.delete(plugins.resolve("mcp.jar"));
        java.nio.file.Files.writeString(plugins.resolve("custom-third-party.jar"), "dummy");
        final InstalledBuild inferredThin = InstalledBuild.forHome(home);
        assertEquals("thin", inferredThin.variant());

        // 4. Update snapshot picks matching installer asset
        final String discoveryJson = "{\"schemaVersion\":1,\"channel\":\"stable\",\"status\":\"ready\","
                + "\"release\":{\"version\":\"0.43.10\",\"buildNumber\":5,\"publishedAt\":\"2026-09-07T00:00:00Z\","
                + "\"assets\":["
                + "{\"name\":\"TurboismInstaller-0.43.10-full.exe\",\"kind\":\"windows-installer-full\",\"variant\":\"full\",\"platform\":\"windows\",\"url\":\"https://api.turboism.dev/files/full.exe\",\"size\":1000,\"sha256\":\""
                + "a".repeat(64) + "\"},"
                + "{\"name\":\"TurboismInstaller-0.43.10-thin.exe\",\"kind\":\"windows-installer-thin\",\"variant\":\"thin\",\"platform\":\"windows\",\"url\":\"https://api.turboism.dev/files/thin.exe\",\"size\":500,\"sha256\":\""
                + "b".repeat(64) + "\"}"
                + "]}}";

        final DeferredTransport transportFull = new DeferredTransport();
        final RuntimeScheduler schedulerFull = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService serviceFull = installedService(
                home,
                schedulerFull,
                transportFull,
                InstalledBuild.of("0.43.9", "stable", "full", java.util.OptionalLong.empty(), "0.43.9"),
                ignored -> {});
        try {
            final CompletionStage<CoreUpdateService.Snapshot> req = serviceFull.checkManual();
            assertTrue(transportFull.requested.await(2, TimeUnit.SECONDS));
            transportFull.completeWithDocument(discoveryJson);
            final CoreUpdateService.Snapshot snap = req.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, snap.status());
            assertEquals(Optional.of("TurboismInstaller-0.43.10-full.exe"), snap.assetName());
            assertEquals(Optional.of("https://api.turboism.dev/files/full.exe"), snap.downloadUrl());
        } finally {
            serviceFull.close();
            schedulerFull.shutdown();
        }

        final DeferredTransport transportThin = new DeferredTransport();
        final RuntimeScheduler schedulerThin = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final RuntimeUpdateService serviceThin = installedService(
                home,
                schedulerThin,
                transportThin,
                InstalledBuild.of("0.43.9", "stable", "thin", java.util.OptionalLong.empty(), "0.43.9"),
                ignored -> {});
        try {
            final CompletionStage<CoreUpdateService.Snapshot> req = serviceThin.checkManual();
            assertTrue(transportThin.requested.await(2, TimeUnit.SECONDS));
            transportThin.completeWithDocument(discoveryJson);
            final CoreUpdateService.Snapshot snap = req.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, snap.status());
            assertEquals(Optional.of("TurboismInstaller-0.43.10-thin.exe"), snap.assetName());
            assertEquals(Optional.of("https://api.turboism.dev/files/thin.exe"), snap.downloadUrl());
        } finally {
            serviceThin.close();
            schedulerThin.shutdown();
        }
    }

    @Test
    void switchesChannelPersistentlyAndRequiresHigherBuilds(@TempDir final Path home) throws Exception {
        final DeferredTransport stableTransport = new DeferredTransport();
        final DeferredTransport betaTransport = new DeferredTransport();
        final List<String> diagnostics = new ArrayList<>();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final InstalledBuild installedStable = InstalledBuild.of(
                "0.68.0", UpdateDiscovery.CHANNEL_STABLE, java.util.OptionalLong.of(10L), "0.68.0 (stable, Build 10)");
        final RuntimeUpdateService service = RuntimeUpdateService.channelAware(
                home,
                scheduler,
                new MutableSettings(false),
                ch -> UpdateDiscovery.CHANNEL_BETA.equals(ch) ? betaTransport : stableTransport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                installedStable,
                Duration.ofDays(1),
                Duration.ofDays(1),
                diagnostics::add);
        try {
            assertEquals(CoreUpdateService.CHANNEL_STABLE, service.updateChannel());
            final var stableCheck = service.checkManual();
            assertTrue(stableTransport.requested.await(2, TimeUnit.SECONDS));
            stableTransport.completeWithDocument(
                    "{\"schemaVersion\":1,\"channel\":\"stable\",\"status\":\"ready\","
                            + "\"release\":{\"version\":\"0.68.0\",\"buildNumber\":10,\"publishedAt\":\"2026-10-01T00:00:00Z\"}}");
            assertEquals(
                    CoreUpdateService.Status.UP_TO_DATE,
                    stableCheck.toCompletableFuture().get(2, TimeUnit.SECONDS).status());

            // Switching to beta persists the channel, preserves plugin auto-update preference, and clears stale ETag.
            assertTrue(new UpdatePreferencesStore(home)
                    .saveAutomaticPluginUpdatesEnabled(false)
                    .saved());
            assertTrue(service.saveUpdateChannel(CoreUpdateService.CHANNEL_BETA).saved());
            assertEquals(CoreUpdateService.CHANNEL_BETA, service.updateChannel());
            assertFalse(new UpdatePreferencesStore(home).automaticPluginUpdatesEnabled());
            assertTrue(new UpdateStateStore(home, UpdateDiscovery.CHANNEL_BETA, diagnostics::add)
                    .read()
                    .etag()
                    .isEmpty());
            assertFalse(diagnostics.contains("UPDATE_STATE_CORRUPT"));

            final var betaCheck = service.checkManual();
            assertTrue(betaTransport.requested.await(2, TimeUnit.SECONDS));
            betaTransport.completeWithDocument(
                    "{\"schemaVersion\":1,\"channel\":\"beta\",\"status\":\"ready\","
                            + "\"release\":{\"version\":\"0.68.0-beta.1\",\"buildNumber\":12,\"publishedAt\":\"2026-10-02T00:00:00Z\"}}");
            final CoreUpdateService.Snapshot betaSnap =
                    betaCheck.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, betaSnap.status());
            assertEquals(Optional.of("0.68.0-beta.1"), betaSnap.availableVersion());

            // Toggling automatic checks keeps the selected beta channel intact.
            assertTrue(service.saveAutomaticChecksEnabled(false).saved());
            assertEquals(CoreUpdateService.CHANNEL_BETA, service.updateChannel());
        } finally {
            service.close();
            scheduler.shutdown();
        }

        // Restarting as the installed beta build preserves the channel preference, and switching back to an
        // older stable build waits without advertising a downgrade until stable catches up.
        final RuntimeScheduler scheduler2 = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final InstalledBuild installedBeta = InstalledBuild.of(
                "0.68.0-beta.1",
                UpdateDiscovery.CHANNEL_BETA,
                java.util.OptionalLong.of(12L),
                "0.68.0-beta.1 (beta, Build 12)");
        final RuntimeUpdateService restarted = RuntimeUpdateService.channelAware(
                home,
                scheduler2,
                new MutableSettings(false),
                ch -> UpdateDiscovery.CHANNEL_BETA.equals(ch) ? betaTransport : stableTransport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                installedBeta,
                Duration.ofDays(1),
                Duration.ofDays(1),
                diagnostics::add);
        try {
            assertEquals(CoreUpdateService.CHANNEL_BETA, restarted.updateChannel());
            assertTrue(restarted
                    .saveUpdateChannel(CoreUpdateService.CHANNEL_STABLE)
                    .saved());
            final var olderStableCheck = restarted.checkManual();
            assertTrue(stableTransport.requested.await(2, TimeUnit.SECONDS));
            stableTransport.completeWithDocument(
                    "{\"schemaVersion\":1,\"channel\":\"stable\",\"status\":\"ready\","
                            + "\"release\":{\"version\":\"0.67.5\",\"buildNumber\":11,\"publishedAt\":\"2026-10-03T00:00:00Z\"}}");
            assertEquals(
                    CoreUpdateService.Status.UP_TO_DATE,
                    olderStableCheck
                            .toCompletableFuture()
                            .get(2, TimeUnit.SECONDS)
                            .status());

            final var caughtUpCheck = restarted.checkManual();
            assertTrue(stableTransport.requested.await(2, TimeUnit.SECONDS));
            stableTransport.completeWithDocument(
                    "{\"schemaVersion\":1,\"channel\":\"stable\",\"status\":\"ready\","
                            + "\"release\":{\"version\":\"0.67.5\",\"buildNumber\":15,\"publishedAt\":\"2026-10-04T00:00:00Z\"}}");
            final CoreUpdateService.Snapshot caughtUp =
                    caughtUpCheck.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, caughtUp.status());
            assertEquals(Optional.of("0.67.5"), caughtUp.availableVersion());

            restarted.bindFrameworkUpdates(new dev.turboism.internal.core.CoreFrameworkUpdates() {
                @Override
                public Snapshot snapshot() {
                    return new Snapshot(Phase.APPLY_PENDING, "0.68.0", 10, 10, "");
                }

                @Override
                public CompletionStage<Snapshot> download() {
                    return CompletableFuture.completedFuture(snapshot());
                }

                @Override
                public void cancel() {}

                @Override
                public CompletionStage<Snapshot> installOnExit() {
                    return CompletableFuture.completedFuture(snapshot());
                }

                @Override
                public dev.turboism.sdk.plugin.Registration subscribe(
                        final java.util.function.Consumer<Snapshot> listener) {
                    return () -> {};
                }
            });
            assertFalse(
                    restarted.saveUpdateChannel(CoreUpdateService.CHANNEL_BETA).saved());
            assertEquals(CoreUpdateService.CHANNEL_STABLE, restarted.updateChannel());
        } finally {
            restarted.close();
            scheduler2.shutdown();
        }
    }

    @Test
    void nightlyInstallationDefaultsToNightlyAndStableCanOptIntoNightly(@TempDir final Path home) throws Exception {
        assertEquals(
                CoreUpdateService.CHANNEL_NIGHTLY,
                UpdatePreferencesStore.defaultSelectableChannel(UpdateDiscovery.CHANNEL_NIGHTLY));
        assertEquals(
                FrameworkBuildInfo.Channel.NIGHTLY,
                UpdatePreferencesStore.toFrameworkChannel(CoreUpdateService.CHANNEL_NIGHTLY));

        final DeferredTransport stableTransport = new DeferredTransport();
        final DeferredTransport nightlyTransport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final InstalledBuild installedNightly = InstalledBuild.of(
                "0.68.0-0.nightly.10",
                UpdateDiscovery.CHANNEL_NIGHTLY,
                java.util.OptionalLong.of(10L),
                "0.68.0-0.nightly.10 (nightly, Build 10)");
        final RuntimeUpdateService nightlyService = RuntimeUpdateService.channelAware(
                home.resolve("nightly"),
                scheduler,
                new MutableSettings(false),
                ch -> UpdateDiscovery.CHANNEL_NIGHTLY.equals(ch) ? nightlyTransport : stableTransport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                installedNightly,
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        final InstalledBuild installedStable = InstalledBuild.of(
                "0.68.0", UpdateDiscovery.CHANNEL_STABLE, java.util.OptionalLong.of(10L), "0.68.0 (stable, Build 10)");
        final RuntimeUpdateService stableService = RuntimeUpdateService.channelAware(
                home.resolve("stable"),
                scheduler,
                new MutableSettings(false),
                ch -> UpdateDiscovery.CHANNEL_NIGHTLY.equals(ch) ? nightlyTransport : stableTransport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                installedStable,
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        try {
            assertEquals(CoreUpdateService.CHANNEL_NIGHTLY, nightlyService.updateChannel());
            final var nightlyCheck = nightlyService.checkManual();
            assertTrue(nightlyTransport.requested.await(2, TimeUnit.SECONDS));
            nightlyTransport.completeWithDocument("{\"schemaVersion\":1,\"channel\":\"nightly\",\"status\":\"ready\","
                    + "\"release\":{\"version\":\"0.68.0-0.nightly.12\",\"buildNumber\":12,"
                    + "\"publishedAt\":\"2026-10-02T00:00:00Z\"}}");
            final CoreUpdateService.Snapshot nightlySnap =
                    nightlyCheck.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, nightlySnap.status());
            assertEquals(Optional.of("0.68.0-0.nightly.12"), nightlySnap.availableVersion());

            assertTrue(stableService
                    .saveUpdateChannel(CoreUpdateService.CHANNEL_NIGHTLY)
                    .saved());
            assertEquals(CoreUpdateService.CHANNEL_NIGHTLY, stableService.updateChannel());
            assertEquals(
                    Optional.of(CoreUpdateService.CHANNEL_NIGHTLY),
                    new UpdatePreferencesStore(home.resolve("stable")).readAll().updateChannel());
            final var optInCheck = stableService.checkManual();
            assertTrue(nightlyTransport.requested.await(2, TimeUnit.SECONDS));
            nightlyTransport.completeWithDocument("{\"schemaVersion\":1,\"channel\":\"nightly\",\"status\":\"ready\","
                    + "\"release\":{\"version\":\"0.68.1-0.nightly.15\",\"buildNumber\":15,"
                    + "\"publishedAt\":\"2026-10-03T00:00:00Z\"}}");
            final CoreUpdateService.Snapshot optInSnap =
                    optInCheck.toCompletableFuture().get(2, TimeUnit.SECONDS);
            assertEquals(CoreUpdateService.Status.UPDATE_AVAILABLE, optInSnap.status());
            assertEquals(Optional.of("0.68.1-0.nightly.15"), optInSnap.availableVersion());
        } finally {
            nightlyService.close();
            stableService.close();
            scheduler.shutdown();
        }
    }

    @Test
    void localBuildDiscoversNewerReleasesAcrossSelectableChannels(@TempDir final Path home) throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final DeferredTransport stableTransport = new DeferredTransport();
        final DeferredTransport betaTransport = new DeferredTransport();
        final RuntimeUpdateService service = RuntimeUpdateService.channelAware(
                home,
                scheduler,
                new MutableSettings(false),
                ch -> UpdateDiscovery.CHANNEL_BETA.equals(ch) ? betaTransport : stableTransport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                InstalledBuild.localOf("0.70.16", CoreUpdateService.CHANNEL_STABLE, "0.70.16 (stable, local)"),
                Duration.ofDays(1),
                Duration.ofDays(1),
                ignored -> {});
        try {
            final var sameVersion = service.checkManual();
            assertTrue(stableTransport.requested.await(2, TimeUnit.SECONDS));
            stableTransport.completeWithDocument(validJson("0.70.16", 500L));
            assertEquals(
                    CoreUpdateService.Status.UP_TO_DATE,
                    sameVersion.toCompletableFuture().get(5, TimeUnit.SECONDS).status());

            final DeferredTransport newerStableTransport = new DeferredTransport();
            final RuntimeUpdateService newerService = RuntimeUpdateService.channelAware(
                    home.resolve("newer"),
                    scheduler,
                    new MutableSettings(false),
                    ch -> UpdateDiscovery.CHANNEL_BETA.equals(ch) ? betaTransport : newerStableTransport,
                    Clock.fixed(NOW, ZoneOffset.UTC),
                    InstalledBuild.localOf("0.70.16", CoreUpdateService.CHANNEL_STABLE, "0.70.16 (stable, local)"),
                    Duration.ofDays(1),
                    Duration.ofDays(1),
                    ignored -> {});
            try {
                final var newerStable = newerService.checkManual();
                assertTrue(newerStableTransport.requested.await(2, TimeUnit.SECONDS));
                newerStableTransport.completeWithDocument(validJson("0.70.17", 501L));
                assertEquals(
                        CoreUpdateService.Status.UPDATE_AVAILABLE,
                        newerStable
                                .toCompletableFuture()
                                .get(5, TimeUnit.SECONDS)
                                .status());

                assertTrue(newerService
                        .saveUpdateChannel(CoreUpdateService.CHANNEL_BETA)
                        .saved());
                final var newerBeta = newerService.checkManual();
                assertTrue(betaTransport.requested.await(2, TimeUnit.SECONDS));
                betaTransport.completeWithDocument("{\"schemaVersion\":1,\"channel\":\"beta\",\"status\":\"ready\","
                        + "\"release\":{\"version\":\"0.70.17-beta.1\",\"buildNumber\":502,"
                        + "\"publishedAt\":\"2026-09-07T00:00:00Z\"}}");
                assertEquals(
                        CoreUpdateService.Status.UPDATE_AVAILABLE,
                        newerBeta.toCompletableFuture().get(5, TimeUnit.SECONDS).status());
            } finally {
                newerService.close();
            }
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    private static RuntimeUpdateService installedService(
            final Path home,
            final RuntimeScheduler scheduler,
            final UpdateTransport transport,
            final InstalledBuild installed,
            final java.util.function.Consumer<String> diagnostic) {
        return new RuntimeUpdateService(
                home,
                scheduler,
                new MutableSettings(false),
                transport,
                Clock.fixed(NOW, ZoneOffset.UTC),
                installed,
                Duration.ofDays(1),
                Duration.ofDays(1),
                diagnostic);
    }

    private static InstalledBuild installed(final String version) {
        return InstalledBuild.of(version, java.util.OptionalLong.empty(), version);
    }

    private static String validJson(final String version) {
        return validJson(version, null);
    }

    private static String validJson(final String version, final Long buildNumber) {
        return "{"
                + "\"schemaVersion\":1,"
                + "\"channel\":\"stable\","
                + "\"status\":\"ready\","
                + "\"release\":{"
                + "\"version\":\"" + version + "\","
                + (buildNumber == null ? "" : "\"buildNumber\":" + buildNumber + ",")
                + "\"publishedAt\":\"2026-09-07T00:00:00Z\""
                + "}}";
    }

    private static final class TrackingHttpConnection extends HttpURLConnection {
        private final BlockingHttpInputStream input;
        private final AtomicBoolean disconnected = new AtomicBoolean();
        private final CountDownLatch disconnectStarted;
        private final CountDownLatch releaseDisconnect;

        TrackingHttpConnection(final BlockingHttpInputStream input) throws Exception {
            this(input, null, null);
        }

        TrackingHttpConnection(
                final BlockingHttpInputStream input,
                final CountDownLatch disconnectStarted,
                final CountDownLatch releaseDisconnect)
                throws Exception {
            super(HttpUpdateTransport.ENDPOINT.toURL());
            this.input = input;
            this.disconnectStarted = disconnectStarted;
            this.releaseDisconnect = releaseDisconnect;
        }

        @Override
        public void disconnect() {
            disconnected.set(true);
            if (disconnectStarted != null && releaseDisconnect != null) {
                disconnectStarted.countDown();
                boolean interrupted = false;
                while (true) {
                    try {
                        releaseDisconnect.await();
                        break;
                    } catch (InterruptedException ignored) {
                        interrupted = true;
                    }
                }
                if (interrupted) Thread.currentThread().interrupt();
            }
            input.close();
        }

        @Override
        public boolean usingProxy() {
            return false;
        }

        @Override
        public void connect() {}

        @Override
        public int getResponseCode() {
            return 200;
        }

        @Override
        public InputStream getInputStream() {
            return input;
        }

        @Override
        public InputStream getErrorStream() {
            return input;
        }

        @Override
        public long getContentLengthLong() {
            return -1L;
        }
    }

    private static final class BlockingHttpInputStream extends InputStream {
        private final CountDownLatch readStarted = new CountDownLatch(1);
        private final CountDownLatch closed = new CountDownLatch(1);
        private volatile boolean isClosed;

        @Override
        public int read(final byte[] buffer, final int offset, final int length) throws IOException {
            readStarted.countDown();
            try {
                closed.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted", interrupted);
            }
            throw new IOException("closed");
        }

        @Override
        public int read() throws IOException {
            return read(new byte[1], 0, 1);
        }

        @Override
        public void close() {
            isClosed = true;
            closed.countDown();
        }
    }

    private static final class LateStageTransport implements UpdateTransport {
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final CountDownLatch cancelled = new CountDownLatch(1);
        private final CompletableFuture<Response> stage = new CompletableFuture<>() {
            @Override
            public boolean cancel(final boolean mayInterruptIfRunning) {
                cancelled.countDown();
                return super.cancel(mayInterruptIfRunning);
            }
        };

        @Override
        public CompletionStage<Response> fetch(final Optional<String> etag) {
            entered.countDown();
            boolean interrupted = false;
            for (; ; ) {
                try {
                    release.await();
                    break;
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
            return stage;
        }
    }

    private static final class DeferredTransport implements UpdateTransport {
        private final AtomicInteger calls = new AtomicInteger();
        private volatile CountDownLatch requested = new CountDownLatch(1);
        private volatile CompletableFuture<Response> pending = new CompletableFuture<>();

        @Override
        public CompletionStage<Response> fetch(final Optional<String> etag) {
            // Capture the deferred result before releasing the test thread, otherwise a
            // completion can race with the reset below and leave this request unresolved.
            final CompletableFuture<Response> current = pending;
            calls.incrementAndGet();
            requested.countDown();
            return current.minimalCompletionStage();
        }

        void completeWithVersion(final String version) {
            completeWithDocument(validJson(version));
        }

        void completeWithBuild(final String version, final long buildNumber) {
            completeWithDocument(validJson(version, buildNumber));
        }

        void completeWithDocument(final String document) {
            final CompletableFuture<Response> current = pending;
            reset();
            current.complete(
                    new Response(200, document.getBytes(StandardCharsets.UTF_8), Optional.of("\"release-1\"")));
        }

        void completeNotModified() {
            final CompletableFuture<Response> current = pending;
            reset();
            current.complete(new Response(304, new byte[0], Optional.of("\"v50\"")));
        }

        void fail(final Throwable failure) {
            final CompletableFuture<Response> current = pending;
            reset();
            current.completeExceptionally(failure);
        }

        private void reset() {
            pending = new CompletableFuture<>();
            requested = new CountDownLatch(1);
        }
    }

    @Test
    void brokerBackedUpdateServiceDeduplicatesListenersAndCleansUpOnClose(@TempDir final Path home) throws Exception {
        final DeferredTransport transport = new DeferredTransport();
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 8);
        final dev.turboism.core.event.RuntimeEventBroker broker =
                new dev.turboism.core.event.RuntimeEventBroker(scheduler);
        final RuntimeUpdateService service =
                service(home, scheduler, new MutableSettings(false), transport, Duration.ofDays(1), Duration.ofDays(1));
        service.attachEventBroker(broker);
        final List<CoreUpdateService.Snapshot> snapshots = new java.util.concurrent.CopyOnWriteArrayList<>();
        final java.util.function.Consumer<CoreUpdateService.Snapshot> listener = snapshots::add;
        final var first = service.subscribe(listener);
        final var duplicate = service.subscribe(listener);
        try {
            assertEquals(0, snapshots.size(), "no snapshot pushed before a state transition");

            final var check = service.checkManual();
            assertTrue(transport.requested.await(2, TimeUnit.SECONDS));
            transport.completeWithDocument("{\"schemaVersion\":1,\"channel\":\"stable\",\"status\":\"ready\","
                    + "\"release\":{\"version\":\"1.0.0\",\"notes\":\"Notes\"}}");
            check.toCompletableFuture().get(2, TimeUnit.SECONDS);

            assertFalse(snapshots.isEmpty());
            final long distinctStates = snapshots.stream()
                    .map(CoreUpdateService.Snapshot::status)
                    .distinct()
                    .count();
            assertTrue(distinctStates >= 1);
            // Duplicate registration must not double-deliver the same transition.
            final int countBeforeClose = snapshots.size();
            assertEquals(2, countBeforeClose, "expected CHECKING and UP_TO_DATE delivered once each");

            duplicate.close();
            first.close();
            service.close();
            assertEquals(countBeforeClose, snapshots.size());
        } finally {
            service.close();
            scheduler.shutdown();
        }
    }

    private static final class MutableSettings implements RuntimeSettingsService {
        private volatile RuntimeSettings value;

        MutableSettings(final boolean safeMode) {
            value = new RuntimeSettings(safeMode, "INFO", false, false, false);
        }

        @Override
        public RuntimeSettings read() {
            return value;
        }

        @Override
        public RuntimeSettings save(final RuntimeSettings settings) {
            value = settings;
            return settings;
        }

        @Override
        public DockCleanupResult cleanEmptyDocks() {
            return new DockCleanupResult("No empty docks.");
        }
    }
}
