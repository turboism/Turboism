package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Static bytecode verification across all 21 reviewed Cubism Editor JARs ({@code 5.0.00} through
 * {@code 5.3.05}) confirming the {@code DeleteObject} {@code reflectMotionOnChildren} contract:
 *
 * <ul>
 *   <li>{@code cubism.editor-model.model-handler.remove-objects} resolves to
 *       {@code (Ljava/util/List;Lcom/live2d/cubism/doc/model/CModel;Z)Lcom/live2d/undo/ACUndoable;}.
 *   <li>The Kotlin {@code $default} bridge on {@code ModelHandler} defaults the 3rd boolean
 *       parameter to {@code false} ({@code ICONST_0}) before delegating to {@code remove-objects}.
 *   <li>{@code remove-objects} forwards that boolean parameter directly into the deformer-removal
 *       handler, whose own {@code $default} bridge also defaults the flag to {@code false} and
 *       whose child-baking helper gates {@code KeyFormMorphTarget} baking behind an {@code IFEQ}
 *       check on that boolean parameter.
 * </ul>
 *
 * <p>No obfuscated host class, method, or field names are hardcoded here; the entry point is
 * resolved exclusively from each version's materialized {@code editor-model} verification record
 * and downstream callees are discovered from the bytecode.</p>
 */
