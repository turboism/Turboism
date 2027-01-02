package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.bytecode.externalapp.ExternalAppCallbackMethodTransformer;
import dev.turboism.adapter.cubism.externalapp.ExternalAppCallbackBridge;
import dev.turboism.adapter.cubism.externalapp.ExternalAppCallbackHookTarget;
import dev.turboism.bootstrap.contributor.lifecycle.ExternalAppCallbackHookContributor;
import dev.turboism.bootstrap.installer.lifecycle.VerifiedExternalAppCallbackHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests {@link VerifiedExternalAppCallbackHookInstaller},
 * {@link ExternalAppCallbackHookContributor}, synthetic {@code SET_CALLBACK} overwrite weaving,
 * and static verification across all 21 reviewed Cubism Editor releases (5.0.00–5.3.05).
 */
final class VerifiedExternalAppCallbackHookInstallerTest {

    @Test
    void wovenSetCallbackPreservesSingleProxyAcrossOverwritesNullsAndRestoresOnClose(@TempDir final Path tempDir)
            throws Exception {
        final ExternalAppCallbackHookTarget target =
                ExternalAppCallbackHookTarget.forReviewedVersion("5.3.05").orElseThrow();
        final Map<String, byte[]> rawClasses = compileSyntheticWebSocketHost(tempDir, target);
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final SyntheticHostClassLoader loader =
                new SyntheticHostClassLoader(getClass().getClassLoader(), rawClasses, instrumentation);

        try (VerifiedExternalAppCallbackHookInstaller installer =
                new VerifiedExternalAppCallbackHookInstaller(instrumentation.proxy(), null, loader, target, null)) {
            installer.install();
            assertEquals(1, instrumentation.activeTransformers.size());

            final Class<?> serverClass = loader.loadClass(target.serverOwner().replace('/', '.'));
            final Class<?> fn0Class = loader.loadClass("kotlin.jvm.functions.Function0");
            assertEquals(1, installer.matches(), "target server class must be woven");

            final Object server = serverClass.getDeclaredConstructor().newInstance();
            final Method setCallback = serverClass.getMethod(target.setCallbackMethod(), fn0Class);
            final Method fireCallback = serverClass.getMethod("fireCallback");
            final Field callbackField = serverClass.getDeclaredField(target.callbackField());
            callbackField.setAccessible(true);

            final AtomicInteger cb0Calls = new AtomicInteger();
            final AtomicInteger cb1Calls = new AtomicInteger();
            final AtomicInteger cb2Calls = new AtomicInteger();
            final AtomicInteger cb3Calls = new AtomicInteger();
            final Object cb0 = newFunction0Proxy(loader, fn0Class, cb0Calls);
            final Object cb1 = newFunction0Proxy(loader, fn0Class, cb1Calls);
            final Object cb2 = newFunction0Proxy(loader, fn0Class, cb2Calls);
            final Object cb3 = newFunction0Proxy(loader, fn0Class, cb3Calls);

            // Before any interceptor is registered, woven SET_CALLBACK passes through untouched.
            setCallback.invoke(server, cb0);
            assertSame(cb0, callbackField.get(server));

            // Install single-proxy interceptor matching RuntimeExternalAppLinkService semantics.
            final AtomicInteger turboismEvents = new AtomicInteger();
            final AtomicReference<Object> chainedHostCallback = new AtomicReference<>(cb0);
            final Method fn0Invoke = fn0Class.getMethod("invoke");
            final Object turboismProxy = Proxy.newProxyInstance(loader, new Class<?>[] {fn0Class}, (p, m, a) -> {
                if ("invoke".equals(m.getName())) {
                    final Object delegate = chainedHostCallback.get();
                    try {
                        if (delegate != null) {
                            fn0Invoke.invoke(delegate);
                        }
                    } finally {
                        turboismEvents.incrementAndGet();
                    }
                    return null;
                }
                return null;
            });
            final ExternalAppCallbackBridge.Interceptor interceptor = (instance, incoming) -> {
                if (instance != server || incoming == turboismProxy) {
                    return incoming;
                }
                chainedHostCallback.set(incoming);
                return turboismProxy;
            };
            ExternalAppCallbackBridge.register(interceptor);
            try {
                setCallback.invoke(server, turboismProxy);
                assertSame(turboismProxy, callbackField.get(server));

                // Firing calls initial cb0 and emits Turboism notification.
                fireCallback.invoke(server);
                assertEquals(1, cb0Calls.get());
                assertEquals(1, turboismEvents.get());

                // Host overwrites callback with cb1 (e.g. CExternalAppSettingDialog re-opened).
                setCallback.invoke(server, cb1);
                assertSame(turboismProxy, callbackField.get(server), "must keep single Turboism proxy without nesting");
                fireCallback.invoke(server);
                assertEquals(1, cb0Calls.get(), "replaced cb0 must not be invoked again");
                assertEquals(1, cb1Calls.get(), "new host callback cb1 must be invoked");
                assertEquals(2, turboismEvents.get(), "Turboism callback must still fire after host overwrite");

                // Host overwrites callback with cb2.
                setCallback.invoke(server, cb2);
                assertSame(turboismProxy, callbackField.get(server));
                fireCallback.invoke(server);
                assertEquals(1, cb1Calls.get());
                assertEquals(1, cb2Calls.get());
                assertEquals(3, turboismEvents.get());

                // Host clears callback with null (e.g. dialog closed).
                setCallback.invoke(server, new Object[] {null});
                assertSame(turboismProxy, callbackField.get(server), "null overwrite must preserve Turboism proxy");
                fireCallback.invoke(server);
                assertEquals(1, cb2Calls.get(), "cleared cb2 must not be invoked");
                assertEquals(4, turboismEvents.get(), "Turboism callback must still fire after null overwrite");

                // Host re-registers cb3.
                setCallback.invoke(server, cb3);
                assertSame(turboismProxy, callbackField.get(server));
                fireCallback.invoke(server);
                assertEquals(1, cb3Calls.get());
                assertEquals(5, turboismEvents.get());

                // Passing Turboism's own proxy back into SET_CALLBACK must be a safe no-op (no recursion).
                setCallback.invoke(server, turboismProxy);
                assertSame(turboismProxy, callbackField.get(server));
                fireCallback.invoke(server);
                assertEquals(2, cb3Calls.get());
                assertEquals(6, turboismEvents.get());
            } finally {
                ExternalAppCallbackBridge.unregister(interceptor);
            }

            // Restoration after unregister passes through directly to store cb3.
            setCallback.invoke(server, chainedHostCallback.get());
            assertSame(cb3, callbackField.get(server), "restoration must store the latest host callback");
            fireCallback.invoke(server);
            assertEquals(3, cb3Calls.get());
            assertEquals(6, turboismEvents.get(), "no Turboism callback should fire after restoration");

            // Subsequent host SET_CALLBACK(null) passes through directly after unregister.
            setCallback.invoke(server, new Object[] {null});
            assertNull(callbackField.get(server));
        }
        assertTrue(instrumentation.activeTransformers.isEmpty());
    }

