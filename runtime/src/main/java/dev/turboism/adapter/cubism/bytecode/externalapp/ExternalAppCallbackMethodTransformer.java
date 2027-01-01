package dev.turboism.adapter.cubism.bytecode.externalapp;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.externalapp.ExternalAppCallbackHookTarget;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Instruments the entry of Cubism's external-application WebSocket {@code SET_CALLBACK} method so
 * every incoming callback argument passes through
 * {@code ExternalAppCallbackBridge.interceptSetCallback(Object, Object)}.
 *
 * <p>All target class names, method names, and descriptors come exclusively from
 * {@link ExternalAppCallbackHookTarget}; no obfuscated host symbols are hardcoded here.
 * Transformation fails closed when the loader, artifact code source, or non-static single-object
 * void method signature does not match.</p>
 */
public final class ExternalAppCallbackMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "external-app-callback";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String BRIDGE_OWNER = "dev/turboism/adapter/cubism/externalapp/ExternalAppCallbackBridge";
    private static final String INTERCEPT_METHOD_NAME = "interceptSetCallback";
    private static final String INTERCEPT_METHOD_DESCRIPTOR =
            "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";

    private final ExternalAppCallbackHookTarget target;
    private final String parameterInternalName;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final AtomicInteger matches = new AtomicInteger();

    /**
     * Creates a transformer for the supplied external-application {@code SET_CALLBACK} target.
     *
     * @param target JSON-externalized host target
     * @param expectedClassLoader exact host class loader to match
     * @param expectedArtifact optional host artifact path for code-source attestation, or
     *     {@code null} in synthetic unit tests without a JAR code source
     */
    public ExternalAppCallbackMethodTransformer(
            final ExternalAppCallbackHookTarget target,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact) {
        this.target = Objects.requireNonNull(target, "target");
        final Type methodType = Type.getMethodType(target.setCallbackDescriptor());
        final Type[] argTypes = methodType.getArgumentTypes();
        if (argTypes.length != 1
                || argTypes[0].getSort() != Type.OBJECT
                || methodType.getReturnType().getSort() != Type.VOID) {
            throw new IllegalArgumentException(
                    "SET_CALLBACK descriptor must take one object parameter and return void: "
                            + target.setCallbackDescriptor());
        }
        this.parameterInternalName = argTypes[0].getInternalName();
        this.expectedClassLoader = Objects.requireNonNull(expectedClassLoader, "expectedClassLoader");
        this.expectedArtifact = expectedArtifact == null
                ? null
                : expectedArtifact.toAbsolutePath().normalize();
    }

    /**
     * Returns the number of target class definitions successfully transformed by this instance.
     *
     * @return count of transformed class definitions
     */
    public int matches() {
        return matches.get();
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(target.serverOwner());
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (classfileBuffer == null || loader != expectedClassLoader || className == null) {
            return null;
        }
        if (!target.serverOwner().equals(className) || !matchesArtifact(protectionDomain)) {
            return null;
        }
        final int[] instrumentedMethods = {0};
        final byte[] rewritten = AdapterBytecode.rewriteClass(
                classfileBuffer,
                expectedClassLoader,
                delegate -> new ClassVisitor(Opcodes.ASM9, delegate) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor downstream =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (!target.setCallbackMethod().equals(name)
                                || !target.setCallbackDescriptor().equals(descriptor)) {
                            return downstream;
                        }
                        if ((access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                            return downstream;
                        }
                        return new MethodVisitor(Opcodes.ASM9, downstream) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                super.visitVarInsn(Opcodes.ALOAD, 0);
                                super.visitVarInsn(Opcodes.ALOAD, 1);
                                super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        BRIDGE_OWNER,
                                        INTERCEPT_METHOD_NAME,
                                        INTERCEPT_METHOD_DESCRIPTOR,
                                        false);
                                super.visitTypeInsn(Opcodes.CHECKCAST, parameterInternalName);
                                super.visitVarInsn(Opcodes.ASTORE, 1);
                                instrumentedMethods[0]++;
                            }
                        };
                    }
                },
                () -> instrumentedMethods[0] == 1);
        if (rewritten != null) {
            matches.incrementAndGet();
        }
        return rewritten;
    }

    private boolean matchesArtifact(final ProtectionDomain protectionDomain) {
        if (expectedArtifact == null) {
            return true;
        }
        if (protectionDomain == null) {
            return false;
        }
        final CodeSource codeSource = protectionDomain.getCodeSource();
        if (codeSource == null || codeSource.getLocation() == null) {
            return false;
        }
        try {
            final Path actual =
                    Path.of(codeSource.getLocation().toURI()).toAbsolutePath().normalize();
            return actual.equals(expectedArtifact);
        } catch (final URISyntaxException | IllegalArgumentException rejected) {
            return false;
        }
    }
}
