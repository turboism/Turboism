package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link KernelBytecodeScanner}. */
class KernelBytecodeScannerTest {

    private static final KernelBytecodeScanner.Rule PERSISTENCE_RULE = new KernelBytecodeScanner.Rule(
            ":persistence-core",
            "Persistence-core",
            "core/persistence/src/main/java",
            "the pure kernel",
            List.of("dev.turboism.persistence.", "dev.turboism.sdk.", "java.io.IOException", "java.util."),
            List.of("com/live2d/", "java/nio/file/", "javax/swing/"),
            Set.of("persistence", "sdk"),
            Map.of("java/io/", Set.of("IOException")));

    private static final KernelBytecodeScanner.Rule COMPATIBILITY_RULE = new KernelBytecodeScanner.Rule(
            ":compatibility-policy",
            "Compatibility-policy",
            "core/compatibility-policy/src/main/java",
            "the pure admission policy",
            List.of("dev.turboism.compatibility.", "dev.turboism.sdk.", "java.util."),
            List.of("com/live2d/", "java/io/", "org/objectweb/asm/"),
            Set.of("compatibility", "sdk"),
            Map.of());

    private static final String CLASS_PATH = "core/persistence/build/classes/java/main/Fixture.class";

    @Test
    void acceptsCleanPersistenceKernelBytesIncludingIoException() {
        byte[] bytes =
                bytes("dev/turboism/persistence/Codec dev/turboism/sdk/Config java/io/IOException dev.turboism.sdk.Ok");
        assertEquals(List.of(), KernelBytecodeScanner.scanClassBytes(CLASS_PATH, bytes, PERSISTENCE_RULE));
    }

    @Test
    void rejectsForbiddenJavaIoMembersInPersistenceCoreWhileAllowingIoException() {
        byte[] bytes = bytes("java/io/IOException java/io/File java/io/FileInputStream");
        assertEquals(
                List.of(
                        "Persistence-core class " + CLASS_PATH + " references forbidden java.io.File",
                        "Persistence-core class " + CLASS_PATH + " references forbidden java.io.FileInputStream"),
                KernelBytecodeScanner.scanClassBytes(CLASS_PATH, bytes, PERSISTENCE_RULE));
    }

    @Test
    void rejectsForbiddenPrefixesAndDisallowedDevTurboismRootsInOrder() {
        byte[] bytes =
                bytes("javax/swing/JPanel dev/turboism/runtime/Log dev.turboism.adapter.Host com/live2d/csm/Model");
        assertEquals(
                List.of(
                        "Persistence-core class " + CLASS_PATH + " references forbidden com/live2d/",
                        "Persistence-core class " + CLASS_PATH + " references forbidden javax/swing/",
                        "Persistence-core class " + CLASS_PATH + " references forbidden package dev/turboism/runtime",
                        "Persistence-core class " + CLASS_PATH + " references forbidden package dev.turboism.adapter"),
                KernelBytecodeScanner.scanClassBytes(CLASS_PATH, bytes, PERSISTENCE_RULE));
    }

    @Test
    void rejectsJavaIoAndAsmInCompatibilityPolicy() {
        String compatClass = "core/compatibility-policy/build/classes/java/main/Policy.class";
        byte[] bytes = bytes("java/io/IOException org/objectweb/asm/ClassReader dev/turboism/persistence/X");
        assertEquals(
                List.of(
                        "Compatibility-policy class " + compatClass + " references forbidden java/io/",
                        "Compatibility-policy class " + compatClass + " references forbidden org/objectweb/asm/",
                        "Compatibility-policy class "
                                + compatClass
                                + " references forbidden package dev/turboism/persistence"),
                KernelBytecodeScanner.scanClassBytes(compatClass, bytes, COMPATIBILITY_RULE));
    }

    @Test
    void scansKernelSourceImportsAgainstAllowlist() {
        List<String> lines = List.of(
                "package dev.turboism.persistence;",
                "import java.util.List;",
                "import java.io.IOException;",
                "import static java.nio.file.Files.readAllBytes;",
                "import dev.turboism.runtime.log.Logger;");
        assertEquals(
                List.of(
                        "Persistence-core import rejected in core/persistence/src/main/java/Bad.java:4: "
                                + "the pure kernel must not name 'java.nio.file.Files.readAllBytes'",
                        "Persistence-core import rejected in core/persistence/src/main/java/Bad.java:5: "
                                + "the pure kernel must not name 'dev.turboism.runtime.log.Logger'"),
                KernelBytecodeScanner.scanSourceImports(
                        "core/persistence/src/main/java/Bad.java", lines, PERSISTENCE_RULE));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
