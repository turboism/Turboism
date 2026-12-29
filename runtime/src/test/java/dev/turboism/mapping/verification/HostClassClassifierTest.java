package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link HostClassClassifier} and the unified JSON classification policy. */
final class HostClassClassifierTest {

    @Test
    void loadsDefaultJsonPolicyAndClassifiesHostFrameworkExternalAndDefaultPackageClasses() {
        final HostClassClassifier classifier = HostClassClassifier.defaultPolicy();

        // Named host packages (slash and dot notation)
        assertTrue(classifier.isHostOwner("com/live2d/cubism/CECubismEditorApp"));
        assertTrue(classifier.isHostOwner("jp/live2d/util/LegacyHelper"));
        assertTrue(classifier.isHostOwner("jp/noids/ui/NPanel"));
        assertTrue(classifier.isHostClassPath("com.live2d.cubism.CECubismEditorApp", false));
        assertTrue(classifier.isHostClassPath("jp.live2d.util.LegacyHelper", false));
        assertTrue(classifier.isHostClassPath("jp.noids.ui.NPanel", false));

        // Internal framework prefix: non-host for Cubism JAR owners, host-path when explicitly included
        assertFalse(classifier.isHostOwner("dev/turboism/adapter/cubism/Bridge"));
        assertTrue(classifier.isNonHostOwner("dev/turboism/adapter/cubism/Bridge"));
        assertFalse(classifier.isHostClassPath("dev/turboism/adapter/cubism/Bridge", false));
        assertTrue(classifier.isHostClassPath("dev/turboism/adapter/cubism/Bridge", true));

        // External non-host dependencies
        for (final String external : List.of(
                "java/lang/String",
                "javax/swing/JComponent",
                "jdk/internal/misc/Unsafe",
                "sun/misc/Unsafe",
                "com/sun/awt/AWTUtilities",
                "kotlin/jvm/functions/Function1",
                "com/jogamp/opengl/GL2",
                "jogamp/opengl/GLContextImpl",
                "com/formdev/flatlaf/FlatLaf",
                "org/objectweb/asm/MethodVisitor",
                "[I",
                "[LT;")) {
            assertFalse(classifier.isHostOwner(external), "Expected non-host owner: " + external);
            assertTrue(classifier.isNonHostOwner(external), "Expected non-host: " + external);
            assertFalse(
                    classifier.isHostClassInStructuredPosition(external, true),
                    "Expected non-host in structured position: " + external);
        }

        // Default-package obfuscated Cubism host classes (fail-closed)
        for (final String defaultPkg : List.of("T", "R", "V", "X", "Y", "W", "af", "ad", "T$1", "ZZ")) {
            assertTrue(classifier.isDefaultPackageHostClass(defaultPkg), "Expected default-pkg: " + defaultPkg);
            assertTrue(classifier.isHostOwner(defaultPkg), "Expected host owner: " + defaultPkg);
            assertFalse(classifier.isNonHostOwner(defaultPkg), "Expected not non-host: " + defaultPkg);
            assertTrue(
                    classifier.isHostClassInStructuredPosition(defaultPkg, true),
                    "Expected host in structured position: " + defaultPkg);
        }

        // Excluded / invalid default-package names
        for (final String invalid :
                List.of("", " ", "*", "module-info", "package-info", "java.lang.String", "[LT;", "(LT;)V")) {
            assertFalse(classifier.isDefaultPackageHostClass(invalid), "Expected non-default-pkg: " + invalid);
        }
    }

    @Test
    void extractsDescriptorHostClassesIncludingDefaultPackageAndSkipsExternalTypes() {
        final HostClassClassifier classifier = HostClassClassifier.defaultPolicy();

        assertEquals(
                List.of("T", "com/live2d/cubism/pack/CECompletePack", "jp/live2d/util/Foo", "R"),
                classifier.extractDescriptorHostClasses(
                        "(LT;Ljava/lang/String;Lcom/live2d/cubism/pack/CECompletePack;"
                                + "Ljp/live2d/util/Foo;Lcom/jogamp/opengl/GL2;Lcom/formdev/flatlaf/FlatLaf;)LR;",
                        true));
        assertEquals(List.of("T"), classifier.extractDescriptorHostClasses("[[LT;", true));
        assertEquals(
                List.of(), classifier.extractDescriptorHostClasses("(Ljava/lang/String;Ljavax/swing/JPanel;)V", true));
    }

    @Test
    void rejectsInvalidPolicyFormat() {
        assertThrows(
                IllegalArgumentException.class,
                () -> HostClassClassifier.parse("{\"format\":\"wrong/v1\",\"schemaVersion\":1}"));
    }
}
