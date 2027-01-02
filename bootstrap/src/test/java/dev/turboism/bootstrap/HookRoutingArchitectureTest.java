package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.OptimizationTransformers;
import dev.turboism.adapter.cubism.deformertree.DeformerTreeCustomObjectHostProfile;
import dev.turboism.adapter.cubism.deformertree.DeformerTreeCustomObjectTransformer;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.atlas.TextureAtlasLoadingTransformer;
import dev.turboism.adapter.cubism.optimization.meshedit.MeshEditAccelerationTransformer;
import dev.turboism.adapter.cubism.optimization.triangulation.TextureAtlasTriangleSetTransformer;
import dev.turboism.adapter.cubism.optimization.triangulation.TriangulationSpatialIndexTransformer;
import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectHostProfile;
import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectTransformer;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Architecture and multi-version verification tests ensuring zero wildcard transformers remain in
 * premain or retransform lanes and that prefix/exact routing tables never miss a host class.
 */
class HookRoutingArchitectureTest {

    private static final Pattern ADD_TRANSFORMER_CALL = Pattern.compile("\\.addTransformer\\(");
    private static final Pattern ADD_TARGETED_TRANSFORMER_CALL =
            Pattern.compile("HookInstrumentation\\.addTargetedTransformer\\(");
    private static final Pattern DIRECT_RETRANSFORM_CALL = Pattern.compile("\\.retransformClasses\\(");
    private static final Pattern CAPTURE_FRESH_CALL = Pattern.compile("LoadedClassIndex\\.captureFresh\\(");
    private static final Pattern BARE_CLASS_FILE_TRANSFORMER_IMPL =
            Pattern.compile("\\bimplements\\b[^{]*\\bClassFileTransformer\\b");

    /**
     * Approved files that call {@code Instrumentation.addTransformer(...)} directly because the
     * file is the multiplexer itself in {@link HookInstrumentation}, the single `:runtime`
     * registration chokepoint in {@code RuntimeTransformerLifecycle}, or the static
     * {@code Instrumentation} delegating wrapper in {@code TriangulationDefinitionLifecycle}.
     */
    private static final Set<String> APPROVED_ADD_TRANSFORMER_FILES = Set.of(
            "bootstrap/src/main/java/dev/turboism/bootstrap/weave/HookInstrumentation.java",
            "bootstrap/src/main/java/dev/turboism/bootstrap/weave/TransformerLane.java",
            "runtime/src/main/java/dev/turboism/adapter/bytecode/RuntimeTransformerLifecycle.java",
            "runtime/src/main/java/dev/turboism/adapter/cubism/optimization/triangulation/TriangulationDefinitionLifecycle.java");

    @Test
    void allPremainAndPrefixTransformersRegisterZeroWildcards() {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final Instrumentation raw = stubInstrumentation(lanes);
        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "arch-zero-wildcards");

        final List<TargetedClassFileTransformer> loadTimeTransformers = List.of(
                OptimizationTransformers.createModelOpenAccelerationTransformer(),
                OptimizationTransformers.createRuntimeExportAccelerationTransformer(),
                new MeshEditAccelerationTransformer(),
                new TextureAtlasLoadingTransformer(true),
                new TextureAtlasLoadingTransformer(false),
                new TextureAtlasTriangleSetTransformer(true),
                new TextureAtlasTriangleSetTransformer(false),
                new TriangulationSpatialIndexTransformer());
        for (final TargetedClassFileTransformer transformer : loadTimeTransformers) {
            wrapped.addTransformer(transformer, false);
        }
        final PartsTreeCustomObjectHostProfile partsProfile = PartsTreeCustomObjectHostProfile.defaultProfile();
        final PartsTreeCustomObjectTransformer partsTransformer =
                new PartsTreeCustomObjectTransformer(getClass().getClassLoader(), partsProfile);
        assertTrue(
                partsTransformer.targetPackagePrefixes().isEmpty(),
                "PartsTreeCustomObjectTransformer must not register a permanent retransform prefix when"
                        + " treeCellRendererClass is configured");
        assertTrue(
                partsTransformer.targetInternalNames().contains(partsProfile.treeCellRendererClass()),
                "PartsTreeCustomObjectTransformer must register treeCellRendererClass as an exact target");
        wrapped.addTransformer(partsTransformer, true);

