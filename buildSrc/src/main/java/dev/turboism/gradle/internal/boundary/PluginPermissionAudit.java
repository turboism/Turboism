package dev.turboism.gradle.internal.boundary;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.api.GradleException;

/**
 * Plugin bytecode against the permissions its manifest declares. Pure: bytes in, messages out.
 *
 * <p>{@code checkPluginPermissionAudit} closes the manifest-as-audit trail (ARCHITECTURE, plugin
 * isolation is not a sandbox). Constant-pool member references to JDK risk-boundary APIs - network
 * transport, filesystem writes/reads, process spawning - must be backed by the matching
 * {@code turboism.*} permission id declared in the plugin manifest. Pure path/address objects
 * ({@link java.nio.file.Path}, {@link java.net.URI}, {@link java.net.InetAddress}) and
 * plugin-private jar resources carry no boundary and are not tracked.
 *
 * <p>Two error modes, deliberately different: a rule hit is a <em>violation</em>, returned as one
 * message per hit and accumulated by the caller so the gate fails once; an unparseable class file
 * is an <em>abort</em>, thrown immediately, because it must break the audit rather than contribute
 * zero references. A class file that half-parsed would make a plugin look cleaner than it is.
 *
 * <p>Message text is part of the interface: each message names the {@code pluginPath} and the
 * caller-supplied relative class path, and violations come back in {@code classes} order and, per
 * class, in constant-pool index order, so the gate's output and walk order are unchanged.
 */
public final class PluginPermissionAudit {

    /** The manifest the audited declarations must come from, as named in every violation. */
    private static final String PERMISSION_DECLARATION = "src/main/resources/META-INF/turboism/plugin.json";

    private static final byte[] CLASS_FILE_MAGIC = {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE};

    private static final int CONSTANT_POOL_COUNT_OFFSET = 8;
    private static final int CONSTANT_POOL_START_OFFSET = 10;
    private static final int UNSIGNED_BYTE_MASK = 0xFF;
    private static final int BYTE_SHIFT = 8;

    private static final int CONSTANT_UTF8 = 1;
    private static final int CONSTANT_INTEGER = 3;
    private static final int CONSTANT_FLOAT = 4;
    private static final int CONSTANT_LONG = 5;
    private static final int CONSTANT_DOUBLE = 6;
    private static final int CONSTANT_CLASS = 7;
    private static final int CONSTANT_STRING = 8;
    private static final int CONSTANT_FIELDREF = 9;
    private static final int CONSTANT_METHODREF = 10;
    private static final int CONSTANT_INTERFACE_METHODREF = 11;
    private static final int CONSTANT_NAME_AND_TYPE = 12;
    private static final int CONSTANT_METHOD_HANDLE = 15;
    private static final int CONSTANT_METHOD_TYPE = 16;
    private static final int CONSTANT_DYNAMIC = 17;
    private static final int CONSTANT_INVOKE_DYNAMIC = 18;
    private static final int CONSTANT_MODULE = 19;
    private static final int CONSTANT_PACKAGE = 20;

    private static final int UTF8_HEADER_BYTES = 3;
    private static final int U2_ENTRY_BYTES = 3;
    private static final int METHOD_HANDLE_ENTRY_BYTES = 4;
    private static final int U4_ENTRY_BYTES = 5;
    private static final int U8_ENTRY_BYTES = 9;

    // Gate verification checks these boundary permission identifiers against the SDK vocabulary.
    private static final String NETWORK_PERMISSION = "turboism.network.fetch";

    private static final String PROCESS_PERMISSION = "turboism.process.run";

    private static final String FILE_READ_PERMISSION = "turboism.file.read";

    private static final String FILE_WRITE_PERMISSION = "turboism.file.write";

    private static final Pattern PERMISSION_ID = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");

    private static final List<String> NETWORK_OWNER_PREFIXES = List.of(
            "java/net/http/",
            "com/sun/net/httpserver/",
            "javax/net/ssl/SSLSocket",
            "javax/net/ssl/SSLServerSocket",
            "javax/net/ssl/HttpsURLConnection",
            "java/net/Socket",
            "java/net/ServerSocket",
            "java/net/DatagramSocket",
            "java/net/MulticastSocket",
            "java/net/URLConnection",
            "java/net/HttpURLConnection",
            "java/net/JarURLConnection",
            "java/nio/channels/SocketChannel",
            "java/nio/channels/ServerSocketChannel",
            "java/nio/channels/DatagramChannel",
            "java/nio/channels/AsynchronousSocketChannel",
            "java/nio/channels/AsynchronousServerSocketChannel");

