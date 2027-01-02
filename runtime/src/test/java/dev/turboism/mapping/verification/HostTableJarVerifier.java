package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipTarget;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateTarget;
import dev.turboism.mapping.schema.HostTableValidator;
import dev.turboism.mapping.verification.contract.HostBindingTable;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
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
    private static final Pattern FIELD_NAME_KEY_PATTERN =
            Pattern.compile("(?:^|[._])field(?:$|[A-Z0-9_])|Field(?:$|[A-Z0-9_])");
    private static final Pattern METHOD_NAME_KEY_PATTERN =
            Pattern.compile("(?:^|[._])method(?:$|[A-Z0-9_])|Method(?:$|[A-Z0-9_])");
    private static final String CLASS_SUFFIX = ".class";
    private static final String SYNTHETIC_SUFFIX = ".synthetic";
    private static final String OWNER_SUFFIX = ".owner";
    private static final String DESCRIPTOR_SUFFIX = ".descriptor";
    private static final String MEMBER_KIND_SUFFIX = ".memberKind";
    private static final String PREFIX_KEY_SUFFIX = "Prefix";
    private static final String SIDECAR_KIND_MEMBER = "member";
    private static final String SIDECAR_KIND_EXTERNAL_MEMBER = "external_member";

    /**
     * Sidecar member entries on shared {@code target-classes} / {@code host-bindings} tables that
     * are exclusively ASM bytecode-instrumentation targets and have no runtime
     * {@link HostTableHandleBinder} counterpart. Any other unmatched sidecar member entry on a shared
     * table fails closed.
     */
    private static final Map<String, Set<String>> TRANSFORMER_ONLY_SHARED_SIDECAR_KEYS = Map.of(
            "atlas-interactive-render.json",
            Set.of(
                    "cameraCanvasField",
                    "cameraScrollField",
                    "editLayerShapeRebuildMethod",
                    "editLayerShapeSetterMethod",
                    "inspectorIconTimerMethod",
                    "inspectorSyncMethod",
                    "inspectorTableSyncMethod",
                    "robotMoveMethod",
                    "wheelZoomMethod"),
            "memory-leak-mitigation.json",
            Set.of("artMeshAlphaCompMethod", "deformerCloseMethod", "deformerInitFlagField", "partsCloseMethod"),
            "parts-tree-custom-object.json",
            Set.of("attachTableMethod", "buildTreeMethod", "inspectorSetSelectionMethod", "tableValueMethod"),
            "canvas-overlay.json",
            Set.of("keyPressedMethod", "mouseActionMethod", "updateSceneMethod"),
            "deformer-tree-custom-object.json",
            Set.of("attachTableMethod", "buildTreeMethod"));

    private static final String SIDECAR_KIND_CLASS = "class";
    private static final String SIDECAR_KIND_CLASS_SUFFIX = "class_suffix";
    private static final String SIDECAR_KIND_DESCRIPTOR_FRAGMENT = "descriptor_fragment";
    private static final String SIDECAR_KIND_LITERAL = "literal";
    private static final String SIDECAR_KIND_NON_HOST_DESCRIPTOR = "non_host_descriptor";
    private static final String SIDECAR_KIND_PREFIX = "prefix";
    private static final String SIDECAR_KIND_SYNTHETIC = "synthetic";
    private static final Pattern NON_OBFUSCATED_PACKAGE_SEGMENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]+");
    private static final String VALUE_REF_PREFIX = "@value:";
    private static final String HOST_SYMBOL_REF_PREFIX = "@hostSymbol:";
    private static final List<String> SIBLING_DESCRIPTOR_SUFFIXES = List.of("Descriptor", "Desc");
    private static final List<String> SIBLING_MEMBER_KEY_SUFFIXES = List.of("Method", "Field", "Name");
    private static final int SHORT_OBFUSCATED_NAME_MAX_LENGTH = 2;
    private static final Set<String> DEFAULT_FORBIDDEN_SUPER_NAMES =
            Set.of("kotlin/jvm/internal/Lambda", "java/lang/Enum");

    private HostTableJarVerifier() {}

    /** Structural class metadata parsed in a single ASM9 pass without reading method bodies. */
    record ClassStructure(
            int access, String superName, Set<String> interfaces, Set<String> constructors, ClassMembers members) {
        ClassStructure {
            interfaces = interfaces == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(interfaces));
            constructors =
                    constructors == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(constructors));
        }
    }

    /** Required field or method member assertion inside a {@link ClassIdentityContract}. */
    record RequiredMemberContract(String memberKind, String name, String descriptor) {}

    /** Declarative semantic identity contract verifying that a resolved host class matches its expected role. */
    record ClassIdentityContract(
            String expectedSuperName,
            Set<String> allowedSuperNames,
            Set<String> forbiddenSuperNames,
            Set<String> requiredInterfaces,
            Set<String> requiredConstructors,
            List<RequiredMemberContract> requiredMembers) {
        ClassIdentityContract {
            allowedSuperNames = allowedSuperNames == null
                    ? Set.of()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(allowedSuperNames));
            forbiddenSuperNames = forbiddenSuperNames == null
                    ? Set.of()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(forbiddenSuperNames));
            requiredInterfaces = requiredInterfaces == null
                    ? Set.of()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(requiredInterfaces));
            requiredConstructors = requiredConstructors == null
                    ? Set.of()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(requiredConstructors));
            requiredMembers = requiredMembers == null ? List.of() : List.copyOf(requiredMembers);
        }

        /**
         * Effective forbidden superclasses: defaults to {@code kotlin/jvm/internal/Lambda} and
         * {@code java/lang/Enum} unless explicitly allowed by {@code expectedSuperName} or
         * {@code allowedSuperNames}.
         */
        Set<String> effectiveForbiddenSuperNames() {
            final Set<String> effective = new LinkedHashSet<>(DEFAULT_FORBIDDEN_SUPER_NAMES);
            effective.addAll(forbiddenSuperNames);
            if (expectedSuperName != null) {
                effective.remove(expectedSuperName);
            }
            effective.removeAll(allowedSuperNames);
            return Collections.unmodifiableSet(effective);
        }
    }

    /** Declared field and method descriptors plus method access flags and supertypes parsed from a class file via ASM. */
    record ClassMembers(
            Map<String, Set<String>> fields,
            Map<String, Set<String>> methods,
            Map<MethodKey, Integer> methodAccess,
            String superName,
            List<String> interfaces) {

        ClassMembers {
            methodAccess =
                    methodAccess == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(methodAccess));
            interfaces = interfaces == null ? List.of() : List.copyOf(interfaces);
        }

        ClassMembers(final Map<String, Set<String>> fields, final Map<String, Set<String>> methods) {
            this(fields, methods, Map.of(), null, List.of());
        }

        ClassMembers(
                final Map<String, Set<String>> fields,
                final Map<String, Set<String>> methods,
                final Map<MethodKey, Integer> methodAccess) {
            this(fields, methods, methodAccess, null, List.of());
        }

        boolean hasFieldNamed(final String name) {
            return fields.containsKey(name);
        }

        boolean hasMethodNamed(final String name) {
            return methods.containsKey(name);
        }

        boolean hasField(final String name, final String expectedDescriptor) {
            if (expectedDescriptor == null || expectedDescriptor.isBlank()) {
                return false;
            }
            final Set<String> descriptors = fields.get(name);
            return descriptors != null && descriptors.contains(expectedDescriptor);
        }

        boolean hasMethod(final String name, final String expectedDescriptor) {
            if (expectedDescriptor == null || expectedDescriptor.isBlank()) {
                return false;
            }
            final Set<String> descriptors = methods.get(name);
            return descriptors != null && descriptors.contains(expectedDescriptor);
        }

        int methodOverloadCount(final String name) {
            final Set<String> descriptors = methods.get(name);
            return descriptors == null ? 0 : descriptors.size();
        }

        Integer methodAccess(final String name, final String descriptor) {
            return methodAccess.get(new MethodKey(name, descriptor));
        }

        boolean hasAnyMember(final String name) {
            return fields.containsKey(name) || methods.containsKey(name);
        }

        boolean matchesDescriptorFragment(final String owner, final String fragment, final String memberKind) {
            if (fragment == null || fragment.isEmpty()) {
                return false;
            }
            final boolean checkFields = memberKind == null || "field".equals(memberKind);
            final boolean checkMethods = memberKind == null || "method".equals(memberKind);
            if (checkFields) {
                for (final Map.Entry<String, Set<String>> entry : fields.entrySet()) {
                    final String fieldName = entry.getKey();
                    for (final String descriptor : entry.getValue()) {
                        if (descriptor.contains(fragment)
                                || (owner + "." + fieldName + ":" + descriptor).contains(fragment)) {
                            return true;
                        }
                    }
                }
            }
            if (checkMethods) {
                for (final Map.Entry<String, Set<String>> entry : methods.entrySet()) {
                    final String methodName = entry.getKey();
                    for (final String descriptor : entry.getValue()) {
                        if (descriptor.contains(fragment)
                                || (owner + "." + methodName + descriptor).contains(fragment)) {
                            return true;
                        }
                    }
                }
            }
            return false;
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
        private final Map<String, ClassStructure> structureCache;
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
            this.structureCache = new HashMap<>();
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
            final JarInventory inventory = new JarInventory(classes, List.of(), Map.of(), true, members, classBytes);
            for (final Map.Entry<String, byte[]> entry : classBytes.entrySet()) {
                final ClassStructure structure = parseClassStructure(entry.getValue());
                inventory.structureCache.put(entry.getKey(), structure);
                inventory.memberCache.put(entry.getKey(), structure.members());
                inventory.interfacesCache.put(entry.getKey(), structure.interfaces());
            }
            return inventory;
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

        /**
         * Reads and caches single-pass ASM9 structural metadata (access, superName, interfaces,
         * constructor descriptors, and declared members) for a class, or {@code null} when absent.
         */
        ClassStructure readStructure(final String internalClassName) throws IOException {
            if (structureCache.containsKey(internalClassName)) {
                return structureCache.get(internalClassName);
            }
            final byte[] bytes = readClassBytes(internalClassName);
            if (bytes == null) {
                structureCache.put(internalClassName, null);
                memberCache.putIfAbsent(internalClassName, null);
                interfacesCache.putIfAbsent(internalClassName, null);
                return null;
            }
            final ClassStructure parsed = parseClassStructure(bytes);
            structureCache.put(internalClassName, parsed);
            memberCache.put(internalClassName, parsed.members());
            interfacesCache.put(internalClassName, parsed.interfaces());
            return parsed;
        }

        ClassMembers readMembers(final String internalClassName) throws IOException {
            if (memberCache.containsKey(internalClassName)) {
                return memberCache.get(internalClassName);
            }
            final ClassStructure structure = readStructure(internalClassName);
            return structure == null ? null : structure.members();
        }

        /**
         * Reads and caches the internal name of the direct superclass of a class in this inventory
         * via ASM9, or {@code null} when absent.
         */
        String readSuperName(final String internalClassName) throws IOException {
            if (superNameCache.containsKey(internalClassName)) {
                return superNameCache.get(internalClassName);
            }
            final ClassStructure structure = readStructure(internalClassName);
            final String superName = structure == null ? null : structure.superName();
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
                    final boolean matched = (descriptor == null || descriptor.isBlank())
                            ? members.hasFieldNamed(name)
                            : members.hasField(name, descriptor);
                    if (matched) {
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
                                        || descriptor.isBlank()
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
            final ClassStructure structure = readStructure(internalClassName);
            return structure == null ? null : structure.interfaces();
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
            final ClassStructure structure = readStructure(internalClassName);
            return structure == null ? null : structure.access();
        }

        byte[] readClassBytes(final String internalClassName) throws IOException {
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

    /** Parses class structure (access, superName, interfaces, constructors, and members) in a single ASM9 pass. */
    static ClassStructure parseClassStructure(final byte[] bytecode) {
        final int[] classAccess = new int[1];
        final String[] classSuperName = new String[1];
        final Set<String> classInterfaces = new LinkedHashSet<>();
        final Set<String> constructors = new LinkedHashSet<>();
        final Map<String, Set<String>> fields = new LinkedHashMap<>();
        final Map<String, Set<String>> methods = new LinkedHashMap<>();
        final Map<MethodKey, Integer> methodAccess = new LinkedHashMap<>();
        final ClassReader reader = new ClassReader(bytecode);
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
                        classAccess[0] = access;
                        classSuperName[0] = superName;
                        if (interfaces != null) {
                            Collections.addAll(classInterfaces, interfaces);
                        }
                    }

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
                        if ("<init>".equals(name)) {
                            constructors.add(descriptor);
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return new ClassStructure(
                classAccess[0],
                classSuperName[0],
                classInterfaces,
                constructors,
                new ClassMembers(fields, methods, methodAccess, classSuperName[0], List.copyOf(classInterfaces)));
    }

    /** Parses declared field and method descriptors, method access flags, and supertypes from raw class bytecode using ASM9. */
    static ClassMembers parseClassMembers(final byte[] bytecode) {
        return parseClassStructure(bytecode).members();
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

    /**
     * Overload-risk annotation for a historical descriptor-omitting method binding whose target host
     * class declares multiple same-name overloads.
     */
    record OverloadRiskEntry(
            String entryId,
            String owner,
            String memberName,
            int maxOverloadCount,
            boolean shortObfuscatedName,
            String versionWithMaxOverloads) {

        String format() {
            final String tag = shortObfuscatedName ? "HIGH-RISK short-obfuscated" : "multi-overload";
            return entryId
                    + " ("
                    + owner
                    + "."
                    + memberName
                    + ", overloads="
                    + maxOverloadCount
                    + " in "
                    + versionWithMaxOverloads
                    + ", "
                    + tag
                    + ")";
        }
    }

    /** Bidirectional ratchet result for {@code host-table-descriptor-coverage-baseline.json}. */
    record DescriptorBaselineCheckResult(
            Set<String> unexpectedMissingDescriptorMembers,
            Set<String> staleBaselineEntries,
            List<OverloadRiskEntry> highRiskOverloads) {

        boolean isSuccess() {
            return unexpectedMissingDescriptorMembers.isEmpty() && staleBaselineEntries.isEmpty();
        }

        String formatFailureSummary() {
            final Map<String, OverloadRiskEntry> riskByEntryId = new HashMap<>(highRiskOverloads.size());
            for (final OverloadRiskEntry risk : highRiskOverloads) {
                riskByEntryId.put(risk.entryId(), risk);
            }
            final StringBuilder sb = new StringBuilder("Host table descriptor coverage ratchet failed:");
            if (!unexpectedMissingDescriptorMembers.isEmpty()) {
                sb.append('\n')
                        .append("  Unexpected new member bindings omitting descriptor (")
                        .append(unexpectedMissingDescriptorMembers.size())
                        .append("):");
                for (final String entry : unexpectedMissingDescriptorMembers) {
                    sb.append('\n').append("    - ").append(entry);
                    final OverloadRiskEntry risk = riskByEntryId.get(entry);
                    if (risk != null) {
                        sb.append(" [overloads=").append(risk.maxOverloadCount());
                        if (risk.shortObfuscatedName()) {
                            sb.append(", short-obfuscated");
                        }
                        sb.append(']');
                    }
                }
            }
            if (!staleBaselineEntries.isEmpty()) {
                sb.append('\n')
                        .append("  Stale missingDescriptorMembers baseline entries (remove fixed entries from"
                                + " baseline) (")
                        .append(staleBaselineEntries.size())
                        .append("):");
                for (final String entry : staleBaselineEntries) {
                    sb.append('\n').append("    - ").append(entry);
                }
            }
            return sb.toString();
        }
    }

    record VerificationResult(
            int versionsChecked,
            int tablesChecked,
            int catalogSymbolsChecked,
            List<MissingEntry> missingEntries,
            Set<String> missingDescriptorMembers,
            List<OverloadRiskEntry> highRiskOverloads) {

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

        /** Formats top high-risk overloaded baseline entries sorted by overload count descending. */
        String formatOverloadRiskSummary(final int limit) {
            final long shortCount = highRiskOverloads.stream()
                    .filter(OverloadRiskEntry::shortObfuscatedName)
                    .count();
            final StringBuilder sb = new StringBuilder();
            sb.append("High-risk descriptor-omitting method bindings: ")
                    .append(highRiskOverloads.size())
                    .append(" multi-overload (")
                    .append(shortCount)
                    .append(" short 1-2 char obfuscated)");
            final int shown = Math.min(Math.max(limit, 0), highRiskOverloads.size());
            for (int i = 0; i < shown; i++) {
                sb.append('\n').append("  - ").append(highRiskOverloads.get(i).format());
            }
            return sb.toString();
        }
    }

    /**
     * Evaluates the strict bidirectional ratchet between observed descriptor-omitting member
     * bindings and the externalized JSON baseline manifest.
     */
    static DescriptorBaselineCheckResult verifyDescriptorBaseline(
            final VerificationResult result, final Path baselinePath) throws IOException {
        final JsonNode root = MAPPER.readTree(Files.readString(baselinePath, StandardCharsets.UTF_8));
        final JsonNode array = root.get("missingDescriptorMembers");
        if (array == null || !array.isArray()) {
            throw new IllegalStateException("Missing missingDescriptorMembers array in " + baselinePath);
        }
        final Set<String> baselineEntries = new TreeSet<>();
        for (final JsonNode item : array) {
            baselineEntries.add(item.asText());
        }
        final Set<String> observed = result.missingDescriptorMembers();
        final Set<String> unexpected = new TreeSet<>();
        for (final String entry : observed) {
            if (!baselineEntries.contains(entry)) {
                unexpected.add(entry);
            }
        }
        final Set<String> stale = new TreeSet<>();
        for (final String entry : baselineEntries) {
            if (!observed.contains(entry)) {
                stale.add(entry);
            }
        }
        return new DescriptorBaselineCheckResult(
                Collections.unmodifiableSet(unexpected),
                Collections.unmodifiableSet(stale),
                result.highRiskOverloads());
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
        final JsonNode sidecarRoot = memberBindingsPath != null ? MAPPER.readTree(memberBindingsPath.toFile()) : null;
        final JsonNode sidecarTablesNode = sidecarRoot != null ? sidecarRoot.path("tables") : null;
        final JsonNode sidecarCatalogNode = sidecarRoot != null ? sidecarRoot.path("catalog") : null;
        final JsonNode hostSymbolsTable =
                hostSymbolsPath != null ? readAndExpandHostTable(hostSymbolsPath, allVersions) : null;

        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();
        final Set<String> missingDescriptorMembers = new TreeSet<>();
        final Map<String, OverloadRiskEntry> overloadRisksByEntryId = new LinkedHashMap<>();

        if (sidecarCatalogNode != null && sidecarCatalogNode.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> catalogContractIt = sidecarCatalogNode.fields();
            while (catalogContractIt.hasNext()) {
                final Map.Entry<String, JsonNode> contractEntry = catalogContractIt.next();
                final String contractSymbolId = contractEntry.getKey();
                if (!symbolsNode.has(contractSymbolId)) {
                    recordMissing(
                            missingByKey,
                            catalogPath.getFileName().toString(),
                            "sidecar.catalog." + contractSymbolId,
                            "<stale sidecar catalog contract: symbol not found in host-class-catalog.json>",
                            "<schema>");
                }
                validateClassIdentityContractSchema(
                        catalogPath.getFileName().toString(), contractSymbolId, contractEntry.getValue(), missingByKey);
            }
        }

        if (sidecarRoot != null) {
            verifySidecarCatalogAndTableCoverage(
                    allVersions,
                    catalogPath.getFileName().toString(),
                    symbolsNode,
                    hostSymbolsPath,
                    targetClassTablePaths,
                    sidecarCatalogNode,
                    sidecarTablesNode,
                    missingByKey);
        }

        // 1. Verify host-class-catalog.json across all provided JAR versions.
        int catalogSymbolCount = 0;
        final Iterator<Map.Entry<String, JsonNode>> symIt = symbolsNode.fields();
        while (symIt.hasNext()) {
            final Map.Entry<String, JsonNode> entry = symIt.next();
            final String symbolId = entry.getKey();
            final JsonNode spec = entry.getValue();
            final JsonNode catalogContractSpec = sidecarCatalogNode != null && sidecarCatalogNode.isObject()
                    ? sidecarCatalogNode.get(symbolId)
                    : null;
            catalogSymbolCount++;
            for (String version : allVersions) {
                final String resolved = resolveCatalogSymbol(spec, version);
                if (resolved == null) {
                    continue;
                }
                final JarInventory inventory = inventoriesByVersion.get(version);
                if (!inventory.classes().contains(resolved)) {
                    recordMissing(missingByKey, catalogPath.getFileName().toString(), symbolId, resolved, version);
                } else if (sidecarRoot != null) {
                    final ClassIdentityContract contract = catalogContractSpec != null && !catalogContractSpec.isNull()
                            ? resolveClassIdentityContract(catalogContractSpec, version)
                            : null;
                    if (contract == null) {
                        recordMissing(
                                missingByKey,
                                catalogPath.getFileName().toString(),
                                symbolId,
                                resolved + "<semantic_contract: missing ClassIdentityContract>",
                                version);
                    } else {
                        verifyClassIdentityContract(
                                catalogPath.getFileName().toString(),
                                symbolId,
                                resolved,
                                contract,
                                inventory,
                                missingByKey,
                                version);
                    }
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
                    sidecarCatalogNode,
                    inventoriesByVersion,
                    missingByKey,
                    missingDescriptorMembers,
                    overloadRisksByEntryId,
                    true);
            tablesChecked++;
        }
        for (Path tablePath : targetClassTablePaths) {
            verifyTable(
                    tablePath,
                    readAndExpandHostTable(tablePath, allVersions),
                    symbolsNode,
                    hostSymbolsTable,
                    sidecarTablesNode,
                    sidecarCatalogNode,
                    inventoriesByVersion,
                    missingByKey,
                    missingDescriptorMembers,
                    overloadRisksByEntryId,
                    true);
            tablesChecked++;
        }

        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(
                    new MissingEntry(key.tableName(), key.entryKey(), key.className(), List.copyOf(entry.getValue())));
        }
        final List<OverloadRiskEntry> sortedOverloadRisks = new ArrayList<>(overloadRisksByEntryId.values());
        sortedOverloadRisks.sort(Comparator.comparingInt(OverloadRiskEntry::maxOverloadCount)
                .reversed()
                .thenComparing(Comparator.comparing(OverloadRiskEntry::shortObfuscatedName)
                        .reversed())
                .thenComparing(OverloadRiskEntry::entryId));
        return new VerificationResult(
                allVersions.size(),
                tablesChecked,
                catalogSymbolCount,
                List.copyOf(missingEntries),
                Collections.unmodifiableSet(missingDescriptorMembers),
                List.copyOf(sortedOverloadRisks));
    }

    /**
     * Verifies all declarative {@code host-bindings/*.json} tables (classes, descriptors, and
     * exact-descriptor members along superclass and interface hierarchies) against all provided
     * reviewed Cubism JAR inventories.
     */
    static VerificationResult verifyHostBindingTables(
            final Map<String, JarInventory> inventoriesByVersion, final List<Path> hostBindingTablePaths)
            throws IOException {
        return verifyHostBindingTables(inventoriesByVersion, hostBindingTablePaths, null, null, List.of(), null);
    }

    /**
     * Verifies all declarative {@code host-bindings/*.json} tables against all reviewed Cubism JAR
     * inventories AND cross-checks them against {@code host-class-catalog.json}, canonical
     * {@code target-classes/*.json} tables, and {@code scripts/verification-sources/host-table-member-bindings.json}
     * (including catalog {@link ClassIdentityContract} enforcement and shared-table drift checks).
     */
    static VerificationResult verifyHostBindingTables(
            final Map<String, JarInventory> inventoriesByVersion,
            final List<Path> hostBindingTablePaths,
            final Path catalogPath,
            final Path hostSymbolsPath,
            final List<Path> targetClassTablePaths,
            final Path memberBindingsPath)
            throws IOException {
        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();
        final JsonNode catalogSymbols =
                catalogPath != null ? MAPPER.readTree(catalogPath.toFile()).path("symbols") : null;
        final JsonNode sidecarRoot = memberBindingsPath != null ? MAPPER.readTree(memberBindingsPath.toFile()) : null;
        final JsonNode sidecarTables = sidecarRoot != null ? sidecarRoot.path("tables") : null;
        final JsonNode sidecarCatalog = sidecarRoot != null ? sidecarRoot.path("catalog") : null;
        final List<String> allVersions = List.copyOf(inventoriesByVersion.keySet());
        final JsonNode hostSymbolsRoot =
                hostSymbolsPath != null ? readAndExpandHostTable(hostSymbolsPath, allVersions) : null;
        final Map<String, Path> targetTablesByName = indexByFileName(targetClassTablePaths);

        // Build per-version reverse lookup from resolved catalog class -> catalog identity contract spec.
        final Map<String, Map<String, JsonNode>> catalogContractsByVersionAndClass = new HashMap<>();
        if (catalogSymbols != null && sidecarCatalog != null && sidecarCatalog.isObject()) {
            for (final String version : inventoriesByVersion.keySet()) {
                final Map<String, JsonNode> byClass = new HashMap<>();
                final Iterator<Map.Entry<String, JsonNode>> it = sidecarCatalog.fields();
                while (it.hasNext()) {
                    final Map.Entry<String, JsonNode> entry = it.next();
                    final JsonNode symNode = catalogSymbols.get(entry.getKey());
                    if (symNode != null) {
                        final String resolved = resolveCatalogSymbolForVersion(symNode, version);
                        if (resolved != null && !resolved.isBlank()) {
                            byClass.put(resolved, entry.getValue());
                        }
                    }
                }
                catalogContractsByVersionAndClass.put(version, byClass);
            }
        }

        int tablesChecked = 0;
        for (final Path tablePath : hostBindingTablePaths) {
            final String tableName = tablePath.getFileName().toString();
            final String baseName = tableName.endsWith(".json")
                    ? tableName.substring(0, tableName.length() - ".json".length())
                    : tableName;
            final HostBindingTable.Table table = HostBindingTable.parseForTest(baseName, Files.readString(tablePath));
            tablesChecked++;

            final Path sharedTargetTable = targetTablesByName.get(tableName);
            final JsonNode sharedTargetRoot =
                    sharedTargetTable != null ? readAndExpandHostTable(sharedTargetTable, allVersions) : null;
            final JsonNode sharedSidecarTable =
                    sidecarTables != null && sidecarTables.isObject() ? sidecarTables.get(tableName) : null;

            for (final String version : table.supportedVersions()) {
                final JarInventory inventory = inventoriesByVersion.get(version);
                if (inventory == null) {
                    continue;
                }
                final Set<String> jarClasses = inventory.classes();
                final Map<String, JsonNode> versionCatalogContracts =
                        catalogContractsByVersionAndClass.getOrDefault(version, Map.of());

                for (final Map.Entry<String, HostBindingTable.ClassSpec> entry :
                        table.classesForVersion(version).entrySet()) {
                    final HostBindingTable.ClassSpec spec = entry.getValue();
                    if (spec.external()) {
                        continue;
                    }
                    if (!jarClasses.contains(spec.internalName())) {
                        recordMissing(
                                missingByKey, tableName, "classes." + entry.getKey(), spec.internalName(), version);
                    } else {
                        final JsonNode contractSpec = versionCatalogContracts.get(spec.internalName());
                        if (contractSpec != null) {
                            verifyClassIdentityContract(
                                    tableName,
                                    "classes." + entry.getKey(),
                                    spec.internalName(),
                                    resolveClassIdentityContract(contractSpec, version),
                                    inventory,
                                    missingByKey,
                                    version);
                        }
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
                    if (spec.kind() == HostBindingTable.MemberKind.FIELD
                            && (spec.descriptor() == null || spec.descriptor().isBlank())) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                "bindings." + id,
                                spec.owner() + "." + spec.member() + " <missing field descriptor>",
                                version);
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

                if (sharedTargetRoot != null && sharedSidecarTable != null && sharedSidecarTable.isObject()) {
                    crossCheckSharedTableDrift(
                            tableName,
                            table,
                            version,
                            sharedTargetRoot,
                            sharedSidecarTable,
                            hostSymbolsRoot,
                            catalogSymbols,
                            missingByKey);
                }
                crossCheckModelUpdateDependencies(tableName, table, version, missingByKey);
            }
        }

        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (final Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(
                    new MissingEntry(key.tableName(), key.entryKey(), key.className(), List.copyOf(entry.getValue())));
        }
        return new VerificationResult(
                inventoriesByVersion.size(), tablesChecked, 0, List.copyOf(missingEntries), Set.of(), List.of());
    }

    /** Offline schema and version-resolution validation for all declarative {@code host-bindings/*.json} tables. */
    static VerificationResult verifyHostBindingTablesOffline(
            final Collection<String> versions, final List<Path> hostBindingTablePaths) throws IOException {
        return verifyHostBindingTablesOffline(versions, hostBindingTablePaths, null, null, List.of(), null);
    }

    /**
     * Offline schema, exact-field-descriptor, and canonical sidecar cross-check validation for all
     * declarative {@code host-bindings/*.json} tables without requiring local Cubism JARs.
     */
    static VerificationResult verifyHostBindingTablesOffline(
            final Collection<String> versions,
            final List<Path> hostBindingTablePaths,
            final Path catalogPath,
            final Path hostSymbolsPath,
            final List<Path> targetClassTablePaths,
            final Path memberBindingsPath)
            throws IOException {
        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();
        final JsonNode catalogSymbols =
                catalogPath != null ? MAPPER.readTree(catalogPath.toFile()).path("symbols") : null;
        final JsonNode sidecarRoot = memberBindingsPath != null ? MAPPER.readTree(memberBindingsPath.toFile()) : null;
        final JsonNode sidecarTables = sidecarRoot != null ? sidecarRoot.path("tables") : null;
        final JsonNode hostSymbolsRoot =
                hostSymbolsPath != null ? readAndExpandHostTable(hostSymbolsPath, versions) : null;
        final Map<String, Path> targetTablesByName = indexByFileName(targetClassTablePaths);

        int tablesChecked = 0;
        for (final Path tablePath : hostBindingTablePaths) {
            final String tableName = tablePath.getFileName().toString();
            final String baseName = tableName.endsWith(".json")
                    ? tableName.substring(0, tableName.length() - ".json".length())
                    : tableName;
            final HostBindingTable.Table table;
            try {
                table = HostBindingTable.parseForTest(baseName, Files.readString(tablePath));
            } catch (final RuntimeException failure) {
                recordMissing(missingByKey, tableName, "schema", failure.getMessage(), "<schema>");
                tablesChecked++;
                continue;
            }
            tablesChecked++;

            final Path sharedTargetTable = targetTablesByName.get(tableName);
            final JsonNode sharedTargetRoot =
                    sharedTargetTable != null ? readAndExpandHostTable(sharedTargetTable, versions) : null;
            final JsonNode sharedSidecarTable =
                    sidecarTables != null && sidecarTables.isObject() ? sidecarTables.get(tableName) : null;

            for (final String version : table.supportedVersions()) {
                for (final Map.Entry<String, HostBindingTable.BindingSpec> entry :
                        table.bindingsForVersion(version).entrySet()) {
                    final HostBindingTable.BindingSpec spec = entry.getValue();
                    if (!spec.external()
                            && spec.kind() == HostBindingTable.MemberKind.FIELD
                            && (spec.descriptor() == null || spec.descriptor().isBlank())) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                "bindings." + entry.getKey(),
                                spec.owner() + "." + spec.member() + " <missing field descriptor>",
                                version);
                    }
                }
                if (sharedTargetRoot != null && sharedSidecarTable != null && sharedSidecarTable.isObject()) {
                    crossCheckSharedTableDrift(
                            tableName,
                            table,
                            version,
                            sharedTargetRoot,
                            sharedSidecarTable,
                            hostSymbolsRoot,
                            catalogSymbols,
                            missingByKey);
                }
                crossCheckModelUpdateDependencies(tableName, table, version, missingByKey);
            }
        }
        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (final Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(
                    new MissingEntry(key.tableName(), key.entryKey(), key.className(), List.copyOf(entry.getValue())));
        }
        return new VerificationResult(
                versions.size(), tablesChecked, 0, List.copyOf(missingEntries), Set.of(), List.of());
    }

    private static Map<String, Path> indexByFileName(final List<Path> paths) {
        if (paths == null || paths.isEmpty()) {
            return Map.of();
        }
        final Map<String, Path> byName = new HashMap<>(paths.size());
        for (final Path path : paths) {
            byName.put(path.getFileName().toString(), path);
        }
        return byName;
    }

    private static String resolveCatalogSymbolForVersion(final JsonNode symNode, final String version) {
        if (symNode.isTextual()) {
            return symNode.asText();
        }
        if (!symNode.isObject()) {
            return null;
        }
        String resolved = symNode.has("default") && symNode.get("default").isTextual()
                ? symNode.get("default").asText()
                : null;
        final JsonNode overrides = symNode.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                if (matchesVersionSpec(version, entry.getKey())) {
                    resolved =
                            entry.getValue().isNull() ? null : entry.getValue().asText(null);
                }
            }
        }
        return resolved;
    }

    private static void crossCheckSharedTableDrift(
            final String tableName,
            final HostBindingTable.Table bindingTable,
            final String version,
            final JsonNode targetTableRoot,
            final JsonNode sidecarTable,
            final JsonNode hostSymbolsRoot,
            final JsonNode catalogSymbols,
            final Map<MissingKey, List<String>> missingByKey) {
        final Map<String, String> resolvedValues =
                resolveValues(targetTableRoot.get("values"), version, catalogSymbols);
        final Map<String, String> resolvedHostSymbols = hostSymbolsRoot != null
                ? resolveValues(hostSymbolsRoot.get("values"), version, catalogSymbols)
                : Map.of();
        final Map<String, HostBindingTable.BindingSpec> bindings = bindingTable.bindingsForVersion(version);
        final Set<String> transformerOnlyKeys = TRANSFORMER_ONLY_SHARED_SIDECAR_KEYS.getOrDefault(tableName, Set.of());

        // Direction 1 (fail-closed): every canonical sidecar member entry on a shared table must
        // either match a declarative host-binding (with identical owner, member, and descriptor)
        // or be explicitly listed as bytecode-transformer-only.
        final Iterator<Map.Entry<String, JsonNode>> sidecarIt = sidecarTable.fields();
        while (sidecarIt.hasNext()) {
            final Map.Entry<String, JsonNode> sidecarEntry = sidecarIt.next();
            final String sidecarKey = sidecarEntry.getKey();
            final ResolvedSidecarBinding sidecarBinding = resolveSidecarBinding(sidecarEntry.getValue(), version);
            if (sidecarBinding == null || !SIDECAR_KIND_MEMBER.equals(sidecarBinding.kind())) {
                continue;
            }
            final String sidecarMember = resolvedValues.get(sidecarKey);
            if (sidecarMember == null) {
                continue;
            }
            final String matchedBindingId = findMatchingBindingId(sidecarKey, bindings);
            if (matchedBindingId == null) {
                if (!transformerOnlyKeys.contains(sidecarKey)) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "sidecar." + sidecarKey,
                            "<unmatched shared sidecar member: no corresponding binding in host-bindings/"
                                    + tableName
                                    + ">",
                            version);
                }
                continue;
            }
            if (transformerOnlyKeys.contains(sidecarKey)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "sidecar." + sidecarKey,
                        "<stale transformer-only allowlist entry: matched host-bindings/"
                                + tableName
                                + " binding '"
                                + matchedBindingId
                                + "'>",
                        version);
            }
            final HostBindingTable.BindingSpec spec = bindings.get(matchedBindingId);
            final Set<String> sidecarOwners = new LinkedHashSet<>();
            for (final String rawOwner : sidecarBinding.owners()) {
                final String owner =
                        resolveSidecarOwner(rawOwner, resolvedValues, resolvedHostSymbols, catalogSymbols, version);
                if (owner != null && !owner.isBlank()) {
                    sidecarOwners.add(owner);
                }
            }
            final String sidecarDescriptor = resolveSidecarDescriptor(sidecarBinding.descriptor(), resolvedValues);
            final boolean ownerMatch = sidecarOwners.contains(spec.owner());
            final boolean memberMatch = sidecarMember.equals(spec.member());
            final boolean descriptorMatch = Objects.equals(sidecarDescriptor, spec.descriptor());
            if (!ownerMatch || !memberMatch || !descriptorMatch) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "bindings." + matchedBindingId,
                        "<drift vs target-classes/"
                                + tableName
                                + " sidecar '"
                                + sidecarKey
                                + "': host-binding="
                                + spec.owner()
                                + "."
                                + spec.member()
                                + (spec.descriptor() != null ? spec.descriptor() : "<null>")
                                + " vs sidecar="
                                + sidecarOwners
                                + "."
                                + sidecarMember
                                + (sidecarDescriptor != null ? sidecarDescriptor : "<null>")
                                + ">",
                        version);
            }
        }

        // Direction 2: if a declarative host-binding corresponds to a sidecar member key that is
        // absent from target-classes values for this version, fail closed on version-gate drift.
        for (final Map.Entry<String, HostBindingTable.BindingSpec> entry : bindings.entrySet()) {
            final String bindingId = entry.getKey();
            final String matchedKey = findMatchingSidecarKey(bindingId, sidecarTable);
            if (matchedKey == null) {
                continue;
            }
            final ResolvedSidecarBinding sidecarBinding = resolveSidecarBinding(sidecarTable.get(matchedKey), version);
            if (sidecarBinding == null || !SIDECAR_KIND_MEMBER.equals(sidecarBinding.kind())) {
                continue;
            }
            if (!resolvedValues.containsKey(matchedKey)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "bindings." + bindingId,
                        "<drift vs target-classes/"
                                + tableName
                                + " sidecar '"
                                + matchedKey
                                + "': active in host-bindings but absent in target-classes>",
                        version);
            }
        }
    }

    private static void crossCheckModelUpdateDependencies(
            final String tableName,
            final HostBindingTable.Table bindingTable,
            final String version,
            final Map<MissingKey, List<String>> missingByKey) {
        if ("model-update-skip.json".equals(tableName)) {
            final var targetOpt = ModelUpdateSkipTarget.forReviewedVersion(version);
            if (targetOpt.isEmpty()) {
                return;
            }
            final Collection<HostBindingTable.BindingSpec> bindings =
                    bindingTable.bindingsForVersion(version).values();
            for (final ModelUpdateSkipTarget.Dep dep : targetOpt.get().dependencies()) {
                final String owner = dep.owner().replace('.', '/');
                final boolean found = bindings.stream()
                        .anyMatch(spec -> owner.equals(spec.owner())
                                && dep.name().equals(spec.member())
                                && dep.descriptor().equals(spec.descriptor()));
                if (!found) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "modelUpdateSkip.dep",
                            "<missing ModelUpdateSkipTarget dependency in host-bindings/model-update-skip.json: "
                                    + owner
                                    + "."
                                    + dep.name()
                                    + dep.descriptor()
                                    + ">",
                            version);
                }
            }
        } else if ("incremental-update.json".equals(tableName)) {
            final var targetOpt = IncrementalUpdateTarget.forReviewedVersion(version);
            if (targetOpt.isEmpty()) {
                return;
            }
            final Collection<HostBindingTable.BindingSpec> bindings =
                    bindingTable.bindingsForVersion(version).values();
            for (final IncrementalUpdateTarget.Dep dep : targetOpt.get().dependencies()) {
                final String owner = dep.owner().replace('.', '/');
                final boolean found = bindings.stream()
                        .anyMatch(spec -> owner.equals(spec.owner())
                                && dep.name().equals(spec.member())
                                && dep.descriptor().equals(spec.descriptor()));
                if (!found) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "incrementalUpdate.dep",
                            "<missing IncrementalUpdateTarget dependency in host-bindings/incremental-update.json: "
                                    + owner
                                    + "."
                                    + dep.name()
                                    + dep.descriptor()
                                    + ">",
                            version);
                }
            }
        }
    }

    private static String findMatchingBindingId(
            final String sidecarKey, final Map<String, HostBindingTable.BindingSpec> bindings) {
        if (bindings.containsKey(sidecarKey)) {
            return sidecarKey;
        }
        for (final String suffix : List.of("Method", "Member", "Field")) {
            if (sidecarKey.endsWith(suffix) && sidecarKey.length() > suffix.length()) {
                final String candidate = sidecarKey.substring(0, sidecarKey.length() - suffix.length());
                if (bindings.containsKey(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private static String findMatchingSidecarKey(final String bindingId, final JsonNode sidecarTable) {
        if (sidecarTable.has(bindingId)) {
            return bindingId;
        }
        for (final String suffix : List.of("Method", "Member", "Field")) {
            final String candidate = bindingId + suffix;
            if (sidecarTable.has(candidate)) {
                return candidate;
            }
        }
        return null;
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
        final JsonNode sidecarRoot = memberBindingsPath != null ? MAPPER.readTree(memberBindingsPath.toFile()) : null;
        final JsonNode sidecarTablesNode = sidecarRoot != null ? sidecarRoot.path("tables") : null;
        final JsonNode sidecarCatalogNode = sidecarRoot != null ? sidecarRoot.path("catalog") : null;
        final JsonNode hostSymbolsTable =
                hostSymbolsPath != null ? readAndExpandHostTable(hostSymbolsPath, allVersions) : null;

        final Map<MissingKey, List<String>> missingByKey = new LinkedHashMap<>();
        final Set<String> missingDescriptorMembers = new TreeSet<>();

        int catalogSymbolCount = 0;
        final Iterator<Map.Entry<String, JsonNode>> symIt = symbolsNode.fields();
        while (symIt.hasNext()) {
            final Map.Entry<String, JsonNode> symEntry = symIt.next();
            final String symbolId = symEntry.getKey();
            final JsonNode spec = symEntry.getValue();
            catalogSymbolCount++;
            if (spec != null && spec.isObject()) {
                for (final String version : allVersions) {
                    final String resolved = resolveCatalogSymbol(spec, version);
                    if (resolved != null
                            && (resolved.isBlank()
                                    || resolved.contains("@")
                                    || !HostTableValidator.isValidInternalClassName(resolved))) {
                        recordMissing(
                                missingByKey,
                                catalogPath.getFileName().toString(),
                                symbolId,
                                "<invalid catalog symbol target '" + resolved + "'>",
                                version);
                    }
                }
            }
        }

        if (sidecarCatalogNode != null && sidecarCatalogNode.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> catalogContractIt = sidecarCatalogNode.fields();
            while (catalogContractIt.hasNext()) {
                final Map.Entry<String, JsonNode> contractEntry = catalogContractIt.next();
                final String contractSymbolId = contractEntry.getKey();
                if (!symbolsNode.has(contractSymbolId)) {
                    recordMissing(
                            missingByKey,
                            catalogPath.getFileName().toString(),
                            "sidecar.catalog." + contractSymbolId,
                            "<stale sidecar catalog contract: symbol not found in host-class-catalog.json>",
                            "<schema>");
                }
                validateClassIdentityContractSchema(
                        catalogPath.getFileName().toString(), contractSymbolId, contractEntry.getValue(), missingByKey);
            }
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

        if (sidecarRoot != null) {
            verifySidecarCatalogAndTableCoverage(
                    versionSet,
                    catalogPath.getFileName().toString(),
                    symbolsNode,
                    hostSymbolsPath,
                    targetClassTablePaths,
                    sidecarCatalogNode,
                    sidecarTablesNode,
                    missingByKey);
        }

        int tablesChecked = 0;
        if (hostSymbolsPath != null) {
            verifyTableSidecarOffline(
                    hostSymbolsPath,
                    hostSymbolsTable,
                    symbolsNode,
                    hostSymbolsTable,
                    sidecarTablesNode,
                    sidecarCatalogNode,
                    versionSet,
                    missingByKey,
                    missingDescriptorMembers);
            tablesChecked++;
        }
        for (Path tablePath : targetClassTablePaths) {
            verifyTableSidecarOffline(
                    tablePath,
                    readAndExpandHostTable(tablePath, allVersions),
                    symbolsNode,
                    hostSymbolsTable,
                    sidecarTablesNode,
                    sidecarCatalogNode,
                    versionSet,
                    missingByKey,
                    missingDescriptorMembers);
            tablesChecked++;
        }

        final List<MissingEntry> missingEntries = new ArrayList<>(missingByKey.size());
        for (Map.Entry<MissingKey, List<String>> entry : missingByKey.entrySet()) {
            final MissingKey key = entry.getKey();
            missingEntries.add(
                    new MissingEntry(key.tableName(), key.entryKey(), key.className(), List.copyOf(entry.getValue())));
        }
        return new VerificationResult(
                allVersions.size(),
                tablesChecked,
                catalogSymbolCount,
                List.copyOf(missingEntries),
                Collections.unmodifiableSet(missingDescriptorMembers),
                List.of());
    }

    private static void verifyTableSidecarOffline(
            final Path tablePath,
            final JsonNode table,
            final JsonNode catalogSymbols,
            final JsonNode hostSymbolsTable,
            final JsonNode sidecarTablesNode,
            final JsonNode sidecarCatalogNode,
            final Set<String> availableVersions,
            final Map<MissingKey, List<String>> missingByKey,
            final Set<String> missingDescriptorMembers)
            throws IOException {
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

            final Map<String, String> resolvedValues = resolveValues(table.get("values"), version, catalogSymbols);
            final Map<String, String> resolvedHostSymbols = hostSymbolsTable != null
                    ? resolveValues(hostSymbolsTable.get("values"), version, catalogSymbols)
                    : Map.of();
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
                        sidecarCatalogNode,
                        missingByKey,
                        missingDescriptorMembers,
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
            final JsonNode sidecarCatalogNode,
            final Map<MissingKey, List<String>> missingByKey,
            final Set<String> missingDescriptorMembers,
            final String version)
            throws IOException {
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
            final String inlineDesc = resolvedValues.get(key + DESCRIPTOR_SUFFIX);
            if (inlineDesc == null || inlineDesc.isBlank()) {
                checkMissingDescriptorAndSiblings(
                        tableName, key, resolvedValues, missingByKey, missingDescriptorMembers, version);
            }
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
                    sidecarCatalogNode,
                    missingByKey,
                    missingDescriptorMembers,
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
            final JsonNode sidecarCatalogNode,
            final Map<MissingKey, List<String>> missingByKey,
            final Set<String> missingDescriptorMembers,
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
        if (SIDECAR_KIND_PREFIX.equals(kind)) {
            if (extractStrictPrefixPackage(value) == null) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid prefix binding '"
                                + value
                                + "': must be a non-obfuscated host package or descriptor prefix without '$'>",
                        version);
            }
            return;
        }
        if (SIDECAR_KIND_CLASS_SUFFIX.equals(kind)) {
            validateClassIdentityContractSchema(tableName, "values." + key, sidecarSpec, missingByKey);
            if (binding.base() == null || binding.base().isBlank()) {
                recordMissing(missingByKey, tableName, "values." + key, "<unresolved sidecar base 'null'>", version);
                return;
            }
            final String resolvedBase =
                    resolveSidecarOwner(binding.base(), resolvedValues, resolvedHostSymbols, catalogSymbols, version);
            if (resolvedBase == null || resolvedBase.isBlank()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<unresolved sidecar base '" + binding.base() + "'>",
                        version);
                return;
            }
            if (!validateSidecarOwnerReference(
                    tableName,
                    key,
                    "base",
                    binding.base(),
                    resolvedBase,
                    sidecarCatalogNode,
                    null,
                    missingByKey,
                    version)) {
                return;
            }
            final String composed = composeClassSuffixTarget(resolvedBase, value);
            if (composed == null) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid class_suffix target '" + resolvedBase + value + "'>",
                        version);
            }
            return;
        }
        if (SIDECAR_KIND_DESCRIPTOR_FRAGMENT.equals(kind)) {
            if (binding.memberKind() != null
                    && !"field".equals(binding.memberKind())
                    && !"method".equals(binding.memberKind())) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid descriptor_fragment memberKind '" + binding.memberKind() + "'>",
                        version);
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
                if (!validateSidecarOwnerReference(
                        tableName, key, "owner", rawOwner, owner, sidecarCatalogNode, null, missingByKey, version)) {
                    return;
                }
            }
            return;
        }
        if (SIDECAR_KIND_CLASS.equals(kind)) {
            validateClassIdentityContractSchema(tableName, "values." + key, sidecarSpec, missingByKey);
            return;
        }
        if (SIDECAR_KIND_NON_HOST_DESCRIPTOR.equals(kind) || SIDECAR_KIND_SYNTHETIC.equals(kind)) {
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
            if (!validateSidecarOwnerReference(
                    tableName, key, "owner", rawOwner, owner, sidecarCatalogNode, null, missingByKey, version)) {
                return;
            }
        }
        if (binding.descriptor() == null || binding.descriptor().isBlank()) {
            checkMissingDescriptorAndSiblings(
                    tableName, key, resolvedValues, missingByKey, missingDescriptorMembers, version);
            return;
        }
        final String descriptor = resolveSidecarDescriptor(binding.descriptor(), resolvedValues);
        if (binding.descriptor().startsWith(VALUE_REF_PREFIX) && (descriptor == null || descriptor.isBlank())) {
            recordMissing(
                    missingByKey,
                    tableName,
                    "values." + key,
                    "<unresolved sidecar descriptor '" + binding.descriptor() + "'>",
                    version);
            return;
        }
        if (validateMemberDescriptorAndKind(
                tableName, key, binding.memberKind(), descriptor, binding.reason(), missingByKey, version)) {
            validateAdditionalMemberMetadata(tableName, key, binding, resolvedValues, missingByKey, version);
        }
    }

    private static void verifyTable(
            final Path tablePath,
            final JsonNode table,
            final JsonNode catalogSymbols,
            final JsonNode hostSymbolsTable,
            final JsonNode sidecarTablesNode,
            final JsonNode sidecarCatalogNode,
            final Map<String, JarInventory> inventoriesByVersion,
            final Map<MissingKey, List<String>> missingByKey,
            final Set<String> missingDescriptorMembers,
            final Map<String, OverloadRiskEntry> overloadRisksByEntryId,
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

        final Set<String> allDefaultPackageClasses = collectDefaultPackageClasses(inventoriesByVersion);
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
                    } else if (sidecarCatalogNode != null && sidecarCatalogNode.isObject()) {
                        final JsonNode catalogContractSpec = sidecarCatalogNode.get(symbolId);
                        final ClassIdentityContract contract =
                                catalogContractSpec != null && !catalogContractSpec.isNull()
                                        ? resolveClassIdentityContract(catalogContractSpec, version)
                                        : null;
                        if (contract == null) {
                            recordMissing(
                                    missingByKey,
                                    tableName,
                                    raw,
                                    resolved + "<semantic_contract: missing ClassIdentityContract>",
                                    version);
                        } else {
                            verifyClassIdentityContract(
                                    tableName, raw, resolved, contract, inventory, missingByKey, version);
                        }
                    }
                } else {
                    final String internal = normalizeInternalName(raw);
                    if (!jarClasses.contains(internal)) {
                        recordMissing(missingByKey, tableName, "classes", internal, version);
                    } else if (sidecarCatalogNode != null && HostTableValidator.isObfuscatedClassName(internal)) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                "classes",
                                internal + "<semantic_contract: raw obfuscated class must reference a @catalog symbol>",
                                version);
                    }
                }
            }

            // Verify class-typed and member-bound entries in values (default / overrides),
            // honoring <key>.synthetic == "true" and external sidecar bindings.
            if (!verifyValues) {
                continue;
            }
            final Map<String, String> resolvedValues = resolveValues(table.get("values"), version, catalogSymbols);
            final Map<String, String> resolvedHostSymbols = hostSymbolsTable != null
                    ? resolveValues(hostSymbolsTable.get("values"), version, catalogSymbols)
                    : Map.of();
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
                        sidecarCatalogNode,
                        inventory,
                        allDefaultPackageClasses,
                        missingByKey,
                        missingDescriptorMembers,
                        overloadRisksByEntryId,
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
            final JsonNode sidecarCatalogNode,
            final JarInventory inventory,
            final Set<String> allDefaultPackageClasses,
            final Map<MissingKey, List<String>> missingByKey,
            final Set<String> missingDescriptorMembers,
            final Map<String, OverloadRiskEntry> overloadRisksByEntryId,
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
                if (isStructuredHostClass(owner) && !jarClasses.contains(owner)) {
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
            final String descriptor = resolvedValues.get(key + DESCRIPTOR_SUFFIX);
            if (descriptor == null || descriptor.isBlank()) {
                checkMissingDescriptorAndSiblings(
                        tableName, key, resolvedValues, missingByKey, missingDescriptorMembers, version);
            }
            if (inventory.hasMemberInspection()) {
                final String owner = normalizeInternalName(rawOwner);
                if (jarClasses.contains(owner)) {
                    final String memberKind = resolvedValues.get(key + MEMBER_KIND_SUFFIX);
                    verifyExplicitMember(
                            tableName,
                            key,
                            owner,
                            value,
                            descriptor,
                            memberKind,
                            inventory,
                            missingByKey,
                            overloadRisksByEntryId,
                            version);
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
                    sidecarCatalogNode,
                    inventory,
                    missingByKey,
                    missingDescriptorMembers,
                    overloadRisksByEntryId,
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
        } else if (!enforceSidecarBindings
                && referencedClasses.isEmpty()
                && HostClassClassifier.defaultPolicy().isDefaultPackageHostClass(value)
                && !isMemberLikeKey(key)
                && !isBooleanLiteralValue(value)
                && allDefaultPackageClasses.contains(value)
                && !jarClasses.contains(value)) {
            recordMissing(missingByKey, tableName, "values." + key, value, version);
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
            final JsonNode sidecarCatalogNode,
            final JarInventory inventory,
            final Map<MissingKey, List<String>> missingByKey,
            final Set<String> missingDescriptorMembers,
            final Map<String, OverloadRiskEntry> overloadRisksByEntryId,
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
        if (SIDECAR_KIND_PREFIX.equals(kind)) {
            final String packagePrefix = extractStrictPrefixPackage(value);
            if (packagePrefix == null) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid prefix binding '"
                                + value
                                + "': must be a non-obfuscated host package or descriptor prefix without '$'>",
                        version);
                return;
            }
            if (!hasPackagePrefix(inventory.classes(), packagePrefix)) {
                recordMissing(missingByKey, tableName, "values." + key, packagePrefix + "*", version);
            }
            return;
        }
        if (SIDECAR_KIND_CLASS_SUFFIX.equals(kind)) {
            if (binding.base() == null || binding.base().isBlank()) {
                recordMissing(missingByKey, tableName, "values." + key, "<unresolved sidecar base 'null'>", version);
                return;
            }
            final String resolvedBase =
                    resolveSidecarOwner(binding.base(), resolvedValues, resolvedHostSymbols, catalogSymbols, version);
            if (resolvedBase == null || resolvedBase.isBlank()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<unresolved sidecar base '" + binding.base() + "'>",
                        version);
                return;
            }
            if (!validateSidecarOwnerReference(
                    tableName,
                    key,
                    "base",
                    binding.base(),
                    resolvedBase,
                    sidecarCatalogNode,
                    inventory,
                    missingByKey,
                    version)) {
                return;
            }
            final String composed = composeClassSuffixTarget(resolvedBase, value);
            if (composed == null) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid class_suffix target '" + resolvedBase + value + "'>",
                        version);
                return;
            }
            if (!inventory.classes().contains(composed)) {
                recordMissing(missingByKey, tableName, "values." + key, composed, version);
            } else if (binding.classContract() != null) {
                verifyClassIdentityContract(
                        tableName,
                        "values." + key,
                        composed,
                        binding.classContract(),
                        inventory,
                        missingByKey,
                        version);
            }
            return;
        }
        if (SIDECAR_KIND_DESCRIPTOR_FRAGMENT.equals(kind)) {
            if (binding.memberKind() != null
                    && !"field".equals(binding.memberKind())
                    && !"method".equals(binding.memberKind())) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid descriptor_fragment memberKind '" + binding.memberKind() + "'>",
                        version);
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
                    continue;
                }
                if (!validateSidecarOwnerReference(
                        tableName,
                        key,
                        "owner",
                        rawOwner,
                        owner,
                        sidecarCatalogNode,
                        inventory,
                        missingByKey,
                        version)) {
                    continue;
                }
                if (!inventory.classes().contains(owner)) {
                    recordMissing(missingByKey, tableName, "values." + key, owner, version);
                    continue;
                }
                if (inventory.hasMemberInspection()) {
                    final ClassMembers members = inventory.readMembers(owner);
                    if (members == null || !members.matchesDescriptorFragment(owner, value, binding.memberKind())) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                "values." + key,
                                owner + "<descriptor_fragment:" + value + ">",
                                version);
                    }
                }
            }
            return;
        }
        if (SIDECAR_KIND_NON_HOST_DESCRIPTOR.equals(kind) || SIDECAR_KIND_SYNTHETIC.equals(kind)) {
            return;
        }
        if (SIDECAR_KIND_CLASS.equals(kind)) {
            final String internal = normalizeClassReference(value);
            if (!inventory.classes().contains(internal)) {
                recordMissing(missingByKey, tableName, "values." + key, internal, version);
            } else if (binding.classContract() != null) {
                verifyClassIdentityContract(
                        tableName,
                        "values." + key,
                        internal,
                        binding.classContract(),
                        inventory,
                        missingByKey,
                        version);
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
        final String rawDescriptor = binding.descriptor();
        final String descriptor;
        if (rawDescriptor == null || rawDescriptor.isBlank()) {
            checkMissingDescriptorAndSiblings(
                    tableName, key, resolvedValues, missingByKey, missingDescriptorMembers, version);
            descriptor = null;
        } else {
            descriptor = resolveSidecarDescriptor(rawDescriptor, resolvedValues);
            if (rawDescriptor.startsWith(VALUE_REF_PREFIX) && (descriptor == null || descriptor.isBlank())) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<unresolved sidecar descriptor '" + rawDescriptor + "'>",
                        version);
                return;
            }
            if (!validateMemberDescriptorAndKind(
                    tableName, key, binding.memberKind(), descriptor, binding.reason(), missingByKey, version)) {
                return;
            }
            if (!validateAdditionalMemberMetadata(tableName, key, binding, resolvedValues, missingByKey, version)) {
                return;
            }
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
                continue;
            }
            if (!validateSidecarOwnerReference(
                    tableName, key, "owner", rawOwner, owner, sidecarCatalogNode, inventory, missingByKey, version)) {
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
                        overloadRisksByEntryId,
                        version);
            }
        }
    }

    private static void checkMissingDescriptorAndSiblings(
            final String tableName,
            final String key,
            final Map<String, String> resolvedValues,
            final Map<MissingKey, List<String>> missingByKey,
            final Set<String> missingDescriptorMembers,
            final String version) {
        missingDescriptorMembers.add(tableName + "#" + key);
        recordMissing(
                missingByKey,
                tableName,
                "values." + key,
                "<missing required JVM descriptor for member binding>",
                version);
        final List<String> siblingDescriptorKeys = findSiblingDescriptorKeys(key, resolvedValues);
        if (!siblingDescriptorKeys.isEmpty()) {
            recordMissing(
                    missingByKey,
                    tableName,
                    "values." + key,
                    "<unlinked same-table descriptor key(s) "
                            + siblingDescriptorKeys
                            + ": declare descriptor via '@value:' or explicit JVM descriptor>",
                    version);
        }
    }

    private static boolean validateMemberDescriptorAndKind(
            final String tableName,
            final String key,
            final String memberKind,
            final String descriptor,
            final String reason,
            final Map<MissingKey, List<String>> missingByKey,
            final String version) {
        if (!"field".equals(memberKind) && !"method".equals(memberKind)) {
            recordMissing(
                    missingByKey,
                    tableName,
                    "values." + key,
                    "<invalid memberKind '" + memberKind + "': must be 'field' or 'method'>",
                    version);
            return false;
        }
        if (descriptor == null || descriptor.isBlank()) {
            recordMissing(
                    missingByKey,
                    tableName,
                    "values." + key,
                    "<missing required JVM descriptor for member binding>",
                    version);
            return false;
        }
        if ("method".equals(memberKind)) {
            if (!descriptor.startsWith("(")) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<descriptor/memberKind mismatch: memberKind 'method' requires descriptor starting with '(',"
                                + " got '"
                                + descriptor
                                + "'>",
                        version);
                return false;
            }
            if (!isValidJvmMethodDescriptor(descriptor)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid JVM method descriptor '" + descriptor + "'>",
                        version);
                return false;
            }
        } else {
            if (descriptor.startsWith("(")) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<descriptor/memberKind mismatch: memberKind 'field' must not start with '(', got '"
                                + descriptor
                                + "'>",
                        version);
                return false;
            }
            if (!isValidJvmFieldDescriptor(descriptor)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid JVM field descriptor '" + descriptor + "'>",
                        version);
                return false;
            }
        }
        if (reason == null || reason.isBlank()) {
            final boolean impliesField = FIELD_NAME_KEY_PATTERN.matcher(key).find();
            final boolean impliesMethod = METHOD_NAME_KEY_PATTERN.matcher(key).find();
            if (impliesField && !impliesMethod && "method".equals(memberKind)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<key-name/memberKind contradiction: key '"
                                + key
                                + "' implies field but memberKind is 'method'>",
                        version);
                return false;
            }
            if (impliesMethod && !impliesField && "field".equals(memberKind)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<key-name/memberKind contradiction: key '"
                                + key
                                + "' implies method but memberKind is 'field'>",
                        version);
                return false;
            }
        }
        return true;
    }

    private static boolean validateAdditionalMemberMetadata(
            final String tableName,
            final String key,
            final ResolvedSidecarBinding binding,
            final Map<String, String> resolvedValues,
            final Map<MissingKey, List<String>> missingByKey,
            final String version) {
        final Set<String> allowedKinds = new LinkedHashSet<>();
        if (binding.memberKind() != null) {
            allowedKinds.add(binding.memberKind());
        }
        boolean valid = true;
        for (final String extraKind : binding.additionalMemberKinds()) {
            if (!"field".equals(extraKind) && !"method".equals(extraKind)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid additionalMemberKinds entry '" + extraKind + "': must be 'field' or 'method'>",
                        version);
                valid = false;
            } else {
                allowedKinds.add(extraKind);
            }
        }
        for (final String rawExtraDescriptor : binding.additionalDescriptors()) {
            final String extraDescriptor = resolveSidecarDescriptor(rawExtraDescriptor, resolvedValues);
            if (extraDescriptor == null || extraDescriptor.isBlank()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<unresolved or blank additionalDescriptors entry '" + rawExtraDescriptor + "'>",
                        version);
                valid = false;
                continue;
            }
            if (extraDescriptor.startsWith("(")) {
                if (!allowedKinds.contains("method")) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "values." + key,
                            "<additionalDescriptors/memberKind mismatch: method descriptor '"
                                    + extraDescriptor
                                    + "' not allowed for memberKind(s) "
                                    + allowedKinds
                                    + ">",
                            version);
                    valid = false;
                } else if (!isValidJvmMethodDescriptor(extraDescriptor)) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "values." + key,
                            "<invalid JVM method descriptor in additionalDescriptors '" + extraDescriptor + "'>",
                            version);
                    valid = false;
                }
            } else {
                if (!allowedKinds.contains("field")) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "values." + key,
                            "<additionalDescriptors/memberKind mismatch: field descriptor '"
                                    + extraDescriptor
                                    + "' not allowed for memberKind(s) "
                                    + allowedKinds
                                    + ">",
                            version);
                    valid = false;
                } else if (!isValidJvmFieldDescriptor(extraDescriptor)) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "values." + key,
                            "<invalid JVM field descriptor in additionalDescriptors '" + extraDescriptor + "'>",
                            version);
                    valid = false;
                }
            }
        }
        return valid;
    }

    private static boolean isValidJvmMethodDescriptor(final String descriptor) {
        if (!descriptor.startsWith("(") || descriptor.indexOf(')') < 1) {
            return false;
        }
        try {
            final Type methodType = Type.getMethodType(descriptor);
            final Type[] argTypes = methodType.getArgumentTypes();
            for (final Type argType : argTypes) {
                if (!isValidJvmFieldDescriptor(argType.getDescriptor())) {
                    return false;
                }
            }
            final Type returnType = methodType.getReturnType();
            if (returnType.getSort() != Type.VOID && !isValidJvmFieldDescriptor(returnType.getDescriptor())) {
                return false;
            }
            return descriptor.equals(Type.getMethodDescriptor(returnType, argTypes));
        } catch (final IllegalArgumentException | StringIndexOutOfBoundsException ignored) {
            return false;
        }
    }

    private static boolean isValidJvmFieldDescriptor(final String descriptor) {
        if ("V".equals(descriptor) || descriptor.isEmpty()) {
            return false;
        }
        try {
            final Type fieldType = Type.getType(descriptor);
            if (fieldType.getSort() == Type.METHOD || fieldType.getSort() == Type.VOID) {
                return false;
            }
            if (fieldType.getSort() == Type.OBJECT) {
                return descriptor.startsWith("L")
                        && descriptor.endsWith(";")
                        && descriptor.length() > 2
                        && descriptor.equals(fieldType.getDescriptor());
            }
            if (fieldType.getSort() == Type.ARRAY) {
                final Type elementType = fieldType.getElementType();
                return descriptor.equals(fieldType.getDescriptor())
                        && isValidJvmFieldDescriptor(elementType.getDescriptor());
            }
            return descriptor.equals(fieldType.getDescriptor());
        } catch (final IllegalArgumentException | StringIndexOutOfBoundsException ignored) {
            return false;
        }
    }

    /**
     * Detects sibling {@code *Descriptor} or {@code *Desc} keys in the same table's resolved values
     * that correspond to {@code key} (either by direct suffix or by replacing trailing
     * {@code Method}/{@code Field}/{@code Name}).
     */
    static List<String> findSiblingDescriptorKeys(final String key, final Map<String, String> resolvedValues) {
        final Set<String> candidates = new TreeSet<>();
        for (final String descSuffix : SIBLING_DESCRIPTOR_SUFFIXES) {
            final String direct = key + descSuffix;
            if (hasNonBlankValue(resolvedValues, direct)) {
                candidates.add(direct);
            }
            for (final String memberSuffix : SIBLING_MEMBER_KEY_SUFFIXES) {
                if (key.endsWith(memberSuffix) && key.length() > memberSuffix.length()) {
                    final String replaced = key.substring(0, key.length() - memberSuffix.length()) + descSuffix;
                    if (hasNonBlankValue(resolvedValues, replaced)) {
                        candidates.add(replaced);
                    }
                }
            }
        }
        return List.copyOf(candidates);
    }

    private static boolean hasNonBlankValue(final Map<String, String> values, final String key) {
        final String val = values.get(key);
        return val != null && !val.isBlank();
    }

    private static ResolvedSidecarBinding resolveSidecarBinding(final JsonNode spec, final String version) {
        String kind = textOrNull(spec.get("kind"));
        List<String> owners = readSidecarOwners(spec);
        String base = textOrNull(spec.get("base"));
        String memberKind = textOrNull(spec.get("memberKind"));
        String descriptor = textOrNull(spec.get("descriptor"));
        List<String> additionalDescriptors = readStringList(spec.get("additionalDescriptors"));
        List<String> additionalMemberKinds = readStringList(spec.get("additionalMemberKinds"));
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
                    return new ResolvedSidecarBinding(
                            null, List.of(), null, null, null, List.of(), List.of(), null, null, true);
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
                    if (patch.has("base")) {
                        base = textOrNull(patch.get("base"));
                    }
                    if (patch.has("memberKind")) {
                        memberKind = textOrNull(patch.get("memberKind"));
                    }
                    if (patch.has("descriptor")) {
                        descriptor = textOrNull(patch.get("descriptor"));
                    }
                    if (patch.has("additionalDescriptors")) {
                        additionalDescriptors = readStringList(patch.get("additionalDescriptors"));
                    }
                    if (patch.has("additionalMemberKinds")) {
                        additionalMemberKinds = readStringList(patch.get("additionalMemberKinds"));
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
        final ClassIdentityContract classContract = resolveClassIdentityContract(spec, version);
        return new ResolvedSidecarBinding(
                kind,
                List.copyOf(owners),
                base,
                memberKind,
                descriptor,
                List.copyOf(additionalDescriptors),
                List.copyOf(additionalMemberKinds),
                reason,
                classContract,
                false);
    }

    private static List<String> readStringList(final JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        final List<String> result = new ArrayList<>();
        for (final JsonNode item : node) {
            result.add(item != null && item.isTextual() ? item.asText() : "");
        }
        return result;
    }

    private static final Set<String> BOILERPLATE_SUPER_NAMES = Set.of("java/lang/Object", "java/lang/Enum");
    private static final Set<String> BOILERPLATE_METHOD_NAMES =
            Set.of("toString", "finalize", "hashCode", "equals", "clone", "values", "valueOf", "name", "ordinal");

    private static void verifySidecarCatalogAndTableCoverage(
            final Collection<String> versions,
            final String catalogFileName,
            final JsonNode symbolsNode,
            final Path hostSymbolsPath,
            final List<Path> targetClassTablePaths,
            final JsonNode sidecarCatalogNode,
            final JsonNode sidecarTablesNode,
            final Map<MissingKey, List<String>> missingByKey) {
        if (symbolsNode != null && symbolsNode.isObject()) {
            final Iterator<String> symbolNames = symbolsNode.fieldNames();
            while (symbolNames.hasNext()) {
                final String symbolId = symbolNames.next();
                final JsonNode symbolSpec = symbolsNode.get(symbolId);
                final JsonNode contractSpec = sidecarCatalogNode != null && sidecarCatalogNode.isObject()
                        ? sidecarCatalogNode.get(symbolId)
                        : null;
                if (!hasNonEmptyClassIdentityContract(contractSpec)) {
                    recordMissing(
                            missingByKey,
                            catalogFileName,
                            "sidecar.catalog." + symbolId,
                            "<missing or empty sidecar catalog ClassIdentityContract>",
                            "<schema>");
                    continue;
                }
                if (versions.isEmpty()) {
                    if (!isStrongClassIdentityContract(resolveClassIdentityContract(contractSpec, ""))) {
                        recordMissing(
                                missingByKey,
                                catalogFileName,
                                "sidecar.catalog." + symbolId,
                                "<weak sidecar catalog ClassIdentityContract: must assert non-boilerplate superclass,"
                                        + " interface, constructor, field, or non-Object/Enum method>",
                                "<schema>");
                    }
                    continue;
                }
                for (final String version : versions) {
                    if (resolveCatalogSymbolForVersion(symbolSpec, version) == null) {
                        continue;
                    }
                    final ClassIdentityContract resolved = resolveClassIdentityContract(contractSpec, version);
                    if (resolved == null) {
                        recordMissing(
                                missingByKey,
                                catalogFileName,
                                "sidecar.catalog." + symbolId,
                                "<missing or empty sidecar catalog ClassIdentityContract>",
                                version);
                    } else if (!isStrongClassIdentityContract(resolved)) {
                        recordMissing(
                                missingByKey,
                                catalogFileName,
                                "sidecar.catalog." + symbolId,
                                "<weak sidecar catalog ClassIdentityContract: must assert non-boilerplate superclass,"
                                        + " interface, constructor, field, or non-Object/Enum method>",
                                version);
                    }
                }
            }
        }
        final List<String> requiredTables = new ArrayList<>();
        if (hostSymbolsPath != null) {
            requiredTables.add(hostSymbolsPath.getFileName().toString());
        }
        for (final Path tablePath : targetClassTablePaths) {
            requiredTables.add(tablePath.getFileName().toString());
        }
        for (final String tableName : requiredTables) {
            final JsonNode tableEntry =
                    sidecarTablesNode != null && sidecarTablesNode.isObject() ? sidecarTablesNode.get(tableName) : null;
            if (tableEntry == null || !tableEntry.isObject()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "sidecar",
                        "<missing sidecar table registration in sidecar.tables>",
                        "<schema>");
                continue;
            }
            final Iterator<Map.Entry<String, JsonNode>> tableFields = tableEntry.fields();
            while (tableFields.hasNext()) {
                final Map.Entry<String, JsonNode> entry = tableFields.next();
                final String entryKey = entry.getKey();
                final JsonNode entrySpec = entry.getValue();
                if (!isSidecarClassEntry(entrySpec)) {
                    continue;
                }
                if (!hasNonEmptyClassIdentityContract(entrySpec)) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "sidecar.tables." + entryKey,
                            "<missing or empty sidecar table ClassIdentityContract for kind='class'>",
                            "<schema>");
                    continue;
                }
                if (versions.isEmpty()) {
                    if (!isStrongClassIdentityContract(resolveClassIdentityContract(entrySpec, ""))) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                "sidecar.tables." + entryKey,
                                "<weak sidecar table ClassIdentityContract for kind='class': must assert"
                                        + " non-boilerplate superclass, interface, constructor, field, or non-Object/Enum"
                                        + " method>",
                                "<schema>");
                    }
                    continue;
                }
                for (final String version : versions) {
                    final ResolvedSidecarBinding resolvedBinding = resolveSidecarBinding(entrySpec, version);
                    if (resolvedBinding.skipped() || !SIDECAR_KIND_CLASS.equals(resolvedBinding.kind())) {
                        continue;
                    }
                    final ClassIdentityContract resolvedContract = resolvedBinding.classContract();
                    if (resolvedContract == null) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                "sidecar.tables." + entryKey,
                                "<missing or empty sidecar table ClassIdentityContract for kind='class'>",
                                version);
                    } else if (!isStrongClassIdentityContract(resolvedContract)) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                "sidecar.tables." + entryKey,
                                "<weak sidecar table ClassIdentityContract for kind='class': must assert"
                                        + " non-boilerplate superclass, interface, constructor, field, or non-Object/Enum"
                                        + " method>",
                                version);
                    }
                }
            }
        }
    }

    private static boolean isSidecarClassEntry(final JsonNode spec) {
        if (spec == null || !spec.isObject()) {
            return false;
        }
        if (SIDECAR_KIND_CLASS.equals(textOrNull(spec.get("kind")))) {
            return true;
        }
        final JsonNode overrides = spec.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<JsonNode> it = overrides.elements();
            while (it.hasNext()) {
                final JsonNode patch = it.next();
                if (patch != null && patch.isObject() && SIDECAR_KIND_CLASS.equals(textOrNull(patch.get("kind")))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasNonEmptyClassIdentityContract(final JsonNode spec) {
        if (spec == null || !spec.isObject()) {
            return false;
        }
        if (hasClassIdentityContractFields(spec)) {
            return true;
        }
        final JsonNode overrides = spec.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<JsonNode> it = overrides.elements();
            while (it.hasNext()) {
                if (hasClassIdentityContractFields(it.next())) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean isStrongClassIdentityContract(final ClassIdentityContract contract) {
        if (contract == null) {
            return false;
        }
        if (contract.expectedSuperName() != null && !BOILERPLATE_SUPER_NAMES.contains(contract.expectedSuperName())) {
            return true;
        }
        for (final String allowed : contract.allowedSuperNames()) {
            if (allowed != null && !BOILERPLATE_SUPER_NAMES.contains(allowed)) {
                return true;
            }
        }
        if (!contract.forbiddenSuperNames().isEmpty()
                || !contract.requiredInterfaces().isEmpty()
                || !contract.requiredConstructors().isEmpty()) {
            return true;
        }
        for (final RequiredMemberContract member : contract.requiredMembers()) {
            if (member == null || member.name() == null || member.name().isBlank()) {
                continue;
            }
            if ("field".equals(member.memberKind())) {
                return true;
            }
            if (!BOILERPLATE_METHOD_NAMES.contains(member.name())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasClassIdentityContractFields(final JsonNode node) {
        if (node == null || !node.isObject()) {
            return false;
        }
        return node.has("expectedSuperName")
                || node.has("allowedSuperNames")
                || node.has("forbiddenSuperNames")
                || node.has("requiredInterfaces")
                || node.has("requiredConstructors")
                || node.has("requiredMembers");
    }

    static ClassIdentityContract resolveClassIdentityContract(final JsonNode spec, final String version) {
        if (spec == null || !spec.isObject()) {
            return null;
        }
        boolean hasContract = hasClassIdentityContractFields(spec);
        String expectedSuperName = normalizeOptionalInternalName(textOrNull(spec.get("expectedSuperName")));
        Set<String> allowedSuperNames = readNormalizedInternalNameSet(spec.get("allowedSuperNames"));
        Set<String> forbiddenSuperNames = readNormalizedInternalNameSet(spec.get("forbiddenSuperNames"));
        Set<String> requiredInterfaces = readNormalizedInternalNameSet(spec.get("requiredInterfaces"));
        Set<String> requiredConstructors = new LinkedHashSet<>(readStringArray(spec.get("requiredConstructors")));
        List<RequiredMemberContract> requiredMembers = readRequiredMembers(spec.get("requiredMembers"));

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
                    return null;
                }
                if (patch.isObject()) {
                    if (hasClassIdentityContractFields(patch)) {
                        hasContract = true;
                    }
                    if (patch.has("expectedSuperName")) {
                        expectedSuperName = normalizeOptionalInternalName(textOrNull(patch.get("expectedSuperName")));
                    }
                    if (patch.has("allowedSuperNames")) {
                        allowedSuperNames = readNormalizedInternalNameSet(patch.get("allowedSuperNames"));
                    }
                    if (patch.has("forbiddenSuperNames")) {
                        forbiddenSuperNames = readNormalizedInternalNameSet(patch.get("forbiddenSuperNames"));
                    }
                    if (patch.has("requiredInterfaces")) {
                        requiredInterfaces = readNormalizedInternalNameSet(patch.get("requiredInterfaces"));
                    }
                    if (patch.has("requiredConstructors")) {
                        requiredConstructors = new LinkedHashSet<>(readStringArray(patch.get("requiredConstructors")));
                    }
                    if (patch.has("requiredMembers")) {
                        requiredMembers = readRequiredMembers(patch.get("requiredMembers"));
                    }
                }
            }
        }
        if (!hasContract) {
            return null;
        }
        return new ClassIdentityContract(
                expectedSuperName,
                allowedSuperNames,
                forbiddenSuperNames,
                requiredInterfaces,
                requiredConstructors,
                requiredMembers);
    }

    private static void validateClassIdentityContractSchema(
            final String tableName,
            final String entryKey,
            final JsonNode spec,
            final Map<MissingKey, List<String>> missingByKey) {
        if (spec == null || !spec.isObject()) {
            recordMissing(
                    missingByKey,
                    tableName,
                    entryKey,
                    "<invalid class identity contract: expected JSON object>",
                    "<schema>");
            return;
        }
        validateClassIdentityContractObject(tableName, entryKey, spec, missingByKey);
        final JsonNode overrides = spec.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                final JsonNode patch = entry.getValue();
                if (patch != null && patch.isObject()) {
                    validateClassIdentityContractObject(tableName, entryKey, patch, missingByKey);
                }
            }
        }
    }

    private static void validateClassIdentityContractObject(
            final String tableName,
            final String entryKey,
            final JsonNode obj,
            final Map<MissingKey, List<String>> missingByKey) {
        if (obj.has("expectedSuperName") && !obj.get("expectedSuperName").isNull()) {
            final JsonNode node = obj.get("expectedSuperName");
            if (!node.isTextual() || node.asText().isBlank()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        entryKey,
                        "<invalid class identity contract: expectedSuperName must be a non-blank string>",
                        "<schema>");
            }
        }
        for (final String arrayField : List.of("allowedSuperNames", "forbiddenSuperNames", "requiredInterfaces")) {
            if (obj.has(arrayField) && !obj.get(arrayField).isNull()) {
                final JsonNode arr = obj.get(arrayField);
                if (!arr.isArray()) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            entryKey,
                            "<invalid class identity contract: " + arrayField + " must be a string array>",
                            "<schema>");
                } else {
                    for (final JsonNode elem : arr) {
                        if (!elem.isTextual() || elem.asText().isBlank()) {
                            recordMissing(
                                    missingByKey,
                                    tableName,
                                    entryKey,
                                    "<invalid class identity contract: " + arrayField
                                            + " contains non-string or blank entry>",
                                    "<schema>");
                        }
                    }
                }
            }
        }
        if (obj.has("requiredConstructors") && !obj.get("requiredConstructors").isNull()) {
            final JsonNode arr = obj.get("requiredConstructors");
            if (!arr.isArray()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        entryKey,
                        "<invalid class identity contract: requiredConstructors must be a string array>",
                        "<schema>");
            } else {
                for (final JsonNode elem : arr) {
                    if (!elem.isTextual()
                            || !elem.asText().startsWith("(")
                            || !elem.asText().endsWith(")V")) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                entryKey,
                                "<invalid class identity contract: requiredConstructors entry must be a (<args>)V"
                                        + " descriptor>",
                                "<schema>");
                    }
                }
            }
        }
        if (obj.has("requiredMembers") && !obj.get("requiredMembers").isNull()) {
            final JsonNode arr = obj.get("requiredMembers");
            if (!arr.isArray()) {
                recordMissing(
                        missingByKey,
                        tableName,
                        entryKey,
                        "<invalid class identity contract: requiredMembers must be an array>",
                        "<schema>");
            } else {
                for (final JsonNode elem : arr) {
                    if (!elem.isObject()) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                entryKey,
                                "<invalid class identity contract: requiredMembers entry must be an object>",
                                "<schema>");
                        continue;
                    }
                    final String name = textOrNull(elem.get("name"));
                    final String memberKind = textOrNull(elem.get("memberKind"));
                    final String descriptor = textOrNull(elem.get("descriptor"));
                    if (name == null || name.isBlank()) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                entryKey,
                                "<invalid class identity contract: requiredMembers entry requires non-blank 'name'>",
                                "<schema>");
                    }
                    if (memberKind != null && !"field".equals(memberKind) && !"method".equals(memberKind)) {
                        recordMissing(
                                missingByKey,
                                tableName,
                                entryKey,
                                "<invalid class identity contract: requiredMembers memberKind must be 'field' or"
                                        + " 'method'>",
                                "<schema>");
                    }
                    if (elem.has("descriptor") && !elem.get("descriptor").isNull()) {
                        if (descriptor == null || descriptor.isBlank()) {
                            recordMissing(
                                    missingByKey,
                                    tableName,
                                    entryKey,
                                    "<invalid class identity contract: requiredMembers descriptor must be non-blank>",
                                    "<schema>");
                        } else if ("method".equals(memberKind) && !descriptor.startsWith("(")) {
                            recordMissing(
                                    missingByKey,
                                    tableName,
                                    entryKey,
                                    "<invalid class identity contract: method requiredMembers descriptor must start"
                                            + " with '('>",
                                    "<schema>");
                        } else if ("field".equals(memberKind) && descriptor.startsWith("(")) {
                            recordMissing(
                                    missingByKey,
                                    tableName,
                                    entryKey,
                                    "<invalid class identity contract: field requiredMembers descriptor must not start"
                                            + " with '('>",
                                    "<schema>");
                        }
                    }
                }
            }
        }
    }

    private static void verifyClassIdentityContract(
            final String tableName,
            final String entryKey,
            final String internalClassName,
            final ClassIdentityContract contract,
            final JarInventory inventory,
            final Map<MissingKey, List<String>> missingByKey,
            final String version)
            throws IOException {
        if (contract == null) {
            return;
        }
        if (!inventory.hasMemberInspection()) {
            recordMissing(
                    missingByKey,
                    tableName,
                    entryKey,
                    internalClassName + "<semantic_contract: class structure inspection unavailable>",
                    version);
            return;
        }
        final ClassStructure structure = inventory.readStructure(internalClassName);
        if (structure == null) {
            recordMissing(
                    missingByKey,
                    tableName,
                    entryKey,
                    internalClassName + "<semantic_contract: class bytecode unavailable>",
                    version);
            return;
        }
        final String actualSuper = structure.superName();
        final Set<String> forbidden = contract.effectiveForbiddenSuperNames();
        if (actualSuper != null && forbidden.contains(actualSuper)) {
            recordMissing(
                    missingByKey,
                    tableName,
                    entryKey,
                    internalClassName + "<semantic_contract: forbidden superName '" + actualSuper + "'>",
                    version);
        }
        if (contract.expectedSuperName() != null
                && !contract.expectedSuperName().equals(actualSuper)) {
            recordMissing(
                    missingByKey,
                    tableName,
                    entryKey,
                    internalClassName
                            + "<semantic_contract: expected superName '"
                            + contract.expectedSuperName()
                            + "' but found '"
                            + actualSuper
                            + "'>",
                    version);
        }
        if (!contract.allowedSuperNames().isEmpty()
                && (actualSuper == null || !contract.allowedSuperNames().contains(actualSuper))) {
            recordMissing(
                    missingByKey,
                    tableName,
                    entryKey,
                    internalClassName
                            + "<semantic_contract: superName '"
                            + actualSuper
                            + "' not in allowedSuperNames "
                            + contract.allowedSuperNames()
                            + ">",
                    version);
        }
        for (final String requiredInterface : contract.requiredInterfaces()) {
            if (!structure.interfaces().contains(requiredInterface)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        entryKey,
                        internalClassName
                                + "<semantic_contract: missing required interface '"
                                + requiredInterface
                                + "'>",
                        version);
            }
        }
        for (final String requiredCtor : contract.requiredConstructors()) {
            if (!structure.constructors().contains(requiredCtor)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        entryKey,
                        internalClassName
                                + "<semantic_contract: missing required constructor <init>"
                                + requiredCtor
                                + ">",
                        version);
            }
        }
        final ClassMembers members = structure.members();
        for (final RequiredMemberContract req : contract.requiredMembers()) {
            final boolean isField = "field".equals(req.memberKind())
                    || (req.memberKind() == null
                            && req.descriptor() != null
                            && !req.descriptor().startsWith("("));
            final boolean isMethod = "method".equals(req.memberKind())
                    || (req.memberKind() == null
                            && req.descriptor() != null
                            && req.descriptor().startsWith("("));
            if (isField) {
                final boolean hasDescriptor =
                        req.descriptor() != null && !req.descriptor().isBlank();
                final boolean present = hasDescriptor
                        ? members.hasField(req.name(), req.descriptor())
                        : members.hasFieldNamed(req.name());
                if (!present) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            entryKey,
                            internalClassName
                                    + "<semantic_contract: missing required field "
                                    + req.name()
                                    + (hasDescriptor ? ":" + req.descriptor() : "")
                                    + ">",
                            version);
                }
            } else if (isMethod) {
                final boolean hasDescriptor =
                        req.descriptor() != null && !req.descriptor().isBlank();
                final boolean present = hasDescriptor
                        ? members.hasMethod(req.name(), req.descriptor())
                        : members.hasMethodNamed(req.name());
                if (!present) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            entryKey,
                            internalClassName
                                    + "<semantic_contract: missing required method "
                                    + req.name()
                                    + (hasDescriptor ? req.descriptor() : "()")
                                    + ">",
                            version);
                }
            } else if (!members.hasAnyMember(req.name())) {
                recordMissing(
                        missingByKey,
                        tableName,
                        entryKey,
                        internalClassName + "<semantic_contract: missing required member " + req.name() + ">",
                        version);
            }
        }
    }

    private static String normalizeOptionalInternalName(final String raw) {
        return raw == null || raw.isBlank() ? null : normalizeInternalName(raw);
    }

    private static Set<String> readNormalizedInternalNameSet(final JsonNode node) {
        if (node == null || !node.isArray()) {
            return Set.of();
        }
        final Set<String> result = new LinkedHashSet<>(node.size());
        for (final JsonNode elem : node) {
            if (elem.isTextual() && !elem.asText().isBlank()) {
                result.add(normalizeInternalName(elem.asText()));
            }
        }
        return result;
    }

    private static List<RequiredMemberContract> readRequiredMembers(final JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        final List<RequiredMemberContract> result = new ArrayList<>(node.size());
        for (final JsonNode elem : node) {
            if (!elem.isObject()) {
                continue;
            }
            final String name = textOrNull(elem.get("name"));
            if (name == null || name.isBlank()) {
                continue;
            }
            result.add(new RequiredMemberContract(
                    textOrNull(elem.get("memberKind")), name, textOrNull(elem.get("descriptor"))));
        }
        return result;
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

    private static boolean validateSidecarOwnerReference(
            final String tableName,
            final String key,
            final String role,
            final String rawRef,
            final String resolvedInternalName,
            final JsonNode sidecarCatalogNode,
            final JarInventory inventory,
            final Map<MissingKey, List<String>> missingByKey,
            final String version)
            throws IOException {
        final boolean canonicalSymbolRef = rawRef.startsWith("@")
                && !rawRef.startsWith(VALUE_REF_PREFIX)
                && !rawRef.startsWith(HOST_SYMBOL_REF_PREFIX);
        if (canonicalSymbolRef) {
            if (resolvedInternalName == null
                    || resolvedInternalName.isBlank()
                    || resolvedInternalName.contains("@")
                    || !HostTableValidator.isValidInternalClassName(resolvedInternalName)) {
                recordMissing(
                        missingByKey,
                        tableName,
                        "values." + key,
                        "<invalid catalog symbol target '" + resolvedInternalName + "' for '" + rawRef + "'>",
                        version);
                return false;
            }
            if (sidecarCatalogNode != null && sidecarCatalogNode.isObject()) {
                final String symbolId = rawRef.substring(1);
                final JsonNode catalogContractSpec = sidecarCatalogNode.get(symbolId);
                final ClassIdentityContract contract = catalogContractSpec != null && !catalogContractSpec.isNull()
                        ? resolveClassIdentityContract(catalogContractSpec, version)
                        : null;
                if (contract == null) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "values." + key,
                            resolvedInternalName
                                    + "<semantic_contract: missing ClassIdentityContract for catalog symbol '"
                                    + rawRef
                                    + "'>",
                            version);
                    return false;
                }
                if (!isStrongClassIdentityContract(contract)) {
                    recordMissing(
                            missingByKey,
                            tableName,
                            "values." + key,
                            resolvedInternalName
                                    + "<semantic_contract: weak ClassIdentityContract for catalog symbol '"
                                    + rawRef
                                    + "'>",
                            version);
                    return false;
                }
                if (inventory != null && inventory.classes().contains(resolvedInternalName)) {
                    verifyClassIdentityContract(
                            tableName,
                            "values." + key,
                            resolvedInternalName,
                            contract,
                            inventory,
                            missingByKey,
                            version);
                }
            }
            return true;
        }
        if (HostTableValidator.isObfuscatedClassName(resolvedInternalName)) {
            recordMissing(
                    missingByKey,
                    tableName,
                    "values." + key,
                    resolvedInternalName
                            + "<semantic_contract: raw obfuscated sidecar "
                            + role
                            + " must reference a @catalog symbol in host-class-catalog.json>",
                    version);
            return false;
        }
        return true;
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

    private static String composeClassSuffixTarget(final String resolvedBase, final String suffix) {
        if (resolvedBase == null || resolvedBase.isBlank() || suffix == null || suffix.isBlank()) {
            return null;
        }
        final String composed = normalizeClassReference(resolvedBase + suffix);
        if (composed.isBlank() || composed.contains("//")) {
            return null;
        }
        return composed;
    }

    /**
     * Extracts the internal package prefix from a strict {@code kind: "prefix"} binding value,
     * rejecting inner-class {@code $} tokens, single-segment obfuscated identifiers, and fragments.
     */
    static String extractStrictPrefixPackage(final String value) {
        if (value == null || value.isBlank() || value.indexOf('$') >= 0) {
            return null;
        }
        final String candidate;
        if (isHostClassPath(value)) {
            if (!value.endsWith("/") && !value.endsWith(".")) {
                return null;
            }
            candidate = normalizeInternalName(value);
        } else if ((value.startsWith("(") || value.startsWith("L") || value.startsWith("[")) && value.endsWith("/")) {
            final int lastL = value.lastIndexOf('L');
            if (lastL < 0 || lastL + 1 >= value.length()) {
                return null;
            }
            candidate = value.substring(lastL + 1);
            if (!isHostClassPath(candidate) || candidate.indexOf(';') >= 0) {
                return null;
            }
        } else {
            return null;
        }
        if (!candidate.endsWith("/")) {
            return null;
        }
        final String withoutTrailingSlash = candidate.substring(0, candidate.length() - 1);
        final String[] segments = withoutTrailingSlash.split("/", -1);
        if (segments.length < 3) {
            return null;
        }
        for (final String segment : segments) {
            if (!NON_OBFUSCATED_PACKAGE_SEGMENT.matcher(segment).matches()) {
                return null;
            }
        }
        return candidate;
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
            final Map<String, OverloadRiskEntry> overloadRisksByEntryId,
            final String version)
            throws IOException {
        final ClassMembers members = inventory.readMembers(owner);
        final boolean isField =
                "field".equals(memberKind) || (memberKind == null && descriptor != null && !descriptor.startsWith("("));
        final boolean isMethod =
                "method".equals(memberKind) || (memberKind == null && descriptor != null && descriptor.startsWith("("));
        if (descriptor == null || descriptor.isBlank()) {
            if (isMethod && members != null) {
                final int overloadCount = members.methodOverloadCount(memberName);
                if (overloadCount >= 2) {
                    final String entryId = tableName + "#" + key;
                    final OverloadRiskEntry existing = overloadRisksByEntryId.get(entryId);
                    if (existing == null || overloadCount > existing.maxOverloadCount()) {
                        overloadRisksByEntryId.put(
                                entryId,
                                new OverloadRiskEntry(
                                        entryId,
                                        owner,
                                        memberName,
                                        overloadCount,
                                        memberName.length() <= SHORT_OBFUSCATED_NAME_MAX_LENGTH,
                                        version));
                    }
                }
            }
            // Missing-descriptor diagnostic was already recorded by checkMissingDescriptorAndSiblings.
            return;
        }
        if (isField) {
            if (members == null || !members.hasField(memberName, descriptor)) {
                final String detail = owner + "#" + memberName + ":" + descriptor;
                recordMissing(missingByKey, tableName, "values." + key, detail, version);
            }
        } else if (isMethod) {
            if (members == null || !members.hasMethod(memberName, descriptor)) {
                final String detail = owner + "." + memberName + descriptor;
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

    private static Map<String, String> resolveValues(
            final JsonNode valuesNode, final String version, final JsonNode catalogSymbols) {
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
        if (catalogSymbols == null || !catalogSymbols.isObject()) {
            return merged;
        }
        final Map<String, String> expanded = new LinkedHashMap<>(merged.size());
        for (final Map.Entry<String, String> entry : merged.entrySet()) {
            final String raw = entry.getValue();
            if (raw == null || raw.indexOf('@') < 0) {
                expanded.put(entry.getKey(), raw);
            } else {
                expanded.put(entry.getKey(), resolveValueCatalogRefs(raw, version, catalogSymbols));
            }
        }
        return expanded;
    }

    private static String resolveValueCatalogRefs(
            final String raw, final String version, final JsonNode catalogSymbols) {
        if (raw.startsWith("@binary:")) {
            final String symId = raw.substring("@binary:".length());
            final JsonNode spec = catalogSymbols.get(symId);
            if (spec == null) {
                return raw;
            }
            final String resolved = resolveCatalogSymbol(spec, version);
            return resolved == null ? null : resolved.replace('/', '.');
        }
        if (raw.charAt(0) == '@' && !raw.startsWith("@{")) {
            final String symId = raw.substring(1);
            final JsonNode spec = catalogSymbols.get(symId);
            if (spec == null) {
                return raw;
            }
            return resolveCatalogSymbol(spec, version);
        }
        if (!raw.contains("@{")) {
            return raw;
        }
        final StringBuilder sb = new StringBuilder(raw.length() + 32);
        int cursor = 0;
        while (cursor < raw.length()) {
            final int start = raw.indexOf("@{", cursor);
            if (start < 0) {
                sb.append(raw, cursor, raw.length());
                break;
            }
            sb.append(raw, cursor, start);
            final int end = raw.indexOf('}', start + 2);
            if (end < 0) {
                return raw;
            }
            final String symId = raw.substring(start + 2, end);
            final JsonNode spec = catalogSymbols.get(symId);
            if (spec == null) {
                return raw;
            }
            final String resolved = resolveCatalogSymbol(spec, version);
            if (resolved == null) {
                return null;
            }
            sb.append(resolved);
            cursor = end + 1;
        }
        return sb.toString();
    }

    private static List<String> extractReferencedHostClasses(final String value) {
        final HostClassClassifier classifier = HostClassClassifier.defaultPolicy();
        final List<String> descriptorClasses = classifier.extractDescriptorHostClasses(value, true);
        if (!descriptorClasses.isEmpty()) {
            return descriptorClasses;
        }
        if (value.endsWith(".") || value.endsWith("/")) {
            return List.of();
        }
        if (value.endsWith(CLASS_SUFFIX)) {
            final String stripped = value.substring(0, value.length() - CLASS_SUFFIX.length());
            if (isStructuredHostClass(stripped)) {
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
        return HostClassClassifier.defaultPolicy().isHostClassPath(value, true);
    }

    private static boolean isStructuredHostClass(final String value) {
        return HostClassClassifier.defaultPolicy().isHostClassInStructuredPosition(value, true);
    }

    private static Set<String> collectDefaultPackageClasses(final Map<String, JarInventory> inventoriesByVersion) {
        final HostClassClassifier classifier = HostClassClassifier.defaultPolicy();
        final Set<String> defaultPackageClasses = new LinkedHashSet<>();
        for (final JarInventory inventory : inventoriesByVersion.values()) {
            if (inventory == null) {
                continue;
            }
            for (final String cls : inventory.classes()) {
                if (classifier.isDefaultPackageHostClass(cls)) {
                    defaultPackageClasses.add(cls);
                }
            }
        }
        return defaultPackageClasses;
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
        final List<String> descriptorClasses =
                HostClassClassifier.defaultPolicy().extractDescriptorHostClasses(rawType, true);
        if (!descriptorClasses.isEmpty()) {
            return descriptorClasses.get(0);
        }
        if (rawType.length() == 1 && "BCDFIJSZV".indexOf(rawType.charAt(0)) >= 0) {
            return null;
        }
        if (isStructuredHostClass(rawType)) {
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

    static int compareVersions(final String left, final String right) {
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
            String kind,
            List<String> owners,
            String base,
            String memberKind,
            String descriptor,
            List<String> additionalDescriptors,
            List<String> additionalMemberKinds,
            String reason,
            ClassIdentityContract classContract,
            boolean skipped) {}

    private static JsonNode readAndExpandHostTable(final Path tablePath, final Collection<String> allVersions)
            throws IOException {
        final JsonNode raw = MAPPER.readTree(tablePath.toFile());
        final JsonNode includesNode = raw.get("includes");
        if (includesNode == null || !includesNode.isArray() || includesNode.isEmpty()) {
            return raw;
        }
        final Path mappingRoot = resolveMappingRoot(tablePath);
        return expandHostTableNode(tablePath, raw, mappingRoot, allVersions, new LinkedHashSet<>());
    }

    private static ObjectNode expandHostTableNode(
            final Path tablePath,
            final JsonNode raw,
            final Path mappingRoot,
            final Collection<String> allVersions,
            final Set<Path> visiting)
            throws IOException {
        final Path normalized = tablePath.toAbsolutePath().normalize();
        if (!visiting.add(normalized)) {
            throw new IllegalStateException("Circular host table include detected at " + normalized);
        }
        try {
            final List<JsonNode> expandedIncludes = new ArrayList<>();
            final JsonNode includesNode = raw.get("includes");
            if (includesNode != null && includesNode.isArray()) {
                for (final JsonNode inc : includesNode) {
                    if (inc == null || !inc.isTextual()) {
                        continue;
                    }
                    final Path incPath = mappingRoot.resolve(inc.asText()).normalize();
                    final JsonNode incRaw = MAPPER.readTree(incPath.toFile());
                    final JsonNode incIncludes = incRaw.get("includes");
                    if (incIncludes != null && incIncludes.isArray() && !incIncludes.isEmpty()) {
                        expandedIncludes.add(expandHostTableNode(incPath, incRaw, mappingRoot, allVersions, visiting));
                    } else {
                        expandedIncludes.add(incRaw);
                    }
                }
            }

            final ObjectNode merged = MAPPER.createObjectNode();
            if (raw.has("format")) {
                merged.set("format", raw.get("format"));
            }
            if (raw.has("schemaVersion")) {
                merged.set("schemaVersion", raw.get("schemaVersion"));
            }
            if (raw.has("supportedSince")) {
                merged.set("supportedSince", raw.get("supportedSince"));
            }

            // Merge default classes in include order + local default
            final LinkedHashSet<String> mergedDefaultClasses = new LinkedHashSet<>();
            for (final JsonNode inc : expandedIncludes) {
                addStringArray(inc.get("default"), mergedDefaultClasses);
            }
            addStringArray(raw.get("default"), mergedDefaultClasses);
            final ArrayNode defaultArray = MAPPER.createArrayNode();
            for (final String cls : mergedDefaultClasses) {
                defaultArray.add(cls);
            }
            merged.set("default", defaultArray);

            // Merge per-version class overrides
            final ObjectNode mergedOverrides = MAPPER.createObjectNode();
            for (final String version : allVersions) {
                final LinkedHashSet<String> versionClasses = new LinkedHashSet<>();
                for (final JsonNode inc : expandedIncludes) {
                    addClassesForVersion(inc, version, versionClasses);
                }
                addClassesForVersion(raw, version, versionClasses);
                if (!new ArrayList<>(versionClasses).equals(new ArrayList<>(mergedDefaultClasses))) {
                    final ArrayNode arr = MAPPER.createArrayNode();
                    for (final String cls : versionClasses) {
                        arr.add(cls);
                    }
                    mergedOverrides.set(version, arr);
                }
            }
            if (!mergedOverrides.isEmpty()) {
                merged.set("overrides", mergedOverrides);
            }

            // Merge values.default and per-version values.overrides
            final Map<String, JsonNode> mergedDefaultValues = new LinkedHashMap<>();
            for (final JsonNode inc : expandedIncludes) {
                final JsonNode incVals = inc.path("values").path("default");
                if (incVals.isObject()) {
                    incVals.fields().forEachRemaining(e -> mergedDefaultValues.put(e.getKey(), e.getValue()));
                }
            }
            final JsonNode localDefVals = raw.path("values").path("default");
            if (localDefVals.isObject()) {
                localDefVals.fields().forEachRemaining(e -> mergedDefaultValues.put(e.getKey(), e.getValue()));
            }

            final ObjectNode mergedValueOverrides = MAPPER.createObjectNode();
            for (final String version : allVersions) {
                final Map<String, JsonNode> versionVals = new LinkedHashMap<>();
                for (final JsonNode inc : expandedIncludes) {
                    addValuesForVersion(inc, version, versionVals);
                }
                addValuesForVersion(raw, version, versionVals);
                final ObjectNode diff = MAPPER.createObjectNode();
                for (final Map.Entry<String, JsonNode> entry : versionVals.entrySet()) {
                    final JsonNode defVal = mergedDefaultValues.get(entry.getKey());
                    if (!Objects.equals(defVal, entry.getValue())) {
                        diff.set(entry.getKey(), entry.getValue());
                    }
                }
                for (final String defKey : mergedDefaultValues.keySet()) {
                    if (!versionVals.containsKey(defKey)) {
                        diff.putNull(defKey);
                    }
                }
                if (!diff.isEmpty()) {
                    mergedValueOverrides.set(version, diff);
                }
            }
            if (!mergedDefaultValues.isEmpty() || !mergedValueOverrides.isEmpty()) {
                final ObjectNode valuesObj = MAPPER.createObjectNode();
                final ObjectNode defObj = MAPPER.createObjectNode();
                mergedDefaultValues.forEach(defObj::set);
                valuesObj.set("default", defObj);
                if (!mergedValueOverrides.isEmpty()) {
                    valuesObj.set("overrides", mergedValueOverrides);
                }
                merged.set("values", valuesObj);
            }
            return merged;
        } finally {
            visiting.remove(normalized);
        }
    }

    private static void addStringArray(final JsonNode arrayNode, final Set<String> target) {
        if (arrayNode != null && arrayNode.isArray()) {
            for (final JsonNode item : arrayNode) {
                if (item != null && item.isTextual()) {
                    target.add(item.asText());
                }
            }
        }
    }

    private static void addClassesForVersion(final JsonNode tableNode, final String version, final Set<String> target) {
        final JsonNode overrides = tableNode.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                if (matchesVersionSpec(version, entry.getKey())) {
                    addStringArray(entry.getValue(), target);
                    return;
                }
            }
        }
        addStringArray(tableNode.get("default"), target);
    }

    private static void addValuesForVersion(
            final JsonNode tableNode, final String version, final Map<String, JsonNode> target) {
        final JsonNode valuesNode = tableNode.get("values");
        if (valuesNode == null || !valuesNode.isObject()) {
            return;
        }
        final JsonNode defNode = valuesNode.get("default");
        if (defNode != null && defNode.isObject()) {
            defNode.fields().forEachRemaining(e -> target.put(e.getKey(), e.getValue()));
        }
        final JsonNode overrides = valuesNode.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> entry = it.next();
                if (matchesVersionSpec(version, entry.getKey())
                        && entry.getValue().isObject()) {
                    entry.getValue().fields().forEachRemaining(kv -> {
                        if (kv.getValue() == null || kv.getValue().isNull()) {
                            target.remove(kv.getKey());
                        } else {
                            target.put(kv.getKey(), kv.getValue());
                        }
                    });
                }
            }
        }
    }

    private static Path resolveMappingRoot(final Path tableFile) {
        Path cur = tableFile.toAbsolutePath().normalize().getParent();
        while (cur != null) {
            if (Files.isRegularFile(cur.resolve("host-class-catalog.json"))) {
                return cur;
            }
            final Path candidate = cur.resolve("dev/turboism/mapping");
            if (Files.isRegularFile(candidate.resolve("host-class-catalog.json"))) {
                return candidate;
            }
            cur = cur.getParent();
        }
        return tableFile.toAbsolutePath().normalize().getParent();
    }

    private record MissingKey(String tableName, String entryKey, String className) {}
}
