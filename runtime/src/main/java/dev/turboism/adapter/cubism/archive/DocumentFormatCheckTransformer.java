package dev.turboism.adapter.cubism.archive;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.TransformOutcome;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
 *
 * <p>Every transformation enforces {@link BytecodeContractTable} method signatures, access flags,
 * and host local slots before emitting bytecode, failing closed on any contract drift.</p>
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
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);
    private final AtomicInteger transformedCount = new AtomicInteger();

    /** Fail-closed outcome of the latest transformation attempt. */
    public enum Outcome {
        /** No transformation has been attempted yet. */
        NONE,
        /** Target class matched the verified contract and was transformed. */
        TARGET_TRANSFORMED,
        /** Target class was loaded by an unexpected class loader. */
        LOADER_MISMATCH,
        /** Target class did not come from the expected verified host artifact. */
        ARTIFACT_MISMATCH,
        /** Target class or profile disagreed with the verified bytecode contract. */
        CONTRACT_MISMATCH,
        /** Target class lacked one or more required format-check methods or access flags. */
        METHOD_SHAPE_MISMATCH,
        /** Bytecode rewriting failed unexpectedly. */
        TRANSFORMATION_FAILED
    }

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

    /**
     * Returns the exact reviewed owner internal name this transformer targets.
     *
     * @return target class internal name
     */
    public String targetClassName() {
        return profile.formatCheckOwner();
    }

    /**
     * Returns how many target classes were transformed since the last reset.
     *
     * @return number of transformed classes
     */
    public int transformedCount() {
        return transformedCount.get();
    }

    /** Resets the transformation counter before a new installation pass. */
    public void resetTransformedCount() {
        transformedCount.set(0);
    }

    /**
     * Returns the latest fail-closed transformation outcome.
     *
     * @return latest outcome
     */
    public Outcome outcome() {
        return outcome.outcome();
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
            return reject(Outcome.LOADER_MISMATCH, "DOCUMENT_ARCHIVE_FORMAT_LOADER_MISMATCH owner=" + className);
        }
        if (expectedArtifact != null && !expectedArtifact.equals(CodeSources.pathOf(protectionDomain))) {
            return reject(Outcome.ARTIFACT_MISMATCH, "DOCUMENT_ARCHIVE_FORMAT_ARTIFACT_MISMATCH owner=" + className);
        }
        try {
            final ResolvedFormatContracts resolved = resolveContracts();
            if (resolved == null) {
                return reject(
                        Outcome.CONTRACT_MISMATCH,
                        "DOCUMENT_ARCHIVE_FORMAT_CONTRACT_MISMATCH version=" + profile.editorVersion() + " owner="
                                + className);
            }
            final int[] patchedA = {0};
            final int[] patchedB = {0};
            final int[] patchedC = {0};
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
                            final BytecodeContractTable.MethodContract matched;
                            final String bridgeMethod;
                            if (resolved.project.matchesSignature(className, name, descriptor)
                                    && resolved.project.matchesAccess(access)) {
                                patchedA[0]++;
                                matched = resolved.project;
                                bridgeMethod = "isStandaloneProjectFile";
                            } else if (resolved.model.matchesSignature(className, name, descriptor)
                                    && resolved.model.matchesAccess(access)) {
                                patchedB[0]++;
                                matched = resolved.model;
                                bridgeMethod = "isStandaloneModelFile";
                            } else if (resolved.animation.matchesSignature(className, name, descriptor)
                                    && resolved.animation.matchesAccess(access)) {
                                patchedC[0]++;
                                matched = resolved.animation;
                                bridgeMethod = "isStandaloneAnimationFile";
                            } else {
                                matched = null;
                                bridgeMethod = null;
                            }
                            if (matched == null) {
                                return delegate;
                            }
                            final int fileSlot = matched.hostSlot("file");
                            return new MethodVisitor(Opcodes.ASM9, delegate) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label continueNormal = new Label();
                                    visitVarInsn(Opcodes.ALOAD, fileSlot);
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
                    () -> patchedA[0] == 1 && patchedB[0] == 1 && patchedC[0] == 1);
            if (rewritten == null) {
                return reject(
                        Outcome.METHOD_SHAPE_MISMATCH, "DOCUMENT_ARCHIVE_FORMAT_METHODS_MISSING owner=" + className);
            }
            transformedCount.incrementAndGet();
            outcome.set(Outcome.TARGET_TRANSFORMED);
            diagnostic.accept("DOCUMENT_ARCHIVE_FORMAT_TARGET_TRANSFORMED owner=" + className);
            return rewritten;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return reject(
                    Outcome.TRANSFORMATION_FAILED,
                    "DOCUMENT_ARCHIVE_FORMAT_TRANSFORM_FAILED owner=" + className + " error=" + failure);
        }
    }

    private ResolvedFormatContracts resolveContracts() {
        final String version = profile.editorVersion();
        if (!CONTRACT.supportsVersion(version)) {
            return null;
        }
        final BytecodeContractTable.MethodContract projectRaw =
                CONTRACT.methods().get("isProjectFile");
        final BytecodeContractTable.MethodContract modelRaw = CONTRACT.methods().get("isModelFile");
        final BytecodeContractTable.MethodContract animationRaw =
                CONTRACT.methods().get("isAnimationFile");
        if (projectRaw == null
                || modelRaw == null
                || animationRaw == null
                || !projectRaw.supportsVersion(version)
                || !modelRaw.supportsVersion(version)
                || !animationRaw.supportsVersion(version)) {
            return null;
        }
        final BytecodeContractTable.MethodContract project = projectRaw.forVersion(version);
        final BytecodeContractTable.MethodContract model = modelRaw.forVersion(version);
        final BytecodeContractTable.MethodContract animation = animationRaw.forVersion(version);
        if (!matchesProfile(project, profile.formatCheckProjectMethod())
                || !matchesProfile(model, profile.formatCheckModelMethod())
                || !matchesProfile(animation, profile.formatCheckAnimationMethod())) {
            return null;
        }
        return new ResolvedFormatContracts(project, model, animation);
    }

    private boolean matchesProfile(
            final BytecodeContractTable.MethodContract contract, final String expectedMethodName) {
        return contract.matchesSignature(
                profile.formatCheckOwner(), expectedMethodName, profile.formatCheckDescriptor());
    }

    private byte[] reject(final Outcome failureOutcome, final String message) {
        outcome.set(failureOutcome);
        diagnostic.accept(message);
        return null;
    }

    private record ResolvedFormatContracts(
            BytecodeContractTable.MethodContract project,
            BytecodeContractTable.MethodContract model,
            BytecodeContractTable.MethodContract animation) {}
}
