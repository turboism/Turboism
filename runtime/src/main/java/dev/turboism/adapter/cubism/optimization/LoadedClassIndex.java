package dev.turboism.adapter.cubism.optimization;

import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * One enumeration of the JVM's loaded classes, indexed by binary name, so an install pass
 * resolves its targets without rescanning every loaded class per hook.
 *
 * <p>{@link Instrumentation#getAllLoadedClasses()} walks the global system dictionary on every
 * call. When invoked with an {@link Instrumentation} implementing {@link SnapshotAware} during an
 * active install phase, {@link #snapshot(Instrumentation)} reuses that phase's shared snapshot
 * instead of scanning the JVM again.</p>
 */
public final class LoadedClassIndex {

    private static final int COLLISION_PAIR_SIZE = 2;

    /**
     * Optional capability implemented by phase-scoped {@link Instrumentation} wrappers that share
     * one loaded-class snapshot across all hooks of an install phase.
     */
    public interface SnapshotAware {

        /**
         * @return the active phase's shared {@link LoadedClassIndex}, or {@code null} when no
         *     shared phase snapshot is active
         */
        LoadedClassIndex sharedLoadedClassIndex();
    }

    private final Class<?>[] classes;
    private final Map<String, Object> byName;
    private volatile ExtraEntries extra = ExtraEntries.EMPTY;

    private LoadedClassIndex(final Class<?>[] classes) {
        this.classes = classes;
        this.byName = index(classes);
    }

    /**
     * Returns the active phase's shared snapshot when {@code instrumentation} provides one, or
     * captures a fresh enumeration of the JVM's currently loaded classes.
     *
     * @param instrumentation the instrumentation to resolve or enumerate through
     * @return the loaded-class index
     */
    public static LoadedClassIndex snapshot(final Instrumentation instrumentation) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        if (instrumentation instanceof SnapshotAware aware) {
            final LoadedClassIndex shared = aware.sharedLoadedClassIndex();
            if (shared != null) {
                return shared;
            }
        }
        return captureFresh(instrumentation);
    }

    /**
     * Unconditionally captures a fresh enumeration of the JVM's currently loaded classes.
     *
     * @param instrumentation the instrumentation to enumerate through
     * @return a newly sampled index
     */
    public static LoadedClassIndex captureFresh(final Instrumentation instrumentation) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        return new LoadedClassIndex(instrumentation.getAllLoadedClasses());
    }

    private static Map<String, Object> index(final Class<?>[] classes) {
        final int capacity = Math.max(16, (classes.length * 4) / 3 + 1);
        final Map<String, Object> names = new HashMap<>(capacity);
        for (final Class<?> loaded : classes) {
            if (loaded == null) {
                continue;
            }
            final String binaryName = loaded.getName();
            final Object existing = names.putIfAbsent(binaryName, loaded);
            if (existing == null) {
                continue;
            }
            if (existing instanceof Class<?> single) {
                names.put(binaryName, new Class<?>[] {single, loaded});
            } else {
                final Class<?>[] prior = (Class<?>[]) existing;
                final Class<?>[] grown = Arrays.copyOf(prior, prior.length + 1);
                grown[prior.length] = loaded;
                names.put(binaryName, grown);
            }
        }
        return names;
    }

    /**
     * Incrementally merges any classes from {@code types} that are not already present in this
     * index for their {@code (name, classLoader)} pair, avoiding a full
     * {@link Instrumentation#getAllLoadedClasses()} re-enumeration during an active install phase.
     *
     * @param types newly loaded or observed classes to merge into this snapshot
     * @return {@code true} if at least one missing class was added
     */
    public synchronized boolean mergeMissing(final Iterable<Class<?>> types) {
        if (types == null) {
            return false;
        }
        List<Class<?>> missing = null;
        for (final Class<?> type : types) {
            if (type == null) {
                continue;
            }
            final String name = type.getName();
            final ClassLoader loader = type.getClassLoader();
            if (containsName(name, loader)) {
                continue;
            }
            if (missing == null) {
                missing = new ArrayList<>();
            } else if (containsInList(missing, name, loader)) {
                continue;
            }
            missing.add(type);
        }
        if (missing == null || missing.isEmpty()) {
            return false;
        }
        final ExtraEntries current = this.extra;
        final int priorLength = current.classes.length;
        final Class<?>[] combined = Arrays.copyOf(current.classes, priorLength + missing.size());
        for (int i = 0; i < missing.size(); i++) {
            combined[priorLength + i] = missing.get(i);
        }
        this.extra = new ExtraEntries(combined, index(combined));
        return true;
    }

    private static boolean containsInList(
            final List<Class<?>> list, final String binaryName, final ClassLoader loader) {
        for (final Class<?> candidate : list) {
            if (candidate.getClassLoader() == loader && candidate.getName().equals(binaryName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the loaded classes that {@code filter} accepts under {@code loader}.
     *
     * @param loader the defining loader every accepted class must have
     * @param filter additional acceptance test, such as an owner-name check
     * @return the accepted classes in enumeration order
     */
    public List<Class<?>> select(final ClassLoader loader, final Predicate<Class<?>> filter) {
        final List<Class<?>> selected = new ArrayList<>();
        for (final Class<?> loaded : classes) {
            if (loaded != null && loaded.getClassLoader() == loader && filter.test(loaded)) {
                selected.add(loaded);
            }
        }
        final ExtraEntries currentExtra = this.extra;
        if (currentExtra.classes.length > 0) {
            for (final Class<?> loaded : currentExtra.classes) {
                if (loaded != null && loaded.getClassLoader() == loader && filter.test(loaded)) {
                    selected.add(loaded);
                }
            }
        }
        return selected;
    }

    /**
     * Returns the loaded classes whose binary name is in {@code binaryNames} and whose defining
     * loader is {@code loader}.
     *
     * @param binaryNames the binary class names to look for
     * @param loader the defining loader every returned class must have
     * @return the matching classes, in the iteration order of {@code binaryNames}
     */
    public List<Class<?>> select(final Collection<String> binaryNames, final ClassLoader loader) {
        final List<Class<?>> selected = new ArrayList<>(binaryNames.size());
        final ExtraEntries currentExtra = this.extra;
        final boolean hasExtra = !currentExtra.byName.isEmpty();
        for (final String binaryName : binaryNames) {
            collectMatchingLoader(byName.get(binaryName), loader, selected);
            if (hasExtra) {
                collectMatchingLoader(currentExtra.byName.get(binaryName), loader, selected);
            }
        }
        return selected;
    }

    private static void collectMatchingLoader(
            final Object entry, final ClassLoader loader, final List<Class<?>> selected) {
        if (entry instanceof Class<?> single) {
            if (single.getClassLoader() == loader) {
                selected.add(single);
            }
        } else if (entry instanceof Class<?>[] multiple) {
            for (final Class<?> loaded : multiple) {
                if (loaded.getClassLoader() == loader) {
                    selected.add(loaded);
                }
            }
        }
    }

    /**
     * Reports whether any loaded class has the exact binary name, whatever its loader.
     *
     * @param binaryName the binary class name to look for
     * @return {@code true} when that name is already defined
     */
    public boolean containsName(final String binaryName) {
        if (byName.containsKey(binaryName)) {
            return true;
        }
        final ExtraEntries currentExtra = this.extra;
        return !currentExtra.byName.isEmpty() && currentExtra.byName.containsKey(binaryName);
    }

    /**
     * Reports whether {@code loader} defines a class with the exact binary name.
     *
     * @param binaryName the binary class name to look for
     * @param loader the defining loader to match
     * @return {@code true} when that loader already defined the name
     */
    public boolean containsName(final String binaryName, final ClassLoader loader) {
        if (matchesLoader(byName.get(binaryName), loader)) {
            return true;
        }
        final ExtraEntries currentExtra = this.extra;
        return !currentExtra.byName.isEmpty() && matchesLoader(currentExtra.byName.get(binaryName), loader);
    }

    private static boolean matchesLoader(final Object entry, final ClassLoader loader) {
        if (entry instanceof Class<?> single) {
            return single.getClassLoader() == loader;
        }
        if (entry instanceof Class<?>[] multiple) {
            for (final Class<?> loaded : multiple) {
                if (loaded.getClassLoader() == loader) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * @param binaryName the binary class name to look for
     * @return every loaded class with that name, in enumeration order
     */
    public List<Class<?>> named(final String binaryName) {
        final Object baseEntry = byName.get(binaryName);
        final ExtraEntries currentExtra = this.extra;
        final Object extraEntry = currentExtra.byName.isEmpty() ? null : currentExtra.byName.get(binaryName);
        if (baseEntry == null && extraEntry == null) {
            return List.of();
        }
        if (extraEntry == null) {
            return entryToList(baseEntry);
        }
        if (baseEntry == null) {
            return entryToList(extraEntry);
        }
        final List<Class<?>> combined = new ArrayList<>(entryToList(baseEntry));
        combined.addAll(entryToList(extraEntry));
        return List.copyOf(combined);
    }

    private static List<Class<?>> entryToList(final Object entry) {
        if (entry instanceof Class<?> single) {
            return List.of(single);
        }
        final Class<?>[] multiple = (Class<?>[]) entry;
        return multiple.length == COLLISION_PAIR_SIZE ? List.of(multiple[0], multiple[1]) : List.of(multiple);
    }

    /** @return the enumeration size this snapshot was built from, including incrementally merged classes */
    public int size() {
        return classes.length + extra.classes.length;
    }

    /**
     * @return every class of the enumeration, including {@code null} entries the JVM may report
     *     and any incrementally merged classes
     */
    public Class<?>[] all() {
        final ExtraEntries currentExtra = this.extra;
        if (currentExtra.classes.length == 0) {
            return classes.clone();
        }
        final Class<?>[] merged = Arrays.copyOf(classes, classes.length + currentExtra.classes.length);
        System.arraycopy(currentExtra.classes, 0, merged, classes.length, currentExtra.classes.length);
        return merged;
    }

    private record ExtraEntries(Class<?>[] classes, Map<String, Object> byName) {
        private static final ExtraEntries EMPTY = new ExtraEntries(new Class<?>[0], Map.of());
    }
}
