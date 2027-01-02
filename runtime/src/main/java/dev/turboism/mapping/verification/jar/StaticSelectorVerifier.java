package dev.turboism.mapping.verification.jar;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.HostArtifactFingerprint;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticSelectorResult;
import dev.turboism.mapping.verification.contract.StaticVerificationReport;
import dev.turboism.mapping.verification.contract.StaticVerificationStatus;
import dev.turboism.mapping.verification.contract.StructureVerificationReport;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.jar.JarFile;

/** Verifies class/member signatures from JAR metadata without loading host classes. */
public final class StaticSelectorVerifier {

    private static final int CLASS_MAGIC = 0xCAFEBABE;
    private static final int HEADER_VERSION_BYTES = 4;
    private static final int TAG_UTF8 = 1;
    private static final int TAG_INTEGER = 3;
    private static final int TAG_FLOAT = 4;
    private static final int TAG_LONG = 5;
    private static final int TAG_DOUBLE = 6;
    private static final int TAG_CLASS = 7;
    private static final int TAG_STRING = 8;
    private static final int TAG_FIELDREF = 9;
    private static final int TAG_METHODREF = 10;
    private static final int TAG_INTERFACE_METHODREF = 11;
    private static final int TAG_NAME_AND_TYPE = 12;
    private static final int TAG_METHOD_HANDLE = 15;
    private static final int TAG_METHOD_TYPE = 16;
    private static final int TAG_DYNAMIC = 17;
    private static final int TAG_INVOKE_DYNAMIC = 18;
    private static final int TAG_MODULE = 19;
    private static final int TAG_PACKAGE = 20;
    private static final int BYTE_MASK = 0xFF;
    private static final int SHORT_HIGH_SHIFT = 8;
    private static final int INT_B0_SHIFT = 24;
    private static final int INT_B1_SHIFT = 16;
    private static final int INT_B2_SHIFT = 8;
    private static final int BYTES_TWO = 2;
    private static final int BYTES_THREE = 3;
    private static final int BYTES_FOUR = 4;
    private static final int BYTES_EIGHT = 8;

    /** Diagnostic counter tracking {@link #parseClass(byte[])} invocations for unit tests. */
    private static final LongAdder PARSE_COUNT = new LongAdder();

    private static final int ASCII_SIGN_MASK = 0x80;
    private static final int UTF8_TWO_BYTE_LEAD_MASK = 0xE0;
    private static final int UTF8_TWO_BYTE_LEAD = 0xC0;
    private static final int UTF8_THREE_BYTE_LEAD_MASK = 0xF0;
    private static final int UTF8_THREE_BYTE_LEAD = 0xE0;
    private static final int UTF8_CONT_MASK = 0xC0;
    private static final int UTF8_CONT_BITS = 0x80;
    private static final int UTF8_FIVE_BIT_MASK = 0x1F;
    private static final int UTF8_FOUR_BIT_MASK = 0x0F;
    private static final int UTF8_SIX_BIT_MASK = 0x3F;
    private static final int UTF8_SHIFT_SIX = 6;
    private static final int UTF8_SHIFT_TWELVE = 12;

    /**
     * Reusable session that keeps opened host JAR handles, initial digests, and parsed class metadata
     * across multiple slice verifications during one admission pass.
     */
    public static final class AdmissionSession implements AutoCloseable {
        private final Map<Path, CachedArtifact> artifacts = new ConcurrentHashMap<>();
        private final Object lifecycleLock = new Object();
        private final HostArtifactDigestCache digestCache;
        private volatile boolean closed;

        /** Creates an admission session using the shared host-artifact digest cache. */
        public AdmissionSession() {
            this(null);
        }

        /**
         * Creates an admission session backed by an explicit digest cache.
         *
         * @param digestCache digest cache to consult, or {@code null} to use the shared cache
         */
        public AdmissionSession(final HostArtifactDigestCache digestCache) {
            this.digestCache = digestCache;
        }

