package dev.turboism.mapping.verification;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Verifies class/member signatures from JAR metadata without loading host classes. */
public final class StaticSelectorVerifier {

    private static final int CLASS_MAGIC = 0xCAFEBABE;

    static final class AdmissionSession implements AutoCloseable {
        private final Map<Path, CachedArtifact> artifacts = new HashMap<>();
        private boolean closed;

        CachedArtifact getOrCreate(final Path artifact) throws IOException {
            if (closed) {
                throw new IllegalStateException("AdmissionSession is closed");
            }
            final Path normalized = artifact.toAbsolutePath().normalize();
            CachedArtifact existing = artifacts.get(normalized);
            if (existing != null) {
                return existing;
            }
            final CachedArtifact created = new CachedArtifact(normalized);
            artifacts.put(normalized, created);
            return created;
        }

        CachedArtifact get(final Path artifact) {
            return artifacts.get(artifact.toAbsolutePath().normalize());
        }

        StructureVerificationReport verifyStructure(final Path artifact, final List<StaticSelector> selectors)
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

        void verifyAllUnchanged() throws IOException {
            for (CachedArtifact artifact : artifacts.values()) {
                artifact.verifyUnchanged();
            }
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            Throwable failure = null;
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
            if (failure != null) {
                if (failure instanceof IOException ioe) throw ioe;
                if (failure instanceof Error err) throw err;
                throw (RuntimeException) failure;
            }
        }
    }

    static final class CachedArtifact implements AutoCloseable {
        final Path path;
        final HostArtifactDigest initialDigest;
        final ArtifactJarSession.JarHandle jarHandle;
        final JarFile jar;
        final Map<String, ClassMetadata> metadataCache = new HashMap<>();

        CachedArtifact(final Path path) throws IOException {
            this.path = path;
            this.initialDigest = HostArtifactDigest.cached(path);
            this.jarHandle = ArtifactJarSession.openJar(path);
            this.jar = jarHandle.jar();
        }

        void verifyUnchanged() throws IOException {
            final HostArtifactDigest current = HostArtifactDigest.cached(path);
            if (!initialDigest.equals(current)) {
                throw new IllegalStateException("host artifact changed during admission: " + path);
            }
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

        final HostArtifactDigest actualDigest = HostArtifactDigest.cached(artifact);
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
        final HostArtifactDigest digest = HostArtifactDigest.cached(artifact);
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
            final HostArtifactDigest endDigest = HostArtifactDigest.cached(artifact);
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

    /**
     * Structural-verification outcome for an artifact whose whole-file digest is
     * deliberately not pinned: only the declared selector tuples are checked.
     *
     * @param artifact measured size/SHA-256 of the artifact actually examined
     * @param results one result per requested selector, in request order
     */
    public record StructureVerificationReport(HostArtifactDigest artifact, List<StaticSelectorResult> results) {
        public StructureVerificationReport {
            artifact = Objects.requireNonNull(artifact, "artifact");
            results = List.copyOf(Objects.requireNonNull(results, "results"));
        }

        /**
         * @return whether every requested selector verified statically
         */
        public boolean allVerified() {
            return !results.isEmpty()
                    && results.stream().allMatch(result -> result.status() == StaticVerificationStatus.VERIFIED_STATIC);
        }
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
        final List<MemberMetadata> sameDescriptor = sameName.stream()
                .filter(member -> member.descriptor().equals(selector.descriptor()))
                .toList();
        if (sameDescriptor.isEmpty()) {
            return result(
                    selector,
                    StaticVerificationStatus.DESCRIPTOR_MISMATCH,
                    "Selector member descriptor does not match.");
        }
        if (sameDescriptor.stream()
                .noneMatch(member -> hasExpectedAccess(
                        member.accessFlags(), selector.requiredAccessFlags(), selector.forbiddenAccessFlags()))) {
            return result(
                    selector, StaticVerificationStatus.ACCESS_MISMATCH, "Selector member access flags do not match.");
        }
        return result(selector, StaticVerificationStatus.VERIFIED_STATIC, "Member signature is verified statically.");
    }

    private static ClassMetadata metadata(
            final JarFile jar, final String ownerInternalName, final Map<String, ClassMetadata> cache)
            throws IOException, MissingClassException {
        final ClassMetadata existing = cache.get(ownerInternalName);
        if (existing != null) {
            return existing;
        }
        final JarEntry entry = jar.getJarEntry(ownerInternalName + ".class");
        if (entry == null) {
            throw new MissingClassException();
        }
        try (InputStream input = jar.getInputStream(entry)) {
            final ClassMetadata parsed = parseClass(input);
            if (!ownerInternalName.equals(parsed.internalName())) {
                throw new IOException("Class entry name does not match class metadata owner");
            }
            cache.put(ownerInternalName, parsed);
            return parsed;
        }
    }

    private static ClassMetadata parseClass(final InputStream input) throws IOException {
        try (DataInputStream data = new DataInputStream(new BufferedInputStream(input))) {
            if (data.readInt() != CLASS_MAGIC) {
                throw new IOException("Invalid class magic");
            }
            data.readUnsignedShort();
            data.readUnsignedShort();
            final ConstantPool constantPool = readConstantPool(data);
            final int classAccess = data.readUnsignedShort();
            final int thisClassIndex = data.readUnsignedShort();
            final int superClassIndex = data.readUnsignedShort();
            final List<String> interfaces = readInterfaces(data, constantPool);
            final List<MemberMetadata> fields = readMembers(data, constantPool.utf8());
            final List<MemberMetadata> methods = readMembers(data, constantPool.utf8());
            skipAttributes(data);
            return new ClassMetadata(
                    classAccess,
                    constantPool.classInternalName(thisClassIndex),
                    superClassIndex == 0 ? null : constantPool.classInternalName(superClassIndex),
                    interfaces,
                    fields,
                    methods);
        } catch (EOFException exception) {
            throw new IOException("Truncated class metadata", exception);
        }
    }

    private static ConstantPool readConstantPool(final DataInputStream data) throws IOException {
        final int count = data.readUnsignedShort();
        final String[] utf8 = new String[count];
        final int[] classNameIndexes = new int[count];
        for (int index = 1; index < count; index++) {
            final int tag = data.readUnsignedByte();
            switch (tag) {
                case 1 -> utf8[index] = data.readUTF();
                case 3, 4 -> data.skipNBytes(4);
                case 5, 6 -> {
                    data.skipNBytes(8);
                    index++;
                }
                case 7 -> classNameIndexes[index] = data.readUnsignedShort();
                case 8, 16, 19, 20 -> data.skipNBytes(2);
                case 9, 10, 11, 12, 17, 18 -> data.skipNBytes(4);
                case 15 -> data.skipNBytes(3);
                default -> throw new IOException("Unsupported constant-pool tag " + tag);
            }
        }
        return new ConstantPool(utf8, classNameIndexes);
    }

    private static List<String> readInterfaces(final DataInputStream data, final ConstantPool constantPool)
            throws IOException {
        final int count = data.readUnsignedShort();
        final List<String> names = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            names.add(constantPool.classInternalName(data.readUnsignedShort()));
        }
        return List.copyOf(names);
    }

