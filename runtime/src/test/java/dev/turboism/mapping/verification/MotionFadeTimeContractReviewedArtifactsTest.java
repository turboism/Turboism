package dev.turboism.mapping.verification;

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
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Static bytecode verification across all 21 reviewed Cubism Editor JARs ({@code 5.0.00} through
 * {@code 5.3.05}) confirming the native motion importer and exporter {@code Meta.FadeInTime} /
 * {@code Meta.FadeOutTime} contract that {@code MotionJsonOverlayMerger} relies on.
 *
 * <p>Importer and exporter owners/methods are resolved exclusively from materialized verification
 * records ({@code cubism.editor-command.file.motion.import-json} and
 * {@code cubism.editor-command.file.motion.export-json}); no obfuscated host symbol names are
 * hardcoded here.</p>
 */
@ReviewedCubismArtifactTest
final class MotionFadeTimeContractReviewedArtifactsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String MOTION_IMPORT_ALIAS = "cubism.editor-command.file.motion.import-json";
    private static final String MOTION_EXPORT_ALIAS = "cubism.editor-command.file.motion.export-json";
    private static final String MOVIE_INFO_OWNER = "com/live2d/cubism/doc/animation/movie/core/CMvMovieInfo";

    private static final class ImporterFadeProbe {
        boolean readsFadeInKey;
        boolean readsFadeOutKey;
        boolean callsSetFadeInMSec;
        boolean callsSetFadeOutMSec;
        boolean pushesMinusOne;
    }

    private static final class ExporterFadeProbe {
        boolean callsGetFadeInMSec;
        boolean callsGetFadeOutMSec;
        boolean dividesByThousand;
    }

    @Test
    void allReviewedCubismJarsPreserveMotionFadeInOutImportAndExportContract() throws Exception {
        final Path refRoot = resolveCubismRefRoot();
        assumeTrue(
                refRoot != null && Files.isDirectory(refRoot),
                "Set TURBOISM_CUBISM_REF_ROOT or TURBOISM_CUBISM_REF to run 21-JAR motion fade contract verification");

        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final List<String> reviewedVersions = loadReviewedVersions(projectRoot);
        assertTrue(!reviewedVersions.isEmpty(), "Expected reviewed Cubism releases");

        final List<String> failures = new ArrayList<>();
        for (final String version : reviewedVersions) {
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            if (!Files.isRegularFile(jarPath)) {
                failures.add(version + ": missing host JAR " + jarPath);
                continue;
            }
            final Path recordPath = projectRoot.resolve(
                    "build/generated/verification/cubism-" + version + "-editor-file-commands.json");
            if (!Files.isRegularFile(recordPath)) {
                failures.add(version + ": missing materialized verification record " + recordPath);
                continue;
            }

            final Map<String, JsonNode> selectorsByAlias = loadSelectorsByAlias(recordPath);
            final JsonNode importSel = selectorsByAlias.get(MOTION_IMPORT_ALIAS);
            final JsonNode exportSel = selectorsByAlias.get(MOTION_EXPORT_ALIAS);
            if (importSel == null) {
                failures.add(version + ": missing selector " + MOTION_IMPORT_ALIAS);
                continue;
            }
            if (exportSel == null) {
                failures.add(version + ": missing selector " + MOTION_EXPORT_ALIAS);
                continue;
            }

            try (JarFile jar = new JarFile(jarPath.toFile())) {
                verifyImporterFadeContract(version, jar, importSel, failures);
                verifyExporterFadeContract(version, jar, exportSel, failures);
            }
        }

        assertTrue(
                failures.isEmpty(),
                "Motion FadeInTime/FadeOutTime contract mismatches across reviewed Cubism JARs:\n"
                        + String.join("\n", failures));
    }

    private static void verifyImporterFadeContract(
            final String version, final JarFile jar, final JsonNode importSel, final List<String> failures)
            throws IOException {
        final String owner = importSel.path("ownerInternalName").asText("");
        final String member = importSel.path("memberName").asText("");
        final String descriptor = importSel.path("descriptor").asText("");
        final byte[] classBytes = readClassBytes(jar, owner);
        if (classBytes == null) {
            failures.add(version + ": importer class not found in JAR: " + owner);
            return;
        }
        final ImporterFadeProbe probe = new ImporterFadeProbe();
        final boolean[] foundMethod = {false};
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
                                if (!name.equals(member) || !desc.equals(descriptor)) {
                                    return null;
                                }
                                foundMethod[0] = true;
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        if ("FadeInTime".equals(value)) {
                                            probe.readsFadeInKey = true;
                                        } else if ("FadeOutTime".equals(value)) {
                                            probe.readsFadeOutKey = true;
                                        }
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.ICONST_M1) {
                                            probe.pushesMinusOne = true;
                                        }
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String targetOwner,
                                            final String targetName,
                                            final String targetDesc,
                                            final boolean isInterface) {
                                        if (MOVIE_INFO_OWNER.equals(targetOwner)) {
                                            if ("setFadeInMSec".equals(targetName) && "(I)V".equals(targetDesc)) {
                                                probe.callsSetFadeInMSec = true;
                                            } else if ("setFadeOutMSec".equals(targetName)
                                                    && "(I)V".equals(targetDesc)) {
                                                probe.callsSetFadeOutMSec = true;
                                            }
                                        }
                                    }
                                };
                            }
                        },
                        0);

        if (!foundMethod[0]) {
            failures.add(version + ": importer method not found: " + owner + "#" + member + descriptor);
            return;
        }
        if (!probe.readsFadeInKey || !probe.readsFadeOutKey) {
            failures.add(version + ": importer does not read both FadeInTime and FadeOutTime from Meta");
        }
        if (!probe.callsSetFadeInMSec || !probe.callsSetFadeOutMSec) {
            failures.add(version + ": importer does not invoke CMvMovieInfo.setFadeInMSec/setFadeOutMSec");
        }
        if (!probe.pushesMinusOne) {
            failures.add(version + ": importer does not exhibit ICONST_M1 (-1) unset fade writeback");
        }
    }

    private static void verifyExporterFadeContract(
            final String version, final JarFile jar, final JsonNode exportSel, final List<String> failures)
            throws IOException {
        final String owner = exportSel.path("ownerInternalName").asText("");
        final String member = exportSel.path("memberName").asText("");
        final String descriptor = exportSel.path("descriptor").asText("");
        final byte[] classBytes = readClassBytes(jar, owner);
        if (classBytes == null) {
            failures.add(version + ": exporter class not found in JAR: " + owner);
            return;
        }
        final ExporterFadeProbe probe = new ExporterFadeProbe();
        final boolean[] foundMethod = {false};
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
                                if (!name.equals(member) || !desc.equals(descriptor)) {
                                    return null;
                                }
                                foundMethod[0] = true;
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private boolean sawThousandDouble;

                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        if (value instanceof Double d && Double.compare(d, 1000.0d) == 0) {
                                            sawThousandDouble = true;
                                        }
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.DDIV && sawThousandDouble) {
                                            probe.dividesByThousand = true;
                                        }
                                        sawThousandDouble = false;
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String targetOwner,
                                            final String targetName,
                                            final String targetDesc,
                                            final boolean isInterface) {
                                        sawThousandDouble = false;
                                        if (MOVIE_INFO_OWNER.equals(targetOwner)) {
                                            if ("getFadeInMSec".equals(targetName) && "()I".equals(targetDesc)) {
                                                probe.callsGetFadeInMSec = true;
                                            } else if ("getFadeOutMSec".equals(targetName)
                                                    && "()I".equals(targetDesc)) {
                                                probe.callsGetFadeOutMSec = true;
                                            }
                                        }
                                    }
                                };
                            }
                        },
                        0);

        if (!foundMethod[0]) {
            failures.add(version + ": exporter method not found: " + owner + "#" + member + descriptor);
            return;
        }
        if (!probe.callsGetFadeInMSec || !probe.callsGetFadeOutMSec) {
            failures.add(version + ": exporter does not invoke CMvMovieInfo.getFadeInMSec/getFadeOutMSec");
        }
        if (!probe.dividesByThousand) {
            failures.add(version + ": exporter does not convert fade milliseconds by dividing by 1000.0");
        }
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
