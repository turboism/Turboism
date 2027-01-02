package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.optimization.SyntheticReferenceShapeTestSupport;
import dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckTarget;
import dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckTransformer;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationCallSiteTransformer;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationHookBridge;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationTarget;
import dev.turboism.bootstrap.installer.render.VerifiedUniformLocationInstaller;
import dev.turboism.bootstrap.pipeline.HookInstallPipeline;
import dev.turboism.bootstrap.pipeline.HookRegistry;
import dev.turboism.bootstrap.policy.DeclarativeHookContributor;
import dev.turboism.bootstrap.policy.DeclarativeHooks;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.AgentOptions;
import dev.turboism.bootstrap.weave.DeferredWeave;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.bootstrap.weave.WeaveRetransform;
import dev.turboism.config.NativeOptimizationDiagnostics;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end regression tests for uniform-seam composition under {@link HookInstallPipeline}
 * concurrent binding ({@link WeaveDeferral}) and single-safepoint batched retransformation.
 */
final class UniformSeamCompositionPipelineTest {

    private static final List<String> MANAGED_PROPERTIES = List.of(
            UniformLocationCallSiteTransformer.LOOKUP_PROPERTY,
            UniformLocationCallSiteTransformer.RECORD_PROPERTY,
            UniformLocationHookBridge.ENABLE_PROPERTY,
            UniformLocationHookBridge.BEGIN_PROPERTY,
            UniformLocationHookBridge.END_PROPERTY,
            UniformLocationHookBridge.ERROR_PROPERTY,
            UniformLocationHookBridge.SYNTHETIC_ERROR_PROPERTY,
            UniformLocationHookBridge.INVALIDATE_PROPERTY,
            UniformLocationHookBridge.MUTATION_BEGIN_PROPERTY,
            UniformLocationHookBridge.MUTATION_END_PROPERTY,
            UniformLocationHookBridge.DEFER_QUERY_PROPERTY,
            UniformLocationHookBridge.DEFER_REPORT_PROPERTY,
            UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY,
            UniformLocationHookBridge.STATS_PROPERTY,
            DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);

    @TempDir
    Path tempDir;

    private final Map<String, Object> previousProperties = new LinkedHashMap<>();
    private final List<String> infoMessages = Collections.synchronizedList(new ArrayList<>());
    private final List<String> warnMessages = Collections.synchronizedList(new ArrayList<>());
    private final List<String> errorMessages = Collections.synchronizedList(new ArrayList<>());
    private final List<String> debugMessages = Collections.synchronizedList(new ArrayList<>());
    private AutoCloseable syntheticReferenceScope;

    @BeforeEach
    void setUp() {
        syntheticReferenceScope = SyntheticReferenceShapeTestSupport.allowSyntheticReferenceForTests();
        for (final String key : MANAGED_PROPERTIES) {
            previousProperties.put(key, System.getProperties().remove(key));
        }
        NativeOptimizationDiagnostics.resetForTesting();
        RuntimeDiagnostics.clear();
        RuntimeDiagnostics.install((level, component, message, failure) -> {
            if (level == RuntimeDiagnostics.Level.INFO) {
                infoMessages.add(message);
            } else if (level == RuntimeDiagnostics.Level.WARN) {
                warnMessages.add(message);
            } else if (level == RuntimeDiagnostics.Level.ERROR) {
                errorMessages.add(message + (failure == null ? "" : " " + failure));
            } else if (level == RuntimeDiagnostics.Level.DEBUG) {
                debugMessages.add(message);
            }
        });
    }

    @AfterEach
    void tearDown() throws Exception {
        if (syntheticReferenceScope != null) {
            syntheticReferenceScope.close();
            syntheticReferenceScope = null;
        }
        previousProperties.forEach((key, value) -> {
            if (value == null) {
                System.getProperties().remove(key);
            } else {
                System.getProperties().put(key, value);
            }
        });
        previousProperties.clear();
        UniformLocationHookBridge.setConfiguredDefault(false);
        DeferredGlErrorCheckTransformer.setConfiguredDefault(false);
        NativeOptimizationDiagnostics.resetForTesting();
        RuntimeDiagnostics.clear();
    }

