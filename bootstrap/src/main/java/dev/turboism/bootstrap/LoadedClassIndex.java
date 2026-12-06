package dev.turboism.bootstrap;

import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * One enumeration of the JVM's loaded classes, indexed by binary name, so an install pass
 * resolves its targets without rescanning every loaded class per hook.
 *
 * <p>{@link Instrumentation#getAllLoadedClasses()} walks the global system dictionary on every
 * call. A launch installs dozens of hooks and most of them only need to know whether a handful of
 * reviewed owners are already defined, so one shared enumeration per install phase replaces one
 * full scan per hook.</p>
 *
 * <p>A snapshot is only valid while no code between the scan and the use can define a class the
 * pass looks for. {@link LoadedClassSnapshot} therefore drops the phase sample when a hook defines
 * a class the sample cannot answer for, and every phase pass starts from a fresh sample.</p>
 */
final class LoadedClassIndex {

    private static final int COLLISION_PAIR_SIZE = 2;

    private final Class<?>[] classes;
    private final Map<String, Object> byName;

    private LoadedClassIndex(final Class<?>[] classes) {
        this.classes = classes;
        this.byName = index(classes);
    }

    /**
     * Captures the currently loaded classes.
     *
     * @param instrumentation the instrumentation to enumerate through
     * @return the snapshot for this pass
     */
    static LoadedClassIndex snapshot(final Instrumentation instrumentation) {
        return new LoadedClassIndex(instrumentation.getAllLoadedClasses());
    }

    /**
     * Indexes loaded classes by binary name while storing unique names directly as {@link Class}
     * values, avoiding per-class list wrappers and defensive map copies.
     */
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
     * Returns the loaded classes that {@code filter} accepts under {@code loader}.
     *
     * @param loader the defining loader every accepted class must have
     * @param filter additional acceptance test, such as an owner-name check
     * @return the accepted classes in enumeration order
     */
    List<Class<?>> select(final ClassLoader loader, final Predicate<Class<?>> filter) {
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
     * loader is {@code loader}, for a caller that must transform each of them.
     *
     * @param binaryNames the binary class names to look for
     * @param loader the defining loader every returned class must have
     * @return the matching classes, in the iteration order of {@code binaryNames}
     */
    List<Class<?>> select(final Collection<String> binaryNames, final ClassLoader loader) {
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
    boolean containsName(final String binaryName) {
        return byName.containsKey(binaryName);
    }

    /**
     * Reports whether {@code loader} defines a class with the exact binary name.
     *
     * @param binaryName the binary class name to look for
     * @param loader the defining loader to match
     * @return {@code true} when that loader already defined the name
     */
    boolean containsName(final String binaryName, final ClassLoader loader) {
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
    List<Class<?>> named(final String binaryName) {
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
    int size() {
        return classes.length;
    }

    /**
     * @return every class of the enumeration, including {@code null} entries the JVM may report
     */
    Class<?>[] all() {
        return classes.clone();
    }
}
