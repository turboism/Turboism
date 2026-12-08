package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.template.ModelTemplateService;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NativeModelTemplateBridgeTest {

    @Test
    void unavailableHostAndInvalidInputsFailClosed() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(NativeModelTemplateBridge.list().available());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> NativeModelTemplateBridge.create(
                            new ModelTemplateService.CreateRequest("../escape", "", "", false)));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> NativeModelTemplateBridge.importTemplate(
                            new ModelTemplateService.ImportRequest("valid-name", "", "", new byte[0], null, false)));
            assertThrows(IllegalArgumentException.class, () -> NativeModelTemplateBridge.delete("official:haru"));
            assertThrows(IllegalArgumentException.class, () -> NativeModelTemplateBridge.delete("local:../escape"));
        });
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