        /**
         * Opens or reuses a cached artifact handle for {@code artifact}.
         *
         * @param artifact path to the host JAR artifact
         * @return the cached artifact handle for this session
         * @throws IOException if the archive cannot be opened or digested
         */
        public CachedArtifact getOrCreate(final Path artifact) throws IOException {
            if (closed) {
                throw new IllegalStateException("AdmissionSession is closed");
            }
            final Path normalized = artifact.toAbsolutePath().normalize();
            final CachedArtifact fast = artifacts.get(normalized);
            if (fast != null) {
                return fast;
            }
            synchronized (lifecycleLock) {
                if (closed) {
                    throw new IllegalStateException("AdmissionSession is closed");
                }
                final CachedArtifact existing = artifacts.get(normalized);
                if (existing != null) {
                    return existing;
                }
                final CachedArtifact created = new CachedArtifact(normalized, digestCache);
                artifacts.put(normalized, created);
                return created;
            }
        }

        /**
         * Returns the cached artifact for {@code artifact} if already opened in this session.
         *
         * @param artifact path to the host JAR artifact
         * @return the cached artifact, or {@code null} if not yet opened
         */
        public CachedArtifact get(final Path artifact) {
            return artifacts.get(artifact.toAbsolutePath().normalize());
        }

        /**
         * Verifies the structural presence of {@code selectors} in {@code artifact} using session caches.
         *
         * @param artifact path to the host JAR artifact
         * @param selectors non-empty list of static selectors to verify
         * @return structural verification report bound to the artifact's initial digest
         * @throws IOException if the archive cannot be read
         */
        public StructureVerificationReport verifyStructure(final Path artifact, final List<StaticSelector> selectors)
                throws IOException {
            if (closed) {
                throw new IllegalStateException("AdmissionSession is closed");
            }
            final List<StaticSelector> requested = List.copyOf(Objects.requireNonNull(selectors, "selectors"));
            if (requested.isEmpty()) {
                throw new IllegalArgumentException("selectors must not be empty");
            }
            final CachedArtifact cached = getOrCreate(artifact);
            final List<StaticSelectorResult> results = verifySelectors(cached.jar, requested, cached.metadataCache);
            return new StructureVerificationReport(cached.initialDigest, results);
        }

        /**
         * Re-checks every artifact opened in this session to ensure none changed on disk since admission began.
         *
         * @throws IOException if any artifact cannot be re-digested
         */
        public void verifyAllUnchanged() throws IOException {
            for (CachedArtifact artifact : artifacts.values()) {
                artifact.verifyUnchanged();
            }
        }

        @Override
        public void close() throws IOException {
            Throwable failure = null;
            synchronized (lifecycleLock) {
                if (closed) {
                    return;
                }
                closed = true;
                for (CachedArtifact artifact : artifacts.values()) {
                    try {
                        artifact.close();
                    } catch (IOException | RuntimeException | Error t) {
                        // @containment-exempt: all cached artifacts closed despite failures before rethrow with fatal
                        // prioritized
                        failure = dev.turboism.core.runtime.work.FatalErrors.mergeForCleanup(failure, t);
                    }
                }
                artifacts.clear();
            }
            if (failure != null) {
                if (failure instanceof IOException ioe) throw ioe;
                if (failure instanceof Error err) throw err;
                throw (RuntimeException) failure;
            }
        }
    }

    /** Opened host JAR handle paired with its initial digest and parsed class-metadata cache. */
    public static final class CachedArtifact implements AutoCloseable {
        final Path path;
        final HostArtifactDigestCache digestCache;
        final HostArtifactDigest initialDigest;
        final ArtifactJarSession.JarHandle jarHandle;
        /** Underlying opened host JAR archive. */
        public final JarFile jar;
        /** Parsed class-metadata cache keyed by JVM internal class name. */
        public final Map<String, ClassMetadata> metadataCache = new ConcurrentHashMap<>();

