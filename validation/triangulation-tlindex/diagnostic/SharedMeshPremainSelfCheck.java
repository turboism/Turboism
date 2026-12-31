import dev.turboism.adapter.cubism.optimization.triangulation.LazyTriangulationEdgeBridge;
import dev.turboism.adapter.cubism.optimization.triangulation.TriangulationDefinitionLifecycle;
import dev.turboism.agent.shaded.asm.*;
import dev.turboism.bootstrap.TurboismAgent;
import dev.turboism.validation.shared.mapping.ProbeHostMappingResolver;
import dev.turboism.validation.shared.reflect.ProbeReflect;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/** Real Turboism ownership; synthetic classes test shared bridge protocol, not native admission. */
public final class SharedMeshPremainSelfCheck {
    private static final String H =
            ProbeHostMappingResolver.loadDefault().resolveClassOrThrow("triangulation.hostEngine");
    private static final String TL = "com.live2d.graphics3d.editableMesh.triangulation.TriangleList";
    private static final String MESH = "com.live2d.graphics3d.editableMesh.GEditableMesh2";
    private static Constructor<?> admission;
    private static int checks;

    private SharedMeshPremainSelfCheck() {}

    private static void require(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static TriangulationDefinitionLifecycle lifecycle() throws Exception {
        Class<?> shims = ProbeReflect.loadClass("dev.turboism.bootstrap.JvmShims");
        for (String name : new String[] {"STARTUP_SUPPRESSION", "PIPE_IMPL_SHIM"}) {
            var holder = ProbeReflect.declaredField(shims, name);
            holder.setAccessible(true);
            Object installation = ((AtomicReference<?>) holder.get(null)).get();
            if (installation == null) continue;
            var field = ProbeReflect.declaredField(installation.getClass(), "instrumentation");
            field.setAccessible(true);
            Instrumentation gateway = (Instrumentation) field.get(installation);
            if (gateway != null && TriangulationDefinitionLifecycle.ownedBy(gateway) != null)
                return TriangulationDefinitionLifecycle.ownedBy(gateway);
        }
        throw new AssertionError("canonical owned gateway unavailable");
    }

    private static byte[] definition(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                name.replace('.', '/'),
                null,
                "java/lang/Object",
                null);
        MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static final class Loader extends ClassLoader {
        final Map<String, byte[]> definitions;

        Loader(ClassLoader parent, Map<String, byte[]> definitions) {
            super(parent);
            this.definitions = definitions;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                    byte[] bytes = definitions.get(name);
                    type = bytes == null ? super.loadClass(name, false) : defineClass(name, bytes, 0, bytes.length);
                }
                if (resolve) resolveClass(type);
                return type;
            }
        }
    }
    /**
     * Structural contract for one synthetic dependency set.
     *
     * <p>Synthetic definitions carry no members, so admission only requires each declared
     * dependency to be a live class. The extended leg additionally requires the mesh class,
     * which is how the fallback control forces a refusal before the legacy recapture.</p>
     *
     * @param dependencies the captured classes in caller order
     * @param requireMesh whether this leg must include the mesh dependency
     * @return {@code null} when every dependency matches, otherwise a stable reason
     */
    private static String syntheticContract(Class<?>[] dependencies, boolean requireMesh) {
        boolean mesh = false;
        for (Class<?> type : dependencies) {
            if (type == null || type.isInterface() || type.isPrimitive()) return "SYNTHETIC_DEPENDENCY_REJECTED";
            if (type.getName().equals(MESH)) mesh = true;
        }
        return requireMesh && !mesh ? "SYNTHETIC_MESH_DEPENDENCY_MISSING" : null;
    }
    // No application Class/loader is captured by registry factory values.
    private record Factory(
            TriangulationDefinitionLifecycle owner,
            Map<String, String> expected,
            String mode,
            AtomicInteger calls,
            AtomicInteger captures)
            implements Function<Class<?>, Object> {
        @Override
        public Object apply(Class<?> host) {
            calls.incrementAndGet();
            if (mode.equals("failure")) throw new IllegalArgumentException("owned factory failure");
            try {
                Map<String, String> wanted = new LinkedHashMap<>(expected);
                boolean mesh = !mode.equals("legacy");
                if (!mesh || mode.equals("missing-mesh")) wanted.remove(MESH);
                Class<?>[] types = new Class<?>[wanted.size()];
                int at = 0;
                for (String name : wanted.keySet())
                    types[at++] = ProbeReflect.loadClass(name, false, host.getClassLoader());
                captures.incrementAndGet();
                // The fallback control refuses the extended leg so the legacy recapture runs.
                boolean extendedRefused = mode.equals("fallback");
                boolean requireMesh = mesh && !extendedRefused;
                TriangulationDefinitionLifecycle.Gate gate = owner.capture(
                        types,
                        dependencies -> extendedRefused
                                ? "SYNTHETIC_EXTENDED_REFUSED"
                                : syntheticContract(dependencies, requireMesh));
                if (mode.equals("fallback")) {
                    require(
                            !gate.reason().equals("OWNED_DEFINITION_CONTRACT_MATCH"),
                            "extended mismatch actually refused");
                    wanted.remove(MESH);
                    captures.incrementAndGet();
                    gate = owner.capture(
                            new Class<?>[] {host, ProbeReflect.loadClass(TL, false, host.getClassLoader())},
                            dependencies -> syntheticContract(dependencies, false));
                    mesh = false;
                }
                return ProbeReflect.construct(admission, gate, mesh);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalArgumentException(failure);
            }
        }
    }

    private static void checkEntries(Class<?> host, Class<?> list, Class<?> mesh, boolean expectedMesh)
            throws Exception {
        try (AutoCloseable h = LazyTriangulationEdgeBridge.enter(host)) {
            require(h != null, "h admission preserved");
            try (AutoCloseable builder = LazyTriangulationEdgeBridge.enterBuilder(list);
                    AutoCloseable nativeMesh = LazyTriangulationEdgeBridge.enterMesh(mesh)) {
                require(builder != null, "builder shares h gate");
                require((nativeMesh != null) == expectedMesh, "mesh uses only extended admission");
            }
        }
    }

    public static void main(String[] args) throws Exception {
        require(TurboismAgent.class.getClassLoader() == null, "genuine canonical premain");
        String mode = args[0];
        TriangulationDefinitionLifecycle owner = lifecycle();
        require(owner.startupReason().equals("SUPPORTED_OWNED_PREMAIN"), "actual ownership supported");
        Class<?> result = ProbeReflect.loadClass(LazyTriangulationEdgeBridge.class.getName() + "$Admission");
        admission =
                ProbeReflect.declaredConstructor(result, TriangulationDefinitionLifecycle.Gate.class, boolean.class);
        admission.setAccessible(true);
        Map<String, byte[]> definitions = new LinkedHashMap<>();
        Map<String, String> expected = new LinkedHashMap<>();
        for (String name : new String[] {H, TL, MESH}) {
            definitions.put(name, definition(name));
            expected.put(name, name);
        }
        Loader loader = new Loader(SharedMeshPremainSelfCheck.class.getClassLoader(), definitions);
        AtomicInteger calls = new AtomicInteger(), captures = new AtomicInteger();
        Factory factory = new Factory(owner, Map.copyOf(expected), mode, calls, captures);
        Method register = ProbeReflect.declaredMethod(
                LazyTriangulationEdgeBridge.class, "registerShared", ClassLoader.class, Function.class);
        register.setAccessible(true);
        require((boolean) ProbeReflect.invoke(register, null, loader, factory), "shared registration accepted");
        require(!(boolean) ProbeReflect.invoke(register, null, loader, factory), "duplicate registration refused");
        Class<?> host = loader.loadClass(H), list = loader.loadClass(TL), mesh = loader.loadClass(MESH);
        if (mode.equals("failure")) {
            require(
                    LazyTriangulationEdgeBridge.enterMesh(mesh) == null
                            && LazyTriangulationEdgeBridge.enter(host) == null,
                    "factory failure reaches native fallback");
        } else if (mode.equals("race")) {
            var executor = Executors.newFixedThreadPool(8);
            CountDownLatch start = new CountDownLatch(1);
            java.util.List<java.util.concurrent.Future<Boolean>> futures = new java.util.ArrayList<>();
            try {
                for (int i = 0; i < 8; i++)
                    futures.add(executor.submit(() -> {
                        start.await();
                        try (AutoCloseable lease = LazyTriangulationEdgeBridge.enterMesh(mesh)) {
                            return lease != null;
                        }
                    }));
                start.countDown();
                for (var future : futures) require(future.get(30, TimeUnit.SECONDS), "concurrent entry admitted");
            } finally {
                executor.shutdownNow();
            }
            checkEntries(host, list, mesh, true);
        } else {
            boolean extended = !mode.equals("legacy") && !mode.equals("fallback") && !mode.equals("missing-mesh");
            if (mode.equals("mesh-first"))
                try (AutoCloseable first = LazyTriangulationEdgeBridge.enterMesh(mesh)) {
                    require(first != null, "mesh-first shared capture");
                }
            checkEntries(host, list, mesh, extended);
            checkEntries(host, list, mesh, extended);
            if (mode.equals("split")) {
                Loader child = new Loader(loader, Map.of(MESH, definition(MESH)));
                require(
                        LazyTriangulationEdgeBridge.enterMesh(child.loadClass(MESH)) == null,
                        "split h/mesh loader refuses");
                checkEntries(host, list, mesh, true);
            }
            if (mode.equals("revocation")) {
                owner.instrumentation().addTransformer(new ClassFileTransformer() {}, false);
                require(
                        LazyTriangulationEdgeBridge.enter(host) == null
                                && LazyTriangulationEdgeBridge.enterBuilder(list) == null
                                && LazyTriangulationEdgeBridge.enterMesh(mesh) == null,
                        "owned mutation revokes all shared entries");
            }
        }
        require(calls.get() == 1, "factory called once, no duplicate publication or recapture");
        require(
                captures.get() == (mode.equals("failure") ? 0 : mode.equals("fallback") ? 2 : 1),
                "exact capture count");
        require(
                LazyTriangulationEdgeBridge.enterMesh(null) == null
                        && LazyTriangulationEdgeBridge.enterMesh(String.class) == null,
                "unknown owner declines");
        require(java.awt.GraphicsEnvironment.isHeadless() && java.awt.Frame.getFrames().length == 0, "no Editor");
        System.out.printf(
                "SHARED_MESH_PREMAIN_PASS mode=%s checks=%d factories=%d captures=%d scope=OWNED_SYNTHETIC_DEFINITIONS%n",
                mode, checks, calls.get(), captures.get());
        System.exit(0);
    }
}
