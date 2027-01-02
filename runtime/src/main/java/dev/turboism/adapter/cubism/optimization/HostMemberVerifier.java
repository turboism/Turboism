package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import dev.turboism.mapping.verification.jar.StaticSelectorVerifier;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;

/**
 * Proves that a reviewed host member still exists with its exact JVM descriptor before a weave
 * rewrites the class that declares it.
 *
 * <p>Presence, not invocation. The reviewed contract already pins the member's descriptor, so a
 * weave that cannot find it must fail closed instead of installing against a different host. The
 * lookup policy is the one {@link HostHandles} documents: exact descriptor over the declaring
 * class hierarchy first, then the public surface. Finding goes through {@code MethodHandleCache},
 * and opening goes through {@link HostHandles#unreflect(java.lang.reflect.Method)}, so a hook and its bridge never
 * disagree about what "the reviewed member" means.</p>
 *
 * <p>A refusal names the declaration that went missing, because an install that fails here is
 * reported to the operator as a host-contract mismatch rather than as a silent no-op.</p>
 */
public final class HostMemberVerifier {

    /** Separator between an owner and its member in a refusal message. */
    private static final String MEMBER_SEPARATOR = ".";

    /** Separator between a field name and its type descriptor in a refusal message. */
    private static final String FIELD_SEPARATOR = ":";

    private HostMemberVerifier() {}

    /**
     * Requires {@code owner.name+descriptor} to exist as a method and to be openable under the
     * shared host lookup policy.
     *
     * @param owner the class the reviewed contract names as the declaring owner
     * @param name the exact method name
     * @param descriptor the exact JVM method descriptor
     * @throws HostHandles.HostMemberRefused when the member is absent or its module is closed
     * @throws NoSuchMethodException when no member of the owner carries that exact descriptor
     */
    public static void requireMethod(final Class<?> owner, final String name, final String descriptor)
            throws ReflectiveOperationException {
        HostHandles.requireMethod(owner, name, descriptor);
    }

    /**
     * Requires {@code owner.name:descriptor} to exist as a field declared by {@code owner}.
     *
     * @param owner the class the reviewed contract names as the declaring owner
     * @param name the exact field name
     * @param descriptor the exact JVM field type descriptor
     * @throws HostHandles.HostMemberRefused when {@code owner} declares no such field
     * @throws NoSuchFieldException when the field exists with another type
     */
    public static void requireField(final Class<?> owner, final String name, final String descriptor)
            throws ReflectiveOperationException {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        final HostHandles.HostField field = HostHandles.field(owner, name);
        if (!field.type().descriptorString().equals(descriptor)) {
            throw new NoSuchFieldException(owner.getName() + MEMBER_SEPARATOR + name + FIELD_SEPARATOR + descriptor);
        }
    }

    /**
     * Creates a static bytecode member inspector backed by {@code jar} and an optional resource
     * fallback loader. The inspector reads raw {@code .class} bytes via {@link ArtifactJarSession}
     * without defining or loading any {@link Class} objects into the JVM.
     *
     * @param jar the admitted host JAR opened for this verification pass
     * @param fallbackLoader optional class loader used only via {@code getResourceAsStream} for
     *     superclasses or dependencies outside {@code jar} (such as JDK or secondary host JARs)
     * @return a reusable bytecode member inspector caching parsed class headers for this pass
     */
    public static BytecodeInspector bytecodeInspector(final JarFile jar, final ClassLoader fallbackLoader) {
        return new BytecodeInspector(jar, fallbackLoader);
    }

    /**
     * Requires {@code ownerInternalName.name+descriptor} to exist in the static bytecode hierarchy
     * of {@code ownerInternalName} without loading any {@link Class} object.
     *
     * @param jar the admitted host JAR
     * @param fallbackLoader optional resource fallback loader for JDK or secondary-JAR dependencies
     * @param ownerInternalName JVM internal name of the declaring or inheriting owner class
     * @param name the exact method name
     * @param descriptor the exact JVM method descriptor
     * @throws IOException when reading class bytes fails
     * @throws NoSuchMethodException when no accessible method in the hierarchy matches the exact
     *     name and descriptor
     */
    public static void requireMethod(
            final JarFile jar,
            final ClassLoader fallbackLoader,
            final String ownerInternalName,
            final String name,
            final String descriptor)
            throws IOException, NoSuchMethodException {
        bytecodeInspector(jar, fallbackLoader).requireMethod(ownerInternalName, name, descriptor);
    }

