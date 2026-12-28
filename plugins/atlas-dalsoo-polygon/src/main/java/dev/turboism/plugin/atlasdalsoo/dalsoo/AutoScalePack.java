package dev.turboism.plugin.atlasdalsoo.dalsoo;

import dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

/**
 * Fixed-scale and automatic-scale packing driver, mirroring the Cubism 5.4
 * {@code AtlasAutoLayoutPacking} entry points ({@code fixedScalePacking} /
 * {@code autoScalePacking}).
 *
 * <p>Automatic scale runs a deterministic bisection over the uniform item scale
 * and keeps the largest attempt whose plan fits every participating item;
 * {@code maxTry} bounds the refinement depth and {@code tolerance} the relative
 * scale step below which the search stops.</p>
 */
public final class AutoScalePack {

    /**
     * Outline preparation for one item: raw and margin-buffered rings at scale 1.
     *
     * @param id the id
     * @param textureId the texture id
     * @param inpts the inpts
     * @param outHalf the out half
     * @param fixPosition whether fix position is enabled
     * @param fixRotate whether fix rotate is enabled
     * @param fixScale whether fix scale is enabled
     * @param issuedCosSin the issued cos sin
     * @param issuedPosition the issued position
     * @param issuedPlaced whether issued placed is enabled
     * @param issuedScale the issued scale
     */
    public record Prepared(
            int id,
            String textureId,
            double[][] inpts,
            double[][] outHalf,
            boolean fixPosition,
            boolean fixRotate,
            boolean fixScale,
            double[] issuedCosSin,
            double[] issuedPosition,
            boolean issuedPlaced,
            double issuedScale) {}

    private final double pageWidth;
    private final double pageHeight;
    private final TextureAtlasRotationMode rotationMode;
    private final boolean abey;
    private final double hSkew;
    private final Double segmentMaxLength;
    private final int candidateVertexLimit;

    /**
     * Creates a new {@code AutoScalePack} instance.
     *
     * @param pageWidth the page width
     * @param pageHeight the page height
     * @param rotationMode the rotation mode
     * @param abey whether abey is enabled
     * @param hSkew the h skew
     * @param segmentMaxLength the segment max length
     */
    public AutoScalePack(
            final double pageWidth,
            final double pageHeight,
            final TextureAtlasRotationMode rotationMode,
            final boolean abey,
            final double hSkew,
            final Double segmentMaxLength) {
        this(pageWidth, pageHeight, rotationMode, abey, hSkew, segmentMaxLength, 0);
    }

    /**
     * Limits candidate anchors per ring; zero retains exhaustive search. Collision rings stay intact.
     *
     * @param pageWidth the page width
     * @param pageHeight the page height
     * @param rotationMode the rotation mode
     * @param abey whether abey is enabled
     * @param hSkew the h skew
     * @param segmentMaxLength the segment max length
     * @param candidateVertexLimit the candidate vertex limit
     */
    public AutoScalePack(
            final double pageWidth,
            final double pageHeight,
            final TextureAtlasRotationMode rotationMode,
            final boolean abey,
            final double hSkew,
            final Double segmentMaxLength,
            final int candidateVertexLimit) {
        if (candidateVertexLimit < 0) {
            throw new IllegalArgumentException("candidateVertexLimit must be nonnegative");
        }
        this.candidateVertexLimit = candidateVertexLimit;
        this.pageWidth = pageWidth;
        this.pageHeight = pageHeight;
        this.rotationMode = rotationMode;
        this.abey = abey;
        this.hSkew = hSkew;
        this.segmentMaxLength = segmentMaxLength;
    }

    /** Result of one auto-scale run: the reached scale, the pack result, and the attempt count. */
    public static final class Outcome {
        /** Scale. */
        public final double scale;
        /** Result. */
        public final PolygonPack.Result result;
        /** Attempts. */
        public final int attempts;

        Outcome(final double scale, final PolygonPack.Result result, final int attempts) {
            this.scale = scale;
            this.result = result;
            this.attempts = attempts;
        }
    }

    /**
     * Packs at an exact uniform scale; free items get it, fixed-scale items keep theirs.
     *
     * @param items the items
     * @param scale the scale
     * @param cancelled the cancelled
     * @param progress the progress
     * @return the fixed scale pack
     */
    public PolygonPack.Result fixedScalePack(
            final List<Prepared> items,
            final double scale,
            final BooleanSupplier cancelled,
            final IntConsumer progress) {
        return new PolygonPack(pageWidth, pageHeight, rotationMode, abey, hSkew, segmentMaxLength, candidateVertexLimit)
                .pack(sources(items, scale), cancelled, progress);
    }