    private static final Map<String, Tracked> NETWORK_MEMBERS = Map.of(
            "java/net/URL", Tracked.of("openConnection", "openStream"),
            "java/net/InetAddress", Tracked.of("getByName", "getAllByName"));

    private static final Map<String, Tracked> PROCESS_MEMBERS = Map.of(
            // Any member: construction already commits a spawn plan.
            "java/lang/ProcessBuilder",
            Tracked.any(),
            "java/lang/Runtime",
            Tracked.of("exec"),
            "java/awt/Desktop",
            Tracked.of("browse", "browseFileDirectory", "open", "edit", "mail", "print"));

    private static final Map<String, Tracked> FILE_WRITE_MEMBERS = Map.ofEntries(
            Map.entry(
                    "java/nio/file/Files",
                    Tracked.of(
                            "write",
                            "writeString",
                            "delete",
                            "deleteIfExists",
                            "move",
                            "copy",
                            "createDirectory",
                            "createDirectories",
                            "createFile",
                            "createTempFile",
                            "createTempDirectory",
                            "newOutputStream",
                            "newBufferedWriter",
                            "setAttribute",
                            "setPosixFilePermissions",
                            "setLastModifiedTime",
                            "setOwner",
                            "createLink",
                            "createSymbolicLink")),
            Map.entry("java/io/FileOutputStream", Tracked.any()),
            Map.entry("java/io/FileWriter", Tracked.any()),
            Map.entry(
                    "java/io/File",
                    Tracked.of(
                            "delete",
                            "mkdir",
                            "mkdirs",
                            "createNewFile",
                            "renameTo",
                            "setWritable",
                            "setReadable",
                            "setExecutable",
                            "setLastModified",
                            "deleteOnExit")),
            Map.entry("java/io/PrintWriter", Tracked.of("<init>")),
            Map.entry("java/io/PrintStream", Tracked.of("<init>")),
            // Only the File overloads of ImageIO.write cross the file boundary.
            Map.entry("javax/imageio/ImageIO", Tracked.of("write")));

    private static final Map<String, Tracked> FILE_READ_MEMBERS = Map.ofEntries(
            Map.entry(
                    "java/nio/file/Files",
                    Tracked.of(
                            "exists",
                            "notExists",
                            "isDirectory",
                            "isRegularFile",
                            "isSymbolicLink",
                            "isHidden",
                            "isReadable",
                            "isWritable",
                            "isExecutable",
                            "size",
                            "list",
                            "walk",
                            "walkFileTree",
                            "find",
                            "lines",
                            "readAllBytes",
                            "readAllLines",
                            "readString",
                            "readSymbolicLink",
                            "newInputStream",
                            "newBufferedReader",
                            "newDirectoryStream",
                            "getLastModifiedTime",
                            "readAttributes",
                            "getAttribute",
                            "getOwner",
                            "getPosixFilePermissions",
                            "getFileAttributeView",
                            "probeContentType",
                            "getFileStore",
                            "isSameFile",
                            "mismatch")),
            Map.entry("java/io/FileInputStream", Tracked.any()),
            Map.entry("java/io/FileReader", Tracked.any()),
            Map.entry(
                    "java/io/File",
                    Tracked.of(
                            "exists",
                            "isFile",
                            "isDirectory",
                            "isHidden",
                            "isAbsolute",
                            "canRead",
                            "canWrite",
                            "canExecute",
                            "length",
                            "lastModified",
                            "list",
                            "listFiles",
                            "listRoots",
                            "getFreeSpace",
                            "getTotalSpace",
                            "getUsableSpace")),
            // Constructing a ZipFile opens the archive for reading.
            Map.entry("java/util/zip/ZipFile", Tracked.of("<init>")),
            // Constructing a JarFile over a File or String path opens the archive for reading.
            Map.entry("java/util/jar/JarFile", Tracked.of("<init>")),
            // Only the File overloads of ImageIO.read cross the file boundary.
            Map.entry("javax/imageio/ImageIO", Tracked.of("read")));

