package dev.turboism.adapter.cubism.editor.texture;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdReplaceSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRawImagePsdSelectorContract;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Synthetic host-free coverage for grant-backed external PSD raw-image replacement. */
public class EditorRawImagePsdReimportAccessTest {

    @BeforeEach
    void resetFixture() {
        SyntheticReplaceProcess.reset();
        SyntheticMutableReplaceProcess.reset();
        SyntheticPsdParser.reset();
    }

    @Test
    void replacesMatchedRawImagesStagesRegularFileAndCleansUpStage(@TempDir final Path temp) throws Exception {
        final Path psd = temp.resolve("updated-character.psd");
        Files.writeString(psd, "8BPS-fake-psd-payload");
        final java.nio.file.attribute.FileTime expectedMtime =
                java.nio.file.attribute.FileTime.fromMillis(1_700_000_987_000L);
        Files.setLastModifiedTime(psd, expectedMtime);

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var target2 = new SyntheticRawLayeredImage("raw-2", "Outfit.psd");
        final var modelSource = new SyntheticModelSource(
                new SyntheticTextureManager(List.of(new SyntheticWrapper(target1), new SyntheticWrapper(target2))));

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1"), new RawImageId("raw-2")),
                psd,
                "reimport.psd");

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertEquals("reimport.psd", result.commandId());
        assertSame(app, SyntheticReplaceProcess.lastAppController);
        assertSame(document, SyntheticReplaceProcess.lastDocument);
        assertEquals(List.of(target1, target2), SyntheticReplaceProcess.lastTargets);
        assertEquals("updated-character.psd", SyntheticPsdParser.lastConstructedName);
        assertEquals("updated-character.psd", SyntheticPsdParser.lastParsedFile.getName());
        assertEquals("updated-character.psd", SyntheticReplaceProcess.lastStage.getName());
        assertEquals(expectedMtime.toMillis(), SyntheticPsdParser.lastParsedLastModified);
        assertEquals(expectedMtime.toMillis(), SyntheticReplaceProcess.lastStageLastModified);
        assertTrue(
                SyntheticReplaceProcess.lastStage.getParentFile().getName().startsWith("turboism-psd-reimport-"),
                "staged file must reside inside a private turboism-psd-reimport-* directory");
        assertNotEquals(psd.toFile(), SyntheticReplaceProcess.lastStage);
        assertFalse(
                SyntheticReplaceProcess.lastStage.exists(),
                "temporary staged PSD must be deleted after native replace completes");
        assertFalse(
                SyntheticReplaceProcess.lastStage.getParentFile().exists(),
                "private temporary staging directory must be deleted after native replace completes");
        assertEquals(1, SyntheticReplaceProcess.callCount);
    }

    @Test
    void cleansUpPrivateStagingDirectoryOnParseFailureAndNativeReplaceException(@TempDir final Path temp)
            throws Exception {
        final Path psd = temp.resolve("cleanup-case.psd");
        Files.writeString(psd, "8BPS-cleanup-payload");

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        // 1. Parse failure must delete staged file and its private staging directory.
        SyntheticPsdParser.failNextParse = true;
        final EditorCommandResult parseFailure = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"), app, document, modelSource, List.of(new RawImageId("raw-1")), psd, "reimport.psd");
        assertEquals(EditorCommandResult.Status.FAILED, parseFailure.status());
        assertNotNull(SyntheticPsdParser.lastParsedFile);
        assertFalse(SyntheticPsdParser.lastParsedFile.exists(), "staged file must be deleted on parse failure");
        assertFalse(
                SyntheticPsdParser.lastParsedFile.getParentFile().exists(),
                "private staging directory must be deleted on parse failure");

        // 2. Native replace exception must delete staged file and its private staging directory.
        SyntheticPsdParser.reset();
        SyntheticReplaceProcess.reset();
        SyntheticReplaceProcess.onReplace = incoming -> {
            throw new IllegalStateException("simulated native replace failure");
        };
        final EditorCommandResult nativeFailure = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"), app, document, modelSource, List.of(new RawImageId("raw-1")), psd, "reimport.psd");
        assertEquals(EditorCommandResult.Status.FAILED, nativeFailure.status());
        assertNotNull(SyntheticReplaceProcess.lastStage);
        assertFalse(SyntheticReplaceProcess.lastStage.exists(), "staged file must be deleted on native exception");
        assertFalse(
                SyntheticReplaceProcess.lastStage.getParentFile().exists(),
                "private staging directory must be deleted on native exception");
    }

    @Test
    void fallsBackToSafeReimportBasenameForReservedDeviceNameAndRejectsSymlink(@TempDir final Path temp)
            throws Exception {
        final Path reservedPsd = temp.resolve("CON.psd");
        Files.writeString(reservedPsd, "8BPS-reserved-name-payload");
        final java.nio.file.attribute.FileTime expectedMtime =
                java.nio.file.attribute.FileTime.fromMillis(1_700_000_654_000L);
        Files.setLastModifiedTime(reservedPsd, expectedMtime);

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final EditorCommandResult reservedResult = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1")),
                reservedPsd,
                "reimport.psd");
        assertEquals(EditorCommandResult.Status.EXECUTED, reservedResult.status());
        assertEquals("reimport.psd", SyntheticPsdParser.lastConstructedName);
        assertEquals("reimport.psd", SyntheticPsdParser.lastParsedFile.getName());
        assertEquals("reimport.psd", SyntheticReplaceProcess.lastStage.getName());
        assertEquals(expectedMtime.toMillis(), SyntheticReplaceProcess.lastStageLastModified);
        assertFalse(SyntheticReplaceProcess.lastStage.exists());
        assertFalse(SyntheticReplaceProcess.lastStage.getParentFile().exists());

        // Symlink source must be rejected without staging or parsing.
        SyntheticPsdParser.reset();
        SyntheticReplaceProcess.reset();
        final Path targetPsd = temp.resolve("real.psd");
        Files.writeString(targetPsd, "8BPS-real-payload");
        final Path symlinkPsd = temp.resolve("link.psd");
        Files.createSymbolicLink(symlinkPsd, targetPsd);
        final EditorCommandResult symlinkResult = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1")),
                symlinkPsd,
                "reimport.psd");
        assertEquals(EditorCommandResult.Status.REJECTED, symlinkResult.status());
        assertNull(SyntheticPsdParser.lastParsedFile, "symlink source must be rejected before staging or parsing");
        assertEquals(0, SyntheticReplaceProcess.callCount);
    }

    @Test
    void publishesPsdTextureReplaceLifecycleEventsForSingleAndMultiTargetReimport(@TempDir final Path temp)
            throws Exception {
        final Path psd = temp.resolve("lifecycle-reimport.psd");
        Files.writeString(psd, "8BPS-fake-psd-payload");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.psd-reimport.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<PsdTextureReplaceLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(3);

            bus.subscribe(PsdTextureReplaceLifecycleEvent.BeforeVeto.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final PsdTextureReplaceLifecycleEvents lifecycleEvents = new PsdTextureReplaceLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
            final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                    new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
            final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
            final var target2 = new SyntheticRawLayeredImage("raw-2", "Outfit.psd");
            final var modelSource = new SyntheticModelSource(
                    new SyntheticTextureManager(List.of(new SyntheticWrapper(target1), new SyntheticWrapper(target2))));
            final String canonicalModelIdentity = "session-psd:model-guid-42:3";
            final RawImageId expectedIncoming = new RawImageId("incoming-lifecycle-reimport.psd");
            SyntheticReplaceProcess.onReplace = incoming -> {
                modelSource
                        .getTextureManager()
                        .getRawImages()
                        .removeIf(w -> w.getImage()
                                .getGuid()
                                .getValue()
                                .equals(incoming.getGuid().getValue()));
                modelSource.getTextureManager().getRawImages().add(new SyntheticWrapper(incoming));
            };

            // Single-target re-import
            final EditorCommandResult single = EditorRawImagePsdReimportAccess.replaceRawImages(
                    resolver("5.3.05"),
                    app,
                    document,
                    modelSource,
                    List.of(new RawImageId("raw-1")),
                    psd,
                    "reimport.psd",
                    canonicalModelIdentity,
                    lifecycleEvents);
            assertEquals(EditorCommandResult.Status.EXECUTED, single.status());
            assertFalse(lifecycleEvents.isActiveOnCurrentThread());

            // Multi-target re-import
            final EditorCommandResult multi = EditorRawImagePsdReimportAccess.replaceRawImages(
                    resolver("5.3.05"),
                    app,
                    document,
                    modelSource,
                    List.of(new RawImageId("raw-1"), new RawImageId("raw-2")),
                    psd,
                    "reimport.psd",
                    canonicalModelIdentity,
                    lifecycleEvents);
            assertEquals(EditorCommandResult.Status.EXECUTED, multi.status());
            assertFalse(lifecycleEvents.isActiveOnCurrentThread());

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertTrue(
                    recorded.stream().allMatch(e -> canonicalModelIdentity.equals(e.modelIdentity())),
                    "every PSD re-import lifecycle event must carry the canonical EditorModelGeneration identity");
            assertEquals(
                    3,
                    recorded.stream()
                            .filter(PsdTextureReplaceLifecycleEvent.BeforeVeto.class::isInstance)
                            .count());
            assertEquals(
                    3,
                    recorded.stream()
                            .filter(PsdTextureReplaceLifecycleEvent.Before.class::isInstance)
                            .count());
            final List<PsdTextureReplaceLifecycleEvent.On> ons = recorded.stream()
                    .filter(PsdTextureReplaceLifecycleEvent.On.class::isInstance)
                    .map(PsdTextureReplaceLifecycleEvent.On.class::cast)
                    .toList();
            assertEquals(3, ons.size());
            assertTrue(
                    ons.stream().allMatch(e -> e.replacedRawImage().equals(java.util.Optional.of(expectedIncoming))),
                    "On events must report the observed incoming RawImageId");
            final List<PsdTextureReplaceLifecycleEvent.After> afters = recorded.stream()
                    .filter(PsdTextureReplaceLifecycleEvent.After.class::isInstance)
                    .map(PsdTextureReplaceLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(3, afters.size());
            assertTrue(afters.stream().allMatch(PsdTextureReplaceLifecycleEvent.After::succeeded));
            assertTrue(afters.stream().allMatch(e -> "EXECUTED".equals(e.statusCode())));
            assertTrue(afters.stream()
                    .allMatch(e -> e.operation()
                            == PsdTextureReplaceLifecycleEvent.Operation.REIMPORT_PSD_REPLACE_RAW_IMAGES));

            // Active outer scope suppresses duplicate publication.
            recorded.clear();
            final EditorCommandResult suppressed =
                    lifecycleEvents.runWithinActiveScope(() -> EditorRawImagePsdReimportAccess.replaceRawImages(
                            resolver("5.3.05"),
                            app,
                            document,
                            modelSource,
                            List.of(new RawImageId("raw-1")),
                            psd,
                            "reimport.psd",
                            canonicalModelIdentity,
                            lifecycleEvents));
            assertEquals(EditorCommandResult.Status.EXECUTED, suppressed.status());
            assertTrue(recorded.isEmpty(), "nested active scope must not double-publish PSD lifecycle events");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void suppressesOnAndMarksAfterFailedWhenNativeReplaceIsUnobserved(@TempDir final Path temp) throws Exception {
        final Path psd = temp.resolve("unobserved-reimport.psd");
        Files.writeString(psd, "8BPS-fake-psd-payload");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.psd-reimport.unobserved");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<PsdTextureReplaceLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(1);

            bus.subscribe(PsdTextureReplaceLifecycleEvent.BeforeVeto.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final PsdTextureReplaceLifecycleEvents lifecycleEvents = new PsdTextureReplaceLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
            final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                    new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
            final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
            final var modelSource =
                    new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));
            final String canonicalModelIdentity = "session-psd:model-guid-99:1";

            // SyntheticReplaceProcess does not insert the incoming raw image into modelSource -> unobserved.
            final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                    resolver("5.3.05"),
                    app,
                    document,
                    modelSource,
                    List.of(new RawImageId("raw-1")),
                    psd,
                    "reimport.psd",
                    canonicalModelIdentity,
                    lifecycleEvents);
            assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));

            assertTrue(recorded.stream().allMatch(e -> canonicalModelIdentity.equals(e.modelIdentity())));
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PsdTextureReplaceLifecycleEvent.BeforeVeto.class::isInstance)
                            .count());
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PsdTextureReplaceLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    0,
                    recorded.stream()
                            .filter(PsdTextureReplaceLifecycleEvent.On.class::isInstance)
                            .count(),
                    "On must not be emitted when replacement is not observed in modelSource");
            final List<PsdTextureReplaceLifecycleEvent.After> afters = recorded.stream()
                    .filter(PsdTextureReplaceLifecycleEvent.After.class::isInstance)
                    .map(PsdTextureReplaceLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(1, afters.size());
            assertFalse(afters.get(0).succeeded());
            assertEquals("NATIVE_RETURNED_UNVERIFIED", afters.get(0).statusCode());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoOnPsdReimportAbortsWithRejectedBeforeStagingOrHostMutation(@TempDir final Path temp)
            throws Exception {
        final Path psd = temp.resolve("vetoed-reimport.psd");
        Files.writeString(psd, "8BPS-fake-psd-payload");

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.psd-reimport.veto");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<PsdTextureReplaceLifecycleEvent> recorded = new CopyOnWriteArrayList<>();

            bus.subscribe(PsdTextureReplaceLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (e.targetRawImage().equals(new RawImageId("raw-2"))) {
                    e.cancel("raw-2-locked");
                }
            });
            bus.subscribe(PsdTextureReplaceLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.After.class, recorded::add);

            final PsdTextureReplaceLifecycleEvents lifecycleEvents = new PsdTextureReplaceLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);

            final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
            final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                    new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
            final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
            final var target2 = new SyntheticRawLayeredImage("raw-2", "Outfit.psd");
            final var modelSource = new SyntheticModelSource(
                    new SyntheticTextureManager(List.of(new SyntheticWrapper(target1), new SyntheticWrapper(target2))));

            final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                    resolver("5.3.05"),
                    app,
                    document,
                    modelSource,
                    List.of(new RawImageId("raw-1"), new RawImageId("raw-2")),
                    psd,
                    "reimport.psd",
                    lifecycleEvents);

            assertEquals(EditorCommandResult.Status.REJECTED, result.status());
            assertEquals(0, SyntheticReplaceProcess.callCount, "veto must prevent native replace");
            assertNull(SyntheticPsdParser.lastParsedFile, "veto must happen before staging or parsing");
            assertEquals(2, recorded.size());
            assertTrue(recorded.stream().allMatch(PsdTextureReplaceLifecycleEvent.BeforeVeto.class::isInstance));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void rejectsMissingRawImageTargetBeforeStagingOrNativeMutation(@TempDir final Path temp) throws Exception {
        final Path psd = temp.resolve("updated.psd");
        Files.writeString(psd, "8BPS-fake-psd-payload");

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1"), new RawImageId("raw-missing")),
                psd,
                "reimport.psd");

        assertEquals(EditorCommandResult.Status.REJECTED, result.status());
        assertEquals(0, SyntheticReplaceProcess.callCount);
    }

    @Test
    void rejectsWhenCubismEditIsAlreadyInProgress(@TempDir final Path temp) throws Exception {
        final Path psd = temp.resolve("updated.psd");
        Files.writeString(psd, "8BPS-fake-psd-payload");

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(true));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"), app, document, modelSource, List.of(new RawImageId("raw-1")), psd, "reimport.psd");

        assertEquals(EditorCommandResult.Status.INVALID_STATE, result.status());
        assertEquals(0, SyntheticReplaceProcess.callCount);
    }

    @Test
    void rejectsEmptyPsdFileAndReportsFailedWhenParseFails(@TempDir final Path temp) throws Exception {
        final Path emptyPsd = temp.resolve("empty.psd");
        Files.writeString(emptyPsd, "");

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final EditorCommandResult emptyResult = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1")),
                emptyPsd,
                "reimport.psd");
        assertEquals(EditorCommandResult.Status.REJECTED, emptyResult.status());

        final Path corruptPsd = temp.resolve("corrupt.psd");
        Files.writeString(corruptPsd, "not-a-valid-psd");
        SyntheticPsdParser.failNextParse = true;
        final EditorCommandResult parseResult = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1")),
                corruptPsd,
                "reimport.psd");
        assertEquals(EditorCommandResult.Status.FAILED, parseResult.status());
        assertEquals(0, SyntheticReplaceProcess.callCount);
    }

    @Test
    void stagesParsesAndDeletesOffEdtWhileNativeReplaceRunsOnEdt(@TempDir final Path temp) throws Exception {
        final Path psd = temp.resolve("thread-affinity.psd");
        Files.writeString(psd, "8BPS-thread-affinity-payload");

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final AtomicBoolean edtResponsiveDuringParse = new AtomicBoolean(false);
        SyntheticPsdParser.onParse = () -> {
            assertFalse(SwingUtilities.isEventDispatchThread(), "CPsdDocument parsing must execute off the Swing EDT");
            final CountDownLatch edtProbe = new CountDownLatch(1);
            SwingUtilities.invokeLater(edtProbe::countDown);
            try {
                edtResponsiveDuringParse.set(edtProbe.await(2, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"), app, document, modelSource, List.of(new RawImageId("raw-1")), psd, "reimport.psd");

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertFalse(SyntheticPsdParser.parseCalledOnEdt, "CPsdDocument parse must run off the Swing EDT");
        assertFalse(SyntheticPsdParser.constructCalledOnEdt, "CLayeredImage construct must run off the Swing EDT");
        assertTrue(edtResponsiveDuringParse.get(), "Swing EDT must stay responsive while PSD is being parsed");
        assertTrue(SyntheticReplaceProcess.replaceCalledOnEdt, "native PSD replace must run on the Swing EDT");
        assertTrue(
                SyntheticReplaceProcess.stageExistedDuringReplace,
                "staged file must remain present during EDT native replace and be deleted afterward on worker thread");
        assertNotNull(SyntheticReplaceProcess.lastStage);
        assertFalse(
                SyntheticReplaceProcess.lastStage.exists(),
                "temporary staged PSD must be deleted on the worker thread after EDT replace returns");
    }

    @Test
    void abortsWithInvalidStateAndDeletesStageWhenDocumentSwitchesDuringOffEdtParse(@TempDir final Path temp)
            throws Exception {
        final Path psd = temp.resolve("doc-switch.psd");
        Files.writeString(psd, "8BPS-doc-switch-payload");

        final var editMode = new SyntheticMutableEditMode(false);
        final var originalDoc = new SyntheticMutableDocument(editMode);
        final var switchedDoc = new SyntheticMutableDocument(new SyntheticMutableEditMode(false));
        final var app = new SyntheticMutableAppController(originalDoc);
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        SyntheticPsdParser.onParse = () -> app.currentDocument = switchedDoc;

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                mutableResolver("5.3.05"),
                app,
                originalDoc,
                modelSource,
                List.of(new RawImageId("raw-1")),
                psd,
                "reimport.psd");

        assertEquals(EditorCommandResult.Status.INVALID_STATE, result.status());
        assertEquals(0, SyntheticMutableReplaceProcess.callCount, "native replace must not run for stale document");
        assertNotNull(SyntheticPsdParser.lastParsedFile, "staged file should have been created before parse");
        assertFalse(
                SyntheticPsdParser.lastParsedFile.exists(),
                "staged file must be deleted on worker thread when document switches mid-parse");
    }

    @Test
    void abortsWithInvalidStateAndDeletesStageWhenEditStartsDuringOffEdtParse(@TempDir final Path temp)
            throws Exception {
        final Path psd = temp.resolve("edit-starts.psd");
        Files.writeString(psd, "8BPS-edit-starts-payload");

        final var editMode = new SyntheticMutableEditMode(false);
        final var document = new SyntheticMutableDocument(editMode);
        final var app = new SyntheticMutableAppController(document);
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        SyntheticPsdParser.onParse = () -> editMode.editing = true;

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                mutableResolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1")),
                psd,
                "reimport.psd");

        assertEquals(EditorCommandResult.Status.INVALID_STATE, result.status());
        assertEquals(0, SyntheticMutableReplaceProcess.callCount, "native replace must not run when edit starts");
        assertNotNull(SyntheticPsdParser.lastParsedFile);
        assertFalse(
                SyntheticPsdParser.lastParsedFile.exists(),
                "staged file must be deleted on worker thread when active edit starts mid-parse");
    }

    @Test
    void rejectsPsdExceedingMaxStageBytesLimit(@TempDir final Path temp) throws Exception {
        final Path oversized = temp.resolve("oversized.psd");
        Files.write(oversized, new byte[4096]);

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1")),
                oversized,
                "reimport.psd",
                1024L);

        assertEquals(EditorCommandResult.Status.REJECTED, result.status());
        assertNull(SyntheticPsdParser.lastParsedFile, "oversized PSD must be rejected before parsing");
        assertEquals(0, SyntheticReplaceProcess.callCount);
    }

    @Test
    void edtHoldTimeExcludesLargePsdCopyParseAndCleanup(@TempDir final Path temp) throws Exception {
        final Path largePsd = temp.resolve("large-model.psd");
        final byte[] chunk = new byte[1024 * 1024];
        try (var out = Files.newOutputStream(largePsd)) {
            for (int i = 0; i < 16; i++) {
                out.write(chunk);
            }
        }

        final var app = new EditorRawImagePsdReplaceNativeFixture.SyntheticAppController();
        final var document = new EditorRawImagePsdReplaceNativeFixture.SyntheticDocument(
                new EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode(false));
        final var target1 = new SyntheticRawLayeredImage("raw-1", "Body.psd");
        final var modelSource =
                new SyntheticModelSource(new SyntheticTextureManager(List.of(new SyntheticWrapper(target1))));

        final AtomicLong edtProbeLatencyNanos = new AtomicLong(-1L);
        SyntheticPsdParser.onParse = () -> {
            // Simulate a heavy off-EDT native parse while measuring Swing EDT responsiveness.
            final long start = System.nanoTime();
            final CountDownLatch probe = new CountDownLatch(1);
            SwingUtilities.invokeLater(() -> {
                edtProbeLatencyNanos.set(System.nanoTime() - start);
                probe.countDown();
            });
            try {
                assertTrue(probe.await(2, TimeUnit.SECONDS), "EDT must respond promptly during off-EDT parse");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            // Burn 100 ms off-EDT to represent native PSD decoding work.
            final long busyUntil = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(100);
            while (System.nanoTime() < busyUntil) {
                Thread.onSpinWait();
            }
        };

        final long wallStart = System.nanoTime();
        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                resolver("5.3.05"),
                app,
                document,
                modelSource,
                List.of(new RawImageId("raw-1")),
                largePsd,
                "reimport.psd");
        final long totalWallMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - wallStart);
        final long edtProbeMs = TimeUnit.NANOSECONDS.toMillis(edtProbeLatencyNanos.get());

        assertEquals(EditorCommandResult.Status.EXECUTED, result.status());
        assertTrue(totalWallMs >= 90, "total wall time should include the 100 ms off-EDT parse");
        assertTrue(
                edtProbeMs >= 0 && edtProbeMs < totalWallMs,
                "EDT probe latency (" + edtProbeMs + "ms) must remain far below total off-EDT copy+parse wall time ("
                        + totalWallMs + "ms)");
    }

    private static VerifiedMemberResolver resolver(final String version) {
        final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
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
                        "()L" + internal(EditorRawImagePsdReplaceNativeFixture.SyntheticEditMode.class) + ";"));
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
                        internal(SyntheticRawLayeredImage.class)));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_CLASS_ALIAS,
                        internal(SyntheticReplaceProcess.class)));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_INSTANCE_ALIAS,
                StaticSelector.field(
                        EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_INSTANCE_ALIAS,
                        internal(SyntheticReplaceProcess.class),
                        "INSTANCE",
                        "L" + internal(SyntheticReplaceProcess.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_REPLACE_ALIAS,
                method(
                        EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_REPLACE_ALIAS,
                        SyntheticReplaceProcess.class,
                        "a",
                        "(L" + internal(EditorRawImagePsdReplaceNativeFixture.SyntheticAppController.class) + ";L"
                                + internal(SyntheticRawLayeredImage.class)
                                + ";Ljava/io/File;L"
                                + internal(EditorRawImagePsdReplaceNativeFixture.SyntheticDocument.class)
                                + ";Ljava/util/List;)V"));

        // Source binding & PSD parse selectors
        selectors.put(
                EditorRawImagePsdSelectorContract.MODEL_SOURCE_TEXTURE_MANAGER_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.MODEL_SOURCE_TEXTURE_MANAGER_ALIAS,
                        SyntheticModelSource.class,
                        "getTextureManager",
                        "()L" + internal(SyntheticTextureManager.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.TEXTURE_MANAGER_RAW_IMAGES_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.TEXTURE_MANAGER_RAW_IMAGES_ALIAS,
                        SyntheticTextureManager.class,
                        "getRawImages",
                        "()Ljava/util/List;"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS,
                        SyntheticWrapper.class,
                        "getImage",
                        "()L" + internal(SyntheticRawLayeredImage.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_GUID_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_GUID_ALIAS,
                        SyntheticRawLayeredImage.class,
                        "getGuid",
                        "()L" + internal(SyntheticGuid.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_NAME_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_NAME_ALIAS,
                        SyntheticRawLayeredImage.class,
                        "getName",
                        "()Ljava/lang/String;"));
        selectors.put(
                EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS,
                        SyntheticGuid.class,
                        "getValue",
                        "()Ljava/lang/String;"));
        selectors.put(
                EditorRawImagePsdSelectorContract.PSD_DOCUMENT_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdSelectorContract.PSD_DOCUMENT_CLASS_ALIAS, internal(SyntheticPsdDoc.class)));
        selectors.put(
                EditorRawImagePsdSelectorContract.PSD_DOCUMENT_COMPANION_ALIAS,
                StaticSelector.field(
                        EditorRawImagePsdSelectorContract.PSD_DOCUMENT_COMPANION_ALIAS,
                        internal(SyntheticPsdParser.class),
                        "INSTANCE",
                        "L" + internal(SyntheticPsdParser.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.put(
                EditorRawImagePsdSelectorContract.PSD_DOCUMENT_PARSE_FILE_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.PSD_DOCUMENT_PARSE_FILE_ALIAS,
                        SyntheticPsdParser.class,
                        "parse",
                        "(Ljava/io/File;ZZ)L" + internal(SyntheticPsdDoc.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_FROM_PSD_ALIAS,
                StaticSelector.constructor(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_FROM_PSD_ALIAS,
                        internal(SyntheticRawLayeredImage.class),
                        "(L" + internal(SyntheticPsdDoc.class) + ";Ljava/io/File;Ljava/lang/String;)V",
                        StaticSelector.ACCESS_PUBLIC));

        return TestVerifiedResolvers.create(
                version,
                EditorRawImagePsdReplaceSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorRawImagePsdReplaceSelectorContract.CAPABILITY_ID,
                        EditorRawImagePsdSelectorContract.CAPABILITY_ID),
                List.copyOf(selectors.values()),
                EditorRawImagePsdReimportAccessTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver mutableResolver(final String version) {
        final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.APP_CONTROLLER_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdReplaceSelectorContract.APP_CONTROLLER_CLASS_ALIAS,
                        internal(SyntheticMutableAppController.class)));
        selectors.put(
                "cubism.editor-model.app-controller.current-document",
                method(
                        "cubism.editor-model.app-controller.current-document",
                        SyntheticMutableAppController.class,
                        "getCurrentDocument",
                        "()L" + internal(SyntheticMutableDocument.class) + ";"));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.MODELING_DOCUMENT_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdReplaceSelectorContract.MODELING_DOCUMENT_CLASS_ALIAS,
                        internal(SyntheticMutableDocument.class)));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.CURRENT_EDIT_MODE_ALIAS,
                method(
                        EditorRawImagePsdReplaceSelectorContract.CURRENT_EDIT_MODE_ALIAS,
                        SyntheticMutableDocument.class,
                        "getCurrentEditMode",
                        "()L" + internal(SyntheticMutableEditMode.class) + ";"));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.EDITING_STATE_ALIAS,
                method(
                        EditorRawImagePsdReplaceSelectorContract.EDITING_STATE_ALIAS,
                        SyntheticMutableEditMode.class,
                        "isEditing",
                        "()Z"));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.LAYERED_IMAGE_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdReplaceSelectorContract.LAYERED_IMAGE_CLASS_ALIAS,
                        internal(SyntheticRawLayeredImage.class)));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_CLASS_ALIAS,
                        internal(SyntheticMutableReplaceProcess.class)));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_INSTANCE_ALIAS,
                StaticSelector.field(
                        EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_PROCESS_INSTANCE_ALIAS,
                        internal(SyntheticMutableReplaceProcess.class),
                        "INSTANCE",
                        "L" + internal(SyntheticMutableReplaceProcess.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.put(
                EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_REPLACE_ALIAS,
                method(
                        EditorRawImagePsdReplaceSelectorContract.PSD_IMPORT_REPLACE_ALIAS,
                        SyntheticMutableReplaceProcess.class,
                        "a",
                        "(L" + internal(SyntheticMutableAppController.class) + ";L"
                                + internal(SyntheticRawLayeredImage.class)
                                + ";Ljava/io/File;L"
                                + internal(SyntheticMutableDocument.class)
                                + ";Ljava/util/List;)V"));
        selectors.put(
                EditorRawImagePsdSelectorContract.MODEL_SOURCE_TEXTURE_MANAGER_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.MODEL_SOURCE_TEXTURE_MANAGER_ALIAS,
                        SyntheticModelSource.class,
                        "getTextureManager",
                        "()L" + internal(SyntheticTextureManager.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.TEXTURE_MANAGER_RAW_IMAGES_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.TEXTURE_MANAGER_RAW_IMAGES_ALIAS,
                        SyntheticTextureManager.class,
                        "getRawImages",
                        "()Ljava/util/List;"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_WRAPPER_IMAGE_ALIAS,
                        SyntheticWrapper.class,
                        "getImage",
                        "()L" + internal(SyntheticRawLayeredImage.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_GUID_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_GUID_ALIAS,
                        SyntheticRawLayeredImage.class,
                        "getGuid",
                        "()L" + internal(SyntheticGuid.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_NAME_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_NAME_ALIAS,
                        SyntheticRawLayeredImage.class,
                        "getName",
                        "()Ljava/lang/String;"));
        selectors.put(
                EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.GUID_VALUE_ALIAS,
                        SyntheticGuid.class,
                        "getValue",
                        "()Ljava/lang/String;"));
        selectors.put(
                EditorRawImagePsdSelectorContract.PSD_DOCUMENT_CLASS_ALIAS,
                StaticSelector.classSelector(
                        EditorRawImagePsdSelectorContract.PSD_DOCUMENT_CLASS_ALIAS, internal(SyntheticPsdDoc.class)));
        selectors.put(
                EditorRawImagePsdSelectorContract.PSD_DOCUMENT_COMPANION_ALIAS,
                StaticSelector.field(
                        EditorRawImagePsdSelectorContract.PSD_DOCUMENT_COMPANION_ALIAS,
                        internal(SyntheticPsdParser.class),
                        "INSTANCE",
                        "L" + internal(SyntheticPsdParser.class) + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.put(
                EditorRawImagePsdSelectorContract.PSD_DOCUMENT_PARSE_FILE_ALIAS,
                method(
                        EditorRawImagePsdSelectorContract.PSD_DOCUMENT_PARSE_FILE_ALIAS,
                        SyntheticPsdParser.class,
                        "parse",
                        "(Ljava/io/File;ZZ)L" + internal(SyntheticPsdDoc.class) + ";"));
        selectors.put(
                EditorRawImagePsdSelectorContract.LAYERED_IMAGE_FROM_PSD_ALIAS,
                StaticSelector.constructor(
                        EditorRawImagePsdSelectorContract.LAYERED_IMAGE_FROM_PSD_ALIAS,
                        internal(SyntheticRawLayeredImage.class),
                        "(L" + internal(SyntheticPsdDoc.class) + ";Ljava/io/File;Ljava/lang/String;)V",
                        StaticSelector.ACCESS_PUBLIC));

        return TestVerifiedResolvers.create(
                version,
                EditorRawImagePsdReplaceSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorRawImagePsdReplaceSelectorContract.CAPABILITY_ID,
                        EditorRawImagePsdSelectorContract.CAPABILITY_ID),
                List.copyOf(selectors.values()),
                EditorRawImagePsdReimportAccessTest.class.getClassLoader());
    }

    public static final class SyntheticMutableAppController {
        public volatile SyntheticMutableDocument currentDocument;

        public SyntheticMutableAppController(final SyntheticMutableDocument currentDocument) {
            this.currentDocument = currentDocument;
        }

        public SyntheticMutableDocument getCurrentDocument() {
            return currentDocument;
        }
    }

    public static final class SyntheticMutableDocument {
        private final SyntheticMutableEditMode editMode;

        public SyntheticMutableDocument(final SyntheticMutableEditMode editMode) {
            this.editMode = editMode;
        }

        public SyntheticMutableEditMode getCurrentEditMode() {
            return editMode;
        }
    }

    public static final class SyntheticMutableEditMode {
        public volatile boolean editing;

        public SyntheticMutableEditMode(final boolean editing) {
            this.editing = editing;
        }

        public boolean isEditing() {
            return editing;
        }
    }

    public static final class SyntheticMutableReplaceProcess {
        public static final SyntheticMutableReplaceProcess INSTANCE = new SyntheticMutableReplaceProcess();
        public static int callCount;

        public static void reset() {
            callCount = 0;
        }

        public void a(
                final SyntheticMutableAppController appController,
                final SyntheticRawLayeredImage incoming,
                final File stage,
                final SyntheticMutableDocument document,
                final List<SyntheticRawLayeredImage> targets) {
            callCount++;
        }
    }

    public static final class SyntheticReplaceProcess {
        public static final SyntheticReplaceProcess INSTANCE = new SyntheticReplaceProcess();
        public static EditorRawImagePsdReplaceNativeFixture.SyntheticAppController lastAppController;
        public static SyntheticRawLayeredImage lastIncoming;
        public static File lastStage;
        public static long lastStageLastModified;
        public static EditorRawImagePsdReplaceNativeFixture.SyntheticDocument lastDocument;
        public static List<SyntheticRawLayeredImage> lastTargets;
        public static int callCount;
        public static boolean replaceCalledOnEdt;
        public static boolean stageExistedDuringReplace;
        public static java.util.function.Consumer<SyntheticRawLayeredImage> onReplace;

        public static void reset() {
            lastAppController = null;
            lastIncoming = null;
            lastStage = null;
            lastStageLastModified = 0L;
            lastDocument = null;
            lastTargets = null;
            callCount = 0;
            replaceCalledOnEdt = false;
            stageExistedDuringReplace = false;
            onReplace = null;
        }

        public void a(
                final EditorRawImagePsdReplaceNativeFixture.SyntheticAppController appController,
                final SyntheticRawLayeredImage incoming,
                final File stage,
                final EditorRawImagePsdReplaceNativeFixture.SyntheticDocument document,
                final List<SyntheticRawLayeredImage> targets) {
            callCount++;
            replaceCalledOnEdt = SwingUtilities.isEventDispatchThread();
            stageExistedDuringReplace = stage != null && stage.exists();
            lastAppController = appController;
            lastIncoming = incoming;
            lastStage = stage;
            lastStageLastModified = stage == null ? 0L : stage.lastModified();
            lastDocument = document;
            lastTargets = List.copyOf(targets);
            final var hook = onReplace;
            if (hook != null) {
                hook.accept(incoming);
            }
        }
    }

    public static final class SyntheticModelSource {
        private final SyntheticTextureManager textureManager;

        public SyntheticModelSource(final SyntheticTextureManager textureManager) {
            this.textureManager = textureManager;
        }

        public SyntheticTextureManager getTextureManager() {
            return textureManager;
        }
    }

    public static final class SyntheticTextureManager {
        private final List<SyntheticWrapper> rawImages;

        public SyntheticTextureManager(final List<SyntheticWrapper> rawImages) {
            this.rawImages = new java.util.ArrayList<>(rawImages);
        }

        public List<SyntheticWrapper> getRawImages() {
            return rawImages;
        }
    }

    public static final class SyntheticWrapper {
        private final SyntheticRawLayeredImage image;

        public SyntheticWrapper(final SyntheticRawLayeredImage image) {
            this.image = image;
        }

        public SyntheticRawLayeredImage getImage() {
            return image;
        }
    }

    public static final class SyntheticGuid {
        private final String value;

        public SyntheticGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class SyntheticPsdDoc {}

    public static final class SyntheticRawLayeredImage {
        private final SyntheticGuid guid;
        private final String name;

        public SyntheticRawLayeredImage(final String id, final String name) {
            this.guid = new SyntheticGuid(id);
            this.name = name;
        }

        public SyntheticRawLayeredImage(final SyntheticPsdDoc doc, final File file, final String name) {
            this.guid = new SyntheticGuid("incoming-" + name);
            this.name = name;
            SyntheticPsdParser.lastConstructedName = name;
            SyntheticPsdParser.constructCalledOnEdt = SwingUtilities.isEventDispatchThread();
        }

        public SyntheticGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class SyntheticPsdParser {
        public static final SyntheticPsdParser INSTANCE = new SyntheticPsdParser();
        static boolean failNextParse;
        static File lastParsedFile;
        static long lastParsedLastModified;
        static String lastConstructedName;
        static boolean parseCalledOnEdt;
        static boolean constructCalledOnEdt;
        static Runnable onParse;

        static void reset() {
            failNextParse = false;
            lastParsedFile = null;
            lastParsedLastModified = 0L;
            lastConstructedName = null;
            parseCalledOnEdt = false;
            constructCalledOnEdt = false;
            onParse = null;
        }

        public SyntheticPsdDoc parse(final File file, final boolean a, final boolean b) {
            lastParsedFile = file;
            lastParsedLastModified = file == null ? 0L : file.lastModified();
            parseCalledOnEdt = SwingUtilities.isEventDispatchThread();
            final Runnable hook = onParse;
            if (hook != null) {
                hook.run();
            }
            if (failNextParse) {
                throw new IllegalArgumentException("corrupt PSD");
            }
            return new SyntheticPsdDoc();
        }
    }
}
