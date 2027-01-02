package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Static bytecode verification across all 21 reviewed Cubism Editor JARs ({@code 5.0.00} to
 * {@code 5.3.05}) proving that the transitive call graphs of {@code CWritableImage.writeImage(File)}
 * ({@code cubism.editor-command.export.write-image}) and {@code CPsdDocument.b(File)}
 * ({@code cubism.editor-command.export.write-psd}) have zero Swing/EDT, {@code JOptionPane}, or
 * OpenGL/JOGL dependencies and are therefore safe to invoke off the Swing EDT.
 */
final class ModelExportWriteBytecodeSafetyTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String WRITE_IMAGE_ALIAS = "cubism.editor-command.export.write-image";
    private static final String WRITE_PSD_ALIAS = "cubism.editor-command.export.write-psd";
    private static final List<String> FORBIDDEN_OWNER_PREFIXES =
            List.of("javax/swing/", "java/awt/EventQueue", "com/jogamp/", "javax/media/opengl/", "org/lwjgl/");

    private record MethodRef(String owner, String name, String desc) {
        String key() {
            return owner + "." + name + desc;
        }
    }

    private record ParsedClass(
            String name, String superName, List<String> interfaces, Map<String, List<MethodRef>> callsByMethod) {}

    @Test
    @ReviewedCubismArtifactTest
    void allReviewedCubismJarsWriteImageAndWritePsdHaveNoSwingEdtOrOpenGlDependencies() throws Exception {
        final Path refRoot = resolveCubismRefRoot();
        assumeTrue(
                refRoot != null && Files.isDirectory(refRoot),
                "Set TURBOISM_CUBISM_REF_ROOT or TURBOISM_CUBISM_REF to run 21-JAR export write safety verification");

        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final List<String> reviewedVersions = loadReviewedVersions();
        assertTrue(!reviewedVersions.isEmpty(), "Expected reviewed Cubism releases");

        final List<String> failures = new ArrayList<>();
        for (final String version : reviewedVersions) {
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            if (!Files.isRegularFile(jarPath)) {
                failures.add(version + ": missing host JAR " + jarPath);
                continue;
            }
            final Path recordPath = projectRoot.resolve(
                    "build/generated/verification/cubism-" + version + "-editor-command-export.json");
            if (!Files.isRegularFile(recordPath)) {
                failures.add(version + ": missing materialized verification record " + recordPath);
                continue;
            }

            final Map<String, JsonNode> selectorsByAlias = loadSelectorsByAlias(recordPath);
            final Map<String, ParsedClass> classCache = new HashMap<>();
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                for (final String alias : List.of(WRITE_IMAGE_ALIAS, WRITE_PSD_ALIAS)) {
                    final JsonNode sel = selectorsByAlias.get(alias);
                    if (sel == null) {
                        failures.add(version + ": missing selector alias " + alias + " in " + recordPath.getFileName());
                        continue;
                    }
                    final String owner = sel.path("ownerInternalName").asText("");
                    final String memberName = sel.path("memberName").asText("");
                    final String descriptor = sel.path("descriptor").asText("");
                    verifyTransitiveCallGraphSafe(
                            version, alias, new MethodRef(owner, memberName, descriptor), jar, classCache, failures);
                }
            }
        }

        assertTrue(
                failures.isEmpty(),
                "Model PNG/PSD off-EDT write bytecode safety verification failed (" + failures.size()
                        + " issue(s)):\n  - " + String.join("\n  - ", failures));
    }

    private static void verifyTransitiveCallGraphSafe(
            final String version,
            final String alias,
            final MethodRef root,
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final List<String> failures)
            throws IOException {
        final ParsedClass rootClass = readParsedClass(jar, classCache, root.owner());
        if (rootClass == null) {
            failures.add(version + " [" + alias + "]: missing class " + root.owner());
            return;
        }
        final String rootMethodKey = root.name() + ":" + root.desc();
        if (!rootClass.callsByMethod().containsKey(rootMethodKey)) {
            failures.add(version + " [" + alias + "]: missing method " + root.key());
            return;
        }

        final Set<String> visited = new HashSet<>();
        final Deque<List<MethodRef>> queue = new ArrayDeque<>();
        visited.add(root.key());
        queue.add(List.of(root));

        while (!queue.isEmpty()) {
            final List<MethodRef> chain = queue.removeFirst();
            final MethodRef current = chain.get(chain.size() - 1);
            final ParsedClass parsed = readParsedClass(jar, classCache, current.owner());
            if (parsed == null) {
                continue;
            }
            final List<MethodRef> callees = resolveMethodCalls(jar, classCache, parsed, current.name(), current.desc());
            if (callees == null) {
                continue;
            }
            for (final MethodRef callee : callees) {
                if (isForbiddenOwner(callee.owner())) {
                    failures.add(version + " [" + alias + "]: forbidden off-EDT dependency " + callee.key()
                            + " reachable via " + formatChain(chain, callee));
                    continue;
                }
                if (visited.add(callee.key()) && isInspectableJarClass(jar, callee.owner())) {
                    final List<MethodRef> nextChain = new ArrayList<>(chain.size() + 1);
                    nextChain.addAll(chain);
                    nextChain.add(callee);
                    queue.addLast(nextChain);
                }
            }
        }
    }

    private static List<MethodRef> resolveMethodCalls(
            final JarFile jar,
            final Map<String, ParsedClass> classCache,
            final ParsedClass startClass,
            final String name,
            final String desc)
            throws IOException {
        final String methodKey = name + ":" + desc;
        ParsedClass current = startClass;
        final Set<String> seenOwners = new HashSet<>();
        while (current != null && seenOwners.add(current.name())) {
            final List<MethodRef> direct = current.callsByMethod().get(methodKey);
            if (direct != null) {
                return direct;
            }
            if (current.superName() == null || "java/lang/Object".equals(current.superName())) {
                break;
            }
            current = readParsedClass(jar, classCache, current.superName());
        }
        return null;
    }

    private static boolean isForbiddenOwner(final String owner) {
        if (owner == null || owner.isEmpty()) {
            return false;
        }
        for (final String prefix : FORBIDDEN_OWNER_PREFIXES) {
            if (owner.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInspectableJarClass(final JarFile jar, final String owner) {
        if (owner == null || owner.isEmpty() || owner.startsWith("[")) {
            return false;
        }
        return jar.getJarEntry(owner + ".class") != null;
    }

    private static String formatChain(final List<MethodRef> chain, final MethodRef leaf) {
        final StringBuilder sb = new StringBuilder();
        for (final MethodRef step : chain) {
            sb.append(step.key()).append(" -> ");
        }
        sb.append(leaf.key());
        return sb.toString();
    }

    private static ParsedClass readParsedClass(
            final JarFile jar, final Map<String, ParsedClass> cache, final String internalName) throws IOException {
        if (cache.containsKey(internalName)) {
            return cache.get(internalName);
        }
        final JarEntry entry = jar.getJarEntry(internalName + ".class");
        if (entry == null) {
            cache.put(internalName, null);
            return null;
        }
        final String[] superHolder = new String[1];
        final List<String> interfaces = new ArrayList<>();
        final Map<String, List<MethodRef>> callsByMethod = new LinkedHashMap<>();
        try (InputStream in = jar.getInputStream(entry)) {
            new ClassReader(in)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public void visit(
                                        final int version,
                                        final int access,
                                        final String name,
                                        final String signature,
                                        final String superName,
                                        final String[] ifaces) {
                                    superHolder[0] = superName;
                                    if (ifaces != null) {
                                        interfaces.addAll(List.of(ifaces));
                                    }
                                }

                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final String[] exceptions) {
                                    final List<MethodRef> calls = new ArrayList<>();
                                    callsByMethod.put(name + ":" + descriptor, calls);
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitMethodInsn(
                                                final int opcode,
                                                final String owner,
                                                final String mName,
                                                final String mDesc,
                                                final boolean isInterface) {
                                            calls.add(new MethodRef(owner, mName, mDesc));
                                        }

                                        @Override
                                        public void visitFieldInsn(
                                                final int opcode,
                                                final String owner,
                                                final String fName,
                                                final String fDesc) {
                                            if (isForbiddenOwner(owner)) {
                                                calls.add(new MethodRef(owner, fName, fDesc));
                                            }
                                        }

                                        @Override
                                        public void visitInvokeDynamicInsn(
                                                final String mName,
                                                final String mDesc,
                                                final Handle bsm,
                                                final Object... bsmArgs) {
                                            for (final Object arg : bsmArgs) {
                                                if (arg instanceof Handle handle) {
                                                    calls.add(new MethodRef(
                                                            handle.getOwner(), handle.getName(), handle.getDesc()));
                                                }
                                            }
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        final ParsedClass parsed =
                new ParsedClass(internalName, superHolder[0], List.copyOf(interfaces), callsByMethod);
        cache.put(internalName, parsed);
        return parsed;
    }

    private static Map<String, JsonNode> loadSelectorsByAlias(final Path recordPath) throws IOException {
        final JsonNode root = MAPPER.readTree(Files.readString(recordPath));
        final Map<String, JsonNode> map = new LinkedHashMap<>();
        for (final JsonNode sel : root.path("selectors")) {
            final String alias = sel.path("alias").asText("");
            if (!alias.isEmpty()) {
                map.put(alias, sel);
            }
        }
        return map;
    }

    private static List<String> loadReviewedVersions() throws IOException {
        final Path reviewedReleasesPath =
                EditorSelectorContractTestPaths.projectRoot().resolve("compatibility/cubism/reviewed-releases.json");
        assertTrue(Files.isRegularFile(reviewedReleasesPath), "Missing " + reviewedReleasesPath);
        final JsonNode releases = MAPPER.readTree(reviewedReleasesPath.toFile()).path("releases");
        final List<String> versions = new ArrayList<>();
        for (final JsonNode release : releases) {
            final String v = release.path("version").asText("");
            assertFalse(v.isBlank(), "Blank version in reviewed-releases.json");
            versions.add(v);
        }
        return versions;
    }

    private static Path resolveCubismRefRoot() {
        for (final String prop : List.of("turboism.cubismRefRoot", "turboism.test.cubismRefDir")) {
            final String value = System.getProperty(prop, "");
            if (!value.isBlank()) {
                return Path.of(value);
            }
        }
        for (final String env : List.of("TURBOISM_CUBISM_REF_ROOT", "TURBOISM_CUBISM_REF")) {
            final String value = System.getenv(env);
            if (value != null && !value.isBlank()) {
                return Path.of(value);
            }
        }
        return null;
    }
}
