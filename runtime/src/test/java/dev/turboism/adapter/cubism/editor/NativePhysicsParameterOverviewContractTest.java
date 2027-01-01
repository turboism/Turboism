package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies every host member the native parameter overview reads exists on all reviewed Cubism
 * generations present in the reference directory.
 */
final class NativePhysicsParameterOverviewContractTest {

    private static final String REFERENCE_DIRECTORY = ".local/share/cubism-reference";
    private static final String CUBISM_JAR = "Live2D_Cubism.jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final String ATTRIBUTE_PANEL = "com/live2d/cubism/view/palette/timeline/insidePanel/attribute/a/c";
    private static final String ATTRIBUTE_PANEL_OWNER =
            "com/live2d/cubism/view/palette/timeline/insidePanel/attribute/a/a";
    private static final String ROW_DATA = "com/live2d/cubism/view/palette/timeline/insidePanel/attribute/a/b/a";
    private static final String PARAMETER_ROW =
            "com/live2d/cubism/view/palette/timeline/insidePanel/attribute/foldable/ParamRowPane";
    private static final String PARAMETER_ROW_PACKAGE =
            "com/live2d/cubism/view/palette/timeline/insidePanel/attribute/foldable/";
    private static final String VIEWER_ATTRIBUTE_OWNER = "com/live2d/cubism/doc/modeling/ui/viewer/ViewerUI_Panel$d";
    private static final String MODEL = "com/live2d/cubism/doc/model/CModel";
    private static final String PARAMETER_ID = "com/live2d/cubism/doc/model/id/CParameterId";
    private static final String BORDER_PANE = "com/live2d/ui/container/CBorderPane";
    private static final String V_BOX = "com/live2d/ui/container/CVBox";
    private static final String CONTAINER = "com/live2d/ui/container/CContainer";
    private static final String WIDGET = "com/live2d/ui/CWidget";
    private static final String LABEL = "com/live2d/ui/control/CLabel";
    private static final String COLOR = "com/live2d/type/CColor";
    private static final String INSETS = "com/live2d/type/CInsets";

