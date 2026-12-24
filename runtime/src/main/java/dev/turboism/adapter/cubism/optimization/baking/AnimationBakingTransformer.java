package dev.turboism.adapter.cubism.optimization.baking;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.ModuleClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Fail-closed ASM transformer for Cubism animation baking acceleration.
 *
 * <p>Enforces loader, {@link HostCodeSource}, and exact {@link ReviewedMethodShape} equality
 * against attested reference bytes (or attested upstream composed shapes) before rewriting the
 * verified session-entry, repaint-suppression, and form-animation invalidation sites.</p>
 *
 * <p>All rewritten host code communicates exclusively through JDK functional interfaces published
 * in {@link System#getProperties()} via {@link SlotBridgeEmitter}, so woven host classes never
 * depend on Turboism classes.</p>
 */
public final class AnimationBakingTransformer implements ModuleClassFileTransformer {
    /** Transformation outcome recorded for diagnostics and verification tests. */
    public enum Outcome {
        /** No target class has been transformed yet. */
        NONE,
        /** At least one reviewed target class was transformed cleanly. */
        PATCHED,
        /** A target class did not match the expected reviewed bytecode shape and was left untouched. */
        SHAPE_REJECTED,
        /** A target class came from an unreviewed loader or code source and was left untouched. */
        SOURCE_REJECTED
    }

    private static final String CONTRACT_ID = "animation-baking";

    static {
        BytecodeContractTable.load(CONTRACT_ID);
    }

    private static final String THROWABLE_OWNER = "java/lang/Throwable";
    private static final String CONSUMER_OWNER = "java/util/function/Consumer";
    private static final String CONSUMER_ACCEPT = "accept";
    private static final String CONSUMER_ACCEPT_DESC = "(Ljava/lang/Object;)V";
    private static final String BOOLEAN_SUPPLIER_OWNER = "java/util/function/BooleanSupplier";
    private static final String GET_AS_BOOLEAN = "getAsBoolean";
    private static final String GET_AS_BOOLEAN_DESC = "()Z";
    private static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";
    private static final String INVOKE_EXACT = "invokeExact";
    private static final String LOOKUP_MH_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String CACHE_MH_DESC = "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String DIRTY_FLOAT_MH_DESC = "(Ljava/lang/Object;[FJZ)[I";
    private static final String LIST_OWNER = "java/util/List";
    private static final String LIST_SIZE = "size";
    private static final String LIST_SIZE_DESC = "()I";
    private static final String LIST_GET = "get";
    private static final String LIST_GET_DESC = "(I)Ljava/lang/Object;";

    private final ClassLoader permittedLoader;
    private final Path permittedArtifact;
    private final AnimationBakingTarget target;
    private final Map<String, byte[]> references;
    private final Set<String> targetOwners;
    private final Set<String> bakePhysicsMethods;
    private final Set<String> bakeMotionSyncMethods;
    private final String viewportDisplayMethod;
    private final Map<MethodKey, List<String>> composedShapes;
    private final int expectedTotalSites;

    private final AtomicReference<Outcome> outcome = new AtomicReference<>(Outcome.NONE);
    private final AtomicReference<String> diagnostic = new AtomicReference<>("");
    private final AtomicReference<String> failure = new AtomicReference<>(null);
    private final Map<String, Integer> ownerMatches = new LinkedHashMap<>();
    private final AtomicInteger transformedClasses = new AtomicInteger(0);
    private final AtomicInteger transformedSites = new AtomicInteger(0);

    /**
     * Constructs a reference-validated transformer bound to one reviewed host artifact.
     *
     * @param loader permitted host class loader
     * @param artifact normalized path to the admitted host JAR
     * @param references unmodified reference bytecode keyed by internal class name
     * @param target resolved animation baking target metadata
     */
    public AnimationBakingTransformer(
            final ClassLoader loader,
            final Path artifact,
            final Map<String, byte[]> references,
            final AnimationBakingTarget target) {
        this(loader, artifact, references, target, Map.of());
    }

    /**
     * Constructs a reference-validated transformer bound to one reviewed host artifact with
     * optional upstream composed method shapes.
     *
     * @param loader permitted host class loader
     * @param artifact normalized path to the admitted host JAR
     * @param references unmodified reference bytecode keyed by internal class name
     * @param target resolved animation baking target metadata
     * @param composedShapes optional attested upstream composed method shapes keyed by method
     */
    public AnimationBakingTransformer(
            final ClassLoader loader,
            final Path artifact,
            final Map<String, byte[]> references,
            final AnimationBakingTarget target,
            final Map<MethodKey, List<String>> composedShapes) {
        this.permittedLoader = Objects.requireNonNull(loader, "loader");
        this.permittedArtifact =
                Objects.requireNonNull(artifact, "artifact").toAbsolutePath().normalize();
        this.references = Map.copyOf(Objects.requireNonNull(references, "references"));
        this.target = Objects.requireNonNull(target, "target");
        this.targetOwners = Set.copyOf(target.rewrittenOwners());
        this.bakePhysicsMethods = Set.of(target.bakePhysicsMethod());
        this.bakeMotionSyncMethods = Set.of(target.bakeMotionSyncMethod());
        this.viewportDisplayMethod = target.viewportDisplayMethod();
        this.composedShapes = Map.copyOf(Objects.requireNonNull(composedShapes, "composedShapes"));
        int expectedSites = 0;
        for (final String owner : target.rewrittenOwners()) {
            ownerMatches.put(owner, 0);
            final byte[] referenceBytes = this.references.get(owner);
            if (referenceBytes != null) {
                expectedSites += expectedMethodsFor(owner, referenceBytes).size();
            }
        }
        this.expectedTotalSites = expectedSites;
    }

    /** Latest observed transformation outcome. */
    public Outcome outcome() {
        return outcome.get();
    }

    /** Diagnostic detail from the latest transformation event, or empty string. */
    public String diagnostic() {
        return diagnostic.get();
    }

    /** Returns the first failure reason recorded by this transformer, or {@code null}. */
    public String failure() {
        return failure.get();
    }

    /**
     * Returns verified rewrite matches for one target class internal name.
     *
     * @param owner internal class name
     * @return match count recorded for {@code owner}
     */
    public int matchesFor(final String owner) {
        synchronized (ownerMatches) {
            return ownerMatches.getOrDefault(owner, 0);
        }
    }

    /** Returns expected total rewritten method sites derived from attested reference bytes. */
    public int expectedTotalSites() {
        return expectedTotalSites;
    }

    /**
     * Reports whether attested reference bytecode for {@code owner} defines rewrite-eligible methods.
     *
     * @param owner internal class name
     * @return {@code true} when {@code owner} requires weaving under the bound reference contract
     */
    public boolean expectsRewriteFor(final String owner) {
        return expectedMatchesFor(owner) > 0;
    }

    /**
     * Returns the exact number of rewrite-eligible method sites attested for {@code owner}.
     *
     * @param owner internal class name
     * @return expected matched-site count for {@code owner}
     */
    public int expectedMatchesFor(final String owner) {
        final byte[] referenceBytes = references.get(owner);
        return referenceBytes == null
                ? 0
                : expectedMethodsFor(owner, referenceBytes).size();
    }

    /** Number of classes successfully transformed. */
    public int transformedClasses() {
        return transformedClasses.get();
    }

    /** Number of individual method sites successfully rewritten. */
    public int transformedSites() {
        return transformedSites.get();
    }

    /** Resolved version-specific target. */
    public AnimationBakingTarget target() {
        return target;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (className == null || classfileBuffer == null || !targetOwners.contains(className)) {
            return null;
        }
        try {
            if (permittedLoader != null && loader != permittedLoader) {
                record(Outcome.SOURCE_REJECTED, className + " loader mismatch");
                return null;
            }
            if (permittedArtifact != null && !HostCodeSource.matchesArtifact(protectionDomain, permittedArtifact)) {
                record(Outcome.SOURCE_REJECTED, className + " code source mismatch");
                return null;
            }
            if (!matchesReviewedContract(className, classfileBuffer)) {
                record(Outcome.SHAPE_REJECTED, className + " reviewed shape mismatch");
                return null;
            }
            if (alreadyWoven(classfileBuffer)) {
                record(Outcome.SHAPE_REJECTED, className + " already woven");
                return null;
            }
            final RewriteResult rewritten = rewriteClass(className, classfileBuffer, loader);
            if (rewritten.sites() == 0) {
                record(Outcome.SHAPE_REJECTED, className + " no eligible target methods");
                return null;
            }
            synchronized (ownerMatches) {
                ownerMatches.merge(className, 1, Integer::sum);
            }
            transformedClasses.incrementAndGet();
            transformedSites.addAndGet(rewritten.sites());
            record(Outcome.PATCHED, className + " sites=" + rewritten.sites());
            return rewritten.bytes();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            record(Outcome.SHAPE_REJECTED, className + " " + failure.getClass().getSimpleName());
            return null;
        }
    }

    private void record(final Outcome nextOutcome, final String detail) {
        outcome.set(nextOutcome);
        final String message = detail == null ? "" : detail;
        diagnostic.set(message);
        if (nextOutcome == Outcome.SHAPE_REJECTED || nextOutcome == Outcome.SOURCE_REJECTED) {
            failure.compareAndSet(null, message.isEmpty() ? nextOutcome.name() : message);
        }
    }

    private boolean matchesReviewedContract(final String owner, final byte[] candidateBytes) {
        final ClassReader reader = HostClassWriters.newClassReader(candidateBytes);
        if (!owner.equals(reader.getClassName())) {
            return false;
        }
        if (AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER.equals(owner)
                && !hasInstanceField(
                        reader,
                        AnimationBakingTarget.VIEWPORT_CANVAS_FIELD,
                        AnimationBakingTarget.VIEWPORT_CANVAS_FIELD_DESCRIPTOR)) {
            return false;
        }
        final byte[] referenceBytes = references.get(owner);
        if (referenceBytes == null) {
            return false;
        }
        final Map<String, String> targetMethods = expectedMethodsFor(owner, referenceBytes);
        if (targetMethods.isEmpty()) {
            return false;
        }
        for (final Map.Entry<String, String> entry : targetMethods.entrySet()) {
            final String methodKey = contractMethodKey(owner, entry.getKey());
            final List<String> expectedShape = ReviewedMethodShape.resolveExpected(
                    CONTRACT_ID, methodKey, referenceBytes, owner, entry.getKey(), entry.getValue());
            final List<String> actualShape = ReviewedMethodShape.readObserved(
                    CONTRACT_ID, methodKey, candidateBytes, owner, entry.getKey(), entry.getValue());
            if (expectedShape == null || actualShape == null) {
                return false;
            }
            if (expectedShape.equals(actualShape)) {
                continue;
            }
            final List<String> composedShape =
                    composedShapes.get(new MethodKey(owner, entry.getKey(), entry.getValue()));
            if (composedShape == null || !composedShape.equals(actualShape)) {
                return false;
            }
        }
        return true;
    }

    private String contractMethodKey(final String owner, final String methodName) {
        if (AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER.equals(owner)) {
            return bakePhysicsMethods.contains(methodName) ? "bakePhysics" : "bakeMotionSync";
        }
        if (AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER.equals(owner)) {
            return "viewportDisplay";
        }
        if (AnimationBakingTarget.TRACK_GROUP_INSTANCE_OWNER.equals(owner)) {
            return "trackGroupUpdateForFormAnimation";
        }
        if (AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER.equals(owner)) {
            return "headerRowPaint";
        }
        if (AnimationBakingTarget.GRAPH_EDITOR_OWNER.equals(owner)) {
            return "graphEditorPaint";
        }
        if (AnimationBakingTarget.PARAMETER_EFFECT_OWNER.equals(owner)) {
            return AnimationBakingTarget.PARAM_TRACK_BY_SOURCE_METHOD.equals(methodName)
                    ? "paramTrackBySource"
                    : "paramTrackById";
        }
        if (AnimationBakingTarget.EFFECT_MANAGER_OWNER.equals(owner)) {
            return "curveBuilderGetAttr";
        }
        if (AnimationBakingTarget.PARAMETER_SET_OWNER.equals(owner)) {
            return AnimationBakingTarget.PARAM_SET_COPY_BY_GUID_METHOD.equals(methodName)
                    ? "paramSetCopyByGuid"
                    : "paramSetCopyById";
        }
        return "default";
    }

    private static boolean hasInstanceField(
            final ClassReader reader, final String expectedName, final String expectedDescriptor) {
        final boolean[] found = {false};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final Object value) {
                        if ((access & Opcodes.ACC_STATIC) == 0
                                && expectedName.equals(name)
                                && expectedDescriptor.equals(descriptor)) {
                            found[0] = true;
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private Map<String, String> expectedMethodsFor(final String owner, final byte[] referenceBytes) {
        final Map<String, String> methods = new LinkedHashMap<>();
        final ClassReader reader = HostClassWriters.newClassReader(referenceBytes);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (isRewriteEligible(owner, access, name, descriptor)) {
                            methods.put(name, descriptor);
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return methods;
    }

    private static boolean isTransformerSlotMarker(final String value) {
        return AnimationBakingBridge.SLOT_ENTER_SESSION.equals(value)
                || AnimationBakingBridge.SLOT_SUPPRESS_REPAINT.equals(value)
                || AnimationBakingBridge.SLOT_INVALIDATE_STRUCTURE.equals(value)
                || AnimationBakingBridge.SLOT_IS_BAKING_ACTIVE.equals(value)
                || AnimationBakingBridge.SLOT_COMPUTE_DIRTY_PARAMETERS.equals(value)
                || AnimationBakingBridge.SLOT_COMPUTE_DIRTY_FLOAT_PARAMETERS.equals(value)
                || AnimationBakingBridge.SLOT_RESOLVE_PARAMETER_TRACK.equals(value)
                || AnimationBakingBridge.SLOT_RESOLVE_CURVE_BUILDER.equals(value)
                || AnimationBakingBridge.SLOT_LOOKUP_PARAMETER_TRACK.equals(value)
                || AnimationBakingBridge.SLOT_CACHE_PARAMETER_TRACK.equals(value)
                || AnimationBakingBridge.SLOT_LOOKUP_CURVE_BUILDER.equals(value)
                || AnimationBakingBridge.SLOT_CACHE_CURVE_BUILDER.equals(value);
    }

    private static boolean isTransformerCondyMarker(final String condyName) {
        return condyName.contains("enterSession")
                || condyName.contains("suppressRepaint")
                || condyName.contains("invalidateStructure")
                || condyName.contains("isBakingActive")
                || condyName.contains("computeDirtyParameters")
                || condyName.contains("computeDirtyFloatParameters")
                || condyName.contains("resolveParameterTrack")
                || condyName.contains("resolveCurveBuilder")
                || condyName.contains("lookupParameterTrack")
                || condyName.contains("cacheParameterTrack")
                || condyName.contains("lookupCurveBuilder")
                || condyName.contains("cacheCurveBuilder");
    }

    private boolean alreadyWoven(final byte[] bytes) {
        final boolean[] markerSeen = {false};
        final ClassReader reader = HostClassWriters.newClassReader(bytes);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitLdcInsn(final Object value) {
                                if (value instanceof String str && isTransformerSlotMarker(str)) {
                                    markerSeen[0] = true;
                                } else if (value instanceof org.objectweb.asm.ConstantDynamic condy
                                        && isTransformerCondyMarker(condy.getName())) {
                                    markerSeen[0] = true;
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return markerSeen[0];
    }

    private RewriteResult rewriteClass(final String owner, final byte[] bytes, final ClassLoader loader) {
        final ClassReader reader = HostClassWriters.newClassReader(bytes);
        final ClassWriter writer = HostClassWriters.newResourceFrameWriter(reader, loader);
        final int[] sites = {0};
        final ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(
                    final int access,
                    final String name,
                    final String descriptor,
                    final String signature,
                    final String[] exceptions) {
                final MethodVisitor delegate = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!isRewriteEligible(owner, access, name, descriptor)) {
                    return delegate;
                }
                if (isSessionEntryMethod(owner, name, descriptor)) {
                    sites[0]++;
                    return new SessionWrappingVisitor(
                            access, descriptor, findNextLocalSlot(bytes, name, descriptor), delegate);
                }
                if (isRepaintSuppressionMethod(owner, name, descriptor)) {
                    sites[0]++;
                    if (AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER.equals(owner)) {
                        return new RepaintSuppressionVisitor(
                                delegate,
                                owner,
                                AnimationBakingTarget.VIEWPORT_CANVAS_FIELD,
                                AnimationBakingTarget.VIEWPORT_CANVAS_FIELD_DESCRIPTOR);
                    }
                    return new RepaintSuppressionVisitor(delegate);
                }
                if (isFormAnimationMethod(owner, name)) {
                    sites[0]++;
                    return new StructuralInvalidationVisitor(delegate);
                }
                if (isParamTrackLookupMethod(owner, name, descriptor)) {
                    sites[0]++;
                    return new LookupCachingVisitor(
                            AnimationBakingBridge.SLOT_LOOKUP_PARAMETER_TRACK,
                            AnimationBakingBridge.SLOT_CACHE_PARAMETER_TRACK,
                            Type.getReturnType(descriptor).getInternalName(),
                            findNextLocalSlot(bytes, name, descriptor),
                            delegate);
                }
                if (isCurveBuilderLookupMethod(owner, name, descriptor)) {
                    sites[0]++;
                    return new LookupCachingVisitor(
                            AnimationBakingBridge.SLOT_LOOKUP_CURVE_BUILDER,
                            AnimationBakingBridge.SLOT_CACHE_CURVE_BUILDER,
                            Type.getReturnType(descriptor).getInternalName(),
                            findNextLocalSlot(bytes, name, descriptor),
                            delegate);
                }
                if (isParameterSetCopyMethod(owner, name, descriptor)) {
                    sites[0]++;
                    return new DirtyParameterSetVisitor(
                            AnimationBakingTarget.PARAM_SET_COPY_BY_GUID_METHOD.equals(name),
                            findNextLocalSlot(bytes, name, descriptor),
                            delegate);
                }
                return delegate;
            }
        };
        reader.accept(HostClassWriters.preservingClassVersion(bytes, visitor), ClassReader.EXPAND_FRAMES);
        return new RewriteResult(writer.toByteArray(), sites[0]);
    }

    private boolean isRewriteEligible(
            final String owner, final int access, final String name, final String descriptor) {
        if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE | Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC)) != 0) {
            return false;
        }
        return isSessionEntryMethod(owner, name, descriptor)
                || isRepaintSuppressionMethod(owner, name, descriptor)
                || isFormAnimationMethod(owner, name)
                || isParamTrackLookupMethod(owner, name, descriptor)
                || isCurveBuilderLookupMethod(owner, name, descriptor)
                || isParameterSetCopyMethod(owner, name, descriptor);
    }

    private boolean isSessionEntryMethod(final String owner, final String name, final String descriptor) {
        if (AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER.equals(owner)) {
            return AnimationBakingTarget.BAKE_COMMAND_DESCRIPTOR.equals(descriptor)
                    && (bakePhysicsMethods.contains(name) || bakeMotionSyncMethods.contains(name));
        }
        return false;
    }

    private boolean isRepaintSuppressionMethod(final String owner, final String name, final String descriptor) {
        if (AnimationBakingTarget.HEADER_ROW_EDIT_PANEL_OWNER.equals(owner)
                || AnimationBakingTarget.GRAPH_EDITOR_OWNER.equals(owner)) {
            return AnimationBakingTarget.PAINT_EXE_METHOD.equals(name)
                    && Type.getReturnType(descriptor).equals(Type.VOID_TYPE);
        }
        if (AnimationBakingTarget.VIEWPORT_DISPLAY_OWNER.equals(owner)) {
            return viewportDisplayMethod.equals(name)
                    && Type.getReturnType(descriptor).equals(Type.VOID_TYPE);
        }
        return false;
    }

    private boolean isFormAnimationMethod(final String owner, final String name) {
        return AnimationBakingTarget.TRACK_GROUP_INSTANCE_OWNER.equals(owner)
                && AnimationBakingTarget.UPDATE_TRACK_GROUP_FOR_FA_METHOD.equals(name);
    }

    private boolean isParamTrackLookupMethod(final String owner, final String name, final String descriptor) {
        if (!AnimationBakingTarget.PARAMETER_EFFECT_OWNER.equals(owner)) {
            return false;
        }
        return (AnimationBakingTarget.PARAM_TRACK_BY_SOURCE_METHOD.equals(name)
                        && AnimationBakingTarget.PARAM_TRACK_BY_SOURCE_DESCRIPTOR.equals(descriptor))
                || (AnimationBakingTarget.PARAM_TRACK_BY_ID_METHOD.equals(name)
                        && AnimationBakingTarget.PARAM_TRACK_BY_ID_DESCRIPTOR.equals(descriptor));
    }

    private boolean isCurveBuilderLookupMethod(final String owner, final String name, final String descriptor) {
        return AnimationBakingTarget.EFFECT_MANAGER_OWNER.equals(owner)
                && AnimationBakingTarget.EFFECT_MANAGER_GET_ATTR_METHOD.equals(name)
                && AnimationBakingTarget.EFFECT_MANAGER_GET_ATTR_DESCRIPTOR.equals(descriptor);
    }

    private boolean isParameterSetCopyMethod(final String owner, final String name, final String descriptor) {
        if (!AnimationBakingTarget.PARAMETER_SET_OWNER.equals(owner)
                || !AnimationBakingTarget.PARAM_SET_COPY_DESCRIPTOR.equals(descriptor)) {
            return false;
        }
        return AnimationBakingTarget.PARAM_SET_COPY_BY_GUID_METHOD.equals(name)
                || AnimationBakingTarget.PARAM_SET_COPY_BY_ID_METHOD.equals(name);
    }

    private static int findNextLocalSlot(final byte[] bytes, final String methodName, final String methodDesc) {
        final int[] maxLocal = {0};
        final ClassReader reader = HostClassWriters.newClassReader(bytes);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (!methodName.equals(name) || !methodDesc.equals(desc)) {
                            return null;
                        }
                        int argSlots = (access & Opcodes.ACC_STATIC) == 0 ? 1 : 0;
                        for (final Type arg : Type.getArgumentTypes(desc)) {
                            argSlots += arg.getSize();
                        }
                        maxLocal[0] = Math.max(maxLocal[0], argSlots);
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitVarInsn(final int opcode, final int varIndex) {
                                final int width = (opcode == Opcodes.LLOAD
                                                || opcode == Opcodes.DLOAD
                                                || opcode == Opcodes.LSTORE
                                                || opcode == Opcodes.DSTORE)
                                        ? 2
                                        : 1;
                                maxLocal[0] = Math.max(maxLocal[0], varIndex + width);
                            }

                            @Override
                            public void visitIincInsn(final int varIndex, final int increment) {
                                maxLocal[0] = Math.max(maxLocal[0], varIndex + 1);
                            }

                            @Override
                            public void visitMaxs(final int maxStack, final int maxLocals) {
                                maxLocal[0] = Math.max(maxLocal[0], maxLocals);
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return maxLocal[0];
    }

    /**
     * Identifies one host method for attested upstream composed-shape lookup.
     *
     * @param owner internal owner class name
     * @param name method name
     * @param descriptor JVM method descriptor
     */
    public record MethodKey(String owner, String name, String descriptor) {}

    private record RewriteResult(byte[] bytes, int sites) {}

    /**
     * Wraps a void baking entry point in {@code enterBakeSession} / {@code try ... finally exitBakeSession}.
     */
    private static final class SessionWrappingVisitor extends MethodVisitor {
        private final boolean isStatic;
        private final Type[] argTypes;
        private final Label tryStart = new Label();
        private final Label tryEnd = new Label();
        private final Label catchHandler = new Label();
        private final int tokenLocal;
        private final int exceptionLocal;

        SessionWrappingVisitor(final int access, final String descriptor, final int nextLocal, final MethodVisitor mv) {
            super(Opcodes.ASM9, mv);
            this.isStatic = (access & Opcodes.ACC_STATIC) != 0;
            this.argTypes = Type.getArgumentTypes(descriptor);
            this.tokenLocal = nextLocal;
            this.exceptionLocal = nextLocal + 1;
        }

        @Override
        public void visitCode() {
            super.visitCode();

            // tokenLocal = null;
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitVarInsn(Opcodes.ASTORE, tokenLocal);

            // Object enter = System.getProperties().get(SLOT_ENTER_SESSION);
            final Label enterFallback = new Label();
            final Label enterDone = new Label();
            SlotBridgeEmitter.emitFunctionConsult(mv, AnimationBakingBridge.SLOT_ENTER_SESSION, enterFallback);
            pushContextArgument();
            SlotBridgeEmitter.emitApply(mv);
            mv.visitVarInsn(Opcodes.ASTORE, tokenLocal);
            mv.visitJumpInsn(Opcodes.GOTO, enterDone);

            mv.visitLabel(enterFallback);
            mv.visitInsn(Opcodes.POP);

            mv.visitLabel(enterDone);
            mv.visitLabel(tryStart);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                emitExitSession();
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            mv.visitLabel(tryEnd);
            mv.visitTryCatchBlock(tryStart, tryEnd, catchHandler, THROWABLE_OWNER);

            mv.visitLabel(catchHandler);
            mv.visitVarInsn(Opcodes.ASTORE, exceptionLocal);
            emitExitSession();
            mv.visitVarInsn(Opcodes.ALOAD, exceptionLocal);
            mv.visitInsn(Opcodes.ATHROW);

            super.visitMaxs(maxStack, maxLocals);
        }

        private void pushContextArgument() {
            if (!isStatic) {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
            } else if (argTypes.length > 0 && argTypes[0].getSort() == Type.OBJECT) {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
            } else {
                mv.visitInsn(Opcodes.ACONST_NULL);
            }
        }

        private void emitExitSession() {
            final Label exitFallback = new Label();
            final Label exitDone = new Label();
            SlotBridgeEmitter.emitGetSlot(mv, AnimationBakingBridge.SLOT_EXIT_SESSION);
            mv.visitInsn(Opcodes.DUP);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, CONSUMER_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, exitFallback);
            mv.visitTypeInsn(Opcodes.CHECKCAST, CONSUMER_OWNER);
            mv.visitVarInsn(Opcodes.ALOAD, tokenLocal);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, CONSUMER_OWNER, CONSUMER_ACCEPT, CONSUMER_ACCEPT_DESC, true);
            mv.visitJumpInsn(Opcodes.GOTO, exitDone);

            mv.visitLabel(exitFallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(exitDone);
        }
    }

    /** Prepends a repaint suppression early-return guard to a void UI paint/display method. */
    private static final class RepaintSuppressionVisitor extends MethodVisitor {
        private final String fieldOwner;
        private final String fieldName;
        private final String fieldDescriptor;

        RepaintSuppressionVisitor(final MethodVisitor mv) {
            this(mv, null, null, null);
        }

        RepaintSuppressionVisitor(
                final MethodVisitor mv, final String fieldOwner, final String fieldName, final String fieldDescriptor) {
            super(Opcodes.ASM9, mv);
            this.fieldOwner = fieldOwner;
            this.fieldName = fieldName;
            this.fieldDescriptor = fieldDescriptor;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label proceed = new Label();
            SlotBridgeEmitter.emitPredicateConsult(mv, AnimationBakingBridge.SLOT_SUPPRESS_REPAINT, fallback);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            if (fieldOwner != null) {
                mv.visitFieldInsn(Opcodes.GETFIELD, fieldOwner, fieldName, fieldDescriptor);
            }
            SlotBridgeEmitter.emitTest(mv);
            mv.visitJumpInsn(Opcodes.IFEQ, proceed);
            mv.visitInsn(Opcodes.RETURN);

            mv.visitLabel(fallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(proceed);
        }
    }

    /** Prepends structural/form-animation invalidation notification to {@code updateTrackInstance_testImpl_forFA}. */
    private static final class StructuralInvalidationVisitor extends MethodVisitor {
        StructuralInvalidationVisitor(final MethodVisitor mv) {
            super(Opcodes.ASM9, mv);
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label proceed = new Label();
            SlotBridgeEmitter.emitGetSlot(mv, AnimationBakingBridge.SLOT_INVALIDATE_STRUCTURE);
            mv.visitInsn(Opcodes.DUP);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, CONSUMER_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, fallback);
            mv.visitTypeInsn(Opcodes.CHECKCAST, CONSUMER_OWNER);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, CONSUMER_OWNER, CONSUMER_ACCEPT, CONSUMER_ACCEPT_DESC, true);
            mv.visitJumpInsn(Opcodes.GOTO, proceed);

            mv.visitLabel(fallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(proceed);
        }
    }

    /**
     * Wraps a single-argument lookup method with bake-scoped cache consult at entry and cache
     * population before every {@code ARETURN}.
     */
    private static final class LookupCachingVisitor extends MethodVisitor {
        private final String lookupSlot;
        private final String cacheSlot;
        private final String returnInternalName;
        private final int cachedLocal;

        LookupCachingVisitor(
                final String lookupSlot,
                final String cacheSlot,
                final String returnInternalName,
                final int cachedLocal,
                final MethodVisitor mv) {
            super(Opcodes.ASM9, mv);
            this.lookupSlot = lookupSlot;
            this.cacheSlot = cacheSlot;
            this.returnInternalName = returnInternalName;
            this.cachedLocal = cachedLocal;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label lookupFallback = new Label();
            final Label miss = new Label();

            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitJumpInsn(Opcodes.IFNULL, miss);

            SlotBridgeEmitter.emitMethodHandleConsult(mv, lookupSlot, lookupFallback);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, LOOKUP_MH_DESC, false);
            mv.visitVarInsn(Opcodes.ASTORE, cachedLocal);

            mv.visitVarInsn(Opcodes.ALOAD, cachedLocal);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitJumpInsn(Opcodes.IF_ACMPEQ, miss);

            mv.visitVarInsn(Opcodes.ALOAD, cachedLocal);
            mv.visitTypeInsn(Opcodes.CHECKCAST, returnInternalName);
            mv.visitInsn(Opcodes.ARETURN);

            mv.visitLabel(lookupFallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(miss);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.ARETURN) {
                final Label cacheFallback = new Label();
                final Label cacheDone = new Label();

                mv.visitInsn(Opcodes.DUP);
                mv.visitVarInsn(Opcodes.ASTORE, cachedLocal);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitJumpInsn(Opcodes.IFNULL, cacheDone);

                SlotBridgeEmitter.emitMethodHandleConsult(mv, cacheSlot, cacheFallback);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitVarInsn(Opcodes.ALOAD, cachedLocal);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, CACHE_MH_DESC, false);
                mv.visitJumpInsn(Opcodes.GOTO, cacheDone);

                mv.visitLabel(cacheFallback);
                mv.visitInsn(Opcodes.POP);
                mv.visitLabel(cacheDone);
            }
            super.visitInsn(opcode);
        }
    }

    /**
     * Prepends a bake-active dirty-parameter fast path to {@code CParameterSet.setValue} /
     * {@code setValuesById}, falling back to the unmodified host body on first frame, count change,
     * structural/form-animation invalidation, missing source parameter, or bridge error.
     */
    private static final class DirtyParameterSetVisitor extends MethodVisitor {
        private final boolean byGuid;
        private final int paramsLocal;
        private final int sizeLocal;
        private final int valuesLocal;
        private final int indexLocal;
        private final int dirtyLocal;
        private final int dirtyIdxLocal;

        DirtyParameterSetVisitor(final boolean byGuid, final int nextLocal, final MethodVisitor mv) {
            super(Opcodes.ASM9, mv);
            this.byGuid = byGuid;
            this.paramsLocal = nextLocal;
            this.sizeLocal = nextLocal + 1;
            this.valuesLocal = nextLocal + 2;
            this.indexLocal = nextLocal + 3;
            this.dirtyLocal = nextLocal + 4;
            this.dirtyIdxLocal = nextLocal + 5;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label activeFallback = new Label();
            final Label mhFallback = new Label();
            final Label hostFallback = new Label();
            final Label extractLoop = new Label();
            final Label extractDone = new Label();
            final Label applyLoop = new Label();
            final Label applyDone = new Label();

            // if (source == null) goto hostFallback;
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitJumpInsn(Opcodes.IFNULL, hostFallback);

            // Fast zero-allocation exit outside active bake sessions.
            SlotBridgeEmitter.emitTypedConsult(
                    mv, AnimationBakingBridge.SLOT_IS_BAKING_ACTIVE, BOOLEAN_SUPPLIER_OWNER, activeFallback);
            mv.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, BOOLEAN_SUPPLIER_OWNER, GET_AS_BOOLEAN, GET_AS_BOOLEAN_DESC, true);
            mv.visitJumpInsn(Opcodes.IFEQ, hostFallback);

            // List params = this.getParameters();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    AnimationBakingTarget.PARAMETER_SET_OWNER,
                    AnimationBakingTarget.PARAM_SET_GET_PARAMETERS_METHOD,
                    AnimationBakingTarget.PARAM_SET_GET_PARAMETERS_DESCRIPTOR,
                    false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ASTORE, paramsLocal);
            mv.visitJumpInsn(Opcodes.IFNULL, hostFallback);

            // int size = params.size(); if (size <= 0) goto hostFallback;
            mv.visitVarInsn(Opcodes.ALOAD, paramsLocal);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_SIZE, LIST_SIZE_DESC, true);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ISTORE, sizeLocal);
            mv.visitJumpInsn(Opcodes.IFLE, hostFallback);

            // float[] values = new float[size];
            mv.visitVarInsn(Opcodes.ILOAD, sizeLocal);
            mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_FLOAT);
            mv.visitVarInsn(Opcodes.ASTORE, valuesLocal);

            // Extract incoming parameter values in canonical order.
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ISTORE, indexLocal);
            mv.visitLabel(extractLoop);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitVarInsn(Opcodes.ILOAD, sizeLocal);
            mv.visitJumpInsn(Opcodes.IF_ICMPGE, extractDone);

            mv.visitVarInsn(Opcodes.ALOAD, paramsLocal);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_GET, LIST_GET_DESC, true);
            mv.visitTypeInsn(Opcodes.CHECKCAST, AnimationBakingTarget.PARAMETER_OWNER);
            mv.visitInsn(Opcodes.DUP);
            final Label dstNonNull = new Label();
            mv.visitJumpInsn(Opcodes.IFNONNULL, dstNonNull);
            mv.visitInsn(Opcodes.POP);
            mv.visitJumpInsn(Opcodes.GOTO, hostFallback);

            mv.visitLabel(dstNonNull);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitInsn(Opcodes.SWAP);
            if (byGuid) {
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        AnimationBakingTarget.PARAMETER_OWNER,
                        AnimationBakingTarget.PARAM_GET_GUID_METHOD,
                        AnimationBakingTarget.PARAM_GET_GUID_DESCRIPTOR,
                        false);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        AnimationBakingTarget.PARAMETER_SET_OWNER,
                        AnimationBakingTarget.PARAM_SET_GET_BY_GUID_METHOD,
                        AnimationBakingTarget.PARAM_SET_GET_BY_GUID_DESCRIPTOR,
                        false);
            } else {
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        AnimationBakingTarget.PARAMETER_OWNER,
                        AnimationBakingTarget.PARAM_GET_ID_METHOD,
                        AnimationBakingTarget.PARAM_GET_ID_DESCRIPTOR,
                        false);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        AnimationBakingTarget.PARAMETER_SET_OWNER,
                        AnimationBakingTarget.PARAM_SET_GET_BY_ID_METHOD,
                        AnimationBakingTarget.PARAM_SET_GET_BY_ID_DESCRIPTOR,
                        false);
            }
            mv.visitInsn(Opcodes.DUP);
            final Label srcNonNull = new Label();
            mv.visitJumpInsn(Opcodes.IFNONNULL, srcNonNull);
            mv.visitInsn(Opcodes.POP);
            mv.visitJumpInsn(Opcodes.GOTO, hostFallback);

            mv.visitLabel(srcNonNull);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    AnimationBakingTarget.PARAMETER_OWNER,
                    AnimationBakingTarget.PARAM_GET_VALUE_METHOD,
                    AnimationBakingTarget.PARAM_GET_VALUE_DESCRIPTOR,
                    false);
            mv.visitVarInsn(Opcodes.ALOAD, valuesLocal);
            mv.visitInsn(Opcodes.SWAP);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitInsn(Opcodes.SWAP);
            mv.visitInsn(Opcodes.FASTORE);

            mv.visitIincInsn(indexLocal, 1);
            mv.visitJumpInsn(Opcodes.GOTO, extractLoop);

            mv.visitLabel(extractDone);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    mv, AnimationBakingBridge.SLOT_COMPUTE_DIRTY_FLOAT_PARAMETERS, mhFallback);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, valuesLocal);
            mv.visitInsn(Opcodes.LCONST_0);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, DIRTY_FLOAT_MH_DESC, false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ASTORE, dirtyLocal);
            mv.visitJumpInsn(Opcodes.IFNULL, hostFallback);

            // Apply only dirty parameter indices; unchanged parameters are skipped cleanly.
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ISTORE, indexLocal);
            mv.visitLabel(applyLoop);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitVarInsn(Opcodes.ALOAD, dirtyLocal);
            mv.visitInsn(Opcodes.ARRAYLENGTH);
            mv.visitJumpInsn(Opcodes.IF_ICMPGE, applyDone);

            mv.visitVarInsn(Opcodes.ALOAD, dirtyLocal);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitInsn(Opcodes.IALOAD);
            mv.visitVarInsn(Opcodes.ISTORE, dirtyIdxLocal);

            mv.visitVarInsn(Opcodes.ALOAD, paramsLocal);
            mv.visitVarInsn(Opcodes.ILOAD, dirtyIdxLocal);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_GET, LIST_GET_DESC, true);
            mv.visitTypeInsn(Opcodes.CHECKCAST, AnimationBakingTarget.PARAMETER_OWNER);
            mv.visitVarInsn(Opcodes.ALOAD, valuesLocal);
            mv.visitVarInsn(Opcodes.ILOAD, dirtyIdxLocal);
            mv.visitInsn(Opcodes.FALOAD);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    AnimationBakingTarget.PARAMETER_OWNER,
                    AnimationBakingTarget.PARAM_SET_VALUE_METHOD,
                    AnimationBakingTarget.PARAM_SET_VALUE_DESCRIPTOR,
                    false);

            mv.visitIincInsn(indexLocal, 1);
            mv.visitJumpInsn(Opcodes.GOTO, applyLoop);

            mv.visitLabel(applyDone);
            mv.visitInsn(Opcodes.RETURN);

            mv.visitLabel(activeFallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitJumpInsn(Opcodes.GOTO, hostFallback);

            mv.visitLabel(mhFallback);
            mv.visitInsn(Opcodes.POP);

            mv.visitLabel(hostFallback);
        }
    }
}
