package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectCaches;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * JDK-only entry/exit bridge for the reviewed lazy-edge method. Missing or rejected
 * plans return null and preserve its original eager construction path. A lease
 * covers the entire method, including its exceptional exit.
 */
public final class LazyTriangulationEdgeBridge {
    private static final String HOST = OptimizationCommonHostNames.HOST;
    private static final String MESH = "com.live2d.graphics3d.editableMesh.GEditableMesh2";
    private static final ReferenceQueue<ClassLoader> RELEASED = new ReferenceQueue<>();
    private static final Map<LoaderKey, Function<Class<?>, Admission>> PLANS = new HashMap<>();
    // Only publish an empty holder here. Performing capture in computeValue could
    // create competing gates: ClassValue may compute several candidates and keep one.
    private static final ReflectCaches.PerClassCache<Holder> GATES = ReflectCaches.perClass(type -> {
        return new Holder();
    });

    private LazyTriangulationEdgeBridge() {}

    /** One capture result; mesh permission belongs to that exact captured dependency set. */
    record Admission(TriangulationDefinitionLifecycle.Gate gate, boolean meshIncluded) {}

    private static final class LoaderKey extends WeakReference<ClassLoader> {
        private final int hash;

        LoaderKey(ClassLoader loader, ReferenceQueue<ClassLoader> queue) {
            super(loader, queue);
            hash = System.identityHashCode(loader);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof LoaderKey key)) return false;
            ClassLoader loader = get();
            return loader != null && loader == key.get();
        }
    }

    private static void drain() {
        LoaderKey key;
        while ((key = (LoaderKey) RELEASED.poll()) != null) PLANS.remove(key);
    }

    // Factory values must contain immutable fingerprints/origins and the Agent
    // lifecycle only. Never close over an application Class or its loader.
    static boolean register(ClassLoader loader, Function<Class<?>, TriangulationDefinitionLifecycle.Gate> factory) {
        if (factory == null) return false;
        return registerShared(loader, owner -> new Admission(factory.apply(owner), false));
    }

    // The factory may return the original non-mesh admission when extended preparation declines.
    // Only an extended capture may set meshIncluded; a loader-wide Boolean is insufficient.
    static boolean registerShared(ClassLoader loader, Function<Class<?>, Admission> factory) {
        if (loader == null || factory == null) return false;
        synchronized (PLANS) {
            drain();
            LoaderKey key = new LoaderKey(loader, RELEASED);
            if (PLANS.containsKey(key)) return false;
            PLANS.put(key, factory);
            return true;
        }
    }

    private static Function<Class<?>, Admission> plan(ClassLoader loader) {
        synchronized (PLANS) {
            drain();
            return PLANS.get(new LoaderKey(loader, null));
        }
    }

    private static final class Holder {
        private volatile boolean attempted;
        private Admission admission;

        Admission admission(Class<?> owner) {
            if (!attempted)
                synchronized (this) {
                    if (!attempted)
                        try {
                            Function<Class<?>, Admission> factory = plan(owner.getClassLoader());
                            if (factory != null) admission = factory.apply(owner);
                        } finally {
                            attempted = true;
                        }
                }
            return admission;
        }
    }

    /**
     * Acquire a thread-confined operation lease, or null for the original native path.
     *
     * @param owner the owner
     * @return the enter
     */
    public static AutoCloseable enter(Class<?> owner) {
        if (owner == null || !HOST.equals(owner.getName()) || TriangulationDefinitionLifecycle.inTransformerCallback())
            return null;
        try {
            Admission admission = GATES.get(owner).admission(owner);
            return admission == null
                            || admission.gate() == null
                            || !admission.gate().covers(owner)
                    ? null
                    : admission.gate().acquire();
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Acquire the same captured dependency lease for a local TriangleList builder.
     * Resolving the operation owner here keeps missing or invalid host dependencies
     * inside the guarded fallback rather than a woven class-literal linkage failure.
     *
     * @param owner the owner
     * @return the enter builder
     */
    public static AutoCloseable enterBuilder(Class<?> owner) {
        if (owner == null
                || !owner.getName().equals(TriangulationEdgeIndexTransformer.TARGET_CLASS_NAME)
                || owner.getClassLoader() == null
                || TriangulationDefinitionLifecycle.inTransformerCallback()) return null;
        try {
            return enter(HostClassCache.load(owner.getClassLoader(), HOST, false));
        } catch (ClassNotFoundException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Acquire the same captured gate for the native mesh suffix. The factory must have
     * included the woven mesh and its dependencies; legacy plans always preserve native
     * mesh lookup. Parent delegation cannot substitute another loader's captured owner.
     *
     * @param owner the owner
     * @return the enter mesh
     */
    public static AutoCloseable enterMesh(Class<?> owner) {
        if (owner == null
                || !MESH.equals(owner.getName())
                || owner.getClassLoader() == null
                || owner.getModule().isNamed()
                || TriangulationDefinitionLifecycle.inTransformerCallback()) return null;
        try {
            ClassLoader loader = owner.getClassLoader();
            Class<?> host = HostClassCache.load(loader, HOST, false);
            if (host.getClassLoader() != loader || HostClassCache.load(loader, MESH, false) != owner) return null;
            Admission admission = GATES.get(host).admission(host);
            return admission == null
                            || !admission.meshIncluded()
                            || admission.gate() == null
                            || !admission.gate().covers(host)
                            || !admission.gate().covers(owner)
                    ? null
                    : admission.gate().acquire();
        } catch (ClassNotFoundException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    /**
     * Release the method's lease; the woven finally path also calls this on failure.
     *
     * @param lease the lease
     */
    public static void leave(AutoCloseable lease) {
        if (lease == null) return;
        try {
            lease.close();
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("definition lease close failed", failure);
        }
    }
}
