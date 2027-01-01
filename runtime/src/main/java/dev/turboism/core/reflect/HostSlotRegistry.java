package dev.turboism.core.reflect;

import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Unified lifecycle registry for host callback slots published into {@link System#getProperties()}.
 *
 * <p>Woven host bytecode reads callbacks exclusively through JDK standard library types (via a
 * {@code ConstantDynamic}-cached {@link AtomicReference} cell resolved from
 * {@link System#getProperties()} on Java 11+, or {@code Properties.get} on pre-Java 11) so host
 * classes never reference any Turboism type. This registry is the single runtime owner of those
 * slots: it provides atomic publication, stable per-key {@link AtomicReference} cell
 * synchronization, reference-identity safe removal ({@code Properties.remove(key, value)} paired
 * with {@link AtomicReference#compareAndSet}), deterministic {@link AutoCloseable} single-slot
 * {@link Lease} and multi-slot {@link Group} cleanup, and duplicate-key conflict diagnostics.</p>
 */
public final class HostSlotRegistry {

    /**
     * System property key publishing the pure-JDK {@link Function} resolver that maps a slot key to
     * its stable {@link AtomicReference} cell for {@code ConstantDynamic} host bytecode.
     */
    public static final String SLOT_CELL_RESOLVER_PROPERTY = "turboism.host-slot.cell-resolver";

    private static final String DIAGNOSTIC_COMPONENT = "host-slot";
    private static final String BRIDGE_PACKAGE_PREFIX = "dev.turboism.";
    private static final int MAX_RECORDED_CONFLICTS = 64;

    private static final ConcurrentHashMap<String, Object> ACTIVE_PUBLISHED = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, AtomicReference<Object>> SLOT_CELLS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Runnable> LAZY_INITIALIZERS = new ConcurrentHashMap<>();
    private static final CopyOnWriteArrayList<SlotConflict> CONFLICTS = new CopyOnWriteArrayList<>();
    private static final Function<Object, Object> CELL_RESOLVER = HostSlotRegistry::resolveSlotCell;

    static {
        ensureCellResolverPublished();
    }

    private HostSlotRegistry() {}

    /**
     * Ensures the pure-JDK slot cell resolver {@link Function} is published under
     * {@link #SLOT_CELL_RESOLVER_PROPERTY} in {@link System#getProperties()}.
     *
     * <p>Called during class initialization and before emitting {@code ConstantDynamic} slot
     * lookups so host bytecode can always resolve its stable {@link AtomicReference} cell using
     * only JDK standard library types, even if {@link System#setProperties(Properties)} was
     * replaced in tests.</p>
     */
    public static void ensureCellResolverPublished() {
        ensureCellResolverPublished(System.getProperties());
    }

    private static void ensureCellResolverPublished(final Properties properties) {
        if (properties.get(SLOT_CELL_RESOLVER_PROPERTY) != CELL_RESOLVER) {
            synchronized (properties) {
                if (properties.get(SLOT_CELL_RESOLVER_PROPERTY) != CELL_RESOLVER) {
                    properties.put(SLOT_CELL_RESOLVER_PROPERTY, CELL_RESOLVER);
                }
            }
        }
    }

    private static AtomicReference<Object> resolveSlotCell(final Object rawKey) {
        if (!(rawKey instanceof String key)) {
            throw new IllegalArgumentException("Slot key must be a String");
        }
        validateKey(key);
        final Runnable initializer = LAZY_INITIALIZERS.get(key);
        if (initializer != null) {
            initializer.run();
        }
        final Properties properties = System.getProperties();
        synchronized (properties) {
            final AtomicReference<Object> cell = cellFor(key);
            synchronized (cell) {
                final Object currentProperty = properties.get(key);
                if (cell.get() != currentProperty) {
                    cell.set(currentProperty);
                }
            }
            return cell;
        }
    }

    /**
     * Registers a one-shot lazy bridge initializer for {@code key} so the first woven
     * {@code ConstantDynamic} slot lookup materializes the owning bridge before reading the slot.
     *
     * <p>The initializer runs outside {@code System.getProperties()} and slot-cell monitors so it
     * can safely load host classes and publish slots without lock inversion.</p>
     *
     * @param key the non-blank slot key
     * @param initializer thread-safe, idempotent materializer invoked on first slot cell resolution
     * @return an idempotent handle that unregisters this initializer if still active
     */
    public static AutoCloseable registerLazyInitializer(final String key, final Runnable initializer) {
        validateKey(key);
        Objects.requireNonNull(initializer, "initializer");
        LAZY_INITIALIZERS.put(key, initializer);
        return () -> LAZY_INITIALIZERS.remove(key, initializer);
    }

    private static AtomicReference<Object> cellFor(final String key) {
        return SLOT_CELLS.computeIfAbsent(key, ignored -> new AtomicReference<>());
    }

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
            removeExpected(System.getProperties(), key, value);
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
        final Object previousActive;
        synchronized (properties) {
            ensureCellResolverPublished(properties);
            final AtomicReference<Object> cell = cellFor(key);
            synchronized (cell) {
                previousActive = ACTIVE_PUBLISHED.put(key, value);
                properties.put(key, value);
                cell.set(value);
            }
        }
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
        return putSystem(System.getProperties(), key, value);
    }

    private static Object putSystem(final Properties properties, final String key, final Object value) {
        validateKey(key);
        Objects.requireNonNull(value, "value");
        synchronized (properties) {
            ensureCellResolverPublished(properties);
            final AtomicReference<Object> cell = cellFor(key);
            synchronized (cell) {
                final Object previous = properties.put(key, value);
                cell.set(value);
                return previous;
            }
        }
    }

    /**
     * Publishes or updates {@code value} under {@code key} in {@code properties}, synchronizing the
     * stable {@link AtomicReference} slot cell when {@code properties} is
     * {@link System#getProperties()}.
     *
     * @param properties target properties table
     * @param key the non-blank property key
     * @param value the non-null slot value
     * @return the previous value associated with {@code key}, or {@code null}
     */
    public static Object put(final Properties properties, final String key, final Object value) {
        Objects.requireNonNull(properties, "properties");
        if (isSystemProperties(properties)) {
            return putSystem(properties, key, value);
        }
        validateKey(key);
        Objects.requireNonNull(value, "value");
        return properties.put(key, value);
    }

    /**
     * Publishes or updates every entry of {@code entries} without creating {@link Lease}s.
     *
     * @param entries map of non-blank property keys to non-null slot values
     */
    public static void putAll(final Map<String, ?> entries) {
        putAllSystem(System.getProperties(), entries);
    }

    private static void putAllSystem(final Properties properties, final Map<String, ?> entries) {
        Objects.requireNonNull(entries, "entries");
        synchronized (properties) {
            ensureCellResolverPublished(properties);
            for (final Map.Entry<String, ?> entry : entries.entrySet()) {
                final String key = entry.getKey();
                final Object value = entry.getValue();
                validateKey(key);
                Objects.requireNonNull(value, "value");
                final AtomicReference<Object> cell = cellFor(key);
                synchronized (cell) {
                    properties.put(key, value);
                    cell.set(value);
                }
            }
        }
    }

    /**
     * Publishes or updates every entry of {@code entries} in {@code properties}, synchronizing
     * stable {@link AtomicReference} slot cells when {@code properties} is
     * {@link System#getProperties()}.
     *
     * @param properties target properties table
     * @param entries map of non-blank property keys to non-null slot values
     */
    public static void putAll(final Properties properties, final Map<String, ?> entries) {
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(entries, "entries");
        if (isSystemProperties(properties)) {
            putAllSystem(properties, entries);
            return;
        }
        for (final Map.Entry<String, ?> entry : entries.entrySet()) {
            validateKey(entry.getKey());
            Objects.requireNonNull(entry.getValue(), "value");
            properties.put(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Publishes {@code value} under {@code key} in {@code properties} only if {@code key} is not
     * currently mapped, synchronizing the stable {@link AtomicReference} slot cell when
     * {@code properties} is {@link System#getProperties()}.
     *
     * @param properties target properties table
     * @param key the non-blank property key
     * @param value the non-null slot value
     * @return the existing value if already present, or {@code null} when newly inserted
     */
    public static Object putIfAbsent(final Properties properties, final String key, final Object value) {
        Objects.requireNonNull(properties, "properties");
        if (isSystemProperties(properties)) {
            return putIfAbsentSystem(properties, key, value);
        }
        validateKey(key);
        Objects.requireNonNull(value, "value");
        return properties.putIfAbsent(key, value);
    }

    /**
     * Removes {@code key} from {@code properties} only if it is currently mapped to
     * {@code expectedValue}, clearing the stable {@link AtomicReference} slot cell by reference
     * identity when {@code properties} is {@link System#getProperties()}.
     *
     * @param properties target properties table
     * @param key the non-blank property key
     * @param expectedValue the expected value
     * @return {@code true} if the entry was removed
     */
    public static boolean remove(final Properties properties, final String key, final Object expectedValue) {
        Objects.requireNonNull(properties, "properties");
        if (isSystemProperties(properties)) {
            validateKey(key);
            if (expectedValue == null) {
                return false;
            }
            return removeExpected(properties, key, expectedValue);
        }
        validateKey(key);
        if (expectedValue == null) {
            return false;
        }
        return properties.remove(key, expectedValue);
    }

    /**
     * Unconditionally removes {@code key} from {@code properties}, clearing the stable
     * {@link AtomicReference} slot cell when {@code properties} is {@link System#getProperties()}.
     *
     * @param properties target properties table
     * @param key the non-blank property key
     * @return the previous value, or {@code null} when absent
     */
    public static Object remove(final Properties properties, final String key) {
        Objects.requireNonNull(properties, "properties");
        if (isSystemProperties(properties)) {
            return removeSystem(properties, key);
        }
        validateKey(key);
        return properties.remove(key);
    }

    private static boolean isSystemProperties(final Properties properties) {
        final Object candidate = properties;
        final Object global = System.getProperties();
        return candidate == global;
    }

    /**
     * Reads the raw slot value currently stored under {@code key}.
     *
     * @param key the non-blank property key
     * @return the stored value, or {@code null} when absent
     */
    public static Object get(final String key) {
        validateKey(key);
        final Properties properties = System.getProperties();
        ensureCellResolverPublished(properties);
        return properties.get(key);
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
        final Properties properties = System.getProperties();
        ensureCellResolverPublished(properties);
        final Object value = properties.get(key);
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
        return removeExpected(System.getProperties(), key, expectedValue);
    }

    private static boolean removeExpected(final Properties properties, final String key, final Object expectedValue) {
        synchronized (properties) {
            ensureCellResolverPublished(properties);
            final AtomicReference<Object> existingCell = SLOT_CELLS.get(key);
            ACTIVE_PUBLISHED.remove(key, expectedValue);
            final boolean removed = properties.remove(key, expectedValue);
            if (existingCell != null) {
                synchronized (existingCell) {
                    existingCell.compareAndSet(expectedValue, null);
                }
            }
            return removed;
        }
    }

    /**
     * Publishes {@code value} under {@code key} only if {@code key} is not currently mapped.
     *
     * @param key the non-blank property key
     * @param value the non-null slot value
     * @return the existing value if already present, or {@code null} when newly inserted
     */
    public static Object putIfAbsent(final String key, final Object value) {
        return putIfAbsentSystem(System.getProperties(), key, value);
    }

    private static Object putIfAbsentSystem(final Properties properties, final String key, final Object value) {
        validateKey(key);
        Objects.requireNonNull(value, "value");
        synchronized (properties) {
            ensureCellResolverPublished(properties);
            final AtomicReference<Object> cell = cellFor(key);
            synchronized (cell) {
                final Object existing = properties.putIfAbsent(key, value);
                if (existing == null) {
                    cell.set(value);
                } else if (cell.get() != existing) {
                    cell.set(existing);
                }
                return existing;
            }
        }
    }

    /**
     * Returns whether {@code key} is currently mapped in the host slot table.
     *
     * @param key the non-blank property key
     * @return {@code true} if {@code key} is present
     */
    public static boolean containsKey(final String key) {
        validateKey(key);
        final Properties properties = System.getProperties();
        ensureCellResolverPublished(properties);
        return properties.containsKey(key);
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
        final Properties properties = System.getProperties();
        ensureCellResolverPublished(properties);
        return properties;
    }

    /**
     * Unconditionally removes {@code key} from {@link System#getProperties()}.
     *
     * @param key the non-blank property key
     * @return the previous value, or {@code null} when absent
     */
    public static Object remove(final String key) {
        return removeSystem(System.getProperties(), key);
    }

    private static Object removeSystem(final Properties properties, final String key) {
        validateKey(key);
        synchronized (properties) {
            ensureCellResolverPublished(properties);
            final AtomicReference<Object> existingCell = SLOT_CELLS.get(key);
            ACTIVE_PUBLISHED.remove(key);
            final Object previous = properties.remove(key);
            if (existingCell != null) {
                synchronized (existingCell) {
                    existingCell.set(null);
                }
            }
            return previous;
        }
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
        RuntimeDiagnostics.warn(
                DIAGNOSTIC_COMPONENT, "Duplicate host slot key published while previous lease active: " + key);
    }

    /**
     * Binds an instance callback method declared on a {@code dev.turboism.*} bridge object for
     * publication into a host slot.
     *
     * <p>Restricting target classes to {@code dev.turboism.*} ensures this helper can only expose
     * Turboism-owned bridge callbacks to woven host bytecode and cannot be used for imperative host
     * reflection.</p>
     *
     * @param target the non-null {@code dev.turboism.*} receiver instance
     * @param name exact method name
     * @param type exact {@link MethodType} (without receiver)
     * @return receiver-bound {@link MethodHandle}
     * @throws IllegalArgumentException if {@code target}'s class is outside {@code dev.turboism.*}
     * @throws ReflectiveOperationException if the method cannot be found or accessed
     */
    public static MethodHandle bindBridgeMethod(final Object target, final String name, final MethodType type)
            throws ReflectiveOperationException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        final Class<?> owner = target.getClass();
        requireBridgeClass(owner);
        final MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
        return lookup.bind(target, name, type);
    }

    /**
     * Binds a static callback method declared on a {@code dev.turboism.*} bridge class for
     * publication into a host slot.
     *
     * @param owner the non-null {@code dev.turboism.*} declaring class
     * @param name exact static method name
     * @param type exact {@link MethodType}
     * @return static {@link MethodHandle}
     * @throws IllegalArgumentException if {@code owner} is outside {@code dev.turboism.*}
     * @throws ReflectiveOperationException if the static method cannot be found or accessed
     */
    public static MethodHandle bindBridgeStatic(final Class<?> owner, final String name, final MethodType type)
            throws ReflectiveOperationException {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        requireBridgeClass(owner);
        final MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
        return lookup.findStatic(owner, name, type);
    }

    private static void requireBridgeClass(final Class<?> owner) {
        if (!owner.getName().startsWith(BRIDGE_PACKAGE_PREFIX)) {
            throw new IllegalArgumentException(
                    "HostSlotRegistry bridge handle binding only permits dev.turboism.* classes: " + owner.getName());
        }
    }

    private static void validateKey(final String key) {
        Objects.requireNonNull(key, "key");
        if (key.isBlank()) {
            throw new IllegalArgumentException("Slot key must not be blank");
        }
    }
}