    @Test
    void bothHooksWeaveInComposedModeUnderWeaveDeferral() throws Exception {
        try (SyntheticHost host = SyntheticHost.create(tempDir.resolve("composed"), true)) {
            final Path home = tempDir.resolve("home-composed");
            Files.createDirectories(home);
            writeConfig(home, true, true, Set.of());

            final HookRegistry registry = new HookRegistry();
            final HookInstallPipeline pipeline = HookInstallPipeline.create(
                    () -> registry, infoMessages::add, warnMessages::add, WeaveRetransform.instrumentation());
            final HookContributor uniform = contributor("verified-uniform-location");
            final HookContributor deferred = contributor("verified-deferred-gl-error-check");

            final List<HookContributor> installed = pipeline.installPhase(
                    List.of(uniform, deferred), HookContributor.Phase.HOST_RESOLVED, host.environment(home, Set.of()));
            try {
                assertEquals(
                        List.of(uniform, deferred),
                        installed,
                        "both hooks must weave without collision; info=" + infoMessages + " warn=" + warnMessages
                                + " error=" + errorMessages + " debug=" + debugMessages);
                assertTrue(
                        infoMessages.stream()
                                .anyMatch(line -> line.contains("TURBOISM_DEFERRED_GL_ERROR_CHECK")
                                        && line.contains("deferred=ACTIVE")
                                        && line.contains("mode=composed")),
                        "expected composed mode activation log, got info=" + infoMessages + " warn=" + warnMessages
                                + " debug=" + debugMessages);
                assertTrue(errorMessages.isEmpty(), "expected no error logs, got: " + errorMessages);
            } finally {
                registry.closeAll(warnMessages::add, infoMessages::add);
            }
        }
    }

    @Test
    void uniformInstallerReusesClassShapesPerClassAcrossMultiMethodOwners() throws Exception {
        try (SyntheticHost host = SyntheticHost.create(tempDir.resolve("uniform-shapes"), true)) {
            final Path home = tempDir.resolve("home-uniform-shapes");
            Files.createDirectories(home);
            writeConfig(home, true, true, Set.of());
            final HookEnvironment env = host.environment(home, Set.of());
            final InstallContext context = env.installContext();

            final long before = SyntheticReferenceShapeTestSupport.fingerprintCountForTests();
            try (VerifiedUniformLocationInstaller installer = new VerifiedUniformLocationInstaller(context)) {
                final long fingerprints = SyntheticReferenceShapeTestSupport.fingerprintCountForTests() - before;
                // 8 distinct classes (shader + 4 lifecycle roles + 3 GL/JOGL dependencies) each inspected once
                // for reference and once for observed bytes (16), plus the 5 transformer constructors.
                // Per-method ReviewedMethodShape.read() previously incurred 30+ fingerprints.
                assertTrue(
                        fingerprints <= 25L,
                        "expected per-class ClassShapes reuse to bound fingerprints <= 25, got " + fingerprints);
            }
        }
    }

    @Test
    void disabledUniformPreferenceRoutesDeferredCheckToStandaloneMode() throws Exception {
        try (SyntheticHost host = SyntheticHost.create(tempDir.resolve("standalone-pref"), true)) {
            final Path home = tempDir.resolve("home-standalone-pref");
            Files.createDirectories(home);
            writeConfig(home, false, true, Set.of());

            final HookRegistry registry = new HookRegistry();
            final HookInstallPipeline pipeline = HookInstallPipeline.create(
                    () -> registry, infoMessages::add, warnMessages::add, WeaveRetransform.instrumentation());
            final HookContributor uniform = contributor("verified-uniform-location");
            final HookContributor deferred = contributor("verified-deferred-gl-error-check");

            final List<HookContributor> installed = pipeline.installPhase(
                    List.of(uniform, deferred), HookContributor.Phase.HOST_RESOLVED, host.environment(home, Set.of()));
            try {
                assertTrue(installed.contains(deferred));
                assertTrue(
                        infoMessages.stream()
                                .anyMatch(line -> line.contains("TURBOISM_DEFERRED_GL_ERROR_CHECK")
                                        && line.contains("deferred=ACTIVE")
                                        && line.contains("mode=standalone")),
                        "expected standalone mode activation log, got info=" + infoMessages + " warn=" + warnMessages
                                + " debug=" + debugMessages);
                assertTrue(errorMessages.isEmpty(), "expected no error logs, got: " + errorMessages);
            } finally {
                registry.closeAll(warnMessages::add, infoMessages::add);
            }
        }
    }