    /*
     * Channel open modes and RandomAccessFile "r"/"rw" flags are runtime arguments: a member
     * reference here crosses the file boundary on both ends.
     */
    private static final Map<String, Tracked> FILE_READ_WRITE_MEMBERS = Map.of(
            "java/io/RandomAccessFile",
            Tracked.any(),
            "java/nio/channels/FileChannel",
            Tracked.of("open"),
            "java/nio/file/Files",
            Tracked.of("newByteChannel"));

    private PluginPermissionAudit() {}

    /**
     * Returns the constant-pool member references of one class file, in constant-pool index order.
     *
     * @param file class file bytes and relative path to inspect
     * @return constant-pool member references in index order
     * @throws UnparseableClassException when the bytes are not a class file this parser understands
     */
    public static List<MemberRef> memberReferences(ClassFile file) {
        byte[] bytes = file.bytes();
        // Fail closed: a .class file that cannot be parsed must break the audit rather than
        // silently contribute zero member references to it.
        if (bytes.length < CONSTANT_POOL_START_OFFSET || !startsWithMagic(bytes)) {
            throw new UnparseableClassException(file, "not a valid class file header");
        }
        int count = u2(bytes, CONSTANT_POOL_COUNT_OFFSET);
        String[] utf8 = new String[count];
        int[] classNameIndex = new int[count];
        int[] nameAndTypeName = new int[count];
        int[] nameAndTypeDescriptor = new int[count];
        int[] memberRefOwner = new int[count];
        int[] memberRefNameAndType = new int[count];
        int position = CONSTANT_POOL_START_OFFSET;
        int index = 1;
        try {
            while (index < count) {
                int tag = bytes[position] & UNSIGNED_BYTE_MASK;
                switch (tag) {
                    case CONSTANT_UTF8 -> {
                        int length = u2(bytes, position + 1);
                        utf8[index] =
                                new String(bytes, position + UTF8_HEADER_BYTES, length, StandardCharsets.ISO_8859_1);
                        position += UTF8_HEADER_BYTES + length;
                    }
                    case CONSTANT_INTEGER, CONSTANT_FLOAT -> position += U4_ENTRY_BYTES;
                    case CONSTANT_LONG, CONSTANT_DOUBLE -> {
                        position += U8_ENTRY_BYTES;
                        index++;
                    }
                    case CONSTANT_CLASS -> {
                        classNameIndex[index] = u2(bytes, position + 1);
                        position += U2_ENTRY_BYTES;
                    }
                    case CONSTANT_STRING -> position += U2_ENTRY_BYTES;
                    case CONSTANT_FIELDREF, CONSTANT_METHODREF, CONSTANT_INTERFACE_METHODREF -> {
                        memberRefOwner[index] = u2(bytes, position + 1);
                        memberRefNameAndType[index] = u2(bytes, position + UTF8_HEADER_BYTES);
                        position += U4_ENTRY_BYTES;
                    }
                    case CONSTANT_NAME_AND_TYPE -> {
                        nameAndTypeName[index] = u2(bytes, position + 1);
                        nameAndTypeDescriptor[index] = u2(bytes, position + UTF8_HEADER_BYTES);
                        position += U4_ENTRY_BYTES;
                    }
                    case CONSTANT_METHOD_HANDLE -> position += METHOD_HANDLE_ENTRY_BYTES;
                    case CONSTANT_METHOD_TYPE, CONSTANT_MODULE, CONSTANT_PACKAGE -> position += U2_ENTRY_BYTES;
                    case CONSTANT_DYNAMIC, CONSTANT_INVOKE_DYNAMIC -> position += U4_ENTRY_BYTES;
                    default ->
                        throw new UnparseableClassException(
                                file, "unknown constant-pool tag " + tag + " at entry " + index);
                }
                index++;
            }
        } catch (IndexOutOfBoundsException truncated) {
            throw new UnparseableClassException(file, "truncated constant pool", truncated);
        }
        List<MemberRef> members = new ArrayList<>();
        for (int entry = 1; entry < count; entry++) {
            int ownerIndex = memberRefOwner[entry];
            if (ownerIndex == 0) {
                continue;
            }
            String owner = utf8[classNameIndex[ownerIndex]];
            int nameAndType = memberRefNameAndType[entry];
            String name = utf8[nameAndTypeName[nameAndType]];
            String descriptor = utf8[nameAndTypeDescriptor[nameAndType]];
            if (owner != null && name != null) {
                members.add(new MemberRef(owner, name, descriptor == null ? "" : descriptor));
            }
        }
        return members;
    }

