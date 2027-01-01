package dev.turboism.adapter.cubism.optimization;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/**
 * Thin optimization-package facade delegating reader, writer, and rewrite factories to
 * {@link AdapterBytecode}.
 *
 * <p><strong>Deprecated compatibility facade:</strong> new code must call {@link AdapterBytecode}
 * directly. This facade is retained strictly for the existing legacy callers under
 * {@code adapter.cubism.optimization}; {@code FrameWriterNoClassForNameGuardTest} enforces that no
 * new files reference {@code HostClassWriters}.</p>
 */
public final class HostClassWriters {

    private HostClassWriters() {}

    /**
     * Opens an ASM {@link ClassReader}, normalizing non-preview Java 25 class headers for ASM 9.7.1.
     *
     * @param bytes raw classfile bytes
     * @return reader inspecting the supplied bytecode
     */
    public static ClassReader newClassReader(final byte[] bytes) {
        return AdapterBytecode.newClassReader(bytes);
    }

    /**
     * Wraps a {@link ClassVisitor} so normalized Java 25 inputs retain major version 69 on output.
     *
     * @param originalBytes raw classfile bytes before reader normalization
     * @param delegate downstream class visitor receiving restored version metadata
     * @return wrapper preserving original Java 25 major version, or {@code delegate} unchanged
     */
    public static ClassVisitor preservingClassVersion(final byte[] originalBytes, final ClassVisitor delegate) {
        return AdapterBytecode.preservingClassVersion(originalBytes, delegate);
    }

    /**
     * Returns a writer that recomputes frames and maximums, resolving supertypes from classfile
     * resources on {@code loader} without loading or linking classes.
     *
     * @param reader reader whose constant pool the writer reuses
     * @param loader loader that supplies hierarchy resources, or {@code null} for the runtime loader
     * @return a frame-computing writer bound to {@code loader}
     */
    public static ClassWriter newFrameWriter(final ClassReader reader, final ClassLoader loader) {
        return AdapterBytecode.newFrameWriter(reader, loader);
    }

    /**
     * Returns a writer that recomputes frames and maximums without a reader to copy from, resolving
     * supertypes from classfile resources on {@code loader} without loading or linking classes.
     *
     * @param loader loader that supplies hierarchy resources, or {@code null} for the runtime loader
     * @return a frame-computing writer bound to {@code loader}
     */
    public static ClassWriter newFrameWriter(final ClassLoader loader) {
        return AdapterBytecode.newFrameWriter(loader);
    }

    /**
     * Returns a writer that recomputes frames and maximums, resolving supertypes from classfile
     * resources instead of loaded classes (equivalent to {@link #newFrameWriter(ClassReader, ClassLoader)}).
     *
     * @param reader reader whose constant pool the writer reuses
     * @param loader loader that supplies the classfile resources, or {@code null} for the runtime loader
     * @return a frame-computing writer bound to {@code loader}
     */
    public static ClassWriter newResourceFrameWriter(final ClassReader reader, final ClassLoader loader) {
        return AdapterBytecode.newResourceFrameWriter(reader, loader);
    }

    /**
     * Returns a writer that recomputes frames and maximums and merges every mismatched pair to
     * {@code java/lang/Object}.
     *
     * @param reader reader whose constant pool the writer reuses, or {@code null} for a fresh pool
     * @return a frame-computing writer that never resolves a host supertype
     */
    public static ClassWriter newObjectFrameWriter(final ClassReader reader) {
        return AdapterBytecode.newObjectFrameWriter(reader);
    }

    /**
     * Returns a writer that recomputes frames and maximums, resolving supertypes strictly from
     * caller-supplied classfile byte definitions.
     *
     * @param reader reader whose constant pool the writer reuses, or {@code null} for a fresh pool
     * @param definitions resolver mapping JVM internal class names to raw classfile bytes
     * @return a fail-closed frame-computing writer backed by {@code definitions}
     */
    public static ClassWriter newDefinitionFrameWriter(
            final ClassReader reader, final Function<String, byte[]> definitions) {
        return AdapterBytecode.newDefinitionFrameWriter(reader, definitions);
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
        return AdapterBytecode.matchesExactTarget(
                expectedOwner, className, expectedClassLoader, loader, classfileBuffer);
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
        return AdapterBytecode.matchesOptionalLoaderTarget(
                expectedOwner, className, expectedClassLoader, loader, classfileBuffer);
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
        return AdapterBytecode.rewriteClass(classfileBuffer, loader, visitorFactory, shouldEmit);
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
        return AdapterBytecode.rewriteClass(reader, loader, visitorFactory, shouldEmit);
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
        return AdapterBytecode.rewriteMethod(
                classfileBuffer, loader, methodName, methodDescriptor, methodVisitorFactory, shouldEmit);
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
        return AdapterBytecode.rewriteMethod(
                classfileBuffer, loader, methodName, methodDescriptor, methodVisitorFactory, shouldEmit);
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
        return AdapterBytecode.rewriteMethod(
                reader, loader, methodName, methodDescriptor, methodVisitorFactory, shouldEmit);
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
        return AdapterBytecode.rewriteMethod(
                reader, loader, methodName, methodDescriptor, methodVisitorFactory, shouldEmit);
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
        return AdapterBytecode.hasDeclaredMethod(reader, methodName, descriptor);
    }

    /**
     * Reports whether any method invokes a member declared on {@code ownerInternalName}.
     *
     * @param reader parsed class reader
     * @param ownerInternalName JVM internal name of the called class
     * @return {@code true} when at least one invocation targets {@code ownerInternalName}
     */
    public static boolean callsOwner(final ClassReader reader, final String ownerInternalName) {
        return AdapterBytecode.callsOwner(reader, ownerInternalName);
    }

    /**
     * Resolves the internal binary name of the lowest common supertype of {@code left} and
     * {@code right} from classfile resources on {@code loader} without loading classes, falling
     * back to {@code java/lang/Object} when optional host types are absent.
     *
     * @param loader class loader inspected for classfile resources, or {@code null} for the runtime loader
     * @param left internal name of the first merged type
     * @param right internal name of the second merged type
     * @return internal binary name of the common supertype
     */
    public static String commonSuperClass(final ClassLoader loader, final String left, final String right) {
        return AdapterBytecode.commonSuperClass(loader, left, right);
    }
}
