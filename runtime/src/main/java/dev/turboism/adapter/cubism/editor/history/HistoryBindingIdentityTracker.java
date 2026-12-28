package dev.turboism.adapter.cubism.editor.history;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Assigns opaque IDs by reference identity without retaining native objects after the host
 * releases them. A {@link java.util.WeakHashMap} is deliberately not used: host objects may
 * override {@code equals}/{@code hashCode}, while a binding must identify the exact instance.
 */
class HistoryBindingIdentityTracker {
    private final Object lock = new Object();
    private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
    private final List<BindingIdentity> identities = new ArrayList<>();
    private final String prefix;
    private long nextIdentity;

    HistoryBindingIdentityTracker(final String prefix) {
        this.prefix = Objects.requireNonNull(prefix, "prefix");
    }

    String idFor(final Object object) {
        Objects.requireNonNull(object, "object");
        synchronized (lock) {
            removeCollectedIdentities();
            for (BindingIdentity identity : identities) {
                if (identity.get() == object) return identity.id();
            }
            final String id = prefix + Long.toUnsignedString(++nextIdentity, 36);
            identities.add(new BindingIdentity(object, collected, id));
            return id;
        }
    }

    int size() {
        synchronized (lock) {
            removeCollectedIdentities();
            return identities.size();
        }
    }

    /** Test-only deterministic stand-in for the reference collector enqueueing a dead key. */
    void clearAndEnqueueForTesting(final Object object) {
        Objects.requireNonNull(object, "object");
        synchronized (lock) {
            for (BindingIdentity identity : identities) {
                if (identity.get() == object) {
                    identity.clear();
                    identity.enqueue();
                    return;
                }
            }
            throw new IllegalArgumentException("binding identity is not tracked");
        }
    }

    private void removeCollectedIdentities() {
        BindingIdentity collectedIdentity;
        while ((collectedIdentity = (BindingIdentity) collected.poll()) != null) {
            identities.remove(collectedIdentity);
        }
        final Iterator<BindingIdentity> iterator = identities.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().get() == null) iterator.remove();
        }
    }

    private static final class BindingIdentity extends WeakReference<Object> {
        private final String id;

        private BindingIdentity(final Object referent, final ReferenceQueue<Object> queue, final String id) {
            super(referent, queue);
            this.id = id;
        }

        private String id() {
            return id;
        }
    }
}
