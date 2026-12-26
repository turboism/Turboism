package dev.turboism.adapter.bytecode;

import static org.objectweb.asm.Opcodes.ASM9;

import dev.turboism.core.runtime.work.FatalErrors;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Canonical leaf factory for all {@code :runtime} ASM {@link ClassReader} and {@link ClassWriter}
 * instances, Java 25 classfile version normalization, and version-preserving rewrite helpers.
 *
 * <p>Every bytecode transformer in {@code :runtime} opens readers and writers through this class so
 * Java 25 non-preview classfiles (major version 69) are safely normalized for ASM 9.7.1 on read and
 * restored on output, while loader-aware frame computation and non-frame writer flags stay explicit
 * and reviewable in one leaf package.</p>
 */
public final class AdapterBytecode {

    private static final String JAVA_OBJECT_INTERNAL_NAME = "java/lang/Object";

    /** Frame and stack recomputation, required after any instruction insertion. */
    private static final int FRAME_COMPUTING_FLAGS = ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS;

    /** Classfile suffix the resource-based hierarchy reader opens off the host class loader. */
    private static final String CLASS_RESOURCE_SUFFIX = ".class";

    /** Read flags for structural scans that only need declarations, not bodies. */
    private static final int DECLARATION_SCAN_FLAGS =
            ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES;

    /** Read flags for member-invocation scans, which need bodies but no debug metadata. */
    private static final int INVOCATION_SCAN_FLAGS = ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES;

    private static final int CLASS_HEADER_MIN_BYTES = 8;
    private static final int CLASS_MAGIC = 0xCAFEBABE;
    private static final int CLASS_MINOR_OFFSET = 4;
    private static final int CLASS_MAJOR_OFFSET = 6;
    private static final int BYTE_MASK = 0xFF;
    private static final int SHIFT_8 = 8;
    private static final int SHIFT_16 = 16;
    private static final int SHIFT_24 = 24;
    private static final int JDK_25_MAJOR_VERSION = 69;
    private static final int ASM_READER_MAX_MAJOR_VERSION = 68;

    /** Sentinel stored in {@link #SUPER_NAME_CACHE} when a resource is missing or has no superclass. */
    private static final String NO_SUPER_NAME = "";

    /**
     * Weak-keyed per-loader cache of declared supertype internal names so unloaded host and plugin
     * class loaders can be garbage collected while repeated frame merges avoid re-reading resources.
     */
    private static final Map<ClassLoader, ConcurrentHashMap<String, String>> SUPER_NAME_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private AdapterBytecode() {}

    /**
     * Opens an ASM {@link ClassReader}, normalizing non-preview Java 25 class headers for ASM 9.7.1.
     *
     * @param bytes raw classfile bytes
     * @return reader inspecting the supplied bytecode
     */
    public static ClassReader newClassReader(final byte[] bytes) {
        if (!isJava25NonPreview(bytes)) {
            return new ClassReader(bytes);
        }
        final byte[] normalized = bytes.clone();
        normalized[CLASS_MAJOR_OFFSET] = (byte) (ASM_READER_MAX_MAJOR_VERSION >>> SHIFT_8);
        normalized[CLASS_MAJOR_OFFSET + 1] = (byte) ASM_READER_MAX_MAJOR_VERSION;
        return new ClassReader(normalized);
    }

