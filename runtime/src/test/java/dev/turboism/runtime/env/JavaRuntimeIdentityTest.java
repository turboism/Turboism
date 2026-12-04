package dev.turboism.runtime.env;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The identity contract: a GraalVM build and the Cubism bundled runtime are told
 * apart from any other JVM, and an unreadable installation still yields a label.
 */
class JavaRuntimeIdentityTest {

    @TempDir
    Path tempDir;

    @Test
    void graalVmReleaseMarkerWins() throws IOException {
        final Path home =
                jdk("graalvm-community-25", "IMPLEMENTOR=\"GraalVM Community\"\nGRAALVM_VERSION=\"25.0.4\"\n");

        final JavaRuntimeIdentity identity = JavaRuntimeIdentity.of("25.0.4", "", "GraalVM Community", home);

        assertEquals(JavaRuntimeIdentity.Origin.GRAALVM, identity.origin());
        assertEquals("GraalVM 25.0.4", identity.displayName());
    }

    @Test
    void oracleGraalVmIsDetectedFromTheReleaseMarkerAlone() throws IOException {
        final Path home = jdk("jdk-21", "IMPLEMENTOR=\"Oracle Corporation\"\nGRAALVM_VERSION=\"21.0.4\"\n");

        final JavaRuntimeIdentity identity =
                JavaRuntimeIdentity.of("21.0.4", "Oracle Corporation", "Oracle Corporation", home);

        assertEquals(JavaRuntimeIdentity.Origin.GRAALVM, identity.origin());
    }

    @Test
    void jreBesideTheHostApplicationLibrariesIsTheBundledRuntime() throws IOException {
        final Path home = tempDir.resolve("app").resolve("jre");
        Files.createDirectories(home);
        Files.writeString(home.resolve("release"), "IMPLEMENTOR=\"BellSoft\"\nJAVA_VERSION=\"17.0.3.1\"\n");
        final Path libraries = tempDir.resolve("app").resolve("lib");
        Files.createDirectories(libraries);
        Files.writeString(libraries.resolve("Live2D_Cubism.jar"), "");

        final JavaRuntimeIdentity identity = JavaRuntimeIdentity.of("17.0.3.1", "BellSoft", "BellSoft", home);

        assertEquals(JavaRuntimeIdentity.Origin.CUBISM_BUNDLED, identity.origin());
        assertEquals("bundled Java 17.0.3.1", identity.displayName());
    }

    @Test
    void otherVendorKeepsItsImplementorName() throws IOException {
        final Path home = jdk("jdk-21", "IMPLEMENTOR=\"Eclipse Adoptium\"\nJAVA_VERSION=\"21.0.1\"\n");

        final JavaRuntimeIdentity identity =
                JavaRuntimeIdentity.of("21.0.1", "Eclipse Adoptium", "Eclipse Adoptium", home);

        assertEquals(JavaRuntimeIdentity.Origin.OTHER, identity.origin());
        assertEquals("Eclipse Adoptium 21.0.1", identity.displayName());
    }

    @Test
    void missingInstallationFallsBackToTheJvmVendor() {
        final JavaRuntimeIdentity identity =
                JavaRuntimeIdentity.of("21.0.1", "", "Azul Systems, Inc.", tempDir.resolve("absent"));

        assertEquals(JavaRuntimeIdentity.Origin.OTHER, identity.origin());
        assertEquals("Azul Systems, Inc. 21.0.1", identity.displayName());
    }

    @Test
    void placeholderImplementorIsNotReportedAsAVendor() throws IOException {
        final Path home = jdk("jdk-21", "IMPLEMENTOR=\"N/A\"\n");

        final JavaRuntimeIdentity identity = JavaRuntimeIdentity.of("21.0.1", "Ubuntu", "N/A", home);

        assertEquals("Ubuntu 21.0.1", identity.displayName());
    }

    private Path jdk(final String name, final String release) throws IOException {
        final Path home = Files.createDirectories(tempDir.resolve(name));
        Files.writeString(home.resolve("release"), release);
        return home;
    }
}