        CachedArtifact(final Path path) throws IOException {
            this(path, null);
        }

        CachedArtifact(final Path path, final HostArtifactDigestCache digestCache) throws IOException {
            this.path = path;
            this.digestCache = digestCache;
            this.initialDigest = currentDigest();
            this.jarHandle = ArtifactJarSession.openJar(path);
            this.jar = jarHandle.jar();
        }

        /**
         * Returns the artifact digest captured when this handle was opened.
         *
         * @return initial host artifact digest
         */
        public HostArtifactDigest initialDigest() {
            return initialDigest;
        }

        /**
         * Verifies that the underlying file's digest still matches {@link #initialDigest()}.
         *
         * @throws IOException if the artifact cannot be re-digested
         */
        public void verifyUnchanged() throws IOException {
            final HostArtifactDigest current =
                    digestCache == null ? HostArtifactDigestCache.verifyCached(path) : digestCache.digest(path);
            if (!initialDigest.equals(current)) {
                throw new IllegalStateException("host artifact changed during admission: " + path);
            }
        }

        private HostArtifactDigest currentDigest() throws IOException {
            return digestCache == null ? HostArtifactDigestCache.cached(path) : digestCache.digest(path);
        }

        @Override
        public void close() throws IOException {
            try {
                jarHandle.close();
            } finally {
                metadataCache.clear();
            }
        }
    }

    /**
     * Checks each selector against the class metadata in the jar, parsing class
     * files directly rather than loading any host class, so verification runs
     * without executing host code.
     *
     * <p>If the artifact's size and hash do not match the expected fingerprint,
     * no selector is examined at all: every result comes back
     * {@code ARTIFACT_MISMATCH}. Otherwise each selector is resolved by owner,
     * name, descriptor, and access flags, with per-selector failures reported
     * as statuses rather than thrown. Aliases requested more than once are all
     * reported {@code DUPLICATE_ALIAS} instead of being checked.</p>
     *
     * @param artifact host jar to verify
     * @param expectedFingerprint fingerprint the artifact must match
     * @param selectors selectors to check; must not be empty
     * @return a report carrying both fingerprints and one result per selector
     * @throws IOException if the artifact cannot be read or opened as a jar
     * @throws IllegalArgumentException if {@code selectors} is empty
     */
    public StaticVerificationReport verify(
            final Path artifact,
            final HostArtifactFingerprint expectedFingerprint,
            final List<StaticSelector> selectors)
            throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(expectedFingerprint, "expectedFingerprint");
        final List<StaticSelector> requested = List.copyOf(Objects.requireNonNull(selectors, "selectors"));
        if (requested.isEmpty()) {
            throw new IllegalArgumentException("selectors must not be empty");
        }

        final HostArtifactDigest actualDigest = HostArtifactDigestCache.cached(artifact);
        final HostArtifactFingerprint actual =
                new HostArtifactFingerprint("artifact-version-unattested", actualDigest.size(), actualDigest.sha256());
        if (actual.size() != expectedFingerprint.size() || !actual.sha256().equals(expectedFingerprint.sha256())) {
            return new StaticVerificationReport(
                    expectedFingerprint,
                    actual,
                    false,
                    requested.stream()
                            .map(selector -> result(
                                    selector,
                                    StaticVerificationStatus.ARTIFACT_MISMATCH,
                                    "Host artifact fingerprint does not match the verified exact-version artifact."))
                            .toList());
        }

