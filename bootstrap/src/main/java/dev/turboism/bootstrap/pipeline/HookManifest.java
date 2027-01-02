package dev.turboism.bootstrap.pipeline;

import dev.turboism.bootstrap.policy.DeclarativeHookContributor;
import dev.turboism.bootstrap.policy.DeclarativeHooks;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Loads the declarative install-time hook manifest from {@code META-INF/turboism/hooks}.
 *
 * <p>The manifest is a plain-text seed list with one entry per line, optionally partitioned by
 * {@code [PREMAIN]}, {@code [HOST_RESOLVED]}, and {@code [RUNTIME_STARTED]} section headers. An
 * entry is either a fully-qualified {@link HookContributor} class name or a {@code @} token that
 * names a {@link DeclarativeHooks.DeclarativeHook} entry. {@code #} comments and blank lines are
 * allowed. Coexistence is deliberate: an unmigrated family keeps its contributor class, and a
 * migrated family declares one token instead of a class per install.</p>
 *
 * <p>Partitioned loading lets {@code premain} parse the text manifest and instantiate only the
 * {@link HookContributor.Phase#PREMAIN} entries without loading non-{@code PREMAIN} contributor
 * classes or triggering {@link DeclarativeHooks} service discovery, while deferring the remaining
 * phases and global duplicate-identity validation to the asynchronous bootstrap thread.</p>
 *
 * <p>Loading is fail-closed. A missing manifest, a malformed line or phase header, a duplicate
 * entry, a phase mismatch between section header and {@link HookContributor#phase()}, an unknown
 * declarative token, an unloadable class, a class that does not implement {@link HookContributor},
 * or two entries that report under the same hook identity reject the whole manifest, and no
 * subsequent hook is installed. A duplicate identity check matters because two contributors with
 * one report id would silently overwrite each other's installation outcome.</p>
 */
public final class HookManifest {

    /** Classpath resource path of the packaged hook contributor manifest. */
    public static final String RESOURCE = "META-INF/turboism/hooks";

    /** Prefix that marks a manifest line as a {@link DeclarativeHooks} token instead of a class name. */
    public static final String DECLARATIVE_PREFIX = "@";

    private static final Pattern CLASS_NAME = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+");

    private static final Pattern DECLARATIVE_TOKEN = Pattern.compile("[a-z][a-z0-9-]*");

    private HookManifest() {}

    /**
     * Parses {@code META-INF/turboism/hooks} without loading any contributor class or initializing
     * {@link DeclarativeHooks}.
     *
     * @param loader the class loader that owns the agent classes, or {@code null} when the agent runs
     *     on the bootstrap class path
     * @return the parsed manifest ready for phased loading
     * @throws HookManifestException when the manifest is missing, empty, or syntactically invalid
     */
    public static Parsed parse(final ClassLoader loader) throws HookManifestException {
        return new Parsed(readRawEntries(loader));
    }

    /**
     * Loads and instantiates every declared contributor, in manifest order.
     *
     * @param loader the class loader that owns the agent classes, or {@code null} when the agent runs
     *     on the bootstrap class path
     * @return the contributors in manifest order; never {@code null}
     * @throws HookManifestException when the manifest is missing or invalid
     */
    public static List<HookContributor> load(final ClassLoader loader) throws HookManifestException {
        return parse(loader).loadAll(loader, List.of());
    }

    /**
     * Rejects a manifest whose entries report under one hook identity: two contributors with one
     * report id would silently overwrite each other's installation outcome.
     *
     * @param contributors the contributors in manifest order
     * @throws HookManifestException when two contributors share a report id
     */
    public static void requireDistinctIdentities(final List<HookContributor> contributors)
            throws HookManifestException {
        final Set<String> identities = new LinkedHashSet<>();
        for (final HookContributor contributor : contributors) {
            if (!identities.add(contributor.id())) {
                throw new HookManifestException(
                        "hook manifest declares a duplicate hook identity: " + contributor.id());
            }
        }
    }

    // The distributed agent declares Boot-Class-Path, so its classes (and this
    // manifest reader) have no defining loader. The -javaagent jar is also on
    // the system class path, which carries the same manifest resource.
    private static InputStream openManifest(final ClassLoader loader) {
        if (loader != null) {
            return loader.getResourceAsStream(RESOURCE);
        }
        return ClassLoader.getSystemResourceAsStream(RESOURCE);
    }

    private static List<RawEntry> readRawEntries(final ClassLoader loader) throws HookManifestException {
        final Set<String> declared = new LinkedHashSet<>();
        final List<RawEntry> entries = new ArrayList<>();
        HookContributor.Phase currentPhase = null;
        try (InputStream stream = openManifest(loader)) {
            if (stream == null) {
                throw new HookManifestException("hook manifest is missing: " + RESOURCE);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                int lineNumber = 0;
                while ((line = reader.readLine()) != null) {
                    lineNumber++;
                    final String entry = line.trim();
                    if (entry.isEmpty() || entry.startsWith("#")) {
                        continue;
                    }
                    if (entry.startsWith("[")) {
                        currentPhase = parsePhaseHeader(lineNumber, entry);
                        continue;
                    }
                    if (!declared.add(entry)) {
                        throw new HookManifestException("hook manifest declares a duplicate entry: " + entry);
                    }
                    entries.add(parseRaw(lineNumber, entry, currentPhase));
                }
            }
        } catch (IOException failure) {
            throw new HookManifestException("hook manifest could not be read", failure);
        }
        if (entries.isEmpty()) {
            throw new HookManifestException("hook manifest declares no contributors");
        }
        return List.copyOf(entries);
    }

    private static HookContributor.Phase parsePhaseHeader(final int lineNumber, final String entry)
            throws HookManifestException {
        if (!entry.endsWith("]") || entry.length() < 3) {
            throw new HookManifestException(
                    "hook manifest line " + lineNumber + " is not a valid phase header: " + entry);
        }
        final String phaseName = entry.substring(1, entry.length() - 1).trim();
        try {
            return HookContributor.Phase.valueOf(phaseName);
        } catch (IllegalArgumentException failure) {
            throw new HookManifestException(
                    "hook manifest line " + lineNumber + " names an unknown phase header: " + entry);
        }
    }

    private static RawEntry parseRaw(
            final int lineNumber, final String entry, final HookContributor.Phase declaredPhase)
            throws HookManifestException {
        if (!entry.startsWith(DECLARATIVE_PREFIX)) {
            if (!CLASS_NAME.matcher(entry).matches()) {
                throw new HookManifestException("hook manifest line " + lineNumber + " is not a class name: " + entry);
            }
            return new RawEntry.ClassEntry(lineNumber, entry, declaredPhase);
        }
        final String token = entry.substring(DECLARATIVE_PREFIX.length());
        if (!DECLARATIVE_TOKEN.matcher(token).matches()) {
            throw new HookManifestException(
                    "hook manifest line " + lineNumber + " is not a declarative hook token: " + entry);
        }
        if (declaredPhase != null && declaredPhase != HookContributor.Phase.HOST_RESOLVED) {
            throw new HookManifestException("hook manifest line " + lineNumber
                    + " declares a declarative hook outside HOST_RESOLVED: " + entry);
        }
        return new RawEntry.DeclarativeEntry(lineNumber, token, declaredPhase);
    }

    private static HookContributor instantiate(final ClassLoader loader, final RawEntry.ClassEntry entry)
            throws HookManifestException {
        final HookContributor contributor = instantiate(loader, entry.className());
        if (entry.declaredPhase() != null && contributor.phase() != entry.declaredPhase()) {
            throw new HookManifestException("hook manifest line " + entry.lineNumber() + " declares "
                    + entry.className() + " under [" + entry.declaredPhase() + "] but contributor reports "
                    + contributor.phase());
        }
        return contributor;
    }

    private static HookContributor resolveDeclarative(final RawEntry.DeclarativeEntry entry)
            throws HookManifestException {
        final DeclarativeHooks.DeclarativeHook hook = DeclarativeHooks.byKey(entry.token())
                .orElseThrow(() -> new HookManifestException("hook manifest line " + entry.lineNumber()
                        + " names an unknown declarative hook: " + DECLARATIVE_PREFIX + entry.token()));
        final HookContributor contributor = DeclarativeHookContributor.of(hook);
        if (entry.declaredPhase() != null && contributor.phase() != entry.declaredPhase()) {
            throw new HookManifestException("hook manifest line " + entry.lineNumber() + " declares "
                    + DECLARATIVE_PREFIX + entry.token() + " under [" + entry.declaredPhase()
                    + "] but contributor reports " + contributor.phase());
        }
        return contributor;
    }

    private static HookContributor instantiate(final ClassLoader loader, final String className)
            throws HookManifestException {
        final Class<?> type;
        try {
            type = HostClassCache.load(loader, className, false);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new HookManifestException("hook contributor class is unavailable: " + className, failure);
        }
        if (!HookContributor.class.isAssignableFrom(type)) {
            throw new HookManifestException("hook contributor does not implement HookContributor: " + className);
        }
        final Constructor<?> constructor;
        try {
            constructor = HostHandleBinder.declaredConstructorMember(type);
        } catch (NoSuchMethodException failure) {
            throw new HookManifestException("hook contributor lacks a no-arg constructor: " + className, failure);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new HookManifestException("hook contributor could not be instantiated: " + className, failure);
        }
        try {
            return (HookContributor) HostHandleBinder.newInstance(constructor);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new HookManifestException("hook contributor could not be instantiated: " + className, failure);
        }
    }

    /**
     * Syntactically validated manifest entries ready for phased lazy loading.
     *
     * <p>{@link #loadPremain(ClassLoader)} instantiates only {@link HookContributor.Phase#PREMAIN}
     * entries without loading non-{@code PREMAIN} classes or touching {@link DeclarativeHooks}.
     * {@link #loadAll(ClassLoader, List)} reuses already-instantiated {@code PREMAIN} instances,
     * resolves all remaining entries, and enforces global distinct-identity validation.</p>
     */
    public static final class Parsed {
        private final List<RawEntry> entries;

        private Parsed(final List<RawEntry> entries) {
            this.entries = entries;
        }

        /**
         * Instantiates only the {@link HookContributor.Phase#PREMAIN} contributors declared in this
         * manifest. Non-{@code PREMAIN} class entries and {@code @} declarative entries are skipped
         * without class loading or {@link DeclarativeHooks} service discovery.
         *
         * @param loader the class loader that owns the agent classes, or {@code null} on bootstrap CP
         * @return the {@code PREMAIN} contributors in manifest order
         * @throws HookManifestException when a {@code PREMAIN} entry is invalid or shares an identity
         */
        public List<HookContributor> loadPremain(final ClassLoader loader) throws HookManifestException {
            final List<HookContributor> premain = new ArrayList<>();
            for (final RawEntry entry : entries) {
                if (entry instanceof RawEntry.ClassEntry classEntry) {
                    if (classEntry.declaredPhase() == HookContributor.Phase.PREMAIN) {
                        premain.add(instantiate(loader, classEntry));
                    } else if (classEntry.declaredPhase() == null) {
                        final HookContributor contributor = instantiate(loader, classEntry);
                        if (contributor.phase() == HookContributor.Phase.PREMAIN) {
                            premain.add(contributor);
                        }
                    }
                }
            }
            requireDistinctIdentities(premain);
            return List.copyOf(premain);
        }

        /**
         * Loads every contributor in manifest order, reusing already-instantiated contributors from
         * {@code alreadyLoaded} (matched by class name) so premain-installed instances preserve
         * their identity and state across phases.
         *
         * @param loader the class loader that owns the agent classes, or {@code null} on bootstrap CP
         * @param alreadyLoaded contributors already instantiated in an earlier phase
         * @return all contributors in manifest order with globally distinct identities
         * @throws HookManifestException when any entry is invalid, mismatches its phase, or collides on identity
         */
        public List<HookContributor> loadAll(final ClassLoader loader, final List<HookContributor> alreadyLoaded)
                throws HookManifestException {
            final Map<String, HookContributor> reusedByClass = new LinkedHashMap<>();
            for (final HookContributor existing : alreadyLoaded) {
                reusedByClass.put(existing.getClass().getName(), existing);
            }
            final List<HookContributor> contributors = new ArrayList<>(entries.size());
            for (final RawEntry entry : entries) {
                if (entry instanceof RawEntry.ClassEntry classEntry) {
                    final HookContributor reused = reusedByClass.get(classEntry.className());
                    if (reused != null) {
                        if (classEntry.declaredPhase() != null && reused.phase() != classEntry.declaredPhase()) {
                            throw new HookManifestException("hook manifest line " + classEntry.lineNumber()
                                    + " declares " + classEntry.className() + " under [" + classEntry.declaredPhase()
                                    + "] but contributor reports " + reused.phase());
                        }
                        contributors.add(reused);
                    } else {
                        contributors.add(instantiate(loader, classEntry));
                    }
                } else {
                    contributors.add(resolveDeclarative((RawEntry.DeclarativeEntry) entry));
                }
            }
            requireDistinctIdentities(contributors);
            return List.copyOf(contributors);
        }
    }

    /** One parsed manifest line prior to class loading or declarative registry resolution. */
    private sealed interface RawEntry {

        int lineNumber();

        HookContributor.Phase declaredPhase();

        /** @param className the fully-qualified contributor class the line names */
        record ClassEntry(int lineNumber, String className, HookContributor.Phase declaredPhase) implements RawEntry {}

        /** @param token the declarative registry key without the leading {@code @} */
        record DeclarativeEntry(int lineNumber, String token, HookContributor.Phase declaredPhase)
                implements RawEntry {}
    }

    /** Thrown when the hook manifest is missing, malformed, or fails validation. */
    public static final class HookManifestException extends Exception {
        HookManifestException(final String message) {
            super(message);
        }

        HookManifestException(final String message, final Throwable cause) {
            super(message, cause);
        }
    }
}