    @Test
    @ReviewedCubismArtifactTest
    void everyReviewedHostExposesTheNativeOverviewContract() throws IOException {
        final Path root = dev.turboism.mapping.verification.ReviewedCubismArtifactRoots.resolveOrDefault(
                Path.of(System.getProperty("user.home"), REFERENCE_DIRECTORY));
        assumeTrue(Files.isDirectory(root), "reference directory absent: " + root);
        int checked = 0;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Path jar = root.resolve(version).resolve(CUBISM_JAR);
            if (!Files.isRegularFile(jar)) {
                continue;
            }
            checked++;
            verifyVersion(version, jar);
        }
        assertTrue(checked > 0, "no reviewed Cubism reference JAR was present under " + root);
    }

    private static void verifyVersion(final String version, final Path jar) throws IOException {
        final Map<String, ClassShape> classes = new HashMap<>();
        try (JarFile archive = new JarFile(jar.toFile(), false)) {
            for (final String name : List.of(
                    ATTRIBUTE_PANEL,
                    ATTRIBUTE_PANEL_OWNER,
                    ROW_DATA,
                    PARAMETER_ROW,
                    VIEWER_ATTRIBUTE_OWNER,
                    MODEL,
                    BORDER_PANE,
                    V_BOX,
                    CONTAINER,
                    WIDGET,
                    LABEL,
                    COLOR,
                    INSETS)) {
                final JarEntry entry = archive.getJarEntry(name + CLASS_SUFFIX);
                assertNotNull(entry, version + ": missing " + name);
                try (InputStream stream = archive.getInputStream(entry)) {
                    classes.put(name, shape(stream.readAllBytes()));
                }
            }
        }
        final ClassShape panel = classes.get(ATTRIBUTE_PANEL);
        assertTrue(panel.fields.contains(descriptor("c", "Ljava/util/List;")), version + ": row data list");
        assertTrue(panel.fields.contains(descriptor("d", "Ljava/util/List;")), version + ": row pane list");
        assertTrue(panel.hasFieldType(ATTRIBUTE_PANEL_OWNER), version + ": attribute owner field");
        assertTrue(panel.methods.contains("()Lcom/live2d/ui/container/CBorderPane;"), version + ": border pane getter");

        final ClassShape rowData = classes.get(ROW_DATA);
        assertTrue(rowData.methods.contains("()L" + PARAMETER_ID + ";"), version + ": row parameter id getter");
        assertTrue(rowData.methods.contains("()F"), version + ": row value getter");

        final ClassShape parameterRow = classes.get(PARAMETER_ROW);
        String modelType = null;
        for (final String constructor : parameterRow.constructors) {
            final String parameter = constructor.substring(1, constructor.indexOf(')'));
            if (parameter.startsWith("L" + PARAMETER_ROW_PACKAGE) && parameter.endsWith(";")) {
                modelType = parameter.substring(1, parameter.length() - 1);
            }
        }
        assertNotNull(modelType, version + ": ParamRowPane model constructor");
        assertTrue(parameterRow.hasFieldType(modelType), version + ": ParamRowPane model field");
        assertTrue(parameterRow.methods.contains("getOnPopupEvent"), version + ": popup getter");
        assertTrue(parameterRow.methods.contains("setOnPopupEvent"), version + ": popup setter");

        final ClassShape owner = classes.get(VIEWER_ATTRIBUTE_OWNER);
        assertEquals("L" + ATTRIBUTE_PANEL_OWNER + ";", owner.superName, version + ": simulator owner base");
        assertTrue(owner.methods.contains("()L" + MODEL + ";"), version + ": simulator model getter");

        final ClassShape borderPane = classes.get(BORDER_PANE);
        assertTrue(borderPane.methods.contains("getTop"), version + ": border top getter");
        assertTrue(borderPane.methods.contains("setTop"), version + ": border top setter");
        assertTrue(classes.get(V_BOX).methods.contains("setSpacing"), version + ": vbox spacing");
        final ClassShape container = classes.get(CONTAINER);
        assertTrue(container.methods.contains("unaryPlus"), version + ": container add");
        assertTrue(container.methods.contains("removeAll"), version + ": container clear");
        final ClassShape widget = classes.get(WIDGET);
        for (final String method :
                List.of("setOpaque", "setBackgroundColor", "setPadding", "repaint", "revalidate", "getJComponent")) {
            assertTrue(widget.methods.contains(method), version + ": CWidget." + method);
        }
        final ClassShape label = classes.get(LABEL);
        assertTrue(label.constructors.contains("(Ljava/lang/String;)V"), version + ": CLabel text constructor");
        for (final String method : List.of("setTextColor", "setFontSize", "getJLabel")) {
            assertTrue(label.methods.contains(method), version + ": CLabel." + method);
        }
        assertTrue(classes.get(COLOR).constructors.contains("(Ljava/awt/Color;)V"), version + ": CColor constructor");
        assertTrue(classes.get(INSETS).constructors.contains("(IIII)V"), version + ": CInsets constructor");
    }

    private static String descriptor(final String name, final String descriptor) {
        return name + ":" + descriptor;
    }

    private static ClassShape shape(final byte[] bytes) {
        final List<String> constructors = new ArrayList<>();
        final List<String> methods = new ArrayList<>();
        final List<String> fields = new ArrayList<>();
        final String[] superName = {null};
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(
                                    final int version,
                                    final int access,
                                    final String name,
                                    final String signature,
                                    final String parent,
                                    final String[] interfaces) {
                                superName[0] = parent == null ? null : "L" + parent + ";";
                            }

                            @Override
                            public FieldVisitor visitField(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final Object value) {
                                fields.add(descriptor(name, descriptor));
                                return null;
                            }

                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if ("<init>".equals(name)) {
                                    constructors.add(descriptor);
                                } else {
                                    methods.add(name);
                                    methods.add(descriptor);
                                }
                                return null;
                            }
                        },
                        0);
        return new ClassShape(superName[0], constructors, methods, fields);
    }

    private record ClassShape(String superName, List<String> constructors, List<String> methods, List<String> fields) {
        private boolean hasFieldType(final String internalName) {
            final String expected = "L" + internalName + ";";
            for (final String field : fields) {
                if (field.endsWith(":" + expected)) {
                    return true;
                }
            }
            return false;
        }
    }
}
