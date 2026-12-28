package dev.turboism.adapter.cubism.optimization;

import dev.turboism.mapping.verification.BytecodeContractTable;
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

    private static final LongAdder FINGERPRINT_COUNT = new LongAdder();

    /** Identity of one class inspection: byte length, 64-bit fingerprint, and expected owner. */
    private record ClassKey(int byteLength, long fastDigest64, String owner) {}

    /** Identity of one method within a parsed classfile. */
    private record MethodId(String name, String descriptor) {}

    /**
     * Lightweight, immutable read-only view of all qualifying method shapes in a single classfile.
     *
     * <p>Callers holding a classfile {@code byte[]} can inspect it once via
     * {@link ReviewedMethodShape#inspectClass(byte[], String)} and query multiple methods without
     * recomputing the byte fingerprint or re-entering the class cache.</p>
     */
    public static final class ClassShapes {

        private final String owner;
        private final Map<MethodId, List<String>> shapes;

        private ClassShapes(final String owner, final Map<MethodId, List<String>> shapes) {
            this.owner = owner;
            this.shapes = shapes;
        }

        private static ClassShapes empty(final String owner) {
            return new ClassShapes(owner, Map.of());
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
            if (methodName == null || descriptor == null || shapes.isEmpty()) {
                return null;
            }
            return shapes.get(new MethodId(methodName, descriptor));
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
