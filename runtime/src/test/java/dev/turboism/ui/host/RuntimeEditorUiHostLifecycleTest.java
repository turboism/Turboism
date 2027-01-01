package dev.turboism.ui.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RuntimeEditorUiHostLifecycleTest {

    @Test
    void tracksGenerationAndIndependentFamilyReadiness() {
        RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();

        EditorUiHostSnapshot connecting = lifecycle.connecting();
        EditorUiHostSnapshot connected = lifecycle.connected(connecting.generation());
        EditorUiHostSnapshot ready =
                lifecycle.ready(connected.generation(), Set.of(EditorUiFamily.APPEARANCE, EditorUiFamily.MENU));

        assertEquals(EditorUiHostSnapshot.State.READY, ready.state());
        assertTrue(ready.isReady(EditorUiFamily.APPEARANCE));
        assertTrue(ready.isReady(EditorUiFamily.MENU));
        assertFalse(ready.isReady(EditorUiFamily.MAIN_TOOLBAR));

        EditorUiHostSnapshot degraded =
                lifecycle.markFamilyUnavailable(EditorUiFamily.APPEARANCE, "Appearance provider is unavailable.");

        assertEquals(ready.generation(), degraded.generation());
        assertFalse(degraded.isReady(EditorUiFamily.APPEARANCE));
        assertTrue(degraded.isReady(EditorUiFamily.MENU));
        assertEquals(
                Optional.of(EditorUiFamily.APPEARANCE),
                degraded.failure().orElseThrow().family());
    }

    @Test
    void replacementInvalidatesReadinessAndNewConnectionAdvancesGeneration() {
        RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();
        long firstGeneration = lifecycle.connecting().generation();
        lifecycle.ready(firstGeneration, Set.of(EditorUiFamily.MENU));

        EditorUiHostSnapshot replacing = lifecycle.replacing();
        EditorUiHostSnapshot reconnecting = lifecycle.connecting();

        assertEquals(EditorUiHostSnapshot.State.REPLACING, replacing.state());
        assertTrue(replacing.readyFamilies().isEmpty());
        assertTrue(reconnecting.generation() > firstGeneration);
        assertEquals(EditorUiHostSnapshot.State.CONNECTING, reconnecting.state());
    }

    @Test
    void subscribersReceiveCurrentTransitionsAndStopAfterClose() {
        RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();
        List<EditorUiHostSnapshot.State> states = new ArrayList<>();
        Registration registration = lifecycle.subscribe(snapshot -> states.add(snapshot.state()));

        long generation = lifecycle.connecting().generation();
        lifecycle.connected(generation);
        registration.close();
        lifecycle.ready(generation, Set.of(EditorUiFamily.DIALOG));

        assertEquals(
                List.of(
                        EditorUiHostSnapshot.State.ABSENT,
                        EditorUiHostSnapshot.State.CONNECTING,
                        EditorUiHostSnapshot.State.CONNECTED_NOT_READY),
                states);
    }

    @Test
    void closeIsIdempotentAndRejectsFurtherTransitions() {
        RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();
        lifecycle.close();
        lifecycle.close();

        assertEquals(EditorUiHostSnapshot.State.CLOSED, lifecycle.snapshot().state());
        assertThrows(IllegalStateException.class, lifecycle::connecting);
        assertThrows(IllegalStateException.class, () -> lifecycle.subscribe(ignored -> {}));
    }

    @Test
    void snapshotsRejectImpossibleReadyStates() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorUiHostSnapshot(EditorUiHostSnapshot.State.READY, 1, Set.of(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorUiHostSnapshot(
                        EditorUiHostSnapshot.State.ABSENT, 1, Set.of(EditorUiFamily.MENU), Optional.empty()));
    }

    @Test
    void absentFailedAndCloseImmediatelyWithdrawAllEditorUiCapabilities() {
        final Set<String> all13EditorUiCapabilities = Set.of(
                "cubism.editor-ui.bounding-box-overlay-button",
                "cubism.editor-ui.control-appearance.deformer-control-row",
                "cubism.editor-ui.control-appearance.deformer-label",
                "cubism.editor-ui.control-appearance.parameter-folder",
                "cubism.editor-ui.control-appearance.parameter-label",
                "cubism.editor-ui.control-appearance.part-folder",
                "cubism.editor-ui.control-appearance.part-label",
                "cubism.editor-ui.embedded-panel",
                "cubism.editor-ui.main-toolbar",
                "cubism.editor-ui.top-menu",
                "ui.canvas.hint",
                "ui.mesh-toolbar.contribute",
                "ui.status.notify");

        // 1. Transition to ABSENT withdraws all 13 capabilities immediately.
        final var absentResolver = editorUiResolver(all13EditorUiCapabilities);
        final RuntimeEditorUiHostLifecycle absentLifecycle = new RuntimeEditorUiHostLifecycle();
        final long gen1 = absentLifecycle.connecting().generation();
        absentLifecycle.bindResolver(absentResolver);
        absentLifecycle.ready(gen1, Set.of(EditorUiFamily.MENU));
        assertTrue(absentResolver.authorizes("adapter.ui.test", all13EditorUiCapabilities, Set.of("ui.probe")));

        absentLifecycle.absent();
        assertEquals(all13EditorUiCapabilities, absentResolver.disabledCapabilities());
        assertFalse(absentResolver.authorizes("adapter.ui.test", all13EditorUiCapabilities, Set.of("ui.probe")));

        // 2. Transition to FAILED withdraws all 13 capabilities immediately.
        final var failedResolver = editorUiResolver(all13EditorUiCapabilities);
        final RuntimeEditorUiHostLifecycle failedLifecycle = new RuntimeEditorUiHostLifecycle();
        final long gen2 = failedLifecycle.connecting().generation();
        failedLifecycle.bindResolver(failedResolver);
        failedLifecycle.ready(gen2, Set.of(EditorUiFamily.MAIN_TOOLBAR));
        assertTrue(failedResolver.authorizes("adapter.ui.test", all13EditorUiCapabilities, Set.of("ui.probe")));

        failedLifecycle.failed(
                EditorUiHostFailure.host(EditorUiHostFailure.Code.REPLACEMENT_FAILED, "Host UI replacement failed."));
        assertEquals(all13EditorUiCapabilities, failedResolver.disabledCapabilities());
        assertFalse(failedResolver.authorizes("adapter.ui.test", all13EditorUiCapabilities, Set.of("ui.probe")));

        // 3. close() withdraws all 13 capabilities immediately, and late bindings withdraw immediately too.
        final var closedResolver = editorUiResolver(all13EditorUiCapabilities);
        final List<String> hookIds = new ArrayList<>();
        final RuntimeEditorUiHostLifecycle closedLifecycle = new RuntimeEditorUiHostLifecycle(hookIds::add);
        final long gen3 = closedLifecycle.connecting().generation();
        closedLifecycle.bindResolver(closedResolver);
        closedLifecycle.ready(gen3, Set.of(EditorUiFamily.DIALOG));
        closedLifecycle.close();

        assertEquals(List.of(RuntimeEditorUiHostLifecycle.RUNTIME_HOOK_ID), hookIds);
        assertEquals(all13EditorUiCapabilities, closedResolver.disabledCapabilities());
        assertFalse(closedResolver.authorizes("adapter.ui.test", all13EditorUiCapabilities, Set.of("ui.probe")));

        final var lateResolver = editorUiResolver(all13EditorUiCapabilities);
        closedLifecycle.bindResolver(lateResolver);
        assertEquals(all13EditorUiCapabilities, lateResolver.disabledCapabilities());
    }

    @Test
    void pluginOwnerSubscriptionsIsolateFailuresAndAttributeDiagnostics() {
        final List<RuntimeEventBroker.SubscriberFailure> failures = new ArrayList<>();
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = new dev.turboism.core.runtime.RuntimeScheduler(
                new dev.turboism.core.runtime.DefaultWorkBudgetPolicy(),
                new dev.turboism.core.runtime.work.PluginWorkExecutorRegistry(
                        50, 1, 8, ignored -> {}, java.time.Clock.systemUTC()),
                ignored -> {});
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 32, ignored -> {}, failures::add);
            final RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();
            lifecycle.attachEventBroker(broker);

            final RuntimeEventBroker.Owner ownerA = broker.admit("plugin.failing");
            final RuntimeEventBroker.Owner ownerB = broker.admit("plugin.healthy");
            ownerA.activate();
            ownerB.activate();
            final PluginEventOwnerKey pluginA = ownerA.key();
            final PluginEventOwnerKey pluginB = ownerB.key();
            final AtomicInteger healthySnapshots = new AtomicInteger();

            final Registration regA = lifecycle.subscribe(pluginA, snapshot -> {
                if (snapshot.state() == EditorUiHostSnapshot.State.READY) {
                    throw new IllegalStateException("boom from plugin A");
                }
            });
            final Registration regB = lifecycle.subscribe(pluginB, snapshot -> {
                if (snapshot.state() == EditorUiHostSnapshot.State.READY) {
                    healthySnapshots.incrementAndGet();
                }
            });

            final long gen1 = lifecycle.connecting().generation();
            lifecycle.ready(gen1, Set.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));

            assertEquals(1, healthySnapshots.get(), "healthy plugin must still receive snapshot despite plugin A throwing");
            assertEquals(1, failures.size(), "failure from plugin A must be recorded");
            assertEquals(
                    "plugin.failing", failures.get(0).owner().pluginId(), "failure must be attributed to plugin A");

            // Unsubscribing plugin A does not affect plugin B.
            regA.close();
            lifecycle.replacing();
            final long gen2 = lifecycle.connecting().generation();
            lifecycle.ready(gen2, Set.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
            assertEquals(2, healthySnapshots.get());
            assertEquals(1, failures.size());
            regB.close();
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void sharedReadinessObserverMountsAtMostOneAwtListenerAndReactsToGenerationSwaps() {
        final AtomicInteger addCount = new AtomicInteger();
        final AtomicInteger removeCount = new AtomicInteger();
        final SharedHostReadinessObserver.AwtListenerRegistrar fakeRegistrar =
                new SharedHostReadinessObserver.AwtListenerRegistrar() {
                    @Override
                    public boolean add(final java.awt.event.AWTEventListener listener, final long eventMask) {
                        addCount.incrementAndGet();
                        return true;
                    }

                    @Override
                    public void remove(final java.awt.event.AWTEventListener listener) {
                        removeCount.incrementAndGet();
                    }
                };
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle(fakeRegistrar);
        lifecycle.attachEventBroker(broker);

        final Registration r1 = lifecycle.subscribeReadinessSurface(broker.pluginOwner("plugin.1"), () -> {});
        final Registration r2 = lifecycle.subscribeReadinessSurface(broker.pluginOwner("plugin.2"), () -> {});
        final Registration r3 = lifecycle.subscribeReadinessSurface(broker.pluginOwner("plugin.3"), () -> {});
        assertEquals(1, addCount.get(), "3+ subscribers must mount at most 1 global AWT listener");
        assertEquals(0, removeCount.get());
        assertTrue(lifecycle.isReadinessObserverMounted());

        final long gen1 = lifecycle.connecting().generation();
        lifecycle.ready(gen1, Set.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
        assertEquals(1, removeCount.get(), "target readiness must immediately remove the global AWT listener");
        assertFalse(lifecycle.isReadinessObserverMounted());

        // Generation swap re-mounts the single observer while subscribers remain active.
        lifecycle.replacing();
        assertEquals(2, addCount.get(), "REPLACING must re-mount the single observer");
        assertTrue(lifecycle.isReadinessObserverMounted());

        r1.close();
        r2.close();
        assertTrue(lifecycle.isReadinessObserverMounted(), "observer stays mounted while 1 subscriber remains");
        r3.close();
        assertEquals(2, removeCount.get(), "closing the last subscriber must remove the global AWT listener");
        assertFalse(lifecycle.isReadinessObserverMounted());
    }

    private static dev.turboism.mapping.verification.VerifiedMemberResolver editorUiResolver(
            final Set<String> capabilities) {
        final java.util.Map<String, List<String>> conditions = new java.util.LinkedHashMap<>();
        for (String capability : capabilities) {
            conditions.put(capability, List.of("structure", "hook:" + RuntimeEditorUiHostLifecycle.RUNTIME_HOOK_ID));
        }
        return dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.ui.test",
                capabilities,
                conditions,
                List.of(dev.turboism.mapping.verification.StaticSelector.classSelector(
                        "ui.probe", String.class.getName().replace('.', '/'))),
                RuntimeEditorUiHostLifecycleTest.class.getClassLoader());
    }
}
