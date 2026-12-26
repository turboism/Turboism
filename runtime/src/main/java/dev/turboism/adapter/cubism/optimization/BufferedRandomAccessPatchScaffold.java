package dev.turboism.adapter.cubism.optimization;

import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PRIVATE;
import static org.objectweb.asm.Opcodes.ACC_SYNTHETIC;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.ILOAD;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.IRETURN;
import static org.objectweb.asm.Opcodes.LLOAD;
import static org.objectweb.asm.Opcodes.LRETURN;
import static org.objectweb.asm.Opcodes.NEW;
import static org.objectweb.asm.Opcodes.PUTFIELD;
import static org.objectweb.asm.Opcodes.RETURN;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.internal.Requirements;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;

/**
 * Declarative bytecode patching scaffold shared by buffered random-access read and save patchers.
 *
 * <p>Callers describe the host target class, structural shape invariants, frame writer strategy,
 * synthetic delegate field, and delegated methods using pure-Java immutable records and enums.
 * All ASM {@link ClassVisitor} and {@link MethodVisitor} weaving stays strictly private to this
 * class so the public API exposes zero {@code org.objectweb.asm} types.</p>
 */
public final class BufferedRandomAccessPatchScaffold {

    private static final String RAF_DESC = "Ljava/io/RandomAccessFile;";
    private static final String INIT_NAME = "<init>";
    private static final String INIT_FILE_DESC = "(Ljava/io/File;)V";
    private static final String DELEGATE_INIT_DESC = "(Ljava/io/RandomAccessFile;)V";

    private BufferedRandomAccessPatchScaffold() {}

    /**
     * Frame-computation writer strategy selected for the target class rewrite.
     */
    public enum FrameWriterMode {
        /** Resolves supertypes from classfile resources via {@link HostClassWriters#newResourceFrameWriter}. */
        RESOURCE,
        /** Resolves supertypes via loaded classes through {@link HostClassWriters#newFrameWriter}. */
        CLASSLOADER
    }

    /**
     * Local-variable load instruction category for forwarding a host method parameter to a delegate.
     */
    public enum LoadKind {
        /** Loads an {@code int}-category local slot ({@code boolean}, {@code byte}, {@code short}, {@code int}). */
        INT,
        /** Loads a {@code long} local slot. */
        LONG,
        /** Loads an object or array reference local slot. */
        REFERENCE
    }

    /**
     * Return instruction category emitted at the end of a delegated method body.
     */
    public enum ReturnKind {
        /** Returns {@code void}. */
        VOID,
        /** Returns an {@code int}-category value ({@code boolean}, {@code byte}, {@code short}, {@code int}). */
        INT,
        /** Returns a {@code long} value. */
        LONG,
        /** Returns an object or array reference value. */
        REFERENCE
    }

    /**
     * Explicit local-variable load operand describing the load category and local slot index.
     *
     * @param kind local load category
     * @param slot non-negative JVM local variable slot index
     */
    public record LocalLoad(LoadKind kind, int slot) {

        /**
         * Validates the load category and local slot index.
         *
         * @param kind local load category
         * @param slot non-negative JVM local variable slot index
         */
        public LocalLoad {
            Objects.requireNonNull(kind, "kind");
            if (slot < 0) {
                throw new IllegalArgumentException("slot must be >= 0: " + slot);
            }
        }

        /**
         * Creates an {@link LoadKind#INT} load for the given local slot.
         *
         * @param slot local variable slot index
         * @return immutable local load specification
         */
        public static LocalLoad intSlot(final int slot) {
            return new LocalLoad(LoadKind.INT, slot);
        }

        /**
         * Creates a {@link LoadKind#LONG} load for the given local slot.
         *
         * @param slot local variable slot index
         * @return immutable local load specification
         */
        public static LocalLoad longSlot(final int slot) {
            return new LocalLoad(LoadKind.LONG, slot);
        }

        /**
         * Creates a {@link LoadKind#REFERENCE} load for the given local slot.
         *
         * @param slot local variable slot index
         * @return immutable local load specification
         */
        public static LocalLoad refSlot(final int slot) {
            return new LocalLoad(LoadKind.REFERENCE, slot);
        }
    }

    /**
     * Declarative specification of one host method rewritten to forward to the buffered delegate.
     *
     * @param hostMethodName exact host method name
     * @param descriptor exact JVM method descriptor shared by host and delegate methods
     * @param delegateMethodName target method name on the buffered delegate class
     * @param argumentLoads ordered sequence of local-variable loads forwarded as arguments
     * @param returnKind return instruction category matching {@code descriptor}
     */
    public record DelegatedMethod(
            String hostMethodName,
            String descriptor,
            String delegateMethodName,
            List<LocalLoad> argumentLoads,
            ReturnKind returnKind) {

        /**
         * Validates required strings and defensively copies the argument load sequence.
         *
         * @param hostMethodName exact host method name
         * @param descriptor exact JVM method descriptor shared by host and delegate methods
         * @param delegateMethodName target method name on the buffered delegate class
         * @param argumentLoads ordered sequence of local-variable loads forwarded as arguments
         * @param returnKind return instruction category matching {@code descriptor}
         */
        public DelegatedMethod {
            hostMethodName = Requirements.text(hostMethodName, "hostMethodName");
            descriptor = Requirements.text(descriptor, "descriptor");
            delegateMethodName = Requirements.text(delegateMethodName, "delegateMethodName");
            argumentLoads = List.copyOf(Objects.requireNonNull(argumentLoads, "argumentLoads"));
            Objects.requireNonNull(returnKind, "returnKind");
        }

        private String key() {
            return hostMethodName + descriptor;
        }
    }

