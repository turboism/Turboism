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
        if (classes == null || classes.length == 0) {
            return Map.of();
        }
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
        for (final String binaryName : binaryNames) {
            final Object entry = byName.get(binaryName);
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
        return selected;
    }

    /**
     * Reports whether any loaded class has the exact binary name, whatever its loader.
     *
     * @param binaryName the binary class name to look for
     * @return {@code true} when that name is already defined
     */
    public boolean containsName(final String binaryName) {
        return byName.containsKey(binaryName);
    }

    /**
     * Reports whether {@code loader} defines a class with the exact binary name.
     *
     * @param binaryName the binary class name to look for
     * @param loader the defining loader to match
     * @return {@code true} when that loader already defined the name
     */
    public boolean containsName(final String binaryName, final ClassLoader loader) {
        final Object entry = byName.get(binaryName);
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
        final Object entry = byName.get(binaryName);
        if (entry == null) {
            return List.of();
        }
        if (entry instanceof Class<?> single) {
            return List.of(single);
        }
        final Class<?>[] multiple = (Class<?>[]) entry;
        return multiple.length == COLLISION_PAIR_SIZE ? List.of(multiple[0], multiple[1]) : List.of(multiple);
    }

    /** @return the enumeration size this snapshot was built from */
    public int size() {
        return classes.length;
    }

    /**
     * @return every class of the enumeration, including {@code null} entries the JVM may report
     */
    public Class<?>[] all() {
        return classes.clone();
    }
}
