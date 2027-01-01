package dev.turboism.adapter.cubism.archive;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Exact-selector transformer that injects a pre-write extension hook into
 * {@code com.live2d.serialize.UUSerialize.serializeToFile} immediately before the native
 * {@code ArchiveWriter.write(File)} invocation.
 *
 * <p>The injected sequence ({@code DUP2} followed by
 * {@link NativeDocumentArchiveBridge#beforeArchiveWrite(Object, java.io.File)}) preserves the
 * operand stack, allocates zero scratch locals, and never touches {@code serialize_exe},
 * {@code serializeToBytes}, or {@code deserialize_exe}, keeping full composition compatibility
 * with {@code RuntimeExportAccelerationHookContributor} and
 * {@code ModelOpenAccelerationHookContributor}.</p>
 */
public final class DocumentArchiveSaveTransformer implements TargetedClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load(DocumentArchiveHostProfile.TABLE);
    private static final String BRIDGE = "dev/turboism/adapter/cubism/archive/NativeDocumentArchiveBridge";
    private static final String BEFORE_ARCHIVE_WRITE_METHOD = "beforeArchiveWrite";
    private static final String BEFORE_ARCHIVE_WRITE_DESCRIPTOR = "(Ljava/lang/Object;Ljava/io/File;)V";

    private final DocumentArchiveHostProfile profile;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final Consumer<String> diagnostic;
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final AtomicInteger matches = new AtomicInteger();

    /**
     * Creates a transformer bound to one reviewed host profile, loader, and artifact.
     *
     * @param profile reviewed host profile
     * @param expectedClassLoader expected Cubism host class loader, or null to skip loader check
     * @param expectedArtifact expected Cubism host artifact path, or null to skip artifact check
     * @param diagnostic sink for diagnostic messages
     */
    public DocumentArchiveSaveTransformer(
            final DocumentArchiveHostProfile profile,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact,
            final Consumer<String> diagnostic) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.expectedClassLoader = expectedClassLoader;
        this.expectedArtifact = expectedArtifact == null
                ? null
                : expectedArtifact.toAbsolutePath().normalize();
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }

    /** Disables further transformations. */
    public void deactivate() {
        active.set(false);
    }

    /**
     * Returns the number of target class definitions transformed by this transformer.
     *
     * @return count of transformed classes
     */
    public int matches() {
        return matches.get();
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(profile.uuSerializeClass());
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (!active.get()
                || className == null
                || classfileBuffer == null
                || !className.equals(profile.uuSerializeClass())) {
            return null;
        }
        if (expectedClassLoader != null && loader != expectedClassLoader) {
            diagnostic.accept("DOCUMENT_ARCHIVE_SAVE_LOADER_MISMATCH owner=" + className);
            return null;
        }
        if (expectedArtifact != null && !expectedArtifact.equals(CodeSources.pathOf(protectionDomain))) {
            diagnostic.accept("DOCUMENT_ARCHIVE_SAVE_ARTIFACT_MISMATCH owner=" + className);
            return null;
        }
        try {
            final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
            if (HostClassWriters.callsOwner(reader, BRIDGE)) {
                return null;
            }
            final String targetMethod = profile.uuSerializeToFileMethod();
            final String targetDescriptor = profile.uuSerializeToFileDescriptor();
            final String writerOwner = profile.archiveWriterClass();
            final String writerWriteMethod = profile.archiveWriterWriteMethod();
            final String writerWriteDescriptor = profile.archiveWriterWriteDescriptor();
            final int[] writeCallSites = {0};

            final byte[] rewritten = AdapterBytecode.rewriteClass(
                    classfileBuffer,
                    loader,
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
                            if ((access & Opcodes.ACC_STATIC) != 0
                                    || !targetMethod.equals(name)
                                    || !targetDescriptor.equals(descriptor)) {
                                return delegate;
                            }
                            return new MethodVisitor(Opcodes.ASM9, delegate) {
                                @Override
                                public void visitMethodInsn(
                                        final int opcode,
                                        final String owner,
                                        final String methodName,
                                        final String methodDesc,
                                        final boolean isInterface) {
                                    if (opcode == Opcodes.INVOKEVIRTUAL
                                            && writerOwner.equals(owner)
                                            && writerWriteMethod.equals(methodName)
                                            && writerWriteDescriptor.equals(methodDesc)) {
                                        writeCallSites[0]++;
                                        super.visitInsn(Opcodes.DUP2);
                                        super.visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                BEFORE_ARCHIVE_WRITE_METHOD,
                                                BEFORE_ARCHIVE_WRITE_DESCRIPTOR,
                                                false);
                                    }
                                    super.visitMethodInsn(opcode, owner, methodName, methodDesc, isInterface);
                                }
                            };
                        }
                    },
                    () -> writeCallSites[0] == 1);
            if (rewritten == null) {
                diagnostic.accept(
                        "DOCUMENT_ARCHIVE_SAVE_CALLSITE_MISMATCH owner=" + className + " matched=" + writeCallSites[0]);
                return null;
            }
            matches.incrementAndGet();
            return rewritten;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnostic.accept("DOCUMENT_ARCHIVE_SAVE_TRANSFORM_FAILED owner=" + className + " error=" + failure);
            return null;
        }
    }
}
