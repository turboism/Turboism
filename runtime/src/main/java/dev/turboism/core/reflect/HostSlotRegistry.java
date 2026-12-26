package dev.turboism.core.reflect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Unified lifecycle registry for host callback slots published into {@link System#getProperties()}.
 *
 * <p>Woven host bytecode reads callbacks exclusively from {@link System#getProperties()} (via
 * {@code ConstantDynamic} or {@code Properties.get}) so host classes never reference any Turboism
 * type. This registry is the single runtime owner of those slots: it provides atomic publication,
 * reference-identity safe removal ({@code Properties.remove(key, value)}), deterministic
 * {@link AutoCloseable} single-slot {@link Lease} and multi-slot {@link Group} cleanup, and
 * duplicate-key conflict diagnostics.</p>
 */
public final class HostSlotRegistry {

    private static final Logger LOGGER = Logger.getLogger(HostSlotRegistry.class.getName());
    private static final int MAX_RECORDED_CONFLICTS = 64;

    private static final ConcurrentHashMap<String, Object> ACTIVE_PUBLISHED = new ConcurrentHashMap<>();
    private static final CopyOnWriteArrayList<SlotConflict> CONFLICTS = new CopyOnWriteArrayList<>();

    private HostSlotRegistry() {}

    /**
     * Records a slot key collision where a newly published value replaced an existing active slot
     * owned by a different instance.
     *
     * @param key the colliding slot key
     * @param previousValue the previously active slot value
     * @param newValue the newly published slot value
     */
    public record SlotConflict(String key, Object previousValue, Object newValue) {}

    /**
     * Represents one published slot entry whose {@link #close()} deterministically removes the
     * entry only if the slot still holds the exact published instance.
     */
    public static final class Lease implements AutoCloseable {

        private final String key;
        private final Object value;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Lease(final String key, final Object value) {
            this.key = key;
            this.value = value;
        }

        /**
         * Returns the property key owned by this lease.
         *
         * @return the slot key
         */
        public String key() {
            return key;
        }

        /**
         * Returns the value published under this lease.
         *
         * @return the published slot value
         */
        public Object value() {
            return value;
        }

        /**
         * Returns whether this lease has already been closed.
         *
         * @return {@code true} after {@link #close()} has executed
         */
        public boolean isClosed() {
            return closed.get();
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            System.getProperties().remove(key, value);
            ACTIVE_PUBLISHED.remove(key, value);
        }
    }

    /**
     * Collects multiple slot {@link Lease}s so a bridge can publish several slots and close them
     * all deterministically in reverse order from its {@code close()} method.
     */
    public static final class Group implements AutoCloseable {

        private final List<Lease> leases = new ArrayList<>();
        private boolean closed;

        private Group() {}

        /**
         * Publishes {@code value} under {@code key} and attaches the resulting {@link Lease} to
         * this group.
         *
         * @param key the non-blank slot key
         * @param value the non-null slot value
         * @return the created lease
         * @throws IllegalStateException if this group has already been closed
         */
        public synchronized Lease publish(final String key, final Object value) {
            if (closed) {
                throw new IllegalStateException(
                        "Cannot publish slot '" + key + "' into a closed HostSlotRegistry.Group");
            }
            final Lease lease = HostSlotRegistry.publish(key, value);
            leases.add(lease);
            return lease;
        }

        /**
         * Publishes every entry of {@code entries} into this group.
         *
         * @param entries map of slot keys to non-null values
         * @return this group for chaining
         */
        public synchronized Group publishAll(final Map<String, ?> entries) {
            Objects.requireNonNull(entries, "entries");
            for (final Map.Entry<String, ?> entry : entries.entrySet()) {
                publish(entry.getKey(), entry.getValue());
            }
            return this;
        }

        /**
         * Returns the number of leases currently tracked by this group.
         *
         * @return lease count
         */
        public synchronized int size() {
            return leases.size();
        }

        @Override
        public void close() {
            final List<Lease> toClose;
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
                toClose = new ArrayList<>(leases);
                leases.clear();
            }
            for (int i = toClose.size() - 1; i >= 0; i--) {
                toClose.get(i).close();
            }
        }
    }

    /**
     * Creates a new empty {@link Group} for batch slot publication and cleanup.
     *
     * @return a new slot lease group
     */
    public static Group newGroup() {
        return new Group();
    }

    /**
     * Publishes {@code value} under {@code key} in {@link System#getProperties()} and returns an
     * idempotent {@link Lease} that removes {@code (key, value)} on {@link Lease#close()}.
     *
     * <p>If a different active instance is already published under {@code key}, a
     * {@link SlotConflict} diagnostic is recorded and logged.</p>
     *
     * @param key the non-blank property key
     * @param value the non-null slot value
     * @return a lease owning the published slot
     */
    public static Lease publish(final String key, final Object value) {
        validateKey(key);
        Objects.requireNonNull(value, "value");
        final Properties properties = System.getProperties();
        final Object previousActive = ACTIVE_PUBLISHED.put(key, value);
        properties.put(key, value);
        if (previousActive != null && previousActive != value) {
            recordConflict(key, previousActive, value);
        }
        return new Lease(key, value);
    }

    /**
     * Publishes or updates {@code value} under {@code key} without creating a {@link Lease}.
     *
     * <p>Use this for configuration properties or bridges that manage explicit paired
     * {@link #put(String, Object)} / {@link #remove(String, Object)} calls.</p>
     *
     * @param key the non-blank property key
     * @param value the non-null slot value
     * @return the previous value associated with {@code key}, or {@code null}
     */
    public static Object put(final String key, final Object value) {
        validateKey(key);
        Objects.requireNonNull(value, "value");
        return System.getProperties().put(key, value);
    }

    /**
     * Reads the raw slot value currently stored under {@code key}.
     *
     * @param key the non-blank property key
     * @return the stored value, or {@code null} when absent
     */
    public static Object get(final String key) {
        validateKey(key);
        return System.getProperties().get(key);
    }

    /**
     * Reads the slot value currently stored under {@code key} if it is an instance of {@code type}.
     *
     * @param key the non-blank property key
     * @param type expected runtime type
     * @param <T> expected type parameter
     * @return the typed slot value, or {@link Optional#empty()} when absent or of another type
     */
    public static <T> Optional<T> get(final String key, final Class<T> type) {
        validateKey(key);
        Objects.requireNonNull(type, "type");
        final Object value = System.getProperties().get(key);
        return type.isInstance(value) ? Optional.of(type.cast(value)) : Optional.empty();
    }

    /**
     * Removes {@code key} only if it is currently mapped to {@code expectedValue}.
     *
     * @param key the non-blank property key
     * @param expectedValue the expected value
     * @return {@code true} if the entry was removed
     */
    public static boolean remove(final String key, final Object expectedValue) {
        validateKey(key);
        if (expectedValue == null) {
            return false;
        }
        ACTIVE_PUBLISHED.remove(key, expectedValue);
        return System.getProperties().remove(key, expectedValue);
    }

    /**
     * Publishes {@code value} under {@code key} only if {@code key} is not currently mapped.
     *
     * @param key the non-blank property key
     * @param value the non-null slot value
     * @return the existing value if already present, or {@code null} when newly inserted
     */
    public static Object putIfAbsent(final String key, final Object value) {
        validateKey(key);
        Objects.requireNonNull(value, "value");
        return System.getProperties().putIfAbsent(key, value);
    }

    /**
     * Returns whether {@code key} is currently mapped in the host slot table.
     *
     * @param key the non-blank property key
     * @return {@code true} if {@code key} is present
     */
    public static boolean containsKey(final String key) {
        validateKey(key);
        return System.getProperties().containsKey(key);
    }

    /**
     * Returns the backing {@link Properties} map used by woven host bytecode for slot lookup.
     *
     * <p>Provided for bridges that also accept an explicit {@link Properties} instance in tests or
     * synchronize multi-key check-and-publish transactions against the backing map.</p>
     *
     * @return the global backing {@link Properties} instance
     */
    public static Properties backingProperties() {
        return System.getProperties();
    }

    /**
     * Unconditionally removes {@code key} from {@link System#getProperties()}.
     *
     * @param key the non-blank property key
     * @return the previous value, or {@code null} when absent
     */
    public static Object remove(final String key) {
        validateKey(key);
        ACTIVE_PUBLISHED.remove(key);
        return System.getProperties().remove(key);
    }

    /**
     * Returns an unmodifiable snapshot of duplicate slot key conflicts observed during
     * {@link #publish(String, Object)}.
     *
     * @return recorded slot conflicts
     */
    public static List<SlotConflict> conflicts() {
        return Collections.unmodifiableList(new ArrayList<>(CONFLICTS));
    }

    /**
     * Clears recorded slot conflict diagnostics (intended for unit tests).
     */
    public static void clearConflicts() {
        CONFLICTS.clear();
    }

    private static void recordConflict(final String key, final Object previousValue, final Object newValue) {
        if (CONFLICTS.size() < MAX_RECORDED_CONFLICTS) {
            CONFLICTS.add(new SlotConflict(key, previousValue, newValue));
        }
        LOGGER.warning("Duplicate host slot key published while previous lease active: " + key);
    }

    private static void validateKey(final String key) {
        Objects.requireNonNull(key, "key");
        if (key.isBlank()) {
            throw new IllegalArgumentException("Slot key must not be blank");
        }
    }
}
