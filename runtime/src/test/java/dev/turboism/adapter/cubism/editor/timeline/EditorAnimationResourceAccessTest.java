package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationResourceSelectorContract;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceGroup;
import dev.turboism.sdk.cubism.model.AnimationResourceKind;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.ui.host.EdtDispatch;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EditorAnimationResourceAccessTest {

    @TempDir
    Path tempDir;

    @Test
    void traversesNestedGroupsRecursivelyClassifiesAllKindsAndDetectsBrokenLinksAndUsers() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final EditorAnimationResourceAccess access = createAccess(host);

        final AnimationResourceTree tree = onEdt(() -> access.resources(host.animation));

        assertEquals(Optional.of("root-grp"), tree.rootGroupGuid());
        assertEquals(2, tree.groups().size());
        assertEquals("root-grp", tree.groups().get(0).guid());
        assertEquals("sub-grp", tree.groups().get(1).guid());
        assertEquals(Optional.of("root-grp"), tree.groups().get(1).parentGroupGuid());

        assertEquals(6, tree.entries().size());
        assertEquals(1, tree.brokenEntries().size());
        assertEquals("res-sound", tree.brokenEntries().get(0).guid());

        final Map<String, AnimationResourceEntry> byGuid = new LinkedHashMap<>();
        for (AnimationResourceEntry e : tree.entries()) {
            byGuid.put(e.guid(), e);
        }
        assertEquals(AnimationResourceKind.MODEL, byGuid.get("res-model").kind());
        assertEquals(AnimationResourceKind.MOC3, byGuid.get("res-moc3").kind());
        assertEquals(AnimationResourceKind.SOUND, byGuid.get("res-sound").kind());
        assertEquals(AnimationResourceKind.IMAGE, byGuid.get("res-image").kind());
        assertEquals(AnimationResourceKind.GUIDE_IMAGES, byGuid.get("res-guide").kind());
        assertEquals(AnimationResourceKind.QT_CLONE, byGuid.get("res-qt").kind());

        assertTrue(byGuid.get("res-sound").isBroken());
        assertFalse(byGuid.get("res-model").isBroken());
        assertEquals(1, byGuid.get("res-model").referencingTracks().size());
        assertEquals(
                "scene-1", byGuid.get("res-model").referencingTracks().get(0).sceneGuid());
        assertEquals(
                "track-1", byGuid.get("res-model").referencingTracks().get(0).trackGuid());
    }

    @Test
    void executesAllSixResourceMutationsWithUndoAndRedo() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final EditorAnimationResourceAccess access = createAccess(host);

        // 1. renameResource + undo + redo
        final AnimationResourceEntry renamed =
                onEdt(() -> access.renameResource(host.fileContent, host.animation, "res-model", "HeroRenamed"));
        assertEquals("HeroRenamed", renamed.name());
        host.undoLast();
        assertEquals("hero.cmo3", host.resModel.getName());
        host.redoLast();
        assertEquals("HeroRenamed", host.resModel.getName());

        // 2. relinkResource + undo + redo
        final Path newAudio = tempDir.resolve("relinked.wav");
        Files.writeString(newAudio, "WAV", StandardCharsets.UTF_8);
        final UserFileHandle readHandle = stubHandle(UserFileMode.READ, "relinked.wav");
        final var resolverField = EditorTrackAssetGrantBridge.class.getDeclaredField("readFileResolver");
        resolverField.setAccessible(true);
        @SuppressWarnings("unchecked")
        final var previousResolver =
                (java.util.function.BiFunction<String, UserFileHandle, Path>) resolverField.get(null);
        EditorTrackAssetGrantBridge.registerReadFileResolver(
                (pluginId, handle) -> handle == readHandle ? newAudio : previousResolver.apply(pluginId, handle));
        try {
            final AnimationResourceEntry relinked = EditorTrackAssetGrantBridge.withCallerPlugin(
                    "test-plugin",
                    () -> onEdt(
                            () -> access.relinkResource(host.fileContent, host.animation, "res-sound", readHandle)));
            assertFalse(relinked.isBroken());
            assertEquals(
                    newAudio.toFile().getAbsolutePath(), relinked.sourcePath().orElseThrow());
            assertTrue(host.resSoundRef.reloadCount > 0);
            host.undoLast();
            assertFalse(host.resSoundRef.isValid());
            host.redoLast();
            assertTrue(host.resSoundRef.isValid());
        } finally {
            EditorTrackAssetGrantBridge.registerReadFileResolver(previousResolver);
        }

        // 3. createResourceGroup + undo + redo
        final AnimationResourceGroup created =
                onEdt(() -> access.createResourceGroup(host.fileContent, host.animation, "root-grp", "Audio", -1));
        assertEquals("Audio", created.name());
        final String createdGuid = created.guid();
        host.undoLast();
        assertEquals(2, onEdt(() -> access.resources(host.animation)).groups().size());
        host.redoLast();
        assertEquals(3, onEdt(() -> access.resources(host.animation)).groups().size());

        // 4. renameResourceGroup + undo + redo
        final AnimationResourceGroup renamedGrp =
                onEdt(() -> access.renameResourceGroup(host.fileContent, host.animation, createdGuid, "SFX"));
        assertEquals("SFX", renamedGrp.name());
        host.undoLast();
        assertEquals("Audio", host.findGroup(createdGuid).getName());
        host.redoLast();
        assertEquals("SFX", host.findGroup(createdGuid).getName());

        // 5. moveResourceEntry + undo + redo
        onEdt(() -> access.moveResourceEntry(host.fileContent, host.animation, "res-sound", createdGuid, 0));
        assertTrue(host.findGroup(createdGuid).getChildren().contains(host.resSound));
        // Reject removing non-empty group
        assertThrows(
                IllegalStateException.class,
                () -> onEdt(() -> access.removeResourceGroup(host.fileContent, host.animation, createdGuid)));
        host.undoLast();
        assertFalse(host.findGroup(createdGuid).getChildren().contains(host.resSound));

        // 6. removeResourceGroup (now empty) + undo + redo
        onEdt(() -> access.removeResourceGroup(host.fileContent, host.animation, createdGuid));
        assertEquals(2, onEdt(() -> access.resources(host.animation)).groups().size());
        host.undoLast();
        assertEquals(3, onEdt(() -> access.resources(host.animation)).groups().size());
        host.redoLast();
        assertEquals(2, onEdt(() -> access.resources(host.animation)).groups().size());
    }

    @Test
    void relinkModelResourceValidatesCmo3UsesReloadContextAndRefreshesSymmetricallyOnUndoRedo() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final EditorAnimationResourceAccess access = createAccess(host);
        final File originalFile = host.resModelRef.getSrcFile();

        final Path replacementCmo3 = tempDir.resolve("hero-v2.cmo3");
        writeValidCmo3(replacementCmo3);
        final Path corruptCmo3 = tempDir.resolve("corrupt.cmo3");
        Files.writeString(corruptCmo3, "NOT_CAFF", StandardCharsets.UTF_8);

        final UserFileHandle validHandle = stubHandle(UserFileMode.READ, "hero-v2.cmo3");
        final UserFileHandle corruptHandle = stubHandle(UserFileMode.READ, "corrupt.cmo3");
        withReadHandleResolver(Map.of(validHandle, replacementCmo3, corruptHandle, corruptCmo3), () -> {
            // Corrupted .cmo3 is rejected synchronously before touching host reload(d)
            assertThrows(
                    IllegalArgumentException.class,
                    () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                            "test-plugin",
                            () -> onEdt(() -> access.relinkResource(
                                    host.fileContent, host.animation, "res-model", corruptHandle))));
            assertEquals(originalFile, host.resModelRef.getSrcFile());
            assertEquals(0, host.resModelRef.reloadWithContextCount);
            assertEquals(0, host.resModelRef.fireReloadCount);

            // Valid CAFF .cmo3 relinks via reload(d) and refreshes view context & modified state
            final AnimationResourceEntry relinked = EditorTrackAssetGrantBridge.withCallerPlugin(
                    "test-plugin",
                    () -> onEdt(
                            () -> access.relinkResource(host.fileContent, host.animation, "res-model", validHandle)));
            assertEquals(
                    replacementCmo3.toFile().getAbsolutePath(),
                    relinked.sourcePath().orElseThrow());
            assertEquals(1, host.resModelRef.reloadWithContextCount);
            assertEquals(0, host.resModelRef.fireReloadCount);
            assertEquals(1, host.resourceManager.updateMapCount);
            assertEquals(1, host.sceneDoc.resetAllViewContextCount);
            assertTrue(host.sceneDoc.updateModifiedCount >= 1);

            // Undo restores original file and invokes reload(d) + view refresh symmetrically
            final int modifiedBeforeUndo = host.sceneDoc.updateModifiedCount;
            host.undoLast();
            assertEquals(originalFile, host.resModelRef.getSrcFile());
            assertEquals(2, host.resModelRef.reloadWithContextCount);
            assertEquals(0, host.resModelRef.fireReloadCount);
            assertEquals(2, host.resourceManager.updateMapCount);
            assertEquals(2, host.sceneDoc.resetAllViewContextCount);
            assertTrue(host.sceneDoc.updateModifiedCount > modifiedBeforeUndo);

            // Redo re-applies replacement file and invokes reload(d) + view refresh symmetrically
            final int modifiedBeforeRedo = host.sceneDoc.updateModifiedCount;
            host.redoLast();
            assertEquals(replacementCmo3.toFile(), host.resModelRef.getSrcFile());
            assertEquals(3, host.resModelRef.reloadWithContextCount);
            assertEquals(0, host.resModelRef.fireReloadCount);
            assertEquals(3, host.resourceManager.updateMapCount);
            assertEquals(3, host.sceneDoc.resetAllViewContextCount);
            assertTrue(host.sceneDoc.updateModifiedCount > modifiedBeforeRedo);
        });
    }

    @Test
    void relinkResourceWorksOnPre52HostWithoutResetAllViewContext() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final EditorAnimationResourceAccess access = createAccess(host, false);

        final Path replacementCmo3 = tempDir.resolve("hero-51.cmo3");
        writeValidCmo3(replacementCmo3);
        final UserFileHandle validHandle = stubHandle(UserFileMode.READ, "hero-51.cmo3");
        withReadHandleResolver(Map.of(validHandle, replacementCmo3), () -> {
            final AnimationResourceEntry relinked = EditorTrackAssetGrantBridge.withCallerPlugin(
                    "test-plugin",
                    () -> onEdt(
                            () -> access.relinkResource(host.fileContent, host.animation, "res-model", validHandle)));
            assertEquals(
                    replacementCmo3.toFile().getAbsolutePath(),
                    relinked.sourcePath().orElseThrow());
            assertEquals(1, host.resModelRef.reloadWithContextCount);
            assertEquals(0, host.resModelRef.fireReloadCount);
            assertEquals(0, host.sceneDoc.resetAllViewContextCount);
            assertTrue(host.sceneDoc.updateModifiedCount >= 1);
        });
    }

    @Test
    void relinkResourceRejectsCorruptCmo3OffEdtWithoutOpeningUndoTransaction() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final EditorAnimationResourceAccess access = createAccess(host);
        final File originalFile = host.resModelRef.getSrcFile();

        final Path corruptCmo3 = tempDir.resolve("corrupt-off-edt.cmo3");
        Files.writeString(corruptCmo3, "NOT_CAFF", StandardCharsets.UTF_8);
        final UserFileHandle corruptHandle = stubHandle(UserFileMode.READ, "corrupt-off-edt.cmo3");

        assertFalse(EditorHostThread.isCurrent(), "test must invoke relinkResource off the EDT");
        withReadHandleResolver(Map.of(corruptHandle, corruptCmo3), () -> {
            final Map<String, long[]> baseline = EdtDispatch.labelSnapshot();
            assertThrows(
                    IllegalArgumentException.class,
                    () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                            "test-plugin",
                            () -> access.relinkResource(host.fileContent, host.animation, "res-model", corruptHandle)));
            assertEquals(originalFile, host.resModelRef.getSrcFile());
            assertEquals(0, host.resModelRef.reloadWithContextCount);
            assertTrue(host.undoStack.isEmpty(), "corrupt .cmo3 must not open a writeWithLambdaUndo transaction");
            final long[] beforeCommit = baseline.get("Cubism animation resource relink");
            final long[] afterCommit = EdtDispatch.labelSnapshot().get("Cubism animation resource relink");
            final long commitDispatches =
                    (afterCommit == null ? 0L : afterCommit[0]) - (beforeCommit == null ? 0L : beforeCommit[0]);
            assertEquals(
                    0L, commitDispatches, "corrupt .cmo3 must be rejected off-EDT before entering commit EDT dispatch");
        });
    }

    private static void writeValidCmo3(final Path path) throws Exception {
        final byte[] caff = new byte[64];
        caff[0] = 'C';
        caff[1] = 'A';
        caff[2] = 'F';
        caff[3] = 'F';
        Files.write(path, caff);
    }

    private static void withReadHandleResolver(final Map<UserFileHandle, Path> mappings, final Runnable action)
            throws Exception {
        final var resolverField = EditorTrackAssetGrantBridge.class.getDeclaredField("readFileResolver");
        resolverField.setAccessible(true);
        @SuppressWarnings("unchecked")
        final var previousResolver =
                (java.util.function.BiFunction<String, UserFileHandle, Path>) resolverField.get(null);
        EditorTrackAssetGrantBridge.registerReadFileResolver((pluginId, handle) ->
                mappings.containsKey(handle) ? mappings.get(handle) : previousResolver.apply(pluginId, handle));
        try {
            action.run();
        } finally {
            EditorTrackAssetGrantBridge.registerReadFileResolver(previousResolver);
        }
    }

    private static EditorAnimationResourceAccess createAccess(final FakeHost host) {
        return createAccess(host, true);
    }

    private static EditorAnimationResourceAccess createAccess(
            final FakeHost host, final boolean includeResetAllViewContext) {
        return createAccess(host, includeResetAllViewContext, null);
    }

    private static EditorAnimationResourceAccess createAccess(
            final FakeHost host,
            final boolean includeResetAllViewContext,
            final AnimationResourceLifecycleEvents lifecycleEvents) {
        final VerifiedMemberResolver resolver = host.buildResolver(includeResetAllViewContext);
        final EditorTimelineAccessCore core =
                new EditorTimelineAccessCore(resolver, (id, m) -> {}, "model-1", new Object(), null);
        return new EditorAnimationResourceAccess(core, lifecycleEvents);
    }

    @Test
    void resourceTreeWritesEmitFourPhaseLifecycleAndHonorVetoWithoutDoubleEmission() throws Exception {
        final FakeHost host = new FakeHost(tempDir);
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final AnimationResourceLifecycleEvents lifecycleEvents = new AnimationResourceLifecycleEvents();
        lifecycleEvents.attachEventBroker(broker);
        final RuntimeEventBroker.Owner owner = broker.admit("anim.resource.lifecycle.test");
        final AtomicBoolean shouldVeto = new AtomicBoolean(false);
        final List<String> phases = new ArrayList<>();
        broker.subscribe(owner.key(), AnimationResourceLifecycleEvent.BeforeVeto.class, event -> {
            phases.add(
                    "BeforeVeto:" + event.operation() + ":" + event.entryGuid().orElse("") + ":"
                            + event.targetGroupGuid().orElse("") + ":"
                            + event.targetName().orElse(""));
            if (shouldVeto.get()) {
                event.cancel("blocked by policy");
            }
        });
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

        final EditorAnimationResourceAccess access = createAccess(host, true, lifecycleEvents);

        // 1. RENAME_RESOURCE
        onEdt(() -> access.renameResource(host.fileContent, host.animation, "res-model", "RenamedHero"));
        assertEquals(
                List.of(
                        "BeforeVeto:RENAME_RESOURCE:res-model::RenamedHero",
                        "Before:RENAME_RESOURCE",
                        "On:RENAME_RESOURCE",
                        "After:RENAME_RESOURCE:true"),
                phases);

        // 2. CREATE_GROUP
        phases.clear();
        final AnimationResourceGroup created =
                onEdt(() -> access.createResourceGroup(host.fileContent, host.animation, "root-grp", "FX", -1));
        assertEquals(
                List.of(
                        "BeforeVeto:CREATE_GROUP::root-grp:FX",
                        "Before:CREATE_GROUP",
                        "On:CREATE_GROUP",
                        "After:CREATE_GROUP:true"),
                phases);

        // 3. RENAME_GROUP
        phases.clear();
        onEdt(() -> access.renameResourceGroup(host.fileContent, host.animation, created.guid(), "VFX"));
        assertEquals(
                List.of(
                        "BeforeVeto:RENAME_GROUP:" + created.guid() + "::VFX",
                        "Before:RENAME_GROUP",
                        "On:RENAME_GROUP",
                        "After:RENAME_GROUP:true"),
                phases);

        // 4. MOVE_ENTRY
        phases.clear();
        onEdt(() -> access.moveResourceEntry(host.fileContent, host.animation, "res-sound", created.guid(), 0));
        assertEquals(
                List.of(
                        "BeforeVeto:MOVE_ENTRY:res-sound:" + created.guid() + ":",
                        "Before:MOVE_ENTRY",
                        "On:MOVE_ENTRY",
                        "After:MOVE_ENTRY:true"),
                phases);

        // Move back so group is empty before removal
        onEdt(() -> access.moveResourceEntry(host.fileContent, host.animation, "res-sound", "sub-grp", 0));

        // 5. REMOVE_GROUP
        phases.clear();
        onEdt(() -> access.removeResourceGroup(host.fileContent, host.animation, created.guid()));
        assertEquals(
                List.of(
                        "BeforeVeto:REMOVE_GROUP:" + created.guid() + "::",
                        "Before:REMOVE_GROUP",
                        "On:REMOVE_GROUP",
                        "After:REMOVE_GROUP:true"),
                phases);

        // 6. RELINK_RESOURCE (must emit exactly once, no double-emission with replacement service)
        final Path replacementCmo3 = tempDir.resolve("hero_v2.cmo3");
        writeValidCmo3(replacementCmo3);
        final UserFileHandle handle = stubHandle(UserFileMode.READ, "hero_v2.cmo3");
        phases.clear();
        withReadHandleResolver(
                Map.of(handle, replacementCmo3),
                () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                        "test-plugin",
                        () -> onEdt(
                                () -> access.relinkResource(host.fileContent, host.animation, "res-model", handle))));
        assertEquals(
                List.of(
                        "BeforeVeto:RELINK_RESOURCE:res-model::hero_v2.cmo3",
                        "Before:RELINK_RESOURCE",
                        "On:RELINK_RESOURCE",
                        "After:RELINK_RESOURCE:true"),
                phases);

        // 7. Veto blocks all 6 operations cleanly with zero Undo entries and no Before/On/After
        shouldVeto.set(true);
        final int undoBeforeVeto = host.undoStack.size();
        final String nameBeforeVeto = host.resModel.getName();

        phases.clear();
        final AnimationResourceVetoedException renameVeto = assertThrows(
                AnimationResourceVetoedException.class,
                () -> onEdt(() -> access.renameResource(host.fileContent, host.animation, "res-model", "Blocked")));
        assertTrue(renameVeto.getMessage().contains("blocked by policy"));
        assertEquals(List.of("BeforeVeto:RENAME_RESOURCE:res-model::Blocked"), phases);
        assertEquals(nameBeforeVeto, host.resModel.getName());

        phases.clear();
        assertThrows(
                AnimationResourceVetoedException.class,
                () -> onEdt(() ->
                        access.createResourceGroup(host.fileContent, host.animation, "root-grp", "BlockedGrp", -1)));
        assertEquals(List.of("BeforeVeto:CREATE_GROUP::root-grp:BlockedGrp"), phases);

        phases.clear();
        assertThrows(
                AnimationResourceVetoedException.class,
                () -> onEdt(
                        () -> access.renameResourceGroup(host.fileContent, host.animation, "sub-grp", "BlockedSub")));
        assertEquals(List.of("BeforeVeto:RENAME_GROUP:sub-grp::BlockedSub"), phases);

        phases.clear();
        assertThrows(
                AnimationResourceVetoedException.class,
                () -> onEdt(
                        () -> access.moveResourceEntry(host.fileContent, host.animation, "res-sound", "root-grp", 0)));
        assertEquals(List.of("BeforeVeto:MOVE_ENTRY:res-sound:root-grp:"), phases);

        // Create an empty group temporarily with veto off, then veto its removal
        shouldVeto.set(false);
        final AnimationResourceGroup emptyGrp =
                onEdt(() -> access.createResourceGroup(host.fileContent, host.animation, "root-grp", "EmptyGrp", -1));
        final int undoAfterTempCreate = host.undoStack.size();
        shouldVeto.set(true);

        phases.clear();
        assertThrows(
                AnimationResourceVetoedException.class,
                () -> onEdt(() -> access.removeResourceGroup(host.fileContent, host.animation, emptyGrp.guid())));
        assertEquals(List.of("BeforeVeto:REMOVE_GROUP:" + emptyGrp.guid() + "::"), phases);

        phases.clear();
        withReadHandleResolver(
                Map.of(handle, replacementCmo3),
                () -> assertThrows(
                        AnimationResourceVetoedException.class,
                        () -> EditorTrackAssetGrantBridge.withCallerPlugin(
                                "test-plugin",
                                () -> onEdt(() -> access.relinkResource(
                                        host.fileContent, host.animation, "res-model", handle)))));
        assertEquals(List.of("BeforeVeto:RELINK_RESOURCE:res-model::hero_v2.cmo3"), phases);

        assertEquals(undoAfterTempCreate, host.undoStack.size());
        assertEquals(undoBeforeVeto + 1, undoAfterTempCreate);
    }

    private static <T> T onEdt(final java.util.function.Supplier<T> work) {
        return EditorHostThread.dispatch("test", work);
    }

    private static void onEdt(final Runnable work) {
        EditorHostThread.dispatch("test", () -> {
            work.run();
            return null;
        });
    }

    private static UserFileHandle stubHandle(final UserFileMode mode, final String name) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return "handle-" + name;
            }

            @Override
            public String displayName() {
                return name;
            }

            @Override
            public UserFileMode mode() {
                return mode;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public UserFileHandleState state() {
                return UserFileHandleState.ACTIVE;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }

    static final class FakeHost {
        final FakeSceneDocument sceneDoc = new FakeSceneDocument();
        final FakeFileContent fileContent = new FakeFileContent(sceneDoc);
        final FakeAnimation animation;
        final FakeResourceManager resourceManager;
        final FakeResourceGroup rootGroup = new FakeResourceGroup("root-grp", "Root", null);
        final FakeResourceGroup subGroup = new FakeResourceGroup("sub-grp", "Sub", rootGroup);
        final FakeResourceData resModel;
        final FakeModelRef resModelRef;
        final FakeResourceData resSound;
        final FakeSoundRef resSoundRef;
        final List<FakeLambdaUndo> undoStack = new ArrayList<>();
        final AtomicInteger groupSeq = new AtomicInteger(1);

        FakeHost(final Path tempDir) throws Exception {
            final Path cmo3 = tempDir.resolve("hero.cmo3");
            final Path moc3 = tempDir.resolve("char.moc3");
            final Path missingWav = tempDir.resolve("missing.wav");
            final Path img = tempDir.resolve("bg.png");
            final Path guideDir = tempDir.resolve("guides");
            final Path qt = tempDir.resolve("clip.mov");
            writeValidCmo3(cmo3);
            Files.writeString(moc3, "moc3", StandardCharsets.UTF_8);
            Files.writeString(img, "png", StandardCharsets.UTF_8);
            Files.createDirectories(guideDir);
            Files.writeString(qt, "mov", StandardCharsets.UTF_8);

            final FakeTrack track = new FakeTrack("track-1", "Hero Track");
            final FakeScene scene = new FakeScene("scene-1", "Scene 1", List.of(track));

            this.resModelRef = new FakeModelRef(cmo3.toFile(), List.of(track));
            final FakeMoc3Ref moc3Ref = new FakeMoc3Ref(moc3.toFile());
            this.resSoundRef = new FakeSoundRef(missingWav.toFile());
            final FakeImageRef imageRef = new FakeImageRef(img.toFile());
            final FakeGuideRef guideRef = new FakeGuideRef(guideDir.toFile());
            final FakeQtRef qtRef = new FakeQtRef(qt.toFile());

            this.resModel = new FakeResourceData("res-model", "hero.cmo3", resModelRef, rootGroup);
            final FakeResourceData resMoc3 = new FakeResourceData("res-moc3", "char.moc3", moc3Ref, rootGroup);
            this.resSound = new FakeResourceData("res-sound", "missing.wav", resSoundRef, subGroup);
            final FakeResourceData resImage = new FakeResourceData("res-image", "bg.png", imageRef, subGroup);
            final FakeResourceData resGuide = new FakeResourceData("res-guide", "guides", guideRef, subGroup);
            final FakeResourceData resQt = new FakeResourceData("res-qt", "clip.mov", qtRef, subGroup);

            rootGroup.addEntry(resModel, -1);
            rootGroup.addEntry(resMoc3, -1);
            rootGroup.addEntry(subGroup, -1);
            subGroup.addEntry(resSound, -1);
            subGroup.addEntry(resImage, -1);
            subGroup.addEntry(resGuide, -1);
            subGroup.addEntry(resQt, -1);

            this.resourceManager = new FakeResourceManager(rootGroup);
            this.animation = new FakeAnimation(resourceManager, List.of(scene));
        }

        FakeResourceGroup findGroup(final String guid) {
            return findGroupRec(rootGroup, guid);
        }

        private FakeResourceGroup findGroupRec(final FakeResourceGroup current, final String guid) {
            if (guid.equals(current.getGuid())) {
                return current;
            }
            for (FakeResourceEntry child : current.getChildren()) {
                if (child instanceof FakeResourceGroup childGroup) {
                    final FakeResourceGroup found = findGroupRec(childGroup, guid);
                    if (found != null) {
                        return found;
                    }
                }
            }
            return null;
        }

        void undoLast() {
            undoStack.get(undoStack.size() - 1).undo();
        }

        void redoLast() {
            undoStack.get(undoStack.size() - 1).redo();
        }

        VerifiedMemberResolver buildResolver(final boolean includeResetAllViewContext) {
            final List<StaticSelector> selectors = new ArrayList<>();
            // Animation + scene + track read aliases
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation.resource-manager",
                    FakeAnimation.class,
                    "getResourceManager",
                    "()" + EditorTestFixtures.type(FakeResourceManager.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation.scenes", FakeAnimation.class, "getSceneList", "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.guid", FakeScene.class, "getGuid", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.scene-name", FakeScene.class, "getName", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.root-track",
                    FakeScene.class,
                    "getRootTrack",
                    "()" + EditorTestFixtures.type(FakeTrack.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.guid", FakeTrack.class, "getGuid", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.name", FakeTrack.class, "getName", "()Ljava/lang/String;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-group.class", EditorTestFixtures.internal(FakeTrack.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-group.children", FakeTrack.class, "getChildren", "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.guid.value", String.class, "toString", "()Ljava/lang/String;"));

            // Resource manager + entries + groups + refs
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-manager.class",
                    EditorTestFixtures.internal(FakeResourceManager.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-manager.root-group",
                    FakeResourceManager.class,
                    "getRootGroup",
                    "()" + EditorTestFixtures.type(FakeResourceGroup.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-manager.update-map", FakeResourceManager.class, "updateMap", "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-entry.guid",
                    FakeResourceEntry.class,
                    "getGuid",
                    "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-entry.parent",
                    FakeResourceEntry.class,
                    "getParent",
                    "()" + EditorTestFixtures.type(FakeResourceGroup.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-data.class", EditorTestFixtures.internal(FakeResourceData.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-data.name",
                    FakeResourceData.class,
                    "getName",
                    "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-data.custom-name",
                    FakeResourceData.class,
                    "getCustomName",
                    "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-data.path",
                    FakeResourceData.class,
                    "getPath",
                    "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-data.resource-ref",
                    FakeResourceData.class,
                    "getResourceRef",
                    "()" + EditorTestFixtures.type(FakeResourceRef.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-data.is-valid", FakeResourceData.class, "isValid", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-data.rename",
                    FakeResourceData.class,
                    "rename",
                    "(Ljava/lang/String;)V"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-group.class", EditorTestFixtures.internal(FakeResourceGroup.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.name",
                    FakeResourceGroup.class,
                    "getName",
                    "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.children",
                    FakeResourceGroup.class,
                    "getChildren",
                    "()Ljava/util/List;"));
            selectors.add(StaticSelector.constructor(
                    "cubism.editor-model.resource-group.create",
                    EditorTestFixtures.internal(FakeResourceGroup.class),
                    "(Ljava/lang/String;)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.set-name",
                    FakeResourceGroup.class,
                    "setName",
                    "(Ljava/lang/String;)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.add-entry",
                    FakeResourceGroup.class,
                    "addEntry",
                    "(" + EditorTestFixtures.type(FakeResourceEntry.class) + "I)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-group.remove-entry",
                    FakeResourceGroup.class,
                    "removeEntry",
                    "(" + EditorTestFixtures.type(FakeResourceEntry.class) + ")V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.is-valid", FakeResourceRef.class, "isValid", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.is-available", FakeResourceRef.class, "isAvailable", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.src-file",
                    FakeResourceRef.class,
                    "getSrcFile",
                    "()Ljava/io/File;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.users", FakeResourceRef.class, "getUsers", "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-file.class", EditorTestFixtures.internal(FakeResourceRef.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-file.set-src-file",
                    FakeResourceRef.class,
                    "setSrcFile",
                    "(Ljava/io/File;)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-ref.reload",
                    FakeResourceRef.class,
                    "reload",
                    "(" + EditorTestFixtures.type(FakeReloadContext.class) + ")V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.resource-linked-model.reload",
                    FakeModelRef.class,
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
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-linked-model.class",
                    EditorTestFixtures.internal(FakeModelRef.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-linked-moc3.class", EditorTestFixtures.internal(FakeMoc3Ref.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-linked-sound.class",
                    EditorTestFixtures.internal(FakeSoundRef.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-linked-image.class",
                    EditorTestFixtures.internal(FakeImageRef.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-linked-guide-images.class",
                    EditorTestFixtures.internal(FakeGuideRef.class)));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.resource-linked-qt-clone.class",
                    EditorTestFixtures.internal(FakeQtRef.class)));

            // Scene document & lambda undo plumbing (matching EditorTimelineAccessCore)
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.animation-file-content.class",
                    EditorTestFixtures.internal(FakeFileContent.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation-file-content.current-scene-doc",
                    FakeFileContent.class,
                    "getCurrentSceneDocument",
                    "()" + EditorTestFixtures.type(FakeSceneDocument.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation-file-content.scene-docs",
                    FakeFileContent.class,
                    "getSceneDocuments",
                    "()Ljava/util/List;"));
            selectors.add(StaticSelector.classSelector(
                    "cubism.editor-model.scene-document.class", EditorTestFixtures.internal(FakeSceneDocument.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    FakeSceneDocument.class,
                    "editMode",
                    "()" + EditorTestFixtures.type(FakeEditMode.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.complete-pack",
                    FakeSceneDocument.class,
                    "completePack",
                    "()" + EditorTestFixtures.type(FakeCompletePack.class)));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.update-modified",
                    FakeSceneDocument.class,
                    "updateModified",
                    "()V"));
            if (includeResetAllViewContext) {
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.scene-document.reset-all-view-context",
                        FakeSceneDocument.class,
                        "resetAllViewContext",
                        "()V"));
            }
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
                    "cubism.editor-model.complete-pack.repaint-canvas", FakeCompletePack.class, "repaint", "(Z)V"));

            for (final String alias : EditorAnimationResourceSelectorContract.WRITE_REQUIRED_ALIASES) {
                if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                    selectors.add(StaticSelector.classSelector(alias, EditorTestFixtures.internal(Object.class)));
                }
            }

            FakeGroupUndo.sink = undoStack;
            FakeResourceGroup.seq = groupSeq;
            return TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorAnimationResourceSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(
                            EditorAnimationResourceSelectorContract.READ_CAPABILITY_ID,
                            EditorAnimationResourceSelectorContract.WRITE_CAPABILITY_ID),
                    selectors,
                    EditorAnimationResourceAccessTest.class.getClassLoader());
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
        static List<FakeLambdaUndo> sink = new ArrayList<>();
        private final List<FakeUndo> edits = new ArrayList<>();

        public boolean add(final FakeUndo undo, final boolean merge) {
            if (undo instanceof FakeLambdaUndo lu) {
                sink.add(lu);
            }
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
        public FakeGroupUndo begin(final String label) {
            return new FakeGroupUndo();
        }

        public boolean end(final boolean aborted, final Object ignored) {
            return true;
        }
    }

    public static final class FakeCompletePack {
        public void updateProject() {}

        public void repaint(final boolean now) {}
    }

    public static final class FakeFileContent {
        private final FakeSceneDocument doc;

        FakeFileContent(final FakeSceneDocument doc) {
            this.doc = doc;
        }

        public FakeSceneDocument getCurrentSceneDocument() {
            return doc;
        }

        public List<FakeSceneDocument> getSceneDocuments() {
            return List.of(doc);
        }
    }

    public static final class FakeSceneDocument {
        private final FakeEditMode editMode = new FakeEditMode();
        private final FakeCompletePack completePack = new FakeCompletePack();
        int resetAllViewContextCount = 0;
        int updateModifiedCount = 0;

        public FakeEditMode editMode() {
            return editMode;
        }

        public FakeCompletePack completePack() {
            return completePack;
        }

        public void resetAllViewContext() {
            resetAllViewContextCount++;
        }

        public void updateModified() {
            updateModifiedCount++;
        }
    }

    public static final class FakeAnimation {
        private final FakeResourceManager resourceManager;
        private final List<FakeScene> scenes;

        FakeAnimation(final FakeResourceManager resourceManager, final List<FakeScene> scenes) {
            this.resourceManager = resourceManager;
            this.scenes = scenes;
        }

        public FakeResourceManager getResourceManager() {
            return resourceManager;
        }

        public List<FakeScene> getSceneList() {
            return scenes;
        }
    }

    public static final class FakeScene {
        private final String guid;
        private final String name;
        private final FakeTrack rootTrack;

        FakeScene(final String guid, final String name, final List<FakeTrack> tracks) {
            this.guid = guid;
            this.name = name;
            this.rootTrack = new FakeTrack("root-track", "Root", tracks);
        }

        public String getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public FakeTrack getRootTrack() {
            return rootTrack;
        }
    }

    public static final class FakeTrack {
        private final String guid;
        private final String name;
        private final List<FakeTrack> children;

        FakeTrack(final String guid, final String name) {
            this(guid, name, List.of());
        }

        FakeTrack(final String guid, final String name, final List<FakeTrack> children) {
            this.guid = guid;
            this.name = name;
            this.children = children;
        }

        public String getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public List<FakeTrack> getChildren() {
            return children;
        }
    }

    public static final class FakeResourceManager {
        private final FakeResourceGroup rootGroup;
        int updateMapCount = 0;

        FakeResourceManager(final FakeResourceGroup rootGroup) {
            this.rootGroup = rootGroup;
        }

        public FakeResourceGroup getRootGroup() {
            return rootGroup;
        }

        public void updateMap() {
            updateMapCount++;
        }
    }

    public abstract static class FakeResourceEntry {
        final String guid;
        FakeResourceGroup parent;

        FakeResourceEntry(final String guid, final FakeResourceGroup parent) {
            this.guid = guid;
            this.parent = parent;
        }

        public String getGuid() {
            return guid;
        }

        public FakeResourceGroup getParent() {
            return parent;
        }
    }

    public static final class FakeResourceGroup extends FakeResourceEntry {
        static AtomicInteger seq = new AtomicInteger(1);
        private String name;
        private final List<FakeResourceEntry> children = new ArrayList<>();

        public FakeResourceGroup(final String name) {
            this("created-grp-" + seq.getAndIncrement(), name, null);
        }

        FakeResourceGroup(final String guid, final String name, final FakeResourceGroup parent) {
            super(guid, parent);
            this.name = name;
        }

        public String getName() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public List<FakeResourceEntry> getChildren() {
            return children;
        }

        public void addEntry(final FakeResourceEntry entry, final int index) {
            entry.parent = this;
            if (index < 0 || index >= children.size()) {
                children.add(entry);
            } else {
                children.add(index, entry);
            }
        }

        public void removeEntry(final FakeResourceEntry entry) {
            if (children.remove(entry)) {
                entry.parent = null;
            }
        }
    }

    public static final class FakeResourceData extends FakeResourceEntry {
        private String name;
        private String customName;
        private final FakeResourceRef ref;

        FakeResourceData(
                final String guid, final String name, final FakeResourceRef ref, final FakeResourceGroup parent) {
            super(guid, parent);
            this.name = name;
            this.ref = ref;
        }

        public String getName() {
            return name;
        }

        public String getCustomName() {
            return customName;
        }

        public String getPath() {
            return ref.getSrcFile() == null ? null : ref.getSrcFile().getAbsolutePath();
        }

        public FakeResourceRef getResourceRef() {
            return ref;
        }

        public boolean isValid() {
            return ref.isValid();
        }

        public void rename(final String newName) {
            this.name = newName;
            this.customName = newName;
        }
    }

    public static final class FakeReloadContext {}

    public static final class FakeReloadContextCompanion {
        public static final FakeReloadContextCompanion INSTANCE = new FakeReloadContextCompanion();

        public FakeReloadContext create() {
            return new FakeReloadContext();
        }
    }

    public static class FakeResourceRef {
        private File srcFile;
        private final List<Object> users;
        int reloadCount = 0;
        int reloadWithContextCount = 0;
        int fireReloadCount = 0;

        FakeResourceRef(final File srcFile, final List<Object> users) {
            this.srcFile = srcFile;
            this.users = users;
        }

        public File getSrcFile() {
            return srcFile;
        }

        public void setSrcFile(final File srcFile) {
            this.srcFile = srcFile;
        }

        public boolean isValid() {
            return srcFile != null && srcFile.exists();
        }

        public boolean isAvailable() {
            return isValid();
        }

        public List<Object> getUsers() {
            return users;
        }

        public void reload(final FakeReloadContext context) {
            if (context == null) {
                throw new IllegalArgumentException("reload context must not be null");
            }
            reloadWithContextCount++;
            reloadCount++;
        }

        public void fireReload() {
            fireReloadCount++;
            reloadCount++;
        }
    }

    public static final class FakeModelRef extends FakeResourceRef {
        FakeModelRef(final File srcFile, final List<Object> users) {
            super(srcFile, users);
        }

        @Override
        public void reload(final FakeReloadContext context) {
            super.reload(context);
        }
    }

    public static final class FakeMoc3Ref extends FakeResourceRef {
        FakeMoc3Ref(final File srcFile) {
            super(srcFile, List.of());
        }
    }

    public static final class FakeSoundRef extends FakeResourceRef {
        FakeSoundRef(final File srcFile) {
            super(srcFile, List.of());
        }
    }

    public static final class FakeImageRef extends FakeResourceRef {
        FakeImageRef(final File srcFile) {
            super(srcFile, List.of());
        }
    }

    public static final class FakeGuideRef extends FakeResourceRef {
        FakeGuideRef(final File srcFile) {
            super(srcFile, List.of());
        }
    }

    public static final class FakeQtRef extends FakeResourceRef {
        FakeQtRef(final File srcFile) {
            super(srcFile, List.of());
        }
    }
}
