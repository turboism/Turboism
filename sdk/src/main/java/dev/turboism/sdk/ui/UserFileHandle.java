package dev.turboism.sdk.ui;

/**
 * A capability over one user-chosen file, valid only for the mode and lifetime
 * the user granted.
 *
 * <p>The handle deliberately does not expose the underlying path: it is the
 * token the {@link UserFileAccessService} read and write methods accept. It
 * stops being usable once it is closed or revoked, or once its
 * {@link UserFileLifetime} elapses; operations on a spent handle fail with a
 * {@link UserFileError} rather than a throw. Closing is idempotent.</p>
 */
public interface UserFileHandle extends AutoCloseable {

    /**
     * Returns the handle's opaque runtime identifier.
     *
     * @return the ID
     */
    String id();

    /**
     * Returns the user-visible name of the chosen file.
     *
     * @return the display name
     */
    String displayName();

    /**
     * Returns the access mode the user granted.
     *
     * @return the mode
     */
    UserFileMode mode();

    /**
     * Returns the lifetime scope the user granted.
     *
     * @return the lifetime
     */
    UserFileLifetime lifetime();

    /**
     * Returns the handle's current state; see {@link UserFileHandleState} for the full set.
     *
     * @return the state
     */
    UserFileHandleState state();

    /**
     * Reports whether this handle is an explicit bundle-scoped write grant authorizing sibling
     * bundle artifacts (such as {@code .moc3}, textures, and sidecar JSON files) inside the
     * user-chosen target directory.
     *
     * @return {@code true} only for handles granted via
     *     {@link UserFileAccessService#requestBundleWrite(UserFileRequest)}
     */
    default boolean isBundleGrant() {
        return false;
    }

    /**
     * Withdraws the grant early: an active handle moves to
     * {@link UserFileHandleState#REVOKED}, while an already-terminal handle keeps its
     * state. {@code REVOKED} stays distinguishable from a holder-initiated
     * {@link #close()}.
     */
    void revoke();

    @Override
    void close();
}
