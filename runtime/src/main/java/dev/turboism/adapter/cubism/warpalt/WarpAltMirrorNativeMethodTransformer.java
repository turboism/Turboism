package dev.turboism.adapter.cubism.warpalt;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TransformOutcome;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Exact-selector transformer for the Warp deformer Alt-symmetry hook.
 *
 * <p>Reviewed injection points, each verified against the 5.2.03, 5.3.02
 * and 5.3.03 artifact digests with exact owner/method/descriptor selectors:</p>
 *
 * <ul>
 *   <li>{@code WarpPointRef.moveToOnLocal(GVector2, float)} — head: the converged
 *       doc-level control-point write of every deformer-edit flow; the mirrored
 *       counterpart write lands inside the gesture's own undo envelope.</li>
 *   <li>{@code temporaryHandler.a.b(GVector2, aG)} — head: the dedicated bend-tool
 *       drag tick, carrying the handler, drag position and modifier event.</li>
 *   <li>{@code doc.selection.PointSelector.add(IPointRef, float, boolean)} and
 *       {@code setWeight(IPointRef, float)} — head: the converged weighted-
 *       selection writes; the mirrored counterpart write lands inside the
 *       caller's own selection/undo envelope.</li>
 * </ul>
 */
public final class WarpAltMirrorNativeMethodTransformer implements TargetedClassFileTransformer {
    private static final String CONTRACT_ID = "warp-alt-mirror-native-method";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_LEGACY_AXIS_DRAW_DESCRIPTOR = hostSymbol("legacyAxisDrawDescriptor");

    private static final String HOST_POINT_MOVE_METHOD_NAME = hostSymbol("pointMoveMethodName");
    private static final String HOST_RENDER_SCENE_DESCRIPTOR = hostSymbol("renderSceneDescriptor");
    private static final String BRIDGE = "dev/turboism/adapter/cubism/warpalt/NativeWarpAltMirrorBridge";