    @Test
    void installRetransformsLoadedServerClassAndCloseRestoresOriginalBytecode(@TempDir final Path tempDir)
            throws Exception {
        final ExternalAppCallbackHookTarget target =
                ExternalAppCallbackHookTarget.forReviewedVersion("5.3.05").orElseThrow();
        final Map<String, byte[]> rawClasses = compileSyntheticWebSocketHost(tempDir, target);

        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final SyntheticHostClassLoader preloadedLoader =
                new SyntheticHostClassLoader(getClass().getClassLoader(), rawClasses, null);
        final Class<?> preloadedServer =
                preloadedLoader.loadClass(target.serverOwner().replace('/', '.'));
        instrumentation.loadedClasses = new Class<?>[] {preloadedServer};
        instrumentation.rawBytesByClass = Map.of(preloadedServer, rawClasses.get(target.serverOwner()));

        final VerifiedExternalAppCallbackHookInstaller installer = new VerifiedExternalAppCallbackHookInstaller(
                instrumentation.proxy(), null, preloadedLoader, target, null);
        installer.install();

        assertEquals(1, instrumentation.activeTransformers.size());
        assertEquals(1, instrumentation.retransformBatches.size());
        assertEquals(List.of(preloadedServer), instrumentation.retransformBatches.get(0));
        final byte[] woven = instrumentation.lastTransformedBytes.get(preloadedServer);
        assertNotNull(woven);
        assertFalse(Arrays.equals(rawClasses.get(target.serverOwner()), woven));

        installer.close();

        assertTrue(instrumentation.activeTransformers.isEmpty());
        assertEquals(2, instrumentation.retransformBatches.size());
        assertTrue(Arrays.equals(
                rawClasses.get(target.serverOwner()), instrumentation.lastTransformedBytes.get(preloadedServer)));
    }