    private static List<MemberMetadata> readMembers(final DataInputStream data, final String[] utf8)
            throws IOException {
        final int count = data.readUnsignedShort();
        final List<MemberMetadata> members = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final int access = data.readUnsignedShort();
            final String name = requireUtf8(utf8, data.readUnsignedShort());
            final String descriptor = requireUtf8(utf8, data.readUnsignedShort());
            members.add(new MemberMetadata(name, descriptor, access));
            skipAttributes(data);
        }
        return List.copyOf(members);
    }

    private static void skipAttributes(final DataInputStream data) throws IOException {
        final int count = data.readUnsignedShort();
        for (int index = 0; index < count; index++) {
            data.readUnsignedShort();
            final long length = Integer.toUnsignedLong(data.readInt());
            data.skipNBytes(length);
        }
    }

    private static String requireUtf8(final String[] utf8, final int index) throws IOException {
        if (index <= 0 || index >= utf8.length || utf8[index] == null) {
            throw new IOException("Invalid UTF-8 constant-pool index");
        }
        return utf8[index];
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

    private record ConstantPool(String[] utf8, int[] classNameIndexes) {
        private String classInternalName(final int classIndex) throws IOException {
            if (classIndex <= 0 || classIndex >= classNameIndexes.length) {
                throw new IOException("Invalid class constant-pool index");
            }
            final int nameIndex = classNameIndexes[classIndex];
            if (nameIndex <= 0 || nameIndex >= utf8.length || utf8[nameIndex] == null) {
                throw new IOException("Invalid class name constant-pool index");
            }
            return utf8[nameIndex];
        }
    }

    record ClassMetadata(
            int accessFlags,
            String internalName,
            String superName,
            List<String> interfaces,
            List<MemberMetadata> fields,
            List<MemberMetadata> methods) {
        private List<MemberMetadata> members(final StaticSelector.Kind kind, final String name) {
            final List<MemberMetadata> source = kind == StaticSelector.Kind.FIELD ? fields : methods;
            return source.stream().filter(member -> member.name().equals(name)).toList();
        }
    }

    private record MemberMetadata(String name, String descriptor, int accessFlags) {}

    private static final class MissingClassException extends Exception {}
}
