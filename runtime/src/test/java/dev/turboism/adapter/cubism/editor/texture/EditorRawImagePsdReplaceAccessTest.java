package dev.turboism.adapter.cubism.editor.texture;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorCurrentGuard;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdReplaceSelectorContract;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.psd.PsdReplaceHost;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Synthetic host-free coverage for the internal T015 replace invocation boundary. */
class EditorRawImagePsdReplaceAccessTest {
    @BeforeEach
    void resetFixture() {
        EditorRawImagePsdReplaceNativeFixture.reset();
    }

    @Test
    void coordinatorReplaceWithStagedPsdEmitsLifecycleEventsAndHonorsBeforeVeto(@TempDir final Path temp)
            throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.psd-replace.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<PsdTextureReplaceLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoNext = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(1);

            bus.subscribe(PsdTextureReplaceLifecycleEvent.BeforeVeto.class, event -> {
                recorded.add(event);
                if (vetoNext.get()) {
                    event.cancel("psd-replace-blocked");
                }
            });
            bus.subscribe(PsdTextureReplaceLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.After.class, event -> {
                recorded.add(event);
                afterLatch.countDown();
            });

            final PsdTextureReplaceLifecycleEvents events = new PsdTextureReplaceLifecycleEvents();
            events.attachEventBroker(broker);
            final VerifiedMemberResolver emptyResolver = resolver("5.3.02", false);
            final EditorTexturePsdCoordinator coordinator = new EditorTexturePsdCoordinator(
                    emptyResolver,
                    (identity, model) -> {},
                    () -> 1L,
                    new EditorTextureRelationsAccess(emptyResolver, (identity, model) -> {}, () -> 1L),
                    events);

            final Path stage = readyStage(temp);
            final RawImageId target = new RawImageId("raw-1");
            final AtomicInteger admissionCalls = new AtomicInteger();