    /**
     * Complete immutable specification for patching a buffered random-access host class.
     *
     * @param targetInternalName JVM internal name of the host class to patch
     * @param expectedSuperName optional expected superclass internal name, or {@code null} to skip superclass check
     * @param delegateInternalName JVM internal name of the buffered delegate class
     * @param rafFieldName name of the existing {@code java/io/RandomAccessFile} field on the host class
     * @param bufferedFieldName name of the synthetic delegate field injected into the host class
     * @param requiredMethods set of {@code name + descriptor} method signatures required for shape match
     * @param frameWriterMode frame-computation writer mode for the rewritten class
     * @param delegatedMethods ordered list of host methods rewritten to delegate to {@code bufferedFieldName}
     */
    public record PatchSpec(
            String targetInternalName,
            String expectedSuperName,
            String delegateInternalName,
            String rafFieldName,
            String bufferedFieldName,
            Set<String> requiredMethods,
            FrameWriterMode frameWriterMode,
            List<DelegatedMethod> delegatedMethods) {

        /**
         * Validates required fields, defensively copies collections, and rejects duplicate method keys.
         *
         * @param targetInternalName JVM internal name of the host class to patch
         * @param expectedSuperName optional expected superclass internal name, or {@code null} to skip superclass check
         * @param delegateInternalName JVM internal name of the buffered delegate class
         * @param rafFieldName name of the existing {@code java/io/RandomAccessFile} field on the host class
         * @param bufferedFieldName name of the synthetic delegate field injected into the host class
         * @param requiredMethods set of {@code name + descriptor} method signatures required for shape match
         * @param frameWriterMode frame-computation writer mode for the rewritten class
         * @param delegatedMethods ordered list of host methods rewritten to delegate to {@code bufferedFieldName}
         */
        public PatchSpec {
            targetInternalName = Requirements.text(targetInternalName, "targetInternalName");
            if (expectedSuperName != null) {
                expectedSuperName = Requirements.text(expectedSuperName, "expectedSuperName");
            }
            delegateInternalName = Requirements.text(delegateInternalName, "delegateInternalName");
            rafFieldName = Requirements.text(rafFieldName, "rafFieldName");
            bufferedFieldName = Requirements.text(bufferedFieldName, "bufferedFieldName");
            requiredMethods = Set.copyOf(Objects.requireNonNull(requiredMethods, "requiredMethods"));
            Objects.requireNonNull(frameWriterMode, "frameWriterMode");
            delegatedMethods = List.copyOf(Objects.requireNonNull(delegatedMethods, "delegatedMethods"));
            final Set<String> seenKeys = new HashSet<>(delegatedMethods.size());
            for (final DelegatedMethod method : delegatedMethods) {
                if (!seenKeys.add(method.key())) {
                    throw new IllegalArgumentException("Duplicate delegated method: " + method.key());
                }
            }
        }

        private String delegateDescriptor() {
            return "L" + delegateInternalName + ";";
        }
    }

