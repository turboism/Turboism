package dev.turboism.adapter.cubism.optimization;

import dev.turboism.mapping.verification.BytecodeContractTable;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** Constant-pool-independent instruction, branch and handler identity for a reviewed native method. */
public final class ReviewedMethodShape {

    /** Session cache bound by distinct class definitions; bounds steady-state memory without lock contention. */
    private static final int MAX_CACHED_CLASSES = 256;

    private static final int INITIAL_CACHE_CAPACITY = 64;

    /** Scoped opt-in for synthetic ASM unit tests that supply toy reference classes without host JARs. */
    private static final InheritableThreadLocal<Integer> SYNTHETIC_REFERENCE_DEPTH = new InheritableThreadLocal<>() {
        @Override
        protected Integer initialValue() {
            return 0;
        }
    };

    /**
     * Parsed class-level method shapes already read in this process, keyed by class bytes
     * fingerprint and expected owner so repeated lookups across methods skip ASM parsing.
     */
    private static final ConcurrentHashMap<ClassKey, ClassShapes> CLASS_SHAPES =
            new ConcurrentHashMap<>(INITIAL_CACHE_CAPACITY);

    /** Insertion-order eviction queue bounding {@link #CLASS_SHAPES} without a global lock on reads. */
    private static final ConcurrentLinkedQueue<ClassKey> CACHE_ORDER = new ConcurrentLinkedQueue<>();

    /** Exact count of entries currently stored in {@link #CLASS_SHAPES}. */
    private static final AtomicInteger CACHE_SIZE = new AtomicInteger();

    /** Diagnostic counters for unit tests verifying single-pass parsing and fingerprinting. */
    private static final LongAdder PARSE_COUNT = new LongAdder();

    private static final LongAdder SINGLE_METHOD_PARSE_COUNT = new LongAdder();

    private static final LongAdder FINGERPRINT_COUNT = new LongAdder();

    /** Active chained-dispatch scope on the calling thread, if any. */
    private static final ThreadLocal<DispatchChainScope> ACTIVE_DISPATCH_CHAIN = new ThreadLocal<>();

    /** Identity of one class inspection: byte length, 64-bit fingerprint, and expected owner. */
    private record ClassKey(int byteLength, long fastDigest64, String owner) {}

    /** Identity of one method within a parsed classfile. */
    private record MethodId(String name, String descriptor) {}

    /**
     * Thread-local scope for a single chained transformer dispatch on one host class.
     *
     * <p>When multiple transformers sequentially rewrite different methods of the same class,
     * this scope lets downstream {@link #inspectClass(byte[], String)} calls reuse the original
     * {@link ClassShapes} for unmodified methods without fingerprinting intermediate byte arrays,
     * re-parsing unmodified methods, or evicting entries from {@link #CLASS_SHAPES}. Any method
     * modified by an upstream transformer is re-parsed on demand from the current {@code byte[]},
     * and any structural or constant-pool mismatch fails closed to a full-class ASM parse.</p>
     */
    public static final class DispatchChainScope implements AutoCloseable {

        private final String className;
        private final byte[] originalBytes;
        private final DispatchChainScope previous;
        private ClassShapes originalShapes;
        private ClassfileMethodTable originalTable;
        private boolean originalTableAttempted;
        private byte[] currentBytes;
        private ClassShapes currentView;
        private boolean invalidated;
        private boolean closed;

        private DispatchChainScope(
                final String className, final byte[] originalBytes, final DispatchChainScope previous) {
            this.className = className;
            this.originalBytes = originalBytes;
            this.previous = previous;
            this.currentBytes = originalBytes;
        }

        /**
         * Advances the chained class buffer after an upstream transformer returns modified bytes.
         *
         * @param nextBytes rewritten classfile bytes returned by an upstream transformer
         */
        public void advance(final byte[] nextBytes) {
            if (nextBytes == null || nextBytes == currentBytes) {
                return;
            }
            currentBytes = nextBytes;
            currentView = null;
        }

        /** Restores any enclosing dispatch chain scope on the calling thread. */
        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (previous == null) {
                ACTIVE_DISPATCH_CHAIN.remove();
            } else {
                ACTIVE_DISPATCH_CHAIN.set(previous);
            }
        }