    /**
     * Requires {@code ownerInternalName.name:descriptor} to exist in the static bytecode hierarchy
     * of {@code ownerInternalName} without loading any {@link Class} object.
     *
     * @param jar the admitted host JAR
     * @param fallbackLoader optional resource fallback loader for JDK or secondary-JAR dependencies
     * @param ownerInternalName JVM internal name of the declaring or inheriting owner class
     * @param name the exact field name
     * @param descriptor the exact JVM field type descriptor
     * @throws IOException when reading class bytes fails
     * @throws NoSuchFieldException when no field with that exact name and descriptor exists
     */
    public static void requireField(
            final JarFile jar,
            final ClassLoader fallbackLoader,
            final String ownerInternalName,
            final String name,
            final String descriptor)
            throws IOException, NoSuchFieldException {
        bytecodeInspector(jar, fallbackLoader).requireField(ownerInternalName, name, descriptor);
    }

    /**
     * Static bytecode member verifier backed by {@link ArtifactJarSession} and
     * {@link StaticSelectorVerifier#parseClassMetadata(byte[])}.
     *
     * <p>Parses only class headers, field declarations, and method descriptors directly from raw
     * classfile bytes, caching each inspected class for the lifetime of one preparation pass so
     * multi-member checks never re-parse the same class bytes and never trigger JVM class loading
     * or reflective constant-pool resolution.</p>
     */
    public static final class BytecodeInspector {

        private static final String CLASS_SUFFIX = ".class";
        private static final String INIT_METHOD = "<init>";
        private static final String CLINIT_METHOD = "<clinit>";

        private final JarFile jar;
        private final ClassLoader fallbackLoader;
        private final Map<String, StaticSelectorVerifier.ClassMetadata> jarMetadataCache;
        private final Map<String, StaticSelectorVerifier.ClassMetadata> fallbackCache = new ConcurrentHashMap<>();
        private final Set<String> missingClasses = ConcurrentHashMap.newKeySet();

        private BytecodeInspector(final JarFile jar, final ClassLoader fallbackLoader) {
            this.jar = Objects.requireNonNull(jar, "jar");
            this.fallbackLoader = fallbackLoader;
            this.jarMetadataCache = ArtifactJarSession.metadataCache(this.jar);
        }

        /**
         * Verifies that {@code ownerInternalName} or one of its superclasses/interfaces declares a
         * method with exact {@code name} and {@code descriptor}.
         *
         * @param ownerInternalName JVM internal name of the owner class
         * @param name exact method name
         * @param descriptor exact JVM method descriptor
         * @throws IOException when reading class bytes fails
         * @throws NoSuchMethodException when no matching accessible method is found
         */
        public void requireMethod(final String ownerInternalName, final String name, final String descriptor)
                throws IOException, NoSuchMethodException {
            Objects.requireNonNull(ownerInternalName, "ownerInternalName");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
            final StaticSelectorVerifier.ClassMetadata root = inspect(ownerInternalName);
            if (root == null) {
                throw new NoSuchMethodException(toBinaryName(ownerInternalName) + MEMBER_SEPARATOR + name + descriptor);
            }
            final Set<String> visitedInterfaces = new HashSet<>();
            final Deque<String> interfaceQueue = new ArrayDeque<>();
            String currentName = ownerInternalName;
            final Set<String> visitedClasses = new HashSet<>();
            while (currentName != null && visitedClasses.add(currentName)) {
                final StaticSelectorVerifier.ClassMetadata members =
                        currentName.equals(ownerInternalName) ? root : inspect(currentName);
                if (members == null) {
                    break;
                }
                if (hasMethod(members, name, descriptor, isJdkInternalName(currentName))) {
                    return;
                }
                for (final String iface : members.interfaces()) {
                    if (visitedInterfaces.add(iface)) {
                        interfaceQueue.addLast(iface);
                    }
                }
                currentName = members.superName();
            }
            while (!interfaceQueue.isEmpty()) {
                final String ifaceName = interfaceQueue.removeFirst();
                final StaticSelectorVerifier.ClassMetadata ifaceMembers = inspect(ifaceName);
                if (ifaceMembers == null) {
                    continue;
                }
                if (hasMethod(ifaceMembers, name, descriptor, isJdkInternalName(ifaceName))) {
                    return;
                }
                for (final String superIface : ifaceMembers.interfaces()) {
                    if (visitedInterfaces.add(superIface)) {
                        interfaceQueue.addLast(superIface);
                    }
                }
            }
            throw new NoSuchMethodException(toBinaryName(ownerInternalName) + MEMBER_SEPARATOR + name + descriptor);
        }