    /**
     * Finds the largest uniform scale whose plan places every participating
     * item, scanning a deterministic geometric ladder from the optimistic upper
     * bound down to {@code tolerance} (at most {@code maxTry} attempts).
     *
     * <p>Packing success is not monotone in scale — the vertex-contact kernel
     * can leave items unplaced at any scale — so this does not bisect on
     * {@code complete()}. The first complete attempt wins (largest scale, since
     * the ladder descends); otherwise the result with fewest unplaced items is
     * returned, ties preferring the larger scale.</p>
     *
     * @param items the items
     * @param tolerance the tolerance
     * @param maxTry the max try
     * @param cancelled the cancelled
     * @param progress the progress
     * @return the auto scale pack
     */
    public Outcome autoScalePack(
            final List<Prepared> items,
            final double tolerance,
            final int maxTry,
            final BooleanSupplier cancelled,
            final DoubleConsumer progress) {
        final double hi = initialUpperBound(items);
        final int tries = Math.max(1, maxTry);
        // geometric ladder: hi, hi*k, ..., ~tolerance
        final double floor = Math.max(tolerance, 1e-4);
        final double k = tries <= 1 ? 1 : Math.pow(Math.min(floor / Math.max(hi, floor), 1.0), 1.0 / (tries - 1));
        PolygonPack.Result best = null;
        double bestScale = hi;
        int attempts = 0;
        for (int i = 0; i < tries; i++) {
            final double scale = i == 0 ? hi : Math.max(hi * Math.pow(k, i), floor);
            final int attemptIndex = i;
            final PolygonPack.Result attempt = new PolygonPack(
                            pageWidth, pageHeight, rotationMode, abey, hSkew, segmentMaxLength, candidateVertexLimit)
                    .pack(
                            sources(items, scale),
                            cancelled,
                            progress == null
                                    ? null
                                    : placed -> progress.accept(
                                            (attemptIndex + (double) placed / Math.max(1, items.size())) / tries));
            attempts++;
            if (progress != null) {
                progress.accept((double) attempts / tries);
            }
            if (attempt.complete()) {
                return new Outcome(scale, attempt, attempts);
            }
            if (best == null || attempt.unplacedIds.size() < best.unplacedIds.size()) {
                best = attempt;
                bestScale = scale;
            }
        }
        return new Outcome(bestScale, best, attempts);
    }

    private double initialUpperBound(final List<Prepared> items) {
        double freeArea = 0;
        for (final Prepared p : items) {
            if (p.fixPosition()) {
                continue; // obstacles do not participate in the scale search
            }
            final double area = Geom.area(p.inpts());
            freeArea += p.fixScale() ? area * p.issuedScale() * p.issuedScale() : area;
        }
        final double pageArea = pageWidth * pageHeight;
        // optimistic bound: free outlines alone filling the page exactly; the
        // issued scale contract caps automatic scale at 1 (items never upscale)
        return freeArea <= 0 ? 1.0 : Math.min(1.0, Math.sqrt(pageArea / freeArea));
    }

    /** Scales each item's rings by its effective scale (item scale when fixScale). */
    private List<SourcePoly> sources(final List<Prepared> items, final double scale) {
        final List<SourcePoly> out = new ArrayList<>(items.size());
        for (final Prepared p : items) {
            final double s = p.fixScale() ? p.issuedScale() : scale;
            out.add(SourcePoly.builder(p.id(), p.textureId(), scaleRing(p.inpts(), s), scaleRing(p.outHalf(), s))
                    .fixPosition(p.fixPosition())
                    .fixRotate(p.fixRotate())
                    .fixScale(p.fixScale())
                    .issuedCosSin(p.issuedCosSin())
                    .issuedPosition(p.issuedPosition())
                    .issuedPlaced(p.issuedPlaced())
                    .build());
        }
        return out;
    }

    private static double[][] scaleRing(final double[][] ring, final double s) {
        final double[][] out = new double[ring.length][];
        for (int i = 0; i < ring.length; i++) {
            out[i] = new double[] {ring[i][0] * s, ring[i][1] * s};
        }
        return out;
    }
}