    private final WarpAltMirrorHostProfile profile;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final java.util.Set<String> targetOwners;
    private final Consumer<String> diagnostic;
    private final AtomicReference<ClassLoader> admittedClassLoader = new AtomicReference<>();
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);
    private final Set<String> transformedOwners = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean active = new AtomicBoolean(true);

    /**
     * Creates a new {@code WarpAltMirrorNativeMethodTransformer} instance.
     *
     * @param profile the profile
     * @param expectedClassLoader the expected class loader
     */
    public WarpAltMirrorNativeMethodTransformer(
            final WarpAltMirrorHostProfile profile, final ClassLoader expectedClassLoader) {
        this(profile, expectedClassLoader, null, ignored -> {});
    }

    /**
     * Creates a new {@code WarpAltMirrorNativeMethodTransformer} instance.
     *
     * @param profile the profile
     * @param expectedClassLoader the expected class loader
     * @param expectedArtifact the expected artifact
     * @param diagnostic the diagnostic
     */
    public WarpAltMirrorNativeMethodTransformer(
            final WarpAltMirrorHostProfile profile,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact,
            final Consumer<String> diagnostic) {
        this(profile, expectedClassLoader, expectedArtifact, java.util.Set.of(), diagnostic);
    }

    /**
     * Creates a transformer with proof for the actual loaded class definitions.
     *
     * @param profile bound selector contract
     * @param expectedClassLoader defining loader, or null before first definition
     * @param expectedArtifact artifact path, or null for an isolated bytecode fixture
     * @param targetOwners internal names the resolved contract declares
     * @param diagnostic diagnostic consumer
     */
    public WarpAltMirrorNativeMethodTransformer(
            final WarpAltMirrorHostProfile profile,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact,
            final java.util.Set<String> targetOwners,
            final Consumer<String> diagnostic) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.expectedClassLoader = expectedClassLoader;
        this.expectedArtifact = expectedArtifact == null
                ? null
                : expectedArtifact.toAbsolutePath().normalize();
        this.targetOwners = java.util.Set.copyOf(targetOwners);
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.copyOf(java.util.List.of(
                profile.artMeshMoveOwner(),
                profile.pointMoveOwner(),
                profile.dragTickOwner(),
                profile.stripOwner(),
                profile.greenTickOwner(),
                profile.weightWriteOwner(),
                profile.actionDispatchOwner(),
                profile.inputIngressOwner()));
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (!active.get() || className == null || classfileBuffer == null) return null;
        final boolean isArtMeshMove = profile.artMeshMoveOwner().equals(className);
        final boolean isPointMove = profile.pointMoveOwner().equals(className);
        final boolean isDragTick = profile.dragTickOwner().equals(className);
        final boolean isStrip = profile.stripOwner().equals(className);
        final boolean isGreenTick = profile.greenTickOwner().equals(className);
        final boolean isWeightWrite = profile.weightWriteOwner().equals(className);
        final boolean isActionDispatch = profile.actionDispatchOwner().equals(className);
        final boolean isInputIngress = profile.inputIngressOwner().equals(className);
        if (!isArtMeshMove
                && !isPointMove
                && !isDragTick
                && !isGreenTick
                && !isStrip
                && !isWeightWrite
                && !isActionDispatch
                && !isInputIngress) return null;
        // Other optimization agents retransform CEViewContext during startup. The JVM
        // supplies its original bytes again; returning null would erase our existing hooks.
        // Only replay a target admitted at initial definition, with all identity/pin checks below.
        if (classBeingRedefined != null && !transformedOwners.contains(className)) {
            reject(Outcome.RETRANSFORM_REJECTED, "WARP_ALT_MIRROR_RETRANSFORM_REJECTED owner=" + className);
            return null;
        }
        if (!admit(loader, protectionDomain, className, classfileBuffer)) return null;

        final boolean[] transformed = {false};
        try {
            final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
            if (isActionDispatch && !WarpAltMirrorActionContext.hasReadOnlyGetter(reader, profile)) {
                reject(Outcome.VIEW_ACCESS_REJECTED, "WARP_ALT_MIRROR_VIEW_ACCESS_REJECTED owner=" + className);
                return null;
            }
            final byte[] transformedBytes = AdapterBytecode.rewriteClass(
                    reader,
                    admittedClassLoader.get(),
                    writer -> new ClassVisitor(Opcodes.ASM9, writer) {
                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String name,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor delegate =
                                    super.visitMethod(access, name, descriptor, signature, exceptions);

                            final boolean artMeshMoveHere = isArtMeshMove
                                    && name.equals(HOST_POINT_MOVE_METHOD_NAME)
                                    && descriptor.equals(profile.pointMoveDescriptor());
                            final boolean renderHere = isInputIngress
                                    && name.equals("renderScene_exe")
                                    && descriptor.equals(HOST_RENDER_SCENE_DESCRIPTOR);
                            final boolean pointMoveHere = isPointMove
                                    && profile.pointMoveMethod().equals(name)
                                    && profile.pointMoveDescriptor().equals(descriptor);
                            final boolean dragTickHere = isDragTick
                                    && profile.dragTickMethod().equals(name)
                                    && profile.dragTickDescriptor().equals(descriptor);
                            final boolean stripMountHere = isStrip
                                    && profile.stripMountMethod().equals(name)
                                    && profile.stripMountDescriptor().equals(descriptor);
                            final boolean stripLayoutTail = isStrip
                                    && profile.stripLayoutMethod().equals(name)
                                    && profile.stripLayoutDescriptor().equals(descriptor);
                            final boolean greenTickHere = isGreenTick
                                    && profile.greenTickMethod().equals(name)
                                    && profile.greenTickDescriptor().equals(descriptor);
                            final boolean weightAddHere = isWeightWrite
                                    && profile.weightAddMethod().equals(name)
                                    && profile.weightAddDescriptor().equals(descriptor);
                            final boolean weightSetHere = isWeightWrite
                                    && profile.weightSetMethod().equals(name)
                                    && profile.weightSetDescriptor().equals(descriptor);
                            final boolean actionDispatchHere = isActionDispatch
                                    && profile.actionDispatchMethod().equals(name)
                                    && profile.actionDispatchDescriptor().equals(descriptor);
                            final boolean actionClaimHere = isActionDispatch
                                    && profile.actionClaimMethod().equals(name)
                                    && profile.actionClaimDescriptor().equals(descriptor);
                            final boolean inputIngressHere = isInputIngress
                                    && profile.inputIngressMethod().equals(name)
                                    && profile.inputIngressDescriptor().equals(descriptor);
                            if (!artMeshMoveHere
                                    && !renderHere
                                    && !pointMoveHere
                                    && !dragTickHere
                                    && !stripMountHere
                                    && !stripLayoutTail
                                    && !greenTickHere
                                    && !weightAddHere
                                    && !weightSetHere
                                    && !actionDispatchHere
                                    && !actionClaimHere
                                    && !inputIngressHere) {
                                return delegate;
                            }
                            if (profile.pointMoveOwner().startsWith("com/live2d/")
                                    && CONTRACT.methods().values().stream()
                                            .noneMatch(m -> m.matchVersioned(className, name, descriptor) != null)) {
                                throw new IllegalArgumentException(
                                        "uncontracted warp-alt-mirror method: " + className + "." + name + descriptor);
                            }
                            transformed[0] = true;
                            return new MethodVisitor(Opcodes.ASM9, delegate) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    if (stripLayoutTail || renderHere) {
                                        return;
                                    }
                                    visitVarInsn(Opcodes.ALOAD, 0);
                                    if (artMeshMoveHere) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.FLOAD, 2);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                "dev/turboism/adapter/cubism/warpalt/NativeArtMeshSymmetryBridge",
                                                "move",
                                                "(Ljava/lang/Object;Ljava/lang/Object;F)Z",
                                                false);
                                        final org.objectweb.asm.Label proceed = new org.objectweb.asm.Label();
                                        visitJumpInsn(Opcodes.IFEQ, proceed);
                                        visitInsn(Opcodes.RETURN);
                                        visitLabel(proceed);
                                    } else if (stripMountHere) {
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mountViewContextMenu",
                                                "(Ljava/lang/Object;)V",
                                                false);
                                    } else if (greenTickHere) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mirrorGreenTick",
                                                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                                                false);
                                    } else if (pointMoveHere) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.FLOAD, 2);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "handlePointMove",
                                                "(Ljava/lang/Object;Ljava/lang/Object;F)Z",
                                                false);
                                        final org.objectweb.asm.Label proceed = new org.objectweb.asm.Label();
                                        visitJumpInsn(Opcodes.IFEQ, proceed);
                                        visitInsn(Opcodes.RETURN);
                                        visitLabel(proceed);
                                    } else if (dragTickHere) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.ALOAD, 2);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mirrorWarpDragMove",
                                                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V",
                                                false);
                                    } else if (weightAddHere) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.FLOAD, 2);
                                        visitVarInsn(Opcodes.ILOAD, 3);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mirrorWeightAdd",
                                                "(Ljava/lang/Object;Ljava/lang/Object;FZ)V",
                                                false);
                                    } else if (weightSetHere) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.FLOAD, 2);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mirrorWeightSet",
                                                "(Ljava/lang/Object;Ljava/lang/Object;F)V",
                                                false);
                                    } else if (actionDispatchHere) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "diagMouseAction",
                                                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                                                false);
                                    } else if (actionClaimHere) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.ALOAD, 2);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "diagSetAction",
                                                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                                                false);
                                    } else if (inputIngressHere) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "filterInput",
                                                "(Ljava/lang/Object;Ljava/lang/Object;)Z",
                                                false);
                                        final org.objectweb.asm.Label proceed = new org.objectweb.asm.Label();
                                        visitJumpInsn(Opcodes.IFEQ, proceed);
                                        visitInsn(Opcodes.RETURN);
                                        visitLabel(proceed);
                                        visitVarInsn(Opcodes.ALOAD, 0);
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "diagInputEvent",
                                                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                                                false);
                                    } else {
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mountViewContextMenu",
                                                "(Ljava/lang/Object;)V",
                                                false);
                                    }
                                }

                                @Override
                                public void visitMethodInsn(
                                        int opcode, String owner, String method, String desc, boolean isInterface) {
                                    super.visitMethodInsn(opcode, owner, method, desc, isInterface);
                                    if (renderHere
                                            && method.equals("updateScene")
                                            && desc.equals(HOST_LEGACY_AXIS_DRAW_DESCRIPTOR)) {
                                        super.visitVarInsn(Opcodes.ALOAD, 0);
                                        super.visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                "dev/turboism/adapter/cubism/warpalt/NativeArtMeshSymmetryBridge",
                                                "draw",
                                                "(Ljava/lang/Object;)V",
                                                false);
                                    }
                                }

                                @Override
                                public void visitInsn(final int opcode) {
                                    if (stripLayoutTail && opcode == Opcodes.RETURN) {
                                        visitVarInsn(Opcodes.ALOAD, 0);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "positionStripButton",
                                                "(Ljava/lang/Object;)V",
                                                false);
                                    }
                                    super.visitInsn(opcode);
                                }
                            };
                        }
                    },
                    () -> transformed[0]);
            if (transformedBytes == null) {
                outcome(Outcome.TARGET_UNCHANGED, "WARP_ALT_MIRROR_TARGET_UNCHANGED owner=" + className);
                return null;
            }
            outcome(Outcome.TARGET_TRANSFORMED, "WARP_ALT_MIRROR_TARGET_TRANSFORMED owner=" + className);
            if (!active.get()) return null;
            transformedOwners.add(className);
            return transformedBytes;
        } catch (RuntimeException failure) {
            reject(Outcome.TRANSFORMATION_FAILED, "WARP_ALT_MIRROR_TRANSFORMATION_FAILED owner=" + className);
            return null;
        }
    }

    /** @return the exact host class loader admitted by a successful transformation, or null */
    public ClassLoader admittedClassLoader() {
        return admittedClassLoader.get();
    }

    /** @return the latest fail-closed transformation outcome */
    public Outcome outcome() {
        return outcome.outcome();
    }

    /** @return whether the exact target method was transformed successfully */
    public boolean targetTransformed() {
        return active.get() && outcome.outcome() == Outcome.TARGET_TRANSFORMED;
    }

    /** @return internal names of targets that received a successful transformation */
    public Set<String> transformedOwners() {
        return Set.copyOf(transformedOwners);
    }

    /** Permanently prevents new patches before removal or restoration begins. */
    public void deactivate() {
        active.set(false);
    }

    /**
     * Computes the {@code onInputEvent_exe} method shape produced when this transformer rewrites
     * {@code CEViewContext} prior to downstream host-resolved hooks.
     *
     * @param profile the profile
     * @param reference the reference
     * @param loader the loader
     * @return the composed input ingress shape
     */
    public static java.util.List<String> composedInputIngressShape(
            final WarpAltMirrorHostProfile profile, final byte[] reference, final ClassLoader loader) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(reference, "reference");
        final byte[] transformed = new WarpAltMirrorNativeMethodTransformer(profile, loader)
                .transform(null, loader, profile.inputIngressOwner(), null, null, reference);
        if (transformed == null) {
            return null;
        }
        return ReviewedMethodShape.readObserved(
                CONTRACT_ID,
                "inputIngress",
                transformed,
                profile.inputIngressOwner(),
                profile.inputIngressMethod(),
                profile.inputIngressDescriptor());
    }

    /**
     * Each expectation is enforced on its own: gating one behind another would let a target
     * pass a check its owner declared, which this fail-closed boundary must never allow.
     */
    private boolean admit(
            final ClassLoader loader, final ProtectionDomain protectionDomain, final String owner, final byte[] bytes) {
        if (loader == null && (expectedClassLoader != null || expectedArtifact != null)) {
            reject(Outcome.BOOTSTRAP_LOADER_REJECTED, "WARP_ALT_MIRROR_BOOTSTRAP_LOADER_REJECTED");
            return false;
        }
        if (expectedClassLoader != null && loader != expectedClassLoader) {
            reject(Outcome.LOADER_MISMATCH, "WARP_ALT_MIRROR_LOADER_MISMATCH");
            return false;
        }
        if (expectedArtifact != null && !expectedArtifact.equals(codeSourcePath(protectionDomain))) {
            reject(Outcome.ARTIFACT_MISMATCH, "WARP_ALT_MIRROR_ARTIFACT_MISMATCH");
            return false;
        }
        final ClassLoader existing = admittedClassLoader.get();
        if (existing != null && existing != loader) {
            reject(Outcome.SECOND_LOADER_REJECTED, "WARP_ALT_MIRROR_SECOND_LOADER_REJECTED");
            return false;
        }
        if (!ReviewedHostContract.declaresTarget(targetOwners, owner)) {
            reject(Outcome.CLASS_BYTES_MISMATCH, "WARP_ALT_MIRROR_CLASS_BYTES_MISMATCH owner=" + owner);
            return false;
        }
        if (admittedClassLoader.compareAndSet(null, loader) || admittedClassLoader.get() == loader) return true;
        reject(Outcome.SECOND_LOADER_REJECTED, "WARP_ALT_MIRROR_SECOND_LOADER_REJECTED");
        return false;
    }

    /** Resolves the artifact path that defined the transformed class, or null. */
    private static Path codeSourcePath(final ProtectionDomain protectionDomain) {
        if (protectionDomain == null) return null;
        try {
            final CodeSource source = protectionDomain.getCodeSource();
            if (source == null || source.getLocation() == null) return null;
            return Path.of(source.getLocation().toURI());
        } catch (final URISyntaxException ignored) {
            return null;
        }
    }

    private void reject(final Outcome value, final String message) {
        outcome.set(value);
        diagnostic.accept(message);
    }

    private void outcome(final Outcome value, final String message) {
        outcome.set(value);
        diagnostic.accept(message);
    }

    /** Fail-closed transformation outcomes, surfaced for installation diagnostics. */
    public enum Outcome {
        /** None. */
        NONE,
        /** Target transformed. */
        TARGET_TRANSFORMED,
        /** Target unchanged. */
        TARGET_UNCHANGED,
        /** Retransform rejected. */
        RETRANSFORM_REJECTED,
        /** Bootstrap loader rejected. */
        BOOTSTRAP_LOADER_REJECTED,
        /** Loader mismatch. */
        LOADER_MISMATCH,
        /** Artifact mismatch. */
        ARTIFACT_MISMATCH,
        /** Class bytes mismatch. */
        CLASS_BYTES_MISMATCH,
        /** View access rejected. */
        VIEW_ACCESS_REJECTED,
        /** Second loader rejected. */
        SECOND_LOADER_REJECTED,
        /** Transformation failed. */
        TRANSFORMATION_FAILED
    }
}
