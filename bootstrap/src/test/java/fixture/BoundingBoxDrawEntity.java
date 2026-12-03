package fixture;

/**
 * Exact-owner fixture for the bounding-box overlay hook: one straight-line update method with
 * exactly three private static setup-helper calls.
 *
 * <p>The hook installer test loads these bytes through its own loader, so the class never runs.
 * It only has to reproduce the reviewed update-method shape the transformer admits.</p>
 */
public final class BoundingBoxDrawEntity {

    /** Three native setup-helper calls, matching the reviewed update body. */
    public final void update(final Object first, final Object second) {
        update$setupButton(null, null, null, null, null, null);
        update$setupButton(null, null, null, null, null, null);
        update$setupButton(null, null, null, null, null, null);
    }

    private static final void update$setupButton(
            final Object a, final Object b, final Object c, final Object d, final Object e, final Object f) {}
}