    @Test
    void disabledUniformKillSwitchRoutesDeferredCheckToStandaloneMode() throws Exception {
        try (SyntheticHost host = SyntheticHost.create(tempDir.resolve("standalone-killswitch"), true)) {
            final Path home = tempDir.resolve("home-standalone-killswitch");
            Files.createDirectories(home);
            final Set<String> disabledIds = Set.of(VerifiedUniformLocationInstaller.HOOK_ID);
            writeConfig(home, true, true, disabledIds);

            final HookRegistry registry = new HookRegistry();
            final HookInstallPipeline pipeline = HookInstallPipeline.create(
                    () -> registry, infoMessages::add, warnMessages::add, WeaveRetransform.instrumentation());
            final HookContributor uniform = contributor("verified-uniform-location");
            final HookContributor deferred = contributor("verified-deferred-gl-error-check");

            final List<HookContributor> installed = pipeline.installPhase(
                    List.of(uniform, deferred),
                    HookContributor.Phase.HOST_RESOLVED,
                    host.environment(home, disabledIds));
            try {
                assertEquals(List.of(deferred), installed);
                assertTrue(
                        infoMessages.stream()
                                .anyMatch(line -> line.contains("TURBOISM_DEFERRED_GL_ERROR_CHECK")
                                        && line.contains("deferred=ACTIVE")
                                        && line.contains("mode=standalone")),
                        "expected standalone mode activation log, got: " + infoMessages);
                assertTrue(errorMessages.isEmpty(), "expected no error logs, got: " + errorMessages);
            } finally {
                registry.closeAll(warnMessages::add, infoMessages::add);
            }
        }
    }

    @Test
    void failedUniformBindCausesDeferredCheckToRefuseCleanlyDuringPrepare() throws Exception {
        // Missing bundled jogl/jogl-all.jar lets VerifiedUniformLocationInstaller.admitted() return
        // true (contract matches) while VerifiedUniformLocationInstaller's constructor fails during bind.
        try (SyntheticHost host = SyntheticHost.create(tempDir.resolve("uniform-bind-fails"), false)) {
            final Path home = tempDir.resolve("home-uniform-bind-fails");
            Files.createDirectories(home);
            writeConfig(home, true, true, Set.of());

            final HookRegistry registry = new HookRegistry();
            final HookInstallPipeline pipeline = HookInstallPipeline.create(
                    () -> registry, infoMessages::add, warnMessages::add, WeaveRetransform.instrumentation());
            final HookContributor uniform = contributor("verified-uniform-location");
            final HookContributor deferred = contributor("verified-deferred-gl-error-check");

            final List<HookContributor> installed = pipeline.installPhase(
                    List.of(uniform, deferred), HookContributor.Phase.HOST_RESOLVED, host.environment(home, Set.of()));
            try {
                assertFalse(installed.contains(deferred), "deferred hook must not install when uniform seam is absent");
                assertTrue(
                        warnMessages.stream()
                                .anyMatch(line -> line.contains("TURBOISM_DEFERRED_GL_ERROR_CHECK")
                                        && line.contains("deferred=INACTIVE")
                                        && line.contains("reason=uniform-seam-unavailable")),
                        "expected uniform-seam-unavailable refusal warning, got warn=" + warnMessages + " info="
                                + infoMessages + " debug=" + debugMessages);
                assertFalse(
                        infoMessages.stream().anyMatch(line -> line.contains("deferred=ACTIVE")),
                        "must never log deferred=ACTIVE when prepare refuses: " + infoMessages);
                assertFalse(
                        errorMessages.stream().anyMatch(line -> line.contains("slot occupied")),
                        "must not throw a slot-occupancy collision: " + errorMessages);
            } finally {
                registry.closeAll(warnMessages::add, infoMessages::add);
            }
        }
    }

