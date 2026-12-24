package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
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

/**
 * Static verifier that checks every resolved class entry and value binding in
 * {@code host-class-catalog.json}, {@code host-symbols.json}, and all {@code target-classes/*.json}
 * tables against reviewed Cubism host JAR class and bytecode member inventories.
 */
final class HostTableJarVerifier {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern DESCRIPTOR_CLASS_PATTERN = Pattern.compile("L((?:com/live2d|dev/turboism)/[^;]+);");
    private static final String CLASS_SUFFIX = ".class";
    private static final String SYNTHETIC_SUFFIX = ".synthetic";
    private static final String OWNER_SUFFIX = ".owner";
    private static final String DESCRIPTOR_SUFFIX = ".descriptor";
    private static final String MEMBER_KIND_SUFFIX = ".memberKind";
    private static final String PREFIX_KEY_SUFFIX = "Prefix";

    private HostTableJarVerifier() {}

    /** Declared field and method descriptors parsed from a class file via ASM. */
    record ClassMembers(Map<String, Set<String>> fields, Map<String, Set<String>> methods) {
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

        boolean hasAnyMember(final String name) {
            return fields.containsKey(name) || methods.containsKey(name);
        }
    }

    /**
     * Class inventory and optional ASM bytecode member reader for a single Cubism host JAR.
     */
    static final class JarInventory implements AutoCloseable {
        private final Set<String> classes;
        private final JarFile jarFile;
        private final boolean memberInspectionEnabled;
        private final Map<String, ClassMembers> memberCache;

        private JarInventory(
                final Set<String> classes,
                final JarFile jarFile,
                final boolean memberInspectionEnabled,
                final Map<String, ClassMembers> initialMembers) {
            this.classes = Collections.unmodifiableSet(new LinkedHashSet<>(classes));
            this.jarFile = jarFile;
            this.memberInspectionEnabled = memberInspectionEnabled;
            this.memberCache = new HashMap<>(initialMembers);
        }

        /** Creates a class-only inventory without bytecode member inspection. */
        static JarInventory fromClasses(final Set<String> classes) {
            return new JarInventory(classes, null, false, Map.of());
        }

        /** Creates an offline synthetic inventory with explicit class and member definitions. */
        static JarInventory fromClassesAndMembers(final Set<String> classes, final Map<String, ClassMembers> members) {
            return new JarInventory(classes, null, true, members);
        }

        /** Opens a real JAR file and enables lazy, cached ASM9 bytecode member inspection. */
        static JarInventory fromJar(final Path jarPath) throws IOException {
            final JarFile jar = new JarFile(jarPath.toFile());
            try {
                final Set<String> classes = new LinkedHashSet<>();
                final var entries = jar.entries();
                while (entries.hasMoreElements()) {
                    final JarEntry entry = entries.nextElement();
                    final String name = entry.getName();
                    if (!entry.isDirectory() && name.endsWith(CLASS_SUFFIX)) {
                        classes.add(name.substring(0, name.length() - CLASS_SUFFIX.length()));
                    }
                }
                return new JarInventory(classes, jar, true, Map.of());
            } catch (RuntimeException failure) {
                jar.close();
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
            if (jarFile == null) {
                return null;
            }
            final JarEntry entry = jarFile.getJarEntry(internalClassName + CLASS_SUFFIX);
            if (entry == null) {
                memberCache.put(internalClassName, null);
                return null;
            }
            try (InputStream input = jarFile.getInputStream(entry)) {
                final ClassMembers parsed = parseClassMembers(input.readAllBytes());
                memberCache.put(internalClassName, parsed);
                return parsed;
            }
        }

        @Override
        public void close() throws IOException {
            if (jarFile != null) {
                jarFile.close();
            }
        }
    }

    /** Parses declared field and method descriptors from raw class bytecode using ASM9. */
    static ClassMembers parseClassMembers(final byte[] bytecode) {
        final Map<String, Set<String>> fields = new LinkedHashMap<>();
        final Map<String, Set<String>> methods = new LinkedHashMap<>();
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
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return new ClassMembers(fields, methods);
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
        final List<String> allVersions = List.copyOf(inventoriesByVersion.keySet());
        final JsonNode catalogRoot = MAPPER.readTree(catalogPath.toFile());
        final JsonNode symbolsNode = catalogRoot.path("symbols");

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
            verifyTable(hostSymbolsPath, symbolsNode, inventoriesByVersion, missingByKey, true);
            tablesChecked++;
        }
        for (Path tablePath : targetClassTablePaths) {
            verifyTable(tablePath, symbolsNode, inventoriesByVersion, missingByKey, true);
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

    private static void verifyTable(
            final Path tablePath,
            final JsonNode catalogSymbols,
            final Map<String, JarInventory> inventoriesByVersion,
            final Map<MissingKey, List<String>> missingByKey,
            final boolean verifyValues)
            throws IOException {
        final JsonNode table = MAPPER.readTree(tablePath.toFile());
        final String tableName = tablePath.getFileName().toString();
        final List<String> supportedVersions = resolveSupportedVersions(table, inventoriesByVersion.keySet());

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
            // honoring <key>.synthetic == "true".
            if (!verifyValues) {
                continue;
            }
            final Map<String, String> resolvedValues = resolveValues(table.get("values"), version);
            for (Map.Entry<String, String> valEntry : resolvedValues.entrySet()) {
                final String key = valEntry.getKey();
                final String value = valEntry.getValue();
                if (value == null || key.endsWith(SYNTHETIC_SUFFIX) || key.endsWith(MEMBER_KIND_SUFFIX)) {
                    continue;
                }
                if ("true".equals(resolvedValues.get(key + SYNTHETIC_SUFFIX))) {
                    continue;
                }
                verifyValueEntry(tableName, key, value, resolvedValues, inventory, missingByKey, version);
            }
        }
    }

    private static void verifyValueEntry(
            final String tableName,
            final String key,
            final String value,
            final Map<String, String> resolvedValues,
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
        for (String referencedClass : extractReferencedHostClasses(value)) {
            if (!jarClasses.contains(referencedClass)) {
                recordMissing(missingByKey, tableName, "values." + key, referencedClass, version);
            }
        }

        // Values paired with explicit <key>.owner metadata in JSON are verified against ASM bytecode.
        if (inventory.hasMemberInspection() && !key.endsWith(OWNER_SUFFIX) && !key.endsWith(DESCRIPTOR_SUFFIX)) {
            final String rawOwner = resolvedValues.get(key + OWNER_SUFFIX);
            if (rawOwner != null && !rawOwner.isBlank()) {
                final String owner = normalizeInternalName(rawOwner);
                if (jarClasses.contains(owner)) {
                    final String descriptor = resolvedValues.get(key + DESCRIPTOR_SUFFIX);
                    final String memberKind = resolvedValues.get(key + MEMBER_KIND_SUFFIX);
                    verifyExplicitMember(
                            tableName, key, owner, value, descriptor, memberKind, inventory, missingByKey, version);
                }
            }
        }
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

    private record MissingKey(String tableName, String entryKey, String className) {}
}
