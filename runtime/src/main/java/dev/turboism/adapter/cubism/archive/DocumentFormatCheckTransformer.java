package dev.turboism.adapter.cubism.archive;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Exact-selector transformer that extends Cubism Editor's project file format checks
 * ({@code com.live2d.cubism.g} / {@code com.live2d.cubism.h} methods {@code a}, {@code b}, {@code c})
 * to recognize {@code .tcmo3} and {@code .tcan3} archives while keeping {@code .cmo3} and
 * {@code .can3} behavior completely intact.
 */
public final class DocumentFormatCheckTransformer implements ClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load(DocumentArchiveHostProfile.TABLE);
    private static final String BRIDGE = "dev/turboism/adapter/cubism/archive/NativeDocumentArchiveBridge";
    private static final String FILE_BRIDGE_DESCRIPTOR = "(Ljava/io/File;)Z";

    private final DocumentArchiveHostProfile profile;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final Consumer<String> diagnostic;
    private final AtomicBoolean active = new AtomicBoolean(true);

    /**
     * Creates a transformer bound to one reviewed host profile, loader, and artifact.
     *
     * @param profile reviewed host profile
     * @param expectedClassLoader expected Cubism host class loader, or null to skip loader check
     * @param expectedArtifact expected Cubism host artifact path, or null to skip artifact check
     * @param diagnostic sink for diagnostic messages
     */
    public DocumentFormatCheckTransformer(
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
                || !className.equals(profile.formatCheckOwner())) {
            return null;
        }
        if (expectedClassLoader != null && loader != expectedClassLoader) {
            diagnostic.accept("DOCUMENT_ARCHIVE_FORMAT_LOADER_MISMATCH owner=" + className);
            return null;
        }
        if (expectedArtifact != null && !expectedArtifact.equals(CodeSources.pathOf(protectionDomain))) {
            diagnostic.accept("DOCUMENT_ARCHIVE_FORMAT_ARTIFACT_MISMATCH owner=" + className);
            return null;
        }
        try {
            final boolean[] patchedA = {false};
            final boolean[] patchedB = {false};
            final boolean[] patchedC = {false};
            final String projectMethod = profile.formatCheckProjectMethod();
            final String modelMethod = profile.formatCheckModelMethod();
            final String animationMethod = profile.formatCheckAnimationMethod();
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
                                    || !profile.formatCheckDescriptor().equals(descriptor)) {
                                return delegate;
                            }
                            final String bridgeMethod;
                            if (projectMethod.equals(name)) {
                                patchedA[0] = true;
                                bridgeMethod = "isStandaloneProjectFile";
                            } else if (modelMethod.equals(name)) {
                                patchedB[0] = true;
                                bridgeMethod = "isStandaloneModelFile";
                            } else if (animationMethod.equals(name)) {
                                patchedC[0] = true;
                                bridgeMethod = "isStandaloneAnimationFile";
                            } else {
                                bridgeMethod = null;
                            }
                            if (bridgeMethod == null) {
                                return delegate;
                            }
                            return new MethodVisitor(Opcodes.ASM9, delegate) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label continueNormal = new Label();
                                    visitVarInsn(Opcodes.ALOAD, 1);
                                    visitMethodInsn(
                                            Opcodes.INVOKESTATIC, BRIDGE, bridgeMethod, FILE_BRIDGE_DESCRIPTOR, false);
                                    visitJumpInsn(Opcodes.IFEQ, continueNormal);
                                    visitInsn(Opcodes.ICONST_1);
                                    visitInsn(Opcodes.IRETURN);
                                    visitLabel(continueNormal);
                                }
                            };
                        }
                    },
                    () -> patchedA[0] && patchedB[0] && patchedC[0]);
            if (rewritten == null) {
                diagnostic.accept("DOCUMENT_ARCHIVE_FORMAT_METHODS_MISSING owner=" + className);
                return null;
            }
            return rewritten;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnostic.accept("DOCUMENT_ARCHIVE_FORMAT_TRANSFORM_FAILED owner=" + className + " error=" + failure);
            return null;
        }
    }
}
