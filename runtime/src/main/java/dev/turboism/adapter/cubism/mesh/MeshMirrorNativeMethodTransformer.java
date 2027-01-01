package dev.turboism.adapter.cubism.mesh;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TransformOutcome;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** Exact-selector transformer for the recovered mesh mirror-axis operations. */
public final class MeshMirrorNativeMethodTransformer implements TargetedClassFileTransformer {
    private static final String BRIDGE = "dev/turboism/adapter/cubism/mesh/NativeMeshMirrorBridge";

    private final MeshMirrorHostProfile profile;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final java.util.Set<String> targetOwners;
    private final String hostClassName;
    private final Instrumentation helperInstrumentation;
    private final Consumer<String> diagnostic;
    private final AtomicReference<ClassLoader> admittedClassLoader = new AtomicReference<>();
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);
    private final Set<String> transformedOwners = ConcurrentHashMap.newKeySet();
    private final Map<String, byte[]> admittedDefinitions = new ConcurrentHashMap<>();
    private final AtomicBoolean active = new AtomicBoolean(true);

    /**
     * Creates a new {@code MeshMirrorNativeMethodTransformer} instance.
     *
     * @param profile the profile
     * @param expectedClassLoader the expected class loader
     */
    public MeshMirrorNativeMethodTransformer(
            final MeshMirrorHostProfile profile, final ClassLoader expectedClassLoader) {
        this(profile, expectedClassLoader, null, null, null, ignored -> {});
    }

    /**
     * PREMAIN transformer: admission is fixed to the exact artifact; loader is captured from first definition.
     *
     * @param profile the profile
     * @param expectedClassLoader the expected class loader
     * @param expectedArtifact the expected artifact
     * @param hostClassName the host class name
     * @param helperInstrumentation the helper instrumentation
     */
    public MeshMirrorNativeMethodTransformer(
            final MeshMirrorHostProfile profile,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact,
            final String hostClassName,
            final Instrumentation helperInstrumentation) {
        this(profile, expectedClassLoader, expectedArtifact, hostClassName, helperInstrumentation, ignored -> {});
    }

    /**
     * Creates a new {@code MeshMirrorNativeMethodTransformer} instance.
     *
     * @param profile the profile
     * @param expectedClassLoader the expected class loader
     * @param expectedArtifact the expected artifact
     * @param hostClassName the host class name
     * @param helperInstrumentation the helper instrumentation
     * @param diagnostic the diagnostic
     */
    public MeshMirrorNativeMethodTransformer(
            final MeshMirrorHostProfile profile,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact,
            final String hostClassName,
            final Instrumentation helperInstrumentation,
            final Consumer<String> diagnostic) {
        this(
                profile,
                expectedClassLoader,
                expectedArtifact,
                hostClassName,
                helperInstrumentation,
                java.util.Set.of(),
                diagnostic);
    }

    /**
     * Creates a transformer with proof for the actual loaded class definitions.
     *
     * @param profile bound selector contract
     * @param expectedClassLoader defining loader, or null before first definition
     * @param expectedArtifact artifact path, or null for an isolated bytecode fixture
     * @param hostClassName optional restriction to one target owner
     * @param helperInstrumentation instrumentation used to make the bridge available
     * @param targetOwners internal names the resolved contract declares
     * @param diagnostic diagnostic consumer
     */
    public MeshMirrorNativeMethodTransformer(
            final MeshMirrorHostProfile profile,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact,
            final String hostClassName,
            final Instrumentation helperInstrumentation,
            final java.util.Set<String> targetOwners,
            final Consumer<String> diagnostic) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.expectedClassLoader = expectedClassLoader;
        this.expectedArtifact = expectedArtifact == null
                ? null
                : expectedArtifact.toAbsolutePath().normalize();
        this.targetOwners = java.util.Set.copyOf(targetOwners);
        this.hostClassName = hostClassName == null ? null : hostClassName.replace('.', '/');
        this.helperInstrumentation = helperInstrumentation;
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }

    @Override
    public Set<String> targetInternalNames() {
        if (hostClassName != null) {
            return Set.of(hostClassName);
        }
        final java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        names.add(MeshMirrorHostProfile.INPUT_OWNER);
        names.add(profile.meshEditorOwner());
        names.add(profile.mirrorWidgetOwner());
        if (profile.mirrorAxisDrawOwner() != null) {
            names.add(profile.mirrorAxisDrawOwner());
        }
        final MeshMirrorHostProfile.LegacyAxisDraw legacy = profile.legacyAxisDraw();
        if (legacy != null) {
            names.add(legacy.enclosingOwner());
        }
        final MeshMirrorHostProfile.SelectedPointMove move = profile.selectedPointMove();
        if (move != null) {
            names.add(move.owner());
        }
        final MeshMirrorHostProfile.LinkedDeletion linked = profile.linkedDeletion();
        if (linked != null) {
            names.add(linked.pointActionOwner());
            names.add(linked.edgeActionOwner());
            names.add(linked.eraserActionOwner());
        }
        return Set.copyOf(names);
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
        if (!isTargetOwner(className)) return null;
        if (classBeingRedefined != null
                && (!className.equals(classBeingRedefined.getName().replace('.', '/'))
                        || classBeingRedefined.getClassLoader() != loader
                        || !admittedDefinitions.containsKey(className))) {
            reject(Outcome.RETRANSFORM_REJECTED, "MESH_MIRROR_RETRANSFORM_REJECTED owner=" + className);
            return null;
        }
        if (hostClassName != null && !hostClassName.equals(className)) return null;
        if (!admit(loader, protectionDomain, className, classfileBuffer, classBeingRedefined != null)) return null;

        final boolean[] transformed = {false};
        final boolean[] linkedInjected = {false};
        final int[] legacyAxisCalls = {0};
        final boolean[] legacyAxisInjected = {false};
        try {
            final byte[] transformedBytes = AdapterBytecode.rewriteClass(
                    classfileBuffer,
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
                            final Kind kind = kind(className, name, descriptor);
                            if (kind == null) return delegate;
                            transformed[0] = true;
                            return new MethodVisitor(Opcodes.ASM9, delegate) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    if (kind == Kind.SELECTED_POINT_MOVE) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mirrorMoveSelected",
                                                "(Ljava/lang/Object;)V",
                                                false);
                                    } else if (kind == Kind.EDGE_DELETE) {
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC, BRIDGE, "edgeDeleteActionEntered", "()V", false);
                                    } else if (kind == Kind.ERASER_DELETE) {
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "eraserDeleteActionEntered",
                                                "()V",
                                                false);
                                    } else if (kind == Kind.AXIS_INPUT) {
                                        visitVarInsn(Opcodes.ALOAD, 0);
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "axisInput",
                                                "(Ljava/lang/Object;Ljava/lang/Object;)Z",
                                                false);
                                        final org.objectweb.asm.Label continueLabel = new org.objectweb.asm.Label();
                                        visitJumpInsn(Opcodes.IFEQ, continueLabel);
                                        visitInsn(Opcodes.RETURN);
                                        visitLabel(continueLabel);
                                    } else if (kind == Kind.DRAW) {
                                        final int arg4Slot = BytecodeContractTable.load("mesh-mirror-native")
                                                .method("drawAxis")
                                                .hostSlot("arg4");
                                        visitVarInsn(Opcodes.ALOAD, 0);
                                        visitVarInsn(Opcodes.FLOAD, 1);
                                        visitVarInsn(Opcodes.ILOAD, 2);
                                        visitVarInsn(Opcodes.FLOAD, 3);
                                        visitVarInsn(Opcodes.ALOAD, arg4Slot);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "drawAxis",
                                                "(Ljava/lang/Object;FZFLjava/lang/Object;)Z",
                                                false);
                                        final org.objectweb.asm.Label continueLabel = new org.objectweb.asm.Label();
                                        visitJumpInsn(Opcodes.IFEQ, continueLabel);
                                        visitInsn(Opcodes.RETURN);
                                        visitLabel(continueLabel);
                                    }
                                }

                                /**
                                 * Linked deletion is injected by intercepting the host's own deletion
                                 * call rather than at a fixed offset, so the mirror step always lands
                                 * immediately before the host deletes. Operands are duplicated on the
                                 * stack; no local variable slots are allocated, so the host method's
                                 * own frame layout is untouched.
                                 */
                                @Override
                                public void visitMethodInsn(
                                        final int callOpcode,
                                        final String callOwner,
                                        final String callName,
                                        final String callDescriptor,
                                        final boolean isInterface) {
                                    if (kind == Kind.LEGACY_DRAW) {
                                        final MeshMirrorHostProfile.LegacyAxisDraw legacy = profile.legacyAxisDraw();
                                        if (legacy != null
                                                && callOwner.equals(legacy.callOwner())
                                                && callName.equals(legacy.callMethod())
                                                && callDescriptor.equals(legacy.callDescriptor())) {
                                            if (legacyAxisCalls[0] == legacy.callOrdinal()) {
                                                // The stack already carries the 8 draw operands. Gate
                                                // with a zero-reflection bridge check so disabled or
                                                // unrotated-without-handles frames jump directly to
                                                // the native INVOKESTATIC instruction with zero
                                                // reflection and zero boxing.
                                                final org.objectweb.asm.Label nativeCall =
                                                        new org.objectweb.asm.Label();
                                                final org.objectweb.asm.Label afterCall = new org.objectweb.asm.Label();
                                                visitMethodInsn(
                                                        Opcodes.INVOKESTATIC,
                                                        BRIDGE,
                                                        "isLegacyAxisOverrideActive",
                                                        "()Z",
                                                        false);
                                                visitJumpInsn(Opcodes.IFEQ, nativeCall);
                                                visitMethodInsn(
                                                        Opcodes.INVOKESTATIC,
                                                        BRIDGE,
                                                        "legacyAxisDraw",
                                                        "(Ljava/lang/Object;Ljava/lang/Object;"
                                                                + "Ljava/lang/Object;Ljava/lang/Object;"
                                                                + "FFILjava/lang/Object;)V",
                                                        false);
                                                visitJumpInsn(Opcodes.GOTO, afterCall);
                                                visitLabel(nativeCall);
                                                super.visitMethodInsn(
                                                        callOpcode, callOwner, callName, callDescriptor, isInterface);
                                                visitLabel(afterCall);
                                                legacyAxisInjected[0] = true;
                                                legacyAxisCalls[0]++;
                                                return;
                                            }
                                            legacyAxisCalls[0]++;
                                        }
                                        super.visitMethodInsn(
                                                callOpcode, callOwner, callName, callDescriptor, isInterface);
                                        return;
                                    }
                                    final MeshMirrorHostProfile.LinkedDeletion linked = profile.linkedDeletion();
                                    if (linked == null) {
                                        super.visitMethodInsn(
                                                callOpcode, callOwner, callName, callDescriptor, isInterface);
                                        return;
                                    }
                                    if (kind == Kind.POINT_DELETE
                                            && callOwner.equals(linked.pointDeleteOwner())
                                            && callName.equals(linked.pointDeleteMethod())
                                            && callDescriptor.equals(linked.pointDeleteDescriptor())) {
                                        // stack: editMode, sources, groupUndo
                                        visitInsn(Opcodes.DUP2);
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mirrorDeletePointAction",
                                                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V",
                                                false);
                                        linkedInjected[0] = true;
                                    } else if (kind == Kind.ERASER_DELETE
                                            && callOwner.equals(linked.eraserRemoveOwner())
                                            && callName.equals(linked.eraserRemoveMethod())
                                            && callDescriptor.equals(linked.eraserRemoveDescriptor())) {
                                        // stack: parent undo, handler, source edge list
                                        // The exact action parameters put pack in local 1 and the current
                                        // outer "Eraser" GroupUndo in local 3. Delete mirror counterparts
                                        // into that group separately, as 5.3.02 does, and leave all three
                                        // original operands untouched for the host's source deletion.
                                        visitInsn(Opcodes.DUP);
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.ALOAD, 3);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mirrorDeleteEraserEdges",
                                                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V",
                                                false);
                                        linkedInjected[0] = true;
                                    } else if (kind == Kind.ERASER_DELETE
                                            && callOwner.equals(linked.eraserPointRemoveOwner())
                                            && callName.equals(linked.eraserPointRemoveMethod())
                                            && callDescriptor.equals(linked.eraserPointRemoveDescriptor())) {
                                        // stack: parent undo, handler, source point list, false
                                        // Preserve the native operands while mirroring the same point list
                                        // into the current outer Eraser Undo immediately beforehand.
                                        visitInsn(Opcodes.DUP2);
                                        visitInsn(Opcodes.POP);
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.ALOAD, 3);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mirrorDeleteEraserPoints",
                                                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V",
                                                false);
                                        linkedInjected[0] = true;
                                    } else if (kind == Kind.EDGE_DELETE
                                            && callOwner.equals(linked.edgeRemoveOwner())
                                            && callName.equals(linked.edgeRemoveMethod())
                                            && callDescriptor.equals(linked.edgeRemoveDescriptor())) {
                                        // stack: mesh, edge
                                        visitInsn(Opcodes.DUP);
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "mirrorDeleteEdge",
                                                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                                                false);
                                        linkedInjected[0] = true;
                                    }
                                    super.visitMethodInsn(callOpcode, callOwner, callName, callDescriptor, isInterface);
                                    if (kind == Kind.EDGE_DELETE
                                            && callOwner.equals(linked.edgeUndoOwner())
                                            && callName.equals(linked.edgeUndoMethod())
                                            && callDescriptor.equals(linked.edgeUndoDescriptor())) {
                                        // The edge action keeps its undo group in a local, so capture it
                                        // as it is produced. It is consumed at the removeEdge site above,
                                        // which runs after the host's own snapshot undo is registered.
                                        visitInsn(Opcodes.DUP);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "rememberEdgeUndoGroup",
                                                "(Ljava/lang/Object;)V",
                                                false);
                                    }
                                }

                                @Override
                                public void visitInsn(final int opcode) {
                                    if (kind == Kind.POINT && opcode == Opcodes.ARETURN) {
                                        visitVarInsn(Opcodes.ALOAD, 0);
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "adjustPoint",
                                                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                                                false);
                                        visitTypeInsn(
                                                Opcodes.CHECKCAST,
                                                Type.getReturnType(descriptor).getInternalName());
                                    } else if (kind == Kind.AXIS_POINT && opcode == Opcodes.ARETURN) {
                                        visitVarInsn(Opcodes.ALOAD, 0);
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "adjustAxisPoint",
                                                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                                                false);
                                        visitTypeInsn(
                                                Opcodes.CHECKCAST,
                                                Type.getReturnType(descriptor).getInternalName());
                                    } else if (kind == Kind.HIT && opcode == Opcodes.IRETURN) {
                                        visitVarInsn(Opcodes.ALOAD, 0);
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitVarInsn(Opcodes.FLOAD, 2);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "adjustHit",
                                                "(ZLjava/lang/Object;Ljava/lang/Object;F)Z",
                                                false);
                                    } else if (kind == Kind.TOOL_ELIGIBILITY && opcode == Opcodes.IRETURN) {
                                        visitVarInsn(Opcodes.ALOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "adjustToolEligibility",
                                                "(ZLjava/lang/Object;)Z",
                                                false);
                                    } else if (kind == Kind.WIDGET && opcode == Opcodes.ARETURN) {
                                        visitVarInsn(Opcodes.ALOAD, 0);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "attachControl",
                                                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                                                false);
                                        visitTypeInsn(
                                                Opcodes.CHECKCAST,
                                                Type.getReturnType(descriptor).getInternalName());
                                    }
                                    super.visitInsn(opcode);
                                }
                            };
                        }
                    },
                    () -> transformed[0]
                            && (!isLinkedDeletionOwner(className) || linkedInjected[0])
                            && (!isLegacyAxisDrawOwner(className) || legacyAxisInjected[0]));
            if (!transformed[0]) {
                outcome(Outcome.TARGET_UNCHANGED, "MESH_MIRROR_TARGET_UNCHANGED owner=" + className);
                return null;
            }
            // Matching the enclosing action method is not enough: if the deletion call we
            // intercept is absent, the rewrite would be a no-op reported as success. Refuse it.
            if (isLinkedDeletionOwner(className) && !linkedInjected[0]) {
                reject(
                        Outcome.LINKED_DELETION_NOT_INJECTED,
                        "MESH_MIRROR_LINKED_DELETION_NOT_INJECTED owner=" + className);
                return null;
            }
            // Same rule for the legacy axis draw: matching C() is not proof that the axis
            // draw call was intercepted, so a silent no-op must fail closed as well.
            if (isLegacyAxisDrawOwner(className) && !legacyAxisInjected[0]) {
                reject(
                        Outcome.LEGACY_AXIS_DRAW_NOT_INJECTED,
                        "MESH_MIRROR_LEGACY_AXIS_DRAW_NOT_INJECTED owner=" + className);
                return null;
            }
            outcome(Outcome.TARGET_TRANSFORMED, "MESH_MIRROR_TARGET_TRANSFORMED owner=" + className);
            if (!active.get()) return null;
            admittedDefinitions.putIfAbsent(className, normalizedDefinition(classfileBuffer));
            transformedOwners.add(className);
            return transformedBytes;
        } catch (RuntimeException failure) {
            reject(Outcome.TRANSFORMATION_FAILED, "MESH_MIRROR_TRANSFORMATION_FAILED owner=" + className);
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
     * Each expectation is enforced on its own: gating one behind another would let a target
     * pass a check its owner declared, which this fail-closed boundary must never allow.
     */
    private boolean admit(
            final ClassLoader loader,
            final ProtectionDomain protectionDomain,
            final String owner,
            final byte[] bytes,
            final boolean replay) {
        if (loader == null && (expectedClassLoader != null || expectedArtifact != null)) {
            reject(Outcome.BOOTSTRAP_LOADER_REJECTED, "MESH_MIRROR_BOOTSTRAP_LOADER_REJECTED");
            return false;
        }
        if (expectedClassLoader != null && loader != expectedClassLoader) {
            reject(Outcome.LOADER_MISMATCH, "MESH_MIRROR_LOADER_MISMATCH");
            return false;
        }
        if (expectedArtifact != null && !expectedArtifact.equals(CodeSources.pathOf(protectionDomain))) {
            reject(Outcome.ARTIFACT_MISMATCH, "MESH_MIRROR_ARTIFACT_MISMATCH");
            return false;
        }
        final ClassLoader existing = admittedClassLoader.get();
        if (existing != null && loader != existing) {
            reject(Outcome.LOADER_MISMATCH, "MESH_MIRROR_LOADER_MISMATCH");
            return false;
        }
        // Retransformation can reorder the constant pool and omit debug data. A replay must
        // preserve the entire definition first admitted against the reviewed contract.
        // Upstream transformer order remains fixed: this transformer precedes mesh-session weaving.
        if (replay
                ? !java.util.Arrays.equals(admittedDefinitions.get(owner), normalizedDefinition(bytes))
                : !ReviewedHostContract.declaresTarget(targetOwners, owner)) {
            reject(Outcome.CLASS_BYTES_MISMATCH, "MESH_MIRROR_CLASS_BYTES_MISMATCH owner=" + owner);
            return false;
        }
        if (helperInstrumentation != null) {
            try {
                MeshMirrorHelperBootstrap.ensureAvailable(helperInstrumentation, loader);
            } catch (RuntimeException failure) {
                reject(Outcome.HELPER_UNAVAILABLE, "MESH_MIRROR_HELPER_UNAVAILABLE");
                return false;
            }
        }
        if (admittedClassLoader.compareAndSet(null, loader) || admittedClassLoader.get() == loader) return true;
        reject(Outcome.LOADER_MISMATCH, "MESH_MIRROR_LOADER_MISMATCH");
        return false;
    }

    private static byte[] normalizedDefinition(final byte[] bytes) {
        final ClassWriter writer = AdapterBytecode.newRawWriter();
        AdapterBytecode.newClassReader(bytes).accept(writer, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return writer.toByteArray();
    }

    private void outcome(final Outcome next, final String message) {
        outcome.set(next);
        report(message);
    }

    private void reject(final Outcome next, final String message) {
        outcome(next, message);
    }

    private void report(final String message) {
        FatalErrors.reportSafely(diagnostic, message);
    }

    private Kind kind(final String owner, final String name, final String descriptor) {
        if (MeshMirrorHostProfile.INPUT_OWNER.equals(owner)
                && MeshMirrorHostProfile.INPUT_METHOD.equals(name)
                && MeshMirrorHostProfile.INPUT_DESCRIPTOR.equals(descriptor)) return Kind.AXIS_INPUT;
        if (owner.equals(profile.meshEditorOwner())) {
            if (name.equals(profile.mirrorPointMethod()) && descriptor.equals(profile.mirrorPointDescriptor()))
                return Kind.POINT;
            if (name.equals(profile.mirrorAxisPointMethod()) && descriptor.equals(profile.mirrorPointDescriptor()))
                return Kind.AXIS_POINT;
            if (name.equals(profile.mirrorHitMethod()) && descriptor.equals(profile.mirrorHitDescriptor()))
                return Kind.HIT;
            final MeshMirrorHostProfile.ToolEligibility eligibility = profile.toolEligibility();
            if (eligibility != null && name.equals(eligibility.method()) && descriptor.equals(eligibility.descriptor()))
                return Kind.TOOL_ELIGIBILITY;
        }
        if (owner.equals(profile.mirrorWidgetOwner())
                && name.equals(profile.mirrorWidgetMethod())
                && descriptor.equals(profile.mirrorWidgetDescriptor())) return Kind.WIDGET;
        if (profile.mirrorAxisDrawOwner() != null
                && owner.equals(profile.mirrorAxisDrawOwner())
                && name.equals(profile.mirrorAxisDrawMethod())
                && descriptor.equals(profile.mirrorAxisDrawDescriptor())) return Kind.DRAW;
        final MeshMirrorHostProfile.LegacyAxisDraw legacy = profile.legacyAxisDraw();
        if (legacy != null
                && owner.equals(legacy.enclosingOwner())
                && name.equals(legacy.enclosingMethod())
                && descriptor.equals(legacy.enclosingDescriptor())) return Kind.LEGACY_DRAW;
        final MeshMirrorHostProfile.SelectedPointMove move = profile.selectedPointMove();
        if (move != null
                && owner.equals(move.owner())
                && name.equals(move.method())
                && descriptor.equals(move.descriptor())) return Kind.SELECTED_POINT_MOVE;
        final MeshMirrorHostProfile.LinkedDeletion linked = profile.linkedDeletion();
        if (linked != null) {
            if (owner.equals(linked.pointActionOwner())
                    && name.equals(linked.pointActionMethod())
                    && descriptor.equals(linked.pointActionDescriptor())) return Kind.POINT_DELETE;
            if (owner.equals(linked.edgeActionOwner())
                    && name.equals(linked.edgeActionMethod())
                    && descriptor.equals(linked.edgeActionDescriptor())) return Kind.EDGE_DELETE;
            if (owner.equals(linked.eraserActionOwner())
                    && name.equals(linked.eraserActionMethod())
                    && descriptor.equals(linked.eraserActionDescriptor())) return Kind.ERASER_DELETE;
        }
        return null;
    }

    private boolean isLinkedDeletionOwner(final String owner) {
        final MeshMirrorHostProfile.LinkedDeletion linked = profile.linkedDeletion();
        return linked != null
                && (linked.pointActionOwner().equals(owner)
                        || linked.edgeActionOwner().equals(owner)
                        || linked.eraserActionOwner().equals(owner));
    }

    private boolean isLegacyAxisDrawOwner(final String owner) {
        final MeshMirrorHostProfile.LegacyAxisDraw legacy = profile.legacyAxisDraw();
        return legacy != null && legacy.enclosingOwner().equals(owner);
    }

    private boolean isTargetOwner(final String owner) {
        if (MeshMirrorHostProfile.INPUT_OWNER.equals(owner)
                || profile.meshEditorOwner().equals(owner)
                || profile.mirrorWidgetOwner().equals(owner)
                || (profile.mirrorAxisDrawOwner() != null
                        && profile.mirrorAxisDrawOwner().equals(owner))) return true;
        final MeshMirrorHostProfile.LegacyAxisDraw legacy = profile.legacyAxisDraw();
        if (legacy != null && legacy.enclosingOwner().equals(owner)) return true;
        final MeshMirrorHostProfile.SelectedPointMove move = profile.selectedPointMove();
        if (move != null && move.owner().equals(owner)) return true;
        final MeshMirrorHostProfile.LinkedDeletion linked = profile.linkedDeletion();
        return linked != null
                && (linked.pointActionOwner().equals(owner)
                        || linked.edgeActionOwner().equals(owner)
                        || linked.eraserActionOwner().equals(owner));
    }

    /** Terminal outcome of this transformer's admission and weaving attempt. */
    public enum Outcome {
        /** No target class has been seen yet. */
        NONE,
        /** A target class was admitted and its methods were woven. */
        TARGET_TRANSFORMED,
        /** A target class was admitted but weaving changed nothing. */
        TARGET_UNCHANGED,
        /** The target transformed but the optional linked-deletion methods were not injected. */
        LINKED_DELETION_NOT_INJECTED,
        /** The enclosing guide pass matched but the legacy axis-draw call was not intercepted. */
        LEGACY_AXIS_DRAW_NOT_INJECTED,
        /** The class was defined by a ClassLoader other than the admitted one. */
        LOADER_MISMATCH,
        /** The class's code source did not digest-match the admitted artifact. */
        ARTIFACT_MISMATCH,
        /** The actual class definition differs from the selected contract's class pin. */
        CLASS_BYTES_MISMATCH,
        /** The class was defined by the bootstrap loader, which is never admitted. */
        BOOTSTRAP_LOADER_REJECTED,
        /** Replay lacks a previously admitted definition or its defining owner/loader identity. */
        RETRANSFORM_REJECTED,
        /** A required runtime helper class could not be injected into the host loader. */
        HELPER_UNAVAILABLE,
        /** Weaving threw; the class was left untransformed. */
        TRANSFORMATION_FAILED
    }

    private enum Kind {
        POINT,
        AXIS_POINT,
        HIT,
        TOOL_ELIGIBILITY,
        WIDGET,
        AXIS_INPUT,
        DRAW,
        LEGACY_DRAW,
        SELECTED_POINT_MOVE,
        POINT_DELETE,
        EDGE_DELETE,
        ERASER_DELETE
    }
}
