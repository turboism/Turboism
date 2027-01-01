package dev.turboism.adapter.cubism.optimization.interpolation;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import org.objectweb.asm.*;

/** First-definition-only hook. Hash admission does not resolve any host class. */
public final class MeshInterpolationTransformer implements TargetedClassFileTransformer {

    static final String CONTRACT_ID = "mesh-interpolation";
    /** Owner. */
    public static final String OWNER = NativeMeshInterpolationBridge.EXTENSION.replace('.', '/');

    private static final java.util.Map<String, java.util.List<String>> REVIEWED_CLASSES =
            dev.turboism.adapter.cubism.weaving.TargetClassTable.load("mesh-interpolation");

    static final String METHOD = "updateInterpolatedForms_common";
    static final String DESC =
            "(Ljava/util/List;Ljava/util/List;Ljava/util/List;Lcom/live2d/cubism/doc/model/interpolator/extendedInterpolation/ExtendedInterpolationType;F)V";
    private final Consumer<String> diagnostic;
    private volatile boolean patched;
    private volatile boolean serializerPatched;
    private volatile boolean propertyPatched;
    private final boolean projectSerializedCache;
    private final boolean optimizeInterpolation;
    private final Set<String> targetInternalNames;

    /**
     * Creates a new {@code MeshInterpolationTransformer} instance.
     *
     * @param diagnostic the diagnostic
     */
    public MeshInterpolationTransformer(Consumer<String> diagnostic) {
        this(diagnostic, false);
    }

    /**
     * Creates a new {@code MeshInterpolationTransformer} instance.
     *
     * @param diagnostic the diagnostic
     * @param projectSerializedCache whether project serialized cache is enabled
     */
    public MeshInterpolationTransformer(Consumer<String> diagnostic, boolean projectSerializedCache) {
        this(diagnostic, projectSerializedCache, true);
    }

    /**
     * Creates a new {@code MeshInterpolationTransformer} instance.
     *
     * @param diagnostic the diagnostic
     * @param projectSerializedCache whether project serialized cache is enabled
     * @param optimizeInterpolation whether optimize interpolation is enabled
     */
    public MeshInterpolationTransformer(
            Consumer<String> diagnostic, boolean projectSerializedCache, boolean optimizeInterpolation) {
        this.diagnostic = java.util.Objects.requireNonNull(diagnostic);
        this.projectSerializedCache = projectSerializedCache;
        this.optimizeInterpolation = optimizeInterpolation;
        final Set<String> targets = new LinkedHashSet<>();
        if (optimizeInterpolation) {
            targets.add(OWNER);
        }
        if (projectSerializedCache) {
            targets.add(DerivedCacheSerializationPatch.OWNER);
            targets.add(DerivedCacheSerializationPatch.PROPERTY_OWNER);
        }
        this.targetInternalNames = Set.copyOf(targets);
    }

    @Override
    public Set<String> targetInternalNames() {
        return targetInternalNames;
    }
    /**
     * @return {@code true} when the pinned interpolation extension was transformed
     */
    public boolean patched() {
        return patched;
    }
    /**
     * @return {@code true} when the admitted serializer and property reads were transformed
     */
    public boolean serializationPatched() {
        return projectSerializedCache && serializerPatched && propertyPatched;
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> prior, ProtectionDomain domain, byte[] bytes) {
        boolean serializer = projectSerializedCache && DerivedCacheSerializationPatch.OWNER.equals(name);
        boolean property = projectSerializedCache && DerivedCacheSerializationPatch.PROPERTY_OWNER.equals(name);
        if (!(optimizeInterpolation && OWNER.equals(name)) && !serializer && !property) return null;
        if (prior != null || bytes == null || domain == null || domain.getCodeSource() == null) {
            report("DECLINED_DEFINITION");
            return null;
        }
        try {
            Path artifact = Path.of(domain.getCodeSource().getLocation().toURI());
            dev.turboism.mapping.verification.contract.HostArtifactDigest hostDigest =
                    NativeMeshInterpolationBridge.hostArtifactDigest(artifact);
            var cubismVersion = ReviewedHostArtifacts.cubismVersionOf(hostDigest);
            if (cubismVersion.isEmpty()) {
                report("DECLINED_ARTIFACT_HASH");
                return null;
            }
            String version = cubismVersion.get();
            if (!serializer && !property) {
                var targets = REVIEWED_CLASSES.get(version);
                if (targets == null || !targets.contains(OWNER)) {
                    report("DECLINED_TARGET_CLASS");
                    return null;
                }
            }
            String artifactTag = version.replace(".", "");
            byte[] result = serializer
                    ? DerivedCacheSerializationPatch.serializer(bytes)
                    : property ? DerivedCacheSerializationPatch.property(bytes) : patch(bytes);
            if (serializer) serializerPatched = true;
            else if (property) propertyPatched = true;
            else patched = true;
            if (serializationPatched()) DerivedCacheSerializationBridge.ready(true);
            report(
                    serializer
                            ? "SERIALIZER_SCOPED_" + artifactTag
                            : property ? "SERIALIZER_FIELD_READ_SCOPED_" + artifactTag : "PATCHED_" + artifactTag);
            return result;
        } catch (Exception | LinkageError rejected) {
            report("DECLINED_SHAPE_OR_SOURCE");
            return null;
        }
    }

