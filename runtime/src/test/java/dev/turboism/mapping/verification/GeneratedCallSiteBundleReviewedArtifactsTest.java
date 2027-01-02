package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.resolver.VerifiedCallSiteBundle;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * 21-JAR static bytecode verification for every declarative {@link VerifiedCallSiteBundle} entry
 * registered in {@link GeneratedCallSiteBundleRegistry}.
 *
 * <p>For every reviewed Cubism Editor release in {@link ReviewedHostArtifacts#all()}, verifies
 * that each generated call-site bundle entry resolves to a real class/member in
 * {@code Live2D_Cubism.jar} with matching exact JVM descriptor and {@code ACC_STATIC}/{@code ACC_FINAL}
 * modifiers.</p>
 */
@ReviewedCubismArtifactTest
final class GeneratedCallSiteBundleReviewedArtifactsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String CUBISM_JAR = "Live2D_Cubism.jar";
    private static final String CORE_JAR = "Live2DCubismCore.jar";

    @Test
    void everyGeneratedCallSiteBundleEntryResolvesAcrossAllReviewedCubismJars() throws IOException {
        final Path refRoot = resolveCubismRefRoot();
        assumeTrue(
                refRoot != null && Files.isDirectory(refRoot),
                "Cubism reference JAR directory not configured (set TURBOISM_CUBISM_REF_ROOT or TURBOISM_CUBISM_REF)");

        final List<GeneratedCallSiteBundleRegistry.BundleDescriptor> bundles = GeneratedCallSiteBundleRegistry.all();
        assertFalse(bundles.isEmpty(), "GeneratedCallSiteBundleRegistry must not be empty");

        final Path verificationDir = projectRoot().resolve("build/generated/verification");
        assertTrue(Files.isDirectory(verificationDir), "missing verification records directory: " + verificationDir);

        final Map<String, Map<String, JsonNode>> recordsByVersion = loadVerificationRecords(verificationDir);
        final List<HostArtifactDigest> reviewed = ReviewedHostArtifacts.all();
        final List<String> failures = new ArrayList<>();
        int verifiedJars = 0;

        for (final HostArtifactDigest digest : reviewed) {
            final String version = ReviewedHostArtifacts.cubismVersionOf(digest).orElseThrow();
            final Path jarPath = refRoot.resolve(version).resolve(CUBISM_JAR);
            if (!Files.isRegularFile(jarPath)) {
                failures.add(version + ": missing " + jarPath);
                continue;
            }
            final HostArtifactDigest actualDigest = HostArtifactDigest.from(jarPath);
            if (!digest.equals(actualDigest)) {
                failures.add(version + ": JAR digest mismatch (expected " + digest + ", found " + actualDigest + ")");
                continue;
            }
            verifiedJars++;

            final Map<String, JsonNode> selectors = recordsByVersion.getOrDefault(version, Map.of());
            final Path coreJarPath = refRoot.resolve(version).resolve(CORE_JAR);
            try (JarFile jar = new JarFile(jarPath.toFile());
                    JarFile coreJar = Files.isRegularFile(coreJarPath) ? new JarFile(coreJarPath.toFile()) : null) {
                final List<JarFile> jars = coreJar != null ? List.of(jar, coreJar) : List.of(jar);
                final Map<String, ClassShape> shapeCache = new HashMap<>();
                for (final GeneratedCallSiteBundleRegistry.BundleDescriptor bundle : bundles) {
                    for (final GeneratedCallSiteBundleRegistry.EntryDescriptor entry : bundle.entries()) {
                        verifyEntryInJars(version, jars, shapeCache, selectors, bundle, entry, failures);
                    }
                }
            }
        }

        assertEquals(
                reviewed.size(),
                verifiedJars,
                "expected all " + reviewed.size() + " reviewed Cubism JARs to be present and verified: " + failures);
        assertTrue(
                failures.isEmpty(),
                "Generated call-site bundle 21-JAR verification failed ("
                        + failures.size()
                        + " issue(s)):\n  "
                        + String.join("\n  ", failures));
    }

    private static void verifyEntryInJars(
            final String version,
            final List<JarFile> jars,
            final Map<String, ClassShape> shapeCache,
            final Map<String, JsonNode> selectors,
            final GeneratedCallSiteBundleRegistry.BundleDescriptor bundle,
            final GeneratedCallSiteBundleRegistry.EntryDescriptor entry,
            final List<String> failures)
            throws IOException {
        final JsonNode selector = selectors.get(entry.alias());
        if (selector == null) {
            if (!entry.optional()) {
                failures.add(version + " " + bundle.className() + "." + entry.name() + " (" + entry.alias()
                        + "): missing from verification records");
            }
            return;
        }

        final String owner = selector.path("ownerInternalName").asText();
        final String memberName = selector.path("memberName").asText("");
        final String memberDescriptor = selector.path("descriptor").asText("");
        final ClassShape ownerShape = loadClassShape(jars, owner, shapeCache);
        if (ownerShape == null) {
            failures.add(version + " " + bundle.className() + "." + entry.name() + " (" + entry.alias()
                    + "): owner class not found in JAR: " + owner);
            return;
        }

        switch (entry.kind()) {
            case CLASS -> {
                // Class existence and valid bytecode already confirmed by loadClassShape.
            }
            case METHOD, STATIC_METHOD -> {
                final Integer access = findMethodAccess(jars, ownerShape, memberName, memberDescriptor, shapeCache);
                if (access == null) {
                    failures.add(version + " " + bundle.className() + "." + entry.name() + " (" + entry.alias()
                            + "): method " + owner + "#" + memberName + memberDescriptor + " not found in JAR");
                    return;
                }
                final boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
                final boolean expectStatic = entry.kind() == GeneratedCallSiteBundleRegistry.HandleKind.STATIC_METHOD;
                if (isStatic != expectStatic) {
                    failures.add(version + " " + bundle.className() + "." + entry.name() + " (" + entry.alias()
                            + "): expected " + (expectStatic ? "static" : "instance") + " method but JAR has "
                            + (isStatic ? "static" : "instance"));
                }
            }
            case CONSTRUCTOR -> {
                final Integer access = ownerShape.methods.get("<init>" + memberDescriptor);
                if (access == null) {
                    failures.add(version + " " + bundle.className() + "." + entry.name() + " (" + entry.alias()
                            + "): constructor " + owner + "#<init>" + memberDescriptor + " not found in JAR");
                }
            }
            case FIELD, WRITABLE_FIELD, STATIC_FIELD -> {
                final Integer access = findFieldAccess(jars, ownerShape, memberName, memberDescriptor, shapeCache);
                if (access == null) {
                    failures.add(version + " " + bundle.className() + "." + entry.name() + " (" + entry.alias()
                            + "): field " + owner + "#" + memberName + ":" + memberDescriptor + " not found in JAR");
                    return;
                }
                final boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
                final boolean expectStatic = entry.kind() == GeneratedCallSiteBundleRegistry.HandleKind.STATIC_FIELD;
                if (isStatic != expectStatic) {
                    failures.add(version + " " + bundle.className() + "." + entry.name() + " (" + entry.alias()
                            + "): expected " + (expectStatic ? "static" : "instance") + " field but JAR has "
                            + (isStatic ? "static" : "instance"));
                }
                if (entry.kind() == GeneratedCallSiteBundleRegistry.HandleKind.WRITABLE_FIELD
                        && (access & Opcodes.ACC_FINAL) != 0) {
                    failures.add(version + " " + bundle.className() + "." + entry.name() + " (" + entry.alias()
                            + "): writableField targets final field in JAR");
                }
            }
        }
    }

    private static Integer findMethodAccess(
            final List<JarFile> jars,
            final ClassShape start,
            final String name,
            final String descriptor,
            final Map<String, ClassShape> cache)
            throws IOException {
        final String key = name + descriptor;
        final ArrayDeque<ClassShape> queue = new ArrayDeque<>();
        final Set<String> visited = new HashSet<>();
        queue.add(start);
        visited.add(start.internalName);
        while (!queue.isEmpty()) {
            final ClassShape current = queue.removeFirst();
            final Integer access = current.methods.get(key);
            if (access != null) {
                return access;
            }
            enqueueSuperTypes(jars, current, queue, visited, cache);
        }
        return null;
    }

    private static Integer findFieldAccess(
            final List<JarFile> jars,
            final ClassShape start,
            final String name,
            final String descriptor,
            final Map<String, ClassShape> cache)
            throws IOException {
        final String key = name + ":" + descriptor;
        final ArrayDeque<ClassShape> queue = new ArrayDeque<>();
        final Set<String> visited = new HashSet<>();
        queue.add(start);
        visited.add(start.internalName);
        while (!queue.isEmpty()) {
            final ClassShape current = queue.removeFirst();
            final Integer access = current.fields.get(key);
            if (access != null) {
                return access;
            }
            enqueueSuperTypes(jars, current, queue, visited, cache);
        }
        return null;
    }

    private static void enqueueSuperTypes(
            final List<JarFile> jars,
            final ClassShape current,
            final ArrayDeque<ClassShape> queue,
            final Set<String> visited,
            final Map<String, ClassShape> cache)
            throws IOException {
        if (current.superName != null && visited.add(current.superName)) {
            final ClassShape superShape = loadClassShape(jars, current.superName, cache);
            if (superShape != null) {
                queue.add(superShape);
            }
        }
        for (final String iface : current.interfaces) {
            if (visited.add(iface)) {
                final ClassShape ifaceShape = loadClassShape(jars, iface, cache);
                if (ifaceShape != null) {
                    queue.add(ifaceShape);
                }
            }
        }
    }

    private static ClassShape loadClassShape(
            final List<JarFile> jars, final String internalName, final Map<String, ClassShape> cache)
            throws IOException {
        if (cache.containsKey(internalName)) {
            return cache.get(internalName);
        }
        JarFile ownerJar = null;
        JarEntry entry = null;
        for (final JarFile candidate : jars) {
            final JarEntry found = candidate.getJarEntry(internalName + ".class");
            if (found != null) {
                ownerJar = candidate;
                entry = found;
                break;
            }
        }
        if (entry == null || ownerJar == null) {
            cache.put(internalName, null);
            return null;
        }
        final Map<String, Integer> methods = new HashMap<>();
        final Map<String, Integer> fields = new HashMap<>();
        final String[] superHolder = new String[1];
        final List<String> interfaces = new ArrayList<>();
        try (InputStream in = ownerJar.getInputStream(entry)) {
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
                                        for (final String iface : ifaces) {
                                            interfaces.add(iface);
                                        }
                                    }
                                }

                                @Override
                                public FieldVisitor visitField(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final Object value) {
                                    fields.put(name + ":" + descriptor, access);
                                    return null;
                                }

                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final String[] exceptions) {
                                    methods.put(name + descriptor, access);
                                    return null;
                                }
                            },
                            ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        final ClassShape shape = new ClassShape(internalName, superHolder[0], List.copyOf(interfaces), methods, fields);
        cache.put(internalName, shape);
        return shape;
    }

    private static Map<String, Map<String, JsonNode>> loadVerificationRecords(final Path verificationDir)
            throws IOException {
        final Set<String> reviewedVersions = ReviewedHostArtifacts.reviewedCubismVersions();
        final Map<String, Map<String, JsonNode>> byVersion = new HashMap<>();
        try (Stream<Path> files = Files.list(verificationDir)) {
            for (final Path file : files.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .toList()) {
                final JsonNode doc = JSON.readTree(Files.readString(file));
                final String version = doc.path("cubismVersion").asText();
                if (!reviewedVersions.contains(version)) {
                    continue;
                }
                final Map<String, JsonNode> selectors = byVersion.computeIfAbsent(version, ignored -> new HashMap<>());
                for (final JsonNode selector : doc.path("selectors")) {
                    final String alias = selector.path("alias").asText();
                    if (!alias.isEmpty()) {
                        selectors.put(alias, selector);
                    }
                }
            }
        }
        return byVersion;
    }

    private static Path resolveCubismRefRoot() {
        for (final String candidate : List.of(
                System.getProperty("turboism.cubismRefRoot", ""),
                System.getenv().getOrDefault("TURBOISM_CUBISM_REF_ROOT", ""),
                System.getProperty("turboism.test.cubismRefDir", ""),
                System.getenv().getOrDefault("TURBOISM_CUBISM_REF", ""))) {
            if (candidate != null && !candidate.isBlank()) {
                return Path.of(candidate.trim());
            }
        }
        return null;
    }

    private static Path projectRoot() {
        Path cursor = Path.of("").toAbsolutePath();
        while (cursor != null && !Files.exists(cursor.resolve("settings.gradle.kts"))) {
            cursor = cursor.getParent();
        }
        assertNotNull(cursor, "project root not found");
        return cursor;
    }

    private record ClassShape(
            String internalName,
            String superName,
            List<String> interfaces,
            Map<String, Integer> methods,
            Map<String, Integer> fields) {}
}
