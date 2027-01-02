package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationResourceSelectorContract;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EditorAnimationModelReplacementServiceTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void resetCapabilities() {
        EditorAnimationModelReplacementService.resetOffEdtPreloadCapabilityForTests();
        FakeLinkedModel.resetHooks();
        FakeReloadContextCompanion.resetHooks();
    }

    @Test
    void replaceModelOnTrackPreloadsOffEdtWithSingleUpdateMapOnExecuteAndRedo() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final Path freshCmo3 = tempDir.resolve("fresh-model.cmo3");
        writeValidCmo3(freshCmo3, 64);
        final FakeLinkedModel previousRef = host.initialModelRef;

        final AtomicReference<Boolean> constructedOnEdt = new AtomicReference<>();
        final AtomicReference<Boolean> preloadedOnEdt = new AtomicReference<>();
        final AtomicBoolean edtResponsiveDuringPreload = new AtomicBoolean(false);
        FakeLinkedModel.onConstruct = () -> constructedOnEdt.set(SwingUtilities.isEventDispatchThread());
        FakeLinkedModel.onReload = (model, onEdt) -> {
            preloadedOnEdt.set(onEdt);
            if (!onEdt) {
                try {
                    SwingUtilities.invokeAndWait(() -> edtResponsiveDuringPreload.set(true));
                } catch (Exception e) {
                    throw new RuntimeException("EDT was blocked during off-EDT preload", e);
                }
            }
        };

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final AnimationResourceLifecycleEvents lifecycleEvents = new AnimationResourceLifecycleEvents();
        lifecycleEvents.attachEventBroker(broker);
        final RuntimeEventBroker.Owner owner = broker.admit("replace.model.service.test");
        final List<String> phases = new ArrayList<>();
        broker.subscribe(
                owner.key(),
                AnimationResourceLifecycleEvent.BeforeVeto.class,
                event -> phases.add("BeforeVeto:" + event.operation()));
        broker.subscribe(
                owner.key(),
                AnimationResourceLifecycleEvent.Before.class,
                event -> phases.add("Before:" + event.operation()));
        broker.subscribe(
                owner.key(), AnimationResourceLifecycleEvent.On.class, event -> phases.add("On:" + event.operation()));
        broker.subscribe(
                owner.key(),
                AnimationResourceLifecycleEvent.After.class,
                event -> phases.add("After:" + event.operation() + ":" + event.succeeded()));
        owner.activate();

        assertFalse(SwingUtilities.isEventDispatchThread(), "test must invoke service off the EDT");
        try (EditorAnimationModelReplacementService service =
                new EditorAnimationModelReplacementService(host.buildResolver("5.3.05"), null, lifecycleEvents)) {
            service.replaceModelOnTrack(host.sceneDoc, host.animation, host.modelTrack, freshCmo3.toFile());
        }

        final FakeLinkedModel createdRef = (FakeLinkedModel) host.modelTrack.getResourceRef();
        assertNotSame(previousRef, createdRef);
        assertEquals(freshCmo3.toFile(), createdRef.getSrcFile());
        assertEquals(Boolean.FALSE, constructedOnEdt.get(), "unmounted CResource_Linked_Model must construct off-EDT");
        assertEquals(Boolean.FALSE, preloadedOnEdt.get(), "unmounted CResource_Linked_Model must preload off-EDT");
        assertTrue(edtResponsiveDuringPreload.get(), "Swing EDT must remain responsive during off-EDT preload");
        assertEquals(1, createdRef.reloadCount, "preloaded model must not be reloaded a second time on EDT");
        assertEquals(1, host.resourceManager.updateMapCount, "createdNew execute must call updateMap() exactly once");
        assertEquals(1, host.resourceManager.rootGroup.getChildren().size());
        assertEquals(1, host.sceneDoc.resetAllViewContextCount);
        assertEquals(
                List.of(
                        "BeforeVeto:REPLACE_MODEL",
                        "Before:REPLACE_MODEL",
                        "On:REPLACE_MODEL",
                        "After:REPLACE_MODEL:true"),
                phases);

        // Undo removes newly registered entry and restores previousRef
        host.undoLast();
        assertSame(previousRef, host.modelTrack.getResourceRef());
        assertEquals(0, host.resourceManager.rootGroup.getChildren().size());
        assertEquals(2, host.resourceManager.updateMapCount);

        // Redo re-registers entry and calls updateMap() exactly once
        host.redoLast();
        assertSame(createdRef, host.modelTrack.getResourceRef());
        assertEquals(1, host.resourceManager.rootGroup.getChildren().size());
        assertEquals(3, host.resourceManager.updateMapCount, "createdNew redo must call updateMap() exactly once");
        assertEquals(1, createdRef.reloadCount, "valid unchanged model must not redundantly reload on redo");
    }

    @Test
    void replaceModelOnTrackSkipsRedundantReloadWhenExistingResourceIsValidAvailableAndUnchanged() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final Path existingCmo3 = tempDir.resolve("existing-ready.cmo3");
        writeValidCmo3(existingCmo3, 64);

        final FakeLinkedModel existingRef = new FakeLinkedModel(existingCmo3.toFile());
        existingRef.valid = true;
        existingRef.available = true;
        host.resourceManager.rootGroup.add(existingRef, -1);

        try (EditorAnimationModelReplacementService service =
                new EditorAnimationModelReplacementService(host.buildResolver("5.3.05"))) {
            // First switch to already-registered valid & available resource skips redundant reload
            service.replaceModelOnTrack(host.sceneDoc, host.animation, host.modelTrack, existingCmo3.toFile());
            assertSame(existingRef, host.modelTrack.getResourceRef());
            assertEquals(0, existingRef.reloadCount, "valid & available existing resource must skip reloadResource");
            assertEquals(1, host.resourceManager.updateMapCount);

            // Undo & Redo preserve track ref without redundant reload
            host.undoLast();
            assertSame(host.initialModelRef, host.modelTrack.getResourceRef());
            host.redoLast();
            assertSame(existingRef, host.modelTrack.getResourceRef());
            assertEquals(0, existingRef.reloadCount, "redo for unchanged valid resource must skip reloadResource");

            // Modify underlying .cmo3 file on disk -> fingerprint change triggers reload
            writeValidCmo3(existingCmo3, 128);
            Files.setLastModifiedTime(existingCmo3, FileTime.fromMillis(System.currentTimeMillis() + 5_000L));
            host.modelTrack.resetModel(host.initialModelRef);
            service.replaceModelOnTrack(host.sceneDoc, host.animation, host.modelTrack, existingCmo3.toFile());
            assertEquals(1, existingRef.reloadCount, "modified .cmo3 fingerprint must trigger reloadResource");

            // Mark resource invalid -> must reload even when file fingerprint is unchanged
            existingRef.valid = false;
            host.modelTrack.resetModel(host.initialModelRef);
            service.replaceModelOnTrack(host.sceneDoc, host.animation, host.modelTrack, existingCmo3.toFile());
            assertEquals(2, existingRef.reloadCount, "invalid resource must trigger reloadResource");
        }
    }

    @Test
    void replaceModelOnTrackFallsBackToEdtAndRecordsVersionCapabilityOnThreadAffinityFailure() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final Path firstCmo3 = tempDir.resolve("affinity-first.cmo3");
        final Path secondCmo3 = tempDir.resolve("affinity-second.cmo3");
        writeValidCmo3(firstCmo3, 64);
        writeValidCmo3(secondCmo3, 64);

        final AtomicInteger offEdtReloadAttempts = new AtomicInteger();
        final AtomicInteger edtReloadAttempts = new AtomicInteger();
        final AtomicInteger fallbackCallbackCount = new AtomicInteger();
        FakeLinkedModel.onReload = (model, onEdt) -> {
            if (!onEdt) {
                offEdtReloadAttempts.incrementAndGet();
                throw new IllegalStateException("Simulated host thread-affinity requirement: EDT only");
            }
            edtReloadAttempts.incrementAndGet();
        };

        final VerifiedMemberResolver resolver = host.buildResolver("5.2.01");
        final EditorTimelineAccessCore core =
                new EditorTimelineAccessCore(resolver, (id, m) -> {}, "model-affinity", new Object(), null);
        try (core) {
            final EditorAnimationModelReplacementService service = new EditorAnimationModelReplacementService(
                    core, null, (version, failure) -> fallbackCallbackCount.incrementAndGet());

            // 1. First call attempts off-EDT preload, fails, records version capability, and falls back to EDT reload
            service.replaceModelOnTrack(host.sceneDoc, host.animation, host.modelTrack, firstCmo3.toFile());
            assertEquals(1, offEdtReloadAttempts.get());
            assertEquals(1, edtReloadAttempts.get());
            assertEquals(1, fallbackCallbackCount.get());
            assertTrue(EditorAnimationModelReplacementService.isOffEdtPreloadFallbackRecorded("5.2.01"));
            assertEquals(1, host.resourceManager.updateMapCount);

            // 2. Second call on same version skips off-EDT preload immediately and reloads on EDT
            service.replaceModelOnTrack(host.sceneDoc, host.animation, host.modelTrack, secondCmo3.toFile());
            assertEquals(
                    1,
                    offEdtReloadAttempts.get(),
                    "recorded version capability must prevent repeated off-EDT preload failures");
            assertEquals(2, edtReloadAttempts.get());
            assertEquals(1, fallbackCallbackCount.get());
        }
    }

    @Test
    void relinkResourcePrewarmsOffEdtAndSkipsReloadWhenTargetFingerprintUnchanged() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final Path v2Cmo3 = tempDir.resolve("relink-v2.cmo3");
        writeValidCmo3(v2Cmo3, 64);

        final AtomicReference<Boolean> contextCreatedOnEdt = new AtomicReference<>();
        final AtomicBoolean edtResponsiveDuringPrewarm = new AtomicBoolean(false);
        FakeReloadContextCompanion.onCreate = () -> {
            final boolean onEdt = SwingUtilities.isEventDispatchThread();
            if (contextCreatedOnEdt.get() == null) {
                contextCreatedOnEdt.set(onEdt);
            }
            if (!onEdt) {
                try {
                    SwingUtilities.invokeAndWait(() -> edtResponsiveDuringPrewarm.set(true));
                } catch (Exception e) {
                    throw new RuntimeException("EDT was blocked during reload context prewarm", e);
                }
            }
        };

        try (EditorAnimationModelReplacementService service =
                new EditorAnimationModelReplacementService(host.buildResolver("5.3.05"))) {
            service.relinkResource(host.sceneDoc, host.animation, host.initialModelRef, v2Cmo3.toFile(), true);
            assertEquals(Boolean.FALSE, contextCreatedOnEdt.get(), "reload context prewarm must run off-EDT");
            assertTrue(edtResponsiveDuringPrewarm.get(), "Swing EDT must remain responsive during prewarm");
            assertEquals(v2Cmo3.toFile(), host.initialModelRef.getSrcFile());
            assertEquals(1, host.initialModelRef.reloadCount);

            // Relinking again to the exact same unchanged file skips redundant reload on execute, undo, and redo
            service.relinkResource(host.sceneDoc, host.animation, host.initialModelRef, v2Cmo3.toFile(), true);
            assertEquals(1, host.initialModelRef.reloadCount, "unchanged target fingerprint must skip reload");
            host.undoLast();
            assertEquals(1, host.initialModelRef.reloadCount, "undo of unchanged target must skip reload");
            host.redoLast();
            assertEquals(1, host.initialModelRef.reloadCount, "redo of unchanged target must skip reload");
        }
    }

    private static void writeValidCmo3(final Path path, final int size) throws Exception {
        final byte[] caff = new byte[size];
        caff[0] = 'C';
        caff[1] = 'A';
        caff[2] = 'F';
        caff[3] = 'F';
        Files.write(path, caff);
    }

    static final class FakeHost {
        final FakeLinkedModel initialModelRef;
        final FakeModelTrack modelTrack;
        final FakeResourceManager resourceManager = new FakeResourceManager();
        final FakeAnimation animation = new FakeAnimation(resourceManager);
        final FakeSceneDoc sceneDoc = new FakeSceneDoc();
        final List<FakeLambdaUndo> undoStack = new ArrayList<>();
        int undoIndex = -1;

        FakeHost(final Path tempDir) throws Exception {
            final Path initial = tempDir.resolve("initial.cmo3");
            writeValidCmo3(initial, 64);
            this.initialModelRef = new FakeLinkedModel(initial.toFile());
            this.modelTrack = new FakeModelTrack(initialModelRef);
            this.sceneDoc.editMode.owner = this;
        }

        void undoLast() throws Exception {
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(undoIndex >= 0, "nothing to undo");
                undoStack.get(undoIndex--).undo();
            });
        }

        void redoLast() throws Exception {
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(undoIndex + 1 < undoStack.size(), "nothing to redo");
                undoStack.get(++undoIndex).redo();
            });
        }

        VerifiedMemberResolver buildResolver(final String version) {
            final List<StaticSelector> selectors = new ArrayList<>();
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation.resource-manager",
                    FakeAnimation.class,
                    "getResourceManager",
                    "()" + EditorTestFixtures.type(FakeResourceManager.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-manager.class",
                    EditorTestFixtures.internal(FakeResourceManager.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-manager.root-group",
                    FakeResourceManager.class,
                    "getRootGroup",
                    "()" + EditorTestFixtures.type(FakeResourceGroup.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-manager.get-resource-for",
                    FakeResourceManager.class,
                    "getResourceFor",
                    "(Ljava/lang/Object;)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-manager.update-map", FakeResourceManager.class, "updateMap", "()V"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-group.class", EditorTestFixtures.internal(FakeResourceGroup.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.children",
                    FakeResourceGroup.class,
                    "getChildren",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.add-entry",
                    FakeResourceGroup.class,
                    "addEntry",
                    "(" + EditorTestFixtures.type(FakeResourceData.class) + "I)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.add-ref",
                    FakeResourceGroup.class,
                    "add",
                    "(Ljava/lang/Object;I)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.remove-entry",
                    FakeResourceGroup.class,
                    "removeEntry",
                    "(" + EditorTestFixtures.type(FakeResourceData.class) + ")V"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-data.class", EditorTestFixtures.internal(FakeResourceData.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-data.resource-ref",
                    FakeResourceData.class,
                    "getResourceRef",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.src-file",
                    FakeFileResource.class,
                    "getSrcFile",
                    "()Ljava/io/File;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.is-valid", FakeFileResource.class, "isValid", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.is-available", FakeFileResource.class, "isAvailable", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.reload",
                    FakeFileResource.class,
                    "reload",
                    "(" + EditorTestFixtures.type(FakeReloadContext.class) + ")V"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-file.class", EditorTestFixtures.internal(FakeFileResource.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-file.set-src-file",
                    FakeFileResource.class,
                    "setSrcFile",
                    "(Ljava/io/File;)V"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-linked-model.class",
                    EditorTestFixtures.internal(FakeLinkedModel.class)));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.resource-linked-model.create",
                    EditorTestFixtures.internal(FakeLinkedModel.class),
                    "(Ljava/io/File;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-linked-model.reload",
                    FakeLinkedModel.class,
                    "reload",
                    "(" + EditorTestFixtures.type(FakeReloadContext.class) + ")V"));
            selectors.add(StaticSelector.field(
                    "cubism.editor-model.resource-reload-context.companion",
                    EditorTestFixtures.internal(FakeReloadContextCompanion.class),
                    "INSTANCE",
                    EditorTestFixtures.type(FakeReloadContextCompanion.class),
                    25));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-reload-context.create",
                    FakeReloadContextCompanion.class,
                    "create",
                    "()" + EditorTestFixtures.type(FakeReloadContext.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-model.resource-ref",
                    FakeModelTrack.class,
                    "getResourceRef",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-model.reset-model",
                    FakeModelTrack.class,
                    "resetModel",
                    "(Ljava/lang/Object;)V"));

            // Scene document & lambda undo selectors
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    FakeSceneDoc.class,
                    "currentEditMode",
                    "()" + EditorTestFixtures.type(FakeEditMode.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.complete-pack",
                    FakeSceneDoc.class,
                    "completePack",
                    "()" + EditorTestFixtures.type(FakeCompletePack.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.update-modified", FakeSceneDoc.class, "updateModified", "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.reset-all-view-context",
                    FakeSceneDoc.class,
                    "resetAllViewContext",
                    "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.begin",
                    FakeEditMode.class,
                    "begin",
                    "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeGroupUndo.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "end", "(ZLjava/lang/Object;)Z"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.lambda-undo.create",
                    EditorTestFixtures.internal(FakeLambdaUndo.class),
                    "(Ljava/lang/String;Ljava/lang/Object;"
                            + EditorTestFixtures.type(FakeAction.class)
                            + EditorTestFixtures.type(FakeAction.class)
                            + "Ljava/lang/Object;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.undo-action.class", EditorTestFixtures.internal(FakeAction.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add",
                    FakeGroupUndo.class,
                    "add",
                    "(" + EditorTestFixtures.type(FakeUndo.class) + "Z)Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add-listener",
                    FakeUndo.class,
                    "addListener",
                    "(" + EditorTestFixtures.type(FakeUndoListener.class) + ")Z"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.undo-listener.class", EditorTestFixtures.internal(FakeUndoListener.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.update-project",
                    FakeCompletePack.class,
                    "updateProject",
                    "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.repaint-canvas",
                    FakeCompletePack.class,
                    "repaintCanvas",
                    "(Z)V"));

            return TestVerifiedResolvers.create(
                    version,
                    EditorAnimationResourceSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(
                            EditorAnimationResourceSelectorContract.READ_CAPABILITY_ID,
                            EditorAnimationResourceSelectorContract.WRITE_CAPABILITY_ID),
                    selectors,
                    FakeHost.class.getClassLoader());
        }
    }

    public static final class FakeAnimation {
        private final FakeResourceManager resourceManager;

        FakeAnimation(final FakeResourceManager resourceManager) {
            this.resourceManager = resourceManager;
        }

        public FakeResourceManager getResourceManager() {
            return resourceManager;
        }
    }

    public static final class FakeResourceManager {
        final FakeResourceGroup rootGroup = new FakeResourceGroup();
        int updateMapCount;

        public FakeResourceGroup getRootGroup() {
            return rootGroup;
        }

        public Object getResourceFor(final Object file) {
            for (FakeResourceData child : rootGroup.children) {
                if (child.resourceRef instanceof FakeFileResource fr && file.equals(fr.srcFile)) {
                    return fr;
                }
            }
            return null;
        }

        public void updateMap() {
            updateMapCount++;
        }
    }

    public static final class FakeResourceGroup {
        final List<FakeResourceData> children = new ArrayList<>();

        public List<FakeResourceData> getChildren() {
            return children;
        }

        public void addEntry(final FakeResourceData entry, final int index) {
            if (index < 0 || index >= children.size()) {
                children.add(entry);
            } else {
                children.add(index, entry);
            }
        }

        public void add(final Object ref, final int index) {
            addEntry(new FakeResourceData(ref), index);
        }

        public void removeEntry(final FakeResourceData entry) {
            children.remove(entry);
        }
    }

    public static final class FakeResourceData {
        private final Object resourceRef;

        FakeResourceData(final Object resourceRef) {
            this.resourceRef = resourceRef;
        }

        public Object getResourceRef() {
            return resourceRef;
        }
    }

    public static class FakeFileResource {
        File srcFile;
        boolean valid = true;
        boolean available = true;
        int reloadCount;

        public File getSrcFile() {
            return srcFile;
        }

        public void setSrcFile(final File file) {
            this.srcFile = file;
        }

        public boolean isValid() {
            return valid;
        }

        public boolean isAvailable() {
            return available;
        }

        public void reload(final FakeReloadContext context) {
            assertNotNull(context);
            reloadCount++;
            valid = true;
            available = true;
        }
    }

    public static final class FakeLinkedModel extends FakeFileResource {
        static volatile Runnable onConstruct;
        static volatile java.util.function.BiConsumer<FakeLinkedModel, Boolean> onReload;

        static void resetHooks() {
            onConstruct = null;
            onReload = null;
        }

        public FakeLinkedModel(final File file) {
            this.srcFile = file;
            final Runnable hook = onConstruct;
            if (hook != null) {
                hook.run();
            }
        }

        @Override
        public void reload(final FakeReloadContext context) {
            final var hook = onReload;
            if (hook != null) {
                hook.accept(this, SwingUtilities.isEventDispatchThread());
            }
            super.reload(context);
        }
    }

    public static final class FakeModelTrack {
        private Object resourceRef;

        FakeModelTrack(final Object resourceRef) {
            this.resourceRef = resourceRef;
        }

        public Object getResourceRef() {
            return resourceRef;
        }

        public void resetModel(final Object resourceRef) {
            this.resourceRef = resourceRef;
        }
    }

    public static final class FakeReloadContext {}

    public static final class FakeReloadContextCompanion {
        public static final FakeReloadContextCompanion INSTANCE = new FakeReloadContextCompanion();
        static volatile Runnable onCreate;

        static void resetHooks() {
            onCreate = null;
        }

        public FakeReloadContext create() {
            final Runnable hook = onCreate;
            if (hook != null) {
                hook.run();
            }
            return new FakeReloadContext();
        }
    }

    public static final class FakeSceneDoc {
        final FakeEditMode editMode = new FakeEditMode();
        final FakeCompletePack completePack = new FakeCompletePack();
        int updateModifiedCount;
        int resetAllViewContextCount;

        public FakeEditMode currentEditMode() {
            return editMode;
        }

        public FakeCompletePack completePack() {
            return completePack;
        }

        public void updateModified() {
            updateModifiedCount++;
        }

        public void resetAllViewContext() {
            resetAllViewContextCount++;
        }
    }

    public static final class FakeCompletePack {
        int updateProjectCount;
        int repaintCanvasCount;

        public void updateProject() {
            updateProjectCount++;
        }

        public void repaintCanvas(final boolean immediate) {
            repaintCanvasCount++;
        }
    }

    public interface FakeAction {
        Object invoke(Object target);
    }

    public interface FakeUndoListener {
        void onUndo();
    }

    public static class FakeUndo {
        public boolean addListener(final FakeUndoListener listener) {
            return true;
        }

        public void undo() {}
    }

    public static final class FakeLambdaUndo extends FakeUndo {
        private final Object target;
        private final FakeAction undoAction;
        private final FakeAction redoAction;

        public FakeLambdaUndo(
                final String label,
                final Object target,
                final FakeAction undoAction,
                final FakeAction redoAction,
                final Object ignored) {
            this.target = target;
            this.undoAction = undoAction;
            this.redoAction = redoAction;
        }

        @Override
        public void undo() {
            undoAction.invoke(target);
        }

        public void redo() {
            redoAction.invoke(target);
        }
    }

    public static final class FakeGroupUndo extends FakeUndo {
        final List<FakeUndo> edits = new ArrayList<>();

        public boolean add(final FakeUndo undo, final boolean merge) {
            return edits.add(undo);
        }

        @Override
        public void undo() {
            for (int i = edits.size() - 1; i >= 0; i--) {
                edits.get(i).undo();
            }
        }
    }

    public static final class FakeEditMode {
        FakeHost owner;
        FakeGroupUndo activeGroup;

        public FakeGroupUndo begin(final String label) {
            activeGroup = new FakeGroupUndo();
            return activeGroup;
        }

        public boolean end(final boolean aborted, final Object ignored) {
            if (!aborted && activeGroup != null) {
                while (owner.undoStack.size() > owner.undoIndex + 1) {
                    owner.undoStack.remove(owner.undoStack.size() - 1);
                }
                for (FakeUndo edit : activeGroup.edits) {
                    if (edit instanceof FakeLambdaUndo lu) {
                        owner.undoStack.add(lu);
                    }
                }
                owner.undoIndex = owner.undoStack.size() - 1;
            }
            activeGroup = null;
            return true;
        }
    }
}
