package dev.turboism.adapter.cubism.mirror;

import java.lang.instrument.ClassFileTransformer;
import java.util.Set;

/**
 * Test-only package bridge exposing {@link MirrorSyncTransformer} to the unified 21-JAR
 * {@code HookContributor} static bytecode verification suite without widening production APIs.
 */
public final class MirrorSync21JarTestBridge {

    private final MirrorSyncTransformer transformer;

    /**
     * Creates a {@link MirrorSyncTransformer} bound to {@code loader}.
     *
     * @param loader isolated host class loader for the reviewed release
     */
    public MirrorSync21JarTestBridge(final ClassLoader loader) {
        this.transformer = new MirrorSyncTransformer(loader);
    }

    /** Returns the target internal class names declared by {@link MirrorSyncTransformer}. */
    public Set<String> targetInternalNames() {
        return transformer.targetInternalNames();
    }

    /** Returns the underlying {@link ClassFileTransformer}. */
    public ClassFileTransformer transformer() {
        return transformer;
    }

    /** Returns the number of sites woven so far by {@link MirrorSyncTransformer}. */
    public int wovenSites() {
        return transformer.wovenSites();
    }
}