    /**
     * Returns the permission ids one member reference requires; empty when it crosses no boundary.
     *
     * @param reference constant-pool member reference to classify
     * @return required boundary permission identifiers
     */
    public static Set<String> requiredPermissions(MemberRef reference) {
        String owner = reference.owner();
        String name = reference.name();
        Set<String> required = new LinkedHashSet<>();
        if (NETWORK_OWNER_PREFIXES.stream().anyMatch(owner::startsWith) || crosses(NETWORK_MEMBERS, owner, name)) {
            required.add(NETWORK_PERMISSION);
        }
        if (crosses(PROCESS_MEMBERS, owner, name)) {
            required.add(PROCESS_PERMISSION);
        }
        if (crosses(FILE_WRITE_MEMBERS, owner, name) && targetsFile(owner, reference.descriptor())) {
            required.add(FILE_WRITE_PERMISSION);
        }
        if (crosses(FILE_READ_MEMBERS, owner, name) && targetsFile(owner, reference.descriptor())) {
            required.add(FILE_READ_PERMISSION);
        }
        if (crosses(FILE_READ_WRITE_MEMBERS, owner, name)) {
            required.add(FILE_READ_PERMISSION);
            required.add(FILE_WRITE_PERMISSION);
        }
        return required;
    }

    private static final List<String> BUNDLED_CORE_IO_PREFIXES =
            List.of("dev/turboism/core/io/", "dev/turboism/core/archive/");

    private static final String SHA256_OWNER = "dev/turboism/core/io/Sha256";
    private static final String SHA256_FILE_HELPER = "dev/turboism/core/io/Sha256$FileHash";
    private static final String STRICT_ZIP_OWNER = "dev/turboism/core/archive/StrictZipArchive";
    private static final String STRICT_ZIP_FILE_HELPER = "dev/turboism/core/archive/StrictZipArchive$ZipFileSource";

    /**
     * Every undeclared boundary crossing of one plugin, in {@code classes} order.
     *
     * <p>{@code waivers} maps {@code <owner>.<member>} evidence to the documented reason it may
     * cross the boundary without a manifest declaration; the reason itself is not printed.
     *
     * @param pluginPath Gradle project path of the plugin being audited
     * @param classes compiled class files belonging to the plugin
     * @param declaredPermissions permission ids declared in the plugin manifest
     * @param waivers reviewed {@code <owner>.<member>} waivers keyed to their documented reasons
     * @return violation messages in {@code classes} and constant-pool order
     * @throws UnparseableClassException when any class file cannot be parsed; the caller aborts
     */
    public static List<String> audit(
            String pluginPath, List<ClassFile> classes, Set<String> declaredPermissions, Map<String, String> waivers) {
        List<List<MemberRef>> parsed = new ArrayList<>(classes.size());
        Map<String, Integer> coreIoIndexByInternalName = new java.util.LinkedHashMap<>();
        boolean hasNonCoreIoClass = false;
        for (int index = 0; index < classes.size(); index++) {
            ClassFile classFile = classes.get(index);
            // Parse every class file up front so unparseable bytecode always aborts fail-closed.
            parsed.add(memberReferences(classFile));
            String internalName = internalClassName(classFile.relativePath());
            if (isBundledCoreIoClass(internalName)) {
                coreIoIndexByInternalName.put(internalName, index);
            } else {
                hasNonCoreIoClass = true;
            }
        }
        Set<String> reachableCoreIo = coreIoIndexByInternalName.isEmpty() || !hasNonCoreIoClass
                ? coreIoIndexByInternalName.keySet()
                : reachableCoreIoClasses(classes, parsed, coreIoIndexByInternalName);

        List<String> violations = new ArrayList<>();
        for (int index = 0; index < classes.size(); index++) {
            ClassFile classFile = classes.get(index);
            String internalName = internalClassName(classFile.relativePath());
            if (isBundledCoreIoClass(internalName) && !reachableCoreIo.contains(internalName)) {
                continue;
            }
            for (MemberRef member : parsed.get(index)) {
                String evidence = member.owner() + "." + member.name();
                for (String permission : requiredPermissions(member)) {
                    if (!declaredPermissions.contains(permission) && !waivers.containsKey(evidence)) {
                        violations.add("Plugin " + pluginPath + " class " + classFile.relativePath() + " calls "
                                + evidence + " which requires declared permission " + permission + " in "
                                + PERMISSION_DECLARATION);
                    }
                }
            }
        }
        return violations;
    }

