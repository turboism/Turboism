package dev.turboism.adapter.cubism.optimization.baking;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.ModuleClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.core.runtime.work.FatalErrors;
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
 * <p>Supports two admission modes:</p>
 * <ul>
 *   <li>Premain mode ({@link #AnimationBakingTransformer()}): scopes to reviewed target owners from
 *       {@link AnimationBakingTarget}, verifies structural method anchors, and skips any class
 *       already woven or lacking expected signatures.</li>
 *   <li>Reference-validated mode ({@link #AnimationBakingTransformer(ClassLoader, Path, Map, AnimationBakingTarget)}):
 *       enforces loader, {@link HostCodeSource}, and exact {@link ReviewedMethodShape} equality
 *       against attested reference bytes before rewriting.</li>
 * </ul>
 *
 * <p>All rewritten host code communicates exclusively through JDK functional interfaces published
 * in {@link System#getProperties()} via {@link SlotBridgeEmitter}, so woven host classes never
 * depend on Turboism classes.</p>
 */
public final class AnimationBakingTransformer implements ModuleClassFileTransformer {

    private static final String CONTRACT_ID = "animation-baking";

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

    private static final String OBJECT_OWNER = "java/lang/Object";
    private static final String THROWABLE_OWNER = "java/lang/Throwable";
    private static final String CONSUMER_OWNER = "java/util/function/Consumer";
    private static final String CONSUMER_ACCEPT = "accept";
    private static final String CONSUMER_ACCEPT_DESC = "(Ljava/lang/Object;)V";
    private static final String BIFUNCTION_OWNER = "java/util/function/BiFunction";
    private static final String BIFUNCTION_APPLY = "apply";
    private static final String BIFUNCTION_APPLY_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";

    private final ClassLoader permittedLoader;
    private final Path permittedArtifact;
    private final AnimationBakingTarget target;
    private final Map<String, byte[]> references;
    private final Set<String> targetOwners;
    private final Set<String> bakePhysicsMethods;
    private final Set<String> bakeMotionSyncMethods;
    private final String sceneBakeMethod;
    private final String viewportDisplayMethod;
    private final Map<MethodKey, List<String>> composedShapes;
    private final int expectedTotalSites;

    private final AtomicReference<Outcome> outcome = new AtomicReference<>(Outcome.NONE);
    private final AtomicReference<String> diagnostic = new AtomicReference<>("");
    private final AtomicReference<String> failure = new AtomicReference<>(null);
    private final Map<String, Integer> ownerMatches = new LinkedHashMap<>();
    private final AtomicInteger transformedClasses = new AtomicInteger(0);
    private final AtomicInteger transformedSites = new AtomicInteger(0);

    /** Constructs a premain transformer covering all reviewed Cubism versions. */
    public AnimationBakingTransformer() {
        this.permittedLoader = null;
        this.permittedArtifact = null;
        this.target = null;
        this.references = Map.of();
        this.targetOwners = AnimationBakingTarget.allReviewedTargetOwners();
        this.bakePhysicsMethods = AnimationBakingTarget.allReviewedBakePhysicsMethods();
        this.bakeMotionSyncMethods = AnimationBakingTarget.allReviewedBakeMotionSyncMethods();
        this.sceneBakeMethod = "updateSceneForBake";
        this.viewportDisplayMethod = "display";
        this.composedShapes = Map.of();
        this.expectedTotalSites = 0;
    }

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
        this.sceneBakeMethod = target.sceneBakeMethod();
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
        final byte[] referenceBytes = references.get(owner);
        return referenceBytes != null
                && !expectedMethodsFor(owner, referenceBytes).isEmpty();
    }

    /** Number of classes successfully transformed. */
    public int transformedClasses() {
        return transformedClasses.get();
    }

    /** Number of individual method sites successfully rewritten. */
    public int transformedSites() {
        return transformedSites.get();
    }

    /** Resolved version-specific target, or {@code null} in premain multi-version mode. */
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
        if (references.isEmpty()) {
            return true;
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
            final List<String> expectedShape = ReviewedMethodShape.resolveExpected(
                    CONTRACT_ID, "default", referenceBytes, owner, entry.getKey(), entry.getValue());
            final List<String> actualShape = ReviewedMethodShape.readObserved(
                    CONTRACT_ID, "default", candidateBytes, owner, entry.getKey(), entry.getValue());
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
                || AnimationBakingBridge.SLOT_LOOKUP_TRACK.equals(value)
                || AnimationBakingBridge.SLOT_LOOKUP_CURVE.equals(value)
                || AnimationBakingBridge.SLOT_INVALIDATE_STRUCTURE.equals(value);
    }

    private static boolean isTransformerCondyMarker(final String condyName) {
        return condyName.contains("enterSession")
                || condyName.contains("suppressRepaint")
                || condyName.contains("lookupTrack")
                || condyName.contains("lookupCurve")
                || condyName.contains("invalidateStructure");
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
                if (isTrackLookupMethod(owner, name, descriptor)) {
                    sites[0]++;
                    return new CachedLookupVisitor(
                            descriptor,
                            findNextLocalSlot(bytes, name, descriptor),
                            delegate,
                            AnimationBakingBridge.SLOT_LOOKUP_TRACK,
                            AnimationBakingBridge.SLOT_STORE_TRACK);
                }
                if (isCurveLookupMethod(owner, name, descriptor)) {
                    sites[0]++;
                    return new CachedLookupVisitor(
                            descriptor,
                            findNextLocalSlot(bytes, name, descriptor),
                            delegate,
                            AnimationBakingBridge.SLOT_LOOKUP_CURVE,
                            AnimationBakingBridge.SLOT_STORE_CURVE);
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
                || isTrackLookupMethod(owner, name, descriptor)
                || isCurveLookupMethod(owner, name, descriptor);
    }

    private boolean isSessionEntryMethod(final String owner, final String name, final String descriptor) {
        if (AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER.equals(owner)) {
            return AnimationBakingTarget.BAKE_COMMAND_DESCRIPTOR.equals(descriptor)
                    && (bakePhysicsMethods.contains(name) || bakeMotionSyncMethods.contains(name));
        }
        if (AnimationBakingTarget.SCENE_INSTANCE_OWNER.equals(owner)) {
            return sceneBakeMethod.equals(name)
                    && Type.getReturnType(descriptor).equals(Type.VOID_TYPE);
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

    private boolean isTrackLookupMethod(final String owner, final String name, final String descriptor) {
        return AnimationBakingTarget.TRACK_MODEL_INSTANCE_OWNER.equals(owner)
                && AnimationBakingTarget.FIND_PARAMETER_TRACK_METHOD.equals(name)
                && isSingleObjectArgObjectReturn(descriptor);
    }

    private boolean isCurveLookupMethod(final String owner, final String name, final String descriptor) {
        return AnimationBakingTarget.TRACK_MODEL_INSTANCE_OWNER.equals(owner)
                && AnimationBakingTarget.FIND_CURVE_BUILDER_METHOD.equals(name)
                && isSingleObjectArgObjectReturn(descriptor);
    }

    private static boolean isSingleObjectArgObjectReturn(final String descriptor) {
        final Type[] args = Type.getArgumentTypes(descriptor);
        final Type ret = Type.getReturnType(descriptor);
        return args.length == 1 && args[0].getSort() == Type.OBJECT && ret.getSort() == Type.OBJECT;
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
     * Wraps a single-argument instance lookup method with a bake-scoped cache consult on entry and
     * cache population before {@code ARETURN}.
     */
    private static final class CachedLookupVisitor extends MethodVisitor {
        private final String lookupSlot;
        private final String storeSlot;
        private final String returnInternalName;
        private final int cachedLocal;

        CachedLookupVisitor(
                final String descriptor,
                final int nextLocal,
                final MethodVisitor mv,
                final String lookupSlot,
                final String storeSlot) {
            super(Opcodes.ASM9, mv);
            this.lookupSlot = lookupSlot;
            this.storeSlot = storeSlot;
            this.returnInternalName = Type.getReturnType(descriptor).getInternalName();
            this.cachedLocal = nextLocal;
        }

        @Override
        public void visitCode() {
            super.visitCode();

            final Label fallback = new Label();
            final Label miss = new Label();
            SlotBridgeEmitter.emitGetSlot(mv, lookupSlot);
            mv.visitInsn(Opcodes.DUP);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, BIFUNCTION_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, fallback);
            mv.visitTypeInsn(Opcodes.CHECKCAST, BIFUNCTION_OWNER);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, BIFUNCTION_OWNER, BIFUNCTION_APPLY, BIFUNCTION_APPLY_DESC, true);
            mv.visitInsn(Opcodes.DUP);
            mv.visitJumpInsn(Opcodes.IFNULL, fallback);
            if (!OBJECT_OWNER.equals(returnInternalName)) {
                mv.visitTypeInsn(Opcodes.CHECKCAST, returnInternalName);
            }
            mv.visitInsn(Opcodes.ARETURN);

            mv.visitLabel(fallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(miss);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.ARETURN) {
                mv.visitInsn(Opcodes.DUP);
                mv.visitVarInsn(Opcodes.ASTORE, cachedLocal);

                final Label storeFallback = new Label();
                final Label storeDone = new Label();
                SlotBridgeEmitter.emitGetSlot(mv, storeSlot);
                mv.visitInsn(Opcodes.DUP);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, CONSUMER_OWNER);
                mv.visitJumpInsn(Opcodes.IFEQ, storeFallback);
                mv.visitTypeInsn(Opcodes.CHECKCAST, CONSUMER_OWNER);

                mv.visitInsn(Opcodes.ICONST_3);
                mv.visitTypeInsn(Opcodes.ANEWARRAY, OBJECT_OWNER);
                mv.visitInsn(Opcodes.DUP);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitInsn(Opcodes.AASTORE);
                mv.visitInsn(Opcodes.DUP);
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitInsn(Opcodes.AASTORE);
                mv.visitInsn(Opcodes.DUP);
                mv.visitInsn(Opcodes.ICONST_2);
                mv.visitVarInsn(Opcodes.ALOAD, cachedLocal);
                mv.visitInsn(Opcodes.AASTORE);

                mv.visitMethodInsn(
                        Opcodes.INVOKEINTERFACE, CONSUMER_OWNER, CONSUMER_ACCEPT, CONSUMER_ACCEPT_DESC, true);
                mv.visitJumpInsn(Opcodes.GOTO, storeDone);

                mv.visitLabel(storeFallback);
                mv.visitInsn(Opcodes.POP);
                mv.visitLabel(storeDone);
            }
            super.visitInsn(opcode);
        }
    }
}