    /**
     * Patches the host class described by {@code spec} when its verified class shape matches and
     * the buffered delegate has not yet been woven.
     *
     * @param spec immutable declarative patch specification
     * @param internalName JVM internal class name presented to the transformer
     * @param loader target host class loader, nullable
     * @param classfileBuffer input classfile bytes, nullable
     * @return patched classfile bytes, or {@code null} when not applicable, shape mismatches, or already patched
     */
    public static byte[] tryPatch(
            final PatchSpec spec, final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        Objects.requireNonNull(spec, "spec");
        if (!spec.targetInternalName().equals(internalName) || classfileBuffer == null) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
        if (HostClassWriters.callsOwner(reader, spec.delegateInternalName())) {
            return null;
        }
        final ShapeScan scan = new ShapeScan(spec);
        reader.accept(scan, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!scan.matches()) {
            return null;
        }

        final Map<String, DelegatedMethod> delegatedByKey = indexDelegatedMethods(spec.delegatedMethods());
        final ClassWriter writer = spec.frameWriterMode() == FrameWriterMode.RESOURCE
                ? HostClassWriters.newResourceFrameWriter(reader, loader)
                : HostClassWriters.newFrameWriter(reader, loader);
        reader.accept(new PatchClassVisitor(writer, spec, delegatedByKey), ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static Map<String, DelegatedMethod> indexDelegatedMethods(final List<DelegatedMethod> methods) {
        final Map<String, DelegatedMethod> byKey = new HashMap<>(methods.size());
        for (final DelegatedMethod method : methods) {
            byKey.put(method.key(), method);
        }
        return byKey;
    }

    private static void emitDelegatedMethod(
            final MethodVisitor mv, final PatchSpec spec, final DelegatedMethod method) {
        if (mv == null) {
            return;
        }
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, spec.targetInternalName(), spec.bufferedFieldName(), spec.delegateDescriptor());
        for (final LocalLoad load : method.argumentLoads()) {
            mv.visitVarInsn(loadOpcode(load.kind()), load.slot());
        }
        mv.visitMethodInsn(
                INVOKEVIRTUAL, spec.delegateInternalName(), method.delegateMethodName(), method.descriptor(), false);
        mv.visitInsn(returnOpcode(method.returnKind()));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static int loadOpcode(final LoadKind kind) {
        return switch (kind) {
            case INT -> ILOAD;
            case LONG -> LLOAD;
            case REFERENCE -> ALOAD;
        };
    }

    private static int returnOpcode(final ReturnKind kind) {
        return switch (kind) {
            case VOID -> RETURN;
            case INT -> IRETURN;
            case LONG -> LRETURN;
            case REFERENCE -> ARETURN;
        };
    }

    private static final class PatchClassVisitor extends ClassVisitor {

        private final PatchSpec spec;
        private final Map<String, DelegatedMethod> delegatedByKey;
        private boolean emittedField;

        private PatchClassVisitor(
                final ClassVisitor delegate, final PatchSpec spec, final Map<String, DelegatedMethod> delegatedByKey) {
            super(ASM9, delegate);
            this.spec = spec;
            this.delegatedByKey = delegatedByKey;
        }

        @Override
        public FieldVisitor visitField(
                final int access, final String name, final String desc, final String signature, final Object value) {
            if (this.spec.bufferedFieldName().equals(name)) {
                this.emittedField = true;
            }
            return super.visitField(access, name, desc, signature, value);
        }

        @Override
        public void visitEnd() {
            if (!this.emittedField) {
                final FieldVisitor fv = super.visitField(
                        ACC_PRIVATE | ACC_FINAL | ACC_SYNTHETIC,
                        this.spec.bufferedFieldName(),
                        this.spec.delegateDescriptor(),
                        null,
                        null);
                if (fv != null) {
                    fv.visitEnd();
                }
                this.emittedField = true;
            }
            super.visitEnd();
        }

        @Override
        public MethodVisitor visitMethod(
                final int access,
                final String name,
                final String desc,
                final String signature,
                final String[] exceptions) {
            if (INIT_NAME.equals(name) && INIT_FILE_DESC.equals(desc)) {
                final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                return new ConstructorVisitor(mv, this.spec);
            }
            final DelegatedMethod delegated = this.delegatedByKey.get(name + desc);
            if (delegated != null) {
                emitDelegatedMethod(super.visitMethod(access, name, desc, signature, exceptions), this.spec, delegated);
                return null;
            }
            return super.visitMethod(access, name, desc, signature, exceptions);
        }
    }

    private static final class ShapeScan extends ClassVisitor {

        private final PatchSpec spec;
        private final Set<String> foundMethods = new HashSet<>();
        private boolean hasExpectedSuper;
        private boolean hasRafField;

        private ShapeScan(final PatchSpec spec) {
            super(ASM9);
            this.spec = spec;
            this.hasExpectedSuper = spec.expectedSuperName() == null;
        }

        @Override
        public void visit(
                final int version,
                final int access,
                final String name,
                final String signature,
                final String superName,
                final String[] interfaces) {
            if (this.spec.expectedSuperName() != null) {
                this.hasExpectedSuper = this.spec.expectedSuperName().equals(superName);
            }
        }

        @Override
        public FieldVisitor visitField(
                final int access, final String name, final String desc, final String signature, final Object value) {
            if (this.spec.rafFieldName().equals(name) && RAF_DESC.equals(desc)) {
                this.hasRafField = true;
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
            this.foundMethods.add(name + desc);
            return null;
        }

        private boolean matches() {
            return this.hasExpectedSuper
                    && this.hasRafField
                    && this.foundMethods.containsAll(this.spec.requiredMethods());
        }
    }

    private static final class ConstructorVisitor extends MethodVisitor {

        private final PatchSpec spec;

        private ConstructorVisitor(final MethodVisitor delegate, final PatchSpec spec) {
            super(ASM9, delegate);
            this.spec = spec;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == RETURN) {
                super.visitVarInsn(ALOAD, 0);
                super.visitTypeInsn(NEW, this.spec.delegateInternalName());
                super.visitInsn(DUP);
                super.visitVarInsn(ALOAD, 0);
                super.visitFieldInsn(GETFIELD, this.spec.targetInternalName(), this.spec.rafFieldName(), RAF_DESC);
                super.visitMethodInsn(
                        INVOKESPECIAL, this.spec.delegateInternalName(), INIT_NAME, DELEGATE_INIT_DESC, false);
                super.visitFieldInsn(
                        PUTFIELD,
                        this.spec.targetInternalName(),
                        this.spec.bufferedFieldName(),
                        this.spec.delegateDescriptor());
            }
            super.visitInsn(opcode);
        }
    }
}
