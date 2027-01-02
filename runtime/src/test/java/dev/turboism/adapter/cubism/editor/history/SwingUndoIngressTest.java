package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.TestKotlinMutableProperty;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import kotlin.reflect.KMutableProperty1;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class SwingUndoIngressTest {

    private static final String VERIFICATION_DIR_PROP = "turboism.test.verificationDir";
    private static String previousVerificationDir;

    @BeforeAll
    static void configureVerificationDir() {
        previousVerificationDir = System.getProperty(VERIFICATION_DIR_PROP);
        if (previousVerificationDir == null || previousVerificationDir.isBlank()) {
            Path dir = Path.of("build/generated/verification").toAbsolutePath().normalize();
            if (!Files.isDirectory(dir)) {
                dir = Path.of("../build/generated/verification")
                        .toAbsolutePath()
                        .normalize();
            }
            System.setProperty(VERIFICATION_DIR_PROP, dir.toString());
        }
    }

    @AfterAll
    static void restoreVerificationDir() {
        if (previousVerificationDir == null) {
            System.clearProperty(VERIFICATION_DIR_PROP);
        } else {
            System.setProperty(VERIFICATION_DIR_PROP, previousVerificationDir);
        }
    }

    @AfterEach
    void resetBridge() {
        SwingUndoBridge.reset();
    }

    @Test
    void bridgeWrapperDeduplicatesNativeObservedAndProvenanceClaimedEntries() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // Define synthetic host Swing UndoManager (jp/noids/ui/l/n)
        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager swingManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        // Define synthetic ACUndoable and com/live2d/undo/r bridge wrapper
        final StaticSelector bridgeClassSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS);
        final StaticSelector bridgeWrappedFieldSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS);
        final String wrappedDescriptor = bridgeWrappedFieldSel.descriptor();
        final String wrappedInternal = wrappedDescriptor.substring(1, wrappedDescriptor.length() - 1);

        final Class<?> acUndoableClass = defineEmptyClass(loader, wrappedInternal);
        final Class<?> bridgeWrapperClass = defineBridgeWrapperClass(
                loader, bridgeClassSel.ownerInternalName(), bridgeWrappedFieldSel.memberName(), wrappedDescriptor);

        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> scheduledDrains = new ArrayList<>();
        final EditorHistorySnapshotProvider snapshotProvider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 1L);

        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                snapshotProvider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                scheduledDrains::add)) {
            ingress.attach();

            // Case 1: ACUndoable already observed by NativeUndoIngressObserver -> MUST BE SUPPRESSED
            final Object alreadyObservedNative =
                    acUndoableClass.getDeclaredConstructor().newInstance();
            EditorHistoryMetadataRegistry.markNativeIngressObserved(alreadyObservedNative);
            final UndoableEdit duplicateWrapper =
                    instantiateWrapper(bridgeWrapperClass, bridgeWrappedFieldSel.memberName(), alreadyObservedNative);

            SwingUndoBridge.ingress().accept(swingManager, duplicateWrapper);
            assertEquals(1, scheduledDrains.size(), "bridge must enqueue drain asynchronously");
            scheduledDrains.remove(0).run();

            assertEquals(1L, ingress.suppressedDuplicateCount());
            assertEquals(0L, ingress.publishedCount());
            assertTrue(published.isEmpty());

            // Case 2: ACUndoable carrying Turboism transaction provenance -> MUST BE SUPPRESSED
            final Object authoredNative =
                    acUndoableClass.getDeclaredConstructor().newInstance();
            EditorHistoryMetadataRegistry.registerTransaction(authoredNative, "tx-123");
            final UndoableEdit authoredWrapper =
                    instantiateWrapper(bridgeWrapperClass, bridgeWrappedFieldSel.memberName(), authoredNative);

            SwingUndoBridge.ingress().accept(swingManager, authoredWrapper);
            scheduledDrains.remove(0).run();

            assertEquals(2L, ingress.suppressedDuplicateCount());
            assertEquals(0L, ingress.publishedCount());

            // Case 3: Unobserved ACUndoable inside bridge wrapper -> MUST BE PUBLISHED
            final Object freshNative = acUndoableClass.getDeclaredConstructor().newInstance();
            final UndoableEdit freshWrapper =
                    instantiateWrapper(bridgeWrapperClass, bridgeWrappedFieldSel.memberName(), freshNative);
            swingManager.addEdit(freshWrapper);

            SwingUndoBridge.ingress().accept(swingManager, freshWrapper);
            scheduledDrains.remove(0).run();

            assertEquals(2L, ingress.suppressedDuplicateCount());
            assertEquals(1L, ingress.publishedCount());
            assertEquals(1, published.size());
            assertEquals(
                    CubismOperation.UPDATE_EDITOR_UI_STATE, published.get(0).operation());
            assertNotEquals(
                    CubismOperation.EXECUTE_EDITOR_COMMAND, published.get(0).operation());
            assertEquals(CubismOperationOrigin.HOST_UI, published.get(0).origin());
            assertEquals(Optional.of("SWING.BRIDGE"), published.get(0).subjectId());
        }
    }

    @Test
    void subEditorSnapshotsHaveIsolatedBindingIdentitiesAndTrackUndoRedo() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager physicsManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();
        final UndoManager atlasManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 42L);
        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();

        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                provider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add)) {
            ingress.attach();

            final UndoableEdit edit1 = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Adjust Pendulum";
                }
            };
            physicsManager.addEdit(edit1);
            SwingUndoBridge.ingress().accept(physicsManager, edit1);
            drains.remove(0).run();

            final UndoableEdit edit2 = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Move Atlas Mesh";
                }
            };
            atlasManager.addEdit(edit2);
            SwingUndoBridge.ingress().accept(atlasManager, edit2);
            drains.remove(0).run();

            final List<HistorySnapshot> snapshots = provider.swingSnapshots(swingResolver);
            assertEquals(2, snapshots.size());
            assertEquals(2, provider.trackedSwingManagerCount());

            final HistorySnapshot physicsSnap = provider.swingSnapshot(physicsManager, swingResolver);
            final HistorySnapshot atlasSnap = provider.swingSnapshot(atlasManager, swingResolver);

            assertEquals(HistorySnapshot.Availability.AVAILABLE, physicsSnap.availability());
            assertEquals(42L, physicsSnap.generation());
            assertTrue(physicsSnap.managerBindingId().startsWith("swing-history-manager-"));
            assertTrue(physicsSnap.documentBindingId().startsWith("swing-history-scope-"));
            assertNotEquals(physicsSnap.managerBindingId(), atlasSnap.managerBindingId());
            assertEquals(1, physicsSnap.entries().size());
            assertEquals(1, physicsSnap.position());
            assertTrue(physicsSnap.canUndo());
            assertFalse(physicsSnap.canRedo());
            assertEquals("SWING.UNKNOWN", physicsSnap.entries().get(0).label());
            assertFalse(
                    physicsSnap.entries().get(0).label().contains("Adjust Pendulum"),
                    "raw getPresentationName() must not leak into snapshot labels");

            // Perform undo on physicsManager and verify snapshot updates and undo generation bumps
            final long generationBeforeUndo = EditorHistoryMetadataRegistry.swingUndoGeneration();
            physicsManager.undo();
            SwingUndoBridge.ingress().accept(physicsManager, SwingUndoBridge.OP_UNDO);
            drains.remove(0).run();
            final long generationAfterUndo = EditorHistoryMetadataRegistry.swingUndoGeneration();
            assertTrue(
                    generationAfterUndo > generationBeforeUndo,
                    "UNDO ingress must advance swingUndoGeneration for lazy post-state invalidation");

            final HistorySnapshot afterUndo = provider.swingSnapshot(physicsManager, swingResolver);
            assertEquals(0, afterUndo.position());
            assertFalse(afterUndo.canUndo());
            assertTrue(afterUndo.canRedo());
            assertEquals(
                    CubismOperation.UNDO, published.get(published.size() - 1).operation());

            // Perform redo on physicsManager and verify undo generation also bumps symmetrically
            physicsManager.redo();
            SwingUndoBridge.ingress().accept(physicsManager, SwingUndoBridge.OP_REDO);
            drains.remove(0).run();
            assertTrue(
                    EditorHistoryMetadataRegistry.swingUndoGeneration() > generationAfterUndo,
                    "REDO ingress must advance swingUndoGeneration for symmetric complementary merge");

            final HistorySnapshot afterRedo = provider.swingSnapshot(physicsManager, swingResolver);
            assertEquals(1, afterRedo.position());
            assertTrue(afterRedo.canUndo());
            assertFalse(afterRedo.canRedo());
            assertEquals(
                    CubismOperation.REDO, published.get(published.size() - 1).operation());
        }
    }

    @Test
    void resolveOperationMapsEverySwingDomainSemanticallyWithoutExecuteEditorCommand() {
        assertEquals(CubismOperation.UPDATE_PHYSICS_SETTINGS, SwingUndoIngress.resolveOperation("SWING.PHYSICS", null));
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES, SwingUndoIngress.resolveOperation("SWING.ATLAS_EDITOR", null));
        assertEquals(
                CubismOperation.APPLY_TEMPLATE_TRANSFORM, SwingUndoIngress.resolveOperation("SWING.TEMPLATE", null));
        assertEquals(
                CubismOperation.UPDATE_SCENE_BLENDING_SETTINGS,
                SwingUndoIngress.resolveOperation("SWING.SCENE_BLENDING", null));
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_TRACK, SwingUndoIngress.resolveOperation("SWING.MOVIE_TRACK", null));
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                SwingUndoIngress.resolveOperation("SWING.MOVIE_EDITOR", detailWithTarget("MOVIE_ATTR")));
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_SCENE,
                SwingUndoIngress.resolveOperation("SWING.MOVIE_EDITOR", detailWithTarget("MOVIE_SCENE")));
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_TRACK,
                SwingUndoIngress.resolveOperation("SWING.MOVIE_EDITOR", detailWithTarget("MOVIE_EFFECT")));
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                SwingUndoIngress.resolveOperation("SWING.ANIME", detailWithTarget("ANIME_ATTR")));
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_SCENE,
                SwingUndoIngress.resolveOperation("SWING.ANIME", detailWithTarget("ANIME_SCENE")));
        assertEquals(CubismOperation.UPDATE_ANIMATION_TRACK, SwingUndoIngress.resolveOperation("SWING.ANIME", null));
        assertEquals(
                CubismOperation.UPDATE_MORPH_EDITOR, SwingUndoIngress.resolveOperation("SWING.MORPH_EDITOR", null));
        assertEquals(
                CubismOperation.UPDATE_DESIGN_LAYER, SwingUndoIngress.resolveOperation("SWING.DESIGN_LAYER", null));
        assertEquals(
                CubismOperation.UPDATE_EDITOR_UI_STATE, SwingUndoIngress.resolveOperation("SWING.LEGACY_UI", null));
        assertEquals(CubismOperation.UPDATE_EDITOR_UI_STATE, SwingUndoIngress.resolveOperation("SWING.SWING_UI", null));
        assertEquals(
                CubismOperation.UPDATE_EDITOR_UI_STATE, SwingUndoIngress.resolveOperation("SWING.SWING_CORE", null));
        assertEquals(CubismOperation.UPDATE_EDITOR_UI_STATE, SwingUndoIngress.resolveOperation("SWING.BRIDGE", null));
        assertEquals(CubismOperation.UPDATE_EDITOR_UI_STATE, SwingUndoIngress.resolveOperation("SWING.UNKNOWN", null));

        // Compound edit resolves semantic operation from its child target
        final HistoryEntryDetail compoundPhysics = new HistoryEntryDetail(
                "SWING.COMPOUND",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(
                        new HistoryGroup(Optional.empty(), 1, List.of(detailWithTarget("PHYSICS_SETTINGS")), false)),
                Optional.empty());
        assertEquals(
                CubismOperation.UPDATE_PHYSICS_SETTINGS,
                SwingUndoIngress.resolveOperation("SWING.COMPOUND", compoundPhysics));
        assertEquals(CubismOperation.UPDATE_EDITOR_UI_STATE, SwingUndoIngress.resolveOperation("SWING.COMPOUND", null));

        for (final String domain : List.of(
                "SWING.PHYSICS",
                "SWING.ATLAS_EDITOR",
                "SWING.TEMPLATE",
                "SWING.SCENE_BLENDING",
                "SWING.MOVIE_TRACK",
                "SWING.MOVIE_EDITOR",
                "SWING.ANIME",
                "SWING.MORPH_EDITOR",
                "SWING.DESIGN_LAYER",
                "SWING.LEGACY_UI",
                "SWING.SWING_UI",
                "SWING.SWING_CORE",
                "SWING.COMPOUND",
                "SWING.BRIDGE",
                "SWING.UNKNOWN")) {
            assertNotEquals(
                    CubismOperation.EXECUTE_EDITOR_COMMAND,
                    SwingUndoIngress.resolveOperation(domain, null),
                    "domain " + domain + " must never emit EXECUTE_EDITOR_COMMAND");
        }
    }

    @Test
    void undoOrRedoDetectsDirectionAndSubEditorSnapshotsUsesResolverSupplier() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager manager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final EditorHistorySnapshotProvider providerWithResolver =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 7L, () -> Optional.of(swingResolver));
        final EditorHistorySnapshotProvider providerWithoutResolver =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 7L);

        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();

        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                providerWithResolver,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add)) {
            ingress.attach();

            final UndoableEdit edit = new AbstractUndoableEdit() {};
            manager.addEdit(edit);
            SwingUndoBridge.ingress().accept(manager, edit);
            drains.remove(0).run();

            assertEquals(1, providerWithResolver.subEditorSnapshots().size());
            assertTrue(providerWithoutResolver.subEditorSnapshots().isEmpty());

            // undoOrRedo() moving position 1 -> 0 must publish UNDO
            manager.undoOrRedo();
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
            drains.remove(0).run();
            assertEquals(
                    CubismOperation.UNDO, published.get(published.size() - 1).operation());
            assertEquals(
                    CubismOperationOrigin.UNDO,
                    published.get(published.size() - 1).origin());

            // undoOrRedo() moving position 0 -> 1 must publish REDO
            manager.undoOrRedo();
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
            drains.remove(0).run();
            assertEquals(
                    CubismOperation.REDO, published.get(published.size() - 1).operation());
            assertEquals(
                    CubismOperationOrigin.REDO,
                    published.get(published.size() - 1).origin());

            assertTrue(published.stream().noneMatch(c -> c.operation() == CubismOperation.EXECUTE_EDITOR_COMMAND));
        }
    }

    @Test
    void drainCoalescesMultipleAddEditsForSameManagerIntoSingleObservationAndSkipsRedecoding() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager physicsManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();
        final UndoManager atlasManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 55L);
        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();

        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                provider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add)) {
            ingress.attach();

            for (int i = 1; i <= 5; i++) {
                final String name = "Physics Step " + i;
                final UndoableEdit edit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return name;
                    }
                };
                physicsManager.addEdit(edit);
                SwingUndoBridge.ingress().accept(physicsManager, edit);
            }
            assertEquals(1, drains.size(), "queued events should coalesce into one scheduled drain");
            drains.remove(0).run();

            assertEquals(5L, ingress.drainedCount());
            assertEquals(5L, ingress.publishedCount());
            assertEquals(5, published.size());
            assertEquals(
                    1L,
                    provider.swingObservationCount(),
                    "five ADD_EDIT events for the same UndoManager must coalesce into one recordSwingObservation call");
            assertEquals(
                    0L,
                    provider.swingDecodeCount(),
                    "projectSwingManager must reuse cached SwingDecodeResult registered by acceptAddEdit");

            final HistorySnapshot physicsSnap = provider.swingSnapshot(physicsManager, swingResolver);
            assertEquals(5, physicsSnap.entries().size());
            assertEquals("SWING.UNKNOWN", physicsSnap.entries().get(0).label());
            assertEquals("SWING.UNKNOWN", physicsSnap.entries().get(4).label());
            assertEquals(0L, provider.swingDecodeCount());

            // Multi-manager batch: 2 events for physicsManager + 2 events for atlasManager -> 2 observations
            for (int i = 1; i <= 2; i++) {
                final String pName = "Physics Batch2 " + i;
                final UndoableEdit pEdit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return pName;
                    }
                };
                physicsManager.addEdit(pEdit);
                SwingUndoBridge.ingress().accept(physicsManager, pEdit);

                final String aName = "Atlas Batch2 " + i;
                final UndoableEdit aEdit = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return aName;
                    }
                };
                atlasManager.addEdit(aEdit);
                SwingUndoBridge.ingress().accept(atlasManager, aEdit);
            }
            drains.remove(0).run();

            assertEquals(9L, ingress.drainedCount());
            assertEquals(9L, ingress.publishedCount());
            assertEquals(
                    3L,
                    provider.swingObservationCount(),
                    "batch touching two managers should add exactly two recordSwingObservation calls");
            assertEquals(0L, provider.swingDecodeCount());
        }
    }

    @Test
    void pushObservationsAndUndoOrRedoSkipFullProjectionWhilePreservingLifecycleAndDirection() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager manager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("swing-history-observer");
            final List<String> lifecycle = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> lifecycle.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()));
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class,
                    event -> lifecycle.add("after:" + event.kind() + ":" + event.succeeded()));
            observer.activate();

            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 77L, () -> Optional.of(swingResolver));
            provider.attachEventBroker(broker);

            final List<PublishedCall> published = new ArrayList<>();
            final List<Runnable> drains = new ArrayList<>();
            try (SwingUndoIngress ingress = new SwingUndoIngress(
                    swingResolver,
                    provider,
                    (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                    drains::add)) {
                ingress.attach();

                // Push 2 edits -> flushObservations must use lightweight observeSwing (zero full projection)
                for (int i = 0; i < 2; i++) {
                    final UndoableEdit edit = new AbstractUndoableEdit() {};
                    manager.addEdit(edit);
                    SwingUndoBridge.ingress().accept(manager, edit);
                }
                drains.remove(0).run();
                assertEquals(
                        0L,
                        provider.swingProjectCount(),
                        "flushObservations must not trigger full projectSwingManager projection");

                // undoOrRedo moving 2 -> 1 must publish UNDO without triggering full projection
                manager.undoOrRedo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
                drains.remove(0).run();
                assertEquals(
                        CubismOperation.UNDO,
                        published.get(published.size() - 1).operation());
                assertEquals(
                        0L,
                        provider.swingProjectCount(),
                        "acceptUndoOrRedo must not trigger full projectSwingManager projection");

                // undoOrRedo moving 1 -> 2 must publish REDO without triggering full projection
                manager.undoOrRedo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
                drains.remove(0).run();
                assertEquals(
                        CubismOperation.REDO,
                        published.get(published.size() - 1).operation());
                assertEquals(0L, provider.swingProjectCount());

                final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
                while (lifecycle.size() < 6 && System.nanoTime() < deadline) {
                    Thread.sleep(10L);
                }
                assertEquals(
                        List.of(
                                "on:RECORD:2/2",
                                "after:RECORD:true",
                                "on:MOVE_TO:1/2",
                                "after:MOVE_TO:true",
                                "on:MOVE_TO:2/2",
                                "after:MOVE_TO:true"),
                        lifecycle);

                // Explicit snapshot pull projects once and caches clean state
                final HistorySnapshot first = provider.swingSnapshot(manager, swingResolver);
                assertEquals(1L, provider.swingProjectCount());
                assertEquals(2, first.entries().size());
                assertEquals(2, first.position());

                final HistorySnapshot second = provider.swingSnapshot(manager, swingResolver);
                assertEquals(1L, provider.swingProjectCount(), "clean snapshot read must skip full projection");
                org.junit.jupiter.api.Assertions.assertSame(first, second);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void standardSwingUndoManagerMidStackUndoOrRedoUpdatesShadowCursorAndPublishesWithoutFullProjection()
            throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final UndoManager manager = new UndoManager();

        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer =
                    broker.admit("standard-swing-undo-or-redo-observer");
            final List<String> lifecycle = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> lifecycle.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()));
            observer.activate();

            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 88L, () -> Optional.of(swingResolver));
            provider.attachEventBroker(broker);

            final List<PublishedCall> published = new ArrayList<>();
            final List<Runnable> drains = new ArrayList<>();
            try (SwingUndoIngress ingress = new SwingUndoIngress(
                    swingResolver,
                    provider,
                    (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                    drains::add)) {
                ingress.attach();

                // Push 3 edits on standard javax.swing.undo.UndoManager
                for (int i = 1; i <= 3; i++) {
                    final String name = "Edit " + i;
                    final UndoableEdit edit = new AbstractUndoableEdit() {
                        @Override
                        public String getPresentationName() {
                            return name;
                        }
                    };
                    manager.addEdit(edit);
                    SwingUndoBridge.ingress().accept(manager, edit);
                }
                drains.remove(0).run();
                assertEquals(0L, provider.swingProjectCount());

                // Undo twice back to mid-stack position 1 (canUndo == true && canRedo == true)
                manager.undo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO);
                drains.remove(0).run();
                manager.undo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO);
                drains.remove(0).run();
                assertTrue(manager.canUndo());
                assertTrue(manager.canRedo());
                assertEquals(0L, provider.swingProjectCount());

                // 1st undoOrRedo at position 1 -> REDO to position 2
                manager.undoOrRedo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
                drains.remove(0).run();
                assertEquals(
                        CubismOperation.REDO,
                        published.get(published.size() - 1).operation());
                assertEquals(
                        CubismOperationOrigin.REDO,
                        published.get(published.size() - 1).origin());
                assertEquals(0L, provider.swingProjectCount());

                // 2nd undoOrRedo at position 2 -> REDO to position 3 (tip)
                manager.undoOrRedo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
                drains.remove(0).run();
                assertEquals(
                        CubismOperation.REDO,
                        published.get(published.size() - 1).operation());
                assertEquals(
                        CubismOperationOrigin.REDO,
                        published.get(published.size() - 1).origin());
                assertEquals(0L, provider.swingProjectCount());

                // 3rd undoOrRedo at position 3 (tip) -> UNDO to position 2
                manager.undoOrRedo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
                drains.remove(0).run();
                assertEquals(
                        CubismOperation.UNDO,
                        published.get(published.size() - 1).operation());
                assertEquals(
                        CubismOperationOrigin.UNDO,
                        published.get(published.size() - 1).origin());
                assertEquals(0L, provider.swingProjectCount());

                final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
                while (lifecycle.size() < 6 && System.nanoTime() < deadline) {
                    Thread.sleep(10L);
                }
                assertEquals(
                        List.of(
                                "on:RECORD:3/3",
                                "on:UNDO:2/3",
                                "on:UNDO:1/3",
                                "on:MOVE_TO:2/3",
                                "on:MOVE_TO:3/3",
                                "on:MOVE_TO:2/3"),
                        lifecycle);

                final HistorySnapshot snapshot = provider.swingSnapshot(manager, swingResolver);
                assertEquals(3, snapshot.entries().size());
                assertEquals(2, snapshot.position());
                assertEquals(manager.canUndo(), snapshot.canUndo());
                assertEquals(manager.canRedo(), snapshot.canRedo());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void standardSwingUndoManagerUndoOrRedoSkipsInsignificantEdits() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final UndoManager manager = new UndoManager();

        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 89L, () -> Optional.of(swingResolver));
        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();
        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                provider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add)) {
            ingress.attach();

            final UndoableEdit sig1 = namedEdit("Sig 1", true);
            final UndoableEdit insig1 = namedEdit("Insig 1", false);
            final UndoableEdit sig2 = namedEdit("Sig 2", true);
            final UndoableEdit insig2 = namedEdit("Insig 2", false);
            for (final UndoableEdit edit : List.of(sig1, insig1, sig2, insig2)) {
                manager.addEdit(edit);
                SwingUndoBridge.ingress().accept(manager, edit);
            }
            drains.remove(0).run();
            assertEquals(0L, provider.swingProjectCount());

            // undoOrRedo at tip (4) skips insig2 and undoes sig2 -> position 2
            manager.undoOrRedo();
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
            drains.remove(0).run();
            assertEquals(
                    CubismOperation.UNDO, published.get(published.size() - 1).operation());
            assertEquals(0L, provider.swingProjectCount());

            // undoOrRedo at position 2 redoes sig2 -> position 3 (canRedo == false because only insig2 remains)
            manager.undoOrRedo();
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
            drains.remove(0).run();
            assertEquals(
                    CubismOperation.REDO, published.get(published.size() - 1).operation());
            assertEquals(0L, provider.swingProjectCount());

            final HistorySnapshot snapshot = provider.swingSnapshot(manager, swingResolver);
            assertEquals(4, snapshot.entries().size());
            assertEquals(3, snapshot.position());
            assertEquals(manager.canUndo(), snapshot.canUndo());
            assertEquals(manager.canRedo(), snapshot.canRedo());
        }
    }

    @Test
    void batchedDrainPreservesLiveHistoryEntriesAcrossAddUndoAddSequence() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final UndoManager manager = new UndoManager();

        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 90L, () -> Optional.of(swingResolver));
        final List<Runnable> drains = new ArrayList<>();
        try (SwingUndoIngress ingress =
                new SwingUndoIngress(swingResolver, provider, (op, origin, subject, label) -> {}, drains::add)) {
            ingress.attach();

            final UndoableEdit e1 = namedEdit("Edit 1", true);
            final UndoableEdit e2 = namedEdit("Edit 2", true);
            final UndoableEdit e3 = namedEdit("Edit 3", true);
            EditorHistoryMetadataRegistry.registerTransaction(e1, "tx-e1");
            EditorHistoryMetadataRegistry.registerTransaction(e2, "tx-e2");
            EditorHistoryMetadataRegistry.registerTransaction(e3, "tx-e3");

            // Queue entire host sequence before a single asynchronous EDT drain
            manager.addEdit(e1);
            SwingUndoBridge.ingress().accept(manager, e1);
            manager.addEdit(e2);
            SwingUndoBridge.ingress().accept(manager, e2);
            manager.undo();
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO);
            manager.addEdit(e3);
            SwingUndoBridge.ingress().accept(manager, e3);

            // Confirm e2 is already dead at drain time
            assertFalse(e2.canUndo());
            assertFalse(e2.canRedo());

            assertEquals(1, drains.size());
            drains.remove(0).run();

            final HistorySnapshot snapshot = provider.swingSnapshot(manager, swingResolver);
            assertEquals(2, snapshot.entries().size());
            assertEquals(2, snapshot.position());
            assertEquals(Optional.of("tx-e1"), snapshot.entries().get(0).transactionId());
            assertEquals(Optional.of("tx-e3"), snapshot.entries().get(1).transactionId());
            assertEquals(manager.canUndo(), snapshot.canUndo());
            assertEquals(manager.canRedo(), snapshot.canRedo());
        }
    }

    @Test
    void batchedDrainHandlesChainedReplacementsWithoutRetainingDeadTail() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final UndoManager manager = new UndoManager();

        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 91L, () -> Optional.of(swingResolver));
        final List<Runnable> drains = new ArrayList<>();
        try (SwingUndoIngress ingress =
                new SwingUndoIngress(swingResolver, provider, (op, origin, subject, label) -> {}, drains::add)) {
            ingress.attach();

            final UndoableEdit e0 = namedEdit("Replace 0", true);
            final UndoableEdit e1 = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Replace 1";
                }

                @Override
                public boolean replaceEdit(final UndoableEdit anEdit) {
                    if (anEdit == e0) {
                        anEdit.die();
                        return true;
                    }
                    return false;
                }
            };
            final UndoableEdit e2 = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Replace 2";
                }

                @Override
                public boolean replaceEdit(final UndoableEdit anEdit) {
                    if (anEdit == e1) {
                        anEdit.die();
                        return true;
                    }
                    return false;
                }
            };
            EditorHistoryMetadataRegistry.registerTransaction(e0, "tx-r0");
            EditorHistoryMetadataRegistry.registerTransaction(e1, "tx-r1");
            EditorHistoryMetadataRegistry.registerTransaction(e2, "tx-r2");

            manager.addEdit(e0);
            SwingUndoBridge.ingress().accept(manager, e0);
            manager.addEdit(e1);
            SwingUndoBridge.ingress().accept(manager, e1);
            manager.addEdit(e2);
            SwingUndoBridge.ingress().accept(manager, e2);

            // Both e0 and e1 are dead at drain time
            assertFalse(e0.canUndo() || e0.canRedo());
            assertFalse(e1.canUndo() || e1.canRedo());

            assertEquals(1, drains.size());
            drains.remove(0).run();

            final HistorySnapshot snapshot = provider.swingSnapshot(manager, swingResolver);
            assertEquals(1, snapshot.entries().size());
            assertEquals(1, snapshot.position());
            assertEquals(Optional.of("tx-r2"), snapshot.entries().get(0).transactionId());
            assertEquals(manager.canUndo(), snapshot.canUndo());
            assertEquals(manager.canRedo(), snapshot.canRedo());
        }
    }

    @Test
    void batchedUndoOrRedoPreservesRecordObservationAndPublishesAccurateDirections() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final UndoManager manager = new UndoManager();

        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("batched-uor-observer");
            final List<String> lifecycle = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> lifecycle.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()));
            observer.activate();

            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 92L, () -> Optional.of(swingResolver));
            provider.attachEventBroker(broker);

            final List<PublishedCall> published = new ArrayList<>();
            final List<Runnable> drains = new ArrayList<>();
            try (SwingUndoIngress ingress = new SwingUndoIngress(
                    swingResolver,
                    provider,
                    (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                    drains::add)) {
                ingress.attach();

                // Queue ADD x3, UOR (3->2 UNDO), UOR (2->3 REDO) before a single drain
                for (int i = 1; i <= 3; i++) {
                    final UndoableEdit edit = namedEdit("Batch " + i, true);
                    manager.addEdit(edit);
                    SwingUndoBridge.ingress().accept(manager, edit);
                }
                manager.undoOrRedo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
                manager.undoOrRedo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);

                assertEquals(1, drains.size());
                drains.remove(0).run();
                assertEquals(0L, provider.swingProjectCount());

                assertEquals(5, published.size());
                assertEquals(CubismOperation.UNDO, published.get(3).operation());
                assertEquals(CubismOperationOrigin.UNDO, published.get(3).origin());
                assertEquals(CubismOperation.REDO, published.get(4).operation());
                assertEquals(CubismOperationOrigin.REDO, published.get(4).origin());

                final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
                while (lifecycle.size() < 3 && System.nanoTime() < deadline) {
                    Thread.sleep(10L);
                }
                assertEquals(List.of("on:RECORD:3/3", "on:MOVE_TO:2/3", "on:MOVE_TO:3/3"), lifecycle);

                final HistorySnapshot snapshot = provider.swingSnapshot(manager, swingResolver);
                assertEquals(3, snapshot.entries().size());
                assertEquals(3, snapshot.position());
                assertEquals(manager.canUndo(), snapshot.canUndo());
                assertEquals(manager.canRedo(), snapshot.canRedo());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void batchedSetLimitChangesEnforceEventTimeAndPostEditLimits() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 93L, () -> Optional.of(swingResolver));
        final List<Runnable> drains = new ArrayList<>();
        try (SwingUndoIngress ingress =
                new SwingUndoIngress(swingResolver, provider, (op, origin, subject, label) -> {}, drains::add)) {
            ingress.attach();

            // 1. Batched: limit 2 -> add e0,e1,e2 -> setLimit(10) -> add e3 -> single drain
            final UndoManager manager = new UndoManager();
            manager.setLimit(2);
            final UndoableEdit e0 = namedEdit("L0", true);
            final UndoableEdit e1 = namedEdit("L1", true);
            final UndoableEdit e2 = namedEdit("L2", true);
            final UndoableEdit e3 = namedEdit("L3", true);
            EditorHistoryMetadataRegistry.registerTransaction(e0, "tx-l0");
            EditorHistoryMetadataRegistry.registerTransaction(e1, "tx-l1");
            EditorHistoryMetadataRegistry.registerTransaction(e2, "tx-l2");
            EditorHistoryMetadataRegistry.registerTransaction(e3, "tx-l3");

            manager.addEdit(e0);
            SwingUndoBridge.ingress().accept(manager, e0);
            manager.addEdit(e1);
            SwingUndoBridge.ingress().accept(manager, e1);
            manager.addEdit(e2);
            SwingUndoBridge.ingress().accept(manager, e2);
            manager.setLimit(10);
            manager.addEdit(e3);
            SwingUndoBridge.ingress().accept(manager, e3);

            assertEquals(1, drains.size());
            drains.remove(0).run();

            final HistorySnapshot afterGrow = provider.swingSnapshot(manager, swingResolver);
            assertEquals(3, afterGrow.entries().size());
            assertEquals(3, afterGrow.position());
            assertEquals(Optional.of("tx-l1"), afterGrow.entries().get(0).transactionId());
            assertEquals(Optional.of("tx-l2"), afterGrow.entries().get(1).transactionId());
            assertEquals(Optional.of("tx-l3"), afterGrow.entries().get(2).transactionId());

            // 2. Post-edit setLimit(1) then setLimit(10) with no subsequent addEdit prunes evicted edits
            manager.setLimit(1);
            manager.setLimit(10);
            final HistorySnapshot afterTransientShrink = provider.swingSnapshot(manager, swingResolver);
            assertEquals(1, afterTransientShrink.entries().size());
            assertEquals(1, afterTransientShrink.position());
            assertEquals(
                    Optional.of("tx-l3"), afterTransientShrink.entries().get(0).transactionId());

            // 3. Post-edit setLimit(0) with no subsequent addEdit clears shadow stack immediately
            manager.setLimit(0);
            final HistorySnapshot afterZero = provider.swingSnapshot(manager, swingResolver);
            assertEquals(0, afterZero.entries().size());
            assertEquals(0, afterZero.position());
            assertFalse(afterZero.canUndo());
            assertFalse(afterZero.canRedo());
        }
    }

    @Test
    void endedStandardUndoManagerFailsClosedAcrossObservationSnapshotAndIngress() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final UndoManager manager = new UndoManager();

        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 94L, () -> Optional.of(swingResolver));
        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();
        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                provider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add)) {
            ingress.attach();

            final UndoableEdit e1 = namedEdit("End 1", true);
            final UndoableEdit e2 = namedEdit("End 2", true);
            manager.addEdit(e1);
            SwingUndoBridge.ingress().accept(manager, e1);
            manager.addEdit(e2);
            SwingUndoBridge.ingress().accept(manager, e2);
            drains.remove(0).run();

            final HistorySnapshot beforeEnd = provider.swingSnapshot(manager, swingResolver);
            assertEquals(HistorySnapshot.Availability.AVAILABLE, beforeEnd.availability());
            assertEquals(2, beforeEnd.entries().size());
            final int publishedBeforeEnd = published.size();

            // End manager (isInProgress() becomes false -> delegates undo/redo atomically to CompoundEdit)
            manager.end();
            assertFalse(manager.isInProgress());
            assertEquals(
                    HistorySnapshot.Availability.UNAVAILABLE,
                    provider.swingSnapshot(manager, swingResolver).availability());
            assertTrue(provider.observeSwing(
                            manager, swingResolver, dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO)
                    .isEmpty());

            manager.undo();
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO);
            drains.remove(0).run();
            assertEquals(
                    publishedBeforeEnd,
                    published.size(),
                    "ended standard UndoManager must fail closed and suppress ingress publications");
            assertEquals(
                    HistorySnapshot.Availability.UNAVAILABLE,
                    provider.swingSnapshot(manager, swingResolver).availability());
        }
    }

    @Test
    void legacyHostManagerBatchedUndoOrRedoDoesNotSuppressPublication() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager legacyManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("legacy-batched-uor");
            final List<String> lifecycle = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> lifecycle.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()));
            observer.activate();

            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 95L, () -> Optional.of(swingResolver));
            provider.attachEventBroker(broker);

            final List<PublishedCall> published = new ArrayList<>();
            final List<Runnable> drains = new ArrayList<>();
            try (SwingUndoIngress ingress = new SwingUndoIngress(
                    swingResolver,
                    provider,
                    (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                    drains::add)) {
                ingress.attach();

                // Establish baseline position 1 in lastObservedPositions
                final UndoableEdit e1 = namedEdit("Legacy 1", true);
                legacyManager.addEdit(e1);
                SwingUndoBridge.ingress().accept(legacyManager, e1);
                drains.remove(0).run();
                assertEquals(1, published.size());
                assertEquals(0L, provider.swingProjectCount());

                // Batched addEdit(e2); addEdit(e3); undoOrRedo(); -> final live position is 2 (delta +1 from baseline
                // 1)
                final UndoableEdit e2 = namedEdit("Legacy 2", true);
                final UndoableEdit e3 = namedEdit("Legacy 3", true);
                legacyManager.addEdit(e2);
                SwingUndoBridge.ingress().accept(legacyManager, e2);
                legacyManager.addEdit(e3);
                SwingUndoBridge.ingress().accept(legacyManager, e3);
                legacyManager.undoOrRedo();
                SwingUndoBridge.ingress().accept(legacyManager, SwingUndoBridge.OP_UNDO_OR_REDO);

                assertEquals(1, drains.size());
                drains.remove(0).run();
                assertEquals(0L, provider.swingProjectCount());

                // Must NOT suppress the UOR publication (1 baseline + 2 addEdit + 1 UOR = 4)
                assertEquals(4, published.size());
                assertEquals(CubismOperation.REDO, published.get(3).operation());
                assertEquals(CubismOperationOrigin.REDO, published.get(3).origin());

                final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
                while (lifecycle.size() < 2 && System.nanoTime() < deadline) {
                    Thread.sleep(10L);
                }
                assertEquals(List.of("on:RECORD:1/1", "on:MOVE_TO:2/3"), lifecycle);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void cursorAwarePeerTrackingIsolatesEventTimeLivenessAfterUndoInSameBatch() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        // 1. Verify EventState.peer() tracks the post-trim tail across UNDO, REDO, and UNDO_OR_REDO
        final UndoManager bridgeManager = new UndoManager();
        SwingUndoBridge.bind(() -> {});
        final UndoableEdit b1 = namedEdit("B1", true);
        final UndoableEdit b2 = namedEdit("B2", true);
        final UndoableEdit b3 = namedEdit("B3", true);
        bridgeManager.addEdit(b1);
        SwingUndoBridge.ingress().accept(bridgeManager, b1);
        bridgeManager.addEdit(b2);
        SwingUndoBridge.ingress().accept(bridgeManager, b2);
        bridgeManager.undo();
        SwingUndoBridge.ingress().accept(bridgeManager, SwingUndoBridge.OP_UNDO);
        bridgeManager.redo();
        SwingUndoBridge.ingress().accept(bridgeManager, SwingUndoBridge.OP_REDO);
        bridgeManager.undoOrRedo();
        SwingUndoBridge.ingress().accept(bridgeManager, SwingUndoBridge.OP_UNDO_OR_REDO);
        bridgeManager.addEdit(b3);
        SwingUndoBridge.ingress().accept(bridgeManager, b3);

        final List<SwingUndoBridge.EventState> states = new ArrayList<>();
        SwingUndoBridge.drainWithState((event, state) -> states.add(state));
        assertEquals(6, states.size());
        org.junit.jupiter.api.Assertions.assertSame(
                b1,
                states.get(5).peer(),
                "checkedPeer for addEdit(b3) after undo/redo/undoOrRedo must point to b1, not discarded b2");
        assertEquals(Boolean.TRUE, states.get(5).peerAlive());
        SwingUndoBridge.reset();

        // 2. End-to-end batched drain: e1 throws after addEdit(e3), yet ShadowUndoStack uses event-time peerAlive
        final UndoManager manager = new UndoManager();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 96L, () -> Optional.of(swingResolver));
        final List<Runnable> drains = new ArrayList<>();
        try (SwingUndoIngress ingress =
                new SwingUndoIngress(swingResolver, provider, (op, origin, subject, label) -> {}, drains::add)) {
            ingress.attach();

            final boolean[] throwAfterAdd3 = {false};
            final UndoableEdit e1 = new AbstractUndoableEdit() {
                @Override
                public String getPresentationName() {
                    return "Peer 1";
                }

                @Override
                public boolean canUndo() {
                    if (throwAfterAdd3[0]) {
                        throw new IllegalStateException("post-event liveness failure");
                    }
                    return super.canUndo();
                }

                @Override
                public boolean canRedo() {
                    if (throwAfterAdd3[0]) {
                        throw new IllegalStateException("post-event liveness failure");
                    }
                    return super.canRedo();
                }
            };
            final UndoableEdit e2 = namedEdit("Peer 2", true);
            final UndoableEdit e3 = namedEdit("Peer 3", true);
            EditorHistoryMetadataRegistry.registerTransaction(e1, "tx-p1");
            EditorHistoryMetadataRegistry.registerTransaction(e2, "tx-p2");
            EditorHistoryMetadataRegistry.registerTransaction(e3, "tx-p3");

            manager.addEdit(e1);
            SwingUndoBridge.ingress().accept(manager, e1);
            manager.addEdit(e2);
            SwingUndoBridge.ingress().accept(manager, e2);
            manager.undo();
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO);
            manager.addEdit(e3);
            SwingUndoBridge.ingress().accept(manager, e3);

            throwAfterAdd3[0] = true;
            assertEquals(1, drains.size());
            drains.remove(0).run();

            throwAfterAdd3[0] = false;
            final HistorySnapshot snapshot = provider.swingSnapshot(manager, swingResolver);
            assertEquals(2, snapshot.entries().size());
            assertEquals(2, snapshot.position());
            assertEquals(Optional.of("tx-p1"), snapshot.entries().get(0).transactionId());
            assertEquals(Optional.of("tx-p3"), snapshot.entries().get(1).transactionId());
        }
    }

    @Test
    void preEndQueuedUndoOrRedoFailsClosedWhenDrainedAfterEnd() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final UndoManager manager = new UndoManager();

        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("pre-end-uor-observer");
            final List<String> lifecycle = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> lifecycle.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()));
            observer.activate();

            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 97L, () -> Optional.of(swingResolver));
            provider.attachEventBroker(broker);

            final List<PublishedCall> published = new ArrayList<>();
            final List<Runnable> drains = new ArrayList<>();
            try (SwingUndoIngress ingress = new SwingUndoIngress(
                    swingResolver,
                    provider,
                    (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                    drains::add)) {
                ingress.attach();

                final UndoableEdit e1 = namedEdit("PreEnd 1", true);
                final UndoableEdit e2 = namedEdit("PreEnd 2", true);
                manager.addEdit(e1);
                SwingUndoBridge.ingress().accept(manager, e1);
                manager.addEdit(e2);
                SwingUndoBridge.ingress().accept(manager, e2);
                drains.remove(0).run();

                final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
                while (lifecycle.size() < 1 && System.nanoTime() < deadline) {
                    Thread.sleep(10L);
                }
                assertEquals(List.of("on:RECORD:2/2"), lifecycle);
                final int publishedBeforeEnd = published.size();

                // Queue undoOrRedo BEFORE end() so eventState.inProgress() == true, then call end() before drain
                manager.undoOrRedo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
                manager.end();
                assertFalse(manager.isInProgress());

                assertEquals(1, drains.size());
                drains.remove(0).run();

                assertEquals(
                        publishedBeforeEnd,
                        published.size(),
                        "pre-end queued undoOrRedo drained after end() must not publish");
                assertEquals(
                        HistorySnapshot.Availability.UNAVAILABLE,
                        provider.swingSnapshot(manager, swingResolver).availability());
                assertEquals(List.of("on:RECORD:2/2"), lifecycle);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void transientSetLimitShrinkThenGrowBeforeUndoOrRedoPrunesThrowingAndNormalEvictedEdits() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final UndoManager manager = new UndoManager();

        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("transient-limit-uor");
            final List<String> lifecycle = new java.util.concurrent.CopyOnWriteArrayList<>();
            broker.subscribe(
                    observer.key(),
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.On.class,
                    event -> lifecycle.add("on:" + event.kind() + ":" + event.position() + "/" + event.entryCount()));
            observer.activate();

            final EditorHistorySnapshotProvider provider =
                    new EditorHistorySnapshotProvider(Optional::empty, () -> 98L, () -> Optional.of(swingResolver));
            provider.attachEventBroker(broker);

            final List<PublishedCall> published = new ArrayList<>();
            final List<Runnable> drains = new ArrayList<>();
            try (SwingUndoIngress ingress = new SwingUndoIngress(
                    swingResolver,
                    provider,
                    (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                    drains::add)) {
                ingress.attach();

                final boolean[] throwOnAdd = {true};
                final UndoableEdit e1 = new AbstractUndoableEdit() {
                    @Override
                    public String getPresentationName() {
                        return "Throwing 1";
                    }

                    @Override
                    public boolean canUndo() {
                        if (throwOnAdd[0]) {
                            throw new IllegalStateException("transient liveness failure");
                        }
                        return super.canUndo();
                    }

                    @Override
                    public boolean canRedo() {
                        if (throwOnAdd[0]) {
                            throw new IllegalStateException("transient liveness failure");
                        }
                        return super.canRedo();
                    }
                };
                final UndoableEdit e2 = namedEdit("Normal 2", true);
                final UndoableEdit e3 = namedEdit("Normal 3", true);
                EditorHistoryMetadataRegistry.registerTransaction(e1, "tx-tl1");
                EditorHistoryMetadataRegistry.registerTransaction(e2, "tx-tl2");
                EditorHistoryMetadataRegistry.registerTransaction(e3, "tx-tl3");

                manager.addEdit(e1);
                SwingUndoBridge.ingress().accept(manager, e1);
                throwOnAdd[0] = false;
                manager.addEdit(e2);
                SwingUndoBridge.ingress().accept(manager, e2);
                manager.addEdit(e3);
                SwingUndoBridge.ingress().accept(manager, e3);
                drains.remove(0).run();

                // Evict e1 and e2 via setLimit(1), grow limit back to 10, then undoOrRedo()
                manager.setLimit(1);
                manager.setLimit(10);
                manager.undoOrRedo();
                SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO_OR_REDO);
                assertEquals(1, drains.size());
                drains.remove(0).run();

                assertEquals(0L, provider.swingProjectCount());
                assertEquals(
                        CubismOperation.UNDO,
                        published.get(published.size() - 1).operation());
                assertEquals(
                        CubismOperationOrigin.UNDO,
                        published.get(published.size() - 1).origin());

                final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
                while (lifecycle.size() < 2 && System.nanoTime() < deadline) {
                    Thread.sleep(10L);
                }
                assertEquals(List.of("on:RECORD:3/3", "on:MOVE_TO:0/1"), lifecycle);

                final HistorySnapshot snapshot = provider.swingSnapshot(manager, swingResolver);
                assertEquals(1, snapshot.entries().size());
                assertEquals(0, snapshot.position());
                assertEquals(Optional.of("tx-tl3"), snapshot.entries().get(0).transactionId());
                assertEquals(manager.canUndo(), snapshot.canUndo());
                assertEquals(manager.canRedo(), snapshot.canRedo());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    private static UndoableEdit namedEdit(final String name, final boolean significant) {
        return new AbstractUndoableEdit() {
            @Override
            public String getPresentationName() {
                return name;
            }

            @Override
            public boolean isSignificant() {
                return significant;
            }
        };
    }

    @Test
    void swingUndoBridgeEnforcesMaxPendingCapWithConstantTimeCounter() {
        final Object manager = new Object();
        SwingUndoBridge.bind(() -> {});

        for (int i = 0; i < SwingUndoBridge.MAX_PENDING + 10; i++) {
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_UNDO);
        }

        assertEquals(SwingUndoBridge.MAX_PENDING, SwingUndoBridge.pendingCount());
        assertEquals(10L, SwingUndoBridge.overflowCount());
        assertTrue(SwingUndoBridge.hasPending());

        final List<SwingUndoBridge.DrainedEvent> drained = new ArrayList<>();
        final int count = SwingUndoBridge.drain(drained::add);
        assertEquals(SwingUndoBridge.MAX_PENDING, count);
        assertEquals(SwingUndoBridge.MAX_PENDING, drained.size());
        assertEquals(0, SwingUndoBridge.pendingCount());
        assertFalse(SwingUndoBridge.hasPending());

        // Verify unbind clears pending queue and resets counter to zero
        for (int i = 0; i < 5; i++) {
            SwingUndoBridge.ingress().accept(manager, SwingUndoBridge.OP_REDO);
        }
        assertEquals(5, SwingUndoBridge.pendingCount());
        SwingUndoBridge.unbind();
        assertEquals(0, SwingUndoBridge.pendingCount());
        assertFalse(SwingUndoBridge.hasPending());
    }

    @Test
    void endGroupRefreshesSnapshotWithoutPublishingDuplicateOperationAndSkipsSpuriousEvents() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final String endGroupName = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_END_GROUP_ALIAS)
                .memberName();
        final StaticSelector recordingSelector =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_RECORDING_ENABLED_ALIAS);
        final StaticSelector groupActiveSelector =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_GROUP_ACTIVE_ALIAS);

        final byte[] originalBytes = SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal);
        final SwingUndoTransformer transformer = new SwingUndoTransformer(
                List.of(new SwingUndoTransformer.ClassTarget(
                        managerInternal,
                        List.of(
                                new SwingUndoTransformer.MethodTarget(
                                        "addEdit", "(Ljavax/swing/undo/UndoableEdit;)Z", SwingUndoBridge.OP_ADD_EDIT),
                                new SwingUndoTransformer.MethodTarget("undo", "()V", SwingUndoBridge.OP_UNDO),
                                new SwingUndoTransformer.MethodTarget("redo", "()V", SwingUndoBridge.OP_REDO),
                                new SwingUndoTransformer.MethodTarget(
                                        "undoOrRedo", "()V", SwingUndoBridge.OP_UNDO_OR_REDO),
                                new SwingUndoTransformer.MethodTarget(
                                        "discardAllEdits", "()V", SwingUndoBridge.OP_DISCARD_ALL_EDITS),
                                new SwingUndoTransformer.MethodTarget(
                                        endGroupName, "()V", SwingUndoBridge.OP_END_GROUP)),
                        List.of(),
                        new SwingUndoTransformer.RecordingFieldGuard(
                                recordingSelector.ownerInternalName(),
                                recordingSelector.memberName(),
                                recordingSelector.descriptor()))),
                loader,
                VerifiedSwingUndoHookInstaller.CALLBACK_KEY);
        final byte[] patchedBytes = transformer.transform(null, loader, managerInternal, null, null, originalBytes);
        final Class<?> managerClass = loader.define(managerInternal.replace('/', '.'), patchedBytes);
        final UndoManager manager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();
        final Field recordingField = managerClass.getDeclaredField(recordingSelector.memberName());
        recordingField.setAccessible(true);
        final Field groupActiveField = managerClass.getDeclaredField(groupActiveSelector.memberName());
        groupActiveField.setAccessible(true);
        final java.lang.reflect.Method endGroupMethod = managerClass.getDeclaredMethod(endGroupName);

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 88L);
        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();
        System.getProperties().put(VerifiedSwingUndoHookInstaller.CALLBACK_KEY, SwingUndoBridge.ingress());
        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                provider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add)) {
            ingress.attach();

            // Paused addEdit and failing undo/redo must emit nothing
            recordingField.setBoolean(manager, false);
            assertTrue(manager.addEdit(new AbstractUndoableEdit() {}));
            org.junit.jupiter.api.Assertions.assertThrows(javax.swing.undo.CannotUndoException.class, manager::undo);
            org.junit.jupiter.api.Assertions.assertThrows(javax.swing.undo.CannotRedoException.class, manager::redo);
            assertTrue(drains.isEmpty());
            assertTrue(published.isEmpty());

            // Normal edit
            recordingField.setBoolean(manager, true);
            assertTrue(manager.addEdit(new AbstractUndoableEdit() {}));
            drains.remove(0).run();
            assertEquals(1L, ingress.publishedCount());
            assertEquals(1, provider.swingSnapshot(manager, swingResolver).position());

            // Simulate active group transaction (a = true) where child edit triggers drain before commit
            groupActiveField.setBoolean(manager, true);
            assertTrue(manager.addEdit(new AbstractUndoableEdit() {}));
            drains.remove(0).run();
            assertEquals(2L, ingress.publishedCount());

            final HistorySnapshot duringGroup = provider.swingSnapshot(manager, swingResolver);
            assertFalse(duringGroup.canUndo(), "host canUndo() is false during active group");
            assertEquals(2, duringGroup.position(), "position must not collapse to 0 during active group");

            // Commit group via verified end-group method -> refreshes snapshot without publishing a new CubismOperation
            final long observationsBeforeCommit = provider.swingObservationCount();
            endGroupMethod.invoke(manager);
            assertEquals(1, drains.size(), "end-group commit must schedule an event-driven drain");
            drains.remove(0).run();

            assertEquals(
                    observationsBeforeCommit + 1L,
                    provider.swingObservationCount(),
                    "end-group commit must trigger a snapshot observation");
            assertEquals(2L, ingress.publishedCount(), "end-group commit must not publish a duplicate operation");
            final HistorySnapshot afterCommit = provider.swingSnapshot(manager, swingResolver);
            assertTrue(afterCommit.canUndo(), "canUndo must be restored after end-group commit");
            assertEquals(2, afterCommit.position());
        } finally {
            System.getProperties().remove(VerifiedSwingUndoHookInstaller.CALLBACK_KEY);
        }
    }

    @Test
    void bridgeEntryResolvesNativeOperationsAndRealSubjectsAndFallsBackConservatively() {
        final HistoryEntryDetail artMeshOpacity =
                nativePropertyDetail("ART_MESH", "ArtMesh_Face", "opacity", "1.0", "0.5");
        final NativeHistoryOperations.Resolution artMeshRes =
                SwingUndoIngress.resolveEntry("SWING.BRIDGE", artMeshOpacity);
        assertEquals(CubismOperation.SET_DRAWABLE_OPACITY, artMeshRes.operation());
        assertEquals(Optional.of("ArtMesh_Face"), artMeshRes.subjectId());

        final HistoryEntryDetail warpPoints =
                nativePropertyDetail("WARP_DEFORMER", "Warp_Head", "controlPointPositions", "before", "after");
        final NativeHistoryOperations.Resolution warpRes = SwingUndoIngress.resolveEntry("SWING.BRIDGE", warpPoints);
        assertEquals(CubismOperation.REPLACE_WARP_DEFORMER_GRID, warpRes.operation());
        assertEquals(Optional.of("Warp_Head"), warpRes.subjectId());

        final HistoryEntryDetail paramValue = nativePropertyDetail("PARAMETER", "ParamAngleX", "value", "0.0", "15.0");
        final NativeHistoryOperations.Resolution paramRes = SwingUndoIngress.resolveEntry("SWING.BRIDGE", paramValue);
        assertEquals(CubismOperation.SET_PARAMETER_VALUE, paramRes.operation());
        assertEquals(Optional.of("ParamAngleX"), paramRes.subjectId());

        final HistoryEntryDetail partOpacity = nativePropertyDetail("PART", "Part_Hair", "opacity", "1.0", "0.25");
        final NativeHistoryOperations.Resolution partRes = SwingUndoIngress.resolveEntry("SWING.BRIDGE", partOpacity);
        assertEquals(CubismOperation.SET_PART_OPACITY, partRes.operation());
        assertEquals(Optional.of("Part_Hair"), partRes.subjectId());

        // Undecoded or generic native detail falls back to UPDATE_EDITOR_UI_STATE (never EXECUTE_EDITOR_COMMAND)
        final HistoryEntryDetail genericNative = HistoryEntryDetail.labelOnly("Generic Native");
        final NativeHistoryOperations.Resolution genericRes =
                SwingUndoIngress.resolveEntry("SWING.BRIDGE", genericNative);
        assertEquals(CubismOperation.UPDATE_EDITOR_UI_STATE, genericRes.operation());
        assertEquals(Optional.of("SWING.BRIDGE"), genericRes.subjectId());

        final NativeHistoryOperations.Resolution nullRes = SwingUndoIngress.resolveEntry("SWING.BRIDGE", null);
        assertEquals(CubismOperation.UPDATE_EDITOR_UI_STATE, nullRes.operation());
        assertEquals(Optional.of("SWING.BRIDGE"), nullRes.subjectId());
    }

    @Test
    void bridgeWrapperWithNativeDecoderPublishesHostLabelAndPreservesFallbackSafety() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager swingManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final StaticSelector bridgeClassSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS);
        final StaticSelector bridgeWrappedFieldSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS);
        final String wrappedDescriptor = bridgeWrappedFieldSel.descriptor();
        final String wrappedInternal = wrappedDescriptor.substring(1, wrappedDescriptor.length() - 1);

        final Class<?> acUndoableClass = defineEmptyClass(loader, wrappedInternal);
        final Class<?> bridgeWrapperClass = defineBridgeWrapperClass(
                loader, bridgeClassSel.ownerInternalName(), bridgeWrappedFieldSel.memberName(), wrappedDescriptor);

        final StaticSelector acUndoableClassSel = new StaticSelector(
                "test.ac-undoable",
                "cubism.editor-history.semantic.undoable.class",
                StaticSelector.Kind.CLASS,
                wrappedInternal,
                "",
                "",
                0,
                0);
        final VerifiedMemberResolver nativeResolver = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(
                        dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                java.util.Map.of(
                        dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract.CAPABILITY_ID,
                        List.of()),
                List.of(acUndoableClassSel),
                loader);

        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();
        final EditorHistorySnapshotProvider snapshotProvider =
                new EditorHistorySnapshotProvider(Optional::empty, () -> 11L);

        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                snapshotProvider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add,
                new dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry(),
                () -> Optional.of(nativeResolver))) {
            ingress.attach();

            final Object nativeUndoable =
                    acUndoableClass.getDeclaredConstructor().newInstance();
            final UndoableEdit bridgeWrapper =
                    instantiateWrapper(bridgeWrapperClass, bridgeWrappedFieldSel.memberName(), nativeUndoable);
            swingManager.addEdit(bridgeWrapper);
            SwingUndoBridge.ingress().accept(swingManager, bridgeWrapper);
            drains.remove(0).run();

            assertEquals(1, published.size());
            // Generic ACUndoable decodes to DOCUMENT fallback -> UPDATE_EDITOR_UI_STATE (never EXECUTE_EDITOR_COMMAND)
            // while normalizing the bridge label to the declared SWING.BRIDGE domain token instead of leaking raw host
            // text.
            assertEquals(
                    CubismOperation.UPDATE_EDITOR_UI_STATE, published.get(0).operation());
            assertEquals(Optional.of("SWING.BRIDGE"), published.get(0).subjectId());
            assertEquals(Optional.of("SWING.BRIDGE"), published.get(0).label());
        }
    }

    @Test
    void bridgeWrapperWithLazyPropertyUndoDecodesFullAtAddEditTipAndUpgradesSnapshotAfterUndo() throws Exception {
        final VerifiedMemberResolver swingResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                Map.of(
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS, List.of(),
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of()),
                List.of(
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS,
                                EditorTestFixtures.internal(IngressTestUndoManager.class)),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS,
                                IngressTestUndoManager.class,
                                "editsList",
                                "()Ljava/util/List;"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.MANAGER_CAN_UNDO_ALIAS,
                                IngressTestUndoManager.class,
                                "canUndo",
                                "()Z"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.MANAGER_CAN_REDO_ALIAS,
                                IngressTestUndoManager.class,
                                "canRedo",
                                "()Z"),
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS,
                                EditorTestFixtures.internal(IngressBridgeWrapperEdit.class)),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS,
                                EditorTestFixtures.internal(IngressBridgeWrapperEdit.class),
                                "a",
                                "L" + EditorTestFixtures.internal(IngressPropertyUndo.class) + ";",
                                StaticSelector.ACCESS_PUBLIC)),
                SwingUndoIngressTest.class.getClassLoader());

        final VerifiedMemberResolver nativeResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                Map.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID, List.of()),
                List.of(
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.property.class",
                                EditorTestFixtures.internal(IngressPropertyUndo.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.name",
                                IngressPropertyUndo.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.object",
                                IngressPropertyUndo.class,
                                "getObj",
                                "()Ljava/lang/Object;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.property",
                                IngressPropertyUndo.class,
                                "getProperty",
                                "()Lkotlin/reflect/KMutableProperty1;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.can-redo",
                                IngressPropertyUndo.class,
                                "getCanRedo",
                                "()Z"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.previous",
                                IngressPropertyUndo.class,
                                "getPrevValue",
                                "()Ljava/lang/Object;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.post",
                                IngressPropertyUndo.class,
                                "getPostValue",
                                "()Ljava/lang/Object;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.parameter-source.class",
                                EditorTestFixtures.internal(IngressParamSource.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-model.parameter-source.id",
                                IngressParamSource.class,
                                "getId",
                                EditorTestFixtures.desc(IngressHostId.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-model.parameter-source.name",
                                IngressParamSource.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        EditorTestFixtures.method(
                                "cubism.editor-model.id.value",
                                IngressHostId.class,
                                "getValue",
                                "()Ljava/lang/String;")),
                SwingUndoIngressTest.class.getClassLoader());

        final IngressTestUndoManager swingManager = new IngressTestUndoManager();
        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();
        final EditorHistorySnapshotProvider snapshotProvider =
                new EditorHistorySnapshotProvider(() -> Optional.of(nativeResolver), () -> 11L);

        try (NativeHistoryDecoderRegistry nativeDecoders = new NativeHistoryDecoderRegistry();
                SwingUndoIngress ingress = new SwingUndoIngress(
                        swingResolver,
                        snapshotProvider,
                        (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                        drains::add,
                        nativeDecoders,
                        () -> Optional.of(nativeResolver))) {
            ingress.attach();

            final KMutableProperty1<IngressParamSource, String> nameProp =
                    new TestKotlinMutableProperty<>("name", IngressParamSource::getName);

            // 1) ADD_EDIT_TIP via SwingUndoIngress decodes bridged lazy PropertyUndo directly to FULL
            final IngressParamSource tipParam = new IngressParamSource(new IngressHostId("ParamTip"), "TipAfter");
            final IngressBridgeWrapperEdit tipBridge =
                    new IngressBridgeWrapperEdit(new IngressPropertyUndo("Rename", tipParam, nameProp, "TipBefore"));
            swingManager.addEdit(tipBridge);
            SwingUndoBridge.ingress().accept(swingManager, tipBridge);
            drains.remove(0).run();

            final SwingUndoDecoderRegistry.SwingDecodeResult tipObserved =
                    EditorHistoryMetadataRegistry.observedSwing(tipBridge).orElseThrow();
            assertEquals(HistoryAction.DetailLevel.FULL, tipObserved.detail().detailLevel());
            assertFalse(tipObserved.lazyPostStatePending());
            assertEquals(
                    Optional.of("TipBefore"),
                    tipObserved.detail().changes().get(0).before());
            assertEquals(
                    Optional.of("TipAfter"),
                    tipObserved.detail().changes().get(0).after());

            // 2) Pre-existing bridged edit projected via SNAPSHOT_PROJECTION caches PARTIAL(lazyPostStatePending=true),
            // then upgrades to FULL once undo() runs and SwingUndoIngress bumps SWING_UNDO_GENERATION
            final IngressParamSource snapParam = new IngressParamSource(new IngressHostId("ParamSnap"), "SnapAfter");
            final IngressBridgeWrapperEdit snapBridge =
                    new IngressBridgeWrapperEdit(new IngressPropertyUndo("Rename", snapParam, nameProp, "SnapBefore"));
            swingManager.addEdit(snapBridge);

            final HistorySnapshot beforeUndo = snapshotProvider.swingSnapshot(swingManager, swingResolver);
            assertEquals(2, beforeUndo.entries().size());
            final HistoryEntryDetail snapBeforeUndo =
                    beforeUndo.entries().get(1).detail();
            assertEquals(HistoryAction.DetailLevel.PARTIAL, snapBeforeUndo.detailLevel());
            assertEquals(Optional.of("history.detail.post-state-unavailable"), snapBeforeUndo.degradationCode());
            assertTrue(EditorHistoryMetadataRegistry.observedSwing(snapBridge)
                    .orElseThrow()
                    .lazyPostStatePending());

            swingManager.undo();
            SwingUndoBridge.ingress().accept(swingManager, SwingUndoBridge.OP_UNDO);
            drains.remove(0).run();

            final HistorySnapshot afterUndo = snapshotProvider.swingSnapshot(swingManager, swingResolver);
            final HistoryEntryDetail snapAfterUndo = afterUndo.entries().get(1).detail();
            assertEquals(HistoryAction.DetailLevel.FULL, snapAfterUndo.detailLevel());
            assertTrue(snapAfterUndo.degradationCode().isEmpty());
            assertEquals(
                    Optional.of("SnapBefore"), snapAfterUndo.changes().get(0).before());
            assertEquals(
                    Optional.of("SnapAfter"), snapAfterUndo.changes().get(0).after());
            assertFalse(EditorHistoryMetadataRegistry.observedSwing(snapBridge)
                    .orElseThrow()
                    .lazyPostStatePending());
        }
    }

    @Test
    void compoundAndManagerResolveRecursivelyAcrossSwingAndNativeChildrenAndGuardLimits() {
        // 1) 4-level nested SWING.COMPOUND / SWING.MANAGER with Tier-2 Swing target preserves shared subjectId
        final HistoryEntryDetail level4Swing = groupDetail(
                "SWING.COMPOUND",
                false,
                groupDetail(
                        "SWING.MANAGER",
                        false,
                        groupDetail(
                                "SWING.COMPOUND",
                                false,
                                groupDetail("SWING.COMPOUND", false, detailWithTarget("PHYSICS_SETTINGS")))));
        final NativeHistoryOperations.Resolution swingNestedRes =
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", level4Swing);
        assertEquals(CubismOperation.UPDATE_PHYSICS_SETTINGS, swingNestedRes.operation());
        assertEquals(Optional.of("id-1"), swingNestedRes.subjectId());

        // 2) Tier-1 domain target types inside nested SWING.MANAGER resolve semantically
        final HistoryEntryDetail tier1Physics = new HistoryEntryDetail(
                "SWING.PHYSICS",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("SWING.PHYSICS", Optional.empty(), Optional.empty())),
                List.of(),
                Optional.empty(),
                Optional.of("history.swing.tier1-projected"));
        final HistoryEntryDetail tier1Atlas = new HistoryEntryDetail(
                "SWING.ATLAS_EDITOR",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("SWING.ATLAS_EDITOR", Optional.empty(), Optional.empty())),
                List.of(),
                Optional.empty(),
                Optional.of("history.swing.tier1-projected"));
        assertEquals(
                CubismOperation.UPDATE_PHYSICS_SETTINGS,
                SwingUndoIngress.resolveOperation("SWING.MANAGER", groupDetail("SWING.MANAGER", false, tier1Physics)));
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                SwingUndoIngress.resolveOperation(
                        "SWING.COMPOUND",
                        groupDetail("SWING.COMPOUND", false, groupDetail("SWING.MANAGER", false, tier1Atlas))));

        // 3) Nested compound containing unwrapped native bridge leaves (shared subject vs distinct subjects)
        final HistoryEntryDetail nativeMesh1 = nativePropertyDetail("ART_MESH", "ArtMesh_1", "opacity", "1.0", "0.5");
        final HistoryEntryDetail nativeMesh1Again =
                nativePropertyDetail("ART_MESH", "ArtMesh_1", "opacity", "0.5", "0.2");
        final HistoryEntryDetail nativeMesh2 = nativePropertyDetail("ART_MESH", "ArtMesh_2", "opacity", "1.0", "0.5");

        final HistoryEntryDetail nestedSameNativeSubject = groupDetail(
                "SWING.COMPOUND", false, groupDetail("SWING.MANAGER", false, nativeMesh1, nativeMesh1Again));
        final NativeHistoryOperations.Resolution sameNativeRes =
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", nestedSameNativeSubject);
        assertEquals(CubismOperation.SET_DRAWABLE_OPACITY, sameNativeRes.operation());
        assertEquals(Optional.of("ArtMesh_1"), sameNativeRes.subjectId());

        final HistoryEntryDetail nestedDistinctNativeSubjects = groupDetail(
                "SWING.COMPOUND",
                false,
                groupDetail("SWING.MANAGER", false, nativeMesh1),
                groupDetail("SWING.COMPOUND", false, nativeMesh2));
        final NativeHistoryOperations.Resolution distinctNativeRes =
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", nestedDistinctNativeSubjects);
        assertEquals(CubismOperation.SET_DRAWABLE_OPACITY, distinctNativeRes.operation());
        assertEquals(Optional.empty(), distinctNativeRes.subjectId());

        // 4) Truncated group conservatively falls back to UPDATE_EDITOR_UI_STATE
        final HistoryEntryDetail truncatedCompound = groupDetail(
                "SWING.COMPOUND", false, groupDetail("SWING.MANAGER", true, detailWithTarget("PHYSICS_SETTINGS")));
        final NativeHistoryOperations.Resolution truncatedRes =
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", truncatedCompound);
        assertEquals(CubismOperation.UPDATE_EDITOR_UI_STATE, truncatedRes.operation());
        assertEquals(Optional.of("SWING.COMPOUND"), truncatedRes.subjectId());

        // 5) Mixed conflicting operations fall back to UPDATE_EDITOR_UI_STATE
        final HistoryEntryDetail mixedCompound = groupDetail(
                "SWING.COMPOUND", false, detailWithTarget("PHYSICS_SETTINGS"), detailWithTarget("ATLAS_ITEM"));
        assertEquals(
                CubismOperation.UPDATE_EDITOR_UI_STATE,
                SwingUndoIngress.resolveOperation("SWING.COMPOUND", mixedCompound));

        final HistoryEntryDetail mixedNativeCompound = groupDetail(
                "SWING.COMPOUND", false, nativeMesh1, nativePropertyDetail("PART", "Part_1", "opacity", "1.0", "0.0"));
        assertEquals(
                CubismOperation.UPDATE_EDITOR_UI_STATE,
                SwingUndoIngress.resolveOperation("SWING.COMPOUND", mixedNativeCompound));

        // 6) Depth limit (> 8) and node limit (> 128) conservatively fall back without stack overflow
        HistoryEntryDetail tooDeep = detailWithTarget("PHYSICS_SETTINGS");
        for (int depth = 0; depth < 12; depth++) {
            tooDeep = groupDetail("SWING.COMPOUND", false, tooDeep);
        }
        assertEquals(
                CubismOperation.UPDATE_EDITOR_UI_STATE, SwingUndoIngress.resolveOperation("SWING.COMPOUND", tooDeep));

        final List<HistoryEntryDetail> childLeaves = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            childLeaves.add(detailWithTarget("PHYSICS_SETTINGS"));
        }
        final HistoryEntryDetail subgroup = new HistoryEntryDetail(
                "SWING.COMPOUND",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), childLeaves.size(), childLeaves, false)),
                Optional.empty());
        final HistoryEntryDetail oversizedCompound =
                groupDetail("SWING.COMPOUND", false, subgroup, subgroup, subgroup, subgroup, subgroup);
        assertEquals(
                CubismOperation.UPDATE_EDITOR_UI_STATE,
                SwingUndoIngress.resolveOperation("SWING.COMPOUND", oversizedCompound));
    }

    @Test
    void compoundAndManagerShareExternalizedCombinationRulesAndEnforceSafetyGuards() {
        // 1. Animation attribute + track folds to UPDATE_ANIMATION_ATTRIBUTE in both SWING.COMPOUND and SWING.MANAGER
        final HistoryEntryDetail animCompound =
                groupDetail("SWING.COMPOUND", false, detailWithTarget("MOVIE_ATTR"), detailWithTarget("MOVIE_TRACK"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, Optional.of("id-1")),
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", animCompound));
        final HistoryEntryDetail animManager =
                groupDetail("SWING.MANAGER", false, detailWithTarget("ANIME_ATTR"), detailWithTarget("MOVIE_EFFECT"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, Optional.of("id-1")),
                SwingUndoIngress.resolveEntry("SWING.MANAGER", animManager));

        // 2. PART compositing / name + properties fold to UPDATE_PART_PROPERTIES
        final HistoryEntryDetail partCompositingAndProps = groupDetail(
                "SWING.COMPOUND",
                false,
                nativePropertyDetail("PART", "Part_1", "useOffscreen", "false", "true"),
                nativePropertyDetail("PART", "Part_1", "defaultOrder", "1", "2"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("Part_1")),
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", partCompositingAndProps));

        final HistoryEntryDetail partNameAndCompositing = groupDetail(
                "SWING.MANAGER",
                false,
                nativePropertyDetail("PART", "Part_1", "name", "Old", "New"),
                nativePropertyDetail("PART", "Part_1", "colorComposition", "NORMAL", "MULTIPLY"));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PART_PROPERTIES, Optional.of("Part_1")),
                SwingUndoIngress.resolveEntry("SWING.MANAGER", partNameAndCompositing));

        // 3. ART_MESH clip masks / visible / locked + properties fold to UPDATE_DRAWABLE_PROPERTIES
        final HistoryEntryDetail clipAndProps = groupDetail(
                "SWING.COMPOUND",
                false,
                nativePropertyDetail("ART_MESH", "Mesh_1", "clippingMasks", "[]", "[\"Mask_1\"]"),
                nativePropertyDetail("ART_MESH", "Mesh_1", "culling", "false", "true"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("Mesh_1")),
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", clipAndProps));

        final HistoryEntryDetail visibleAndLocked = groupDetail(
                "SWING.MANAGER",
                false,
                nativePropertyDetail("ART_MESH", "Mesh_1", "visible", "true", "false"),
                nativePropertyDetail("ART_MESH", "Mesh_1", "locked", "false", "true"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("Mesh_1")),
                SwingUndoIngress.resolveEntry("SWING.MANAGER", visibleAndLocked));

        // 4. ART_PATH multi-field combinations fold to UPDATE_DRAWABLE_PROPERTIES
        final HistoryEntryDetail artPathMultiField = groupDetail(
                "SWING.COMPOUND",
                false,
                nativePropertyDetail("ART_PATH", "Path_1", "opacity", "1.0", "0.5"),
                nativePropertyDetail("ART_PATH", "Path_1", "brushGuid", "brush-a", "brush-b"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("Path_1")),
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", artPathMultiField));

        // 5. Existing rotation deformer base angle + form combination behavior is preserved
        final HistoryEntryDetail rotationFormCompound = groupDetail(
                "SWING.COMPOUND",
                false,
                nativePropertyDetail("ROTATION_DEFORMER", "Rot_1", "angle", "0.0", "15.0"),
                nativePropertyDetail("ROTATION_DEFORMER", "Rot_1", "scale", "1.0", "1.2"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.REPLACE_ROTATION_DEFORMER_FORM, Optional.of("Rot_1")),
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", rotationFormCompound));

        // 6. Single-subject, single-target-type SET_HIERARCHY_PARENT folds safely, while cross-subject/type stays
        // generic
        final HistoryEntryDetail sameSubjectHierarchyFold = groupDetail(
                "SWING.COMPOUND",
                false,
                nativePropertyDetail("ART_MESH", "Mesh_1", "targetDeformer", "Warp_1", "Warp_2"),
                nativePropertyDetail("ART_MESH", "Mesh_1", "culling", "false", "true"));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_DRAWABLE_PROPERTIES, Optional.of("Mesh_1")),
                SwingUndoIngress.resolveEntry("SWING.COMPOUND", sameSubjectHierarchyFold));

        final HistoryEntryDetail crossSubjectHierarchyFold = groupDetail(
                "SWING.COMPOUND",
                false,
                nativePropertyDetail("ART_MESH", "Mesh_1", "targetDeformer", "Warp_1", "Warp_2"),
                nativePropertyDetail("ART_MESH", "Mesh_1", "culling", "false", "true"),
                nativePropertyDetail("ART_MESH", "Mesh_2", "culling", "false", "true"));
        assertEquals(
                CubismOperation.UPDATE_EDITOR_UI_STATE,
                SwingUndoIngress.resolveOperation("SWING.COMPOUND", crossSubjectHierarchyFold));

        // 7. Native-leaf-guarded REBIND_ARTMESH_TEXTURE_INPUT is blocked in Swing compound resolution
        final HistoryEntryDetail removeTextureInput = new HistoryEntryDetail(
                "Remove",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("MODEL_IMAGE_INPUT", Optional.of("Img_1"), Optional.of("Img_1"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.REMOVE,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail addTextureInput = new HistoryEntryDetail(
                "Add",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("MODEL_IMAGE_INPUT", Optional.of("Img_1"), Optional.of("Img_1"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.ADD,
                        Optional.of(0),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                Optional.empty(),
                Optional.empty());
        final HistoryEntryDetail textureRebindCompound =
                groupDetail("SWING.COMPOUND", false, removeTextureInput, addTextureInput);
        assertEquals(
                CubismOperation.UPDATE_EDITOR_UI_STATE,
                SwingUndoIngress.resolveOperation("SWING.COMPOUND", textureRebindCompound));
    }

    @Test
    void coalescedUndoAndRedoInSameBatchPreservesFullLazyPrimitiveAfterState() throws Exception {
        final DynamicLoader loader = new DynamicLoader();
        final VerifiedMemberResolver swingResolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();

        final String managerInternal = swingResolver
                .verifiedSelector(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                .ownerInternalName();
        final Class<?> managerClass = loader.define(
                managerInternal.replace('/', '.'),
                SwingUndoTransformerTest.generateSwingUndoManagerClass(managerInternal));
        final UndoManager movieManager =
                (UndoManager) managerClass.getDeclaredConstructor().newInstance();

        final StaticSelector classSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_CLASS_ALIAS);
        final StaticSelector trackFieldSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_TRACK_ALIAS);
        final StaticSelector beforeStartSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_START_ALIAS);
        final StaticSelector beforeDurSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_DURATION_ALIAS);
        final StaticSelector beforeOffsetSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_OFFSET_ALIAS);
        final StaticSelector afterStartSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_START_ALIAS);
        final StaticSelector afterDurSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_DURATION_ALIAS);
        final StaticSelector afterOffsetSel =
                swingResolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_OFFSET_ALIAS);

        final Class<?> boundsEditClass = defineMovieBoundsEditClass(
                loader,
                classSel.ownerInternalName(),
                List.of(
                        trackFieldSel,
                        beforeStartSel,
                        beforeDurSel,
                        beforeOffsetSel,
                        afterStartSel,
                        afterDurSel,
                        afterOffsetSel));
        final UndoableEdit boundsEdit =
                (UndoableEdit) boundsEditClass.getDeclaredConstructor().newInstance();
        setDeclaredField(boundsEdit, beforeStartSel.memberName(), 10);
        setDeclaredField(boundsEdit, beforeOffsetSel.memberName(), 20);
        setDeclaredField(boundsEdit, beforeDurSel.memberName(), 30);

        // Edit is already on the Swing stack prior to undo(); first snapshot projection caches PARTIAL
        movieManager.addEdit(boundsEdit);

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 99L);
        final List<PublishedCall> published = new ArrayList<>();
        final List<Runnable> drains = new ArrayList<>();

        try (SwingUndoIngress ingress = new SwingUndoIngress(
                swingResolver,
                provider,
                (op, origin, subject, label) -> published.add(new PublishedCall(op, origin, subject, label)),
                drains::add)) {
            ingress.attach();

            final HistorySnapshot preUndoSnap = provider.swingSnapshot(movieManager, swingResolver);
            assertEquals(1, preUndoSnap.entries().size());
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL,
                    preUndoSnap.entries().get(0).detail().detailLevel());
            assertTrue(preUndoSnap
                    .entries()
                    .get(0)
                    .detail()
                    .changes()
                    .get(0)
                    .after()
                    .isEmpty());

            // Simulate undo() populating after fields + firing synchronous OP_LAZY_PRIMITIVE_POPULATED hook,
            // followed immediately by redo() in the SAME drain batch (so canRedo() is false at drain time)
            setDeclaredField(boundsEdit, afterStartSel.memberName(), 41);
            setDeclaredField(boundsEdit, afterOffsetSel.memberName(), 51);
            setDeclaredField(boundsEdit, afterDurSel.memberName(), 61);
            movieManager.undo();
            SwingUndoBridge.ingress().accept(boundsEdit, SwingUndoBridge.OP_LAZY_PRIMITIVE_POPULATED);
            assertTrue(drains.isEmpty(), "OP_LAZY_PRIMITIVE_POPULATED must not schedule an async drain");
            SwingUndoBridge.ingress().accept(movieManager, SwingUndoBridge.OP_UNDO);

            movieManager.redo();
            assertFalse(boundsEdit.canRedo(), "canRedo() is false after redo()");
            SwingUndoBridge.ingress().accept(movieManager, SwingUndoBridge.OP_REDO);

            assertEquals(1, drains.size(), "UNDO and REDO in the same batch must coalesce into one drain");
            drains.remove(0).run();

            final HistorySnapshot postCoalescedSnap = provider.swingSnapshot(movieManager, swingResolver);
            assertEquals(1, postCoalescedSnap.entries().size());
            assertEquals(1, postCoalescedSnap.position());
            assertTrue(postCoalescedSnap.canUndo());
            assertFalse(postCoalescedSnap.canRedo());
            final HistoryEntryDetail detail = postCoalescedSnap.entries().get(0).detail();
            assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
            assertEquals(
                    Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "10", "20", "30")),
                    detail.changes().get(0).before());
            assertEquals(
                    Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "41", "51", "61")),
                    detail.changes().get(0).after());
        }
    }

    private static Class<?> defineMovieBoundsEditClass(
            final DynamicLoader loader, final String internalName, final List<StaticSelector> fields) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/AbstractUndoableEdit", null);
        for (final StaticSelector field : fields) {
            final String descriptor = field.descriptor().startsWith("L") ? "Ljava/lang/Object;" : field.descriptor();
            cw.visitField(Opcodes.ACC_PUBLIC, field.memberName(), descriptor, null, null)
                    .visitEnd();
        }
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/AbstractUndoableEdit", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static void setDeclaredField(final Object target, final String fieldName, final Object value)
            throws Exception {
        final Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static HistoryEntryDetail nativePropertyDetail(
            final String targetType,
            final String targetId,
            final String property,
            final String before,
            final String after) {
        return new HistoryEntryDetail(
                "Native Edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(HistoryChange.set(0, property, before, after)),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail groupDetail(
            final String summary, final boolean truncated, final HistoryEntryDetail... children) {
        boolean effectiveTruncated = truncated;
        boolean allFull = !truncated && children.length > 0;
        for (final HistoryEntryDetail child : children) {
            if (child.detailLevel() != HistoryAction.DetailLevel.FULL) {
                allFull = false;
            }
            if (child.group().map(HistoryGroup::truncated).orElse(false)) {
                effectiveTruncated = true;
                allFull = false;
            }
        }
        return new HistoryEntryDetail(
                summary,
                allFull ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), children.length, List.of(children), effectiveTruncated)),
                allFull ? Optional.empty() : Optional.of("history.swing.compound-partial"));
    }

    private static HistoryEntryDetail detailWithTarget(final String targetType) {
        return new HistoryEntryDetail(
                "SWING.TEST",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of("id-1"), Optional.empty())),
                List.of(HistoryChange.set(0, "state", "before", "after")),
                Optional.empty(),
                Optional.empty());
    }

    private static Class<?> defineEmptyClass(final DynamicLoader loader, final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineBridgeWrapperClass(
            final DynamicLoader loader,
            final String internalName,
            final String fieldName,
            final String fieldDescriptor) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "javax/swing/undo/AbstractUndoableEdit", null);
        cw.visitField(Opcodes.ACC_PUBLIC, fieldName, fieldDescriptor, null, null)
                .visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "javax/swing/undo/AbstractUndoableEdit", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "getPresentationName", "()Ljava/lang/String;", null, null);
        mv.visitCode();
        mv.visitLdcInsn("Bridged Native Edit");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static UndoableEdit instantiateWrapper(
            final Class<?> wrapperClass, final String fieldName, final Object wrapped) throws Exception {
        final UndoableEdit wrapper =
                (UndoableEdit) wrapperClass.getDeclaredConstructor().newInstance();
        final Field field = wrapperClass.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(wrapper, wrapped);
        return wrapper;
    }

    private record PublishedCall(
            CubismOperation operation,
            CubismOperationOrigin origin,
            Optional<String> subjectId,
            Optional<String> label) {}

    private static final class DynamicLoader extends ClassLoader {
        DynamicLoader() {
            super(SwingUndoIngressTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }

    public static final class IngressTestUndoManager extends UndoManager {
        public List<UndoableEdit> editsList() {
            return List.copyOf(edits);
        }

        @Override
        public synchronized boolean canUndo() {
            return super.canUndo();
        }

        @Override
        public synchronized boolean canRedo() {
            return super.canRedo();
        }
    }

    public static final class IngressHostId {
        private final String value;

        IngressHostId(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class IngressParamSource {
        private final IngressHostId id;
        private final String name;

        IngressParamSource(final IngressHostId id, final String name) {
            this.id = id;
            this.name = name;
        }

        public IngressHostId getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public static final class IngressPropertyUndo {
        private final String name;
        private final IngressParamSource obj;
        private final KMutableProperty1<IngressParamSource, String> property;
        private final String prevValue;
        private String postValue;
        private boolean canRedo;

        IngressPropertyUndo(
                final String name,
                final IngressParamSource obj,
                final KMutableProperty1<IngressParamSource, String> property,
                final String prevValue) {
            this.name = name;
            this.obj = obj;
            this.property = property;
            this.prevValue = prevValue;
            this.postValue = prevValue;
            this.canRedo = false;
        }

        public String getName() {
            return name;
        }

        public Object getObj() {
            return obj;
        }

        public KMutableProperty1<?, ?> getProperty() {
            return property;
        }

        public boolean getCanRedo() {
            return canRedo;
        }

        public Object getPrevValue() {
            return prevValue;
        }

        public Object getPostValue() {
            return postValue;
        }

        void performUndo() {
            this.postValue = obj.getName();
            this.canRedo = true;
        }

        void performRedo() {
            this.canRedo = false;
        }
    }

    public static final class IngressBridgeWrapperEdit extends AbstractUndoableEdit {
        public final IngressPropertyUndo a;

        IngressBridgeWrapperEdit(final IngressPropertyUndo wrapped) {
            this.a = wrapped;
        }

        @Override
        public void undo() {
            super.undo();
            a.performUndo();
        }

        @Override
        public void redo() {
            super.redo();
            a.performRedo();
        }

        @Override
        public boolean canUndo() {
            return !a.getCanRedo();
        }

        @Override
        public boolean canRedo() {
            return a.getCanRedo();
        }

        @Override
        public String getPresentationName() {
            return "Bridged Property Edit";
        }
    }
}