        /**
         * Verifies that {@code ownerInternalName} or one of its superclasses declares a field with
         * exact {@code name} and {@code descriptor}.
         *
         * @param ownerInternalName JVM internal name of the owner class
         * @param name exact field name
         * @param descriptor exact JVM field type descriptor
         * @throws IOException when reading class bytes fails
         * @throws NoSuchFieldException when the field is absent or carries a different descriptor
         */
        public void requireField(final String ownerInternalName, final String name, final String descriptor)
                throws IOException, NoSuchFieldException {
            Objects.requireNonNull(ownerInternalName, "ownerInternalName");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
            final StaticSelectorVerifier.ClassMetadata root = inspect(ownerInternalName);
            if (root == null) {
                throw new NoSuchFieldException(
                        toBinaryName(ownerInternalName) + MEMBER_SEPARATOR + name + FIELD_SEPARATOR + descriptor);
            }
            String currentName = ownerInternalName;
            final Set<String> visitedClasses = new HashSet<>();
            while (currentName != null && visitedClasses.add(currentName)) {
                final StaticSelectorVerifier.ClassMetadata members =
                        currentName.equals(ownerInternalName) ? root : inspect(currentName);
                if (members == null) {
                    break;
                }
                final List<StaticSelectorVerifier.MemberMetadata> declaredFields =
                        members.fieldsByName().get(name);
                if (declaredFields != null && !declaredFields.isEmpty()) {
                    for (final StaticSelectorVerifier.MemberMetadata field : declaredFields) {
                        if (descriptor.equals(field.descriptor())) {
                            return;
                        }
                    }
                    throw new NoSuchFieldException(
                            toBinaryName(ownerInternalName) + MEMBER_SEPARATOR + name + FIELD_SEPARATOR + descriptor);
                }
                currentName = members.superName();
            }
            throw new NoSuchFieldException(
                    toBinaryName(ownerInternalName) + MEMBER_SEPARATOR + name + FIELD_SEPARATOR + descriptor);
        }

        /**
         * Verifies that {@code subclassInternalName} is a {@code final} direct subclass of
         * {@code expectedSuperInternalName}.
         *
         * @param subclassInternalName JVM internal name of the subclass
         * @param expectedSuperInternalName JVM internal name of the expected direct superclass
         * @param errorPrefix prefix for the exception message when the invariant fails
         * @throws IOException when reading class bytes fails
         * @throws IllegalStateException when the class is missing, not final, or has another superclass
         */
        public void requireFinalSubclass(
                final String subclassInternalName, final String expectedSuperInternalName, final String errorPrefix)
                throws IOException {
            Objects.requireNonNull(subclassInternalName, "subclassInternalName");
            Objects.requireNonNull(expectedSuperInternalName, "expectedSuperInternalName");
            Objects.requireNonNull(errorPrefix, "errorPrefix");
            final StaticSelectorVerifier.ClassMetadata members = inspect(subclassInternalName);
            if (members == null
                    || !expectedSuperInternalName.equals(members.superName())
                    || (members.accessFlags() & Modifier.FINAL) == 0) {
                throw new IllegalStateException(errorPrefix + toBinaryName(subclassInternalName));
            }
        }