    @Test
    void unreadyUniformSeamPublishedBeforePrepareRefusesWithUniformSeamNotReady() throws Exception {
        try (SyntheticHost host = SyntheticHost.create(tempDir.resolve("unready-seam"), true)) {
            final Path home = tempDir.resolve("home-unready-seam");
            Files.createDirectories(home);
            writeConfig(home, true, true, Set.of());

            final HookRegistry registry = new HookRegistry();
            final HookInstallPipeline pipeline = HookInstallPipeline.create(
                    () -> registry, infoMessages::add, warnMessages::add, WeaveRetransform.instrumentation());
            final HookContributor publisher = new UnreadySeamPublisher();
            final HookContributor deferred = contributor("verified-deferred-gl-error-check");

            final List<HookContributor> installed = pipeline.installPhase(
                    List.of(publisher, deferred),
                    HookContributor.Phase.HOST_RESOLVED,
                    host.environment(home, Set.of()));
            try {
                assertEquals(List.of(publisher), installed, "only the deferred hook must be refused");
                assertTrue(
                        warnMessages.stream()
                                .anyMatch(line -> line.contains("TURBOISM_DEFERRED_GL_ERROR_CHECK")
                                        && line.contains("deferred=INACTIVE")
                                        && line.contains("reason=uniform-seam-not-ready")),
                        "expected uniform-seam-not-ready refusal warning, got: " + warnMessages);
                assertFalse(
                        infoMessages.stream().anyMatch(line -> line.contains("deferred=ACTIVE")),
                        "must never log deferred=ACTIVE when prepare refuses: " + infoMessages);
                assertFalse(
                        errorMessages.stream().anyMatch(line -> line.contains("slot occupied")),
                        "must not throw a slot-occupancy collision: " + errorMessages);
            } finally {
                registry.closeAll(warnMessages::add, infoMessages::add);
            }
        }
    }

    private static HookContributor contributor(final String key) {
        return DeclarativeHookContributor.of(DeclarativeHooks.byKey(key).orElseThrow());
    }

    private static void writeConfig(
            final Path home,
            final boolean uniformEnabled,
            final boolean mesaGlThreadEnabled,
            final Set<String> disabled)
            throws IOException {
        final Map<String, Boolean> overrides = Map.of(
                OptimizationCatalog.UNIFORM_LOCATION_CACHE.key(), uniformEnabled,
                OptimizationCatalog.MESA_GL_THREAD.key(), mesaGlThreadEnabled);
        final String launcher = OptimizationCatalog.persisted().stream()
                .filter(opt -> opt.access() == Optimization.Access.PERSISTED_LAUNCHER)
                .map(opt -> "\"" + opt.key() + "\":" + overrides.getOrDefault(opt.key(), false))
                .collect(Collectors.joining(","));
        final String root = OptimizationCatalog.persisted().stream()
                .filter(opt -> opt.access() == Optimization.Access.PERSISTED_ROOT)
                .map(opt -> "\"" + opt.key() + "\":" + overrides.getOrDefault(opt.key(), false))
                .collect(Collectors.joining(","));
        final String disabledJson =
                disabled.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
        Files.writeString(
                home.resolve("config.json"),
                "{\"format\":\"turboism.runtime.config\",\"schemaVersion\":1,\"worktreeId\":\"seam-test\","
                        + root + ",\"launcher\":{" + launcher + "},\"hooks\":{\"disabledIds\":[" + disabledJson
                        + "]}}");
    }

    /** Deferred contributor that publishes typed seam handles with {@code deferredReady=0} during prepare. */
    private static final class UnreadySeamPublisher implements HookContributor {

        @Override
        public String id() {
            return "TEST_UNREADY_SEAM_PUBLISHER";
        }

