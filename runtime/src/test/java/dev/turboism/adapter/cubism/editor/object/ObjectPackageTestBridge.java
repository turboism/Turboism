package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.List;
import java.util.Optional;
import java.util.function.IntBinaryOperator;

/** Test-only bridge exposing package-private {@code editor.object} helpers to root editor tests. */
public final class ObjectPackageTestBridge {
    private ObjectPackageTestBridge() {}

    public static Optional<TexturePixels> sampleThumbnail(
            final int width,
            final int height,
            final float[] uvs,
            final double[] uvToPixel,
            final IntBinaryOperator pixel) {
        return TextureThumbnail.sample(width, height, uvs, uvToPixel, pixel);
    }

    public static GlueCodec glueCodec(final VerifiedMemberResolver resolver) {
        return new GlueCodec(new EditorGlueVertexBindingCodec(resolver));
    }

    public static final class GlueCodec {
        private final EditorGlueVertexBindingCodec delegate;

        private GlueCodec(final EditorGlueVertexBindingCodec delegate) {
            this.delegate = delegate;
        }

        public void requireWriteAuthorized() {
            delegate.requireWriteAuthorized();
        }

        public List<GlueVertexBinding> read(final Object glueSource) {
            return delegate.read(glueSource);
        }

        public EncodedGlue encode(final Object meshA, final Object meshB, final List<GlueVertexBinding> requested) {
            final EditorGlueVertexBindingCodec.Encoded encoded = delegate.encode(meshA, meshB, requested);
            return new EncodedGlue(encoded);
        }

        public void writeRaw(final Object glueSource, final EncodedGlue encoded) {
            delegate.writeRaw(glueSource, encoded.delegate);
        }

        public boolean matchesRaw(final Object glueSource, final EncodedGlue expected) {
            return delegate.matchesRaw(glueSource, expected.delegate);
        }
    }

    public static final class EncodedGlue {
        private final EditorGlueVertexBindingCodec.Encoded delegate;

        private EncodedGlue(final EditorGlueVertexBindingCodec.Encoded delegate) {
            this.delegate = delegate;
        }

        public long[] bindVertexUids() {
            return delegate.bindVertexUids();
        }

        public float[] weights() {
            return delegate.weights();
        }
    }
}