    /**
     * Returns the reviewed method shape produced when {@link #patch} transforms {@code reference}.
     *
     * @param reference the reference
     * @return the composed shape
     */
    public static java.util.List<String> composedShape(byte[] reference) {
        return dev.turboism.adapter.cubism.weaving.ReviewedMethodShape.resolveExpected(
                CONTRACT_ID,
                "updateInterpolatedFormsCommon",
                patch(java.util.Objects.requireNonNull(reference, "reference")),
                OWNER,
                METHOD,
                DESC);
    }

    static byte[] patch(byte[] bytes) {
        final BytecodeContractTable.MethodContract methodContract =
                BytecodeContractTable.load(CONTRACT_ID).method("updateInterpolatedFormsCommon");
        final int typeSlot = methodContract.hostSlot("type");
        final int weightSlot = methodContract.hostSlot("weight");
        ClassReader reader = AdapterBytecode.newClassReader(StructureLookupPatch.patch(bytes));
        if (!reader.getClassName().equals(OWNER)) throw new IllegalArgumentException("owner");
        ClassWriter writer = AdapterBytecode.newMaxsWriter(reader);
        int[] matches = {0}, inspections = {0};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            int access, String name, String descriptor, String signature, String[] exceptions) {
                        MethodVisitor delegate = super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (name.equals("updateInterpolatedForms_exe") && descriptor.equals("(Z)Z")) {
                            return new MethodVisitor(Opcodes.ASM9, delegate) {
                                @Override
                                public void visitMethodInsn(
                                        int op, String owner, String method, String desc, boolean itf) {
                                    if (op == Opcodes.INVOKEVIRTUAL
                                            && owner.equals(OWNER)
                                            && method.equals("getAllExtendedKeyforms")
                                            && desc.equals("()Ljava/util/List;")) {
                                        inspections[0]++;
                                        // [extension] -> [normal, morph] -> [first nonempty bank].
                                        // The next native firstOrNull sees exactly the same form.
                                        visitInsn(Opcodes.DUP);
                                        super.visitMethodInsn(
                                                op,
                                                owner,
                                                "getNormalExtendedKeyforms",
                                                "()Lcom/live2d/type/CArrayList;",
                                                false);
                                        visitInsn(Opcodes.SWAP);
                                        super.visitMethodInsn(
                                                op,
                                                owner,
                                                "getMorphTargetExtendedKeyforms",
                                                "()Lcom/live2d/type/CArrayList;",
                                                false);
                                        super.visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                "dev/turboism/adapter/cubism/optimization/interpolation/NativeMeshInterpolationBridge",
                                                "firstInspectionBank",
                                                "(Ljava/util/List;Ljava/util/List;)Ljava/util/List;",
                                                false);
                                        return;
                                    }
                                    super.visitMethodInsn(op, owner, method, desc, itf);
                                }
                            };
                        }
                        if (!name.equals(METHOD) || !descriptor.equals(DESC)) return delegate;
                        if ((access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0)
                            throw new IllegalArgumentException("method access");
                        matches[0]++;
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                for (int slot = 0; slot <= typeSlot; slot++) visitVarInsn(Opcodes.ALOAD, slot);
                                visitVarInsn(Opcodes.FLOAD, weightSlot);
                                visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        "dev/turboism/adapter/cubism/optimization/interpolation/NativeMeshInterpolationBridge",
                                        "tryUpdate",
                                        "(Ljava/lang/Object;Ljava/util/List;Ljava/util/List;Ljava/util/List;Ljava/lang/Object;F)Z",
                                        false);
                                Label official = new Label();
                                visitJumpInsn(Opcodes.IFEQ, official);
                                visitInsn(Opcodes.RETURN);
                                visitLabel(official);
                                visitFrame(Opcodes.F_SAME, 0, null, 0, null);
                            }
                        };
                    }
                },
                0);
        if (matches[0] != 1) throw new IllegalArgumentException("method cardinality " + matches[0]);
        if (inspections[0] != 1) throw new IllegalArgumentException("first inspection cardinality " + inspections[0]);
        return writer.toByteArray();
    }

    private void report(String code) {
        FatalErrors.reportSafely(diagnostic, "MESH_INTERPOLATION_" + code);
    }
}