        @Override
        public Phase phase() {
            return Phase.HOST_RESOLVED;
        }

        @Override
        public boolean defersWeave() {
            return true;
        }

        @Override
        public boolean admitted(final HookEnvironment environment) {
            return true;
        }

        @Override
        public AutoCloseable install(final HookEnvironment environment) {
            WeaveDeferral.defer(new DeferredWeave() {
                @Override
                public Instrumentation instrumentation() {
                    return environment.instrumentation();
                }

                @Override
                public List<Class<?>> prepareAndRegister() {
                    publishUnreadySeam();
                    return List.of();
                }

                @Override
                public void finishAfterRetransform() {}

                @Override
                public void weave() {
                    publishUnreadySeam();
                }

                @Override
                public void resetAfterBatchRollback() {}
            });
            return () -> {};
        }

        private static void publishUnreadySeam() {
            final var properties = System.getProperties();
            properties.put(
                    UniformLocationHookBridge.BEGIN_PROPERTY,
                    MethodHandles.empty(MethodType.methodType(long.class, Object.class)));
            properties.put(
                    UniformLocationHookBridge.END_PROPERTY,
                    MethodHandles.empty(MethodType.methodType(void.class, long.class)));
            properties.put(
                    UniformLocationHookBridge.ERROR_PROPERTY,
                    MethodHandles.empty(MethodType.methodType(void.class, Object.class, int.class)));
            properties.put(
                    UniformLocationHookBridge.DEFER_QUERY_PROPERTY,
                    MethodHandles.empty(MethodType.methodType(int.class, Object.class, String.class, boolean.class)));
            properties.put(
                    UniformLocationHookBridge.DEFER_REPORT_PROPERTY,
                    MethodHandles.empty(MethodType.methodType(Object.class)));
            properties.put(UniformLocationHookBridge.STATS_PROPERTY, (Supplier<Map<String, Long>>)
                    () -> Map.of("active", 1L, "deferredReady", 0L, "mutationCoverage", 1L));
        }
    }

    /** Self-contained synthetic Cubism + JOGL host fixture that exercises real installers and bridges. */
    private static final class SyntheticHost implements AutoCloseable {

        private final Path cubismJar;
        private final URLClassLoader loader;
        private final Class<?>[] loadedClasses;
        private final List<ClassFileTransformer> active = Collections.synchronizedList(new ArrayList<>());
        private final Instrumentation instrumentation;

