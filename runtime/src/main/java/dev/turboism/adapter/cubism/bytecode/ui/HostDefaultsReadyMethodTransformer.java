package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.adapter.ui.OffCanvasBackgroundHostAccess;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Instruments the exit path of each resolved host theme {@code setup()Z} method so successful
 * theme installation immediately invokes
 * {@code dev.turboism.ui.appearance.SwingFlatLafHostOperations.notifyHostDefaultsReady()}.
 *
 * <p>All target class names, method names, and descriptors come exclusively from
 * {@link OffCanvasBackgroundHostAccess#defaultsReadyTargets(String)}; no host names are
 * hardcoded here. Transformation fails closed when the loader, artifact code source, or static
 * return-method contract does not match.</p>
 */
public final class HostDefaultsReadyMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "host-defaults-ready";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String HOST_OPERATIONS_OWNER = "dev/turboism/ui/appearance/SwingFlatLafHostOperations";
    private static final String NOTIFY_METHOD_NAME = "notifyHostDefaultsReady";
    private static final String NOTIFY_METHOD_DESCRIPTOR = "()V";

    private final Map<String, OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> targetsByOwner;
    private final ClassLoader expectedClassLoader;
    private final Path expectedArtifact;
    private final AtomicInteger matches = new AtomicInteger();

    /**
     * Creates a transformer for the supplied host defaults-ready targets.
     *
     * @param targets non-empty list of JSON-externalized host theme setup targets
     * @param expectedClassLoader exact host class loader to match
     * @param expectedArtifact optional host artifact path for code-source attestation, or
     *     {@code null} in synthetic unit tests without a JAR code source
     */
    public HostDefaultsReadyMethodTransformer(
            final List<OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> targets,
            final ClassLoader expectedClassLoader,
            final Path expectedArtifact) {
        Objects.requireNonNull(targets, "targets");
        if (targets.isEmpty()) {
            throw new IllegalArgumentException("targets must not be empty");
        }
        final Map<String, OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> indexed = new LinkedHashMap<>();
        for (final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target : targets) {
            Objects.requireNonNull(target, "target");
            if (indexed.putIfAbsent(target.ownerInternalName(), target) != null) {
                throw new IllegalArgumentException(
                        "Duplicate defaults-ready target owner: " + target.ownerInternalName());
            }
        }
        this.targetsByOwner = Map.copyOf(indexed);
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
        return Set.copyOf(targetsByOwner.keySet());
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
        final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target = targetsByOwner.get(className);
        if (target == null || !matchesArtifact(protectionDomain)) {
            return null;
        }
        final int[] instrumentedReturns = {0};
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
                        if (!target.methodName().equals(name)
                                || !target.methodDescriptor().equals(descriptor)) {
                            return downstream;
                        }
                        if ((access & Opcodes.ACC_STATIC) == 0
                                || (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                            return downstream;
                        }
                        return new MethodVisitor(Opcodes.ASM9, downstream) {
                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == Opcodes.IRETURN) {
                                    final Label skipNotify = new Label();
                                    super.visitInsn(Opcodes.DUP);
                                    super.visitJumpInsn(Opcodes.IFEQ, skipNotify);
                                    super.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            HOST_OPERATIONS_OWNER,
                                            NOTIFY_METHOD_NAME,
                                            NOTIFY_METHOD_DESCRIPTOR,
                                            false);
                                    super.visitLabel(skipNotify);
                                    instrumentedReturns[0]++;
                                }
                                super.visitInsn(opcode);
                            }
                        };
                    }
                },
                () -> instrumentedReturns[0] > 0);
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