        /**
         * Verifies that {@code internalName} exists and carries the {@code final} modifier.
         *
         * @param internalName JVM internal name of the class
         * @param errorPrefix prefix for the exception message when the invariant fails
         * @throws IOException when reading class bytes fails
         * @throws IllegalStateException when the class is missing or not final
         */
        public void requireFinal(final String internalName, final String errorPrefix) throws IOException {
            Objects.requireNonNull(internalName, "internalName");
            Objects.requireNonNull(errorPrefix, "errorPrefix");
            final StaticSelectorVerifier.ClassMetadata members = inspect(internalName);
            if (members == null || (members.accessFlags() & Modifier.FINAL) == 0) {
                throw new IllegalStateException(errorPrefix + toBinaryName(internalName));
            }
        }

        private StaticSelectorVerifier.ClassMetadata inspect(final String internalName) throws IOException {
            final StaticSelectorVerifier.ClassMetadata cached = jarMetadataCache.get(internalName);
            if (cached != null) {
                return cached;
            }
            final StaticSelectorVerifier.ClassMetadata fallbackCached = fallbackCache.get(internalName);
            if (fallbackCached != null) {
                return fallbackCached;
            }
            if (missingClasses.contains(internalName)) {
                return null;
            }
            final StaticSelectorVerifier.ClassMetadata fromJar = inspectFromJar(internalName);
            if (fromJar != null) {
                return fromJar;
            }
            final byte[] fallbackBytes = readFallbackBytes(internalName);
            if (fallbackBytes == null) {
                missingClasses.add(internalName);
                return null;
            }
            final StaticSelectorVerifier.ClassMetadata parsed =
                    StaticSelectorVerifier.parseClassMetadata(fallbackBytes);
            final StaticSelectorVerifier.ClassMetadata existing = fallbackCache.putIfAbsent(internalName, parsed);
            return existing != null ? existing : parsed;
        }

        private StaticSelectorVerifier.ClassMetadata inspectFromJar(final String internalName) throws IOException {
            try {
                return jarMetadataCache.computeIfAbsent(internalName, key -> {
                    try {
                        final byte[] bytes = ArtifactJarSession.readClassBytesReadOnly(jar, key + CLASS_SUFFIX);
                        if (bytes == null) {
                            return null;
                        }
                        final StaticSelectorVerifier.ClassMetadata parsed =
                                StaticSelectorVerifier.parseClassMetadata(bytes);
                        if (!key.equals(parsed.internalName())) {
                            throw new IOException("Class entry name does not match class metadata owner");
                        }
                        return parsed;
                    } catch (IOException ioe) {
                        throw new UncheckedIOException(ioe);
                    }
                });
            } catch (UncheckedIOException wrapped) {
                throw wrapped.getCause();
            }
        }

        private byte[] readFallbackBytes(final String internalName) throws IOException {
            final String entryName = internalName + CLASS_SUFFIX;
            if (fallbackLoader != null) {
                try (InputStream stream = fallbackLoader.getResourceAsStream(entryName)) {
                    if (stream != null) {
                        return stream.readAllBytes();
                    }
                }
            }
            try (InputStream systemStream = ClassLoader.getSystemResourceAsStream(entryName)) {
                if (systemStream != null) {
                    return systemStream.readAllBytes();
                }
            }
            return null;
        }

        private static boolean hasMethod(
                final StaticSelectorVerifier.ClassMetadata members,
                final String name,
                final String descriptor,
                final boolean jdkOwner) {
            if (INIT_METHOD.equals(name) || CLINIT_METHOD.equals(name)) {
                return false;
            }
            final List<StaticSelectorVerifier.MemberMetadata> candidates =
                    members.methodsByName().get(name);
            if (candidates == null || candidates.isEmpty()) {
                return false;
            }
            for (final StaticSelectorVerifier.MemberMetadata candidate : candidates) {
                if (descriptor.equals(candidate.descriptor())
                        && (!jdkOwner || (candidate.accessFlags() & Modifier.PUBLIC) != 0)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean isJdkInternalName(final String internalName) {
            return internalName.startsWith("java/")
                    || internalName.startsWith("javax/")
                    || internalName.startsWith("jdk/")
                    || internalName.startsWith("sun/")
                    || internalName.startsWith("com/sun/");
        }

        private static String toBinaryName(final String internalName) {
            return internalName.replace('/', '.');
        }
    }
}
