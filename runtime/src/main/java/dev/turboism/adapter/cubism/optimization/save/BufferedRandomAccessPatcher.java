package dev.turboism.adapter.cubism.optimization.save;

import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.DelegatedMethod;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.FrameWriterMode;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.LocalLoad;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.PatchSpec;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.ReturnKind;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.util.List;
import java.util.Set;

/**
 * Patches {@code com/live2d/serialize/archiver/RandomAccess$d} to route sequential archive writes
 * through {@link BufferedRandomAccessWriter} while preserving seek-back offset patching and fsync.
 */
public final class BufferedRandomAccessPatcher {

    public static final String TARGET = OptimizationPersistenceHostNames.BUFFERED_RANDOM_ACCESS_TARGET;

    private static final String WRITER_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/save/BufferedRandomAccessWriter";
    private static final String BUFFERED_FIELD = "turboism$buffered";
    private static final String RAF_FIELD = OptimizationPersistenceHostNames.RAF_FIELD2;
    private static final String INIT_NAME = "<init>";
    private static final String INIT_FILE_DESC = "(Ljava/io/File;)V";

    private static final String METHOD_GET_RAF = OptimizationPersistenceHostNames.METHOD_GET_RAF2;
    private static final String DESC_GET_RAF = "()Ljava/io/RandomAccessFile;";
    private static final String METHOD_CLOSE = OptimizationPersistenceHostNames.METHOD_CLOSE2;
    private static final String DESC_VOID = "()V";
    private static final String METHOD_SEEK = OptimizationPersistenceHostNames.METHOD_SEEK2;
    private static final String DESC_SEEK = "(J)V";
    private static final String METHOD_FILE_POINTER = OptimizationPersistenceHostNames.METHOD_FILE_POINTER;
    private static final String DESC_LONG = "()J";
    private static final String METHOD_ZEROS = OptimizationPersistenceHostNames.METHOD_ZEROS;
    private static final String DESC_ZEROS = "(I)V";
    private static final String METHOD_WRITE = OptimizationPersistenceHostNames.METHOD_WRITE;
    private static final String DESC_BYTE = "(BI)V";
    private static final String DESC_SHORT = "(SI)V";
    private static final String DESC_INT = "(II)V";
    private static final String DESC_LONG_XOR = "(JI)V";
    private static final String DESC_BYTES = "([BIIIZ)V";

    private static final Set<String> REQUIRED_METHODS = Set.of(
            INIT_NAME + INIT_FILE_DESC,
            METHOD_GET_RAF + DESC_GET_RAF,
            METHOD_CLOSE + DESC_VOID,
            METHOD_SEEK + DESC_SEEK,
            METHOD_FILE_POINTER + DESC_LONG,
            METHOD_ZEROS + DESC_ZEROS,
            METHOD_WRITE + DESC_BYTE,
            METHOD_WRITE + DESC_SHORT,
            METHOD_WRITE + DESC_INT,
            METHOD_WRITE + DESC_LONG_XOR,
            METHOD_WRITE + DESC_BYTES);

    private static final PatchSpec SPEC = buildSpec();

    private BufferedRandomAccessPatcher() {}

    private static PatchSpec buildSpec() {
        final BytecodeContractTable.MethodContract writeBytesContract =
                BytecodeContractTable.load("buffered-random-access").method("writeBytes");
        return new PatchSpec(
                TARGET,
                null,
                WRITER_INTERNAL,
                RAF_FIELD,
                BUFFERED_FIELD,
                REQUIRED_METHODS,
                FrameWriterMode.CLASSLOADER,
                List.of(
                        new DelegatedMethod(
                                METHOD_GET_RAF, DESC_GET_RAF, "flushAndGetFile", List.of(), ReturnKind.REFERENCE),
                        new DelegatedMethod(METHOD_CLOSE, DESC_VOID, "close", List.of(), ReturnKind.VOID),
                        new DelegatedMethod(
                                METHOD_SEEK, DESC_SEEK, "seek", List.of(LocalLoad.longSlot(1)), ReturnKind.VOID),
                        new DelegatedMethod(
                                METHOD_FILE_POINTER, DESC_LONG, "getFilePointer", List.of(), ReturnKind.LONG),
                        new DelegatedMethod(
                                METHOD_ZEROS, DESC_ZEROS, "writeZeros", List.of(LocalLoad.intSlot(1)), ReturnKind.VOID),
                        new DelegatedMethod(
                                METHOD_WRITE,
                                DESC_BYTE,
                                "writeByte",
                                List.of(LocalLoad.intSlot(1), LocalLoad.intSlot(2)),
                                ReturnKind.VOID),
                        new DelegatedMethod(
                                METHOD_WRITE,
                                DESC_SHORT,
                                "writeShort",
                                List.of(LocalLoad.intSlot(1), LocalLoad.intSlot(2)),
                                ReturnKind.VOID),
                        new DelegatedMethod(
                                METHOD_WRITE,
                                DESC_INT,
                                "writeInt",
                                List.of(LocalLoad.intSlot(1), LocalLoad.intSlot(2)),
                                ReturnKind.VOID),
                        new DelegatedMethod(
                                METHOD_WRITE,
                                DESC_LONG_XOR,
                                "writeLong",
                                List.of(LocalLoad.longSlot(1), LocalLoad.intSlot(3)),
                                ReturnKind.VOID),
                        new DelegatedMethod(
                                METHOD_WRITE,
                                DESC_BYTES,
                                "writeBytes",
                                List.of(
                                        LocalLoad.refSlot(1),
                                        LocalLoad.intSlot(2),
                                        LocalLoad.intSlot(3),
                                        LocalLoad.intSlot(writeBytesContract.hostSlot("arg4")),
                                        LocalLoad.intSlot(writeBytesContract.hostSlot("arg5"))),
                                ReturnKind.VOID)));
    }

    /**
     * Patches {@code RandomAccess$d} if expected shape matches and buffering is not yet applied.
     *
     * @param internalName JVM internal class name
     * @param loader target host class loader, nullable
     * @param classfileBuffer input class bytes
     * @return patched bytes, or {@code null} when not applicable or already patched
     */
    public static byte[] tryPatch(final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        return BufferedRandomAccessPatchScaffold.tryPatch(SPEC, internalName, loader, classfileBuffer);
    }
}
