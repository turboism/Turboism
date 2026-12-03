package fixture;

/**
 * Minimal vector fixture the bounding-box augmentation resolves through its reviewed offset
 * selectors.
 *
 * <p>The appended custom-button loop scales and adds offsets, so the two verified methods must
 * exist with their reviewed descriptors. Both return the receiver, which keeps the fixture
 * allocation-free for a loader that only defines the bytes.</p>
 */
public final class Offset {

    /** Scales this offset; the reviewed descriptor returns a reference. */
    public final Offset times(final float factor) {
        return this;
    }

    /** Adds another offset; the reviewed descriptor takes and returns a reference. */
    public final Offset plus(final Offset other) {
        return this;
    }
}
