package dev.turboism.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.gradle.VerifyGeneratedSubscriberCatalog;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for configuration-cache task support utilities and {@link VerifyGeneratedSubscriberCatalog}.
 */
class TaskSupportTest {

    @TempDir
    Path tempDir;

    @Test
    void directorySystemPropertyAndWriteTextFileTaskWorkWithoutScriptCapture() throws IOException {
        Project project = ProjectBuilder.builder()
                .withName("support-test")
                .withProjectDir(tempDir.toFile())
                .build();

        TaskSupport.DirectorySystemPropertyArgProvider argProvider = new TaskSupport.DirectorySystemPropertyArgProvider(
                "turboism.test.dir",
                project.provider(() -> project.getLayout().getProjectDirectory().dir("sub")));
        assertEquals(
                List.of("-Dturboism.test.dir=" + tempDir.resolve("sub").toFile().getAbsolutePath()),
                argProvider.asArguments());

        TaskSupport.WriteTextFileTask writeTask =
                project.getTasks().create("writeText", TaskSupport.WriteTextFileTask.class);
        Path outFile = tempDir.resolve("out/version.txt");
        writeTask.getOutputFile().set(outFile.toFile());
        writeTask.getContent().set("1.2.3\n");
        writeTask.write();
        assertEquals("1.2.3\n", Files.readString(outFile, StandardCharsets.UTF_8));
    }

    @Test
    void verificationStampWritesOkContentAndCreatesParentDirectories() throws IOException {
        Path stamp = tempDir.resolve("nested/dir/gate.ok");
        VerificationStamps.writeStamp(stamp.toFile());
        assertEquals(VerificationStamps.OK_CONTENT, Files.readString(stamp, StandardCharsets.UTF_8));
    }

    @Test
    void verifyGeneratedSubscriberCatalogUsesPluginNamePropertyWithoutProjectAccess() throws IOException {
        Project project = ProjectBuilder.builder()
                .withName("demo-plugin")
                .withProjectDir(tempDir.toFile())
                .build();
        VerifyGeneratedSubscriberCatalog task =
                project.getTasks().create("verifyCatalog", VerifyGeneratedSubscriberCatalog.class);

        Path validJar = tempDir.resolve("valid.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(validJar))) {
            out.putNextEntry(new ZipEntry("META-INF/services/dev.turboism.sdk.event.GeneratedSubscriberCatalog"));
            out.write("dev.turboism.plugin.demo.DemoCatalog\n".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("dev/turboism/plugin/demo/DemoCatalog.class"));
            out.write(new byte[] {0x01});
            out.closeEntry();
        }
        task.getJarFile().set(validJar.toFile());
        task.getExpectedCatalogClass().set("dev.turboism.plugin.demo.DemoCatalog");
        assertEquals("demo-plugin", task.getPluginName().get());
        assertDoesNotThrow(task::verify);

        Path missingServiceJar = tempDir.resolve("missing-service.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(missingServiceJar))) {
            out.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            out.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        task.getJarFile().set(missingServiceJar.toFile());
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, task::verify);
        assertTrue(failure.getMessage().contains("demo-plugin"));
    }
}
