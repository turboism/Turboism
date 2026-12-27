package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.util.function.UnaryOperator;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Shared ASM framing, validation, and prefix-emission helpers for mesh-edit patchers. */
final class MeshEditAsmSupport {

    private static final String CONTRACT_ID = "meshedit-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final int ASM_API = Opcodes.ASM9;
    static final int STATUS_TRUE = 1;
    static final int STATUS_FALSE = 0;

    static final String OBJECT_INTERNAL = "java/lang/Object";
    static final String OBJECT_DESC = "Ljava/lang/Object;";
    private static final String MESHEDIT_BRIDGE_PREFIX = "dev/turboism/adapter/cubism/optimization/meshedit/";

    /** Callback receiving field declarations during class metadata or structure scanning. */
    @FunctionalInterface
    interface FieldScanner {
        void visitField(String name, String desc);
    }

    /** Callback receiving method declarations during metadata-only class scanning. */
    @FunctionalInterface
    interface MethodMetadataScanner {
        void visitMethod(String name, String desc);
    }

    /** Callback returning an optional {@link MethodVisitor} during bytecode structure surveys. */
    @FunctionalInterface
    interface MethodStructureScanner {
        MethodVisitor visitMethod(String name, String desc);
    }

    /** Callback dispatching per-method {@link MethodVisitor} wrappers during class rewriting. */
    @FunctionalInterface
    interface MethodRewriter {
        MethodVisitor rewrite(String name, String desc, MethodVisitor delegate);
    }

    /** Callback emitting bytecode instructions at method entry ({@code visitCode}). */
    @FunctionalInterface
    interface MethodPrefixEmitter {
        void emit(MethodVisitor mv);
    }

    private MeshEditAsmSupport() {}

