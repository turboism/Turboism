package dev.turboism.adapter.cubism.optimization;

import java.util.List;
import java.util.function.Function;

/**
 * Shared hooks allowing downstream bytecode transformers to query the expected composed method
 * shape produced by an upstream transformer without cross-sibling imports.
 */
public final class ComposedShapeHooks {

    private static volatile Function<byte[], List<String>> inputPathCursorShapeProvider;
    private static volatile Function<byte[], List<String>> meshInterpolationShapeProvider;

    private ComposedShapeHooks() {}

    /**
     * Registers the pure {@code CWidget.setCursor} composed-shape provider.
     *
     * @param provider provider deriving the composed method shape from reference class bytecode
     */
    public static void registerInputPathCursorShapeProvider(final Function<byte[], List<String>> provider) {
        inputPathCursorShapeProvider = provider;
    }

    /**
     * Derives the composed {@code CWidget.setCursor} shape when the upstream hook is loaded.
     *
     * @param reference reference host class bytecode
     * @return composed method shape, or {@code null} if no provider is registered
     */
    public static List<String> composedInputPathCursorShape(final byte[] reference) {
        final Function<byte[], List<String>> provider = inputPathCursorShapeProvider;
        return provider == null ? null : provider.apply(reference);
    }

    /**
     * Registers the pure {@code CExtendedInterpolationExtension} composed-shape provider.
     *
     * @param provider provider deriving the composed method shape from reference class bytecode
     */
    public static void registerMeshInterpolationShapeProvider(final Function<byte[], List<String>> provider) {
        meshInterpolationShapeProvider = provider;
    }

    /**
     * Derives the composed mesh-interpolation shape when the upstream hook is loaded.
     *
     * @param reference reference host class bytecode
     * @return composed method shape, or {@code null} if no provider is registered
     */
    public static List<String> composedMeshInterpolationShape(final byte[] reference) {
        final Function<byte[], List<String>> provider = meshInterpolationShapeProvider;
        return provider == null ? null : provider.apply(reference);
    }
}