    @Test
    void contributorEnforcesHostResolvedPhaseExactAdmissionAndKillSwitch(@TempDir final Path tempDir) throws Exception {
        final ExternalAppCallbackHookContributor contributor = new ExternalAppCallbackHookContributor();
        assertEquals(HookContributor.Phase.HOST_RESOLVED, contributor.phase());
        assertEquals(ExternalAppCallbackHookTarget.HOOK_ID, contributor.policyId());
        assertFalse(contributor.requiredInSafeMode());

        final Path unreviewedJar = Files.writeString(tempDir.resolve("unreviewed.jar"), "not-a-reviewed-jar");
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final HookEnvironment unreviewedEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .fullRuntimeAdmission(true)
                .profile("5.3.05")
                .host(new HostClassLocator.LocatedHost(Object.class, getClass().getClassLoader(), unreviewedJar))
                .build();
        assertFalse(contributor.admitted(unreviewedEnv), "unreviewed host artifact must fail closed");
        assertThrows(
                IllegalArgumentException.class,
                () -> new VerifiedExternalAppCallbackHookInstaller(
                        instrumentation.proxy(), unreviewedJar, getClass().getClassLoader(), null));

        final RuntimeStartupConfig disabledPolicy = new RuntimeStartupConfig(
                false, false, false, false, false, false, false, Set.of(ExternalAppCallbackHookTarget.HOOK_ID));
        final HookEnvironment disabledEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .startupPolicy(disabledPolicy)
                .build();
        final String disabledRefusal = NativeOptimizationPolicy.startupPolicyRefusal(contributor, disabledEnv);
        assertNotNull(disabledRefusal, "hooks.disabledIds must refuse ExternalAppCallbackHookContributor");
        assertTrue(disabledRefusal.contains(ExternalAppCallbackHookTarget.HOOK_ID), disabledRefusal);

        final HookEnvironment safeModeEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .safeMode(true)
                .build();
        assertNotNull(
                NativeOptimizationPolicy.startupPolicyRefusal(contributor, safeModeEnv),
                "safe mode must refuse ExternalAppCallbackHookContributor");
    }

    @Test
    @ReviewedCubismArtifactTest
    void staticVerificationSkips50xAndVerifiesSetCallbackWeavingAcrossAll21ReviewedReleases() throws Exception {
        final Path refRoot = ReviewedCubismArtifactTestPaths.root();
        Assumptions.assumeTrue(Files.isDirectory(refRoot), () -> "Cubism reference root not present: " + refRoot);

        final ExternalAppCallbackHookContributor contributor = new ExternalAppCallbackHookContributor();
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        int skipped50x = 0;
        int verified51Plus = 0;

        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final Path jarPath = ReviewedCubismArtifactTestPaths.jar(refRoot, version);
            Assumptions.assumeTrue(jarPath != null, () -> "Missing jar for " + version + " under " + refRoot);

            final HookEnvironment exactEnv = HookEnvironment.builder()
                    .instrumentation(instrumentation.proxy())
                    .fullRuntimeAdmission(true)
                    .profile(version)
                    .host(new HostClassLocator.LocatedHost(
                            Object.class, getClass().getClassLoader(), jarPath))
                    .build();

            final Optional<ExternalAppCallbackHookTarget> maybeTarget = ExternalAppCallbackHookTarget.of(artifact);
            if (version.startsWith("5.0.")) {
                assertTrue(maybeTarget.isEmpty(), "5.0.x must not have an external-app callback target: " + version);
                assertFalse(contributor.admitted(exactEnv), "5.0.x must not be admitted: " + version);
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new VerifiedExternalAppCallbackHookInstaller(
                                instrumentation.proxy(), jarPath, getClass().getClassLoader(), null));
                skipped50x++;
                continue;
            }