    /**
     * Fails closed when expected host bytecode structure does not match any supported shape.
     *
     * @param condition invariant required for safe bytecode patching
     * @param message diagnostic reason when rejected
     */
    static void requireShape(final boolean condition, final String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    /**
     * Creates a frame-computing writer that resolves host types without linking unloaded classes.
     *
     * @param reader source class reader used for constant-pool sharing
     * @param fallbackLoader nullable classloader capable of inspecting host superclasses
     * @return configured class writer computing frames and max stack/locals
     */
    static ClassWriter newClassWriter(final ClassReader reader, final ClassLoader fallbackLoader) {
        return HostClassWriters.newFrameWriter(reader, fallbackLoader);
    }

    /**
     * Parses a class without expanding frames before frame recomputation.
     *
     * @param classBytes raw JVM class bytes
     * @return reader instance
     */
    static ClassReader newClassReader(final byte[] classBytes) {
        return AdapterBytecode.newClassReader(classBytes);
    }

    /**
     * Scans field and method declarations without parsing method bodies.
     *
     * @param reader parsed host class reader
     * @param fieldScanner optional callback for field declarations
     * @param methodScanner optional callback for method declarations
     */
    static void scanMetadata(
            final ClassReader reader, final FieldScanner fieldScanner, final MethodMetadataScanner methodScanner) {
        reader.accept(
                new ClassVisitor(ASM_API) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final Object value) {
                        if (fieldScanner != null) {
                            fieldScanner.visitField(name, desc);
                        }
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (methodScanner != null) {
                            methodScanner.visitMethod(name, desc);
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    /**
     * Verifies via metadata-only scan that a required method declaration exists on the class.
     *
     * @param reader parsed host class reader
     * @param methodName required JVM method name
     * @param methodDesc required JVM method descriptor
     * @param missingMessage diagnostic error message when absent
     */
    static void requireMethod(
            final ClassReader reader, final String methodName, final String methodDesc, final String missingMessage) {
        final boolean[] found = new boolean[1];
        scanMetadata(reader, null, (name, desc) -> {
            if (methodName.equals(name) && methodDesc.equals(desc)) {
                found[0] = true;
            }
        });
        requireShape(found[0], missingMessage);
    }

    /**
     * Scans method bytecode structure without parsing debug attributes or frames.
     *
     * @param reader parsed host class reader
     * @param methodScanner callback returning an optional method visitor per method
     */
    static void scanStructure(final ClassReader reader, final MethodStructureScanner methodScanner) {
        scanStructure(reader, null, methodScanner);
    }

    /**
     * Scans field declarations and method bytecode structure without parsing debug attributes or
     * frames.
     *
     * @param reader parsed host class reader
     * @param fieldScanner optional callback for field declarations
     * @param methodScanner optional callback returning an optional method visitor per method
     */
    static void scanStructure(
            final ClassReader reader, final FieldScanner fieldScanner, final MethodStructureScanner methodScanner) {
        reader.accept(
                new ClassVisitor(ASM_API) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final Object value) {
                        if (fieldScanner != null) {
                            fieldScanner.visitField(name, desc);
                        }
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        return methodScanner != null ? methodScanner.visitMethod(name, desc) : null;
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    /**
     * Rewrites class methods with frame recomputation ({@link ClassReader#SKIP_FRAMES}).
     *
     * @param reader parsed host class reader
     * @param fallbackLoader nullable classloader capable of inspecting host superclasses
     * @param rewriter callback wrapping non-null delegate method visitors
     * @return transformed JVM class bytes
     */
    static byte[] rewriteMethods(
            final ClassReader reader, final ClassLoader fallbackLoader, final MethodRewriter rewriter) {
        final ClassWriter writer = newClassWriter(reader, fallbackLoader);
        reader.accept(
                new ClassVisitor(ASM_API, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if (mv == null) {
                            return null;
                        }
                        return rewriter.rewrite(name, desc, mv);
                    }
                },
                ClassReader.SKIP_FRAMES);
        return writer.toByteArray();
    }

    /**
     * Rewrites a single method matching {@code methodName} and {@code methodDesc}.
     *
     * @param reader parsed host class reader
     * @param fallbackLoader nullable classloader capable of inspecting host superclasses
     * @param methodName target JVM method name
     * @param methodDesc target JVM method descriptor
     * @param wrapper factory wrapping the target method's delegate visitor
     * @return transformed JVM class bytes
     */
    static byte[] rewriteMethod(
            final ClassReader reader,
            final ClassLoader fallbackLoader,
            final String methodName,
            final String methodDesc,
            final UnaryOperator<MethodVisitor> wrapper) {
        return rewriteMethods(
                reader,
                fallbackLoader,
                (name, desc, mv) -> methodName.equals(name) && methodDesc.equals(desc) ? wrapper.apply(mv) : mv);
    }

    /**
     * Injects bytecode at entry of a single method matching {@code methodName} and
     * {@code methodDesc}.
     *
     * @param reader parsed host class reader
     * @param fallbackLoader nullable classloader capable of inspecting host superclasses
     * @param methodName target JVM method name
     * @param methodDesc target JVM method descriptor
     * @param prefixEmitter emitter invoked at {@link MethodVisitor#visitCode()}
     * @return transformed JVM class bytes
     */
    static byte[] rewriteMethodPrefix(
            final ClassReader reader,
            final ClassLoader fallbackLoader,
            final String methodName,
            final String methodDesc,
            final MethodPrefixEmitter prefixEmitter) {
        return rewriteMethod(reader, fallbackLoader, methodName, methodDesc, mv -> prefixVisitor(mv, prefixEmitter));
    }

    /**
     * Wraps a {@link MethodVisitor} so {@code prefixEmitter} runs immediately upon
     * {@link MethodVisitor#visitCode()}.
     *
     * @param mv delegate method visitor
     * @param prefixEmitter emitter invoked at method entry
     * @return wrapped method visitor
     */
    static MethodVisitor prefixVisitor(final MethodVisitor mv, final MethodPrefixEmitter prefixEmitter) {
        return new MethodVisitor(ASM_API, mv) {
            @Override
            public void visitCode() {
                super.visitCode();
                prefixEmitter.emit(this);
            }
        };
    }

    /**
     * Checks whether any method already references a mesh-edit acceleration bridge class.
     *
     * @param reader parsed host class reader
     * @return {@code true} if the class was already instrumented
     */
    static boolean isAlreadyInstrumented(final ClassReader reader) {
        final boolean[] found = new boolean[1];
        scanStructure(reader, (name, desc) -> new MethodVisitor(ASM_API) {
            @Override
            public void visitMethodInsn(
                    final int opcode,
                    final String owner,
                    final String methodName,
                    final String methodDesc,
                    final boolean isInterface) {
                if (owner.startsWith(MESHEDIT_BRIDGE_PREFIX)) {
                    found[0] = true;
                }
            }
        });
        return found[0];
    }

    /**
     * Emits early return handling when a bridge returns an object, sentinel null, or null fallback.
     *
     * @param mv target method visitor positioned before the original instructions
     * @param bridgeOwner internal name of the Java bridge class
     * @param sentinelField static sentinel field representing a resolved null result
     * @param targetTypeInternal internal class name returned after casting non-sentinel hits
     */
    static void emitSentinelObjectReturnOrFallback(
            final MethodVisitor mv,
            final String bridgeOwner,
            final String sentinelField,
            final String targetTypeInternal) {
        final Label hitLabel = new Label();
        final Label fallbackLabel = new Label();
        mv.visitInsn(Opcodes.DUP);
        mv.visitJumpInsn(Opcodes.IFNULL, fallbackLabel);
        mv.visitInsn(Opcodes.DUP);
        mv.visitFieldInsn(Opcodes.GETSTATIC, bridgeOwner, sentinelField, OBJECT_DESC);
        mv.visitJumpInsn(Opcodes.IF_ACMPNE, hitLabel);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitLabel(hitLabel);
        mv.visitTypeInsn(Opcodes.CHECKCAST, targetTypeInternal);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitLabel(fallbackLabel);
        mv.visitInsn(Opcodes.POP);
    }

    /**
     * Emits early boolean return for three-state bridges returning {@code -1} on fallback.
     *
     * @param mv target method visitor positioned after placing the int status on stack
     */
    static void emitTriStateBooleanReturnOrFallback(final MethodVisitor mv) {
        final Label trueLabel = new Label();
        final Label fallbackLabel = new Label();
        mv.visitInsn(Opcodes.DUP);
        mv.visitJumpInsn(Opcodes.IFLT, fallbackLabel);
        mv.visitJumpInsn(Opcodes.IFNE, trueLabel);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(trueLabel);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(fallbackLabel);
        mv.visitInsn(Opcodes.POP);
    }
}
