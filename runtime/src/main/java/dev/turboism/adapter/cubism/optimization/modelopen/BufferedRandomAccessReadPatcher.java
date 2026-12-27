package dev.turboism.adapter.cubism.optimization.modelopen;

import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.DelegatedMethod;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.FrameWriterMode;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.LocalLoad;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.PatchSpec;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.ReturnKind;
import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.util.List;
import java.util.Set;

/**
 * Patches {@code com/live2d/serialize/archiver/RandomAccess$c} to route archive reads through
 * {@link BufferedRandomAccessReader} across Cubism {@code 5.0.00} through {@code 5.3.05}.
 */
final class BufferedRandomAccessReadPatcher {

    private static final String CONTRACT_ID = "modelopen-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String TARGET = OptimizationModelHostNames.BUFFERED_RANDOM_ACCESS_READ_TARGET;

    private static final String SUPER_NAME = OptimizationModelHostNames.SUPER_NAME;
    private static final String READER_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/modelopen/BufferedRandomAccessReader";
    private static final String BUFFERED_FIELD = "turboism$buffered";
    private static final String RAF_FIELD = OptimizationModelHostNames.RAF_FIELD;
    private static final String INIT_NAME = "<init>";
    private static final String INIT_FILE_DESC = "(Ljava/io/File;)V";

    private static final String METHOD_GET_RAF = OptimizationModelHostNames.METHOD_GET_RAF;
    private static final String DESC_GET_RAF = "()Ljava/io/RandomAccessFile;";
    private static final String METHOD_CLOSE = OptimizationModelHostNames.METHOD_CLOSE;
    private static final String DESC_VOID = "()V";
    private static final String METHOD_SEEK = OptimizationModelHostNames.METHOD_SEEK;
    private static final String DESC_SEEK = "(J)V";
    private static final String METHOD_SKIP = OptimizationModelHostNames.METHOD_SKIP;
    private static final String DESC_SKIP = "(I)V";
    private static final String METHOD_READ_BYTE = OptimizationModelHostNames.METHOD_READ_BYTE;
    private static final String DESC_READ_BYTE = "(I)B";
    private static final String METHOD_READ_SHORT = OptimizationModelHostNames.METHOD_READ_SHORT;
    private static final String DESC_READ_SHORT = "(I)S";
    private static final String METHOD_READ_INT = OptimizationModelHostNames.METHOD_READ_INT;
    private static final String DESC_READ_INT = "(I)I";
    private static final String METHOD_READ_LONG = OptimizationModelHostNames.METHOD_READ_LONG;
    private static final String DESC_READ_LONG = "(I)J";
    private static final String METHOD_READ_BYTES = OptimizationModelHostNames.METHOD_READ_BYTES;
    private static final String DESC_READ_BYTES = "(I[BI)[B";

    private static final String DELEGATE_SYNC_GET_FILE = "syncAndGetFile";
    private static final String DELEGATE_CLOSE = "close";
    private static final String DELEGATE_SEEK = "seek";
    private static final String DELEGATE_SKIP = "skip";
    private static final String DELEGATE_READ_BYTE = "readByte";
    private static final String DELEGATE_READ_SHORT = "readShort";
    private static final String DELEGATE_READ_INT = "readInt";
    private static final String DELEGATE_READ_LONG = "readLong";
    private static final String DELEGATE_READ_BYTES = "readBytes";

    private static final Set<String> REQUIRED_METHODS = Set.of(
            INIT_NAME + INIT_FILE_DESC,
            METHOD_GET_RAF + DESC_GET_RAF,
            METHOD_CLOSE + DESC_VOID,
            METHOD_SEEK + DESC_SEEK,
            METHOD_SKIP + DESC_SKIP,
            METHOD_READ_BYTE + DESC_READ_BYTE,
            METHOD_READ_SHORT + DESC_READ_SHORT,
            METHOD_READ_INT + DESC_READ_INT,
            METHOD_READ_LONG + DESC_READ_LONG,
            METHOD_READ_BYTES + DESC_READ_BYTES);

    private static final PatchSpec SPEC = new PatchSpec(
            TARGET,
            SUPER_NAME,
            READER_INTERNAL,
            RAF_FIELD,
            BUFFERED_FIELD,
            REQUIRED_METHODS,
            FrameWriterMode.RESOURCE,
            List.of(
                    new DelegatedMethod(
                            METHOD_GET_RAF, DESC_GET_RAF, DELEGATE_SYNC_GET_FILE, List.of(), ReturnKind.REFERENCE),
                    new DelegatedMethod(METHOD_CLOSE, DESC_VOID, DELEGATE_CLOSE, List.of(), ReturnKind.VOID),
                    new DelegatedMethod(
                            METHOD_SEEK, DESC_SEEK, DELEGATE_SEEK, List.of(LocalLoad.longSlot(1)), ReturnKind.VOID),
                    new DelegatedMethod(
                            METHOD_SKIP, DESC_SKIP, DELEGATE_SKIP, List.of(LocalLoad.intSlot(1)), ReturnKind.VOID),
                    new DelegatedMethod(
                            METHOD_READ_BYTE,
                            DESC_READ_BYTE,
                            DELEGATE_READ_BYTE,
                            List.of(LocalLoad.intSlot(1)),
                            ReturnKind.INT),
                    new DelegatedMethod(
                            METHOD_READ_SHORT,
                            DESC_READ_SHORT,
                            DELEGATE_READ_SHORT,
                            List.of(LocalLoad.intSlot(1)),
                            ReturnKind.INT),
                    new DelegatedMethod(
                            METHOD_READ_INT,
                            DESC_READ_INT,
                            DELEGATE_READ_INT,
                            List.of(LocalLoad.intSlot(1)),
                            ReturnKind.INT),
                    new DelegatedMethod(
                            METHOD_READ_LONG,
                            DESC_READ_LONG,
                            DELEGATE_READ_LONG,
                            List.of(LocalLoad.intSlot(1)),
                            ReturnKind.LONG),
                    new DelegatedMethod(
                            METHOD_READ_BYTES,
                            DESC_READ_BYTES,
                            DELEGATE_READ_BYTES,
                            List.of(LocalLoad.intSlot(1), LocalLoad.refSlot(2), LocalLoad.intSlot(3)),
                            ReturnKind.REFERENCE)));

    private BufferedRandomAccessReadPatcher() {}

    /**
     * Patches {@code RandomAccess$c} when its verified class shape matches and buffering is absent.
     *
     * @param internalName JVM internal class name
     * @param loader target host class loader, nullable
     * @param classfileBuffer input class bytes
     * @return patched bytes, or {@code null} when not applicable or already patched
     */
    static byte[] tryPatch(final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        return BufferedRandomAccessPatchScaffold.tryPatch(SPEC, internalName, loader, classfileBuffer);
    }
}