    /**
     * Wraps a {@link ClassVisitor} so normalized Java 25 inputs retain major version 69 on output.
     *
     * @param originalBytes raw classfile bytes before reader normalization
     * @param delegate downstream class visitor receiving restored version metadata
     * @return wrapper preserving original Java 25 major version, or {@code delegate} unchanged
     */
    public static ClassVisitor preservingClassVersion(final byte[] originalBytes, final ClassVisitor delegate) {
        if (!isJava25NonPreview(originalBytes)) {
            return delegate;
        }
        return new ClassVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visit(
                    final int version,
                    final int access,
                    final String name,
                    final String signature,
                    final String superName,
                    final String[] interfaces) {
                super.visit(JDK_25_MAJOR_VERSION, access, name, signature, superName, interfaces);
            }
        };
    }

    private static boolean isJava25NonPreview(final byte[] bytes) {
        if (bytes == null || bytes.length < CLASS_HEADER_MIN_BYTES) {
            return false;
        }
        final int magic = ((bytes[0] & BYTE_MASK) << SHIFT_24)
                | ((bytes[1] & BYTE_MASK) << SHIFT_16)
                | ((bytes[2] & BYTE_MASK) << SHIFT_8)
                | (bytes[3] & BYTE_MASK);
        if (magic != CLASS_MAGIC) {
            return false;
        }
        final int minor =
                ((bytes[CLASS_MINOR_OFFSET] & BYTE_MASK) << SHIFT_8) | (bytes[CLASS_MINOR_OFFSET + 1] & BYTE_MASK);
        final int major =
                ((bytes[CLASS_MAJOR_OFFSET] & BYTE_MASK) << SHIFT_8) | (bytes[CLASS_MAJOR_OFFSET + 1] & BYTE_MASK);
        return minor == 0 && major == JDK_25_MAJOR_VERSION;
    }

    /**
     * Returns a writer that recomputes stack and local maximums only ({@link ClassWriter#COMPUTE_MAXS}),
     * reusing the constant pool from {@code reader} without recomputing stack map frames.
     *
     * @param reader reader whose constant pool the writer reuses
     * @return a {@code COMPUTE_MAXS} writer bound to {@code reader}
     */
    public static ClassWriter newMaxsWriter(final ClassReader reader) {
        return new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
    }

    /**
     * Returns a writer that recomputes stack and local maximums only ({@link ClassWriter#COMPUTE_MAXS})
     * with a fresh constant pool and without recomputing stack map frames.
     *
     * @return a {@code COMPUTE_MAXS} writer
     */
    public static ClassWriter newMaxsWriter() {
        return new ClassWriter(ClassWriter.COMPUTE_MAXS);
    }

    /**
     * Returns a zero-flag writer ({@code flags = 0}) reusing the constant pool from {@code reader},
     * performing neither frame nor max recomputation.
     *
     * @param reader reader whose constant pool the writer reuses
     * @return a zero-flag writer bound to {@code reader}
     */
    public static ClassWriter newRawWriter(final ClassReader reader) {
        return new ClassWriter(reader, 0);
    }

    /**
     * Returns a zero-flag writer ({@code flags = 0}) with a fresh constant pool, performing neither
     * frame nor max recomputation.
     *
     * @return a zero-flag writer
     */
    public static ClassWriter newRawWriter() {
        return new ClassWriter(0);
    }

    /**
     * Returns a writer that recomputes frames and maximums, resolving supertypes on {@code loader}.
     *
     * <p>Supertype resolution uses the conservative {@code java/lang/Object} fallback for missing
     * optional metadata instead of throwing; see {@link #commonSuperClass(ClassLoader, String,
     * String)} for why, and for why that fallback does not guarantee verifier acceptance.</p>
     *
     * @param reader reader whose constant pool the writer reuses
     * @param loader loader that supplies hierarchy metadata, or {@code null} for the runtime loader
     * @return a frame-computing writer bound to {@code loader}
     */
    public static ClassWriter newFrameWriter(final ClassReader reader, final ClassLoader loader) {
        return newFrameWriter(loader, reader);
    }

    /**
     * Returns a writer that recomputes frames and maximums without a reader to copy from.
     *
     * @param loader loader that supplies hierarchy metadata, or {@code null} for the runtime loader
     * @return a frame-computing writer bound to {@code loader}
     */
    public static ClassWriter newFrameWriter(final ClassLoader loader) {
        return newFrameWriter(loader, null);
    }

    /**
     * Returns a writer that recomputes frames and maximums, resolving supertypes from classfile
     * resources instead of loaded classes.
     *
     * <p>A load-time {@link java.lang.instrument.ClassFileTransformer} runs before the class it
     * transforms is defined, so resolving a supertype with {@link Class#forName} can trigger a
     * premature definition or a {@link LinkageError}. Reading {@code <name>.class} from the host
     * loader inspects the same hierarchy without loading anything.</p>
     *
     * @param reader reader whose constant pool the writer reuses
     * @param loader loader that supplies the classfile resources, or {@code null} for the runtime loader
     * @return a frame-computing writer bound to {@code loader}
     */
    public static ClassWriter newResourceFrameWriter(final ClassReader reader, final ClassLoader loader) {
        final ClassLoader effectiveLoader = loader != null ? loader : AdapterBytecode.class.getClassLoader();
        return new ClassWriter(reader, FRAME_COMPUTING_FLAGS) {
            @Override
            protected ClassLoader getClassLoader() {
                return effectiveLoader;
            }

            @Override
            protected String getCommonSuperClass(final String left, final String right) {
                return resolveResourceCommonSuperClass(effectiveLoader, left, right);
            }
        };
    }

    /**
     * Returns a writer that recomputes frames and maximums and merges every mismatched pair to
     * {@code java/lang/Object}.
     *
     * <p>Use it for a patch that proves its own stack shapes and must never inspect the host
     * hierarchy, so no class loading and no resource read happens during frame computation.</p>
     *
     * @param reader reader whose constant pool the writer reuses, or {@code null} for a fresh pool
     * @return a frame-computing writer that never resolves a host supertype
     */
    public static ClassWriter newObjectFrameWriter(final ClassReader reader) {
        if (reader == null) {
            return new ClassWriter(FRAME_COMPUTING_FLAGS) {
                @Override
                protected String getCommonSuperClass(final String left, final String right) {
                    return JAVA_OBJECT_INTERNAL_NAME;
                }
            };
        }
        return new ClassWriter(reader, FRAME_COMPUTING_FLAGS) {
            @Override
            protected String getCommonSuperClass(final String left, final String right) {
                return JAVA_OBJECT_INTERNAL_NAME;
            }
        };
    }

    /**
     * Returns a writer that recomputes frames and maximums, resolving supertypes strictly from
     * caller-supplied classfile byte definitions.
     *
     * <p>Unlike {@link #newFrameWriter(ClassReader, ClassLoader)}, this writer fails closed with
     * {@link IllegalArgumentException} when a required hierarchy definition is missing, has a
     * mismatched internal class name, or triggers an unreviewed array type merge.</p>
     *
     * @param reader reader whose constant pool the writer reuses, or {@code null} for a fresh pool
     * @param definitions resolver mapping JVM internal class names to raw classfile bytes
     * @return a fail-closed frame-computing writer backed by {@code definitions}
     */
    public static ClassWriter newDefinitionFrameWriter(
            final ClassReader reader, final Function<String, byte[]> definitions) {
        Objects.requireNonNull(definitions, "definitions");
        return new DefinitionFrameWriter(reader, definitions);
    }

    /**
     * Reports whether a transform invocation matches an exact owner internal name, a required
     * expected class loader, and a non-null bytecode buffer.
     *
     * @param expectedOwner required JVM internal class name
     * @param className candidate JVM internal class name supplied to the transformer
     * @param expectedClassLoader required host class loader (must match {@code loader} by identity)
     * @param loader candidate class loader supplied to the transformer
     * @param classfileBuffer candidate classfile bytes
     * @return {@code true} when all required exact-target checks pass
     */
    public static boolean matchesExactTarget(
            final String expectedOwner,
            final String className,
            final ClassLoader expectedClassLoader,
            final ClassLoader loader,
            final byte[] classfileBuffer) {
        return classfileBuffer != null
                && expectedClassLoader != null
                && loader == expectedClassLoader
                && expectedOwner.equals(className);
    }

    /**
     * Reports whether a transform invocation matches an exact owner internal name, an optional
     * expected class loader ({@code null} matches any loader), and a non-null bytecode buffer.
     *
     * @param expectedOwner required JVM internal class name
     * @param className candidate JVM internal class name supplied to the transformer
     * @param expectedClassLoader optional host class loader, or {@code null} to accept any loader
     * @param loader candidate class loader supplied to the transformer
     * @param classfileBuffer candidate classfile bytes
     * @return {@code true} when the target class, optional loader, and buffer checks pass
     */
    public static boolean matchesOptionalLoaderTarget(
            final String expectedOwner,
            final String className,
            final ClassLoader expectedClassLoader,
            final ClassLoader loader,
            final byte[] classfileBuffer) {
        return classfileBuffer != null
                && expectedOwner.equals(className)
                && (expectedClassLoader == null || loader == expectedClassLoader);
    }

    /**
     * Rewrites classfile bytes with a frame-computing writer and {@link ClassReader#EXPAND_FRAMES},
     * preserving Java 25 major version 69 headers on output and returning {@code null} when
     * {@code shouldEmit} reports that the transform should fail closed.
     *
     * @param classfileBuffer raw classfile bytes
     * @param loader loader that supplies hierarchy metadata, or {@code null} for the runtime loader
     * @param visitorFactory factory wrapping the frame-computing {@link ClassVisitor}
     * @param shouldEmit predicate checked after visiting; {@code false} suppresses output
     * @return transformed bytecode, or {@code null} when {@code shouldEmit} returns {@code false}
     */
    public static byte[] rewriteClass(
            final byte[] classfileBuffer,
            final ClassLoader loader,
            final UnaryOperator<ClassVisitor> visitorFactory,
            final BooleanSupplier shouldEmit) {
        return rewriteClass(
                newClassReader(classfileBuffer),
                loader,
                writer -> preservingClassVersion(classfileBuffer, visitorFactory.apply(writer)),
                shouldEmit);
    }

    /**
     * Rewrites an already-opened {@link ClassReader} with a frame-computing writer and
     * {@link ClassReader#EXPAND_FRAMES}, returning {@code null} when {@code shouldEmit} fails.
     *
     * @param reader parsed class reader
     * @param loader loader that supplies hierarchy metadata, or {@code null} for the runtime loader
     * @param visitorFactory factory wrapping the frame-computing {@link ClassVisitor}
     * @param shouldEmit predicate checked after visiting; {@code false} suppresses output
     * @return transformed bytecode, or {@code null} when {@code shouldEmit} returns {@code false}
     */
    public static byte[] rewriteClass(
            final ClassReader reader,
            final ClassLoader loader,
            final UnaryOperator<ClassVisitor> visitorFactory,
            final BooleanSupplier shouldEmit) {
        final ClassWriter writer = newFrameWriter(reader, loader);
        reader.accept(visitorFactory.apply(writer), ClassReader.EXPAND_FRAMES);
        return shouldEmit.getAsBoolean() ? writer.toByteArray() : null;
    }

    /**
     * Rewrites a single exact-selector method with a frame-computing writer and
     * {@link ClassReader#EXPAND_FRAMES}, preserving Java 25 major version 69 headers on output and
     * returning {@code null} when {@code shouldEmit} fails.
     *
     * @param classfileBuffer raw classfile bytes
     * @param loader loader that supplies hierarchy metadata, or {@code null} for the runtime loader
     * @param methodName exact target method name
     * @param methodDescriptor exact target JVM method descriptor
     * @param methodVisitorFactory factory wrapping the matched method's delegate visitor
     * @param shouldEmit predicate checked after visiting; {@code false} suppresses output
     * @return transformed bytecode, or {@code null} when {@code shouldEmit} returns {@code false}
     */
    public static byte[] rewriteMethod(
            final byte[] classfileBuffer,
            final ClassLoader loader,
            final String methodName,
            final String methodDescriptor,
            final UnaryOperator<MethodVisitor> methodVisitorFactory,
            final BooleanSupplier shouldEmit) {
        return rewriteClass(
                classfileBuffer,
                loader,
                methodRewritingVisitor(
                        methodName,
                        methodDescriptor,
                        (delegate, ignoredVersion) -> methodVisitorFactory.apply(delegate)),
                shouldEmit);
    }

    /**
     * Rewrites a single exact-selector method with a frame-computing writer and
     * {@link ClassReader#EXPAND_FRAMES}, preserving Java 25 major version 69 headers on output,
     * passing the captured classfile version to {@code methodVisitorFactory}, and returning
     * {@code null} when {@code shouldEmit} fails.
     *
     * @param classfileBuffer raw classfile bytes
     * @param loader loader that supplies hierarchy metadata, or {@code null} for the runtime loader
     * @param methodName exact target method name
     * @param methodDescriptor exact target JVM method descriptor
     * @param methodVisitorFactory factory wrapping the matched method's delegate visitor with the
     *     captured classfile version
     * @param shouldEmit predicate checked after visiting; {@code false} suppresses output
     * @return transformed bytecode, or {@code null} when {@code shouldEmit} returns {@code false}
     */
    public static byte[] rewriteMethod(
            final byte[] classfileBuffer,
            final ClassLoader loader,
            final String methodName,
            final String methodDescriptor,
            final BiFunction<MethodVisitor, Integer, MethodVisitor> methodVisitorFactory,
            final BooleanSupplier shouldEmit) {
        return rewriteClass(
                classfileBuffer,
                loader,
                methodRewritingVisitor(methodName, methodDescriptor, methodVisitorFactory),
                shouldEmit);
    }

    /**
     * Rewrites a single exact-selector method on an already-opened {@link ClassReader} with a
     * frame-computing writer and {@link ClassReader#EXPAND_FRAMES}.
     *
     * @param reader parsed class reader
     * @param loader loader that supplies hierarchy metadata, or {@code null} for the runtime loader
     * @param methodName exact target method name
     * @param methodDescriptor exact target JVM method descriptor
     * @param methodVisitorFactory factory wrapping the matched method's delegate visitor
     * @param shouldEmit predicate checked after visiting; {@code false} suppresses output
     * @return transformed bytecode, or {@code null} when {@code shouldEmit} returns {@code false}
     */
    public static byte[] rewriteMethod(
            final ClassReader reader,
            final ClassLoader loader,
            final String methodName,
            final String methodDescriptor,
            final UnaryOperator<MethodVisitor> methodVisitorFactory,
            final BooleanSupplier shouldEmit) {
        return rewriteClass(
                reader,
                loader,
                methodRewritingVisitor(
                        methodName,
                        methodDescriptor,
                        (delegate, ignoredVersion) -> methodVisitorFactory.apply(delegate)),
                shouldEmit);
    }

    /**
     * Rewrites a single exact-selector method on an already-opened {@link ClassReader} with a
     * frame-computing writer and {@link ClassReader#EXPAND_FRAMES}, passing the captured classfile
     * version to {@code methodVisitorFactory}.
     *
     * @param reader parsed class reader
     * @param loader loader that supplies hierarchy metadata, or {@code null} for the runtime loader
     * @param methodName exact target method name
     * @param methodDescriptor exact target JVM method descriptor
     * @param methodVisitorFactory factory wrapping the matched method's delegate visitor with the
     *     captured classfile version
     * @param shouldEmit predicate checked after visiting; {@code false} suppresses output
     * @return transformed bytecode, or {@code null} when {@code shouldEmit} returns {@code false}
     */
    public static byte[] rewriteMethod(
            final ClassReader reader,
            final ClassLoader loader,
            final String methodName,
            final String methodDescriptor,
            final BiFunction<MethodVisitor, Integer, MethodVisitor> methodVisitorFactory,
            final BooleanSupplier shouldEmit) {
        return rewriteClass(
                reader, loader, methodRewritingVisitor(methodName, methodDescriptor, methodVisitorFactory), shouldEmit);
    }

    private static UnaryOperator<ClassVisitor> methodRewritingVisitor(
            final String methodName,
            final String methodDescriptor,
            final BiFunction<MethodVisitor, Integer, MethodVisitor> methodVisitorFactory) {
        return writer -> new ClassVisitor(ASM9, writer) {
            private int classVersion;

            @Override
            public void visit(
                    final int version,
                    final int access,
                    final String name,
                    final String signature,
                    final String superName,
                    final String[] interfaces) {
                this.classVersion = version;
                super.visit(version, access, name, signature, superName, interfaces);
            }

            @Override
            public MethodVisitor visitMethod(
                    final int access,
                    final String name,
                    final String descriptor,
                    final String signature,
                    final String[] exceptions) {
                final MethodVisitor delegate = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!methodName.equals(name) || !methodDescriptor.equals(descriptor)) {
                    return delegate;
                }
                return methodVisitorFactory.apply(delegate, classVersion);
            }
        };
    }

    /**
     * Reports whether the inspected bytecode declares a method with the given name and descriptor.
     *
     * @param reader parsed class reader
     * @param methodName exact method name
     * @param descriptor exact JVM method descriptor, or {@code null} to accept any descriptor
     * @return {@code true} when the class declares such a method
     */
    public static boolean hasDeclaredMethod(
            final ClassReader reader, final String methodName, final String descriptor) {
        final boolean[] found = new boolean[1];
        reader.accept(
                new ClassVisitor(ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String declaredDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (methodName.equals(name) && (descriptor == null || descriptor.equals(declaredDescriptor))) {
                            found[0] = true;
                        }
                        return null;
                    }
                },
                DECLARATION_SCAN_FLAGS);
        return found[0];
    }

    /**
     * Reports whether any method invokes a member declared on {@code ownerInternalName}.
     *
     * @param reader parsed class reader
     * @param ownerInternalName JVM internal name of the called class
     * @return {@code true} when at least one invocation targets {@code ownerInternalName}
     */
    public static boolean callsOwner(final ClassReader reader, final String ownerInternalName) {
        final boolean[] found = new boolean[1];
        reader.accept(
                new ClassVisitor(ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        return new MethodVisitor(ASM9) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String calledName,
                                    final String calledDescriptor,
                                    final boolean isInterface) {
                                if (ownerInternalName.equals(owner)) {
                                    found[0] = true;
                                }
                            }
                        };
                    }
                },
                INVOCATION_SCAN_FLAGS);
        return found[0];
    }

    /**
     * Resolves the internal binary name of the lowest common supertype of {@code left} and
     * {@code right} on {@code loader}, falling back to {@code java/lang/Object} when optional host
     * types are absent.
     *
     * <p>This deliberately diverges from ASM's default {@code getCommonSuperClass}, which throws
     * {@link TypeNotPresentException} for a type the loader cannot resolve. A weave hook runs
     * against a partially admitted host: the class being transformed is reachable, but optional
     * siblings it references may not be. Throwing there would abort the whole transform and leave
     * the host unpatched, so an unresolvable pair uses the conservative {@code java/lang/Object}
     * fallback instead.</p>
     *
     * <p>That fallback is not a validity guarantee. Merging to {@code java/lang/Object} discards
     * the type precision a later invocation or field instruction may require, which surfaces as a
     * {@link VerifyError} at class definition. A method-shape gate proves the reviewed body, not
     * verifier acceptance. Downstream JVM verification remains the authoritative check.</p>
     *
     * @param loader class loader inspected for hierarchy metadata, or {@code null} for the runtime loader
     * @param left internal name of the first merged type
     * @param right internal name of the second merged type
     * @return internal binary name of the common supertype
     */
    public static String commonSuperClass(final ClassLoader loader, final String left, final String right) {
        final ClassLoader effectiveLoader = loader != null ? loader : AdapterBytecode.class.getClassLoader();
        try {
            Class<?> leftType = Class.forName(left.replace('/', '.'), false, effectiveLoader);
            final Class<?> rightType = Class.forName(right.replace('/', '.'), false, effectiveLoader);
            if (leftType.isAssignableFrom(rightType)) {
                return left;
            }
            if (rightType.isAssignableFrom(leftType)) {
                return right;
            }
            if (leftType.isInterface() || rightType.isInterface()) {
                return JAVA_OBJECT_INTERNAL_NAME;
            }
            do {
                leftType = leftType.getSuperclass();
            } while (leftType != null && !leftType.isAssignableFrom(rightType));
            return leftType == null
                    ? JAVA_OBJECT_INTERNAL_NAME
                    : leftType.getName().replace('.', '/');
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return JAVA_OBJECT_INTERNAL_NAME;
        }
    }

    /**
     * Builds the frame-computing writer that defers supertype resolution to
     * {@link #commonSuperClass(ClassLoader, String, String)}.
     *
     * @param loader loader that supplies hierarchy metadata, or {@code null} for the runtime loader
     * @param reader reader whose constant pool the writer reuses, or {@code null}
     * @return a frame-computing writer bound to {@code loader}
     */
    private static ClassWriter newFrameWriter(final ClassLoader loader, final ClassReader reader) {
        return new ClassWriter(reader, FRAME_COMPUTING_FLAGS) {
            @Override
            protected ClassLoader getClassLoader() {
                return loader != null ? loader : super.getClassLoader();
            }

            @Override
            protected String getCommonSuperClass(final String left, final String right) {
                return commonSuperClass(loader, left, right);
            }
        };
    }

    /**
     * Resolves the lowest common supertype of two types from classfile resources, walking the
     * superclass chain only.
     *
     * @param loader loader that supplies the classfile resources
     * @param left internal name of the first merged type
     * @param right internal name of the second merged type
     * @return internal binary name of the common supertype, or {@code java/lang/Object} when the
     *     chain finds none
     */
    private static String resolveResourceCommonSuperClass(
            final ClassLoader loader, final String left, final String right) {
        if (JAVA_OBJECT_INTERNAL_NAME.equals(left) || JAVA_OBJECT_INTERNAL_NAME.equals(right)) {
            return JAVA_OBJECT_INTERNAL_NAME;
        }
        if (left.equals(right)) {
            return left;
        }
        try {
            final Set<String> leftAncestors = new HashSet<>();
            String cursor = left;
            while (cursor != null) {
                if (cursor.equals(right)) {
                    return right;
                }
                leftAncestors.add(cursor);
                cursor = readSuperName(loader, cursor);
            }
            cursor = right;
            while (cursor != null) {
                if (leftAncestors.contains(cursor)) {
                    return cursor;
                }
                cursor = readSuperName(loader, cursor);
            }
            return JAVA_OBJECT_INTERNAL_NAME;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return JAVA_OBJECT_INTERNAL_NAME;
        }
    }

    /**
     * Reads the declared superclass of one type from its classfile resource, caching the result per
     * {@link ClassLoader} so each {@code (loader, internalName)} resource is read at most once per
     * loader lifetime.
     *
     * @param loader loader that supplies the classfile resources
     * @param internalName JVM internal name to read
     * @return the superclass internal name, or {@code null} at {@code java/lang/Object} or when the
     *     resource is absent
     */
    private static String readSuperName(final ClassLoader loader, final String internalName) {
        if (loader == null || internalName == null || JAVA_OBJECT_INTERNAL_NAME.equals(internalName)) {
            return null;
        }
        final ConcurrentHashMap<String, String> byType;
        synchronized (SUPER_NAME_CACHE) {
            byType = SUPER_NAME_CACHE.computeIfAbsent(loader, ignored -> new ConcurrentHashMap<>());
        }
        final String cached = byType.computeIfAbsent(internalName, name -> loadSuperNameOrSentinel(loader, name));
        return NO_SUPER_NAME.equals(cached) ? null : cached;
    }

    private static String loadSuperNameOrSentinel(final ClassLoader loader, final String internalName) {
        try (InputStream stream = loader.getResourceAsStream(internalName + CLASS_RESOURCE_SUFFIX)) {
            if (stream == null) {
                return NO_SUPER_NAME;
            }
            final String superName = newClassReader(stream.readAllBytes()).getSuperName();
            return superName != null ? superName : NO_SUPER_NAME;
        } catch (final IOException missing) {
            return NO_SUPER_NAME;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return NO_SUPER_NAME;
        }
    }

    private static final class DefinitionFrameWriter extends ClassWriter {
        private final Function<String, byte[]> definitions;
        private final Map<String, ClassReader> metadata = new HashMap<>();

        private DefinitionFrameWriter(final ClassReader reader, final Function<String, byte[]> definitions) {
            super(reader, FRAME_COMPUTING_FLAGS);
            this.definitions = definitions;
        }

        private ClassReader type(final String name) {
            return metadata.computeIfAbsent(name, internalName -> {
                final byte[] bytes = definitions.apply(internalName);
                if (bytes == null) {
                    throw new IllegalArgumentException("unresolved hierarchy bytes " + internalName);
                }
                final ClassReader classReader = newClassReader(bytes);
                if (!internalName.equals(classReader.getClassName())) {
                    throw new IllegalArgumentException("hierarchy name mismatch " + internalName);
                }
                return classReader;
            });
        }

        private boolean ancestor(final String ancestor, final String child) {
            if (ancestor.equals(child) || JAVA_OBJECT_INTERNAL_NAME.equals(ancestor)) {
                return true;
            }
            if (JAVA_OBJECT_INTERNAL_NAME.equals(child)) {
                return false;
            }
            final ClassReader childReader = type(child);
            if (childReader.getSuperName() != null && ancestor(ancestor, childReader.getSuperName())) {
                return true;
            }
            for (final String iface : childReader.getInterfaces()) {
                if (ancestor(ancestor, iface)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        protected String getCommonSuperClass(final String first, final String second) {
            if (first.startsWith("[") || second.startsWith("[")) {
                throw new IllegalArgumentException("unreviewed array merge");
            }
            if (ancestor(first, second)) {
                return first;
            }
            if (ancestor(second, first)) {
                return second;
            }
            if ((type(first).getAccess() & Opcodes.ACC_INTERFACE) != 0
                    || (type(second).getAccess() & Opcodes.ACC_INTERFACE) != 0) {
                return JAVA_OBJECT_INTERNAL_NAME;
            }
            String cursor = first;
            do {
                cursor = type(cursor).getSuperName();
            } while (cursor != null && !ancestor(cursor, second));
            return cursor != null ? cursor : JAVA_OBJECT_INTERNAL_NAME;
        }
    }
}