        final DeformerTreeCustomObjectHostProfile deformerProfile =
                DeformerTreeCustomObjectHostProfile.defaultProfile();
        final DeformerTreeCustomObjectTransformer deformerTransformer =
                new DeformerTreeCustomObjectTransformer(getClass().getClassLoader(), deformerProfile);
        assertTrue(
                deformerTransformer.targetPackagePrefixes().isEmpty(),
                "DeformerTreeCustomObjectTransformer must not register a permanent retransform prefix when"
                        + " treeCellRendererClass is configured");
        assertTrue(
                deformerTransformer.targetInternalNames().contains(deformerProfile.treeCellRendererClass()),
                "DeformerTreeCustomObjectTransformer must register treeCellRendererClass as an exact target");
        wrapped.addTransformer(deformerTransformer, true);

        assertEquals(0, HookInstrumentation.wildcardCount(wrapped, false), "load-time lane must have 0 wildcards");
        assertEquals(0, HookInstrumentation.wildcardCount(wrapped, true), "retransform lane must have 0 wildcards");
        assertEquals(loadTimeTransformers.size(), HookInstrumentation.entryCount(wrapped, false));
        assertEquals(2, HookInstrumentation.entryCount(wrapped, true));
    }

    @Test
    void fixedTargetLoadTimeTransformersAutoDeregisterOnceAllTargetsLoad() throws Exception {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final Instrumentation raw = stubInstrumentation(lanes);
        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "arch-auto-deregister");

        final List<TargetedClassFileTransformer> fixedTargets = List.of(
                new MeshEditAccelerationTransformer(),
                new TextureAtlasLoadingTransformer(true),
                new TextureAtlasLoadingTransformer(false),
                new TextureAtlasTriangleSetTransformer(true),
                new TriangulationSpatialIndexTransformer());
        for (final TargetedClassFileTransformer transformer : fixedTargets) {
            assertTrue(
                    transformer.targetPackagePrefixes().isEmpty(),
                    transformer.getClass().getSimpleName() + " should use exact targets only");
            assertFalse(transformer.targetInternalNames().isEmpty());
            wrapped.addTransformer(transformer, false);
        }

        assertEquals(fixedTargets.size(), HookInstrumentation.entryCount(wrapped, false));
        final ClassFileTransformer loadLane = lanes.get(0);
        try (URLClassLoader appLoader = new URLClassLoader(new URL[0], null)) {
            for (final TargetedClassFileTransformer transformer : fixedTargets) {
                for (final String target : transformer.targetInternalNames()) {
                    loadLane.transform(appLoader, target, null, null, null);
                }
            }
        }
        assertEquals(
                0,
                HookInstrumentation.entryCount(wrapped, false),
                "all fixed-target load-time transformers must auto-deregister once their targets load");
    }

    @Test
    void sourceGuardPreventsUnapprovedAddTransformerCalls() throws IOException {
        final Path repoRoot = repoRoot();
        final List<String> unapproved = new ArrayList<>();
        for (final String moduleDir : List.of("bootstrap/src/main/java", "runtime/src/main/java")) {
            final Path root = repoRoot.resolve(moduleDir);
            assertTrue(Files.isDirectory(root), "missing source directory: " + root);
            try (Stream<Path> walk = Files.walk(root)) {
                final List<Path> javaFiles = walk.filter(p -> p.toString().endsWith(".java"))
                        .sorted()
                        .toList();
                for (final Path file : javaFiles) {
                    final String relative = repoRoot.relativize(file).toString().replace('\\', '/');
                    final String content = Files.readString(file);
                    final Matcher matcher = ADD_TRANSFORMER_CALL.matcher(content);
                    if (matcher.find() && !APPROVED_ADD_TRANSFORMER_FILES.contains(relative)) {
                        unapproved.add(relative);
                    }
                }
            }
        }
        assertEquals(
                List.of(),
                unapproved,
                "Unapproved addTransformer(...) call(s) found. Implement TargetedClassFileTransformer or use "
                        + "HookInstrumentation.addTargetedTransformer(...) and update APPROVED_ADD_TRANSFORMER_FILES.");
    }

    @Test
    void sourceGuardPreventsDirectRetransformAndFreshIndexInInstallers() throws IOException {
        final Path repoRoot = repoRoot();
        final Path installerRoot = repoRoot.resolve("bootstrap/src/main/java/dev/turboism/bootstrap/installer");
        assertTrue(Files.isDirectory(installerRoot), "missing installer directory: " + installerRoot);
        final List<String> violations = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(installerRoot)) {
            final List<Path> javaFiles =
                    walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            for (final Path file : javaFiles) {
                final String relative = repoRoot.relativize(file).toString().replace('\\', '/');
                final String content = Files.readString(file);
                if (DIRECT_RETRANSFORM_CALL.matcher(content).find()) {
                    violations.add(relative + " calls .retransformClasses(...) directly");
                }
                if (CAPTURE_FRESH_CALL.matcher(content).find()) {
                    violations.add(relative + " calls LoadedClassIndex.captureFresh(...) directly");
                }
            }
        }
        assertEquals(
                List.of(),
                violations,
                "Bootstrap installers must route retransformation and loaded-class discovery through VerifiedInstall "
                        + "or VerifiedHookInstallerSupport instead of calling Instrumentation.retransformClasses(...) "
                        + "or LoadedClassIndex.captureFresh(...) directly.");
    }

    @Test
    void sourceGuardRequiresAllBootstrapInstallersToUseVerifiedInstall() throws IOException {
        final Path repoRoot = repoRoot();
        final Path installerRoot = repoRoot.resolve("bootstrap/src/main/java/dev/turboism/bootstrap/installer");
        assertTrue(Files.isDirectory(installerRoot), "missing installer directory: " + installerRoot);
        final List<String> violations = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(installerRoot)) {
            final List<Path> installerFiles = walk.filter(
                            p -> p.getFileName().toString().endsWith("Installer.java"))
                    .sorted()
                    .toList();
            assertFalse(installerFiles.isEmpty(), "expected *Installer.java files under " + installerRoot);
            for (final Path file : installerFiles) {
                final String relative = repoRoot.relativize(file).toString().replace('\\', '/');
                final String content = Files.readString(file);
                if (!content.contains("VerifiedInstall")) {
                    violations.add(relative + " does not use VerifiedInstall");
                }
                if (ADD_TARGETED_TRANSFORMER_CALL.matcher(content).find()) {
                    violations.add(relative + " calls HookInstrumentation.addTargetedTransformer(...) directly");
                }
                if (ADD_TRANSFORMER_CALL.matcher(content).find()) {
                    violations.add(relative + " calls .addTransformer(...) directly");
                }
            }
        }
        assertEquals(
                List.of(),
                violations,
                "Every *Installer.java under bootstrap/src/main/java/dev/turboism/bootstrap/installer/ must route "
                        + "through VerifiedInstall rather than registering transformers directly.");
    }

    @Test
    void sourceGuardRequiresAllNonOptimizationRuntimeTransformersToBeTargeted() throws IOException {
        final Path repoRoot = repoRoot();
        final Path cubismRoot = repoRoot.resolve("runtime/src/main/java/dev/turboism/adapter/cubism");
        assertTrue(Files.isDirectory(cubismRoot), "missing runtime cubism directory: " + cubismRoot);
        final List<String> violations = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(cubismRoot)) {
            final List<Path> javaFiles =
                    walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            for (final Path file : javaFiles) {
                final String relative = repoRoot.relativize(file).toString().replace('\\', '/');
                if (relative.contains("/adapter/cubism/optimization/")) {
                    continue;
                }
                final String content = Files.readString(file);
                if (BARE_CLASS_FILE_TRANSFORMER_IMPL.matcher(content).find()) {
                    violations.add(
                            relative + " implements ClassFileTransformer instead of TargetedClassFileTransformer");
                }
            }
        }
        assertEquals(
                List.of(),
                violations,
                "Every non-optimization ClassFileTransformer under runtime/src/main/java/dev/turboism/adapter/cubism/ "
                        + "must implement TargetedClassFileTransformer.");
    }

    @Test
    @ReviewedCubismArtifactTest
    void staticMultiVersionVerificationProvesZeroMissedTargetsAcrossAllCubismJars() throws Exception {
        final String refDirEnv = System.getenv("TURBOISM_CUBISM_REF");
        Assumptions.assumeTrue(
                refDirEnv != null && !refDirEnv.isBlank() && Files.isDirectory(Path.of(refDirEnv)),
                "TURBOISM_CUBISM_REF not configured; skipping multi-version Cubism JAR scan");

        final Path refDir = Path.of(refDirEnv);
        final List<Path> cubismJars;
        try (Stream<Path> walk = Files.walk(refDir)) {
            cubismJars = walk.filter(p -> p.getFileName().toString().equals("Live2D_Cubism.jar"))
                    .sorted()
                    .toList();
        }
        assertFalse(cubismJars.isEmpty(), "expected Live2D_Cubism.jar files under " + refDir);

        final List<TargetedClassFileTransformer> transformers = List.of(
                OptimizationTransformers.createModelOpenAccelerationTransformer(),
                OptimizationTransformers.createRuntimeExportAccelerationTransformer(),
                new MeshEditAccelerationTransformer(),
                new TextureAtlasLoadingTransformer(true),
                new TextureAtlasTriangleSetTransformer(true),
                new TriangulationSpatialIndexTransformer());

        final List<String> missed = new ArrayList<>();
        try (URLClassLoader dummyLoader = new URLClassLoader(new URL[0], null)) {
            for (final Path jarPath : cubismJars) {
                final String versionLabel =
                        refDir.relativize(jarPath).toString().replace('\\', '/');
                try (JarFile jar = new JarFile(jarPath.toFile())) {
                    final Enumeration<JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        final JarEntry entry = entries.nextElement();
                        final String entryName = entry.getName();
                        if (!entryName.endsWith(".class") || !entryName.startsWith("com/live2d/")) {
                            continue;
                        }
                        final String internalName = entryName.substring(0, entryName.length() - ".class".length());
                        byte[] classBytes = null;
                        for (final TargetedClassFileTransformer transformer : transformers) {
                            if (matchesRouting(transformer, internalName)) {
                                continue;
                            }
                            if (classBytes == null) {
                                try (var in = jar.getInputStream(entry)) {
                                    classBytes = in.readAllBytes();
                                }
                            }
                            final byte[] transformed =
                                    transformer.transform(null, dummyLoader, internalName, null, null, classBytes);
                            if (transformed != null) {
                                missed.add(versionLabel
                                        + " -> "
                                        + transformer.getClass().getSimpleName()
                                        + " transformed unrouted class "
                                        + internalName);
                            }
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), missed, "Routed transformers must not miss any class they would transform");
    }

    private static boolean matchesRouting(final TargetedClassFileTransformer transformer, final String internalName) {
        if (transformer.targetInternalNames().contains(internalName)) {
            return true;
        }
        for (final String prefix : transformer.targetPackagePrefixes()) {
            if (internalName.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static Path repoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isDirectory(current.resolve("bootstrap")) && Files.isDirectory(current.resolve("runtime"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException(
                "Could not locate repository root from " + Path.of("").toAbsolutePath());
    }

    private static Instrumentation stubInstrumentation(final List<ClassFileTransformer> lanes) {
        return (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        lanes.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> lanes.remove(args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
