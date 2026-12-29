package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import java.util.Objects;

/** Immutable, host-detached Drawable projection for event delivery. */
final class DetachedDrawable implements Drawable {
    private static final IntSequence EMPTY_INTS = new IntSequence() {
        @Override
        public int size() {
            return 0;
        }

        @Override
        public int get(final int index) {
            throw new IndexOutOfBoundsException(index);
        }
    };
    private static final FloatSequence EMPTY_FLOATS = new FloatSequence() {
        @Override
        public int size() {
            return 0;
        }

        @Override
        public float get(final int index) {
            throw new IndexOutOfBoundsException(index);
        }
    };

    private final ArtMeshId id;
    private final float opacity;
    private final DetachedValue<Byte> constantFlag;
    private final DetachedValue<Byte> dynamicFlag;
    private final DetachedValue<BlendMode> blendMode;
    private final DetachedValue<ColorComposition> colorComposition;
    private final DetachedValue<AlphaComposition> alphaComposition;
    private final DetachedValue<Integer> textureIndex;
    private final int drawOrder;
    private final DetachedValue<Integer> renderOrder;
    private final DetachedValue<Color> multiplyColor;
    private final DetachedValue<Color> screenColor;
    private final int parentPartIndex;
    private final int parentDeformerIndex;

    private DetachedDrawable(final Drawable source, final float opacity) {
        id = source.id();
        this.opacity = opacity;
        constantFlag = DetachedValue.capture("constantFlag", source::constantFlag);
        dynamicFlag = DetachedValue.capture("dynamicFlag", source::dynamicFlag);
        blendMode = DetachedValue.capture("blendMode", source::blendMode);
        colorComposition = DetachedValue.capture("colorComposition", source::colorComposition);
        alphaComposition = DetachedValue.capture("alphaComposition", source::alphaComposition);
        textureIndex = DetachedValue.capture("textureIndex", source::textureIndex);
        drawOrder = source.drawOrder();
        renderOrder = DetachedValue.capture("renderOrder", source::renderOrder);
        multiplyColor = DetachedValue.capture("multiplyColor", source::multiplyColor);
        screenColor = DetachedValue.capture("screenColor", source::screenColor);
        parentPartIndex = source.parentPartIndex();
        parentDeformerIndex = source.parentDeformerIndex();
    }

    private DetachedDrawable(final ArtMeshId id, final float opacity) {
        this.id = Objects.requireNonNull(id, "id");
        this.opacity = opacity;
        constantFlag = DetachedValue.unavailable("constantFlag");
        dynamicFlag = DetachedValue.unavailable("dynamicFlag");
        blendMode = DetachedValue.unavailable("blendMode");
        colorComposition = DetachedValue.unavailable("colorComposition");
        alphaComposition = DetachedValue.unavailable("alphaComposition");
        textureIndex = DetachedValue.unavailable("textureIndex");
        drawOrder = 0;
        renderOrder = DetachedValue.unavailable("renderOrder");
        multiplyColor = DetachedValue.unavailable("multiplyColor");
        screenColor = DetachedValue.unavailable("screenColor");
        parentPartIndex = -1;
        parentDeformerIndex = -1;
    }

    static DetachedDrawable observed(final ArtMeshId id, final float opacity) {
        return new DetachedDrawable(id, opacity);
    }

    static DetachedDrawable capture(final Drawable drawable, final float opacity) {
        return new DetachedDrawable(Objects.requireNonNull(drawable, "drawable"), opacity);
    }

    @Override
    public ArtMeshId id() {
        return id;
    }

    @Override
    public byte constantFlag() {
        return constantFlag.get();
    }

    @Override
    public byte dynamicFlag() {
        return dynamicFlag.get();
    }

    @Override
    public BlendMode blendMode() {
        return blendMode.get();
    }

    @Override
    public ColorComposition colorComposition() {
        return colorComposition.get();
    }

    @Override
    public AlphaComposition alphaComposition() {
        return alphaComposition.get();
    }

    @Override
    public int textureIndex() {
        return textureIndex.get();
    }

    @Override
    public int drawOrder() {
        return drawOrder;
    }

    @Override
    public int renderOrder() {
        return renderOrder.get();
    }

    @Override
    public float getOpacity() {
        return opacity;
    }

    @Override
    public IntSequence masks() {
        return EMPTY_INTS;
    }

    @Override
    public FloatSequence vertexPositions() {
        return EMPTY_FLOATS;
    }

    @Override
    public FloatSequence vertexUvs() {
        return EMPTY_FLOATS;
    }

    @Override
    public IntSequence indices() {
        return EMPTY_INTS;
    }

    @Override
    public Color multiplyColor() {
        return multiplyColor.get();
    }

    @Override
    public Color screenColor() {
        return screenColor.get();
    }

    @Override
    public int parentPartIndex() {
        return parentPartIndex;
    }

    @Override
    public int parentDeformerIndex() {
        return parentDeformerIndex;
    }

    @Override
    public IntSequence parameters() {
        return EMPTY_INTS;
    }

    @Override
    public void setOpacity(final float opacity) {
        throw detached();
    }

    private static UnsupportedOperationException detached() {
        return new UnsupportedOperationException("Event Drawable snapshots are read-only and host-detached.");
    }
}