            assertTrue(maybeTarget.isPresent(), "5.1.00+ must resolve external-app callback target: " + version);
            assertTrue(contributor.admitted(exactEnv), "exact reviewed 5.1.00+ release must be admitted: " + version);
            final ExternalAppCallbackHookTarget target = maybeTarget.orElseThrow();

            try (URLClassLoader loader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()},
                            VerifiedExternalAppCallbackHookInstallerTest.class.getClassLoader());
                    JarFile jarFile = new JarFile(jarPath.toFile())) {
                final ExternalAppCallbackMethodTransformer transformer =
                        new ExternalAppCallbackMethodTransformer(target, loader, null);
                final JarEntry entry = jarFile.getJarEntry(target.serverOwner() + ".class");
                assertNotNull(entry, "Missing server class " + target.serverOwner() + " in " + version);
                final byte[] originalBytes;
                try (InputStream in = jarFile.getInputStream(entry)) {
                    originalBytes = in.readAllBytes();
                }
                final byte[] wovenBytes =
                        transformer.transform(null, loader, target.serverOwner(), null, null, originalBytes);
                assertNotNull(wovenBytes, "Transformer refused " + target.serverOwner() + " in " + version);
                assertFalse(
                        Arrays.equals(originalBytes, wovenBytes),
                        "Woven bytecode must differ from original for " + target.serverOwner() + " in " + version);
                assertEquals(1, transformer.matches(), "expected 1 woven class for " + version);
            }
            verified51Plus++;
        }

        assertEquals(7, skipped50x, "expected all 7 Cubism 5.0.00-5.0.06 releases to be safely skipped");
        assertEquals(
                ReviewedHostArtifacts.all().size() - 7,
                verified51Plus,
                "expected all remaining reviewed 5.1.00+ releases to be verified");
    }

    private static Object newFunction0Proxy(
            final ClassLoader loader, final Class<?> fn0Class, final AtomicInteger counter) {
        return Proxy.newProxyInstance(loader, new Class<?>[] {fn0Class}, (proxy, method, args) -> {
            if ("invoke".equals(method.getName())) {
                counter.incrementAndGet();
                return null;
            }
            if ("toString".equals(method.getName())) {
                return "SyntheticFunction0#" + System.identityHashCode(proxy);
            }
            if ("hashCode".equals(method.getName())) {
                return System.identityHashCode(proxy);
            }
            if ("equals".equals(method.getName())) {
                return proxy == args[0];
            }
            return null;
        });
    }

    private static Map<String, byte[]> compileSyntheticWebSocketHost(
            final Path tempDir, final ExternalAppCallbackHookTarget target) throws Exception {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK JavaCompiler must be available");
        final Path srcDir = tempDir.resolve("src");
        final Path outDir = tempDir.resolve("out");
        Files.createDirectories(outDir);

        final int lastSlash = target.serverOwner().lastIndexOf('/');
        final String serverPkg = target.serverOwner().substring(0, lastSlash).replace('/', '.');
        final String serverSimple = target.serverOwner().substring(lastSlash + 1);

        final Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "kotlin/jvm/functions/Function0",
                "package kotlin.jvm.functions;\n" + "public interface Function0<R> {\n" + "    R invoke();\n" + "}\n");
        sources.put(
                "synthetic/extapp/Companion",
                "package synthetic.extapp;\n"
                        + "public final class Companion {\n"
                        + "    public static boolean remote;\n"
                        + "    public void setRemoteConnect(boolean v) { remote = v; }\n"
                        + "}\n");
        sources.put(
                "synthetic/extapp/Session",
                "package synthetic.extapp;\n"
                        + "public final class Session {\n"
                        + "    public String getId() { return \"\"; }\n"
                        + "    public String getName() { return \"\"; }\n"
                        + "    public String getToken() { return \"\"; }\n"
                        + "    public boolean isAuthorized() { return false; }\n"
                        + "    public boolean isConnected() { return false; }\n"
                        + "}\n");
        sources.put(
                "synthetic/extapp/AuthEntry",
                "package synthetic.extapp;\n"
                        + "public final class AuthEntry {\n"
                        + "    public long getAccessTime() { return 0L; }\n"
                        + "    public boolean isAuthorized() { return false; }\n"
                        + "    public boolean isUnauthorized() { return false; }\n"
                        + "    public String getOrigin() { return \"\"; }\n"
                        + "}\n");
        sources.put(
                "synthetic/extapp/AuthData",
                "package synthetic.extapp;\n"
                        + "import java.util.Map;\n"
                        + "public final class AuthData {\n"
                        + "    public Map<String, AuthEntry> getApps() { return Map.of(); }\n"
                        + "}\n");
        sources.put(
                "synthetic/extapp/AuthManager",
                "package synthetic.extapp;\n"
                        + "public final class AuthManager {\n"
                        + "    public static final AuthManager INSTANCE = new AuthManager();\n"
                        + "    public boolean isExist(String t) { return false; }\n"
                        + "    public boolean getAuth(String t, String o) { return false; }\n"
                        + "    public void setAuth(String t, String o, boolean a) {}\n"
                        + "    public void save() {}\n"
                        + "    public void load() {}\n"
                        + "    public void clear() {}\n"
                        + "    public void clearOldData() {}\n"
                        + "    public void reset() {}\n"
                        + "    public AuthData getData() { return new AuthData(); }\n"
                        + "}\n");
        sources.put(
                target.serverOwner(),
                "package " + serverPkg + ";\n"
                        + "import java.util.List;\n"
                        + "import kotlin.jvm.functions.Function0;\n"
                        + "import synthetic.extapp.Companion;\n"
                        + "import synthetic.extapp.Session;\n"
                        + "public final class " + serverSimple + " {\n"
                        + "    public static final Companion COMPANION = new Companion();\n"
                        + "    private Function0<?> " + target.callbackField() + ";\n"
                        + "    public boolean connected = true;\n"
                        + "    public int port = 22033;\n"
                        + "    public final void " + target.setCallbackMethod() + "(Function0<?> cb) {\n"
                        + "        this." + target.callbackField() + " = cb;\n"
                        + "    }\n"
                        + "    public void fireCallback() {\n"
                        + "        if (this." + target.callbackField() + " != null) {\n"
                        + "            this." + target.callbackField() + ".invoke();\n"
                        + "        }\n"
                        + "    }\n"
                        + "    public void start() { connected = true; }\n"
                        + "    public boolean isConnected() { return connected; }\n"
                        + "    public int getPort() { return port; }\n"
                        + "    public void setPort(int p) { port = p; }\n"
                        + "    public List<Session> getSessions() { return List.of(); }\n"
                        + "    public static boolean isRemoteConnect() { return Companion.remote; }\n"
                        + "}\n");
        sources.put(
                "synthetic/extapp/Manager",
                "package synthetic.extapp;\n"
                        + "import " + serverPkg + "." + serverSimple + ";\n"
                        + "public final class Manager {\n"
                        + "    public static final Manager INSTANCE = new Manager();\n"
                        + "    private final " + serverSimple + " server = new " + serverSimple + "();\n"
                        + "    public " + serverSimple + " getInstance() { return server; }\n"
                        + "    public void stop() { server.connected = false; }\n"
                        + "}\n");

        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.toString());
        for (final Map.Entry<String, String> entry : sources.entrySet()) {
            final Path sourceFile = srcDir.resolve(entry.getKey() + ".java");
            Files.createDirectories(sourceFile.getParent());
            Files.writeString(sourceFile, entry.getValue(), StandardCharsets.UTF_8);
            args.add(sourceFile.toString());
        }
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)), "synthetic host compile failed");

        final Map<String, byte[]> compiled = new LinkedHashMap<>();
        for (final String internalName : sources.keySet()) {
            compiled.put(internalName, Files.readAllBytes(outDir.resolve(internalName + ".class")));
        }
        return compiled;
    }

    /** Synthetic host class loader that applies registered transformers on class load. */
    private static final class SyntheticHostClassLoader extends ClassLoader {
        private final Map<String, byte[]> rawClasses;
        private final RecordingInstrumentation instrumentation;

        private SyntheticHostClassLoader(
                final ClassLoader parent,
                final Map<String, byte[]> rawClasses,
                final RecordingInstrumentation instrumentation) {
            super(parent);
            this.rawClasses = rawClasses;
            this.instrumentation = instrumentation;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            if (rawClasses.containsKey(internal)) {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null) {
                        loaded = findClass(name);
                    }
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
            }
            return super.loadClass(name, resolve);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final byte[] raw = rawClasses.get(internal);
            if (raw == null) {
                return super.findClass(name);
            }
            byte[] current = raw;
            if (instrumentation != null) {
                for (final ClassFileTransformer transformer : instrumentation.activeTransformers) {
                    try {
                        final byte[] next = transformer.transform(null, this, internal, null, null, current);
                        if (next != null) {
                            current = next;
                        }
                    } catch (final Exception failure) {
                        throw new ClassNotFoundException(name, failure);
                    }
                }
            }
            return defineClass(name, current, 0, current.length);
        }
    }

    /** Minimal fake {@link Instrumentation} capturing transformer registration and retransform calls. */
    private static final class RecordingInstrumentation implements InvocationHandler {
        private final List<ClassFileTransformer> activeTransformers = new ArrayList<>();
        private final List<List<Class<?>>> retransformBatches = new ArrayList<>();
        private final Map<Class<?>, byte[]> lastTransformedBytes = new LinkedHashMap<>();
        private Class<?>[] loadedClasses = new Class<?>[0];
        private Map<Class<?>, byte[]> rawBytesByClass = Map.of();
        private final Instrumentation proxyInstance;

        private RecordingInstrumentation() {
            this.proxyInstance = (Instrumentation) Proxy.newProxyInstance(
                    Instrumentation.class.getClassLoader(), new Class<?>[] {Instrumentation.class}, this);
        }

        Instrumentation proxy() {
            return proxyInstance;
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] args) throws Throwable {
            return switch (method.getName()) {
                case "isRetransformClassesSupported" -> true;
                case "isModifiableClass" -> true;
                case "getAllLoadedClasses" -> loadedClasses.clone();
                case "addTransformer" -> {
                    activeTransformers.add((ClassFileTransformer) args[0]);
                    yield null;
                }
                case "removeTransformer" -> activeTransformers.remove((ClassFileTransformer) args[0]);
                case "retransformClasses" -> {
                    final Class<?>[] classes = (Class<?>[]) args[0];
                    retransformBatches.add(List.of(classes));
                    for (final Class<?> type : classes) {
                        final byte[] original = rawBytesByClass.get(type);
                        if (original != null) {
                            byte[] current = original;
                            final String internal = type.getName().replace('.', '/');
                            for (final ClassFileTransformer transformer : activeTransformers) {
                                final byte[] next = transformer.transform(
                                        null, type.getClassLoader(), internal, type, null, current);
                                if (next != null) {
                                    current = next;
                                }
                            }
                            lastTransformedBytes.put(type, current);
                        }
                    }
                    yield null;
                }
                default -> throw new UnsupportedOperationException("Unexpected Instrumentation call: " + method);
            };
        }
    }
}