            // 1. Vetoed replace returns VETOED without invoking admission or emitting Before/On/After.
            final PsdReplaceHost.Replacement vetoed = coordinator.replaceWithStagedPsd(
                    "model-1", new Object(), new Object(), target, stage, "hero.psd", admissionCalls::incrementAndGet);
            assertEquals("VETOED", vetoed.nativeStatus());
            assertFalse(vetoed.nativeReturned());
            assertEquals(0, admissionCalls.get());
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0) instanceof PsdTextureReplaceLifecycleEvent.BeforeVeto);
            recorded.clear();

            // 2. Unvetoed pre-check failure emits Before -> After(succeeded=false) with no On.
            vetoNext.set(false);
            final PsdReplaceHost.Replacement failed = coordinator.replaceWithStagedPsd(
                    "model-1", new Object(), new Object(), target, stage, "hero.psd", admissionCalls::incrementAndGet);
            assertEquals("TARGET_NOT_FOUND", failed.nativeStatus());
            assertEquals(1, admissionCalls.get());
            assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "Expected After lifecycle event");
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PsdTextureReplaceLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    0,
                    recorded.stream()
                            .filter(PsdTextureReplaceLifecycleEvent.On.class::isInstance)
                            .count());
            final PsdTextureReplaceLifecycleEvent.After failedAfter = recorded.stream()
                    .filter(PsdTextureReplaceLifecycleEvent.After.class::isInstance)
                    .map(PsdTextureReplaceLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertFalse(failedAfter.succeeded());
            assertEquals("TARGET_NOT_FOUND", failedAfter.statusCode());
        } finally {
            scheduler.shutdown();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04"})
    void invokesTheExplicitFiveArgumentEntryOnceOnTheHostThreadAndLeavesUndoToNative(
            final String version, @TempDir final Path temp) throws Exception {
        final Path stage = readyStage(temp);
        final Object model = new Object();
        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var oldTarget = new EditorRawImagePsdReplaceNativeFixture.SyntheticLayeredImage("old");
        final var incoming = new EditorRawImagePsdReplaceNativeFixture.SyntheticLayeredImage("incoming");
        final AtomicInteger guardCalls = new AtomicInteger();

        final EditorRawImagePsdReplaceAccess.ReplaceResult result = access(
                        resolver(version, true), (identity, current) -> {
                            assertEquals("session-a", identity);
                            assertSame(model, current);
                            assertTrue(EditorHostThread.isCurrent());
                            guardCalls.incrementAndGet();
                        })
                .replacePsd("session-a", model, app, document, List.of(oldTarget), incoming, stage);

        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.NATIVE_RETURNED_UNVERIFIED, result.status());
        assertTrue(result.preCurrentGuardPassed());
        assertTrue(result.postCurrentGuardPassed());
        assertTrue(result.nativeInvocationAttempted());
        assertTrue(result.nativeReturned());
        assertEquals(EditorRawImagePsdReplaceAccess.MutationState.UNKNOWN, result.mutationState());
        assertFalse(result.requiresPause());
        assertTrue(result.requiresReobservation());
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceFailurePhase.NONE, result.failurePhase());
        assertEquals(2, guardCalls.get());
        assertSame(app, EditorRawImagePsdReplaceNativeFixture.lastAppController);
        assertSame(incoming, EditorRawImagePsdReplaceNativeFixture.lastIncoming);
        assertSame(document, EditorRawImagePsdReplaceNativeFixture.lastDocument);
        assertEquals(stage.toFile(), EditorRawImagePsdReplaceNativeFixture.lastStage);
        assertEquals(List.of(oldTarget), EditorRawImagePsdReplaceNativeFixture.lastTargets);
        assertEquals(
                List.of("current-edit-mode", "is-editing", "native-begin-edit", "native-mutation", "native-end-edit"),
                EditorRawImagePsdReplaceNativeFixture.events());
        assertEquals(
                1,
                EditorRawImagePsdReplaceNativeFixture.events().stream()
                        .filter("native-begin-edit"::equals)
                        .count());
        assertEquals(
                1,
                EditorRawImagePsdReplaceNativeFixture.events().stream()
                        .filter("native-end-edit"::equals)
                        .count());
        assertFalse(EditorRawImagePsdReplaceNativeFixture.events().contains("adapter-begin-edit"));
        assertFalse(EditorRawImagePsdReplaceNativeFixture.events().contains("adapter-undo-add"));
        assertTrue(EditorRawImagePsdReplaceNativeFixture.edtEvents().stream().allMatch(Boolean::booleanValue));
        assertEquals("stage-data", Files.readString(stage));
    }

    @Test
    void forwardsPrivateDirectoryStageBasenameAndLastModifiedToNativeReplace(@TempDir final Path temp)
            throws Exception {
        final Path revisionDir = dev.turboism.core.io.TempFiles.createPrivateDirectoryIn(temp, "revision-");
        final Path stage = dev.turboism.core.io.TempFiles.createPrivateFileIn(revisionDir, "character_v2.psd");
        Files.writeString(stage, "8BPS-stage-payload");
        final java.nio.file.attribute.FileTime expectedMtime =
                java.nio.file.attribute.FileTime.fromMillis(1_700_123_456_000L);
        dev.turboism.core.io.TempFiles.syncLastModifiedTimeQuietly(stage, expectedMtime);

        final EditorRawImagePsdReplaceAccess.ReplaceResult result = access(
                        resolver("5.3.05", true), (identity, current) -> {})
                .replacePsd(
                        "session-meta",
                        new Object(),
                        new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController(),
                        document(false),
                        List.of(layer("old")),
                        layer("incoming"),
                        stage);

        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.NATIVE_RETURNED_UNVERIFIED, result.status());
        assertEquals(stage.toFile(), EditorRawImagePsdReplaceNativeFixture.lastStage);
        assertEquals("character_v2.psd", EditorRawImagePsdReplaceNativeFixture.lastStage.getName());
        assertEquals(expectedMtime.toMillis(), EditorRawImagePsdReplaceNativeFixture.lastStage.lastModified());
    }

    @Test
    void reportsPartialUnknownWhenPostGuardFindsAStaleModelAfterNativeReturns(@TempDir final Path temp)
            throws Exception {
        final Path stage = readyStage(temp);
        final Object model = new Object();
        final Object replacement = new Object();
        final AtomicReference<Object> currentModel = new AtomicReference<>(model);
        final AtomicInteger guardCalls = new AtomicInteger();
        EditorRawImagePsdReplaceNativeFixture.afterNative = () -> currentModel.set(replacement);

        final EditorRawImagePsdReplaceAccess.ReplaceResult result = access(
                        resolver("5.3.02", true), (identity, current) -> {
                            guardCalls.incrementAndGet();
                            if (currentModel.get() != current) {
                                throw new IllegalStateException("stale model generation after native replace");
                            }
                        })
                .replacePsd(
                        "session-a",
                        model,
                        new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController(),
                        document(false),
                        List.of(layer("old")),
                        layer("incoming"),
                        stage);

        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.PARTIAL_FAILURE, result.status());
        assertTrue(result.preCurrentGuardPassed());
        assertFalse(result.postCurrentGuardPassed());
        assertTrue(result.nativeInvocationAttempted());
        assertTrue(result.nativeReturned());
        assertEquals(EditorRawImagePsdReplaceAccess.MutationState.UNKNOWN, result.mutationState());
        assertTrue(result.requiresPause());
        assertTrue(result.requiresReobservation());
        assertEquals(
                EditorRawImagePsdReplaceAccess.ReplaceFailurePhase.CURRENT_GUARD_AFTER_NATIVE, result.failurePhase());
        assertEquals(2, guardCalls.get());
    }

    @Test
    void rejectsAnExistingEditBeforeNativeCanCreateAnotherGroupUndo(@TempDir final Path temp) throws Exception {
        final EditorRawImagePsdReplaceAccess.ReplaceResult result = access(
                        resolver("5.3.02", true), (identity, model) -> {})
                .replacePsd(
                        "session-a",
                        new Object(),
                        new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController(),
                        document(true),
                        List.of(layer("old")),
                        layer("incoming"),
                        readyStage(temp));

        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.EDITING_REJECTED, result.status());
        assertFalse(result.nativeInvocationAttempted());
        assertEquals(List.of("current-edit-mode", "is-editing"), EditorRawImagePsdReplaceNativeFixture.events());
    }

    @Test
    void unavailableAfterThePreGuardPreservesObservedGuardSuccess(@TempDir final Path temp) throws Exception {
        final AtomicInteger guardCalls = new AtomicInteger();
        final EditorRawImagePsdReplaceAccess.ReplaceResult result = access(
                        resolver("5.3.02", true), (identity, model) -> guardCalls.incrementAndGet())
                .replacePsd(
                        "session-a",
                        new Object(),
                        new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController(),
                        new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(null),
                        List.of(layer("old")),
                        layer("incoming"),
                        readyStage(temp));

        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.UNAVAILABLE, result.status());
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceFailurePhase.EDITING_STATE, result.failurePhase());
        assertTrue(result.preCurrentGuardPassed());
        assertFalse(result.postCurrentGuardPassed());
        assertFalse(result.nativeInvocationAttempted());
        assertEquals(1, guardCalls.get());
    }

    @Test
    void rejectsEmptyAndIdentityDuplicateTargetsBeforeStateOrNativeInvocation(@TempDir final Path temp)
            throws Exception {
        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = document(false);
        final var incoming = layer("incoming");
        final Path stage = readyStage(temp);

        final EditorRawImagePsdReplaceAccess.ReplaceResult empty = access(
                        resolver("5.3.02", true), (identity, model) -> {})
                .replacePsd("session-a", new Object(), app, document, List.of(), incoming, stage);
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.INVALID_INPUT, empty.status());
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceFailurePhase.TARGETS, empty.failurePhase());
        assertFalse(empty.nativeInvocationAttempted());
        assertTrue(EditorRawImagePsdReplaceNativeFixture.events().isEmpty());

        EditorRawImagePsdReplaceNativeFixture.reset();
        final var duplicate = layer("duplicate");
        final EditorRawImagePsdReplaceAccess.ReplaceResult repeated = access(
                        resolver("5.3.02", true), (identity, model) -> {})
                .replacePsd("session-a", new Object(), app, document, List.of(duplicate, duplicate), incoming, stage);
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.INVALID_INPUT, repeated.status());
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceFailurePhase.TARGETS, repeated.failurePhase());
        assertFalse(repeated.nativeInvocationAttempted());
        assertTrue(EditorRawImagePsdReplaceNativeFixture.events().isEmpty());
    }

    @Test
    void snapshotsAChangingTargetListOnceAndUsesThatSnapshotForValidationAndNative(@TempDir final Path temp)
            throws Exception {
        final var validatedTarget = layer("validated");
        final var replacementTarget = layer("replacement");
        final AtomicInteger iteratorCalls = new AtomicInteger();
        final List<EditorRawImagePsdReplaceNativeFixture.SyntheticLayeredImage> mutableTargets =
                new java.util.AbstractList<>() {
                    @Override
                    public EditorRawImagePsdReplaceNativeFixture.SyntheticLayeredImage get(final int index) {
                        throw new AssertionError("snapshot must use one iterator, not indexed rereads");
                    }

                    @Override
                    public int size() {
                        return 1;
                    }

                    @Override
                    public java.util.Iterator<EditorRawImagePsdReplaceNativeFixture.SyntheticLayeredImage> iterator() {
                        final int read = iteratorCalls.getAndIncrement();
                        return List.of(read == 0 ? validatedTarget : replacementTarget)
                                .iterator();
                    }
                };

        final EditorRawImagePsdReplaceAccess.ReplaceResult result = access(
                        resolver("5.3.02", true), (identity, model) -> {})
                .replacePsd(
                        "session-a",
                        new Object(),
                        new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController(),
                        document(false),
                        mutableTargets,
                        layer("incoming"),
                        readyStage(temp));

        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.NATIVE_RETURNED_UNVERIFIED, result.status());
        assertEquals(List.of(validatedTarget), EditorRawImagePsdReplaceNativeFixture.lastTargets);
        assertEquals(1, iteratorCalls.get());
    }

    @Test
    void reportsUnknownPartialForBothMutationBeforeAndAfterNativeExceptions(@TempDir final Path temp) throws Exception {
        final Path stage = readyStage(temp);
        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();

        EditorRawImagePsdReplaceNativeFixture.failureMode =
                EditorRawImagePsdReplaceNativeFixture.FailureMode.BEFORE_MUTATION;
        final EditorRawImagePsdReplaceAccess.ReplaceResult before = access(
                        resolver("5.3.02", true), (identity, model) -> {})
                .replacePsd(
                        "session-a",
                        new Object(),
                        app,
                        document(false),
                        List.of(layer("old")),
                        layer("incoming"),
                        stage);
        assertPartialUnknown(before);
        assertEquals(
                List.of("current-edit-mode", "is-editing", "native-begin-edit"),
                EditorRawImagePsdReplaceNativeFixture.events());
        assertEquals(0, EditorRawImagePsdReplaceNativeFixture.mutationCount);

        EditorRawImagePsdReplaceNativeFixture.reset();
        EditorRawImagePsdReplaceNativeFixture.failureMode =
                EditorRawImagePsdReplaceNativeFixture.FailureMode.AFTER_MUTATION;
        final EditorRawImagePsdReplaceAccess.ReplaceResult after = access(
                        resolver("5.3.02", true), (identity, model) -> {})
                .replacePsd(
                        "session-a",
                        new Object(),
                        app,
                        document(false),
                        List.of(layer("old")),
                        layer("incoming"),
                        stage);
        assertPartialUnknown(after);
        assertEquals(
                List.of("current-edit-mode", "is-editing", "native-begin-edit", "native-mutation"),
                EditorRawImagePsdReplaceNativeFixture.events());
        assertEquals(1, EditorRawImagePsdReplaceNativeFixture.mutationCount);
        assertEquals("stage-data", Files.readString(stage));
    }

    @Test
    void rejectsStaleUnsupportedAndUnauthorizedCallsWithoutNativeEvents(@TempDir final Path temp) throws Exception {
        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final Path stage = readyStage(temp);
        final AtomicInteger guardCalls = new AtomicInteger();
        final EditorCurrentGuard guard = (identity, model) -> guardCalls.incrementAndGet();

        final EditorRawImagePsdReplaceAccess.ReplaceResult stale = access(
                        resolver("5.3.02", true), (identity, model) -> {
                            guardCalls.incrementAndGet();
                            throw new IllegalStateException("stale model generation");
                        })
                .replacePsd(
                        "session-a",
                        new Object(),
                        app,
                        document(false),
                        List.of(layer("old")),
                        layer("incoming"),
                        stage);
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.STALE_BEFORE_NATIVE, stale.status());
        assertFalse(stale.nativeInvocationAttempted());
        assertTrue(EditorRawImagePsdReplaceNativeFixture.events().isEmpty());

        EditorRawImagePsdReplaceNativeFixture.reset();
        final EditorRawImagePsdReplaceAccess.ReplaceResult unsupported = access(resolver("5.4.00", true), guard)
                .replacePsd(
                        "session-a",
                        new Object(),
                        app,
                        document(false),
                        List.of(layer("old")),
                        layer("incoming"),
                        stage);
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.UNAVAILABLE, unsupported.status());
        assertFalse(unsupported.preCurrentGuardPassed());
        assertFalse(unsupported.postCurrentGuardPassed());
        assertTrue(EditorRawImagePsdReplaceNativeFixture.events().isEmpty());

        EditorRawImagePsdReplaceNativeFixture.reset();
        final EditorRawImagePsdReplaceAccess.ReplaceResult unauthorized = access(resolver("5.3.02", false), guard)
                .replacePsd(
                        "session-a",
                        new Object(),
                        app,
                        document(false),
                        List.of(layer("old")),
                        layer("incoming"),
                        stage);
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.UNAVAILABLE, unauthorized.status());
        assertFalse(unauthorized.preCurrentGuardPassed());
        assertFalse(unauthorized.postCurrentGuardPassed());
        assertTrue(EditorRawImagePsdReplaceNativeFixture.events().isEmpty());
    }

    private static void assertPartialUnknown(final EditorRawImagePsdReplaceAccess.ReplaceResult result) {
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceStatus.PARTIAL_FAILURE, result.status());
        assertTrue(result.preCurrentGuardPassed());
        assertTrue(result.postCurrentGuardPassed());
        assertTrue(result.nativeInvocationAttempted());
        assertFalse(result.nativeReturned());
        assertEquals(EditorRawImagePsdReplaceAccess.MutationState.UNKNOWN, result.mutationState());
        assertTrue(result.requiresPause());
        assertTrue(result.requiresReobservation());
        assertEquals(EditorRawImagePsdReplaceAccess.ReplaceFailurePhase.NATIVE_INVOCATION, result.failurePhase());
    }

    private static Path readyStage(final Path temp) throws Exception {
        final Path stage = temp.resolve("incoming.psd");
        Files.writeString(stage, "stage-data");
        return stage;
    }

    private static EditorRawImagePsdReplaceNativeFixture.SyntheticDocument document(final boolean editing) {
        return new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(editing));
    }

    private static EditorRawImagePsdReplaceNativeFixture.SyntheticLayeredImage layer(final String name) {
        return new EditorRawImagePsdReplaceNativeFixture.SyntheticLayeredImage(name);
    }

    private static EditorRawImagePsdReplaceAccess access(
            final VerifiedMemberResolver resolver, final EditorCurrentGuard guard) {
        return new EditorRawImagePsdReplaceAccess(resolver, guard);
    }

    private static VerifiedMemberResolver resolver(final String version, final boolean authorized) {
        final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
        for (final String alias : EditorRawImagePsdReplaceSelectorContract.REQUIRED_ALIASES) {
            selectors.put(alias, StaticSelector.classSelector(alias, "java/lang/Object"));
        }
        if (authorized) {
            selectors.put(
                    EditorRawImagePsdReplaceSelectorContract.APP_CONTROLLER_CLASS_ALIAS,
                    StaticSelector.classSelector(
                            EditorRawImagePsdReplaceSelectorContract.APP_CONTROLLER_CLASS_ALIAS,
                            internal(EditorRawImagePsdReplaceNativeFixture.SyntheticAppController.class)));
            selectors.put(
                    EditorRawImagePsdReplaceSelectorContract.MODELING_DOCUMENT_CLASS_ALIAS,
                    StaticSelector.classSelector(
                            EditorRawImagePsdReplaceSelectorContract.MODELING_DOCUMENT_CLASS_ALIAS,
                            internal(EditorRawImagePsdReplaceNativeFixture.SyntheticDocument.class)));
            selectors.put(
                    EditorRawImagePsdReplaceSelectorContract.CURRENT_EDIT_MODE_ALIAS,
                    method(
                            EditorRawImagePsdReplaceSelectorContract.CURRENT_EDIT_MODE_ALIAS,
                            EditorRawImagePsdReplaceNativeFixture.SyntheticDocument.class,
                            "getCurrentEditMode",
                            "()" + reference(EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode.class)));
            selectors.put(
                    EditorRawImagePsdReplaceSelectorContract.EDITING_STATE_ALIAS,
                    method(
                            EditorRawImagePsdReplaceSelectorContract.EDITING_STATE_ALIAS,
                            EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode.class,
                            "isEditing",
                            "()Z"));
            selectors.put(
                    EditorRawImagePsdReplaceSelectorContract.LAYERED_IMAGE_CLASS_ALIAS,
                    StaticSelector.classSelector(
                            EditorRawImagePsdReplaceSelectorContract.LAYERED_IMAGE_CLASS_ALIAS,
                            internal(EditorRawImagePsdReplaceNativeFixture.SyntheticLayeredImage.class)));
            selectors.put(
                    EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_CLASS_ALIAS,
                    StaticSelector.classSelector(
                            EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_CLASS_ALIAS,
                            internal(EditorRawImagePsdReplaceNativeFixture.SyntheticNativeProcess.class)));
            selectors.put(
                    EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_INSTANCE_ALIAS,
                    StaticSelector.field(
                            EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_INSTANCE_ALIAS,
                            internal(EditorRawImagePsdReplaceNativeFixture.SyntheticNativeProcess.class),
                            "INSTANCE",
                            reference(EditorRawImagePsdReplaceNativeFixture.SyntheticNativeProcess.class),
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            selectors.put(
                    EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_REPLACE_ALIAS,
                    method(
                            EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_REPLACE_ALIAS,
                            EditorRawImagePsdReplaceNativeFixture.SyntheticNativeProcess.class,
                            "a",
                            "(" + reference(EditorRawImagePsdReplaceNativeFixture.SyntheticAppController.class)
                                    + reference(EditorRawImagePsdReplaceNativeFixture.SyntheticLayeredImage.class)
                                    + "Ljava/io/File;"
                                    + reference(EditorRawImagePsdReplaceNativeFixture.SyntheticDocument.class)
                                    + "Ljava/util/List;)V"));
        }
        final Set<String> capabilities =
                authorized ? Set.of(EditorRawImagePsdReplaceSelectorContract.CAPABILITY_ID) : Set.of("fixture.other");
        return TestVerifiedResolvers.create(
                version,
                EditorRawImagePsdReplaceSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                new ArrayList<>(selectors.values()),
                EditorRawImagePsdReplaceNativeFixture.class.getClassLoader());
    }

    private static String reference(final Class<?> type) {
        return "L" + internal(type) + ";";
    }
}
