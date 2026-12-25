package dev.turboism.ui.appearance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.appearance.AppearanceApplyResult;
import dev.turboism.sdk.appearance.AppearanceBase;
import dev.turboism.sdk.appearance.AppearanceChangedEvent;
import dev.turboism.sdk.appearance.AppearancePalette;
import dev.turboism.sdk.appearance.AppearanceRequest;
import dev.turboism.sdk.appearance.AppearanceRestoreResult;
import dev.turboism.sdk.appearance.AppearanceStatus;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class AppearanceCoordinatorTest {

    @Test
    void availabilityFollowsTheHostProviderAndClose() {
        final AppearanceCoordinator detached = new AppearanceCoordinator(new UnavailableAppearanceHostProvider());
        assertFalse(detached.isAvailable(), "a coordinator over the fail-closed provider reports unavailable");

        final AppearanceCoordinator coordinator = new AppearanceCoordinator(new RecordingProvider());
        assertTrue(coordinator.isAvailable());
        coordinator.close();
        assertFalse(coordinator.isAvailable(), "a closed coordinator must report unavailable");
    }

    @Test
    void appliesPublishesOnceAndRestoresOwnedBaseline() {
        RecordingProvider provider = new RecordingProvider();
        RuntimeScheduler scheduler = scheduler();
        RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        RuntimeEventBroker.Owner observer = broker.admit("plugin.observer");
        List<AppearanceChangedEvent> events = new java.util.concurrent.CopyOnWriteArrayList<>();
        broker.subscribe(observer.key(), AppearanceChangedEvent.class, events::add);
        observer.activate();
        AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
        coordinator.attachEventBroker(broker);
        AppearanceRequest request = request("theme.one", 0);

        AppearanceApplyResult applied = coordinator.apply("plugin.one", 1, request);
        AppearanceRestoreResult restored = coordinator.restore("plugin.one", 1);

        assertEquals(AppearanceApplyResult.Outcome.APPLIED, applied.outcome());
        assertEquals(AppearanceRestoreResult.Outcome.RESTORED, restored.outcome());
        assertEquals(1, provider.captureCount);
        assertEquals(1, provider.restoreCount);
        awaitSize(events, 2);
        scheduler.shutdown();
    }

    @Test
    void successfulApplyPublishesBeforeOnAndAfterInOrder() {
        RecordingProvider provider = new RecordingProvider();
        RuntimeScheduler scheduler = scheduler();
        RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        RuntimeEventBroker.Owner observer = broker.admit("plugin.phase-observer");
        List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
        broker.subscribe(
                observer.key(),
                AppearanceChangedEvent.Before.class,
                event -> phases.add("before:" + event.target().base()));
        broker.subscribe(
                observer.key(),
                AppearanceChangedEvent.On.class,
                event -> phases.add("on:" + event.current().base()));
        broker.subscribe(
                observer.key(),
                AppearanceChangedEvent.After.class,
                event -> phases.add("after:" + event.change().current().base()));
        observer.activate();
        AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
        coordinator.attachEventBroker(broker);

        coordinator.apply("plugin.one", 1, request("theme.one", 0));

        awaitSize(phases, 3);
        assertEquals(List.of("before:DARK", "on:DARK", "after:DARK"), phases);
        scheduler.shutdown();
    }

    @Test
    void familySubscriptionReceivesOnlyThreePhasesAndSkipsOuterRecordWithoutExactObserver() {
        RecordingProvider provider = new RecordingProvider();
        RuntimeScheduler scheduler = scheduler();
        RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        RuntimeEventBroker.Owner observer = broker.admit("plugin.appearance-family");
        List<String> familyPhases = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<Class<?>> allPublished = new java.util.concurrent.CopyOnWriteArrayList<>();
        broker.subscribe(observer.key(), AppearanceChangedEvent.Family.class, event -> {
            if (event instanceof AppearanceChangedEvent.Before) {
                familyPhases.add("before");
            } else if (event instanceof AppearanceChangedEvent.On) {
                familyPhases.add("on");
            } else if (event instanceof AppearanceChangedEvent.After) {
                familyPhases.add("after");
            }
        });
        broker.subscribe(
                observer.key(),
                dev.turboism.sdk.event.TurboismEvent.class,
                event -> allPublished.add(event.getClass()));
        observer.activate();
        AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
        coordinator.attachEventBroker(broker);

        coordinator.apply("plugin.one", 1, request("theme.one", 0));

        awaitSize(familyPhases, 3);
        awaitSize(allPublished, 3);
        observer.beginClosing();
        assertTrue(observer.awaitQuiescence(java.time.Duration.ofSeconds(1)));
        assertEquals(List.of("before", "on", "after"), familyPhases);
        assertEquals(
                List.of(
                        AppearanceChangedEvent.Before.class,
                        AppearanceChangedEvent.On.class,
                        AppearanceChangedEvent.After.class),
                allPublished);
        scheduler.shutdown();
    }

    @Test
    void noChangeApplyPublishesAPairedFailureAfterWithoutOnOrLegacyChange() {
        final RecordingProvider provider = new RecordingProvider();
        provider.applyOutcome = AppearanceHostProvider.ApplyOutcome.NO_CHANGE;
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final PhaseRecorder recorder = attachRecorder(broker, "plugin.no-change-observer");
            final AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
            coordinator.attachEventBroker(broker);

            assertEquals(
                    AppearanceApplyResult.Outcome.NO_CHANGE,
                    coordinator.apply("plugin.one", 1, request("theme.one", 0)).outcome());
            recorder.awaitIdle();

            assertEquals(List.of("before", "after:false"), recorder.phases);
            assertEquals(List.of(), recorder.changes, "a settled no-change attempt reported no effective change");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void failedApplyRollsBackAndPublishesAPairedFailureAfter() {
        final RecordingProvider provider = new RecordingProvider();
        provider.failApply = true;
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final PhaseRecorder recorder = attachRecorder(broker, "plugin.failed-apply-observer");
            final AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
            coordinator.attachEventBroker(broker);

            assertEquals(
                    AppearanceApplyResult.Outcome.FAILED_RESTORED,
                    coordinator.apply("plugin.one", 1, request("broken", 0)).outcome());
            recorder.awaitIdle();

            assertEquals(List.of("before", "after:false"), recorder.phases);
            assertEquals(List.of(), recorder.changes, "a rolled-back apply reported no effective change");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void unchangedRestorePublishesAPairedFailureAfter() {
        final RecordingProvider provider = new RecordingProvider();
        provider.restoreIsNoOp = true;
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final PhaseRecorder recorder = attachRecorder(broker, "plugin.unchanged-restore-observer");
            final AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
            coordinator.attachEventBroker(broker);
            coordinator.apply("plugin.one", 1, request("theme.one", 0));
            recorder.awaitIdle();
            recorder.phases.clear();
            recorder.changes.clear();

            assertEquals(
                    AppearanceRestoreResult.Outcome.RESTORED,
                    coordinator.restore("plugin.one", 1).outcome());
            recorder.awaitIdle();

            assertEquals(List.of("before", "after:false"), recorder.phases);
            assertEquals(List.of(), recorder.changes, "an unchanged restore reported no effective change");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void failedRestorePublishesAPairedFailureAfter() {
        final RecordingProvider provider = new RecordingProvider();
        provider.failRestore = true;
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final PhaseRecorder recorder = attachRecorder(broker, "plugin.failed-restore-observer");
            final AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
            coordinator.attachEventBroker(broker);
            assertEquals(
                    AppearanceApplyResult.Outcome.APPLIED,
                    coordinator.apply("plugin.one", 1, request("theme.one", 0)).outcome());
            recorder.awaitIdle();
            recorder.phases.clear();
            recorder.changes.clear();

            assertEquals(
                    AppearanceRestoreResult.Outcome.FAILED_RESTORE,
                    coordinator.restore("plugin.one", 1).outcome());
            recorder.awaitIdle();

            assertEquals(List.of("before", "after:false"), recorder.phases);
            assertEquals(List.of(), recorder.changes, "a failed restore reported no effective change");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void rejectedAndUnavailableApplyPublishNoPhaseAtAll() {
        final RuntimeScheduler scheduler = scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final PhaseRecorder recorder = attachRecorder(broker, "plugin.rejected-unavailable-observer");
            final AppearanceCoordinator rejected = new AppearanceCoordinator(new RecordingProvider());
            rejected.attachEventBroker(broker);
            final AppearanceCoordinator unavailable =
                    new AppearanceCoordinator(new UnavailableAppearanceHostProvider());
            unavailable.attachEventBroker(broker);

            assertEquals(
                    AppearanceApplyResult.Outcome.REJECTED,
                    rejected.apply("plugin.one", 1, request("stale", 5)).outcome());
            assertEquals(
                    AppearanceApplyResult.Outcome.UNAVAILABLE,
                    unavailable.apply("plugin.one", 1, request("theme", 0)).outcome());
            recorder.awaitIdle();

            assertEquals(List.of(), recorder.phases, "an attempt that never announced Before settles silently");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void rejectedApplyPublishesNoPhase() {
        RecordingProvider provider = new RecordingProvider();
        RuntimeScheduler scheduler = scheduler();
        RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        RuntimeEventBroker.Owner observer = broker.admit("plugin.rejected-observer");
        List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
        broker.subscribe(observer.key(), AppearanceChangedEvent.Before.class, event -> phases.add("before"));
        observer.activate();
        AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
        coordinator.attachEventBroker(broker);

        assertEquals(
                AppearanceApplyResult.Outcome.REJECTED,
                coordinator.apply("plugin.one", 1, request("stale", 5)).outcome());
        assertEquals(List.of(), phases, "a rejected apply never announced a transition");
        scheduler.shutdown();
    }

    @Test
    void rejectsRevisionAndForeignOwnerBeforeProviderMutation() {
        RecordingProvider provider = new RecordingProvider();
        AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);

        assertEquals(
                AppearanceApplyResult.Outcome.REJECTED,
                coordinator.apply("plugin.one", 1, request("stale", 3)).outcome());
        coordinator.apply("plugin.one", 1, request("owned", 0));
        assertEquals(
                AppearanceApplyResult.Outcome.REJECTED,
                coordinator.apply("plugin.two", 1, request("foreign", 1)).outcome());
        assertEquals(1, provider.applyCount);
    }

    @Test
    void failedApplyRestoresAndReleasesOwnership() {
        RecordingProvider provider = new RecordingProvider();
        provider.failApply = true;
        AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);

        AppearanceApplyResult failed = coordinator.apply("plugin.one", 1, request("broken", 0));
        provider.failApply = false;
        AppearanceApplyResult retry = coordinator.apply("plugin.two", 1, request("working", 0));

        assertEquals(AppearanceApplyResult.Outcome.FAILED_RESTORED, failed.outcome());
        assertEquals(AppearanceApplyResult.Outcome.APPLIED, retry.outcome());
        assertEquals(1, provider.restoreCount);
    }

    @Test
    void unavailableProviderFailsClosedAndPermissionDenialPrecedesApply() {
        AppearanceCoordinator unavailable = new AppearanceCoordinator(new UnavailableAppearanceHostProvider());
        assertEquals(
                AppearanceApplyResult.Outcome.UNAVAILABLE,
                unavailable.apply("plugin", 1, request("theme", 0)).outcome());

        RecordingProvider provider = new RecordingProvider();
        AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
        RuntimeAppearanceService service = new RuntimeAppearanceService(
                "plugin",
                1,
                (permission, operation) -> {
                    throw new dev.turboism.sdk.permission.CubismPermissionException("denied");
                },
                coordinator);
        assertThrows(
                dev.turboism.sdk.permission.CubismPermissionException.class, () -> service.apply(request("theme", 0)));
        assertEquals(0, provider.applyCount);
    }

    @Test
    void restoreAfterCoordinatorCloseIsIdempotentCleanup() {
        RecordingProvider provider = new RecordingProvider();
        AppearanceCoordinator coordinator = new AppearanceCoordinator(provider);
        coordinator.apply("plugin.one", 1, request("theme", 0));

        coordinator.close();
        AppearanceRestoreResult restored = coordinator.restore("plugin.one", 1);

        assertEquals(AppearanceRestoreResult.Outcome.NO_OWNED_OVERRIDE, restored.outcome());
        assertEquals(1, provider.restoreCount);
    }

    private static PhaseRecorder attachRecorder(final RuntimeEventBroker broker, final String pluginId) {
        final PhaseRecorder recorder = new PhaseRecorder(broker);
        final RuntimeEventBroker.Owner observer = broker.admit(pluginId);
        broker.subscribe(
                observer.key(), AppearanceChangedEvent.Family.class, event -> recorder.phases.add(phaseOf(event)));
        broker.subscribe(observer.key(), AppearanceChangedEvent.class, recorder.changes::add);
        observer.activate();
        return recorder;
    }

    private static String phaseOf(final AppearanceChangedEvent.Family event) {
        if (event instanceof AppearanceChangedEvent.Before) {
            return "before";
        }
        if (event instanceof AppearanceChangedEvent.On) {
            return "on";
        }
        return "after:" + ((AppearanceChangedEvent.After) event).succeeded();
    }

    /** Records the announced appearance phases and any legacy effective-change event. */
    private static final class PhaseRecorder {
        private final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final List<AppearanceChangedEvent> changes = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final RuntimeEventBroker broker;

        private PhaseRecorder(final RuntimeEventBroker broker) {
            this.broker = broker;
        }

        private void awaitIdle() {
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(1));
        }
    }

    private static AppearanceRequest request(final String id, final long revision) {
        return new AppearanceRequest(id, AppearanceBase.DARK, palette(), revision);
    }

    private static AppearancePalette palette() {
        return new AppearancePalette(
                "#88C0D0", "#2E3440", "#3B4252", "#434C5E", "#D8DEE9", "#616E88", "#5E81AC", "#ECEFF4", "#4C566A",
                "#242933");
    }

    private static final class RecordingProvider implements AppearanceHostProvider {
        private AppearanceStatus status = nativeStatus(0);
        private int captureCount;
        private int applyCount;
        private int restoreCount;
        private boolean failApply;
        private boolean failRestore;
        private boolean restoreIsNoOp;
        private AppearanceHostProvider.ApplyOutcome applyOutcome = AppearanceHostProvider.ApplyOutcome.APPLIED;

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public AppearanceStatus readStatus() {
            return status;
        }

        @Override
        public RestorePoint captureRestorePoint() {
            captureCount++;
            return new Point(status);
        }

        @Override
        public ApplyOutcome apply(final AppearanceRequest request) {
            applyCount++;
            if (failApply) throw new IllegalStateException("apply failed");
            if (applyOutcome != ApplyOutcome.APPLIED) {
                return applyOutcome;
            }
            status = new AppearanceStatus(
                    AppearanceStatus.Availability.AVAILABLE,
                    AppearanceStatus.Source.PLUGIN_OVERLAY,
                    Optional.of(request.appearanceId()),
                    request.base(),
                    status.revision() + 1,
                    Optional.empty());
            return ApplyOutcome.APPLIED;
        }

        @Override
        public void restore(final RestorePoint restorePoint) {
            restoreCount++;
            if (failRestore) throw new IllegalStateException("restore failed");
            if (!restoreIsNoOp) {
                status = ((Point) restorePoint).status;
            }
        }

        private record Point(AppearanceStatus status) implements RestorePoint {}
    }

    private static AppearanceStatus nativeStatus(final long revision) {
        return new AppearanceStatus(
                AppearanceStatus.Availability.AVAILABLE,
                AppearanceStatus.Source.NATIVE,
                Optional.of("native.dark"),
                AppearanceBase.DARK,
                revision,
                Optional.empty());
    }

    private static RuntimeScheduler scheduler() {
        return RuntimeTestKit.scheduler(Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC), 1, 8);
    }

    private static void awaitSize(final List<?> values, final int expected) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        while (values.size() < expected && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertEquals(expected, values.size());
    }
}
