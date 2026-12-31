package dev.turboism.adapter.cubism.deformer;

import dev.turboism.sdk.appearance.DeformerPart;
import java.lang.instrument.ClassFileTransformer;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Test-only package bridge exposing {@link DeformerColorTransformer} to the unified 21-JAR
 * {@code HookContributor} static bytecode verification suite without widening production APIs.
 */
public final class DeformerColor21JarTestBridge implements AutoCloseable {

    private final DeformerColorTransformer transformer;

    /**
     * Creates a {@link DeformerColorTransformer} bound to {@code loader} and publishes a non-empty
     * palette covering every {@link DeformerPart} so real bytecode rewriting is triggered.
     *
     * @param loader isolated host class loader for the reviewed release
     */
    public DeformerColor21JarTestBridge(final ClassLoader loader) {
        this.transformer = new DeformerColorTransformer(loader);
        final Map<DeformerPart, Integer> palette = new EnumMap<>(DeformerPart.class);
        int color = 0xFF204060;
        for (final DeformerPart part : DeformerPart.values()) {
            palette.put(part, color);
            color += 0x00110703;
        }
        this.transformer.publish(Map.copyOf(palette));
    }

    /** Returns the target internal class names declared by {@link DeformerColorTransformer}. */
    public Set<String> targetInternalNames() {
        return transformer.targetInternalNames();
    }

    /** Returns the underlying {@link ClassFileTransformer}. */
    public ClassFileTransformer transformer() {
        return transformer;
    }

    /** Returns the set of {@link DeformerPart} entries matched during bytecode weaving. */
    public Set<DeformerPart> matchedParts() {
        return Set.copyOf(transformer.matched);
    }

    @Override
    public void close() {
        transformer.release();
    }
}
