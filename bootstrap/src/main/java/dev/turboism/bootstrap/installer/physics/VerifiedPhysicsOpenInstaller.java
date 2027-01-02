package dev.turboism.bootstrap.installer.physics;

import dev.turboism.adapter.cubism.optimization.physicsopen.PhysicsOpenTarget;
import dev.turboism.adapter.cubism.optimization.physicsopen.PhysicsOpenTransformer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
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

    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;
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
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.physics-open",
                "physics open",
                Set.of(targetClassName),
                () -> List.of(transformer),
                null,
                null,
                retransformed -> RuntimeDiagnostics.debug(DIAGNOSTIC_TAG, "Installed verified physics open hook"),
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.NONE)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Class retransformation is unavailable.")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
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
    public synchronized void install() throws Exception {
        if (handle != null) {
            return;
        }
        final var attempt = VerifiedInstall.install(spec, context);
        if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
            handle = ok.hook();
        }
    }

    @Override
    public synchronized void close() {
        final VerifiedInstall<String> toClose = handle;
        handle = null;
        if (toClose != null) {
            toClose.close();
        }
    }
}
