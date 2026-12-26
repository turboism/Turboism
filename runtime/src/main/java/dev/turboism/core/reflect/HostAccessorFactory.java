package dev.turboism.core.reflect;

import dev.turboism.core.runtime.work.FatalErrors;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared dynamic bytecode accessor definition factory for Cubism host bridges.
 *
 * <p>Replaces per-bridge custom {@link ClassLoader} subclasses with two controlled paths:</p>
 * <ul>
 *   <li><strong>Host-anchored hidden classes</strong> ({@link #defineHiddenClass} /
 *       {@link #defineHiddenInstance}): defines bytecode directly in the package and class loader
 *       of a host anchor class via {@link MethodHandles.Lookup#defineHiddenClass}, so the
 *       generated class shares the host class loader's lifecycle and is reclaimed automatically
 *       without retaining any custom loader;</li>
 *   <li><strong>Dual-parent bridged classes</strong> ({@link #defineBridgedClass} /
 *       {@link #defineBridgedInstance}): for generated accessors that must implement a
 *       {@code dev.turboism.*} contract interface while directly referencing host classes from an
 *       isolated host class loader (such as {@code EditSubtreeCompiledAccessors.HostOps}).</li>
 * </ul>
 */
public final class HostAccessorFactory {

    private static final String RUNTIME_PREFIX = "dev.turboism.";
    private static final MethodType NO_ARG_CTOR = MethodType.methodType(void.class);
    private static final String LOOKUP_ANCHOR_METHOD = "lookup";
    private static final String LOOKUP_ANCHOR_DESC = "()Ljava/lang/invoke/MethodHandles$Lookup;";
    private static final AtomicInteger ANCHOR_SEQUENCE = new AtomicInteger();
    private static final ReflectCaches.PerClassLoaderCache<ConcurrentHashMap<String, MethodHandles.Lookup>>
            PACKAGE_LOOKUPS = ReflectCaches.perClassLoader(loader -> new ConcurrentHashMap<>());

    private HostAccessorFactory() {}

    /**
     * Computes a JVM internal class name in the same package as {@code anchorClass}, suitable for
     * {@link #defineHiddenClass(Class, byte[], MethodHandles.Lookup.ClassOption...)}.
     *
     * @param anchorClass a loaded host class in the target package and class loader
     * @param simpleName the simple class name to emit (must not contain {@code '/'} or {@code '.'})
     * @return internal class name (for example {@code "com/live2d/pkg/MyAccessor"})
     */
    public static String hiddenClassName(final Class<?> anchorClass, final String simpleName) {
        Objects.requireNonNull(anchorClass, "anchorClass");
        Objects.requireNonNull(simpleName, "simpleName");
        if (simpleName.isBlank() || simpleName.indexOf('/') >= 0 || simpleName.indexOf('.') >= 0) {
            throw new IllegalArgumentException("Invalid simple class name: " + simpleName);
        }
        final String pkg = anchorClass.getPackageName();
        return pkg.isEmpty() ? simpleName : pkg.replace('.', '/') + "/" + simpleName;
    }

    /**
     * Defines a hidden class in the package and class loader of {@code anchorClass} and returns
     * its {@link MethodHandles.Lookup}.
     *
     * @param anchorClass a loaded host class in the target package and class loader
     * @param bytecode valid JVM classfile bytes whose class name is in {@code anchorClass}'s package
     * @param options optional {@link MethodHandles.Lookup.ClassOption} flags
     * @return the lookup for the newly defined hidden class
     * @throws ReflectiveOperationException if private lookup or hidden class definition fails
     */
    public static MethodHandles.Lookup defineHiddenLookup(
            final Class<?> anchorClass, final byte[] bytecode, final MethodHandles.Lookup.ClassOption... options)
            throws ReflectiveOperationException {
        Objects.requireNonNull(anchorClass, "anchorClass");
        Objects.requireNonNull(bytecode, "bytecode");
        final MethodHandles.Lookup.ClassOption[] opts =
                options == null ? new MethodHandles.Lookup.ClassOption[0] : options;
        final MethodHandles.Lookup fullLookup = fullPrivilegeLookup(anchorClass);
        return fullLookup.defineHiddenClass(bytecode, true, opts);
    }

    private static MethodHandles.Lookup fullPrivilegeLookup(final Class<?> anchorClass)
            throws ReflectiveOperationException {
        final MethodHandles.Lookup direct = MethodHandles.privateLookupIn(anchorClass, MethodHandles.lookup());
        if (direct.hasFullPrivilegeAccess()) {
            return direct;
        }
        final ClassLoader loader = anchorClass.getClassLoader();
        if (loader == null) {
            return direct;
        }
        final String packageName = anchorClass.getPackageName();
        final ConcurrentHashMap<String, MethodHandles.Lookup> byPackage = PACKAGE_LOOKUPS.get(loader);
        MethodHandles.Lookup packageLookup = byPackage.get(packageName);
        if (packageLookup == null) {
            packageLookup = definePackageLookupAnchor(anchorClass, direct);
            final MethodHandles.Lookup existing = byPackage.putIfAbsent(packageName, packageLookup);
            if (existing != null) {
                packageLookup = existing;
            }
        }
        return MethodHandles.privateLookupIn(anchorClass, packageLookup);
    }

    private static MethodHandles.Lookup definePackageLookupAnchor(
            final Class<?> anchorClass, final MethodHandles.Lookup packageAccessLookup)
            throws ReflectiveOperationException {
        final String internalName =
                hiddenClassName(anchorClass, "TurboismLookupAnchor$" + ANCHOR_SEQUENCE.incrementAndGet());
        final Class<?> anchor = packageAccessLookup.defineClass(emitLookupAnchorClassfile(internalName));
        final Method lookupMethod = anchor.getDeclaredMethod(LOOKUP_ANCHOR_METHOD);
        lookupMethod.setAccessible(true);
        return (MethodHandles.Lookup) lookupMethod.invoke(null);
    }

    /**
     * Emits a minimal Java 17 classfile without ASM so {@code dev.turboism.core} stays free of
     * bytecode-weaving dependencies:
     * {@code final class <internalName> { public static MethodHandles.Lookup lookup() { return MethodHandles.lookup(); } }}
     */
    private static byte[] emitLookupAnchorClassfile(final String internalName) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream(256);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(0xCAFEBABE);
            out.writeShort(0); // minor_version
            out.writeShort(61); // major_version (Java 17)
            out.writeShort(12); // constant_pool_count (11 entries + 1)

            // #1: Utf8 internalName
            out.writeByte(1);
            out.writeUTF(internalName);
            // #2: Class #1
            out.writeByte(7);
            out.writeShort(1);
            // #3: Utf8 "java/lang/Object"
            out.writeByte(1);
            out.writeUTF("java/lang/Object");
            // #4: Class #3
            out.writeByte(7);
            out.writeShort(3);
            // #5: Utf8 "lookup"
            out.writeByte(1);
            out.writeUTF(LOOKUP_ANCHOR_METHOD);
            // #6: Utf8 "()Ljava/lang/invoke/MethodHandles$Lookup;"
            out.writeByte(1);
            out.writeUTF(LOOKUP_ANCHOR_DESC);
            // #7: Utf8 "Code"
            out.writeByte(1);
            out.writeUTF("Code");
            // #8: Utf8 "java/lang/invoke/MethodHandles"
            out.writeByte(1);
            out.writeUTF("java/lang/invoke/MethodHandles");
            // #9: Class #8
            out.writeByte(7);
            out.writeShort(8);
            // #10: NameAndType #5:#6
            out.writeByte(12);
            out.writeShort(5);
            out.writeShort(6);
            // #11: Methodref #9.#10
            out.writeByte(10);
            out.writeShort(9);
            out.writeShort(10);

            out.writeShort(0x0030); // ACC_FINAL | ACC_SUPER
            out.writeShort(2); // this_class (#2)
            out.writeShort(4); // super_class (#4)
            out.writeShort(0); // interfaces_count
            out.writeShort(0); // fields_count
            out.writeShort(1); // methods_count

            // Method: public static MethodHandles.Lookup lookup()
            out.writeShort(0x0009); // ACC_PUBLIC | ACC_STATIC
            out.writeShort(5); // name_index (#5)
            out.writeShort(6); // descriptor_index (#6)
            out.writeShort(1); // attributes_count
            // Code attribute
            out.writeShort(7); // attribute_name_index (#7 = "Code")
            out.writeInt(16); // attribute_length = 2 + 2 + 4 + 4 + 2 + 2
            out.writeShort(1); // max_stack
            out.writeShort(0); // max_locals
            out.writeInt(4); // code_length
            out.writeByte(0xB8); // invokestatic
            out.writeShort(11); // #11 = MethodHandles.lookup()
            out.writeByte(0xB0); // areturn
            out.writeShort(0); // exception_table_length
            out.writeShort(0); // code attributes_count

            out.writeShort(0); // class attributes_count
        } catch (IOException unexpected) {
            throw new UncheckedIOException("Failed to emit lookup anchor classfile", unexpected);
        }
        return bytes.toByteArray();
    }

    /**
     * Defines a hidden class in the package and class loader of {@code anchorClass}.
     *
     * @param anchorClass a loaded host class in the target package and class loader
     * @param bytecode valid JVM classfile bytes whose class name is in {@code anchorClass}'s package
     * @param options optional {@link MethodHandles.Lookup.ClassOption} flags
     * @return the newly defined hidden {@link Class}
     * @throws ReflectiveOperationException if private lookup or hidden class definition fails
     */
    public static Class<?> defineHiddenClass(
            final Class<?> anchorClass, final byte[] bytecode, final MethodHandles.Lookup.ClassOption... options)
            throws ReflectiveOperationException {
        return defineHiddenLookup(anchorClass, bytecode, options).lookupClass();
    }

    /**
     * Defines a hidden class anchored on {@code anchorClass}, instantiates its no-argument
     * constructor, and casts the instance to {@code contractType}.
     *
     * @param anchorClass a loaded host class in the target package and class loader
     * @param bytecode valid JVM classfile bytes whose class name is in {@code anchorClass}'s package
     * @param contractType expected interface or superclass (typically a JDK functional interface)
     * @param <T> contract type
     * @return the instantiated accessor
     * @throws ReflectiveOperationException if class definition or instantiation fails
     */
    public static <T> T defineHiddenInstance(
            final Class<?> anchorClass, final byte[] bytecode, final Class<T> contractType)
            throws ReflectiveOperationException {
        return defineHiddenInstance(anchorClass, bytecode, contractType, NO_ARG_CTOR);
    }

    /**
     * Defines a hidden class anchored on {@code anchorClass}, instantiates the constructor matching
     * {@code ctorType} with {@code ctorArgs}, and casts the instance to {@code contractType}.
     *
     * @param anchorClass a loaded host class in the target package and class loader
     * @param bytecode valid JVM classfile bytes whose class name is in {@code anchorClass}'s package
     * @param contractType expected interface or superclass (typically a JDK functional interface)
     * @param ctorType constructor parameter signature (return type must be {@code void.class})
     * @param ctorArgs constructor arguments matching {@code ctorType}
     * @param <T> contract type
     * @return the instantiated accessor
     * @throws ReflectiveOperationException if class definition or instantiation fails
     */
    public static <T> T defineHiddenInstance(
            final Class<?> anchorClass,
            final byte[] bytecode,
            final Class<T> contractType,
            final MethodType ctorType,
            final Object... ctorArgs)
            throws ReflectiveOperationException {
        Objects.requireNonNull(contractType, "contractType");
        Objects.requireNonNull(ctorType, "ctorType");
        final MethodHandles.Lookup hiddenLookup = defineHiddenLookup(anchorClass, bytecode);
        final Class<?> hiddenClass = hiddenLookup.lookupClass();
        final MethodHandle ctor = hiddenLookup.findConstructor(hiddenClass, ctorType);
        try {
            final Object instance =
                    ctorArgs == null || ctorArgs.length == 0 ? ctor.invoke() : ctor.invokeWithArguments(ctorArgs);
            return contractType.cast(instance);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (failure instanceof Error error) {
                throw error;
            }
            throw new ReflectiveOperationException(
                    "Failed to instantiate hidden accessor " + hiddenClass.getName(), failure);
        }
    }

    /**
     * Defines a generated accessor class that references both host types (from {@code hostLoader})
     * and Turboism runtime contract types (from {@code runtimeLoader}).
     *
     * @param hostLoader class loader providing host types
     * @param runtimeLoader class loader providing {@code dev.turboism.*} contract types
     * @param binaryName binary name of the generated class
     * @param bytecode valid JVM classfile bytes
     * @return the newly defined class
     */
    public static Class<?> defineBridgedClass(
            final ClassLoader hostLoader,
            final ClassLoader runtimeLoader,
            final String binaryName,
            final byte[] bytecode) {
        Objects.requireNonNull(hostLoader, "hostLoader");
        Objects.requireNonNull(runtimeLoader, "runtimeLoader");
        Objects.requireNonNull(binaryName, "binaryName");
        Objects.requireNonNull(bytecode, "bytecode");
        return new BridgedAccessorClassLoader(hostLoader, runtimeLoader).define(binaryName, bytecode);
    }

    /**
     * Defines and instantiates a generated bridged accessor class implementing {@code contractType}.
     *
     * @param hostLoader class loader providing host types
     * @param runtimeLoader class loader providing {@code dev.turboism.*} contract types
     * @param binaryName binary name of the generated class
     * @param bytecode valid JVM classfile bytes
     * @param contractType expected {@code dev.turboism.*} contract interface
     * @param <T> contract type
     * @return the instantiated accessor
     * @throws ReflectiveOperationException if instantiation fails
     */
    public static <T> T defineBridgedInstance(
            final ClassLoader hostLoader,
            final ClassLoader runtimeLoader,
            final String binaryName,
            final byte[] bytecode,
            final Class<T> contractType)
            throws ReflectiveOperationException {
        Objects.requireNonNull(contractType, "contractType");
        final Class<?> defined = defineBridgedClass(hostLoader, runtimeLoader, binaryName, bytecode);
        final Object instance = defined.getDeclaredConstructor().newInstance();
        return contractType.cast(instance);
    }

    private static final class BridgedAccessorClassLoader extends ClassLoader {

        private final ClassLoader hostLoader;

        BridgedAccessorClassLoader(final ClassLoader hostLoader, final ClassLoader runtimeLoader) {
            super(runtimeLoader);
            this.hostLoader = hostLoader;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.startsWith(RUNTIME_PREFIX)) {
                return super.loadClass(name, resolve);
            }
            final Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                return loaded;
            }
            try {
                return Class.forName(name, resolve, hostLoader);
            } catch (ClassNotFoundException ignored) {
                return super.loadClass(name, resolve);
            }
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
