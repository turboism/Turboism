package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Static verifier that checks every resolved class entry and value binding in
 * {@code host-class-catalog.json}, {@code host-symbols.json}, and all {@code target-classes/*.json}
 * tables against reviewed Cubism host JAR class and bytecode member inventories.
 */
final class HostTableJarVerifier {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern DESCRIPTOR_CLASS_PATTERN =
            Pattern.compile("L((?:com/live2d|jp/live2d|jp/noids|dev/turboism)/[^;]+);");
    private static final String CLASS_SUFFIX = ".class";
    private static final String SYNTHETIC_SUFFIX = ".synthetic";
    private static final String OWNER_SUFFIX = ".owner";
    private static final String DESCRIPTOR_SUFFIX = ".descriptor";
    private static final String MEMBER_KIND_SUFFIX = ".memberKind";
    private static final String PREFIX_KEY_SUFFIX = "Prefix";
    private static final String SIDECAR_KIND_MEMBER = "member";
    private static final String SIDECAR_KIND_EXTERNAL_MEMBER = "external_member";
    private static final String SIDECAR_KIND_CLASS = "class";
    private static final String SIDECAR_KIND_LITERAL = "literal";
    private static final String SIDECAR_KIND_NON_HOST_DESCRIPTOR = "non_host_descriptor";
    private static final String SIDECAR_KIND_PREFIX = "prefix";
    private static final String SIDECAR_KIND_SYNTHETIC = "synthetic";
    private static final String VALUE_REF_PREFIX = "@value:";
    private static final String HOST_SYMBOL_REF_PREFIX = "@hostSymbol:";

    private HostTableJarVerifier() {}

    /** Declared field and method descriptors plus method access flags parsed from a class file via ASM. */
    record ClassMembers(
            Map<String, Set<String>> fields, Map<String, Set<String>> methods, Map<MethodKey, Integer> methodAccess) {

        ClassMembers {
            methodAccess =
                    methodAccess == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(methodAccess));
        }

        ClassMembers(final Map<String, Set<String>> fields, final Map<String, Set<String>> methods) {
            this(fields, methods, Map.of());
        }

        boolean hasField(final String name, final String expectedDescriptor) {
            final Set<String> descriptors = fields.get(name);
            if (descriptors == null) {
                return false;
            }
            return expectedDescriptor == null || descriptors.contains(expectedDescriptor);
        }

        boolean hasMethod(final String name, final String expectedDescriptor) {
            final Set<String> descriptors = methods.get(name);
            if (descriptors == null) {
                return false;
            }
            return expectedDescriptor == null || descriptors.contains(expectedDescriptor);
        }

        Integer methodAccess(final String name, final String descriptor) {
            return methodAccess.get(new MethodKey(name, descriptor));
        }

        boolean hasAnyMember(final String name) {
            return fields.containsKey(name) || methods.containsKey(name);
        }
    }

    /** Declared local-variable slot layout parsed from a method body via ASM9. */
    record MethodLocalLayout(
            boolean hasCode, int access, int maxLocals, int paramSlotCount, Set<Integer> accessedSlots) {
        MethodLocalLayout {
            accessedSlots = Collections.unmodifiableSet(new LinkedHashSet<>(accessedSlots));
        }
    }

    /** Method name + descriptor key for {@link MethodLocalLayout} lookup. */
    record MethodKey(String name, String descriptor) {}

    /**
     * Class inventory and optional ASM bytecode member reader for an ordered set of Cubism host JARs
     * (primary JAR followed by companion host JARs).
     */
    static final class JarInventory implements AutoCloseable {
        private final Set<String> classes;
        private final List<JarFile> jarFiles;
        private final Map<String, JarFile> classOwners;
        private final boolean memberInspectionEnabled;
        private final Map<String, ClassMembers> memberCache;
        private final Map<String, Set<String>> interfacesCache;
        private final Map<String, String> superNameCache;
        private final Map<String, byte[]> syntheticBytecode;
        private final Map<String, Map<MethodKey, MethodLocalLayout>> methodLayoutCache;

        private JarInventory(
                final Set<String> classes,
                final List<JarFile> jarFiles,
                final Map<String, JarFile> classOwners,
                final boolean memberInspectionEnabled,
                final Map<String, ClassMembers> initialMembers,
                final Map<String, byte[]> syntheticBytecode) {
            this.classes = Collections.unmodifiableSet(new LinkedHashSet<>(classes));
            this.jarFiles = List.copyOf(jarFiles);
            this.classOwners = Collections.unmodifiableMap(new HashMap<>(classOwners));
            this.memberInspectionEnabled = memberInspectionEnabled;
            this.memberCache = new HashMap<>(initialMembers);
            this.interfacesCache = new HashMap<>();
            this.superNameCache = new HashMap<>();
            this.syntheticBytecode = new HashMap<>(syntheticBytecode);
            this.methodLayoutCache = new HashMap<>();
        }

        /** Creates a class-only inventory without bytecode member inspection. */
        static JarInventory fromClasses(final Set<String> classes) {
            return new JarInventory(classes, List.of(), Map.of(), false, Map.of(), Map.of());
        }

        /** Creates an offline synthetic inventory with explicit class and member definitions. */
        static JarInventory fromClassesAndMembers(final Set<String> classes, final Map<String, ClassMembers> members) {
            return new JarInventory(classes, List.of(), Map.of(), true, members, Map.of());
        }

        /** Creates an offline synthetic inventory backed by raw class bytecode for full member and slot checks. */
        static JarInventory fromClassesAndBytecode(final Set<String> classes, final Map<String, byte[]> classBytes) {
            final Map<String, ClassMembers> members = new LinkedHashMap<>();
            for (final Map.Entry<String, byte[]> entry : classBytes.entrySet()) {
                members.put(entry.getKey(), parseClassMembers(entry.getValue()));
            }
            return new JarInventory(classes, List.of(), Map.of(), true, members, classBytes);
        }

        /** Opens a single real JAR file and enables lazy, cached ASM9 bytecode member inspection. */
        static JarInventory fromJar(final Path jarPath) throws IOException {
            return fromJars(List.of(jarPath));
        }

        /**
         * Opens an ordered list of real JAR files (primary JAR first, then companion JARs) and
         * enables lazy, cached ASM9 bytecode member inspection across the combined class inventory.
         * When duplicate class names appear across JARs, the earliest JAR in the list takes
         * deterministic precedence and a warning is emitted to stderr.
         */
        static JarInventory fromJars(final List<Path> jarPaths) throws IOException {
            if (jarPaths == null || jarPaths.isEmpty()) {
                throw new IllegalArgumentException("jarPaths must not be empty");
            }
            final List<JarFile> opened = new ArrayList<>(jarPaths.size());
            try {
                final Set<String> classes = new LinkedHashSet<>();
                final Map<String, JarFile> classOwners = new HashMap<>();
                for (final Path jarPath : jarPaths) {
                    final JarFile jar = new JarFile(jarPath.toFile());
                    opened.add(jar);
                    final var entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        final JarEntry entry = entries.nextElement();
                        final String name = entry.getName();
                        if (!entry.isDirectory() && name.endsWith(CLASS_SUFFIX)) {
                            final String internalName = name.substring(0, name.length() - CLASS_SUFFIX.length());
                            final JarFile existing = classOwners.putIfAbsent(internalName, jar);
                            if (existing != null) {
                                System.err.println("[HostTableJarVerifier] Duplicate class '"
                                        + internalName
                                        + "' in "
                                        + jar.getName()
                                        + "; keeping primary-first owner "
                                        + existing.getName());
                            } else {
                                classes.add(internalName);
                            }
                        }
                    }
                }
                return new JarInventory(classes, opened, classOwners, true, Map.of(), Map.of());
            } catch (IOException | RuntimeException failure) {
                for (final JarFile jar : opened) {
                    try {
                        jar.close();
                    } catch (IOException closeFailure) {
                        failure.addSuppressed(closeFailure);
                    }
                }
                throw failure;
            }
        }

        Set<String> classes() {
            return classes;
        }

        boolean hasMemberInspection() {
            return memberInspectionEnabled;
        }

        ClassMembers readMembers(final String internalClassName) throws IOException {
            if (memberCache.containsKey(internalClassName)) {
                return memberCache.get(internalClassName);
            }
            final byte[] bytes = readClassBytes(internalClassName);
            if (bytes == null) {
                memberCache.put(internalClassName, null);
                interfacesCache.putIfAbsent(internalClassName, null);
                superNameCache.putIfAbsent(internalClassName, null);
                return null;
            }
            final ClassMembers parsed = parseClassMembers(bytes);
            memberCache.put(internalClassName, parsed);
            interfacesCache.putIfAbsent(internalClassName, parseClassInterfaces(bytes));
            superNameCache.putIfAbsent(internalClassName, new ClassReader(bytes).getSuperName());
            return parsed;
        }

        /**
         * Reads and caches the internal name of the direct superclass of a class in this inventory
         * via ASM9, or {@code null} when absent.
         */
        String readSuperName(final String internalClassName) throws IOException {
            if (superNameCache.containsKey(internalClassName)) {
                return superNameCache.get(internalClassName);
            }
            final byte[] bytes = readClassBytes(internalClassName);
            if (bytes == null) {
                superNameCache.put(internalClassName, null);
                return null;
            }
            final String superName = new ClassReader(bytes).getSuperName();
            superNameCache.put(internalClassName, superName);
            return superName;
        }

        /**
         * Checks whether {@code owner} or any superclass or implemented/extended interface declares
         * a method with the exact {@code name} and {@code descriptor}.
         */
        boolean hasMethodInHierarchy(final String owner, final String name, final String descriptor)
                throws IOException {
            final Deque<String> queue = new ArrayDeque<>();
            final Set<String> visited = new LinkedHashSet<>();
            queue.add(owner);
            while (!queue.isEmpty()) {
                final String current = queue.removeFirst();
                if (current == null || !visited.add(current)) {
                    continue;
                }
                final ClassMembers members = readMembers(current);
                if (members != null) {
                    if (members.hasMethod(name, descriptor)) {
                        return true;
                    }
                    final String superName = readSuperName(current);
                    if (superName != null) {
                        queue.addLast(superName);
                    }
                    final Set<String> ifaces = readInterfaces(current);
                    if (ifaces != null) {
                        queue.addAll(ifaces);
                    }
                } else if (hasJdkMethodInHierarchy(current, name, descriptor)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Checks whether {@code owner} or any superclass or implemented/extended interface declares
         * a field with the exact {@code name} and optional {@code descriptor}.
         */
        boolean hasFieldInHierarchy(final String owner, final String name, final String descriptor) throws IOException {
            final Deque<String> queue = new ArrayDeque<>();
            final Set<String> visited = new LinkedHashSet<>();
            queue.add(owner);
            while (!queue.isEmpty()) {
                final String current = queue.removeFirst();
                if (current == null || !visited.add(current)) {
                    continue;
                }
                final ClassMembers members = readMembers(current);
                if (members != null) {
                    if (members.hasField(name, descriptor)) {
                        return true;
                    }
                    final String superName = readSuperName(current);
                    if (superName != null) {
                        queue.addLast(superName);
                    }
                    final Set<String> ifaces = readInterfaces(current);
                    if (ifaces != null) {
                        queue.addAll(ifaces);
                    }
                } else if (hasJdkFieldInHierarchy(current, name, descriptor)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean hasJdkMethodInHierarchy(
                final String internalName, final String name, final String descriptor) {
            if (!internalName.startsWith("java/") && !internalName.startsWith("javax/")) {
                return false;
            }
            try {
                final Class<?> cls = Class.forName(internalName.replace('/', '.'), false, null);
                for (Class<?> cur = cls; cur != null; cur = cur.getSuperclass()) {
                    for (final Method m : cur.getDeclaredMethods()) {
                        if (m.getName().equals(name)
                                && (descriptor == null
                                        || MethodType.methodType(m.getReturnType(), m.getParameterTypes())
                                                .descriptorString()
                                                .equals(descriptor))) {
                            return true;
                        }
                    }
                }
                for (final Method m : cls.getMethods()) {
                    if (m.getName().equals(name)
                            && (descriptor == null
                                    || MethodType.methodType(m.getReturnType(), m.getParameterTypes())
                                            .descriptorString()
                                            .equals(descriptor))) {
                        return true;
                    }
                }
            } catch (final ClassNotFoundException | LinkageError ignored) {
                return false;
            }
            return false;
        }

        private static boolean hasJdkFieldInHierarchy(
                final String internalName, final String name, final String descriptor) {
            if (!internalName.startsWith("java/") && !internalName.startsWith("javax/")) {
                return false;
            }
            try {
                final Class<?> cls = Class.forName(internalName.replace('/', '.'), false, null);
                for (Class<?> cur = cls; cur != null; cur = cur.getSuperclass()) {
                    for (final Field f : cur.getDeclaredFields()) {
                        if (f.getName().equals(name)
                                && (descriptor == null
                                        || f.getType().descriptorString().equals(descriptor))) {
                            return true;
                        }
                    }
                }
            } catch (final ClassNotFoundException | LinkageError ignored) {
                return false;
            }
            return false;
        }

        /**
         * Reads and caches the internal names of interfaces directly implemented by a class in
         * this inventory via ASM9, or {@code null} when the class bytecode is absent.
         */
        Set<String> readInterfaces(final String internalClassName) throws IOException {
            if (interfacesCache.containsKey(internalClassName)) {
                return interfacesCache.get(internalClassName);
            }
            final byte[] bytes = readClassBytes(internalClassName);
            if (bytes == null) {
                interfacesCache.put(internalClassName, null);
                return null;
            }
            final Set<String> parsed = parseClassInterfaces(bytes);
            interfacesCache.put(internalClassName, parsed);
            return parsed;
        }

        /**
         * Lazily parses and caches method local-slot layouts ({@code maxLocals}, parameter slot
         * width, and accessed local indices) for the specified method without slowing down
         * {@link #readMembers(String)}.
         */
        MethodLocalLayout readMethodLocalLayout(
                final String internalClassName, final String methodName, final String descriptor) throws IOException {
            Map<MethodKey, MethodLocalLayout> layouts = methodLayoutCache.get(internalClassName);
            if (layouts == null && !methodLayoutCache.containsKey(internalClassName)) {
                final byte[] bytes = readClassBytes(internalClassName);
                layouts = bytes == null ? null : parseClassMethodLayouts(bytes);
                methodLayoutCache.put(internalClassName, layouts);
            }
            if (layouts == null) {
                return null;
            }
            return layouts.get(new MethodKey(methodName, descriptor));
        }

        /** Reads the raw JVM access flags for a class in this inventory, or {@code null} when absent. */
        Integer readClassAccess(final String internalClassName) throws IOException {
            final byte[] bytes = readClassBytes(internalClassName);
            if (bytes == null) {
                return null;
            }
            return new ClassReader(bytes).getAccess();
        }

        private byte[] readClassBytes(final String internalClassName) throws IOException {
            final byte[] synthetic = syntheticBytecode.get(internalClassName);
            if (synthetic != null) {
                return synthetic;
            }
            final JarFile ownerJar = classOwners.get(internalClassName);
            if (ownerJar == null) {
                return null;
            }
            final JarEntry entry = ownerJar.getJarEntry(internalClassName + CLASS_SUFFIX);
            if (entry == null) {
                return null;
            }
            try (InputStream input = ownerJar.getInputStream(entry)) {
                return input.readAllBytes();
            }
        }

        @Override
        public void close() throws IOException {
            IOException firstFailure = null;
            for (final JarFile jar : jarFiles) {
                try {
                    jar.close();
                } catch (IOException failure) {
                    if (firstFailure == null) {
                        firstFailure = failure;
                    } else {
                        firstFailure.addSuppressed(failure);
                    }
                }
            }
            if (firstFailure != null) {
                throw firstFailure;
            }
        }
    }

    /** Parses internal interface names directly implemented by a class from raw bytecode via ASM9. */
    static Set<String> parseClassInterfaces(final byte[] bytecode) {
        final ClassReader reader = new ClassReader(bytecode);
        final String[] interfaces = reader.getInterfaces();
        if (interfaces == null || interfaces.length == 0) {
            return Set.of();
        }
        final Set<String> result = new LinkedHashSet<>(interfaces.length);
        Collections.addAll(result, interfaces);
        return Collections.unmodifiableSet(result);
    }

    /** Parses declared field and method descriptors and method access flags from raw class bytecode using ASM9. */
    static ClassMembers parseClassMembers(final byte[] bytecode) {
        final Map<String, Set<String>> fields = new LinkedHashMap<>();
        final Map<String, Set<String>> methods = new LinkedHashMap<>();
        final Map<MethodKey, Integer> methodAccess = new LinkedHashMap<>();
        final ClassReader reader = new ClassReader(bytecode);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final Object value) {
                        fields.computeIfAbsent(name, ignored -> new LinkedHashSet<>())
                                .add(descriptor);
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        methods.computeIfAbsent(name, ignored -> new LinkedHashSet<>())
                                .add(descriptor);
                        methodAccess.put(new MethodKey(name, descriptor), access);
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return new ClassMembers(fields, methods, methodAccess);
    }

    /**
     * Parses method local-variable slot layouts ({@code maxLocals}, parameter slot count, and
     * slots accessed by {@code visitVarInsn}/{@code visitIincInsn}) from raw class bytecode.
     */
    static Map<MethodKey, MethodLocalLayout> parseClassMethodLayouts(final byte[] bytecode) {
        final Map<MethodKey, MethodLocalLayout> layouts = new LinkedHashMap<>();
        final ClassReader reader = new ClassReader(bytecode);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final int argsAndRet = Type.getArgumentsAndReturnSizes(descriptor);
                        final int paramSlots =
                                (access & Opcodes.ACC_STATIC) == 0 ? (argsAndRet >> 2) : (argsAndRet >> 2) - 1;
                        final MethodKey key = new MethodKey(name, descriptor);
                        return new MethodVisitor(Opcodes.ASM9) {
                            private boolean hasCode;
                            private int maxLocals;
                            private final Set<Integer> accessedSlots = new LinkedHashSet<>();

                            @Override
                            public void visitCode() {
                                hasCode = true;
                            }

                            @Override
                            public void visitVarInsn(final int opcode, final int varIndex) {
                                accessedSlots.add(varIndex);
                            }

                            @Override
                            public void visitIincInsn(final int varIndex, final int increment) {
                                accessedSlots.add(varIndex);
                            }

                            @Override
                            public void visitMaxs(final int maxStack, final int maxLocals) {
                                this.maxLocals = maxLocals;
                            }

                            @Override
                            public void visitEnd() {
                                layouts.put(
                                        key,
                                        new MethodLocalLayout(hasCode, access, maxLocals, paramSlots, accessedSlots));
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return Collections.unmodifiableMap(layouts);
    }

    record MissingEntry(String tableName, String entryKey, String className, List<String> missingVersions) {
        String format() {
            return tableName + " [" + entryKey + "] -> " + className + " missing in " + missingVersions;
        }
    }

    record VerificationResult(
            int versionsChecked, int tablesChecked, int catalogSymbolsChecked, List<MissingEntry> missingEntries) {

        boolean isSuccess() {
            return missingEntries.isEmpty();
        }

        String formatFailureSummary() {
            final StringBuilder sb = new StringBuilder();
            sb.append("Host table static JAR verification failed with ")
                    .append(missingEntries.size())
                    .append(" missing reference(s) across ")
                    .append(versionsChecked)
                    .append(" version(s), ")
                    .append(tablesChecked)
                    .append(" table(s), and ")
                    .append(catalogSymbolsChecked)
                    .append(" catalog symbol(s):");
            for (MissingEntry entry : missingEntries) {
                sb.append('\n').append("  - ").append(entry.format());
            }
            return sb.toString();
        }
    }

    /** Reads internal class names (e.g. {@code com/live2d/...}) from a JAR file. */
    static Set<String> readJarClasses(final Path jarPath) throws IOException {
        try (JarInventory inventory = JarInventory.fromJar(jarPath)) {
            return inventory.classes();
        }
    }

    /** Verifies the catalog, host-symbols table, and all target-class tables against {@code jarClassesByVersion}. */
    static VerificationResult verify(
            final Map<String, Set<String>> jarClassesByVersion,
            final Path catalogPath,
            final Path hostSymbolsPath,
            final List<Path> targetClassTablePaths)
            throws IOException {
        final Map<String, JarInventory> inventories = new LinkedHashMap<>(jarClassesByVersion.size());
        for (Map.Entry<String, Set<String>> entry : jarClassesByVersion.entrySet()) {
            inventories.put(entry.getKey(), JarInventory.fromClasses(entry.getValue()));
        }
        return verifyInventories(inventories, catalogPath, hostSymbolsPath, targetClassTablePaths);
    }

    /**
     * Verifies the catalog, {@code host-symbols.json}, and all {@code target-classes/*.json}
     * tables (classes, values, and ASM bytecode members) against {@code inventoriesByVersion}.
     */
    static VerificationResult verifyInventories(
            final Map<String, JarInventory> inventoriesByVersion,
            final Path catalogPath,
            final Path hostSymbolsPath,
            final List<Path> targetClassTablePaths)
            throws IOException {
        return verifyInventories(inventoriesByVersion, catalogPath, hostSymbolsPath, targetClassTablePaths, null);
    }

    /**
     * Verifies the catalog, {@code host-symbols.json}, and all {@code target-classes/*.json}
     * tables (classes, values, and ASM bytecode members) against {@code inventoriesByVersion},
     * optionally enforcing an external member-binding sidecar manifest.
     */
    static VerificationResult verifyInventories(
            final Map<String, JarInventory> inventoriesByVersion,
            final Path catalogPath,
            final Path hostSymbolsPath,
            final List<Path> targetClassTablePaths,
            final Path memberBindingsPath)
            throws IOException {
        final List<String> allVersions = List.copyOf(inventoriesByVersion.keySet());
        final JsonNode catalogRoot = MAPPER.readTree(catalogPath.toFile());
        final JsonNode symbolsNode = catalogRoot.path("symbols");
        final JsonNode sidecarTablesNode = memberBindingsPath != null
                ? MAPPER.readTree(memberBindingsPath.toFile()).path("tables")
                : null;
        final JsonNode hostSymbolsTable = hostSymbolsPath != null ? MAPPER.readTree(hostSymbolsPath.toFile()) : null;

        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();

        // 1. Verify host-class-catalog.json across all provided JAR versions.
        int catalogSymbolCount = 0;
        final Iterator<Map.Entry<String, JsonNode>> symIt = symbolsNode.fields();
        while (symIt.hasNext()) {
            final Map.Entry<String, JsonNode> entry = symIt.next();
            final String symbolId = entry.getKey();
            final JsonNode spec = entry.getValue();
            catalogSymbolCount++;
            for (String version : allVersions) {
                final String resolved = resolveCatalogSymbol(spec, version);
                if (resolved != null
                        && !inventoriesByVersion.get(version).classes().contains(resolved)) {
                    recordMissing(missingByKey, catalogPath.getFileName().toString(), symbolId, resolved, version);
                }
            }
        }

        // 2. Verify host-symbols.json and all target-classes/*.json tables (classes + values + members).
        int tablesChecked = 0;
        if (hostSymbolsPath != null) {
            verifyTable(
                    hostSymbolsPath,
                    hostSymbolsTable,
                    symbolsNode,
                    hostSymbolsTable,
                    sidecarTablesNode,
                    inventoriesByVersion,
                    missingByKey,
                    true);
            tablesChecked++;
        }
        for (Path tablePath : targetClassTablePaths) {
            verifyTable(
                    tablePath,
                    MAPPER.readTree(tablePath.toFile()),
                    symbolsNode,
                    hostSymbolsTable,
                    sidecarTablesNode,
                    inventoriesByVersion,
                    missingByKey,
                    true);
            tablesChecked++;
        }

        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(
                    new MissingEntry(key.tableName(), key.entryKey(), key.className(), List.copyOf(entry.getValue())));
        }
        return new VerificationResult(
                allVersions.size(), tablesChecked, catalogSymbolCount, List.copyOf(missingEntries));
    }

    /**
     * Verifies all declarative {@code host-bindings/*.json} tables (classes, descriptors, and
     * exact-descriptor members along superclass and interface hierarchies) against all provided
     * reviewed Cubism JAR inventories.
     */
    static VerificationResult verifyHostBindingTables(
            final Map<String, JarInventory> inventoriesByVersion, final List<Path> hostBindingTablePaths)
            throws IOException {
        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();
        int tablesChecked = 0;
        for (final Path tablePath : hostBindingTablePaths) {
            final String tableName = tablePath.getFileName().toString();
            final String baseName = tableName.endsWith(".json")
                    ? tableName.substring(0, tableName.length() - ".json".length())
                    : tableName;
            final HostBindingTable.Table table = HostBindingTable.parseForTest(baseName, Files.readString(tablePath));
            tablesChecked++;

            for (final String version : table.supportedVersions()) {
                final JarInventory inventory = inventoriesByVersion.get(version);
                if (inventory == null) {
                    continue;
                }
                final Set<String> jarClasses = inventory.classes();

                for (final Map.Entry<String, HostBindingTable.ClassSpec> entry :
                        table.classesForVersion(version).entrySet()) {
                    final HostBindingTable.ClassSpec spec = entry.getValue();
                    if (spec.external()) {
                        continue;
                    }
                    if (!jarClasses.contains(spec.internalName())) {
                        recordMissing(
                                missingByKey, tableName, "classes." + entry.getKey(), spec.internalName(), version);
                    }
                }

                for (final Map.Entry<String, String> entry :
                        table.descriptorsForVersion(version).entrySet()) {
                    for (final String referenced : extractReferencedHostClasses(entry.getValue())) {
                        if (!jarClasses.contains(referenced)) {
                            recordMissing(
                                    missingByKey, tableName, "descriptors." + entry.getKey(), referenced, version);
                        }
                    }
                }

                for (final Map.Entry<String, HostBindingTable.BindingSpec> entry :
                        table.bindingsForVersion(version).entrySet()) {
                    final String id = entry.getKey();
                    final HostBindingTable.BindingSpec spec = entry.getValue();
                    if (spec.external()) {
                        continue;
                    }
                    if (spec.descriptor() != null) {
                        for (final String referenced : extractReferencedHostClasses(spec.descriptor())) {
                            if (!jarClasses.contains(referenced)) {
                                recordMissing(missingByKey, tableName, "bindings." + id, referenced, version);
                            }
                        }
                    }
                    if (!jarClasses.contains(spec.owner())) {
                        recordMissing(missingByKey, tableName, "bindings." + id, spec.owner(), version);
                        continue;
                    }
                    if (!inventory.hasMemberInspection()) {
                        continue;
                    }
                    final boolean found =
                            switch (spec.kind()) {
                                case CONSTRUCT -> {
                                    final ClassMembers members = inventory.readMembers(spec.owner());
                                    yield members != null && members.hasMethod("<init>", spec.descriptor());
                                }
                                case VIRTUAL, STATIC_CALL ->
                                    inventory.hasMethodInHierarchy(spec.owner(), spec.member(), spec.descriptor());
                                case GETTER, SETTER, FIELD ->
                                    inventory.hasFieldInHierarchy(spec.owner(), spec.member(), spec.descriptor());
                            };
                    if (!found) {
                        final String detail = spec.owner()
                                + "."
                                + spec.member()
                                + (spec.descriptor() != null ? spec.descriptor() : "");
                        recordMissing(missingByKey, tableName, "bindings." + id, detail, version);
                    }
                }
            }
        }

        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (final Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(
                    new MissingEntry(key.tableName(), key.entryKey(), key.className(), List.copyOf(entry.getValue())));
        }
        return new VerificationResult(inventoriesByVersion.size(), tablesChecked, 0, List.copyOf(missingEntries));
    }

    /** Offline schema and version-resolution validation for all declarative {@code host-bindings/*.json} tables. */
    static VerificationResult verifyHostBindingTablesOffline(
            final Collection<String> versions, final List<Path> hostBindingTablePaths) throws IOException {
        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();
        int tablesChecked = 0;
        for (final Path tablePath : hostBindingTablePaths) {
            final String tableName = tablePath.getFileName().toString();
            final String baseName = tableName.endsWith(".json")
                    ? tableName.substring(0, tableName.length() - ".json".length())
                    : tableName;
            try {
                HostBindingTable.parseForTest(baseName, Files.readString(tablePath));
            } catch (final RuntimeException failure) {
                recordMissing(missingByKey, tableName, "schema", failure.getMessage(), "<schema>");
            }
            tablesChecked++;
        }
        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (final Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(
                    new MissingEntry(key.tableName(), key.entryKey(), key.className(), List.copyOf(entry.getValue())));
        }
        return new VerificationResult(versions.size(), tablesChecked, 0, List.copyOf(missingEntries));
    }

    /**
     * Offline verification of sidecar binding completeness and reference resolution across all
     * reviewed versions without requiring local Cubism host JAR files.
     */
    static VerificationResult verifySidecarBindingsOffline(
            final Collection<String> versions,
            final Path catalogPath,
            final Path hostSymbolsPath,
            final List<Path> targetClassTablePaths,
            final Path memberBindingsPath)
            throws IOException {
        final List<String> allVersions = List.copyOf(versions);
        final Set<String> versionSet = new LinkedHashSet<>(allVersions);
        final JsonNode catalogRoot = MAPPER.readTree(catalogPath.toFile());
        final JsonNode symbolsNode = catalogRoot.path("symbols");
        final JsonNode sidecarTablesNode = memberBindingsPath != null
                ? MAPPER.readTree(memberBindingsPath.toFile()).path("tables")
                : null;
        final JsonNode hostSymbolsTable = hostSymbolsPath != null ? MAPPER.readTree(hostSymbolsPath.toFile()) : null;

        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();

        int catalogSymbolCount = 0;
        final Iterator<Map.Entry<String, JsonNode>> symIt = symbolsNode.fields();
        while (symIt.hasNext()) {
            symIt.next();
            catalogSymbolCount++;
        }

        final Set<String> knownTableNames = new LinkedHashSet<>();
        if (hostSymbolsPath != null) {
            knownTableNames.add(hostSymbolsPath.getFileName().toString());
        }
        for (Path tablePath : targetClassTablePaths) {
            knownTableNames.add(tablePath.getFileName().toString());
        }
        if (sidecarTablesNode != null && sidecarTablesNode.isObject()) {
            final Iterator<String> sidecarTableNames = sidecarTablesNode.fieldNames();
            while (sidecarTableNames.hasNext()) {
                final String sidecarTableName = sidecarTableNames.next();
                if (!knownTableNames.contains(sidecarTableName)) {
                    recordMissing(
                            missingByKey,
                            sidecarTableName,
                            "sidecar",
                            "<stale sidecar table: target table file not found>",
                            "<schema>");
                }
            }
        }

        int tablesChecked = 0;
        if (hostSymbolsPath != null) {
            verifyTableSidecarOffline(
                    hostSymbolsPath,
                    hostSymbolsTable,
                    symbolsNode,
                    hostSymbolsTable,
                    sidecarTablesNode,
                    versionSet,
                    missingByKey);
            tablesChecked++;
        }
        for (Path tablePath : targetClassTablePaths) {
            verifyTableSidecarOffline(
                    tablePath,
                    MAPPER.readTree(tablePath.toFile()),
                    symbolsNode,
                    hostSymbolsTable,
                    sidecarTablesNode,
                    versionSet,
                    missingByKey);
            tablesChecked++;
        }

        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(
                    new MissingEntry(key.tableName(), key.entryKey(), key.className(), List.copyOf(entry.getValue())));
        }
        return new VerificationResult(
                allVersions.size(), tablesChecked, catalogSymbolCount, List.copyOf(missingEntries));
    }

    private static void verifyTableSidecarOffline(
            final Path tablePath,
            final JsonNode table,
            final JsonNode catalogSymbols,
            final JsonNode hostSymbolsTable,
            final JsonNode sidecarTablesNode,
            final Set<String> availableVersions,
            final Map<MissingKey, List<String>> missingByKey) {
        final String tableName = tablePath.getFileName().toString();
        final List<String> supportedVersions = resolveSupportedVersions(table, availableVersions);
        final JsonNode sidecarTableNode =
                sidecarTablesNode != null && sidecarTablesNode.isObject() ? sidecarTablesNode.get(tableName) : null;

        if (sidecarTableNode != null && sidecarTableNode.isObject()) {
            final Set<String> declaredValueKeys = collectDeclaredValueKeys(table.get("values"));
            final Iterator<String> sidecarKeys = sidecarTableNode.fieldNames();
            while (sidecarKeys.hasNext()) {
                final String sidecarKey = sidecarKeys.next();
                if (!declaredValueKeys.contains(sidecarKey)) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "sidecar." + sidecarKey,
                            "<stale sidecar binding: key not found in table values>",
                            "<schema>");
                }
            }
        }

        for (String version : supportedVersions) {
            final List<String> rawEntries = resolveClassList(table, version);
            for (String raw : rawEntries) {
                if (raw.startsWith("@")) {
                    final String symbolId = raw.substring(1);
                    final JsonNode spec = catalogSymbols.get(symbolId);
                    if (spec == null) {
                        recordMissing(missingByKey, tableName, raw, "<unknown catalog symbol>", version);
                        continue;
                    }
                    final String resolved = resolveCatalogSymbol(spec, version);
                    if (resolved == null) {
                        recordMissing(missingByKey, tableName, raw, "<null catalog reference>", version);
                    }
                }
            }

            final Map<String, String> resolvedValues = resolveValues(table.get("values"), version);
            final Map<String, String> resolvedHostSymbols =
                    hostSymbolsTable != null ? resolveValues(hostSymbolsTable.get("values"), version) : Map.of();
            for (Map.Entry<String, String> valEntry : resolvedValues.entrySet()) {
                final String key = valEntry.getKey();
                final String value = valEntry.getValue();
                final String orphanBaseKey = orphanMetadataBaseKey(key, resolvedValues);
                if (orphanBaseKey != null) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "values." + key,
                            "<orphan metadata key: missing sibling '" + orphanBaseKey + "'>",
                            version);
                    continue;
                }
                if (value == null || key.endsWith(SYNTHETIC_SUFFIX) || key.endsWith(MEMBER_KIND_SUFFIX)) {
                    continue;
                }
                if ("true".equals(resolvedValues.get(key + SYNTHETIC_SUFFIX))) {
                    continue;
                }
                verifyValueEntryOffline(
                        tableName,
                        key,
                        value,
                        resolvedValues,
                        resolvedHostSymbols,
                        catalogSymbols,
                        sidecarTableNode,
                        missingByKey,
                        version);
            }
        }
    }

    private static void verifyValueEntryOffline(
            final String tableName,
            final String key,
            final String value,
            final Map<String, String> resolvedValues,
            final Map<String, String> resolvedHostSymbols,
            final JsonNode catalogSymbols,
            final JsonNode sidecarTableNode,
            final Map<MissingKey, List<String>> missingByKey,
            final String version) {
        if (value.indexOf('#') >= 0 && value.split("#", -1).length == 3) {
            return;
        }
        if (key.endsWith(PREFIX_KEY_SUFFIX) && isHostClassPath(value)) {
            return;
        }
        if (key.endsWith(OWNER_SUFFIX) || key.endsWith(DESCRIPTOR_SUFFIX)) {
            return;
        }
        final String rawOwner = resolvedValues.get(key + OWNER_SUFFIX);
        if (rawOwner != null && !rawOwner.isBlank()) {
            return;
        }

        final JsonNode sidecarSpec =
                sidecarTableNode != null && sidecarTableNode.isObject() ? sidecarTableNode.get(key) : null;
        if (sidecarSpec != null && !sidecarSpec.isNull()) {
            verifySidecarBindingOffline(
                    tableName,
                    key,
                    value,
                    sidecarSpec,
                    resolvedValues,
                    resolvedHostSymbols,
                    catalogSymbols,
                    missingByKey,
                    version);
            return;
        }

        if (extractReferencedHostClasses(value).isEmpty()) {
            recordMissing(
                    missingByKey,
                    tableName,
                    "values." + key,
                    "<unbound non-class value '" + value + "': declare binding in host-table-member-bindings.json>",
                    version);
        }
    }

    private static void verifySidecarBindingOffline(
            final String tableName,
            final String key,
            final String value,
            final JsonNode sidecarSpec,
            final Map<String, String> resolvedValues,
            final Map<String, String> resolvedHostSymbols,
            final JsonNode catalogSymbols,
            final Map<MissingKey, List<String>> missingByKey,
            final String version) {
        final ResolvedSidecarBinding binding = resolveSidecarBinding(sidecarSpec, version);
        if (binding.skipped()) {
            return;
        }
        final String kind = binding.kind();
        if (SIDECAR_KIND_LITERAL.equals(kind)) {
            if (isMemberLikeKey(key) && !isBooleanLiteralValue(value)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<forbidden literal binding for member key '"
                                + key
                                + "' (value='"
                                + value
                                + "'): declare kind='member' or kind='external_member' with reason>",
                        version);
            }
            return;
        }
        if (SIDECAR_KIND_EXTERNAL_MEMBER.equals(kind)) {
            if (binding.reason() == null || binding.reason().isBlank()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<external_member binding requires non-blank 'reason'>",
                        version);
            }
            return;
        }
        if (SIDECAR_KIND_NON_HOST_DESCRIPTOR.equals(kind)
                || SIDECAR_KIND_PREFIX.equals(kind)
                || SIDECAR_KIND_SYNTHETIC.equals(kind)
                || SIDECAR_KIND_CLASS.equals(kind)) {
            return;
        }
        if (!SIDECAR_KIND_MEMBER.equals(kind)) {
            recordMissing(missingByKey, tableName, "values." + key, "<invalid sidecar kind '" + kind + "'>", version);
            return;
        }
        if (binding.owners().isEmpty()) {
            recordMissing(missingByKey, tableName, "values." + key, "<unresolved sidecar owner 'null'>", version);
            return;
        }
        for (final String rawOwner : binding.owners()) {
            final String owner =
                    resolveSidecarOwner(rawOwner, resolvedValues, resolvedHostSymbols, catalogSymbols, version);
            if (owner == null || owner.isBlank()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<unresolved sidecar owner '" + rawOwner + "'>",
                        version);
                return;
            }
        }
        if (binding.descriptor() != null && binding.descriptor().startsWith(VALUE_REF_PREFIX)) {
            final String descriptor = resolveSidecarDescriptor(binding.descriptor(), resolvedValues);
            if (descriptor == null || descriptor.isBlank()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<unresolved sidecar descriptor '" + binding.descriptor() + "'>",
                        version);
            }
        }
    }

    private static void verifyTable(
            final Path tablePath,
            final JsonNode table,
            final JsonNode catalogSymbols,
            final JsonNode hostSymbolsTable,
            final JsonNode sidecarTablesNode,
            final Map<String, JarInventory> inventoriesByVersion,
            final Map<MissingKey, List<String>> missingByKey,
            final boolean verifyValues)
            throws IOException {
        final String tableName = tablePath.getFileName().toString();
        final List<String> supportedVersions = resolveSupportedVersions(table, inventoriesByVersion.keySet());
        final JsonNode sidecarTableNode =
                sidecarTablesNode != null && sidecarTablesNode.isObject() ? sidecarTablesNode.get(tableName) : null;

        if (verifyValues && sidecarTableNode != null && sidecarTableNode.isObject()) {
            final Set<String> declaredValueKeys = collectDeclaredValueKeys(table.get("values"));
            final Iterator<String> sidecarKeys = sidecarTableNode.fieldNames();
            while (sidecarKeys.hasNext()) {
                final String sidecarKey = sidecarKeys.next();
                if (!declaredValueKeys.contains(sidecarKey)) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "sidecar." + sidecarKey,
                            "<stale sidecar binding: key not found in table values>",
                            "<schema>");
                }
            }
        }

        for (String version : supportedVersions) {
            final JarInventory inventory = inventoriesByVersion.get(version);
            if (inventory == null) {
                continue;
            }
            final Set<String> jarClasses = inventory.classes();
            // Verify resolved class entries (default / overrides).
            final List<String> rawEntries = resolveClassList(table, version);
            for (String raw : rawEntries) {
                if (raw.startsWith("@")) {
                    final String symbolId = raw.substring(1);
                    final JsonNode spec = catalogSymbols.get(symbolId);
                    if (spec == null) {
                        recordMissing(missingByKey, tableName, raw, "<unknown catalog symbol>", version);
                        continue;
                    }
                    final String resolved = resolveCatalogSymbol(spec, version);
                    if (resolved == null) {
                        recordMissing(missingByKey, tableName, raw, "<null catalog reference>", version);
                    } else if (!jarClasses.contains(resolved)) {
                        recordMissing(missingByKey, tableName, raw, resolved, version);
                    }
                } else {
                    final String internal = normalizeInternalName(raw);
                    if (!jarClasses.contains(internal)) {
                        recordMissing(missingByKey, tableName, "classes", internal, version);
                    }
                }
            }

            // Verify class-typed and member-bound entries in values (default / overrides),
            // honoring <key>.synthetic == "true" and external sidecar bindings.
            if (!verifyValues) {
                continue;
            }
            final Map<String, String> resolvedValues = resolveValues(table.get("values"), version);
            final Map<String, String> resolvedHostSymbols =
                    hostSymbolsTable != null ? resolveValues(hostSymbolsTable.get("values"), version) : Map.of();
            for (Map.Entry<String, String> valEntry : resolvedValues.entrySet()) {
                final String key = valEntry.getKey();
                final String value = valEntry.getValue();
                final String orphanBaseKey = orphanMetadataBaseKey(key, resolvedValues);
                if (orphanBaseKey != null) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "values." + key,
                            "<orphan metadata key: missing sibling '" + orphanBaseKey + "'>",
                            version);
                    continue;
                }
                if (value == null || key.endsWith(SYNTHETIC_SUFFIX) || key.endsWith(MEMBER_KIND_SUFFIX)) {
                    continue;
                }
                if ("true".equals(resolvedValues.get(key + SYNTHETIC_SUFFIX))) {
                    continue;
                }
                verifyValueEntry(
                        tableName,
                        key,
                        value,
                        resolvedValues,
                        resolvedHostSymbols,
                        catalogSymbols,
                        sidecarTablesNode != null,
                        sidecarTableNode,
                        inventory,
                        missingByKey,
                        version);
            }
        }
    }

    private static void verifyValueEntry(
            final String tableName,
            final String key,
            final String value,
            final Map<String, String> resolvedValues,
            final Map<String, String> resolvedHostSymbols,
            final JsonNode catalogSymbols,
            final boolean enforceSidecarBindings,
            final JsonNode sidecarTableNode,
            final JarInventory inventory,
            final Map<MissingKey, List<String>> missingByKey,
            final String version)
            throws IOException {
        final Set<String> jarClasses = inventory.classes();

        // Compound owner#field#type spec (e.g. memory-leak-mitigation.json staticHolder.*).
        if (value.indexOf('#') >= 0) {
            final String[] parts = value.split("#", -1);
            if (parts.length == 3) {
                final String owner = normalizeInternalName(parts[0]);
                final String fieldName = parts[1];
                final String rawFieldType = parts[2];
                if (isHostClassPath(owner) && !jarClasses.contains(owner)) {
                    recordMissing(missingByKey, tableName, "values." + key, owner, version);
                }
                final String fieldTypeClass = extractClassFromTypeToken(rawFieldType);
                if (fieldTypeClass != null && !jarClasses.contains(fieldTypeClass)) {
                    recordMissing(missingByKey, tableName, "values." + key, fieldTypeClass, version);
                }
                if (inventory.hasMemberInspection() && jarClasses.contains(owner)) {
                    final String expectedDescriptor = toFieldDescriptor(rawFieldType);
                    final ClassMembers members = inventory.readMembers(owner);
                    if (members == null || !members.hasField(fieldName, expectedDescriptor)) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                "values." + key,
                                owner + "#" + fieldName + ":" + expectedDescriptor,
                                version);
                    }
                }
                return;
            }
        }

        // Package-prefix keys (e.g. deformerTablePrefix, partsTablePrefix) match either a class
        // or a package prefix containing at least one class in the JAR.
        if (key.endsWith(PREFIX_KEY_SUFFIX) && isHostClassPath(value)) {
            if (value.endsWith(".") || value.endsWith("/")) {
                return;
            }
            final String internal = normalizeInternalName(value);
            if (!jarClasses.contains(internal) && !hasPackagePrefix(jarClasses, internal + "/")) {
                recordMissing(missingByKey, tableName, "values." + key, internal, version);
            }
            return;
        }

        // Regular class references (binary names, internal names, .class resources, descriptors).
        final List<String> referencedClasses = extractReferencedHostClasses(value);
        for (String referencedClass : referencedClasses) {
            if (!jarClasses.contains(referencedClass)) {
                recordMissing(missingByKey, tableName, "values." + key, referencedClass, version);
            }
        }

        if (key.endsWith(OWNER_SUFFIX) || key.endsWith(DESCRIPTOR_SUFFIX)) {
            return;
        }

        // Values paired with explicit <key>.owner metadata in JSON are verified against ASM bytecode.
        final String rawOwner = resolvedValues.get(key + OWNER_SUFFIX);
        if (rawOwner != null && !rawOwner.isBlank()) {
            if (inventory.hasMemberInspection()) {
                final String owner = normalizeInternalName(rawOwner);
                if (jarClasses.contains(owner)) {
                    final String descriptor = resolvedValues.get(key + DESCRIPTOR_SUFFIX);
                    final String memberKind = resolvedValues.get(key + MEMBER_KIND_SUFFIX);
                    verifyExplicitMember(
                            tableName, key, owner, value, descriptor, memberKind, inventory, missingByKey, version);
                }
            }
            return;
        }

        // External sidecar manifest bindings (member verification or explicit non-member classification).
        final JsonNode sidecarSpec =
                sidecarTableNode != null && sidecarTableNode.isObject() ? sidecarTableNode.get(key) : null;
        if (sidecarSpec != null && !sidecarSpec.isNull()) {
            verifySidecarBinding(
                    tableName,
                    key,
                    value,
                    sidecarSpec,
                    resolvedValues,
                    resolvedHostSymbols,
                    catalogSymbols,
                    inventory,
                    missingByKey,
                    version);
            return;
        }

        if (enforceSidecarBindings && referencedClasses.isEmpty()) {
            recordMissing(
                    missingByKey,
                    tableName,
                    "values." + key,
                    "<unbound non-class value '" + value + "': declare binding in host-table-member-bindings.json>",
                    version);
        }
    }

    private static void verifySidecarBinding(
            final String tableName,
            final String key,
            final String value,
            final JsonNode sidecarSpec,
            final Map<String, String> resolvedValues,
            final Map<String, String> resolvedHostSymbols,
            final JsonNode catalogSymbols,
            final JarInventory inventory,
            final Map<MissingKey, List<String>> missingByKey,
            final String version)
            throws IOException {
        final ResolvedSidecarBinding binding = resolveSidecarBinding(sidecarSpec, version);
        if (binding.skipped()) {
            return;
        }
        final String kind = binding.kind();
        if (SIDECAR_KIND_LITERAL.equals(kind)) {
            if (isMemberLikeKey(key) && !isBooleanLiteralValue(value)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<forbidden literal binding for member key '"
                                + key
                                + "' (value='"
                                + value
                                + "'): declare kind='member' or kind='external_member' with reason>",
                        version);
            }
            return;
        }
        if (SIDECAR_KIND_EXTERNAL_MEMBER.equals(kind)) {
            if (binding.reason() == null || binding.reason().isBlank()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<external_member binding requires non-blank 'reason'>",
                        version);
            }
            return;
        }
        if (SIDECAR_KIND_NON_HOST_DESCRIPTOR.equals(kind)
                || SIDECAR_KIND_PREFIX.equals(kind)
                || SIDECAR_KIND_SYNTHETIC.equals(kind)) {
            return;
        }
        if (SIDECAR_KIND_CLASS.equals(kind)) {
            final String internal = normalizeInternalName(value);
            if (!inventory.classes().contains(internal)) {
                recordMissing(missingByKey, tableName, "values." + key, internal, version);
            }
            return;
        }
        if (!SIDECAR_KIND_MEMBER.equals(kind)) {
            recordMissing(missingByKey, tableName, "values." + key, "<invalid sidecar kind '" + kind + "'>", version);
            return;
        }
        if (binding.owners().isEmpty()) {
            recordMissing(missingByKey, tableName, "values." + key, "<unresolved sidecar owner 'null'>", version);
            return;
        }
        final String descriptor = resolveSidecarDescriptor(binding.descriptor(), resolvedValues);
        for (final String rawOwner : binding.owners()) {
            final String owner =
                    resolveSidecarOwner(rawOwner, resolvedValues, resolvedHostSymbols, catalogSymbols, version);
            if (owner == null || owner.isBlank()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<unresolved sidecar owner '" + rawOwner + "'>",
                        version);
                continue;
            }
            if (!inventory.classes().contains(owner)) {
                recordMissing(missingByKey, tableName, "values." + key, owner, version);
                continue;
            }
            if (inventory.hasMemberInspection()) {
                verifyExplicitMember(
                        tableName,
                        key,
                        owner,
                        value,
                        descriptor,
                        binding.memberKind(),
                        inventory,
                        missingByKey,
                        version);
            }
        }
    }

    private static ResolvedSidecarBinding resolveSidecarBinding(final JsonNode spec, final String version) {
        String kind = textOrNull(spec.get("kind"));
        List<String> owners = readSidecarOwners(spec);
        String memberKind = textOrNull(spec.get("memberKind"));
        String descriptor = textOrNull(spec.get("descriptor"));
        String reason = textOrNull(spec.get("reason"));

        final JsonNode overrides = spec.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                if (!matchesVersionSpec(version, entry.getKey())) {
                    continue;
                }
                final JsonNode patch = entry.getValue();
                if (patch == null || patch.isNull()) {
                    return new ResolvedSidecarBinding(null, List.of(), null, null, null, true);
                }
                if (patch.isTextual()) {
                    owners = List.of(patch.asText());
                } else if (patch.isObject()) {
                    if (patch.has("kind")) {
                        kind = textOrNull(patch.get("kind"));
                    }
                    if (patch.has("owner") || patch.has("owners")) {
                        owners = readSidecarOwners(patch);
                    }
                    if (patch.has("memberKind")) {
                        memberKind = textOrNull(patch.get("memberKind"));
                    }
                    if (patch.has("descriptor")) {
                        descriptor = textOrNull(patch.get("descriptor"));
                    }
                    if (patch.has("reason")) {
                        reason = textOrNull(patch.get("reason"));
                    }
                }
            }
        }
        if (kind == null && (!owners.isEmpty() || memberKind != null)) {
            kind = SIDECAR_KIND_MEMBER;
        }
        return new ResolvedSidecarBinding(kind, List.copyOf(owners), memberKind, descriptor, reason, false);
    }

    private static List<String> readSidecarOwners(final JsonNode node) {
        final JsonNode ownersNode = node.get("owners");
        if (ownersNode != null && ownersNode.isArray()) {
            return readStringArray(ownersNode);
        }
        final String singleOwner = textOrNull(node.get("owner"));
        return singleOwner != null ? List.of(singleOwner) : List.of();
    }

    private static boolean isMemberLikeKey(final String key) {
        return key.endsWith("Method") || key.endsWith("Getter") || key.endsWith("Setter") || key.endsWith("Field");
    }

    private static boolean isBooleanLiteralValue(final String value) {
        return "true".equals(value) || "false".equals(value);
    }

    private static String resolveSidecarOwner(
            final String rawOwner,
            final Map<String, String> resolvedValues,
            final Map<String, String> resolvedHostSymbols,
            final JsonNode catalogSymbols,
            final String version) {
        if (rawOwner == null || rawOwner.isBlank()) {
            return null;
        }
        if (rawOwner.startsWith(VALUE_REF_PREFIX)) {
            final String refKey = rawOwner.substring(VALUE_REF_PREFIX.length());
            final String refValue = resolvedValues.get(refKey);
            return refValue == null || refValue.isBlank() ? null : normalizeClassReference(refValue);
        }
        if (rawOwner.startsWith(HOST_SYMBOL_REF_PREFIX)) {
            final String refKey = rawOwner.substring(HOST_SYMBOL_REF_PREFIX.length());
            final String refValue = resolvedHostSymbols.get(refKey);
            return refValue == null || refValue.isBlank() ? null : normalizeClassReference(refValue);
        }
        if (rawOwner.startsWith("@")) {
            final JsonNode spec = catalogSymbols.get(rawOwner.substring(1));
            return spec == null ? null : resolveCatalogSymbol(spec, version);
        }
        return normalizeClassReference(rawOwner);
    }

    private static String resolveSidecarDescriptor(
            final String rawDescriptor, final Map<String, String> resolvedValues) {
        if (rawDescriptor == null || rawDescriptor.isBlank()) {
            return null;
        }
        if (rawDescriptor.startsWith(VALUE_REF_PREFIX)) {
            final String refKey = rawDescriptor.substring(VALUE_REF_PREFIX.length());
            return resolvedValues.get(refKey);
        }
        return rawDescriptor;
    }

    private static String normalizeClassReference(final String raw) {
        final String stripped =
                raw.endsWith(CLASS_SUFFIX) ? raw.substring(0, raw.length() - CLASS_SUFFIX.length()) : raw;
        return normalizeInternalName(stripped);
    }

    private static String orphanMetadataBaseKey(final String key, final Map<String, String> resolvedValues) {
        final String[] suffixes = {OWNER_SUFFIX, DESCRIPTOR_SUFFIX, MEMBER_KIND_SUFFIX, SYNTHETIC_SUFFIX};
        for (String suffix : suffixes) {
            if (key.endsWith(suffix) && key.length() > suffix.length()) {
                final String baseKey = key.substring(0, key.length() - suffix.length());
                if (!resolvedValues.containsKey(baseKey)) {
                    return baseKey;
                }
                return null;
            }
        }
        return null;
    }

    private static Set<String> collectDeclaredValueKeys(final JsonNode valuesNode) {
        if (valuesNode == null || !valuesNode.isObject()) {
            return Set.of();
        }
        final Set<String> keys = new LinkedHashSet<>();
        final JsonNode def = valuesNode.get("default");
        if (def != null && def.isObject()) {
            def.fieldNames().forEachRemaining(keys::add);
        }
        final JsonNode overrides = valuesNode.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<JsonNode> it = overrides.elements();
            while (it.hasNext()) {
                final JsonNode patch = it.next();
                if (patch != null && patch.isObject()) {
                    patch.fieldNames().forEachRemaining(keys::add);
                }
            }
        }
        return keys;
    }

    private static String textOrNull(final JsonNode node) {
        return node == null || node.isNull() || !node.isTextual() ? null : node.asText();
    }

    private static void verifyExplicitMember(
            final String tableName,
            final String key,
            final String owner,
            final String memberName,
            final String descriptor,
            final String memberKind,
            final JarInventory inventory,
            final Map<MissingKey, List<String>> missingByKey,
            final String version)
            throws IOException {
        final ClassMembers members = inventory.readMembers(owner);
        final boolean isField =
                "field".equals(memberKind) || (memberKind == null && descriptor != null && !descriptor.startsWith("("));
        final boolean isMethod =
                "method".equals(memberKind) || (memberKind == null && descriptor != null && descriptor.startsWith("("));
        if (isField) {
            if (members == null || !members.hasField(memberName, descriptor)) {
                final String detail = owner + "#" + memberName + (descriptor != null ? ":" + descriptor : "");
                recordMissing(missingByKey, tableName, "values." + key, detail, version);
            }
        } else if (isMethod) {
            if (members == null || !members.hasMethod(memberName, descriptor)) {
                final String detail = owner + "." + memberName + (descriptor != null ? descriptor : "()");
                recordMissing(missingByKey, tableName, "values." + key, detail, version);
            }
        } else if (members == null || !members.hasAnyMember(memberName)) {
            recordMissing(missingByKey, tableName, "values." + key, owner + "#" + memberName, version);
        }
    }

    private static List<String> resolveSupportedVersions(final JsonNode table, final Set<String> availableVersions) {
        final JsonNode supportedSince = table.get("supportedSince");
        if (supportedSince == null || supportedSince.isNull() || !supportedSince.isTextual()) {
            return List.copyOf(availableVersions);
        }
        final String minVersion = supportedSince.asText();
        final List<String> result = new ArrayList<>();
        for (String version : availableVersions) {
            if (compareVersions(version, minVersion) >= 0) {
                result.add(version);
            }
        }
        return result;
    }

    private static String resolveCatalogSymbol(final JsonNode spec, final String version) {
        final JsonNode overrides = spec.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                if (matchesVersionSpec(version, entry.getKey())) {
                    final JsonNode value = entry.getValue();
                    return value.isNull() ? null : normalizeInternalName(value.asText());
                }
            }
        }
        final JsonNode def = spec.get("default");
        return def == null || def.isNull() ? null : normalizeInternalName(def.asText());
    }

    private static List<String> resolveClassList(final JsonNode table, final String version) {
        final JsonNode overrides = table.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                if (matchesVersionSpec(version, entry.getKey())) {
                    return readStringArray(entry.getValue());
                }
            }
        }
        return readStringArray(table.get("default"));
    }

    private static Map<String, String> resolveValues(final JsonNode valuesNode, final String version) {
        if (valuesNode == null || !valuesNode.isObject()) {
            return Map.of();
        }
        final Map<String, String> merged = new LinkedHashMap<>();
        final JsonNode def = valuesNode.get("default");
        if (def != null && def.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = def.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                merged.put(
                        entry.getKey(),
                        entry.getValue().isNull() ? null : entry.getValue().asText());
            }
        }
        final JsonNode overrides = valuesNode.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> rangeEntry = it.next();
                if (matchesVersionSpec(version, rangeEntry.getKey())
                        && rangeEntry.getValue().isObject()) {
                    final Iterator<Map.Entry<String, JsonNode>> patchIt =
                            rangeEntry.getValue().fields();
                    while (patchIt.hasNext()) {
                        final Map.Entry<String, JsonNode> patch = patchIt.next();
                        merged.put(
                                patch.getKey(),
                                patch.getValue().isNull()
                                        ? null
                                        : patch.getValue().asText());
                    }
                }
            }
        }
        return merged;
    }

    private static List<String> extractReferencedHostClasses(final String value) {
        final List<String> classes = new ArrayList<>();
        final Matcher matcher = DESCRIPTOR_CLASS_PATTERN.matcher(value);
        while (matcher.find()) {
            classes.add(matcher.group(1));
        }
        if (!classes.isEmpty()) {
            return classes;
        }
        if (value.endsWith(".") || value.endsWith("/")) {
            return List.of();
        }
        if (value.endsWith(CLASS_SUFFIX)) {
            final String stripped = value.substring(0, value.length() - CLASS_SUFFIX.length());
            if (isHostClassPath(stripped)) {
                return List.of(normalizeInternalName(stripped));
            }
            return List.of();
        }
        if (isHostClassPath(value)) {
            return List.of(normalizeInternalName(value));
        }
        return List.of();
    }

    private static boolean isHostClassPath(final String value) {
        return value.startsWith("com.live2d.")
                || value.startsWith("com/live2d/")
                || value.startsWith("jp.live2d.")
                || value.startsWith("jp/live2d/")
                || value.startsWith("jp.noids.")
                || value.startsWith("jp/noids/")
                || value.startsWith("dev.turboism.")
                || value.startsWith("dev/turboism/");
    }

    private static boolean hasPackagePrefix(final Set<String> jarClasses, final String prefix) {
        for (String cls : jarClasses) {
            if (cls.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String extractClassFromTypeToken(final String rawType) {
        final Matcher matcher = DESCRIPTOR_CLASS_PATTERN.matcher(rawType);
        if (matcher.find()) {
            return matcher.group(1);
        }
        if (isHostClassPath(rawType)) {
            return normalizeInternalName(rawType);
        }
        return null;
    }

    private static String toFieldDescriptor(final String rawType) {
        if (rawType.length() == 1 && "BCDFIJSZ".indexOf(rawType.charAt(0)) >= 0) {
            return rawType;
        }
        if (rawType.startsWith("[") || (rawType.startsWith("L") && rawType.endsWith(";"))) {
            return rawType;
        }
        return "L" + normalizeInternalName(rawType) + ";";
    }

    private static List<String> readStringArray(final JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        final List<String> list = new ArrayList<>(node.size());
        for (JsonNode elem : node) {
            if (elem.isTextual()) {
                list.add(elem.asText());
            }
        }
        return list;
    }

    private static String normalizeInternalName(final String name) {
        return name.replace('.', '/');
    }

    private static boolean matchesVersionSpec(final String version, final String spec) {
        final int rangeIdx = spec.indexOf("..");
        if (rangeIdx < 0) {
            return version.equals(spec);
        }
        final String start = spec.substring(0, rangeIdx);
        final String end = spec.substring(rangeIdx + 2);
        return compareVersions(version, start) >= 0 && compareVersions(version, end) <= 0;
    }

    private static int compareVersions(final String left, final String right) {
        final String[] a = left.split("\\.");
        final String[] b = right.split("\\.");
        final int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            final int ai = i < a.length ? Integer.parseInt(a[i]) : 0;
            final int bi = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (ai != bi) {
                return Integer.compare(ai, bi);
            }
        }
        return 0;
    }

    private static void recordMissing(
            final Map<MissingKey, List<String>> missingByKey,
            final String tableName,
            final String entryKey,
            final String className,
            final String version) {
        missingByKey
                .computeIfAbsent(new MissingKey(tableName, entryKey, className), ignored -> new ArrayList<>())
                .add(version);
    }

    private record ResolvedSidecarBinding(
            String kind, List<String> owners, String memberKind, String descriptor, String reason, boolean skipped) {}

    private record MissingKey(String tableName, String entryKey, String className) {}
}
