package dev.turboism.adapter.cubism.optimization;

import dev.turboism.mapping.verification.BytecodeContractTable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    /** Session cache bound; one host launch reads a fixed set of reviewed methods. */
    private static final int MAX_CACHED_SHAPES = 512;

    private static final int INITIAL_CACHE_CAPACITY = 64;
    private static final float CACHE_LOAD_FACTOR = 0.75f;

    /** Scoped opt-in for synthetic ASM unit tests that supply toy reference classes without host JARs. */
    private static final InheritableThreadLocal<Integer> SYNTHETIC_REFERENCE_DEPTH = new InheritableThreadLocal<>() {
        @Override
        protected Integer initialValue() {
            return 0;
        }
    };

    /**
     * Shapes already read in this process, keyed by class bytes fingerprint and method identity,
     * so a repeated read of the same definition skips the ASM parse.
     */
    private static final Map<ShapeKey, List<String>> SHAPES =
            new LinkedHashMap<>(INITIAL_CACHE_CAPACITY, CACHE_LOAD_FACTOR, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<ShapeKey, List<String>> eldest) {
                    return size() > MAX_CACHED_SHAPES;
                }
            };

    /** Identity of one read: class byte length, 64-bit fingerprint, and exact target method. */
    private record ShapeKey(int byteLength, long fastDigest64, String owner, String methodName, String descriptor) {}

    private ReviewedMethodShape() {}

    /**
     * Returns immutable semantic instructions, or null for absent/duplicate/abstract/native methods.
     *
     * <p>The result is cached for the class bytes digest and method identity, so repeated reads on
     * the same definition skip the ASM parse. Identical bytes always produce identical shapes.</p>
     *
     * @param bytes classfile bytes to read
     * @param owner internal name of the class the caller expects these bytes to define
     * @param methodName method name to select
     * @param descriptor JVM descriptor of the selected method
     * @return the immutable semantic instructions, or {@code null} when the method does not qualify
     */
    public static List<String> read(byte[] bytes, String owner, String methodName, String descriptor) {
        Objects.requireNonNull(bytes, "bytes");
        final ShapeKey key =
                new ShapeKey(bytes.length, HashMix64.fingerprintBytes(bytes), owner, methodName, descriptor);
        synchronized (SHAPES) {
            if (SHAPES.containsKey(key)) {
                return SHAPES.get(key);
            }
        }
        final List<String> shape = parse(HostClassWriters.newClassReader(bytes), owner, methodName, descriptor);
        synchronized (SHAPES) {
            SHAPES.put(key, shape);
        }
        return shape;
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
            return matched.hasExpectedShape() ? matched.expectedShape() : null;
        }
        final List<String> referenceShape = read(reference, owner, methodName, descriptor);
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
     */
    public static List<ReviewedHostContract.MethodShapeSpec> methodShapeSpecs(
            final String contractId, final String version) {
        return methodShapeSpecs(BytecodeContractTable.load(contractId), version);
    }

    /**
     * Builds {@link ReviewedHostContract.MethodShapeSpec} entries from a parsed {@link BytecodeContractTable.BytecodeContract}.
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
            specs.add(new ReviewedHostContract.MethodShapeSpec(
                    resolved.owner(), resolved.method(), resolved.descriptor(), resolved.expectedShape()));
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

    private static List<String> parse(ClassReader reader, String owner, String methodName, String descriptor) {
        if (!owner.equals(reader.getClassName())) return null;
        List<List<String>> results = new ArrayList<>();
        int[] count = {0};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            int access, String name, String desc, String signature, String[] exceptions) {
                        if (!methodName.equals(name) || !descriptor.equals(desc)) return null;
                        count[0]++;
                        if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) return null;
                        return new MethodVisitor(Opcodes.ASM9) {
                            final List<String> ops = new ArrayList<>();
                            final IdentityHashMap<Label, Integer> positions = new IdentityHashMap<>();
                            final List<Jump> jumps = new ArrayList<>();
                            final List<Switch> switches = new ArrayList<>();
                            final List<Handler> handlers = new ArrayList<>();

                            @Override
                            public void visitLabel(Label label) {
                                positions.put(label, ops.size());
                            }

                            @Override
                            public void visitInsn(int op) {
                                ops.add("op:" + op);
                            }

                            @Override
                            public void visitIntInsn(int op, int operand) {
                                ops.add("int:" + op + ":" + operand);
                            }

                            @Override
                            public void visitVarInsn(int op, int variable) {
                                ops.add("var:" + op + ":" + variable);
                            }

                            @Override
                            public void visitTypeInsn(int op, String type) {
                                ops.add("type:" + op + ":" + encode(type));
                            }

                            @Override
                            public void visitFieldInsn(int op, String type, String field, String desc) {
                                ops.add("field:" + op + ":" + encode(type) + ":" + encode(field) + ":" + encode(desc));
                            }

                            @Override
                            public void visitMethodInsn(int op, String type, String method, String desc, boolean itf) {
                                ops.add(call(op, type, method, desc, itf));
                            }

                            @Override
                            public void visitLdcInsn(Object value) {
                                ops.add("ldc:" + encode(constant(value)));
                            }

                            @Override
                            public void visitIincInsn(int variable, int increment) {
                                ops.add("inc:" + variable + ":" + increment);
                            }

                            @Override
                            public void visitJumpInsn(int op, Label label) {
                                jumps.add(new Jump(ops.size(), op, label));
                                ops.add("jump");
                            }

                            @Override
                            public void visitTableSwitchInsn(int min, int max, Label fallback, Label... targets) {
                                int[] keys = new int[targets.length];
                                for (int i = 0; i < keys.length; i++) keys[i] = min + i;
                                switches.add(new Switch(
                                        ops.size(), "table:" + min + ":" + max, keys, fallback, targets.clone()));
                                ops.add("switch");
                            }

                            @Override
                            public void visitLookupSwitchInsn(Label fallback, int[] keys, Label[] targets) {
                                switches.add(new Switch(ops.size(), "lookup", keys.clone(), fallback, targets.clone()));
                                ops.add("switch");
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    String name, String desc, Handle bootstrap, Object... args) {
                                ops.add("dynamic:" + encode(name) + ":" + encode(desc) + ":"
                                        + encode(constant(bootstrap)) + ":" + constants(args));
                            }

                            @Override
                            public void visitMultiANewArrayInsn(String desc, int dimensions) {
                                ops.add("multiarray:" + encode(desc) + ":" + dimensions);
                            }

                            @Override
                            public void visitTryCatchBlock(Label start, Label end, Label target, String type) {
                                handlers.add(new Handler(start, end, target, type));
                            }

                            int at(Label label) {
                                Integer value = positions.get(label);
                                if (value == null) throw new IllegalArgumentException("unresolved native method label");
                                return value;
                            }

                            @Override
                            public void visitEnd() {
                                for (Jump jump : jumps)
                                    ops.set(jump.index(), "jump:" + jump.opcode() + ":" + at(jump.target()));
                                for (Switch branch : switches) {
                                    String targets = Arrays.stream(branch.targets())
                                            .map(label -> Integer.toString(at(label)))
                                            .collect(Collectors.joining(","));
                                    ops.set(
                                            branch.index(),
                                            "switch:" + branch.kind() + ":" + Arrays.toString(branch.keys()) + ":"
                                                    + at(branch.fallback()) + ":" + targets);
                                }
                                List<String> result = new ArrayList<>();
                                result.add("access:" + access);
                                result.addAll(ops);
                                for (Handler handler : handlers)
                                    result.add("handler:" + at(handler.start()) + ":" + at(handler.end()) + ":"
                                            + at(handler.target()) + ":" + encode(handler.type()));
                                results.add(List.copyOf(result));
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return count[0] == 1 && results.size() == 1 ? results.get(0) : null;
    }

    /** Tests whether the reviewed body invokes a specific class method without virtual dispatch. */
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
