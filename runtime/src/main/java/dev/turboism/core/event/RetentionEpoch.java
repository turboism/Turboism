package dev.turboism.core.event;

/**
 * One retained-key lifetime, shared by every snapshot retained for a key between two evictions.
 *
 * <p>An eviction flips {@link #evicted()} exactly once, and every guard built from this epoch then
 * rejects the snapshot it belongs to. Because the token is referenced only by the live retained
 * entry and by the in-flight guards and deliveries of its snapshots, a key that is never retained
 * again carries no per-key state at all: once those deliveries settle the epoch becomes unreachable
 * and is collected, so evicting many short-lived per-instance keys cannot pin them for the session.
 *
 * <p>A retain after an eviction starts a fresh epoch, so a later publication of the same key is
 * never rejected while snapshots of the evicted lifetime stay rejected.
 */
final class RetentionEpoch {

    private volatile boolean evicted;

    boolean evicted() {
        return evicted;
    }

    void evict() {
        evicted = true;
    }
}
