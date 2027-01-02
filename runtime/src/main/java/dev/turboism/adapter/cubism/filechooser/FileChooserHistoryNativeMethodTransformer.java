package dev.turboism.adapter.cubism.filechooser;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Exact-selector transformer for the Cubism FileChooser save-dialog methods.
 *
 * <p>Only before/after bridge calls are injected: the dialog method body is
 * left untouched (binary write paths are never replaced). {@code before} runs
 * on method entry, {@code after} immediately before every {@code ARETURN}
 * while the returned {@code java/io/File} is still on the stack (DUP + call).
 */
public final class FileChooserHistoryNativeMethodTransformer implements TargetedClassFileTransformer {
    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load("file-chooser-history");

    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_SWING_SHOW_SAVE_DIALOG_OWNER = hostSymbol("swingShowSaveDialogOwner");

    private static final String BRIDGE = "dev/turboism/adapter/cubism/filechooser/NativeFileChooserHistoryBridge";

    private final String ownerInternalName;
    private final List<FileChooserHistoryHostProfile.SaveDialogMethod> methods;
    private final ClassLoader expectedClassLoader;
    private final Consumer<FileChooserHistoryHostProfile.SaveDialogMethod> transformedMethod;
    private final boolean validationDialogShim;

    /**
     * Creates a new {@code FileChooserHistoryNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methods the methods
     * @param expectedClassLoader the expected class loader
     */
    public FileChooserHistoryNativeMethodTransformer(
            final String ownerInternalName,
            final List<FileChooserHistoryHostProfile.SaveDialogMethod> methods,
            final ClassLoader expectedClassLoader) {
        this(ownerInternalName, methods, expectedClassLoader, ignored -> {}, false);
    }

    /**
     * Creates a new {@code FileChooserHistoryNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methods the methods
     * @param expectedClassLoader the expected class loader
     * @param transformedMethod the transformed method
     */
    public FileChooserHistoryNativeMethodTransformer(
            final String ownerInternalName,
            final List<FileChooserHistoryHostProfile.SaveDialogMethod> methods,
            final ClassLoader expectedClassLoader,
            final Consumer<FileChooserHistoryHostProfile.SaveDialogMethod> transformedMethod) {
        this(ownerInternalName, methods, expectedClassLoader, transformedMethod, false);
    }

    /**
     * Creates a new {@code FileChooserHistoryNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methods the methods
     * @param expectedClassLoader the expected class loader
     * @param transformedMethod the transformed method
     * @param validationDialogShim whether validation dialog shim is enabled
     */
    public FileChooserHistoryNativeMethodTransformer(
            final String ownerInternalName,
            final List<FileChooserHistoryHostProfile.SaveDialogMethod> methods,
            final ClassLoader expectedClassLoader,
            final Consumer<FileChooserHistoryHostProfile.SaveDialogMethod> transformedMethod,
            final boolean validationDialogShim) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methods = List.copyOf(Objects.requireNonNull(methods, "methods"));
        if (this.methods.isEmpty()) {
            throw new IllegalArgumentException("methods must not be empty");
        }
        this.expectedClassLoader = expectedClassLoader;
        this.transformedMethod = Objects.requireNonNull(transformedMethod, "transformedMethod");
        this.validationDialogShim = validationDialogShim;
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(ownerInternalName);
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (!AdapterBytecode.matchesOptionalLoaderTarget(
                ownerInternalName, className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        final boolean[] transformed = {false};
        final List<FileChooserHistoryHostProfile.SaveDialogMethod> matched = new ArrayList<>();
        final byte[] transformedBytes = AdapterBytecode.rewriteClass(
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
                        final FileChooserHistoryHostProfile.SaveDialogMethod method =
                                saveDialogMethod(name, descriptor);
                        if (method == null) {
                            return delegate;
                        }
                        transformed[0] = true;
                        matched.add(method);
                        return instrument(delegate, method, validationDialogShim);
                    }
                },
                () -> transformed[0]);
        if (transformedBytes == null) {
            return null;
        }
        for (FileChooserHistoryHostProfile.SaveDialogMethod method : matched) {
            transformedMethod.accept(method);
        }
        dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                "file-chooser", "Installed " + matched.size() + " verified file-chooser transforms");
        return transformedBytes;
    }

    private FileChooserHistoryHostProfile.SaveDialogMethod saveDialogMethod(
            final String name, final String descriptor) {
        return methods.stream()
                .filter(method ->
                        method.name().equals(name) && method.descriptor().equals(descriptor))
                .findFirst()
                .orElse(null);
    }

    private static MethodVisitor instrument(
            final MethodVisitor delegate,
            final FileChooserHistoryHostProfile.SaveDialogMethod method,
            final boolean validationDialogShim) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                if (validationDialogShim) {
                    this.visitLdcInsn(method.name() + method.descriptor());
                    this.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "enterSelector", "(Ljava/lang/String;)V", false);
                }
                this.visitVarInsn(Opcodes.ALOAD, 0);
                this.visitMethodInsn(
                        Opcodes.INVOKESTATIC, BRIDGE, "onSaveDialogPreparing", "(Ljava/lang/Object;)V", false);
            }

            @Override
            public void visitMethodInsn(
                    final int opcode,
                    final String owner,
                    final String name,
                    final String descriptor,
                    final boolean isInterface) {
                if (validationDialogShim
                        && opcode == Opcodes.INVOKEVIRTUAL
                        && owner.equals(HOST_SWING_SHOW_SAVE_DIALOG_OWNER)
                        && name.equals("showSaveDialog")
                        && descriptor.equals("(Ljava/awt/Component;)I")) {
                    super.visitLdcInsn(method.name() + method.descriptor());
                    super.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            BRIDGE,
                            "showSaveDialogForValidation",
                            "(Ljava/lang/Object;Ljava/awt/Component;Ljava/lang/String;)I",
                            false);
                    return;
                }
                super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
            }

            /**
             * Emits the capture callback immediately before each {@code ARETURN}, so
             * {@code onSaveDialogFinished} observes the chooser once the dialog has produced its
             * result. Every other opcode is passed straight through unchanged.
             *
             * @param opcode the ASM opcode being visited
             */
            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.ARETURN) {
                    this.visitVarInsn(Opcodes.ALOAD, 0);
                    this.visitMethodInsn(
                            Opcodes.INVOKESTATIC, BRIDGE, "onSaveDialogFinished", "(Ljava/lang/Object;)V", false);
                    if (validationDialogShim) {
                        this.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "exitSelector", "()V", false);
                    }
                }
                super.visitInsn(opcode);
            }
        };
    }
}
