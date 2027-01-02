package dev.turboism.bootstrap.installer.physics;

import dev.turboism.adapter.cubism.optimization.physicsopen.PhysicsOpenTarget;
import dev.turboism.adapter.cubism.optimization.physicsopen.PhysicsOpenTransformer;
import dev.turboism.bootstrap.weave.HookInstallSession;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.mapping.verification.ArtifactJarSession;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Owns the exact-version Physics Simulator open-path transformer.
 *
 * <p>The hook removes one unreachable render-wrapper allocation from the preview model holder that
 * every Physics Simulator open constructs. It rewrites exactly one reviewed class, verifies the
 * reviewed constructor shape against the attested reference bytes, and refuses the weave when the
 * render-wrapper field is readable on the loaded build.</p>
 */
public final class VerifiedPhysicsOpenInstaller implements AutoCloseable {

    /** Class-file extension of a stored host class entry. */
    private static final String CLASS_EXTENSION = ".class";

    /** Diagnostic label the install outcome is logged under. */
    private static final String DIAGNOSTIC_TAG = "physics-open";

    private final HookInstallSession session;
    private final PhysicsOpenTransformer transformer;

    /**
     * Creates a new {@code VerifiedPhysicsOpenInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param artifact the artifact
     * @param target the target
     * @param loadedClasses the loadedClasses
     * @throws java.io.IOException if the operation fails
     */
    public VerifiedPhysicsOpenInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path artifact,
            final PhysicsOpenTarget target,
            final LoadedClassIndex loadedClasses)
            throws IOException {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(target, "target");
        final byte[] reference = readHostClass(artifact, target.previewHolderOwner());
        this.transformer = new PhysicsOpenTransformer(hostClassLoader, artifact, reference, target);
        final String targetClassName = VerifiedHookInstallerSupport.toBinaryName(target.previewHolderOwner());
        this.session = HookInstallSession.builder(instrumentation, hostClassLoader, Set.of(targetClassName))
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .afterRetransform(retransformed ->
                        RuntimeDiagnostics.debug(DIAGNOSTIC_TAG, "Installed verified physics open hook"))
                .build();
    }

    /**
     * Reads one host class out of the exact reviewed artifact.
     *
     * @param artifact the official host jar
     * @param internalName the class internal name to read
     * @return the attested class bytes
     * @throws IOException when the artifact cannot be read
     * @throws IllegalStateException when the artifact does not store the class
     */
    public static byte[] readHostClass(final Path artifact, final String internalName) throws IOException {
        final String entryName = internalName + CLASS_EXTENSION;
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(artifact)) {
            final JarFile jar = handle.jar();
            final JarEntry entry = jar.getJarEntry(entryName);
            if (entry == null) {
                throw new IllegalStateException("reviewed physics-open host class is absent: " + entryName);
            }
            try (InputStream stream = jar.getInputStream(entry)) {
                return stream.readAllBytes();
            }
        }
    }

    /**
     * Rewritten class definitions the transformer observed during this install.
     *
     * @return the result
     */
    public int matches() {
        return transformer.matches();
    }

    /**
     * Most recent transformer rejection, or null when none has occurred.
     *
     * @return the result
     */
    public String failure() {
        return transformer.failure();
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public void install() throws Exception {
        session.install();
    }

    @Override
    public void close() {
        session.close();
    }
}
