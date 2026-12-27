package dev.turboism.adapter.cubism.editor.model;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.optimization.HostArtifactTestLoader;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.PresetColor;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NativeModelTemplateBridgeTest {

    @Test
    void unavailableHostAndInvalidInputsFailClosed() throws Exception {
        final NativeModelTemplateBridge bridge = unavailableBridge();
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(bridge.list().available());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> bridge.create(new ModelTemplateService.CreateRequest("../escape", "", "", false)));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> bridge.importTemplate(
                            new ModelTemplateService.ImportRequest("valid-name", "", "", new byte[0], null, false)));
            assertThrows(IllegalArgumentException.class, () -> bridge.delete("official:haru"));
            assertThrows(IllegalArgumentException.class, () -> bridge.delete("local:../escape"));
        });
    }

    @Test
    void createRejectsActiveAmbientAuthoringTransactionWithTypedRejection() throws Exception {
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
        final EditorAuthoringWriter writer = write -> {
            throw new AssertionError("create must not invoke authoringWriter");
        };
        final NativeModelTemplateBridge bridge =
                new NativeModelTemplateBridge(new ClassLoader(null) {}, writer, coordinator);
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final EditorAuthoringTransactionCoordinator.Binding binding =
                    new EditorAuthoringTransactionCoordinator.Binding(
                            "test-plugin", "doc-1", 1L, "model-1", 1L, Thread.currentThread());
            coordinator.execute(binding, new AuthoringTransactionOptions("outer"), () -> {
                final Throwable ex = assertThrows(
                        EditorAmbientTransactionRejection.class,
                        () -> bridge.create(new ModelTemplateService.CreateRequest("valid_tpl", "", "", false)));
                thrown.set(ex);
                return "done";
            });
        });
        assertNotNull(thrown.get());
        assertInstanceOf(EditorAmbientTransactionRejection.class, thrown.get());
    }

    @Test
    void reviewedArtifactsBuildMergeConfigWithAllOptionsAcross6ArgAnd7ArgVersions() throws Exception {
        final String root = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        assumeTrue(root != null);
        final Path archive = Path.of(root);
        final ModelTemplateService.MergeOptions sixArgOptions = new ModelTemplateService.MergeOptions(
                ModelTemplateService.NameMergeMode.RENAME,
                null,
                new ModelTemplateService.LabelColorMergeSetting(
                        ModelTemplateService.LabelColorMergeMode.USE_SPECIFIED,
                        new NativeLabelColor.Preset(PresetColor.RED)),
                new ModelTemplateService.LabelColorMergeSetting(
                        ModelTemplateService.LabelColorMergeMode.USE_ORIGINAL, new NativeLabelColor.Default()),
                new ModelTemplateService.LabelColorMergeSetting(
                        ModelTemplateService.LabelColorMergeMode.USE_SPECIFIED,
                        new NativeLabelColor.Custom(new UiColor(0.25f, 0.5f, 0.75f, 1.0f))),
                new ModelTemplateService.LabelColorMergeSetting(
                        ModelTemplateService.LabelColorMergeMode.USE_TEMPLATE, new NativeLabelColor.Default()));
        final ModelTemplateService.MergeOptions sevenArgOptions = new ModelTemplateService.MergeOptions(
                ModelTemplateService.NameMergeMode.RENAME,
                ModelTemplateService.NameMergeMode.SKIP,
                sixArgOptions.parameterGroupLabelColor(),
                sixArgOptions.partLabelColor(),
                sixArgOptions.deformerLabelColor(),
                sixArgOptions.artMeshLabelColor());

        for (String version : List.of("5.1.00", "5.1.01")) {
            final Path directory = archive.resolve(version);
            if (!Files.isDirectory(directory)) continue;
            try (var loader = HostArtifactTestLoader.open(
                    directory, HostArtifactTestLoader.reviewedJogl(archive).orElse(null))) {
                final var api = NativeModelTemplateResolver.resolve(loader);
                final Object config = NativeModelTemplateResolver.buildMergeConfig(api, "ADD", sixArgOptions);
                final List<Object> values = instanceFieldValues(config);
                assertEquals(6, values.size(), version);
                assertEquals("ADD", ((Enum<?>) values.get(0)).name(), version);
                assertEquals("RENAME", ((Enum<?>) values.get(1)).name(), version);
                assertThrows(
                        UnsupportedOperationException.class,
                        () -> NativeModelTemplateResolver.buildMergeConfig(api, "ADD", sevenArgOptions),
                        version + " must fail closed when motionSyncNameMergeMode is requested on 6-arg host");
            }
        }

        for (String version : List.of("5.1.02", "5.2.00", "5.3.00", "5.3.05")) {
            final Path directory = archive.resolve(version);
            if (!Files.isDirectory(directory)) continue;
            try (var loader = HostArtifactTestLoader.open(
                    directory, HostArtifactTestLoader.reviewedJogl(archive).orElse(null))) {
                final var api = NativeModelTemplateResolver.resolve(loader);
                final Object config = NativeModelTemplateResolver.buildMergeConfig(api, "ADD", sevenArgOptions);
                final List<Object> values = instanceFieldValues(config);
                assertEquals(7, values.size(), version);
                assertEquals("ADD", ((Enum<?>) values.get(0)).name(), version);
                assertEquals("RENAME", ((Enum<?>) values.get(1)).name(), version);
                assertEquals("SKIP", ((Enum<?>) values.get(2)).name(), version);
                assertNotNull(values.get(3), version);
                assertNotNull(values.get(4), version);
                assertNotNull(values.get(5), version);
                assertNotNull(values.get(6), version);
            }
        }
    }

    private static List<Object> instanceFieldValues(final Object target) throws ReflectiveOperationException {
        final java.util.ArrayList<Object> values = new java.util.ArrayList<>();
        for (Field field : target.getClass().getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            field.setAccessible(true);
            values.add(field.get(target));
        }
        return values;
    }

    private static NativeModelTemplateBridge unavailableBridge() {
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new AvailableStubHost());
        final EditorAuthoringWriter writer = write -> {
            throw new AssertionError("Writer must not be invoked on invalid/unavailable inputs");
        };
        return new NativeModelTemplateBridge(new ClassLoader(null) {}, writer, coordinator);
    }

    private static final class AvailableStubHost implements EditorAuthoringTransactionCoordinator.Host {
        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 1L, 0L, 0, List.of(), false, false);
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            return new Object();
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {}

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {}

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<EditorRefreshRequirement> requirements) {}

        @Override
        public java.util.Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return java.util.Optional.of("entry-1");
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return code;
        }
    }

    @Test
    void libraryScanMetadataAndDeleteOperateSafelyWithinManagedRoots(@TempDir final Path tempDir) throws Exception {
        final Path localRoot = Files.createDirectories(tempDir.resolve("template_local"));
        final Path officialRoot = Files.createDirectories(tempDir.resolve("template_official_en"));

        final Path localDir = Files.createDirectories(localRoot.resolve("head_rig"));
        Files.writeString(localDir.resolve("head_rig.cmo3"), "stub-cmo3");
        Files.writeString(localDir.resolve("thumbnail.png"), "stub-png");
        NativeModelTemplateBridge.writeMetadataJson(
                localDir.resolve("head_rig.json"),
                "Head Rig",
                "head_rig.cmo3",
                "thumbnail.png",
                "Basic head rig",
                "Turboism");

        final Path officialDir = Files.createDirectories(officialRoot.resolve("epsilon"));
        Files.writeString(officialDir.resolve("epsilon.cmo3"), "stub-cmo3");
        NativeModelTemplateBridge.writeMetadataJson(
                officialDir.resolve("epsilon.json"), "Epsilon", "epsilon.cmo3", "", "Official preset", "Live2D");

        final List<ModelTemplateService.TemplateEntry> entries =
                NativeModelTemplateBridge.scanLibraries(localRoot, officialRoot);
        assertEquals(2, entries.size());
        assertEquals("local:head_rig", entries.get(0).id());
        assertEquals("Head Rig", entries.get(0).name());
        assertEquals(ModelTemplateService.Scope.LOCAL, entries.get(0).scope());
        assertEquals("Turboism", entries.get(0).author());
        assertTrue(entries.get(0).hasThumbnail());

        assertEquals("official:epsilon", entries.get(1).id());
        assertEquals(ModelTemplateService.Scope.OFFICIAL, entries.get(1).scope());
        assertFalse(entries.get(1).hasThumbnail());

        assertTrue(NativeModelTemplateBridge.deleteLocalTemplate(localRoot, "head_rig"));
        assertFalse(Files.exists(localDir));
        assertFalse(NativeModelTemplateBridge.deleteLocalTemplate(localRoot, "head_rig"));
    }

    @Test
    void resolverLinksInstalledCubismJarsStructurallyWhenPresent() throws Exception {
        final String programFiles = System.getenv("ProgramFiles");
        if (programFiles == null || programFiles.isBlank()) {
            return;
        }
        final Path root = Path.of(programFiles);
        final List<Path> candidates = List.of(
                root.resolve("Live2D Cubism 5.1").resolve("app").resolve("lib").resolve("Live2D_Cubism.jar"),
                root.resolve("Live2D Cubism 5.2.03")
                        .resolve("app")
                        .resolve("lib")
                        .resolve("Live2D_Cubism.jar"),
                root.resolve("Live2D Cubism 5.3.04")
                        .resolve("app")
                        .resolve("lib")
                        .resolve("Live2D_Cubism.jar"));
        for (Path jar : candidates) {
            if (!Files.isRegularFile(jar)) {
                continue;
            }
            final Path libDir = jar.getParent();
            final URL[] urls;
            try (var stream = Files.list(libDir)) {
                urls = stream.filter(p -> p.getFileName().toString().endsWith(".jar"))
                        .map(p -> {
                            try {
                                return p.toUri().toURL();
                            } catch (Exception ex) {
                                throw new RuntimeException(ex);
                            }
                        })
                        .toArray(URL[]::new);
            }
            try (URLClassLoader loader = new URLClassLoader(urls, null)) {
                final NativeModelTemplateResolver.ResolvedTemplateApi api = NativeModelTemplateResolver.resolve(loader);
                assertNotNull(api.sessionCtor(), jar.toString());
                assertNotNull(api.templateModelFactory(), jar.toString());
                assertNotNull(api.mergeWrapperFactory(), jar.toString());
                assertNotNull(api.mergeWrapperApply(), jar.toString());
                assertNotNull(api.applyEngineMethod(), jar.toString());
                assertTrue(api.pairGetMap() != null || api.pairMapField() != null, jar.toString());
                assertNotNull(api.pairAdd(), jar.toString());
                assertSame(api, NativeModelTemplateResolver.resolve(loader));
            }
        }
    }
}
