package dev.turboism.adapter.cubism.optimization.save;

import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;

/**
 * Registers save-pipeline bytecode patch routes on a shared {@link BytecodePatchRouter.Builder}.
 */
public final class SaveOptimizationPatchRoutes {

    private SaveOptimizationPatchRoutes() {}

    /**
     * Registers save-optimization patchers onto {@code builder}, chaining onto shared serializer
     * targets when already registered.
     *
     * @param builder target router builder
     */
    public static void registerRoutes(final BytecodePatchRouter.Builder builder) {
        builder.exact(BufferedRandomAccessPatcher.TARGET, BufferedRandomAccessPatcher::tryPatch)
                .exact(UtImagePngPatcher.TARGET, UtImagePngPatcher::tryPatch)
                .appendExact(StreamingXmlArchivePatcher.TARGET, StreamingXmlArchivePatcher::tryPatch)
                .appendExact(
                        PrimitiveArraySerializerPatcher.FLOAT_SERIALIZER, PrimitiveArraySerializerPatcher::tryPatch)
                .appendExact(PrimitiveArraySerializerPatcher.INT_SERIALIZER, PrimitiveArraySerializerPatcher::tryPatch);
    }
}
