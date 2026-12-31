package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.mapping.verification.ArtifactJarSession;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Proves that a reviewed host member still exists with its exact JVM descriptor before a weave
 * rewrites the class that declares it.
 *
 * <p>Presence, not invocation. The reviewed contract already pins the member's descriptor, so a
 * weave that cannot find it must fail closed instead of installing against a different host. The
 * lookup policy is the one {@link HostHandles} documents: exact descriptor over the declaring
 * class hierarchy first, then the public surface. Finding goes through {@link MethodHandleCache},
 * and opening goes through {@link HostHandles#unreflect(Method)}, so a hook and its bridge never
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
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        HostHandles.unreflect(find(owner, name, descriptor));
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
     * Static bytecode member verifier backed by {@link ArtifactJarSession}.
     *
     * <p>Parses only class headers, field declarations, and method descriptors via ASM
     * ({@code SKIP_CODE | SKIP_DEBUG | SKIP_FRAMES}), caching each inspected class for the lifetime
     * of one preparation pass so multi-member checks never re-parse the same class bytes and never
     * trigger JVM class loading or reflective constant-pool resolution.</p>
     */
    public static final class BytecodeInspector {

        private static final String CLASS_SUFFIX = ".class";
        private static final String INIT_METHOD = "<init>";
        private static final String CLINIT_METHOD = "<clinit>";

        private final JarFile jar;
        private final ClassLoader fallbackLoader;
        private final Map<String, ClassMembers> cache = new HashMap<>();

        private BytecodeInspector(final JarFile jar, final ClassLoader fallbackLoader) {
            this.jar = Objects.requireNonNull(jar, "jar");
            this.fallbackLoader = fallbackLoader;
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
            final ClassMembers root = inspect(ownerInternalName);
            if (root == null) {
                throw new NoSuchMethodException(toBinaryName(ownerInternalName) + MEMBER_SEPARATOR + name + descriptor);
            }
            final Set<String> visitedInterfaces = new HashSet<>();
            final Deque<String> interfaceQueue = new ArrayDeque<>();
            String currentName = ownerInternalName;
            final Set<String> visitedClasses = new HashSet<>();
            while (currentName != null && visitedClasses.add(currentName)) {
                final ClassMembers members = currentName.equals(ownerInternalName) ? root : inspect(currentName);
                if (members == null) {
                    break;
                }
                if (members.hasMethod(name, descriptor, isJdkInternalName(currentName))) {
                    return;
                }
                for (final String iface : members.interfaces) {
                    if (visitedInterfaces.add(iface)) {
                        interfaceQueue.addLast(iface);
                    }
                }
                currentName = members.superName;
            }
            while (!interfaceQueue.isEmpty()) {
                final String ifaceName = interfaceQueue.removeFirst();
                final ClassMembers ifaceMembers = inspect(ifaceName);
                if (ifaceMembers == null) {
                    continue;
                }
                if (ifaceMembers.hasMethod(name, descriptor, isJdkInternalName(ifaceName))) {
                    return;
                }
                for (final String superIface : ifaceMembers.interfaces) {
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
            final ClassMembers root = inspect(ownerInternalName);
            if (root == null) {
                throw new NoSuchFieldException(
                        toBinaryName(ownerInternalName) + MEMBER_SEPARATOR + name + FIELD_SEPARATOR + descriptor);
            }
            String currentName = ownerInternalName;
            final Set<String> visitedClasses = new HashSet<>();
            while (currentName != null && visitedClasses.add(currentName)) {
                final ClassMembers members = currentName.equals(ownerInternalName) ? root : inspect(currentName);
                if (members == null) {
                    break;
                }
                final String foundDescriptor = members.fields.get(name);
                if (foundDescriptor != null) {
                    if (foundDescriptor.equals(descriptor)) {
                        return;
                    }
                    throw new NoSuchFieldException(
                            toBinaryName(ownerInternalName) + MEMBER_SEPARATOR + name + FIELD_SEPARATOR + descriptor);
                }
                currentName = members.superName;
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
            final ClassMembers members = inspect(subclassInternalName);
            if (members == null
                    || !expectedSuperInternalName.equals(members.superName)
                    || (members.access & Opcodes.ACC_FINAL) == 0) {
                throw new IllegalStateException(errorPrefix + toBinaryName(subclassInternalName));
            }
        }

        private ClassMembers inspect(final String internalName) throws IOException {
            if (cache.containsKey(internalName)) {
                return cache.get(internalName);
            }
            final byte[] bytes = readBytes(internalName);
            if (bytes == null) {
                cache.put(internalName, null);
                return null;
            }
            final ClassMembers parsed = parseMembers(bytes);
            cache.put(internalName, parsed);
            return parsed;
        }

        private byte[] readBytes(final String internalName) throws IOException {
            final String entryName = internalName + CLASS_SUFFIX;
            final byte[] fromJar = ArtifactJarSession.readClassBytes(jar, entryName);
            if (fromJar != null) {
                return fromJar;
            }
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

        private static ClassMembers parseMembers(final byte[] bytes) {
            final int[] accessHolder = new int[1];
            final String[] superHolder = new String[1];
            final List<String> parsedInterfaces = new java.util.ArrayList<>();
            final Map<String, Integer> methods = new HashMap<>();
            final Map<String, String> fields = new HashMap<>();
            final ClassReader reader = HostClassWriters.newClassReader(bytes);
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9) {
                        @Override
                        public void visit(
                                final int version,
                                final int access,
                                final String name,
                                final String signature,
                                final String superName,
                                final String[] interfaces) {
                            accessHolder[0] = access;
                            superHolder[0] = superName;
                            if (interfaces != null) {
                                Collections.addAll(parsedInterfaces, interfaces);
                            }
                        }

                        @Override
                        public FieldVisitor visitField(
                                final int access,
                                final String name,
                                final String descriptor,
                                final String signature,
                                final Object value) {
                            fields.put(name, descriptor);
                            return null;
                        }

                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String name,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            if (!INIT_METHOD.equals(name) && !CLINIT_METHOD.equals(name)) {
                                methods.put(name + descriptor, access);
                            }
                            return null;
                        }
                    },
                    ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return new ClassMembers(accessHolder[0], superHolder[0], List.copyOf(parsedInterfaces), methods, fields);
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

        private record ClassMembers(
                int access,
                String superName,
                List<String> interfaces,
                Map<String, Integer> methods,
                Map<String, String> fields) {

            boolean hasMethod(final String name, final String descriptor, final boolean jdkOwner) {
                final Integer access = methods.get(name + descriptor);
                if (access == null) {
                    return false;
                }
                return !jdkOwner || (access & Opcodes.ACC_PUBLIC) != 0;
            }
        }
    }

    /**
     * Finds the one method of {@code owner} whose descriptor is exactly {@code descriptor}.
     *
     * <p>Declared members win over inherited ones, which is the order {@link HostHandles} resolves
     * in; a same-named overload of another descriptor is never accepted.</p>
     *
     * @param owner the class the reviewed contract names as the declaring owner
     * @param name the exact method name
     * @param descriptor the exact JVM method descriptor
     * @return the reviewed member
     * @throws NoSuchMethodException when no member of the owner carries that exact descriptor
     */
    private static Method find(final Class<?> owner, final String name, final String descriptor)
            throws NoSuchMethodException {
        final int arity = arity(descriptor);
        for (final Method candidate : MethodHandleCache.declaredOverloads(owner, name, arity)) {
            if (descriptor(candidate).equals(descriptor)) return candidate;
        }
        for (final Method candidate : MethodHandleCache.overloads(owner, name, arity)) {
            if (descriptor(candidate).equals(descriptor)) return candidate;
        }
        throw new NoSuchMethodException(owner.getName() + MEMBER_SEPARATOR + name + descriptor);
    }

    private static String descriptor(final Method method) {
        return MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                .descriptorString();
    }

    /**
     * Counts the parameters a descriptor declares, so a lookup never loads a parameter type. A
     * malformed descriptor yields a count no real member has, which keeps the exact descriptor
     * comparison the only acceptance rule.
     */
    private static int arity(final String descriptor) {
        int parameters = 0;
        int index = 1;
        while (index < descriptor.length() && descriptor.charAt(index) != ')') {
            while (index < descriptor.length() && descriptor.charAt(index) == '[') {
                index++;
            }
            if (index >= descriptor.length()) break;
            if (descriptor.charAt(index) == 'L') {
                final int end = descriptor.indexOf(';', index);
                if (end < 0) break;
                index = end + 1;
            } else {
                index++;
            }
            parameters++;
        }
        return parameters;
    }
}
