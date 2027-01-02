package dev.turboism.psd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.Watchable;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Deterministic {@link PsdWatchHub} contract tests using a fake {@link WatchService} and manual
 * monotonic clock: zero real-time sleeps, zero OS filesystem watcher flakiness.
 */
class PsdWatchHubTest {
    private static final long QUIET_NANOS = PsdWatchHub.DEFAULT_QUIET_WINDOW.toNanos();
    private static final long MTIME_ADVANCE_MILLIS = 2_000L;

    @TempDir
    Path root;

    @Test
    void idleOpenHandlePerformsZeroFileReadsAndBlocksInTake() throws Exception {
        final PsdTemporaryFile allocation = allocation("baseline-content");
        final PsdStableSnapshot.Snapshot baseline = PsdStableSnapshot.capture(allocation);
        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(1_000L);
        final AtomicInteger fileReads = new AtomicInteger();
        final CountDownLatch initialMetadataCheckDone = new CountDownLatch(1);
        final List<String> published = new CopyOnWriteArrayList<>();

        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                (alloc, lastVerified) -> {
                    try {
                        return PsdStableSnapshot.captureIfMetadataChanged(
                                alloc, lastVerified, fileReads::incrementAndGet);
                    } finally {
                        initialMetadataCheckDone.countDown();
                    }
                })) {
            hub.register(allocation, baseline.sha256(), baseline.sourceMetadata(), s -> published.add(s.sha256()));

            awaitLatch(initialMetadataCheckDone);
            watchService.awaitTake();

            assertEquals(0, fileReads.get(), "idle handle must perform zero FileChannel reads / SHA-256 hashes");
            assertEquals(0, watchService.pollWithTimeoutCalls.get(), "idle handle must not enter timed polling");
            assertTrue(watchService.takeCalls.get() >= 1, "idle hub must block in watchService.take()");
            assertEquals(List.of(), published);
        }
    }

    @Test
    void burstEventsCoalesceUntilQuietWindowAndIdenticalContentNeverReplays() throws Exception {
        final PsdTemporaryFile allocation = allocation("first");
        final PsdStableSnapshot.Snapshot baseline = PsdStableSnapshot.capture(allocation);
        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(0L);
        final AtomicInteger fileReads = new AtomicInteger();
        final AtomicInteger digestChecks = new AtomicInteger();
        final CountDownLatch initialCheckDone = new CountDownLatch(1);
        final CountDownLatch firstPublish = new CountDownLatch(1);
        final CountDownLatch identicalTouchChecked = new CountDownLatch(1);
        final CountDownLatch unchangedMetaChecked = new CountDownLatch(1);
        final List<String> published = new CopyOnWriteArrayList<>();

        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                (alloc, lastVerified) -> {
                    final int call = digestChecks.incrementAndGet();
                    try {
                        return PsdStableSnapshot.captureIfMetadataChanged(
                                alloc, lastVerified, fileReads::incrementAndGet);
                    } finally {
                        if (call == 1) initialCheckDone.countDown();
                        if (call == 3) identicalTouchChecked.countDown();
                        if (call == 4) unchangedMetaChecked.countDown();
                    }
                })) {
            hub.register(allocation, baseline.sha256(), baseline.sourceMetadata(), snapshot -> {
                published.add(snapshot.sha256());
                firstPublish.countDown();
            });

            awaitLatch(initialCheckDone);
            watchService.awaitTake();
            assertEquals(0, fileReads.get());

            final FakeWatchKey key = watchService.keyFor(allocation.validatedDirectory());
            final Path target = Path.of(allocation.fileName());

            // Burst event 1 at t = 0.
            Files.writeString(allocation.validatedPath(), "second-draft");
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_MODIFY, target));
            watchService.awaitTimedPoll();

            // Burst event 2 at t = 400ms (before 750ms quiet window) extends deadline to 1150ms.
            clock.set(Duration.ofMillis(400).toNanos());
            Files.writeString(allocation.validatedPath(), "second-final-settled");
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_MODIFY, target));
            watchService.awaitTimedPoll();
            assertEquals(List.of(), published, "burst write inside quiet window must not publish early");

            // At t = 800ms (< 1150ms), quiet window has NOT expired yet.
            clock.set(Duration.ofMillis(800).toNanos());
            watchService.resetTimedPollLatch();
            watchService.expirePollTimeout();
            watchService.awaitTimedPoll();
            assertEquals(List.of(), published, "remaining quiet window must still be respected");

            // At t = 1150ms, quiet window expires -> publishes exactly once.
            clock.set(Duration.ofMillis(1150).toNanos());
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(firstPublish);
            watchService.awaitTake();
            assertEquals(1, published.size());
            assertEquals(PsdStableSnapshot.digestOf(allocation), published.get(0));
            assertEquals(1, fileReads.get(), "exactly one SHA-256 read for the settled save");

            // Re-save identical bytes with a newer mtime -> hashes once, sees same digest, never replays.
            final FileTime bumped = FileTime.from(Files.getLastModifiedTime(allocation.validatedPath())
                    .toInstant()
                    .plusSeconds(10));
            Files.setLastModifiedTime(allocation.validatedPath(), bumped);
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_MODIFY, target));
            watchService.awaitTimedPoll();
            clock.addAndGet(QUIET_NANOS);
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(identicalTouchChecked);
            watchService.awaitTake();
            assertEquals(1, published.size(), "identical content must never replay");
            assertEquals(2, fileReads.get());

            // Another notification with unchanged metadata -> metadata gate skips SHA-256 completely.
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_MODIFY, target));
            watchService.awaitTimedPoll();
            clock.addAndGet(QUIET_NANOS);
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(unchangedMetaChecked);
            watchService.awaitTake();
            assertEquals(1, published.size());
            assertEquals(2, fileReads.get(), "unchanged metadata after identical re-save must skip SHA-256");
        }
    }

    @Test
    void stagingRevisionFilesInSameDirectoryDoesNotTriggerAdditionalHashing() throws Exception {
        final PsdTemporaryFile allocation = allocation("first");
        final PsdStableSnapshot.Snapshot baseline = PsdStableSnapshot.capture(allocation);
        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(0L);
        final AtomicInteger digestChecks = new AtomicInteger();
        final CountDownLatch initialCheckDone = new CountDownLatch(1);
        final List<String> published = new CopyOnWriteArrayList<>();

        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                (alloc, lastVerified) -> {
                    digestChecks.incrementAndGet();
                    try {
                        return PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified);
                    } finally {
                        initialCheckDone.countDown();
                    }
                })) {
            hub.register(allocation, baseline.sha256(), baseline.sourceMetadata(), s -> published.add(s.sha256()));
            awaitLatch(initialCheckDone);
            watchService.awaitTake();
            assertEquals(1, digestChecks.get());

            final FakeWatchKey key = watchService.keyFor(allocation.validatedDirectory());
            watchService.resetTakeLatch();
            watchService.emit(
                    key,
                    event(StandardWatchEventKinds.ENTRY_CREATE, Path.of("revision-123456.psd")),
                    event(StandardWatchEventKinds.ENTRY_MODIFY, Path.of("revision-123456.psd")),
                    event(StandardWatchEventKinds.ENTRY_MODIFY, Path.of("editor-temp.tmp")));
            watchService.awaitTake();

            assertEquals(0, watchService.pollWithTimeoutCalls.get(), "staging files must not arm quiet window");
            assertEquals(1, digestChecks.get(), "staging revision-*.psd files must trigger zero extra checks");
            assertEquals(List.of(), published);
        }
    }

    @Test
    void atomicRenameSaveAndOverflowPublishNewestStableRevision() throws Exception {
        final PsdTemporaryFile allocation = allocation("first");
        final PsdStableSnapshot.Snapshot baseline = PsdStableSnapshot.capture(allocation);
        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(0L);
        final CountDownLatch initialCheckDone = new CountDownLatch(1);
        final CountDownLatch atomicPublished = new CountDownLatch(1);
        final CountDownLatch overflowPublished = new CountDownLatch(2);
        final List<String> published = new CopyOnWriteArrayList<>();

        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                (alloc, lastVerified) -> {
                    try {
                        return PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified);
                    } finally {
                        initialCheckDone.countDown();
                    }
                })) {
            hub.register(allocation, baseline.sha256(), baseline.sourceMetadata(), snapshot -> {
                published.add(snapshot.sha256());
                atomicPublished.countDown();
                overflowPublished.countDown();
            });
            awaitLatch(initialCheckDone);
            watchService.awaitTake();

            final FakeWatchKey key = watchService.keyFor(allocation.validatedDirectory());
            final Path live = allocation.validatedPath();

            // Atomic save via temporary file rename.
            final Path temp = Files.writeString(root.resolve("atomic-temp.psd"), "atomic-v2");
            Files.move(temp, live, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_CREATE, Path.of(allocation.fileName())));
            watchService.awaitTimedPoll();
            clock.addAndGet(QUIET_NANOS);
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(atomicPublished);
            watchService.awaitTake();
            final String atomicDigest = PsdStableSnapshot.digestOf(allocation);
            assertEquals(List.of(atomicDigest), published);

            // OVERFLOW event with updated file.
            final Path temp2 = Files.writeString(root.resolve("overflow-temp.psd"), "overflow-v3");
            Files.move(temp2, live, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            watchService.resetTimedPollLatch();
            watchService.emit(key, overflowEvent());
            watchService.awaitTimedPoll();
            clock.addAndGet(QUIET_NANOS);
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(overflowPublished);
            watchService.awaitTake();
            assertEquals(List.of(atomicDigest, PsdStableSnapshot.digestOf(allocation)), published);
        }
    }

    @Test
    void concurrentSavesAcrossHandlesDoNotStarveWhenOneHandleHashesLargeFile() throws Exception {
        final PsdTemporaryFile largeAllocation = allocation("large-v1");
        final PsdTemporaryFile smallAllocation = allocation("small-v1");
        final PsdStableSnapshot.Snapshot largeBaseline = PsdStableSnapshot.capture(largeAllocation);
        final PsdStableSnapshot.Snapshot smallBaseline = PsdStableSnapshot.capture(smallAllocation);

        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(0L);
        final CountDownLatch initialChecks = new CountDownLatch(2);
        final CountDownLatch largeHashStarted = new CountDownLatch(1);
        final CountDownLatch releaseLargeHash = new CountDownLatch(1);
        final CountDownLatch smallPublished = new CountDownLatch(1);
        final CountDownLatch largePublished = new CountDownLatch(1);
        final List<String> smallResults = new CopyOnWriteArrayList<>();
        final List<String> largeResults = new CopyOnWriteArrayList<>();

        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                pool,
                true,
                (alloc, lastVerified) -> {
                    final Optional<PsdStableSnapshot.Snapshot> result =
                            PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified);
                    if (result.isEmpty()) {
                        initialChecks.countDown();
                        return result;
                    }
                    if (alloc == largeAllocation) {
                        largeHashStarted.countDown();
                        awaitLatchUnchecked(releaseLargeHash);
                    }
                    return result;
                })) {
            hub.register(largeAllocation, largeBaseline.sha256(), largeBaseline.sourceMetadata(), snapshot -> {
                largeResults.add(snapshot.sha256());
                largePublished.countDown();
            });
            hub.register(smallAllocation, smallBaseline.sha256(), smallBaseline.sourceMetadata(), snapshot -> {
                smallResults.add(snapshot.sha256());
                smallPublished.countDown();
            });
            awaitLatch(initialChecks);
            watchService.awaitTake();

            final FakeWatchKey largeKey = watchService.keyFor(largeAllocation.validatedDirectory());
            final FakeWatchKey smallKey = watchService.keyFor(smallAllocation.validatedDirectory());

            // Start hashing the large PSD and pause mid-hash.
            Files.writeString(largeAllocation.validatedPath(), "large-v2-slow-hash");
            watchService.resetTimedPollLatch();
            watchService.emit(
                    largeKey, event(StandardWatchEventKinds.ENTRY_MODIFY, Path.of(largeAllocation.fileName())));
            watchService.awaitTimedPoll();
            clock.addAndGet(QUIET_NANOS);
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(largeHashStarted);
            watchService.awaitTake();

            // While largeHandle is STILL blocked inside hashing, save smallHandle: it must complete!
            Files.writeString(smallAllocation.validatedPath(), "small-v2-fast");
            watchService.resetTimedPollLatch();
            watchService.emit(
                    smallKey, event(StandardWatchEventKinds.ENTRY_MODIFY, Path.of(smallAllocation.fileName())));
            watchService.awaitTimedPoll();
            clock.addAndGet(QUIET_NANOS);
            watchService.expirePollTimeout();
            awaitLatch(smallPublished);
            assertEquals(1, smallResults.size(), "small handle must publish while large handle is hashing");
            assertEquals(0, largeResults.size(), "large handle is still blocked in hashing");

            // Release the large hash and confirm it also publishes cleanly.
            releaseLargeHash.countDown();
            awaitLatch(largePublished);
            assertEquals(1, largeResults.size());
        } finally {
            releaseLargeHash.countDown();
        }
    }

    @Test
    void preRegistrationSaveIsCaughtByImmediateMetadataCheck() throws Exception {
        final PsdTemporaryFile allocation = allocation("before-registration-v1");
        final PsdStableSnapshot.Snapshot baseline = PsdStableSnapshot.capture(allocation);
        // Advance size and mtime past coarse ext4/NTFS ticks so metadata check observes the pre-registration write.
        Files.writeString(allocation.validatedPath(), "before-registration-v2-updated");
        Files.setLastModifiedTime(
                allocation.validatedPath(),
                FileTime.fromMillis(baseline.sourceMetadata().lastModifiedTime().toMillis() + MTIME_ADVANCE_MILLIS));

        final FakeWatchService watchService = new FakeWatchService();
        final CountDownLatch publishedLatch = new CountDownLatch(1);
        final List<String> published = new CopyOnWriteArrayList<>();

        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                () -> 0L,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                PsdStableSnapshot::captureIfMetadataChanged)) {
            hub.register(allocation, baseline.sha256(), baseline.sourceMetadata(), snapshot -> {
                published.add(snapshot.sha256());
                publishedLatch.countDown();
            });
            awaitLatch(publishedLatch);
            assertEquals(List.of(PsdStableSnapshot.digestOf(allocation)), published);
        }
    }

    @Test
    void missingFileAndPublisherFailureAreIsolatedAndRecoveryPublishes() throws Exception {
        final PsdTemporaryFile allocation = allocation("first");
        final PsdStableSnapshot.Snapshot baseline = PsdStableSnapshot.capture(allocation);
        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(0L);
        final AtomicBoolean failPublisher = new AtomicBoolean(true);
        final CountDownLatch initialCheckDone = new CountDownLatch(1);
        final CountDownLatch missingChecked = new CountDownLatch(1);
        final CountDownLatch failedPublishAttempted = new CountDownLatch(1);
        final CountDownLatch recoveredPublished = new CountDownLatch(1);
        final AtomicInteger checkCounter = new AtomicInteger();
        final List<String> published = new CopyOnWriteArrayList<>();

        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                (alloc, lastVerified) -> {
                    final int call = checkCounter.incrementAndGet();
                    try {
                        return PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified);
                    } finally {
                        if (call == 1) initialCheckDone.countDown();
                        if (call == 2) missingChecked.countDown();
                    }
                })) {
            hub.register(allocation, baseline.sha256(), baseline.sourceMetadata(), snapshot -> {
                if (failPublisher.get()) {
                    failedPublishAttempted.countDown();
                    throw new IOException("transient publish rejection");
                }
                published.add(snapshot.sha256());
                recoveredPublished.countDown();
            });
            awaitLatch(initialCheckDone);
            watchService.awaitTake();

            final FakeWatchKey key = watchService.keyFor(allocation.validatedDirectory());
            final Path live = allocation.validatedPath();
            final Path target = Path.of(allocation.fileName());

            // Missing file does not crash or publish (triggers bounded transient-I/O retry poll).
            Files.delete(live);
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_MODIFY, target));
            watchService.awaitTimedPoll();
            clock.addAndGet(QUIET_NANOS);
            watchService.resetTimedPollLatch();
            watchService.expirePollTimeout();
            awaitLatch(missingChecked);
            watchService.awaitTimedPoll();
            assertEquals(List.of(), published);

            // Recreate file; first publish attempt fails -> leaves state unconfirmed.
            Files.writeString(live, "recovered-content");
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_CREATE, target));
            watchService.awaitTimedPoll();
            clock.addAndGet(QUIET_NANOS);
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(failedPublishAttempted);
            watchService.awaitTake();
            assertEquals(List.of(), published);

            // Once publisher recovers, the next event publishes the same content.
            failPublisher.set(false);
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_MODIFY, target));
            watchService.awaitTimedPoll();
            clock.addAndGet(QUIET_NANOS);
            watchService.expirePollTimeout();
            awaitLatch(recoveredPublished);
            assertEquals(List.of(PsdStableSnapshot.digestOf(allocation)), published);
        }
    }

    @Test
    void unregisterAndCloseCancelWatchKeysStopAdmissionAndDeleteNothing() throws Exception {
        final PsdTemporaryFile first = allocation("first-doc");
        final PsdTemporaryFile second = allocation("second-doc");
        final PsdStableSnapshot.Snapshot firstBase = PsdStableSnapshot.capture(first);
        final PsdStableSnapshot.Snapshot secondBase = PsdStableSnapshot.capture(second);
        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(0L);
        final List<String> published = new CopyOnWriteArrayList<>();

        final PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                PsdStableSnapshot::captureIfMetadataChanged);
        final PsdWatchHub.WatchRegistration firstReg =
                hub.register(first, firstBase.sha256(), firstBase.sourceMetadata(), s -> published.add(s.sha256()));
        hub.register(second, secondBase.sha256(), secondBase.sourceMetadata(), s -> published.add(s.sha256()));
        watchService.awaitTake();

        final FakeWatchKey firstKey = watchService.keyFor(first.validatedDirectory());
        final FakeWatchKey secondKey = watchService.keyFor(second.validatedDirectory());

        firstReg.close();
        assertTrue(firstKey.isCancelled(), "stopping one handle must cancel its WatchKey");
        assertFalse(secondKey.isCancelled(), "other handles must remain watched");

        hub.close();
        assertTrue(secondKey.isCancelled(), "closing hub must cancel all remaining WatchKeys");
        assertTrue(watchService.isClosed(), "closing hub must close the shared WatchService");
        assertTrue(Files.exists(first.validatedPath()), "unregister must never delete temporary PSD");
        assertTrue(Files.exists(second.validatedPath()), "hub close must never delete temporary PSD");
        assertEquals(List.of(), published);
    }

    @Test
    void transientIoLockRetriesWithBoundedBackoffWithoutAnotherOsEvent() throws Exception {
        final PsdTemporaryFile allocation = allocation("first");
        final PsdStableSnapshot.Snapshot baseline = PsdStableSnapshot.capture(allocation);
        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(0L);
        final AtomicInteger checkAttempts = new AtomicInteger();
        final CountDownLatch initialCheckDone = new CountDownLatch(1);
        final CountDownLatch firstFailureObserved = new CountDownLatch(1);
        final CountDownLatch secondFailureObserved = new CountDownLatch(1);
        final CountDownLatch recoveredPublish = new CountDownLatch(1);
        final List<String> published = new CopyOnWriteArrayList<>();

        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                (alloc, lastVerified) -> {
                    final int attempt = checkAttempts.incrementAndGet();
                    if (attempt == 1) {
                        try {
                            return PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified);
                        } finally {
                            initialCheckDone.countDown();
                        }
                    }
                    if (attempt == 2) {
                        firstFailureObserved.countDown();
                        throw new IOException("simulated Windows sharing violation");
                    }
                    if (attempt == 3) {
                        secondFailureObserved.countDown();
                        throw new IOException("simulated Windows sharing violation 2");
                    }
                    return PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified);
                })) {
            hub.register(allocation, baseline.sha256(), baseline.sourceMetadata(), snapshot -> {
                published.add(snapshot.sha256());
                recoveredPublish.countDown();
            });
            awaitLatch(initialCheckDone);
            watchService.awaitTake();

            final FakeWatchKey key = watchService.keyFor(allocation.validatedDirectory());
            Files.writeString(allocation.validatedPath(), "locked-then-released");
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_MODIFY, Path.of(allocation.fileName())));
            watchService.awaitTimedPoll();

            // Quiet window expires -> attempt 2 throws IOException and schedules 500ms retry backoff.
            clock.addAndGet(QUIET_NANOS);
            watchService.resetTimedPollLatch();
            watchService.expirePollTimeout();
            awaitLatch(firstFailureObserved);
            watchService.awaitTimedPoll();
            assertEquals(List.of(), published);

            // First retry backoff (500ms) expires -> attempt 3 throws IOException and schedules 1000ms retry.
            clock.addAndGet(PsdWatchHub.retryBackoffNanos(0));
            watchService.resetTimedPollLatch();
            watchService.expirePollTimeout();
            awaitLatch(secondFailureObserved);
            watchService.awaitTimedPoll();
            assertEquals(List.of(), published);

            // Second retry backoff (1000ms) expires -> attempt 4 succeeds and returns to idle take().
            clock.addAndGet(PsdWatchHub.retryBackoffNanos(1));
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(recoveredPublish);
            watchService.awaitTake();
            assertEquals(List.of(PsdStableSnapshot.digestOf(allocation)), published);
        }
    }

    @Test
    void persistentIoFailureStopsAfterBoundedRetryCapAndReturnsToIdleTake() throws Exception {
        final PsdTemporaryFile allocation = allocation("first");
        final PsdStableSnapshot.Snapshot baseline = PsdStableSnapshot.capture(allocation);
        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(0L);
        final AtomicInteger checkAttempts = new AtomicInteger();
        final CountDownLatch initialCheckDone = new CountDownLatch(1);
        final CountDownLatch allFailuresDone = new CountDownLatch(1 + PsdWatchHub.MAX_TRANSIENT_IO_RETRIES);
        final List<String> published = new CopyOnWriteArrayList<>();

        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                (alloc, lastVerified) -> {
                    final int attempt = checkAttempts.incrementAndGet();
                    if (attempt == 1) {
                        try {
                            return PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified);
                        } finally {
                            initialCheckDone.countDown();
                        }
                    }
                    allFailuresDone.countDown();
                    throw new IOException("persistent unreadable file");
                })) {
            hub.register(
                    allocation,
                    baseline.sha256(),
                    baseline.sourceMetadata(),
                    snapshot -> published.add(snapshot.sha256()));
            awaitLatch(initialCheckDone);
            watchService.awaitTake();

            final FakeWatchKey key = watchService.keyFor(allocation.validatedDirectory());
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_MODIFY, Path.of(allocation.fileName())));
            watchService.awaitTimedPoll();

            // Quiet window triggers initial failed check + MAX_TRANSIENT_IO_RETRIES bounded retries.
            clock.addAndGet(QUIET_NANOS);
            for (int retry = 0; retry < PsdWatchHub.MAX_TRANSIENT_IO_RETRIES; retry++) {
                watchService.resetTimedPollLatch();
                watchService.expirePollTimeout();
                watchService.awaitTimedPoll();
                clock.addAndGet(PsdWatchHub.retryBackoffNanos(retry));
            }
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(allFailuresDone);
            watchService.awaitTake();
            assertEquals(1 + 1 + PsdWatchHub.MAX_TRANSIENT_IO_RETRIES, checkAttempts.get());
            assertEquals(List.of(), published);
        }
    }

    @Test
    void concurrentModificationDuringSinglePassCaptureRetriesAndPublishesOnceStable() throws Exception {
        final PsdTemporaryFile allocation = allocation("first");
        final PsdStableSnapshot.Snapshot baseline = PsdStableSnapshot.capture(allocation);
        final FakeWatchService watchService = new FakeWatchService();
        final AtomicLong clock = new AtomicLong(0L);
        final AtomicInteger checkAttempts = new AtomicInteger();
        final CountDownLatch initialCheckDone = new CountDownLatch(1);
        final CountDownLatch raceTriggered = new CountDownLatch(1);
        final CountDownLatch recoveredPublish = new CountDownLatch(1);
        final List<String> published = new CopyOnWriteArrayList<>();

        try (PsdWatchHub hub = new PsdWatchHub(
                "test.plugin",
                dir -> watchService,
                (dir, ws) -> watchService.register(dir),
                clock::get,
                PsdWatchHub.DEFAULT_QUIET_WINDOW,
                Executors.newFixedThreadPool(2),
                true,
                (alloc, lastVerified) -> {
                    final int attempt = checkAttempts.incrementAndGet();
                    if (attempt == 1) {
                        try {
                            return PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified);
                        } finally {
                            initialCheckDone.countDown();
                        }
                    }
                    if (attempt == 2) {
                        return PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified, () -> {
                            try {
                                Files.writeString(alloc.validatedPath(), "mutated-mid-capture-final-bytes");
                            } catch (IOException e) {
                                throw new java.io.UncheckedIOException(e);
                            } finally {
                                raceTriggered.countDown();
                            }
                        });
                    }
                    return PsdStableSnapshot.captureIfMetadataChanged(alloc, lastVerified);
                })) {
            hub.register(allocation, baseline.sha256(), baseline.sourceMetadata(), snapshot -> {
                published.add(snapshot.sha256());
                recoveredPublish.countDown();
            });
            awaitLatch(initialCheckDone);
            watchService.awaitTake();

            final FakeWatchKey key = watchService.keyFor(allocation.validatedDirectory());
            Files.writeString(allocation.validatedPath(), "save-in-progress");
            watchService.resetTimedPollLatch();
            watchService.emit(key, event(StandardWatchEventKinds.ENTRY_MODIFY, Path.of(allocation.fileName())));
            watchService.awaitTimedPoll();

            // Attempt 2 observes mid-capture concurrent mutation -> requireSame throws IOException and retries.
            clock.addAndGet(QUIET_NANOS);
            watchService.resetTimedPollLatch();
            watchService.expirePollTimeout();
            awaitLatch(raceTriggered);
            watchService.awaitTimedPoll();
            assertEquals(List.of(), published, "half-written snapshot must never be published");

            // Backoff retry (attempt 3) sees stable file and publishes exactly once.
            clock.addAndGet(PsdWatchHub.retryBackoffNanos(0));
            watchService.resetTakeLatch();
            watchService.expirePollTimeout();
            awaitLatch(recoveredPublish);
            watchService.awaitTake();
            assertEquals(List.of(PsdStableSnapshot.digestOf(allocation)), published);
        }
    }

    private PsdTemporaryFile allocation(final String content) throws IOException {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        Files.writeString(allocation.validatedPath(), content);
        return allocation;
    }

    private static WatchEvent<Path> event(final WatchEvent.Kind<Path> kind, final Path context) {
        return new WatchEvent<>() {
            @Override
            public Kind<Path> kind() {
                return kind;
            }

            @Override
            public int count() {
                return 1;
            }

            @Override
            public Path context() {
                return context;
            }
        };
    }

    private static WatchEvent<Object> overflowEvent() {
        return new WatchEvent<>() {
            @Override
            public Kind<Object> kind() {
                return StandardWatchEventKinds.OVERFLOW;
            }

            @Override
            public int count() {
                return 1;
            }

            @Override
            public Object context() {
                return null;
            }
        };
    }

    private static void awaitLatch(final CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(3, TimeUnit.SECONDS), "timed out waiting for test latch");
    }

    private static void awaitLatchUnchecked(final CountDownLatch latch) {
        try {
            if (!latch.await(3, TimeUnit.SECONDS)) {
                throw new AssertionError("timed out waiting for test latch");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted waiting for test latch", interrupted);
        }
    }

    /** Deterministic fake WatchService backed by a signal queue; never uses wall-clock waits. */
    private static final class FakeWatchService implements WatchService {
        private static final Object CLOSED_SIGNAL = new Object();
        private static final Object TIMEOUT_SIGNAL = new Object();

        private final BlockingQueue<Object> queue = new LinkedBlockingQueue<>();
        private final Map<Path, FakeWatchKey> keysByDir = new ConcurrentHashMap<>();
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final AtomicInteger takeCalls = new AtomicInteger();
        private final AtomicInteger pollWithTimeoutCalls = new AtomicInteger();
        private volatile CountDownLatch takeLatch = new CountDownLatch(1);
        private volatile CountDownLatch timedPollLatch = new CountDownLatch(1);

        FakeWatchKey register(final Path directory) {
            final FakeWatchKey key = new FakeWatchKey(directory);
            keysByDir.put(directory, key);
            return key;
        }

        FakeWatchKey keyFor(final Path directory) {
            final FakeWatchKey key = keysByDir.get(directory);
            if (key == null) {
                throw new AssertionError("no registered WatchKey for " + directory);
            }
            return key;
        }

        void emit(final FakeWatchKey key, final WatchEvent<?>... events) {
            key.addEvents(events);
            queue.offer(key);
        }

        void expirePollTimeout() {
            queue.offer(TIMEOUT_SIGNAL);
        }

        void resetTakeLatch() {
            takeLatch = new CountDownLatch(1);
        }

        void resetTimedPollLatch() {
            timedPollLatch = new CountDownLatch(1);
        }

        void awaitTake() throws InterruptedException {
            assertTrue(takeLatch.await(3, TimeUnit.SECONDS), "watch thread did not block in take()");
        }

        void awaitTimedPoll() throws InterruptedException {
            assertTrue(timedPollLatch.await(3, TimeUnit.SECONDS), "watch thread did not enter poll(timeout)");
        }

        boolean isClosed() {
            return closed.get();
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                queue.offer(CLOSED_SIGNAL);
            }
        }

        @Override
        public WatchKey poll() {
            if (closed.get()) {
                throw new ClosedWatchServiceException();
            }
            final Object head = queue.peek();
            if (head instanceof WatchKey) {
                return (WatchKey) queue.poll();
            }
            return null;
        }

        @Override
        public WatchKey poll(final long timeout, final TimeUnit unit) throws InterruptedException {
            if (closed.get()) {
                throw new ClosedWatchServiceException();
            }
            pollWithTimeoutCalls.incrementAndGet();
            timedPollLatch.countDown();
            final Object next = queue.take();
            if (next == CLOSED_SIGNAL) {
                throw new ClosedWatchServiceException();
            }
            if (next == TIMEOUT_SIGNAL) {
                return null;
            }
            return (WatchKey) next;
        }

        @Override
        public WatchKey take() throws InterruptedException {
            if (closed.get()) {
                throw new ClosedWatchServiceException();
            }
            takeCalls.incrementAndGet();
            takeLatch.countDown();
            while (true) {
                final Object next = queue.take();
                if (next == CLOSED_SIGNAL) {
                    throw new ClosedWatchServiceException();
                }
                if (next == TIMEOUT_SIGNAL) {
                    continue;
                }
                return (WatchKey) next;
            }
        }
    }

    private static final class FakeWatchKey implements WatchKey {
        private final Path directory;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final List<WatchEvent<?>> pendingEvents = new ArrayList<>();

        private FakeWatchKey(final Path directory) {
            this.directory = directory;
        }

        synchronized void addEvents(final WatchEvent<?>... events) {
            for (final WatchEvent<?> event : events) {
                pendingEvents.add(event);
            }
        }

        boolean isCancelled() {
            return cancelled.get();
        }

        @Override
        public boolean isValid() {
            return !cancelled.get();
        }

        @Override
        public synchronized List<WatchEvent<?>> pollEvents() {
            final List<WatchEvent<?>> copy = new ArrayList<>(pendingEvents);
            pendingEvents.clear();
            return copy;
        }

        @Override
        public boolean reset() {
            return !cancelled.get();
        }

        @Override
        public void cancel() {
            cancelled.set(true);
        }

        @Override
        public Watchable watchable() {
            return directory;
        }
    }
}