@ReviewedCubismArtifactTest
final class DeleteObjectReflectMotionReviewedArtifactsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String REMOVE_OBJECTS_ALIAS = "cubism.editor-model.model-handler.remove-objects";
    private static final String EXPECTED_REMOVE_DESCRIPTOR =
            "(Ljava/util/List;Lcom/live2d/cubism/doc/model/CModel;Z)Lcom/live2d/undo/ACUndoable;";
    private static final String DEFORMER_REMOVE_DESCRIPTOR =
            "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;Z)Lcom/live2d/undo/GroupUndo;";
    private static final String DEFORMER_BAKE_HELPER_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;"
            + "Lcom/live2d/cubism/doc/model/ACParameterControllableSource;"
            + "Lcom/live2d/type/CDeformerGuid;"
            + "Lcom/live2d/undo/GroupUndo;ZZ)V";
    private static final String FORM_BAKE_HELPER_DESCRIPTOR_PREFIX = "(Lcom/live2d/cubism/doc/model/CModel;"
            + "Lcom/live2d/cubism/doc/model/ACForm;"
            + "Lcom/live2d/cubism/doc/model/param/CParameterSet;"
            + "Lcom/live2d/type/CDeformerGuid;"
            + "Lcom/live2d/type/CDeformerGuid;Z";
    private static final String FORM_BAKE_HELPER_RETURN_SUFFIX = ")Lcom/live2d/cubism/doc/model/ACForm;";
    private static final String KEY_FORM_MORPH_TARGET_OWNER =
            "com/live2d/cubism/doc/model/morphTarget/KeyFormMorphTarget";
    private static final String DEFORMER_FORM_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformerForm";

    private record MethodRef(String owner, String name, String descriptor) {}

    @TestFactory
    Stream<DynamicTest> everyReviewedVersionPreservesDeleteObjectReflectMotionContract() throws IOException {
        final Path refRoot = resolveCubismRefRoot();
        assumeTrue(
                refRoot != null && Files.isDirectory(refRoot),
                "Set TURBOISM_CUBISM_REF_ROOT or TURBOISM_CUBISM_REF to run 21-JAR DeleteObject verification");

        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final List<String> reviewedVersions = loadReviewedVersions(projectRoot);
        assertEquals(21, reviewedVersions.size(), "Expected all 21 reviewed Cubism releases");

        return reviewedVersions.stream()
                .map(version -> DynamicTest.dynamicTest(version, () -> verifyVersion(projectRoot, refRoot, version)));
    }

    private static void verifyVersion(final Path projectRoot, final Path refRoot, final String version)
            throws IOException {
        final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
        assertTrue(Files.isRegularFile(jarPath), version + ": missing host JAR " + jarPath);

        final Path recordPath =
                projectRoot.resolve("build/generated/verification/cubism-" + version + "-editor-model.json");
        assertTrue(Files.isRegularFile(recordPath), version + ": missing materialized verification record");

        final Map<String, JsonNode> selectorsByAlias = loadSelectorsByAlias(recordPath);
        final JsonNode removeSel = selectorsByAlias.get(REMOVE_OBJECTS_ALIAS);
        assertTrue(removeSel != null, version + ": missing selector " + REMOVE_OBJECTS_ALIAS);

        final String owner = removeSel.path("ownerInternalName").asText("");
        final String member = removeSel.path("memberName").asText("");
        final String descriptor = removeSel.path("descriptor").asText("");
        assertEquals(
                EXPECTED_REMOVE_DESCRIPTOR,
                descriptor,
                version + ": unexpected descriptor for " + REMOVE_OBJECTS_ALIAS);

        try (JarFile jar = new JarFile(jarPath.toFile())) {
            final byte[] modelHandlerBytes = readClassBytes(jar, owner);
            assertTrue(modelHandlerBytes != null, version + ": missing class " + owner);

            final String expectedDefaultDesc =
                    "(L" + owner + ";Ljava/util/List;Lcom/live2d/cubism/doc/model/CModel;ZILjava/lang/Object;)"
                            + "Lcom/live2d/undo/ACUndoable;";
            assertTrue(
                    hasDefaultFalseBridge(modelHandlerBytes, expectedDefaultDesc, owner, member, descriptor),
                    version + ": ModelHandler $default bridge must default boolean parameter to false");

            final MethodRef deformerRemove =
                    findForwardedCallee(modelHandlerBytes, member, descriptor, 3, DEFORMER_REMOVE_DESCRIPTOR);
            assertTrue(
                    deformerRemove != null,
                    version + ": remove-objects must forward boolean flag to deformer removal handler");

            final byte[] deformerHandlerBytes = readClassBytes(jar, deformerRemove.owner());
            assertTrue(
                    deformerHandlerBytes != null,
                    version + ": missing deformer handler class " + deformerRemove.owner());

            final String expectedDeformerDefaultDesc = "(L" + deformerRemove.owner()
                    + ";Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;ZILjava/lang/Object;)"
                    + "Lcom/live2d/undo/GroupUndo;";
            assertTrue(
                    hasDefaultFalseBridge(
                            deformerHandlerBytes,
                            expectedDeformerDefaultDesc,
                            deformerRemove.owner(),
                            deformerRemove.name(),
                            deformerRemove.descriptor()),
                    version + ": deformer handler $default bridge must default boolean parameter to false");

            final MethodRef childUpdateHelper = findForwardedCallee(
                    deformerHandlerBytes,
                    deformerRemove.name(),
                    deformerRemove.descriptor(),
                    3,
                    DEFORMER_BAKE_HELPER_DESCRIPTOR);
            assertTrue(
                    childUpdateHelper != null && childUpdateHelper.owner().equals(deformerRemove.owner()),
                    version + ": deformer handler must forward boolean flag to child-update helper");

            assertTrue(
                    referencesType(
                            deformerHandlerBytes,
                            childUpdateHelper.name(),
                            childUpdateHelper.descriptor(),
                            KEY_FORM_MORPH_TARGET_OWNER),
                    version + ": child-update helper must handle KeyFormMorphTarget keyframes");

            final MethodRef formBakeHelper = findForwardedCallee(
                    deformerHandlerBytes,
                    childUpdateHelper.name(),
                    childUpdateHelper.descriptor(),
                    6,
                    desc -> desc.startsWith(FORM_BAKE_HELPER_DESCRIPTOR_PREFIX)
                            && desc.endsWith(FORM_BAKE_HELPER_RETURN_SUFFIX),
                    true);
            assertTrue(
                    formBakeHelper != null && formBakeHelper.owner().equals(deformerRemove.owner()),
                    version + ": child-update helper must forward boolean flag to form-baking helper");

            assertTrue(
                    hasBooleanGatedDeformerPropertyBaking(
                            deformerHandlerBytes, formBakeHelper.name(), formBakeHelper.descriptor(), 6),
                    version
                            + ": form-baking helper must gate ACDeformerForm opacity/multiplyColor/screenColor"
                            + " baking behind boolean flag");
        }
    }

    private static boolean hasDefaultFalseBridge(
            final byte[] classBytes,
            final String bridgeDescriptor,
            final String targetOwner,
            final String targetName,
            final String targetDescriptor) {
        final boolean[] matched = {false};
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                if ((access & Opcodes.ACC_STATIC) == 0 || !bridgeDescriptor.equals(desc)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    boolean sawMaskCheck;
                                    boolean sawDefaultFalse;
                                    boolean invokesTarget;
                                    int prevOpcode = -1;

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.IAND && prevOpcode == Opcodes.ICONST_4) {
                                            sawMaskCheck = true;
                                        }
                                        prevOpcode = opcode;
                                    }

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        if (opcode == Opcodes.ISTORE
                                                && varIndex == 3
                                                && prevOpcode == Opcodes.ICONST_0) {
                                            sawDefaultFalse = true;
                                        }
                                        prevOpcode = opcode;
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (targetOwner.equals(owner)
                                                && targetName.equals(mName)
                                                && targetDescriptor.equals(mDesc)) {
                                            invokesTarget = true;
                                        }
                                        prevOpcode = opcode;
                                    }

                                    @Override
                                    public void visitEnd() {
                                        if (sawMaskCheck && sawDefaultFalse && invokesTarget) {
                                            matched[0] = true;
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return matched[0];
    }

    private static MethodRef findForwardedCallee(
            final byte[] classBytes,
            final String methodName,
            final String methodDescriptor,
            final int booleanLocalIndex,
            final String expectedCalleeDescriptor) {
        return findForwardedCallee(
                classBytes, methodName, methodDescriptor, booleanLocalIndex, expectedCalleeDescriptor::equals, false);
    }

    private static MethodRef findForwardedCallee(
            final byte[] classBytes,
            final String methodName,
            final String methodDescriptor,
            final int booleanLocalIndex,
            final java.util.function.Predicate<String> descriptorPredicate,
            final boolean allowTrailingBooleanConst) {
        final MethodRef[] found = {null};
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!methodName.equals(name) || !methodDescriptor.equals(desc)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    boolean prevWasFlagLoad;

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        prevWasFlagLoad = opcode == Opcodes.ILOAD && varIndex == booleanLocalIndex;
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String calleeName,
                                            final String calleeDesc,
                                            final boolean isInterface) {
                                        if (prevWasFlagLoad && descriptorPredicate.test(calleeDesc)) {
                                            found[0] = new MethodRef(owner, calleeName, calleeDesc);
                                        }
                                        prevWasFlagLoad = false;
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (!(allowTrailingBooleanConst
                                                && prevWasFlagLoad
                                                && (opcode == Opcodes.ICONST_0 || opcode == Opcodes.ICONST_1))) {
                                            prevWasFlagLoad = false;
                                        }
                                    }

                                    @Override
                                    public void visitJumpInsn(final int opcode, final Label label) {
                                        prevWasFlagLoad = false;
                                    }
                                };
                            }
                        },
                        0);
        return found[0];
    }

    private static boolean referencesType(
            final byte[] classBytes,
            final String methodName,
            final String methodDescriptor,
            final String targetInternalName) {
        final boolean[] seen = {false};
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!methodName.equals(name) || !methodDescriptor.equals(desc)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitTypeInsn(final int opcode, final String type) {
                                        if (targetInternalName.equals(type)) {
                                            seen[0] = true;
                                        }
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (targetInternalName.equals(owner)) {
                                            seen[0] = true;
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return seen[0];
    }

    private static boolean hasBooleanGatedDeformerPropertyBaking(
            final byte[] classBytes,
            final String methodName,
            final String methodDescriptor,
            final int booleanLocalIndex) {
        final boolean[] gated = {false};
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!methodName.equals(name) || !methodDescriptor.equals(desc)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    boolean prevWasFlagLoad;
                                    boolean sawFlagGate;
                                    boolean sawOpacity;
                                    boolean sawMultiplyColor;
                                    boolean sawScreenColor;

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        prevWasFlagLoad = opcode == Opcodes.ILOAD && varIndex == booleanLocalIndex;
                                    }

                                    @Override
                                    public void visitJumpInsn(final int opcode, final Label label) {
                                        if (prevWasFlagLoad && opcode == Opcodes.IFEQ) {
                                            sawFlagGate = true;
                                        }
                                        prevWasFlagLoad = false;
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (DEFORMER_FORM_OWNER.equals(owner)) {
                                            if ("getOpacity".equals(mName)) {
                                                sawOpacity = true;
                                            } else if ("getMultiplyColor".equals(mName)) {
                                                sawMultiplyColor = true;
                                            } else if ("getScreenColor".equals(mName)) {
                                                sawScreenColor = true;
                                            }
                                        }
                                        prevWasFlagLoad = false;
                                    }

                                    @Override
                                    public void visitEnd() {
                                        if (sawFlagGate && sawOpacity && sawMultiplyColor && sawScreenColor) {
                                            gated[0] = true;
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return gated[0];
    }

    private static byte[] readClassBytes(final JarFile jar, final String internalName) throws IOException {
        final JarEntry entry = jar.getJarEntry(internalName + ".class");
        if (entry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static Map<String, JsonNode> loadSelectorsByAlias(final Path recordPath) throws IOException {
        final JsonNode root = MAPPER.readTree(recordPath.toFile());
        final Map<String, JsonNode> result = new LinkedHashMap<>();
        final JsonNode selectors = root.path("selectors");
        if (selectors.isArray()) {
            for (final JsonNode selector : selectors) {
                final String alias = selector.path("alias").asText("");
                if (!alias.isBlank()) {
                    result.put(alias, selector);
                }
            }
        }
        return result;
    }

    private static List<String> loadReviewedVersions(final Path projectRoot) throws IOException {
        final Path releasesPath = projectRoot.resolve("compatibility/cubism/reviewed-releases.json");
        final JsonNode root = MAPPER.readTree(releasesPath.toFile());
        final List<String> versions = new ArrayList<>();
        for (final JsonNode release : root.path("releases")) {
            final String version = release.path("version").asText("");
            if (!version.isBlank()) {
                versions.add(version);
            }
        }
        return versions;
    }

    private static Path resolveCubismRefRoot() {
        final String propRoot = System.getProperty("turboism.cubismRefRoot", "");
        if (!propRoot.isBlank()) {
            return Path.of(propRoot);
        }
        final String envRoot = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        if (envRoot != null && !envRoot.isBlank()) {
            return Path.of(envRoot);
        }
        final String envRef = System.getenv("TURBOISM_CUBISM_REF");
        if (envRef != null && !envRef.isBlank()) {
            return Path.of(envRef);
        }
        return null;
    }
}