    private static Set<String> reachableCoreIoClasses(
            List<ClassFile> classes, List<List<MemberRef>> parsed, Map<String, Integer> coreIoIndexByInternalName) {
        Set<String> reachable = new LinkedHashSet<>();
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        boolean sha256FilePathCalled = false;
        boolean strictZipFilePathCalled = false;
        for (int index = 0; index < classes.size(); index++) {
            String internalName = internalClassName(classes.get(index).relativePath());
            if (isBundledCoreIoClass(internalName)) {
                continue;
            }
            for (MemberRef member : parsed.get(index)) {
                if (isSha256PathOverload(member)) {
                    sha256FilePathCalled = true;
                }
                if (isStrictZipPathOverload(member)) {
                    strictZipFilePathCalled = true;
                }
                if (coreIoIndexByInternalName.containsKey(member.owner()) && reachable.add(member.owner())) {
                    queue.add(member.owner());
                }
            }
        }
        if (sha256FilePathCalled
                && coreIoIndexByInternalName.containsKey(SHA256_FILE_HELPER)
                && reachable.add(SHA256_FILE_HELPER)) {
            queue.add(SHA256_FILE_HELPER);
        }
        if (strictZipFilePathCalled
                && coreIoIndexByInternalName.containsKey(STRICT_ZIP_FILE_HELPER)
                && reachable.add(STRICT_ZIP_FILE_HELPER)) {
            queue.add(STRICT_ZIP_FILE_HELPER);
        }
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            Integer index = coreIoIndexByInternalName.get(current);
            if (index == null) {
                continue;
            }
            for (MemberRef member : parsed.get(index)) {
                String target = member.owner();
                if (SHA256_FILE_HELPER.equals(target) && !sha256FilePathCalled) {
                    continue;
                }
                if (STRICT_ZIP_FILE_HELPER.equals(target) && !strictZipFilePathCalled) {
                    continue;
                }
                if (coreIoIndexByInternalName.containsKey(target) && reachable.add(target)) {
                    queue.add(target);
                }
            }
        }
        return reachable;
    }

    private static boolean isSha256PathOverload(MemberRef member) {
        return SHA256_OWNER.equals(member.owner())
                && "hex".equals(member.name())
                && member.descriptor().startsWith("(Ljava/nio/file/Path;");
    }

    private static boolean isStrictZipPathOverload(MemberRef member) {
        return STRICT_ZIP_OWNER.equals(member.owner())
                && "open".equals(member.name())
                && member.descriptor().startsWith("(Ljava/nio/file/Path;");
    }

    private static String internalClassName(String relativePath) {
        int jarSep = relativePath.indexOf("!/");
        String entry = jarSep >= 0 ? relativePath.substring(jarSep + 2) : relativePath;
        return entry.endsWith(".class") ? entry.substring(0, entry.length() - ".class".length()) : entry;
    }

    private static boolean isBundledCoreIoClass(String internalName) {
        for (String prefix : BUNDLED_CORE_IO_PREFIXES) {
            if (internalName.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The declared permission ids of a plugin manifest, in declaration order.
     *
     * <p>The scan is deliberately a brace-depth reader rather than a JSON parser: it was extracted
     * from the gate verbatim so a differential comparison over the tracked manifests stays
     * meaningful. The permissions array is located by its key and read to its matching
     * {@code ]}; a manifest without the key, without the array or with an unterminated array
     * declares nothing.
     *
     * @param descriptorJson raw {@code plugin.json} text
     * @return declared permission identifiers in manifest order
     */
    public static Set<String> declaredPermissionIds(String descriptorJson) {
        int key = descriptorJson.indexOf("\"permissions\"");
        if (key < 0) {
            return Set.of();
        }
        int arrayStart = descriptorJson.indexOf('[', key);
        if (arrayStart < 0) {
            return Set.of();
        }
        int depth = 0;
        int end = -1;
        for (int index = arrayStart; index < descriptorJson.length(); index++) {
            char character = descriptorJson.charAt(index);
            if (character == '[') {
                depth++;
            } else if (character == ']') {
                depth--;
                if (depth == 0) {
                    end = index;
                    break;
                }
            }
        }
        if (end < 0) {
            return Set.of();
        }
        Set<String> ids = new LinkedHashSet<>();
        Matcher matcher = PERMISSION_ID.matcher(descriptorJson.substring(arrayStart, end));
        while (matcher.find()) {
            ids.add(matcher.group(1));
        }
        return ids;
    }

    /**
     * Every boundary permission this audit can require, in vocabulary order.
     *
     * <p>The gate asserts that each one is exported by the SDK vocabulary, so a rule cannot name an
     * id the framework stopped publishing without failing the build.
     *
     * @return the immutable boundary permission set
     */
    public static Set<String> boundaryPermissions() {
        return Set.of(NETWORK_PERMISSION, PROCESS_PERMISSION, FILE_READ_PERMISSION, FILE_WRITE_PERMISSION);
    }

    /** True when {@code owner}'s {@code name} is one of the tracked members of {@code rules}. */
    private static boolean crosses(Map<String, Tracked> rules, String owner, String name) {
        Tracked tracked = rules.get(owner);
        return tracked != null && tracked.matches(name);
    }

    /*
     * Some owners only cross the file boundary for a subset of their tracked members' signatures:
     * PrintWriter/PrintStream write a file only when constructed over a File or a String path
     * (Writer/OutputStream delegates stay off the boundary), JarFile opens an archive only for its
     * File/String-first constructors, and ImageIO.read/write only touch files for the File
     * overloads.
     */
    private static boolean targetsFile(String owner, String descriptor) {
        return switch (owner) {
            case "java/io/PrintWriter", "java/io/PrintStream", "java/util/jar/JarFile" ->
                descriptor.startsWith("(Ljava/io/File;") || descriptor.startsWith("(Ljava/lang/String;");
            case "javax/imageio/ImageIO" -> descriptor.contains("java/io/File");
            default -> true;
        };
    }

    private static boolean startsWithMagic(byte[] bytes) {
        for (int index = 0; index < CLASS_FILE_MAGIC.length; index++) {
            if (bytes[index] != CLASS_FILE_MAGIC[index]) {
                return false;
            }
        }
        return true;
    }

    private static int u2(byte[] bytes, int offset) {
        return ((bytes[offset] & UNSIGNED_BYTE_MASK) << BYTE_SHIFT) | (bytes[offset + 1] & UNSIGNED_BYTE_MASK);
    }

    /**
     * A class file already read from disk; the caller owns IO, order and relative paths.
     *
     * @param relativePath project-relative path to the {@code .class} file
     * @param bytes raw bytecode bytes
     */
    public record ClassFile(String relativePath, byte[] bytes) {}

    /**
     * The audit cannot decide what a class file requires.
     *
     * <p>A {@link GradleException} because the message is already user-facing: an aborted audit
     * surfaces from the gate exactly as it did before the scanner was extracted.
     */
    public static final class UnparseableClassException extends GradleException {

        private static final long serialVersionUID = 1L;

        UnparseableClassException(ClassFile file, String reason) {
            super("Plugin permission audit cannot parse " + file.relativePath() + ": " + reason);
        }

        UnparseableClassException(ClassFile file, String reason, Throwable cause) {
            super("Plugin permission audit cannot parse " + file.relativePath() + ": " + reason, cause);
        }
    }

    /** The member names of one owner that cross a boundary; an empty name list means every member. */
    private record Tracked(List<String> names) {

        static Tracked any() {
            return new Tracked(List.of());
        }

        static Tracked of(String... names) {
            return new Tracked(List.of(names));
        }

        boolean matches(String member) {
            return names.isEmpty() || names.contains(member);
        }
    }
}