        private ClassShapes inspect(final byte[] bytes, final String owner) {
            if (currentView != null) {
                return currentView;
            }
            if (bytes == originalBytes) {
                if (originalShapes == null) {
                    originalShapes = inspectGlobal(originalBytes, owner);
                }
                currentView = originalShapes;
                return currentView;
            }
            if (invalidated) {
                currentView = parseClass(HostClassWriters.newClassReader(bytes), owner);
                return currentView;
            }
            if (!originalTableAttempted) {
                originalTableAttempted = true;
                originalTable = ClassfileMethodTable.parse(originalBytes);
            }
            final ClassfileMethodTable currentTable = ClassfileMethodTable.parse(bytes);
            final Set<MethodId> modified =
                    ClassfileMethodTable.diffModifiedMethods(originalBytes, originalTable, bytes, currentTable);
            if (modified == null) {
                invalidated = true;
                currentView = parseClass(HostClassWriters.newClassReader(bytes), owner);
                return currentView;
            }
            if (originalShapes == null) {
                originalShapes = inspectGlobal(originalBytes, owner);
            }
            currentView = modified.isEmpty()
                    ? originalShapes
                    : originalShapes.withModifiedOverlay(Set.copyOf(modified), bytes);
            return currentView;
        }
    }

    /**
     * Opens a thread-local chained-dispatch scope for {@code className} starting from
     * {@code originalBytes}. Callers must close the returned scope in a {@code finally} block.
     *
     * @param className JVM internal name of the class being dispatched
     * @param originalBytes initial classfile bytes passed into the transformer chain
     * @return scope handle whose {@link DispatchChainScope#close()} restores any enclosing scope
     */
    public static DispatchChainScope beginDispatchChain(final String className, final byte[] originalBytes) {
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(originalBytes, "originalBytes");
        final DispatchChainScope scope = new DispatchChainScope(className, originalBytes, ACTIVE_DISPATCH_CHAIN.get());
        ACTIVE_DISPATCH_CHAIN.set(scope);
        return scope;
    }

    /**
     * Lightweight, immutable read-only view of all qualifying method shapes in a single classfile.
     *
     * <p>Callers holding a classfile {@code byte[]} can inspect it once via
     * {@link ReviewedMethodShape#inspectClass(byte[], String)} and query multiple methods without
     * recomputing the byte fingerprint or re-entering the class cache.</p>
     */
    public static final class ClassShapes {

        /** Sentinel stored in {@link #parsedModifiedShapes} for absent/non-qualifying modified methods. */
        private static final List<String> ABSENT_SHAPE = List.of();

        private final String owner;
        private final Map<MethodId, List<String>> shapes;
        private final Set<MethodId> modifiedMethods;
        private final byte[] overlayBytes;
        private final ConcurrentHashMap<MethodId, List<String>> parsedModifiedShapes;

        private ClassShapes(final String owner, final Map<MethodId, List<String>> shapes) {
            this(owner, shapes, null, null, null);
        }

        private ClassShapes(
                final String owner,
                final Map<MethodId, List<String>> shapes,
                final Set<MethodId> modifiedMethods,
                final byte[] overlayBytes,
                final ConcurrentHashMap<MethodId, List<String>> parsedModifiedShapes) {
            this.owner = owner;
            this.shapes = shapes;
            this.modifiedMethods = modifiedMethods;
            this.overlayBytes = overlayBytes;
            this.parsedModifiedShapes = parsedModifiedShapes;
        }

        private static ClassShapes empty(final String owner) {
            return new ClassShapes(owner, Map.of());
        }

        private ClassShapes withModifiedOverlay(final Set<MethodId> modified, final byte[] currentBytes) {
            return new ClassShapes(owner, shapes, modified, currentBytes, new ConcurrentHashMap<>(modified.size()));
        }

        /**
         * Returns the expected internal class name this view was inspected for.
         *
         * @return internal class name (e.g. {@code java/awt/Container})
         */
        public String owner() {
            return owner;
        }

        /**
         * Returns immutable semantic instructions for the requested method, or {@code null} for
         * absent, duplicate, abstract, native, or owner-mismatched methods.
         *
         * @param methodName exact method name to select
         * @param descriptor exact JVM descriptor of the selected method
         * @return the immutable semantic instructions, or {@code null} when the method does not qualify
         */
        public List<String> read(final String methodName, final String descriptor) {
            if (methodName == null || descriptor == null) {
                return null;
            }
            final MethodId id = new MethodId(methodName, descriptor);
            if (modifiedMethods != null && modifiedMethods.contains(id)) {
                final List<String> cached = parsedModifiedShapes.computeIfAbsent(id, key -> {
                    final List<String> parsed = parseSingleMethod(
                            HostClassWriters.newClassReader(overlayBytes), owner, key.name(), key.descriptor());
                    return parsed == null ? ABSENT_SHAPE : parsed;
                });
                return cached == ABSENT_SHAPE ? null : cached;
            }
            if (shapes.isEmpty()) {
                return null;
            }
            return shapes.get(id);
        }

        /**
         * Resolves the expected method shape against a parsed {@link BytecodeContractTable.MethodContract}
         * using this already-inspected reference class view.
         *
         * @param contract parsed versioned method contract
         * @param methodName exact method name
         * @param descriptor exact JVM descriptor
         * @return immutable expected shape, or {@code null} if the contract or reference fails closed
         */
        public List<String> resolveExpected(
                final BytecodeContractTable.MethodContract contract, final String methodName, final String descriptor) {
            Objects.requireNonNull(contract, "contract");
            final BytecodeContractTable.MethodContract matched = contract.matchVersioned(owner, methodName, descriptor);
            if (matched == null) {
                return null;
            }
            return resolveExpectedFromShape(contract, owner, methodName, descriptor, read(methodName, descriptor));
        }

        /**
         * Reads the observed method shape from this inspected class after verifying the contract signature.
         *
         * @param contractId bytecode contract id in {@code dev/turboism/mapping/bytecode-contracts/}
         * @param methodKey logical method key declared in the contract
         * @param methodName exact method name
         * @param descriptor exact JVM descriptor
         * @return immutable observed shape, or {@code null} if contract signature fails or method is absent
         */
        public List<String> readObserved(
                final String contractId, final String methodKey, final String methodName, final String descriptor) {
            return readObserved(contractId, methodKey, null, methodName, descriptor);
        }

        /**
         * Version-scoped variant of {@link #readObserved(String, String, String, String)}.
         *
         * @param contractId bytecode contract id in {@code dev/turboism/mapping/bytecode-contracts/}
         * @param methodKey logical method key declared in the contract
         * @param version reviewed Cubism version (or {@code null} to match base or any declared override)
         * @param methodName exact method name
         * @param descriptor exact JVM descriptor
         * @return immutable observed shape, or {@code null} if contract signature fails or method is absent
         */
        public List<String> readObserved(
                final String contractId,
                final String methodKey,
                final String version,
                final String methodName,
                final String descriptor) {
            final BytecodeContractTable.MethodContract contract =
                    BytecodeContractTable.load(contractId).method(methodKey, version);
            if (contract.matchVersioned(owner, methodName, descriptor) == null) {
                return null;
            }
            return read(methodName, descriptor);
        }

        /**
         * Verifies that this inspected class matches the expected method shape under a versioned bytecode contract.
         *
         * @param contractId bytecode contract id in {@code dev/turboism/mapping/bytecode-contracts/}
         * @param methodKey logical method key declared in the contract
         * @param expectedShape expected immutable semantic instructions
         * @param methodName exact method name
         * @param descriptor exact JVM descriptor
         * @return {@code true} when the contract signature matches and the observed shape equals {@code expectedShape}
         */
        public boolean matches(
                final String contractId,
                final String methodKey,
                final List<String> expectedShape,
                final String methodName,
                final String descriptor) {
            return matches(contractId, methodKey, null, expectedShape, methodName, descriptor);
        }

        /**
         * Version-scoped variant of {@link #matches(String, String, List, String, String)}.
         *
         * @param contractId bytecode contract id in {@code dev/turboism/mapping/bytecode-contracts/}
         * @param methodKey logical method key declared in the contract
         * @param version reviewed Cubism version (or {@code null} to match base or any declared override)
         * @param expectedShape expected immutable semantic instructions
         * @param methodName exact method name
         * @param descriptor exact JVM descriptor
         * @return {@code true} when the contract signature matches and the observed shape equals {@code expectedShape}
         */
        public boolean matches(
                final String contractId,
                final String methodKey,
                final String version,
                final List<String> expectedShape,
                final String methodName,
                final String descriptor) {
            if (expectedShape == null) {
                return false;
            }
            final List<String> observed = readObserved(contractId, methodKey, version, methodName, descriptor);
            return expectedShape.equals(observed);
        }
    }

    private ReviewedMethodShape() {}

    /**
     * Inspects all qualifying methods of a classfile in a single ASM pass and returns a cached
     * read-only {@link ClassShapes} view.
     *
     * <p>The fingerprint of {@code bytes} is computed once for this call. Subsequent lookups on
     * the returned view are O(1) immutable map lookups with no additional fingerprinting or locking.</p>
     *
     * @param bytes classfile bytes to inspect
     * @param owner internal name of the class the caller expects these bytes to define
     * @return immutable class-level method shape view
     */
    public static ClassShapes inspectClass(final byte[] bytes, final String owner) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(owner, "owner");
        final DispatchChainScope scope = ACTIVE_DISPATCH_CHAIN.get();
        if (scope != null && !scope.closed && bytes == scope.currentBytes && owner.equals(scope.className)) {
            return scope.inspect(bytes, owner);
        }
        return inspectGlobal(bytes, owner);
    }

    private static ClassShapes inspectGlobal(final byte[] bytes, final String owner) {
        FINGERPRINT_COUNT.increment();
        final ClassKey key = new ClassKey(bytes.length, HashMix64.fingerprintBytes(bytes), owner);
        final ClassShapes cached = CLASS_SHAPES.get(key);
        if (cached != null) {
            return cached;
        }
        final ClassShapes parsed = parseClass(HostClassWriters.newClassReader(bytes), owner);
        return cacheClassShapes(key, parsed);
    }

    private static ClassShapes cacheClassShapes(final ClassKey key, final ClassShapes parsed) {
        final ClassShapes existing = CLASS_SHAPES.putIfAbsent(key, parsed);
        if (existing != null) {
            return existing;
        }
        CACHE_ORDER.offer(key);
        if (CACHE_SIZE.incrementAndGet() > MAX_CACHED_CLASSES) {
            evictOverflow();
        }
        return parsed;
    }

    private static void evictOverflow() {
        while (CACHE_SIZE.get() > MAX_CACHED_CLASSES) {
            final ClassKey eldest = CACHE_ORDER.poll();
            if (eldest == null) {
                break;
            }
            if (CLASS_SHAPES.remove(eldest) != null) {
                CACHE_SIZE.decrementAndGet();
            }
        }
    }

    /**
     * Computes the canonical length-prefixed SHA-256 hex digest of an instruction shape token list.
     *
     * @param tokens immutable or ordered instruction shape tokens
     * @return 64-character lowercase hexadecimal SHA-256 digest
     */
    public static String digest(final List<String> tokens) {
        return BytecodeContractTable.digestShape(tokens);
    }

    /**
     * Returns immutable semantic instructions, or null for absent/duplicate/abstract/native methods.
     *
     * <p>The result is served from the class-level cache keyed by class bytes digest and owner,
     * so repeated reads across methods of the same class skip the ASM parse. Identical bytes always
     * produce identical shapes.</p>
     *
     * @param bytes classfile bytes to read
     * @param owner internal name of the class the caller expects these bytes to define
     * @param methodName method name to select
     * @param descriptor JVM descriptor of the selected method
     * @return the immutable semantic instructions, or {@code null} when the method does not qualify
     */
    public static List<String> read(byte[] bytes, String owner, String methodName, String descriptor) {
        return inspectClass(bytes, owner).read(methodName, descriptor);
    }

    /**
     * Resolves the expected method shape for a consumer backed by a versioned JSON bytecode contract.
     *
     * <p>Loads the verified {@link BytecodeContractTable.MethodContract}, validates that the
     * target {@code (owner, methodName, descriptor)} satisfies the contract signature, and verifies
     * supplied {@code reference} bytes against the contract's declared {@code expectedShape}
     * (including version-specific overrides when no version is pinned). When the contract declares
     * no {@code expectedShape}, reads the shape from {@code reference}. When {@code reference} is
     * {@code null}, returns the matched contract's explicit {@code expectedShape}.</p>
     *
     * @param contractId bytecode contract id in {@code dev/turboism/mapping/bytecode-contracts/}
     * @param methodKey logical method key declared in the contract
     * @param reference attested reference class bytes (may be {@code null} when contract declares {@code expectedShape})
     * @param owner expected internal class name
     * @param methodName exact method name
     * @param descriptor exact JVM descriptor
     * @return immutable expected shape, or {@code null} if the contract or reference fails closed
     */
    public static List<String> resolveExpected(
            final String contractId,
            final String methodKey,
            final byte[] reference,
            final String owner,
            final String methodName,
            final String descriptor) {
        return resolveExpected(contractId, methodKey, null, reference, owner, methodName, descriptor);
    }

    /**
     * Version-scoped variant of {@link #resolveExpected(String, String, byte[], String, String, String)}.
     *
     * @param contractId the contract id
     * @param methodKey the method key
     * @param version the version
     * @param reference the reference
     * @param owner the owner
     * @param methodName the method name
     * @param descriptor the descriptor
     * @return the resolved expected
     */
    public static List<String> resolveExpected(
            final String contractId,
            final String methodKey,
            final String version,
            final byte[] reference,
            final String owner,
            final String methodName,
            final String descriptor) {
        final BytecodeContractTable.MethodContract contract =
                BytecodeContractTable.load(contractId).method(methodKey, version);
        return resolveExpected(contract, reference, owner, methodName, descriptor);
    }

    /**
     * Resolves the expected method shape against a parsed {@link BytecodeContractTable.MethodContract}.
     *
     * @param contract the contract
     * @param reference the reference
     * @param owner the owner
     * @param methodName the method name
     * @param descriptor the descriptor
     * @return the resolved expected
     */
    public static List<String> resolveExpected(
            final BytecodeContractTable.MethodContract contract,
            final byte[] reference,
            final String owner,
            final String methodName,
            final String descriptor) {
        Objects.requireNonNull(contract, "contract");
        final BytecodeContractTable.MethodContract matched = contract.matchVersioned(owner, methodName, descriptor);
        if (matched == null) {
            return null;
        }
        if (reference == null) {
            return matched.expectedShape().isEmpty() ? null : matched.expectedShape();
        }
        final List<String> referenceShape = read(reference, owner, methodName, descriptor);
        return resolveExpectedFromShape(contract, owner, methodName, descriptor, referenceShape);
    }

    private static List<String> resolveExpectedFromShape(
            final BytecodeContractTable.MethodContract contract,
            final String owner,
            final String methodName,
            final String descriptor,
            final List<String> referenceShape) {
        if (referenceShape == null) {
            return null;
        }
        if (SYNTHETIC_REFERENCE_DEPTH.get() > 0) {
            return referenceShape;
        }
        if (!contract.hasDeclaredExpectedShapeFor(owner, methodName, descriptor)) {
            return referenceShape;
        }
        return contract.matchesDeclaredExpectedShape(owner, methodName, descriptor, referenceShape)
                ? referenceShape
                : null;
    }

    /** Returns the cumulative number of class-level ASM parses performed in this JVM (test seam). */
    static long parseCountForTests() {
        return PARSE_COUNT.sum();
    }

    /** Returns the cumulative number of targeted single-method ASM re-parses in this JVM (test seam). */
    static long singleMethodParseCountForTests() {
        return SINGLE_METHOD_PARSE_COUNT.sum();
    }

    /** Returns the cumulative number of class byte fingerprints computed in this JVM (test seam). */
    static long fingerprintCountForTests() {
        return FINGERPRINT_COUNT.sum();
    }

    /** Returns the current number of cached class entries (test seam). */
    static int cachedClassCountForTests() {
        return CLASS_SHAPES.size();
    }

    /** Returns the configured maximum number of cached class entries (test seam). */
    static int maxCachedClassesForTests() {
        return MAX_CACHED_CLASSES;
    }

    /** Clears the class-level shape cache for deterministic unit tests (test seam). */
    static void clearCacheForTests() {
        CLASS_SHAPES.clear();
        CACHE_ORDER.clear();
        CACHE_SIZE.set(0);
    }

    /**
     * Allows synthetic reference bytes to bypass declared {@code expectedShape} comparison on the current thread.
     *
     * <p>Package-private test seam for unit tests that synthesize minimal ASM fixtures instead of loading
     * reviewed host JARs. Never invoked by production code.</p>
     */
    static AutoCloseable allowSyntheticReferenceForTests() {
        SYNTHETIC_REFERENCE_DEPTH.set(SYNTHETIC_REFERENCE_DEPTH.get() + 1);
        return () -> {
            final int next = SYNTHETIC_REFERENCE_DEPTH.get() - 1;
            if (next <= 0) {
                SYNTHETIC_REFERENCE_DEPTH.remove();
            } else {
                SYNTHETIC_REFERENCE_DEPTH.set(next);
            }
        };
    }

    /**
     * Reads the observed method shape from live class bytes after verifying the contract signature.
     *
     * @param contractId bytecode contract id in {@code dev/turboism/mapping/bytecode-contracts/}
     * @param methodKey logical method key declared in the contract
     * @param bytes live classfile bytes to inspect
     * @param owner expected internal class name
     * @param methodName exact method name
     * @param descriptor exact JVM descriptor
     * @return immutable observed shape, or {@code null} if contract signature fails or method is absent
     */
    public static List<String> readObserved(
            final String contractId,
            final String methodKey,
            final byte[] bytes,
            final String owner,
            final String methodName,
            final String descriptor) {
        return readObserved(contractId, methodKey, null, bytes, owner, methodName, descriptor);
    }

    /**
     * Version-scoped variant of {@link #readObserved(String, String, byte[], String, String, String)}.
     *
     * @param contractId bytecode contract id in {@code dev/turboism/mapping/bytecode-contracts/}
     * @param methodKey logical method key declared in the contract
     * @param version reviewed Cubism version (or {@code null} to match base or any declared override)
     * @param bytes live classfile bytes to inspect
     * @param owner expected internal class name
     * @param methodName exact method name
     * @param descriptor exact JVM descriptor
     * @return immutable observed shape, or {@code null} if contract signature fails or method is absent
     */
    public static List<String> readObserved(
            final String contractId,
            final String methodKey,
            final String version,
            final byte[] bytes,
            final String owner,
            final String methodName,
            final String descriptor) {
        if (bytes == null) {
            return null;
        }
        final BytecodeContractTable.MethodContract contract =
                BytecodeContractTable.load(contractId).method(methodKey, version);
        if (contract.matchVersioned(owner, methodName, descriptor) == null) {
            return null;
        }
        return read(bytes, owner, methodName, descriptor);
    }

    /**
     * Verifies that {@code bytes} matches the expected method shape under a versioned bytecode contract.
     *
     * @param contractId the contract id
     * @param methodKey the method key
     * @param expectedShape the expected shape
     * @param bytes the bytes
     * @param owner the owner
     * @param methodName the method name
     * @param descriptor the descriptor
     * @return {@code true} if matches
     */
    public static boolean matches(
            final String contractId,
            final String methodKey,
            final List<String> expectedShape,
            final byte[] bytes,
            final String owner,
            final String methodName,
            final String descriptor) {
        return matches(contractId, methodKey, null, expectedShape, bytes, owner, methodName, descriptor);
    }

    /**
     * Version-scoped variant of {@link #matches(String, String, List, byte[], String, String, String)}.
     *
     * @param contractId the contract id
     * @param methodKey the method key
     * @param version the version
     * @param expectedShape the expected shape
     * @param bytes the bytes
     * @param owner the owner
     * @param methodName the method name
     * @param descriptor the descriptor
     * @return {@code true} if matches
     */
    public static boolean matches(
            final String contractId,
            final String methodKey,
            final String version,
            final List<String> expectedShape,
            final byte[] bytes,
            final String owner,
            final String methodName,
            final String descriptor) {
        if (expectedShape == null || bytes == null) {
            return false;
        }
        final BytecodeContractTable.MethodContract contract =
                BytecodeContractTable.load(contractId).method(methodKey, version);
        if (contract.matchVersioned(owner, methodName, descriptor) == null) {
            return false;
        }
        final List<String> observed = read(bytes, owner, methodName, descriptor);
        return expectedShape.equals(observed);
    }

    /**
     * Builds {@link ReviewedHostContract.MethodShapeSpec} entries from a versioned JSON bytecode contract.
     *
     * @param contractId the contract id
     * @param version the version
     * @return the method shape specs
     */
    public static List<ReviewedHostContract.MethodShapeSpec> methodShapeSpecs(
            final String contractId, final String version) {
        return methodShapeSpecs(BytecodeContractTable.load(contractId), version);
    }

    /**
     * Builds {@link ReviewedHostContract.MethodShapeSpec} entries from a parsed {@link BytecodeContractTable.BytecodeContract}.
     *
     * @param contract the contract
     * @param version the version
     * @return the method shape specs
     */
    public static List<ReviewedHostContract.MethodShapeSpec> methodShapeSpecs(
            final BytecodeContractTable.BytecodeContract contract, final String version) {
        Objects.requireNonNull(contract, "contract");
        final List<ReviewedHostContract.MethodShapeSpec> specs = new ArrayList<>();
        for (final BytecodeContractTable.MethodContract base :
                contract.methods().values()) {
            final BytecodeContractTable.MethodContract resolved = version == null ? base : base.forVersion(version);
            if (!resolved.hasExpectedShape()) {
                continue;
            }
            if (resolved.owner() == null
                    || BytecodeContractTable.WILDCARD.equals(resolved.owner())
                    || BytecodeContractTable.WILDCARD.equals(resolved.method())
                    || BytecodeContractTable.WILDCARD.equals(resolved.descriptor())) {
                throw new IllegalStateException("method contract '" + resolved.id()
                        + "' declares expectedShape without concrete owner/method/descriptor");
            }
            if (!resolved.expectedShape().isEmpty()) {
                specs.add(new ReviewedHostContract.MethodShapeSpec(
                        resolved.owner(), resolved.method(), resolved.descriptor(), resolved.expectedShape()));
            } else {
                specs.add(ReviewedHostContract.MethodShapeSpec.ofDigest(
                        resolved.owner(), resolved.method(), resolved.descriptor(), resolved.expectedShapeSha256()));
            }
        }
        return List.copyOf(specs);
    }

    /**
     * Returns whether {@code owner} declares at least one method matching {@code methodName} and {@code descriptor}.
     *
     * @param bytes classfile bytes to inspect
     * @param owner expected internal class name
     * @param methodName exact method name
     * @param descriptor exact JVM descriptor
     * @return {@code true} when the class declares the method signature
     */
    public static boolean declaresMethod(
            final byte[] bytes, final String owner, final String methodName, final String descriptor) {
        Objects.requireNonNull(bytes, "bytes");
        final ClassReader reader = HostClassWriters.newClassReader(bytes);
        if (!owner.equals(reader.getClassName())) {
            return false;
        }
        final boolean[] found = {false};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (methodName.equals(name) && descriptor.equals(desc)) {
                            found[0] = true;
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private static ClassShapes parseClass(final ClassReader reader, final String owner) {
        PARSE_COUNT.increment();
        if (!owner.equals(reader.getClassName())) {
            return ClassShapes.empty(owner);
        }
        final Set<MethodId> seen = new HashSet<>();
        final Map<MethodId, List<String>> shapes = new HashMap<>();
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodId methodId = new MethodId(name, desc);
                        if (!seen.add(methodId)) {
                            // Duplicate (name, descriptor) in the same classfile fails closed to null.
                            shapes.remove(methodId);
                            return null;
                        }
                        if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                            return null;
                        }
                        return new ShapeMethodVisitor(access, shape -> shapes.put(methodId, shape));
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return new ClassShapes(owner, Map.copyOf(shapes));
    }

    private static List<String> parseSingleMethod(
            final ClassReader reader, final String owner, final String methodName, final String descriptor) {
        SINGLE_METHOD_PARSE_COUNT.increment();
        if (!owner.equals(reader.getClassName())) {
            return null;
        }
        final int[] count = {0};
        final List<List<String>> results = new ArrayList<>(1);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (!methodName.equals(name) || !descriptor.equals(desc)) {
                            return null;
                        }
                        count[0]++;
                        if (count[0] > 1 || (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                            return null;
                        }
                        return new ShapeMethodVisitor(access, results::add);
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return count[0] == 1 && results.size() == 1 ? results.get(0) : null;
    }

    /**
     * Minimal, zero-ASM, fail-closed binary classfile method-table index used inside a
     * {@link DispatchChainScope} to identify which methods changed between the original classfile
     * and an intermediate rewritten classfile.
     */
    private static final class ClassfileMethodTable {
        private static final int CLASS_MAGIC = 0xCAFEBABE;
        private static final int CONSTANT_POOL_START = 10;

        private final String className;
        private final int cpCount;
        private final int cpEnd;
        private final int bsmCount;
        private final int bsmDataStart;
        private final int bsmDataEnd;
        private final Map<MethodId, MethodSlice> methods;

        private record MethodSlice(
                int accessFlags, boolean hasCode, int codeStart, int exTableEnd, boolean duplicate) {}

        private ClassfileMethodTable(
                final String className,
                final int cpCount,
                final int cpEnd,
                final int bsmCount,
                final int bsmDataStart,
                final int bsmDataEnd,
                final Map<MethodId, MethodSlice> methods) {
            this.className = className;
            this.cpCount = cpCount;
            this.cpEnd = cpEnd;
            this.bsmCount = bsmCount;
            this.bsmDataStart = bsmDataStart;
            this.bsmDataEnd = bsmDataEnd;
            this.methods = methods;
        }

        private static Set<MethodId> diffModifiedMethods(
                final byte[] originalBytes,
                final ClassfileMethodTable orig,
                final byte[] currentBytes,
                final ClassfileMethodTable curr) {
            if (orig == null || curr == null) {
                return null;
            }
            if (!orig.className.equals(curr.className)) {
                return null;
            }
            if (curr.cpCount < orig.cpCount || curr.cpEnd < orig.cpEnd) {
                return null;
            }
            if (!Arrays.equals(
                    originalBytes, CONSTANT_POOL_START, orig.cpEnd, currentBytes, CONSTANT_POOL_START, orig.cpEnd)) {
                return null;
            }
            if (orig.bsmCount > 0) {
                final int origBsmLen = orig.bsmDataEnd - orig.bsmDataStart;
                if (curr.bsmCount < orig.bsmCount
                        || curr.bsmDataEnd - curr.bsmDataStart < origBsmLen
                        || !Arrays.equals(
                                originalBytes,
                                orig.bsmDataStart,
                                orig.bsmDataEnd,
                                currentBytes,
                                curr.bsmDataStart,
                                curr.bsmDataStart + origBsmLen)) {
                    return null;
                }
            }
            final Set<MethodId> modified = new HashSet<>();
            for (final Map.Entry<MethodId, MethodSlice> entry : curr.methods.entrySet()) {
                final MethodId id = entry.getKey();
                final MethodSlice currSlice = entry.getValue();
                final MethodSlice origSlice = orig.methods.get(id);
                if (origSlice == null
                        || currSlice.duplicate
                        || origSlice.duplicate
                        || currSlice.accessFlags != origSlice.accessFlags
                        || currSlice.hasCode != origSlice.hasCode) {
                    modified.add(id);
                } else if (currSlice.hasCode
                        && !Arrays.equals(
                                originalBytes,
                                origSlice.codeStart,
                                origSlice.exTableEnd,
                                currentBytes,
                                currSlice.codeStart,
                                currSlice.exTableEnd)) {
                    modified.add(id);
                }
            }
            for (final MethodId id : orig.methods.keySet()) {
                if (!curr.methods.containsKey(id)) {
                    modified.add(id);
                }
            }
            return modified;
        }

        private static ClassfileMethodTable parse(final byte[] bytes) {
            if (bytes == null || bytes.length < CONSTANT_POOL_START) {
                return null;
            }
            if (readInt(bytes, 0) != CLASS_MAGIC) {
                return null;
            }
            final int cpCount = readU2(bytes, 8);
            if (cpCount < 1) {
                return null;
            }
            final int[] cpOffsets = new int[cpCount];
            final byte[] cpTags = new byte[cpCount];
            int pos = CONSTANT_POOL_START;
            for (int i = 1; i < cpCount; i++) {
                if (pos >= bytes.length) {
                    return null;
                }
                final int tag = bytes[pos] & 0xFF;
                cpTags[i] = (byte) tag;
                cpOffsets[i] = pos + 1;
                pos++;
                switch (tag) {
                    case 1 -> { // CONSTANT_Utf8
                        if (pos + 2 > bytes.length) return null;
                        final int len = readU2(bytes, pos);
                        pos += 2 + len;
                    }
                    case 3, 4, 9, 10, 11, 12, 17, 18 -> pos += 4;
                    case 5, 6 -> { // CONSTANT_Long, CONSTANT_Double occupy 2 slots
                        pos += 8;
                        i++;
                        if (i >= cpCount) return null;
                    }
                    case 7, 8, 16, 19, 20 -> pos += 2;
                    case 15 -> pos += 3;
                    default -> {
                        return null;
                    }
                }
                if (pos > bytes.length) {
                    return null;
                }
            }
            final int cpEnd = pos;
            if (pos + 8 > bytes.length) {
                return null;
            }
            final int thisClassIndex = readU2(bytes, pos + 2);
            final String className = readClassName(bytes, cpTags, cpOffsets, cpCount, thisClassIndex);
            if (className == null) {
                return null;
            }
            final int interfacesCount = readU2(bytes, pos + 6);
            pos += 8 + interfacesCount * 2;
            if (pos + 2 > bytes.length) {
                return null;
            }
            // Skip fields
            final int fieldsCount = readU2(bytes, pos);
            pos += 2;
            for (int i = 0; i < fieldsCount; i++) {
                if (pos + 8 > bytes.length) return null;
                final int attrCount = readU2(bytes, pos + 6);
                pos += 8;
                pos = skipAttributes(bytes, pos, attrCount);
                if (pos < 0) return null;
            }
            // Parse methods
            if (pos + 2 > bytes.length) {
                return null;
            }
            final int methodsCount = readU2(bytes, pos);
            pos += 2;
            final Map<MethodId, MethodSlice> methods = new HashMap<>(Math.max(4, methodsCount * 2));
            for (int i = 0; i < methodsCount; i++) {
                if (pos + 8 > bytes.length) return null;
                final int accessFlags = readU2(bytes, pos);
                final int nameIndex = readU2(bytes, pos + 2);
                final int descIndex = readU2(bytes, pos + 4);
                final int attrCount = readU2(bytes, pos + 6);
                pos += 8;
                final String name = readUtf8(bytes, cpTags, cpOffsets, cpCount, nameIndex);
                final String desc = readUtf8(bytes, cpTags, cpOffsets, cpCount, descIndex);
                if (name == null || desc == null) {
                    return null;
                }
                boolean hasCode = false;
                int codeStart = 0;
                int exTableEnd = 0;
                for (int a = 0; a < attrCount; a++) {
                    if (pos + 6 > bytes.length) return null;
                    final int attrNameIndex = readU2(bytes, pos);
                    final int attrLength = readInt(bytes, pos + 2);
                    pos += 6;
                    if (attrLength < 0 || pos + attrLength > bytes.length) return null;
                    if (!hasCode && utf8EqualsAscii(bytes, cpTags, cpOffsets, cpCount, attrNameIndex, "Code")) {
                        if (attrLength < 10) return null;
                        final int codeLength = readInt(bytes, pos + 4);
                        if (codeLength < 0 || 8 + codeLength + 2 > attrLength) return null;
                        final int exTableOffset = pos + 8 + codeLength;
                        final int exTableLength = readU2(bytes, exTableOffset);
                        final int exEnd = exTableOffset + 2 + exTableLength * 8;
                        if (exEnd > pos + attrLength) return null;
                        hasCode = true;
                        codeStart = pos + 8;
                        exTableEnd = exEnd;
                    }
                    pos += attrLength;
                }
                final MethodId id = new MethodId(name, desc);
                final MethodSlice existing = methods.get(id);
                if (existing != null) {
                    methods.put(id, new MethodSlice(accessFlags, hasCode, codeStart, exTableEnd, true));
                } else {
                    methods.put(id, new MethodSlice(accessFlags, hasCode, codeStart, exTableEnd, false));
                }
            }
            // Scan class attributes for BootstrapMethods
            if (pos + 2 > bytes.length) {
                return null;
            }
            final int classAttrCount = readU2(bytes, pos);
            pos += 2;
            int bsmCount = 0;
            int bsmDataStart = 0;
            int bsmDataEnd = 0;
            for (int a = 0; a < classAttrCount; a++) {
                if (pos + 6 > bytes.length) return null;
                final int attrNameIndex = readU2(bytes, pos);
                final int attrLength = readInt(bytes, pos + 2);
                pos += 6;
                if (attrLength < 0 || pos + attrLength > bytes.length) return null;
                if (utf8EqualsAscii(bytes, cpTags, cpOffsets, cpCount, attrNameIndex, "BootstrapMethods")) {
                    if (attrLength < 2) return null;
                    bsmCount = readU2(bytes, pos);
                    bsmDataStart = pos + 2;
                    bsmDataEnd = pos + attrLength;
                }
                pos += attrLength;
            }
            return new ClassfileMethodTable(className, cpCount, cpEnd, bsmCount, bsmDataStart, bsmDataEnd, methods);
        }

        private static int skipAttributes(final byte[] bytes, int pos, final int count) {
            for (int i = 0; i < count; i++) {
                if (pos + 6 > bytes.length) return -1;
                final int len = readInt(bytes, pos + 2);
                pos += 6;
                if (len < 0 || pos + len > bytes.length) return -1;
                pos += len;
            }
            return pos;
        }

        private static String readClassName(
                final byte[] bytes,
                final byte[] cpTags,
                final int[] cpOffsets,
                final int cpCount,
                final int classIndex) {
            if (classIndex <= 0 || classIndex >= cpCount || cpTags[classIndex] != 7) {
                return null;
            }
            final int nameIndex = readU2(bytes, cpOffsets[classIndex]);
            return readUtf8(bytes, cpTags, cpOffsets, cpCount, nameIndex);
        }

        private static boolean utf8EqualsAscii(
                final byte[] bytes,
                final byte[] cpTags,
                final int[] cpOffsets,
                final int cpCount,
                final int index,
                final String ascii) {
            if (index <= 0 || index >= cpCount || cpTags[index] != 1) {
                return false;
            }
            final int off = cpOffsets[index];
            final int len = readU2(bytes, off);
            if (len != ascii.length()) {
                return false;
            }
            final int dataOff = off + 2;
            for (int i = 0; i < len; i++) {
                if ((bytes[dataOff + i] & 0xFF) != ascii.charAt(i)) {
                    return false;
                }
            }
            return true;
        }

        private static String readUtf8(
                final byte[] bytes, final byte[] cpTags, final int[] cpOffsets, final int cpCount, final int index) {
            if (index <= 0 || index >= cpCount || cpTags[index] != 1) {
                return null;
            }
            final int off = cpOffsets[index];
            final int len = readU2(bytes, off);
            final int dataOff = off + 2;
            for (int i = 0; i < len; i++) {
                if (bytes[dataOff + i] < 0) {
                    try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes, off, 2 + len))) {
                        return in.readUTF();
                    } catch (IOException ignored) {
                        return null;
                    }
                }
            }
            return new String(bytes, dataOff, len, StandardCharsets.ISO_8859_1);
        }

        private static int readU2(final byte[] bytes, final int offset) {
            return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
        }

        private static int readInt(final byte[] bytes, final int offset) {
            return ((bytes[offset] & 0xFF) << 24)
                    | ((bytes[offset + 1] & 0xFF) << 16)
                    | ((bytes[offset + 2] & 0xFF) << 8)
                    | (bytes[offset + 3] & 0xFF);
        }
    }

    private static final class ShapeMethodVisitor extends MethodVisitor {

        private final int access;
        private final Consumer<List<String>> sink;
        private final List<String> ops = new ArrayList<>();
        private final IdentityHashMap<Label, Integer> positions = new IdentityHashMap<>();
        private final List<Jump> jumps = new ArrayList<>();
        private final List<Switch> switches = new ArrayList<>();
        private final List<Handler> handlers = new ArrayList<>();

        private ShapeMethodVisitor(final int access, final Consumer<List<String>> sink) {
            super(Opcodes.ASM9);
            this.access = access;
            this.sink = sink;
        }

        @Override
        public void visitLabel(final Label label) {
            positions.put(label, ops.size());
        }

        @Override
        public void visitInsn(final int op) {
            ops.add("op:" + op);
        }

        @Override
        public void visitIntInsn(final int op, final int operand) {
            ops.add("int:" + op + ":" + operand);
        }

        @Override
        public void visitVarInsn(final int op, final int variable) {
            ops.add("var:" + op + ":" + variable);
        }

        @Override
        public void visitTypeInsn(final int op, final String type) {
            ops.add("type:" + op + ":" + encode(type));
        }

        @Override
        public void visitFieldInsn(final int op, final String type, final String field, final String desc) {
            ops.add("field:" + op + ":" + encode(type) + ":" + encode(field) + ":" + encode(desc));
        }

        @Override
        public void visitMethodInsn(
                final int op, final String type, final String method, final String desc, final boolean itf) {
            ops.add(call(op, type, method, desc, itf));
        }

        @Override
        public void visitLdcInsn(final Object value) {
            ops.add("ldc:" + encode(constant(value)));
        }

        @Override
        public void visitIincInsn(final int variable, final int increment) {
            ops.add("inc:" + variable + ":" + increment);
        }

        @Override
        public void visitJumpInsn(final int op, final Label label) {
            jumps.add(new Jump(ops.size(), op, label));
            ops.add("jump");
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label fallback, final Label... targets) {
            final int[] keys = new int[targets.length];
            for (int i = 0; i < keys.length; i++) {
                keys[i] = min + i;
            }
            switches.add(new Switch(ops.size(), "table:" + min + ":" + max, keys, fallback, targets.clone()));
            ops.add("switch");
        }

        @Override
        public void visitLookupSwitchInsn(final Label fallback, final int[] keys, final Label[] targets) {
            switches.add(new Switch(ops.size(), "lookup", keys.clone(), fallback, targets.clone()));
            ops.add("switch");
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String desc, final Handle bootstrap, final Object... args) {
            ops.add("dynamic:" + encode(name) + ":" + encode(desc) + ":" + encode(constant(bootstrap)) + ":"
                    + constants(args));
        }

        @Override
        public void visitMultiANewArrayInsn(final String desc, final int dimensions) {
            ops.add("multiarray:" + encode(desc) + ":" + dimensions);
        }

        @Override
        public void visitTryCatchBlock(final Label start, final Label end, final Label target, final String type) {
            handlers.add(new Handler(start, end, target, type));
        }

        private int at(final Label label) {
            final Integer value = positions.get(label);
            if (value == null) {
                throw new IllegalArgumentException("unresolved native method label");
            }
            return value;
        }

        @Override
        public void visitEnd() {
            for (final Jump jump : jumps) {
                ops.set(jump.index(), "jump:" + jump.opcode() + ":" + at(jump.target()));
            }
            for (final Switch branch : switches) {
                final String targets = Arrays.stream(branch.targets())
                        .map(label -> Integer.toString(at(label)))
                        .collect(Collectors.joining(","));
                ops.set(
                        branch.index(),
                        "switch:" + branch.kind() + ":" + Arrays.toString(branch.keys()) + ":" + at(branch.fallback())
                                + ":" + targets);
            }
            final List<String> result = new ArrayList<>();
            result.add("access:" + access);
            result.addAll(ops);
            for (final Handler handler : handlers) {
                result.add("handler:" + at(handler.start()) + ":" + at(handler.end()) + ":" + at(handler.target()) + ":"
                        + encode(handler.type()));
            }
            sink.accept(List.copyOf(result));
        }
    }

    /**
     * Tests whether the reviewed body invokes a specific class method without virtual dispatch.
     *
     * @param shape the shape
     * @param owner the owner
     * @param name the name
     * @param descriptor the descriptor
     * @return {@code true} if invokes special succeeds
     */
    public static boolean invokesSpecial(List<String> shape, String owner, String name, String descriptor) {
        return shape.contains(call(Opcodes.INVOKESPECIAL, owner, name, descriptor, false));
    }

    private static String call(int op, String type, String method, String desc, boolean itf) {
        return "call:" + op + ":" + encode(type) + ":" + encode(method) + ":" + encode(desc) + ":" + itf;
    }

    private static String encode(String text) {
        return text == null ? "~" : Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String constants(Object[] values) {
        return Arrays.stream(values).map(value -> encode(constant(value))).collect(Collectors.joining(","));
    }

    private static String constant(Object value) {
        if (value instanceof String text) return "string:" + encode(text);
        if (value instanceof Float number) return "float:" + Integer.toHexString(Float.floatToRawIntBits(number));
        if (value instanceof Double number) return "double:" + Long.toHexString(Double.doubleToRawLongBits(number));
        if (value instanceof Integer || value instanceof Long)
            return value.getClass().getName() + ":" + value;
        if (value instanceof Type type) return "type:" + encode(type.getDescriptor());
        if (value instanceof Handle handle)
            return "handle:" + handle.getTag() + ":" + encode(handle.getOwner()) + ":" + encode(handle.getName()) + ":"
                    + encode(handle.getDesc()) + ":" + handle.isInterface();
        if (value instanceof ConstantDynamic dynamic) {
            Object[] args = new Object[dynamic.getBootstrapMethodArgumentCount()];
            for (int i = 0; i < args.length; i++) args[i] = dynamic.getBootstrapMethodArgument(i);
            return "constantDynamic:" + encode(dynamic.getName()) + ":" + encode(dynamic.getDescriptor()) + ":"
                    + encode(constant(dynamic.getBootstrapMethod())) + ":" + constants(args);
        }
        throw new IllegalArgumentException("unsupported native classfile constant");
    }

    private record Jump(int index, int opcode, Label target) {}

    private record Switch(int index, String kind, int[] keys, Label fallback, Label[] targets) {}

    private record Handler(Label start, Label end, Label target, String type) {}
}
