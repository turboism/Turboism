package dev.turboism.exportsettings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.mapping.verification.VerifiedAccessException;
import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.functions.Function2;
import org.junit.jupiter.api.Test;

/**
 * Behavioural pins for {@link ProtectedExportHostExportSurfaceOps}.
 *
 * <p>The native export half re-drives the host's own export entry point and force-releases a
 * locked file handle, so the guards it keeps are what stand between a wrong host object and a
 * native call: a driver that is not the verified type must be rejected before any resolution, and
 * an alias the verified plan does not carry must fail closed instead of reading as "no handles
 * held".</p>
 */
class ProtectedExportHostExportSurfaceOpsTest {

    private static final String FILE_CACHE_INSTANCE = "cubism.protected-export.file-cache.instance";

    @Test
    void theNativeReDriveRejectsANullDriverBeforeTouchingThePlan() {
        final ProtectedExportHostExportSurfaceOps ops = ops();

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> ops.invokeNativeExport(null, new Object(), new Object(), new Object()));
        assertEquals("export driver is not the verified driver type", failure.getMessage());
    }

    @Test
    void theNativeReDriveFailsClosedForANonDriverTypeOnceTheFrameIsPresent() {
        final ProtectedExportHostExportSurfaceOps ops = ops();

        assertThrows(
                VerifiedAccessException.class,
                () -> ops.invokeNativeExport(new Object(), new Object(), new Object(), new Object()));
    }

    @Test
    void theFileCacheProbeFailsClosedInsteadOfReportingNoHandles() {
        final ProtectedExportHostExportSurfaceOps ops = ops();

        final VerifiedAccessException release =
                assertThrows(VerifiedAccessException.class, () -> ops.releaseFileHandleFor(new File("model.cmo3")));
        assertEquals(FILE_CACHE_INSTANCE, release.alias());

        final VerifiedAccessException diagnostics =
                assertThrows(VerifiedAccessException.class, () -> ops.fileHandleDiagnostics(new File("model.cmo3")));
        assertEquals(FILE_CACHE_INSTANCE, diagnostics.alias());
    }

    @Test
    void theExportDialogProbeFailsClosedForANonDialogOwner() {
        final ProtectedExportHostExportSurfaceOps ops = ops();

        assertThrows(VerifiedAccessException.class, () -> ops.isExportDialog(new Object()));
        assertThrows(VerifiedAccessException.class, () -> ops.dialogModelSource(new Object()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void exportCompletionProxyUsesFunction1OnCubism50AndFunction2OnCubism51Plus() {
        final ProtectedExportHostExportSurfaceOps ops50 = new ProtectedExportHostExportSurfaceOps(
                ProtectedExportHostOpsTestSupport.resolverWithoutProtectedExportAliases("5.0.00"));
        final AtomicReference<File> receivedFile50 = new AtomicReference<>();
        final AtomicReference<List<String>> receivedOutputs50 = new AtomicReference<>();
        final Object proxy50 = ops50.newExportCompletionProxy((file, outputs) -> {
            receivedFile50.set(file);
            receivedOutputs50.set(outputs);
        });
        final Function1<File, Object> fn1 = assertInstanceOf(Function1.class, proxy50);
        final File staged50 = new File("staged-50.moc3");
        fn1.invoke(staged50);
        assertEquals(staged50, receivedFile50.get());
        assertEquals(List.of(), receivedOutputs50.get());

        final ProtectedExportHostExportSurfaceOps ops51 = new ProtectedExportHostExportSurfaceOps(
                ProtectedExportHostOpsTestSupport.resolverWithoutProtectedExportAliases("5.1.00"));
        final AtomicReference<File> receivedFile51 = new AtomicReference<>();
        final AtomicReference<List<String>> receivedOutputs51 = new AtomicReference<>();
        final Object proxy51 = ops51.newExportCompletionProxy((file, outputs) -> {
            receivedFile51.set(file);
            receivedOutputs51.set(outputs);
        });
        final Function2<File, List<String>, Object> fn2 = assertInstanceOf(Function2.class, proxy51);
        final File staged51 = new File("staged-51.moc3");
        fn2.invoke(staged51, List.of("staged-51.moc3", "staged-51.model3.json"));
        assertEquals(staged51, receivedFile51.get());
        assertEquals(List.of("staged-51.moc3", "staged-51.model3.json"), receivedOutputs51.get());
    }

    private static ProtectedExportHostExportSurfaceOps ops() {
        return new ProtectedExportHostExportSurfaceOps(
                ProtectedExportHostOpsTestSupport.resolverWithoutProtectedExportAliases());
    }
}