        private SyntheticHost(final Path cubismJar, final URLClassLoader loader, final Class<?>[] loadedClasses) {
            this.cubismJar = cubismJar;
            this.loader = loader;
            this.loadedClasses = loadedClasses;
            this.instrumentation = (Instrumentation) Proxy.newProxyInstance(
                    SyntheticHost.class.getClassLoader(),
                    new Class<?>[] {Instrumentation.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isRetransformClassesSupported", "isModifiableClass" -> true;
                        case "getAllLoadedClasses" -> loadedClasses.clone();
                        case "addTransformer" -> {
                            active.add((ClassFileTransformer) args[0]);
                            yield null;
                        }
                        case "removeTransformer" -> active.remove(args[0]);
                        case "retransformClasses" -> {
                            for (final Class<?> type : (Class<?>[]) args[0]) {
                                final String internal = type.getName().replace('.', '/');
                                byte[] bytes;
                                try (InputStream in = type.getResourceAsStream("/" + internal + ".class")) {
                                    assertNotNull(in, "missing class bytes for " + internal);
                                    bytes = in.readAllBytes();
                                }
                                for (final ClassFileTransformer transformer : List.copyOf(active)) {
                                    final byte[] next = transformer.transform(
                                            type.getModule(),
                                            type.getClassLoader(),
                                            internal,
                                            type,
                                            type.getProtectionDomain(),
                                            bytes);
                                    if (next != null) {
                                        bytes = next;
                                    }
                                }
                            }
                            yield null;
                        }
                        case "toString" -> "SyntheticHostInstrumentation";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        static SyntheticHost create(final Path root, final boolean placeBundledJoglAtExpectedPath) throws Exception {
            Files.createDirectories(root);
            final Path cubismJar = root.resolve("Live2D_Cubism.jar");
            final Path joglJar = placeBundledJoglAtExpectedPath
                    ? root.resolve("jogl").resolve("jogl-all.jar")
                    : root.resolve("other-jogl.jar");
            Files.createDirectories(joglJar.getParent());
            writeJoglJar(root.resolve("src-jogl"), root.resolve("classes-jogl"), joglJar);
            writeCubismJar(root.resolve("src-cubism"), root.resolve("classes-cubism"), joglJar, cubismJar);
            final URLClassLoader loader = new URLClassLoader(
                    new URL[] {cubismJar.toUri().toURL(), joglJar.toUri().toURL()},
                    ClassLoader.getPlatformClassLoader());
            final Class<?>[] loaded = new Class<?>[] {
                loader.loadClass(UniformLocationCallSiteTransformer.OWNER.replace('/', '.')),
                loader.loadClass(DeferredGlErrorCheckTarget.ERROR_OWNER.replace('/', '.')),
                loader.loadClass(DeferredGlErrorCheckTarget.FRAME_OWNER.replace('/', '.')),
                loader.loadClass("jogamp.opengl.gl4.GL4bcImpl"),
                loader.loadClass("jogamp.opengl.es3.GLES3Impl")
            };
            return new SyntheticHost(cubismJar, loader, loaded);
        }

        HookEnvironment environment(final Path home, final Set<String> disabledHookIds) throws ClassNotFoundException {
            final RuntimeStartupConfig startupPolicy =
                    new RuntimeStartupConfig(false, false, false, false, false, false, false, disabledHookIds);
            final Class<?> hostClass = loader.loadClass(DeferredGlErrorCheckTarget.FRAME_OWNER.replace('/', '.'));
            return HookEnvironment.builder()
                    .options(AgentOptions.parse("home=" + home, home))
                    .host(new HostClassLocator.LocatedHost(hostClass, loader, cubismJar))
                    .profile("5.3.03")
                    .fullRuntimeAdmission(true)
                    .startupPolicy(startupPolicy)
                    .instrumentation(instrumentation)
                    .build();
        }

        @Override
        public void close() throws IOException {
            loader.close();
        }

        private static void writeJoglJar(final Path srcDir, final Path outDir, final Path jarPath) throws IOException {
            final Map<String, String> sources = new LinkedHashMap<>();
            sources.put(
                    "com/jogamp/opengl/GL",
                    "package com.jogamp.opengl; public interface GL { int glGetError(); GLContext getContext(); }");
            sources.put(
                    "com/jogamp/opengl/GL3",
                    "package com.jogamp.opengl; public interface GL3 extends GL { int glGetUniformLocation(int p, String n); }");
            sources.put(
                    "com/jogamp/opengl/GLContext",
                    "package com.jogamp.opengl; public class GLContext { "
                            + "public static GLContext getCurrent() { return null; } "
                            + "public long getHandle() { return 1L; } "
                            + "public boolean isShared() { return false; } "
                            + "public boolean isCreated() { return false; } }");
            sources.put(
                    "com/jogamp/opengl/GLException",
                    "package com.jogamp.opengl; public class GLException extends RuntimeException { "
                            + "public GLException(String m) { super(m); } }");
            sources.put(
                    "jogamp/opengl/gl4/GL4bcImpl",
                    "package jogamp.opengl.gl4; import com.jogamp.opengl.*; import java.nio.Buffer; "
                            + "public class GL4bcImpl implements GL3 { "
                            + "public GLContext getContext() { return null; } "
                            + "public int glGetError() { return 0; } "
                            + "public int glGetUniformLocation(int p, String n) { return 0; } "
                            + "public void glLinkProgram(int p) {} "
                            + "public void glDeleteProgram(int p) {} "
                            + "public void glProgramBinary(int p, int f, Buffer b, int l) {} "
                            + "public void glLinkProgramARB(long p) {} "
                            + "public void glDeleteObjectARB(long p) {} }");
            sources.put(
                    "jogamp/opengl/es3/GLES3Impl",
                    "package jogamp.opengl.es3; import java.nio.Buffer; "
                            + "public class GLES3Impl { "
                            + "public void glLinkProgram(int p) {} "
                            + "public void glDeleteProgram(int p) {} "
                            + "public void glProgramBinary(int p, int f, Buffer b, int l) {} }");
            compileAndJar(srcDir, outDir, null, jarPath, sources);
        }

        private static void writeCubismJar(final Path srcDir, final Path outDir, final Path joglJar, final Path jarPath)
                throws IOException {
            final Map<String, String> sources = new LinkedHashMap<>();
            sources.put("com/live2d/cubism/CEAppCtrl", emptyClassSource("com/live2d/cubism/CEAppCtrl"));
            sources.put(
                    "com/live2d/cubism/h",
                    classSource(
                            "com/live2d/cubism/h",
                            "public static final String A = \"Cubism Editor\"; "
                                    + "public static final String B = \"5.3.03\"; "
                                    + "public static final String C = \"2026/01/01\"; "
                                    + "public static final int D = 503030000;"));
            final Set<String> stubInternalNames = new LinkedHashSet<>();
            collectReferencedHostTypes(DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR, stubInternalNames);
            collectReferencedHostTypes(UniformLocationCallSiteTransformer.DESCRIPTOR, stubInternalNames);
            stubInternalNames.add("com/live2d/graphics3d/material/GMaterial");
            stubInternalNames.add("com/live2d/graphics3d/type/GMatrix44");
            for (final String stub : stubInternalNames) {
                sources.putIfAbsent(stub, emptyClassSource(stub));
            }
            sources.put(
                    UniformLocationCallSiteTransformer.OWNER,
                    classSource(
                            UniformLocationCallSiteTransformer.OWNER,
                            "public void "
                                    + UniformLocationCallSiteTransformer.METHOD
                                    + "("
                                    + javaParamList(UniformLocationCallSiteTransformer.DESCRIPTOR)
                                    + ") { com.jogamp.opengl.GL3 gl = null; gl.glGetUniformLocation(1, \"u_matrix\"); }"));
            sources.put(
                    DeferredGlErrorCheckTarget.ERROR_OWNER,
                    classSource(
                            DeferredGlErrorCheckTarget.ERROR_OWNER,
                            "public int "
                                    + DeferredGlErrorCheckTarget.ERROR_METHOD
                                    + "(com.jogamp.opengl.GL gl, String label, boolean flag) { return gl.glGetError(); }"));
            sources.put(
                    DeferredGlErrorCheckTarget.FRAME_OWNER,
                    classSource(
                            DeferredGlErrorCheckTarget.FRAME_OWNER,
                            "public void "
                                    + DeferredGlErrorCheckTarget.FRAME_METHOD
                                    + "("
                                    + javaParamList(DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR)
                                    + ") {}"));
            final String glOwnerInternal = UniformLocationTarget.GL_OWNER.replace('.', '/');
            sources.put(
                    glOwnerInternal,
                    classSource(
                            glOwnerInternal,
                            "public com.jogamp.opengl.GL3 "
                                    + UniformLocationTarget.GL_ACCESSOR
                                    + "() { return null; }"));
            final String logOwnerInternal = OptimizationCommonHostNames.LOG_CLASS.replace('.', '/');
            final String logSimple = simpleName(logOwnerInternal);
            sources.put(
                    logOwnerInternal,
                    classSource(
                            logOwnerInternal,
                            "public static "
                                    + logSimple
                                    + " "
                                    + OptimizationCommonHostNames.LOG_FIELD_A2
                                    + " = new "
                                    + logSimple
                                    + "(); "
                                    + "public static void "
                                    + OptimizationCommonHostNames.LOOKUP_MEMBER_B
                                    + "("
                                    + logSimple
                                    + " a, Object b, boolean c, String d, int e, Object f) {}"));
            compileAndJar(srcDir, outDir, joglJar, jarPath, sources);
        }

        private static void compileAndJar(
                final Path srcDir,
                final Path outDir,
                final Path classpathJar,
                final Path jarPath,
                final Map<String, String> sources)
                throws IOException {
            Files.createDirectories(srcDir);
            Files.createDirectories(outDir);
            final List<String> args = new ArrayList<>();
            args.add("--release");
            args.add("17");
            if (classpathJar != null) {
                args.add("-cp");
                args.add(classpathJar.toString());
            }
            args.add("-d");
            args.add(outDir.toString());
            for (final var entry : sources.entrySet()) {
                final Path file = srcDir.resolve(entry.getKey() + ".java");
                Files.createDirectories(file.getParent());
                Files.writeString(file, entry.getValue());
                args.add(file.toString());
            }
            final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            assertNotNull(compiler, "system JavaCompiler required for synthetic host fixture");
            assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)), "javac failed for " + jarPath);
            try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath));
                    var stream = Files.walk(outDir)) {
                final List<Path> classFiles = stream.filter(p -> p.toString().endsWith(".class"))
                        .sorted(Comparator.comparing(Path::toString))
                        .toList();
                for (final Path classFile : classFiles) {
                    final String entryName =
                            outDir.relativize(classFile).toString().replace('\\', '/');
                    out.putNextEntry(new JarEntry(entryName));
                    out.write(Files.readAllBytes(classFile));
                    out.closeEntry();
                }
            }
        }

        private static String emptyClassSource(final String internalName) {
            return classSource(internalName, "");
        }

        private static String classSource(final String internalName, final String body) {
            final int slash = internalName.lastIndexOf('/');
            final String pkg =
                    slash > 0 ? "package " + internalName.substring(0, slash).replace('/', '.') + "; " : "";
            return pkg + "public class " + simpleName(internalName) + " { " + body + " }";
        }

        private static String simpleName(final String internalName) {
            final int slash = internalName.lastIndexOf('/');
            return slash >= 0 ? internalName.substring(slash + 1) : internalName;
        }

        private static void collectReferencedHostTypes(final String descriptor, final Set<String> out) {
            for (final String type : parseParamDescriptors(descriptor)) {
                String stripped = type;
                while (stripped.startsWith("[")) {
                    stripped = stripped.substring(1);
                }
                if (stripped.startsWith("L") && stripped.endsWith(";")) {
                    final String internal = stripped.substring(1, stripped.length() - 1);
                    if (!internal.startsWith("java/") && !internal.startsWith("com/jogamp/")) {
                        out.add(internal);
                    }
                }
            }
        }

        private static String javaParamList(final String descriptor) {
            final List<String> params = parseParamDescriptors(descriptor);
            final StringBuilder sb = new StringBuilder();
            for (int i = 0; i < params.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(descriptorToJavaType(params.get(i))).append(" p").append(i);
            }
            return sb.toString();
        }

        private static List<String> parseParamDescriptors(final String descriptor) {
            final List<String> result = new ArrayList<>();
            int i = descriptor.indexOf('(') + 1;
            final int end = descriptor.indexOf(')');
            while (i < end) {
                final int start = i;
                while (descriptor.charAt(i) == '[') {
                    i++;
                }
                if (descriptor.charAt(i) == 'L') {
                    i = descriptor.indexOf(';', i) + 1;
                } else {
                    i++;
                }
                result.add(descriptor.substring(start, i));
            }
            return result;
        }

        private static String descriptorToJavaType(final String desc) {
            int dims = 0;
            while (desc.charAt(dims) == '[') {
                dims++;
            }
            final String base =
                    switch (desc.charAt(dims)) {
                        case 'Z' -> "boolean";
                        case 'B' -> "byte";
                        case 'C' -> "char";
                        case 'S' -> "short";
                        case 'I' -> "int";
                        case 'J' -> "long";
                        case 'F' -> "float";
                        case 'D' -> "double";
                        case 'L' -> desc.substring(dims + 1, desc.length() - 1).replace('/', '.');
                        default -> throw new IllegalArgumentException("unsupported descriptor: " + desc);
                    };
            return base + "[]".repeat(dims);
        }
    }
}