        final List<StaticSelectorResult> results;
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(artifact)) {
            results = verifySelectors(handle.jar(), requested, ArtifactJarSession.metadataCache(artifact));
        }
        return new StaticVerificationReport(expectedFingerprint, actual, true, results);
    }

    /**
     * Checks each selector against the class metadata in the jar without a
     * whole-artifact fingerprint gate.
     *
     * <p>This is the structural-compatibility probe used for unreviewed host
     * builds: the artifact itself is not a reviewed identity, so the report
     * carries the measured digest alongside one result per selector. A fully
     * green report only proves the declared class/member tuples exist with the
     * required signatures and access flags — it is static evidence, never
     * real-host validation.</p>
     *
     * @param artifact host jar to verify
     * @param selectors selectors to check; must not be empty
     * @return the measured artifact digest plus one result per selector
     * @throws IOException if the artifact cannot be read or opened as a jar
     * @throws IllegalArgumentException if {@code selectors} is empty
     */
    public StructureVerificationReport verifyStructure(final Path artifact, final List<StaticSelector> selectors)
            throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        final List<StaticSelector> requested = List.copyOf(Objects.requireNonNull(selectors, "selectors"));
        if (requested.isEmpty()) {
            throw new IllegalArgumentException("selectors must not be empty");
        }
        final HostArtifactDigest digest = HostArtifactDigestCache.cached(artifact);
        final List<StaticSelectorResult> results;
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(artifact)) {
            results = verifySelectors(handle.jar(), requested, ArtifactJarSession.metadataCache(artifact));
        }
        return new StructureVerificationReport(digest, results);
    }

    /**
     * Verifies a runtime-owned selector contract and attests its owners to the same artifact.
     *
     * @param artifact actual host jar to inspect
     * @param hostClassLoader defining loader for every selector owner
     * @param selectors reviewed selector contract, without an artifact whitelist
     * @return structural results; only a fully verified contract is attested
     * @throws IOException if the artifact or owner resources cannot be read
     * @throws IllegalArgumentException if runtime sources differ or the artifact changes
     */
    public StructureVerificationReport verifyRuntimeStructure(
            final Path artifact, final ClassLoader hostClassLoader, final List<StaticSelector> selectors)
            throws IOException {
        final StructureVerificationReport report = verifyStructure(artifact, selectors);
        if (report.allVerified()) {
            new HostClassSourceAttestor()
                    .attest(
                            artifact,
                            hostClassLoader,
                            report.results().stream()
                                    .map(StaticSelectorResult::selector)
                                    .toList());
            final HostArtifactDigest endDigest = HostArtifactDigestCache.verifyCached(artifact);
            if (!report.artifact().equals(endDigest)) {
                throw new IllegalArgumentException("host artifact changed during runtime attestation");
            }
        }
        return report;
    }

    private static List<StaticSelectorResult> verifySelectors(
            final JarFile jar, final List<StaticSelector> requested, final Map<String, ClassMetadata> cache) {
        final Set<String> duplicateAliases = duplicateAliases(requested);
        final List<StaticSelectorResult> results = new ArrayList<>();
        for (StaticSelector selector : requested) {
            if (duplicateAliases.contains(selector.alias())) {
                results.add(result(
                        selector,
                        StaticVerificationStatus.DUPLICATE_ALIAS,
                        "Selector alias is duplicated in the verification request."));
                continue;
            }
            results.add(verifySelector(jar, selector, cache));
        }
        return results;
    }

    private static StaticSelectorResult verifySelector(
            final JarFile jar, final StaticSelector selector, final Map<String, ClassMetadata> cache) {
        final ClassMetadata metadata;
        try {
            metadata = metadata(jar, selector.ownerInternalName(), cache);
        } catch (MissingClassException exception) {
            return result(selector, StaticVerificationStatus.CLASS_MISSING, "Selector owner class is missing.");
        } catch (IOException | RuntimeException exception) {
            return result(
                    selector, StaticVerificationStatus.INVALID_CLASS_FILE, "Selector owner class metadata is invalid.");
        }

        if (selector.kind() == StaticSelector.Kind.CLASS) {
            return hasExpectedAccess(
                            metadata.accessFlags(), selector.requiredAccessFlags(), selector.forbiddenAccessFlags())
                    ? result(
                            selector,
                            StaticVerificationStatus.VERIFIED_STATIC,
                            "Class signature is verified statically.")
                    : result(selector, StaticVerificationStatus.ACCESS_MISMATCH, "Class access flags do not match.");
        }

        if (selector.kind() == StaticSelector.Kind.INHERITS) {
            final String ancestor = selector.memberName();
            return ancestor.equals(metadata.superName())
                            || metadata.interfaces().contains(ancestor)
                    ? result(
                            selector,
                            StaticVerificationStatus.VERIFIED_STATIC,
                            "Declared ancestor is verified statically.")
                    : result(
                            selector,
                            StaticVerificationStatus.SUPERTYPE_MISMATCH,
                            "Declared superclass/interface does not match.");
        }

        final List<MemberMetadata> sameName = metadata.members(selector.kind(), selector.memberName());
        if (sameName.isEmpty()) {
            return result(selector, StaticVerificationStatus.MEMBER_MISSING, "Selector member is missing.");
        }
        boolean matchedDescriptor = false;
        for (final MemberMetadata member : sameName) {
            if (!member.descriptor().equals(selector.descriptor())) {
                continue;
            }
            matchedDescriptor = true;
            if (hasExpectedAccess(
                    member.accessFlags(), selector.requiredAccessFlags(), selector.forbiddenAccessFlags())) {
                return result(
                        selector, StaticVerificationStatus.VERIFIED_STATIC, "Member signature is verified statically.");
            }
        }
        if (!matchedDescriptor) {
            return result(
                    selector,
                    StaticVerificationStatus.DESCRIPTOR_MISMATCH,
                    "Selector member descriptor does not match.");
        }
        return result(selector, StaticVerificationStatus.ACCESS_MISMATCH, "Selector member access flags do not match.");
    }

    private static ClassMetadata metadata(
            final JarFile jar, final String ownerInternalName, final Map<String, ClassMetadata> cache)
            throws IOException, MissingClassException {
        final ClassMetadata existing = cache.get(ownerInternalName);
        if (existing != null) {
            return existing;
        }
        try {
            final ClassMetadata resolved = cache.computeIfAbsent(ownerInternalName, key -> {
                try {
                    final byte[] classBytes = ArtifactJarSession.readClassBytesReadOnly(jar, key + ".class");
                    if (classBytes == null) {
                        return null;
                    }
                    final ClassMetadata parsed = parseClass(classBytes);
                    if (!key.equals(parsed.internalName())) {
                        throw new IOException("Class entry name does not match class metadata owner");
                    }
                    return parsed;
                } catch (IOException ioe) {
                    throw new UncheckedIOException(ioe);
                }
            });
            if (resolved == null) {
                throw new MissingClassException();
            }
            return resolved;
        } catch (UncheckedIOException wrapped) {
            throw wrapped.getCause();
        }
    }

    /**
     * Returns the cumulative number of classfile header parses performed (test seam).
     *
     * @return cumulative classfile header parse count
     */
    public static long parseCountForTests() {
        return PARSE_COUNT.sum();
    }

    /**
     * Parses class headers and member tables directly from raw classfile bytes, decoding only the
     * constant-pool UTF-8 strings referenced by class and member declarations.
     *
     * @param bytes raw {@code .class} file bytes
     * @return parsed class header and declared field/method metadata
     * @throws IOException when the classfile header or constant pool is malformed or truncated
     */
    public static ClassMetadata parseClassMetadata(final byte[] bytes) throws IOException {
        Objects.requireNonNull(bytes, "bytes");
        return parseClass(bytes);
    }

    /**
     * Parses class headers and member tables directly from raw classfile bytes, decoding only the
     * constant-pool UTF-8 strings referenced by class and member declarations.
     */
    private static ClassMetadata parseClass(final byte[] bytes) throws IOException {
        PARSE_COUNT.increment();
        final ByteCursor cursor = new ByteCursor(bytes);
        if (cursor.readInt() != CLASS_MAGIC) {
            throw new IOException("Invalid class magic");
        }
        cursor.skip(HEADER_VERSION_BYTES);
        final ConstantPool constantPool = readConstantPool(cursor, bytes);
        final int classAccess = cursor.readUnsignedShort();
        final int thisClassIndex = cursor.readUnsignedShort();
        final int superClassIndex = cursor.readUnsignedShort();
        final List<String> interfaces = readInterfaces(cursor, constantPool);
        final Map<String, List<MemberMetadata>> fields = readMembers(cursor, constantPool);
        final Map<String, List<MemberMetadata>> methods = readMembers(cursor, constantPool);
        skipAttributes(cursor);
        return new ClassMetadata(
                classAccess,
                constantPool.classInternalName(thisClassIndex),
                superClassIndex == 0 ? null : constantPool.classInternalName(superClassIndex),
                interfaces,
                fields,
                methods);
    }

    private static ConstantPool readConstantPool(final ByteCursor cursor, final byte[] bytes) throws IOException {
        final int count = cursor.readUnsignedShort();
        final int[] utf8Offsets = new int[count];
        final int[] utf8Lengths = new int[count];
        final int[] classNameIndexes = new int[count];
        for (int index = 1; index < count; index++) {
            final int tag = cursor.readUnsignedByte();
            switch (tag) {
                case TAG_UTF8 -> {
                    final int length = cursor.readUnsignedShort();
                    utf8Offsets[index] = cursor.position();
                    utf8Lengths[index] = length;
                    cursor.skip(length);
                }
                case TAG_INTEGER, TAG_FLOAT -> cursor.skip(BYTES_FOUR);
                case TAG_LONG, TAG_DOUBLE -> {
                    cursor.skip(BYTES_EIGHT);
                    index++;
                }
                case TAG_CLASS -> classNameIndexes[index] = cursor.readUnsignedShort();
                case TAG_STRING, TAG_METHOD_TYPE, TAG_MODULE, TAG_PACKAGE -> cursor.skip(BYTES_TWO);
                case TAG_FIELDREF,
                        TAG_METHODREF,
                        TAG_INTERFACE_METHODREF,
                        TAG_NAME_AND_TYPE,
                        TAG_DYNAMIC,
                        TAG_INVOKE_DYNAMIC -> cursor.skip(BYTES_FOUR);
                case TAG_METHOD_HANDLE -> cursor.skip(BYTES_THREE);
                default -> throw new IOException("Unsupported constant-pool tag " + tag);
            }
        }
        return new ConstantPool(bytes, utf8Offsets, utf8Lengths, classNameIndexes);
    }

    private static List<String> readInterfaces(final ByteCursor cursor, final ConstantPool constantPool)
            throws IOException {
        final int count = cursor.readUnsignedShort();
        if (count == 0) {
            return List.of();
        }
        final List<String> names = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            names.add(constantPool.classInternalName(cursor.readUnsignedShort()));
        }
        return List.copyOf(names);
    }

    private static Map<String, List<MemberMetadata>> readMembers(
            final ByteCursor cursor, final ConstantPool constantPool) throws IOException {
        final int count = cursor.readUnsignedShort();
        if (count == 0) {
            return Map.of();
        }
        final Map<String, List<MemberMetadata>> membersByName = new HashMap<>(count);
        for (int index = 0; index < count; index++) {
            final int access = cursor.readUnsignedShort();
            final String name = constantPool.utf8(cursor.readUnsignedShort());
            final String descriptor = constantPool.utf8(cursor.readUnsignedShort());
            membersByName
                    .computeIfAbsent(name, ignored -> new ArrayList<>(1))
                    .add(new MemberMetadata(name, descriptor, access));
            skipAttributes(cursor);
        }
        return membersByName;
    }

    private static void skipAttributes(final ByteCursor cursor) throws IOException {
        final int count = cursor.readUnsignedShort();
        for (int index = 0; index < count; index++) {
            cursor.skip(BYTES_TWO);
            final long length = Integer.toUnsignedLong(cursor.readInt());
            cursor.skipLong(length);
        }
    }

    private static String decodeModifiedUtf8(final byte[] bytes, final int offset, final int length)
            throws IOException {
        boolean ascii = true;
        final int end = offset + length;
        for (int i = offset; i < end; i++) {
            if ((bytes[i] & ASCII_SIGN_MASK) != 0) {
                ascii = false;
                break;
            }
        }
        if (ascii) {
            return new String(bytes, offset, length, StandardCharsets.ISO_8859_1);
        }
        final char[] chars = new char[length];
        int charPos = 0;
        int i = offset;
        while (i < end) {
            final int b0 = bytes[i++] & BYTE_MASK;
            if ((b0 & ASCII_SIGN_MASK) == 0) {
                chars[charPos++] = (char) b0;
            } else if ((b0 & UTF8_TWO_BYTE_LEAD_MASK) == UTF8_TWO_BYTE_LEAD) {
                if (i >= end) {
                    throw new IOException("Truncated modified UTF-8 sequence");
                }
                final int b1 = bytes[i++] & BYTE_MASK;
                if ((b1 & UTF8_CONT_MASK) != UTF8_CONT_BITS) {
                    throw new IOException("Malformed modified UTF-8 sequence");
                }
                chars[charPos++] = (char) (((b0 & UTF8_FIVE_BIT_MASK) << UTF8_SHIFT_SIX) | (b1 & UTF8_SIX_BIT_MASK));
            } else if ((b0 & UTF8_THREE_BYTE_LEAD_MASK) == UTF8_THREE_BYTE_LEAD) {
                if (i + 1 >= end) {
                    throw new IOException("Truncated modified UTF-8 sequence");
                }
                final int b1 = bytes[i++] & BYTE_MASK;
                final int b2 = bytes[i++] & BYTE_MASK;
                if ((b1 & UTF8_CONT_MASK) != UTF8_CONT_BITS || (b2 & UTF8_CONT_MASK) != UTF8_CONT_BITS) {
                    throw new IOException("Malformed modified UTF-8 sequence");
                }
                chars[charPos++] = (char) (((b0 & UTF8_FOUR_BIT_MASK) << UTF8_SHIFT_TWELVE)
                        | ((b1 & UTF8_SIX_BIT_MASK) << UTF8_SHIFT_SIX)
                        | (b2 & UTF8_SIX_BIT_MASK));
            } else {
                throw new IOException("Invalid modified UTF-8 lead byte");
            }
        }
        return new String(chars, 0, charPos);
    }

    private static Set<String> duplicateAliases(final List<StaticSelector> selectors) {
        final Set<String> seen = new HashSet<>();
        final Set<String> duplicates = new HashSet<>();
        for (StaticSelector selector : selectors) {
            if (!seen.add(selector.alias())) {
                duplicates.add(selector.alias());
            }
        }
        return Set.copyOf(duplicates);
    }

    private static boolean hasExpectedAccess(final int actual, final int required, final int forbidden) {
        return (actual & required) == required && (actual & forbidden) == 0;
    }

    private static StaticSelectorResult result(
            final StaticSelector selector, final StaticVerificationStatus status, final String message) {
        return new StaticSelectorResult(selector, status, message);
    }

    private static final class ByteCursor {
        private final byte[] bytes;
        private int pos;

        private ByteCursor(final byte[] bytes) {
            this.bytes = bytes;
        }

        private int position() {
            return pos;
        }

        private int readUnsignedByte() throws IOException {
            if (pos >= bytes.length) {
                throw new IOException("Truncated class metadata");
            }
            return bytes[pos++] & BYTE_MASK;
        }

        private int readUnsignedShort() throws IOException {
            if (pos + BYTES_TWO > bytes.length) {
                throw new IOException("Truncated class metadata");
            }
            final int value = ((bytes[pos] & BYTE_MASK) << SHORT_HIGH_SHIFT) | (bytes[pos + 1] & BYTE_MASK);
            pos += BYTES_TWO;
            return value;
        }

        private int readInt() throws IOException {
            if (pos + BYTES_FOUR > bytes.length) {
                throw new IOException("Truncated class metadata");
            }
            final int value = ((bytes[pos] & BYTE_MASK) << INT_B0_SHIFT)
                    | ((bytes[pos + 1] & BYTE_MASK) << INT_B1_SHIFT)
                    | ((bytes[pos + 2] & BYTE_MASK) << INT_B2_SHIFT)
                    | (bytes[pos + 3] & BYTE_MASK);
            pos += BYTES_FOUR;
            return value;
        }

        private void skip(final int length) throws IOException {
            if (length < 0 || pos + length > bytes.length) {
                throw new IOException("Truncated class metadata");
            }
            pos += length;
        }

        private void skipLong(final long length) throws IOException {
            if (length < 0 || length > bytes.length - pos) {
                throw new IOException("Truncated class metadata");
            }
            pos += (int) length;
        }
    }

    private static final class ConstantPool {
        private final byte[] bytes;
        private final int[] utf8Offsets;
        private final int[] utf8Lengths;
        private final int[] classNameIndexes;
        private final String[] decoded;

        private ConstantPool(
                final byte[] bytes, final int[] utf8Offsets, final int[] utf8Lengths, final int[] classNameIndexes) {
            this.bytes = bytes;
            this.utf8Offsets = utf8Offsets;
            this.utf8Lengths = utf8Lengths;
            this.classNameIndexes = classNameIndexes;
            this.decoded = new String[utf8Offsets.length];
        }

        private String utf8(final int index) throws IOException {
            if (index <= 0 || index >= utf8Offsets.length || utf8Offsets[index] == 0) {
                throw new IOException("Invalid UTF-8 constant-pool index");
            }
            String value = decoded[index];
            if (value == null) {
                value = decodeModifiedUtf8(bytes, utf8Offsets[index], utf8Lengths[index]);
                decoded[index] = value;
            }
            return value;
        }

        private String classInternalName(final int classIndex) throws IOException {
            if (classIndex <= 0 || classIndex >= classNameIndexes.length) {
                throw new IOException("Invalid class constant-pool index");
            }
            return utf8(classNameIndexes[classIndex]);
        }
    }

    /**
     * Parsed classfile header and declared member tables extracted without loading the class.
     *
     * @param accessFlags JVM class access flags bitmask
     * @param internalName JVM internal name of this class
     * @param superName JVM internal name of the direct superclass, or {@code null} for {@code java/lang/Object}
     * @param interfaces JVM internal names of directly implemented interfaces
     * @param fieldsByName declared fields grouped by field name
     * @param methodsByName declared methods grouped by method name
     */
    public record ClassMetadata(
            int accessFlags,
            String internalName,
            String superName,
            List<String> interfaces,
            Map<String, List<MemberMetadata>> fieldsByName,
            Map<String, List<MemberMetadata>> methodsByName) {
        private List<MemberMetadata> members(final StaticSelector.Kind kind, final String name) {
            final Map<String, List<MemberMetadata>> source =
                    kind == StaticSelector.Kind.FIELD ? fieldsByName : methodsByName;
            final List<MemberMetadata> found = source.get(name);
            return found == null ? List.of() : found;
        }
    }

    /**
     * Parsed field or method declaration from a classfile member table.
     *
     * @param name exact JVM member name
     * @param descriptor exact JVM field or method descriptor
     * @param accessFlags JVM member access flags bitmask
     */
    public record MemberMetadata(String name, String descriptor, int accessFlags) {}

    private static final class MissingClassException extends Exception {}
}
