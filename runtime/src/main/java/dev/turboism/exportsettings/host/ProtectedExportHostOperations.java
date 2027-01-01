package dev.turboism.exportsettings.host;

import dev.turboism.exportsettings.orchestration.ProtectedExportHostPort;
import dev.turboism.exportsettings.orchestration.ProtectedExportSurfacePort;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import java.io.File;
import java.io.IOException;

/**
 * Semantic seam between the protected-export orchestrator and verified host members.
 *
 * <p>All host objects are opaque {@code Object} handles; the production implementation is
 * {@link VerifiedProtectedExportHostOperations}, backed by the exact record slice of the
 * admitted reviewed build (5.2.03, 5.3.02 or 5.3.03).
 * Tests substitute fakes to drive the fault-injection matrix without a host.</p>
 */
public interface ProtectedExportHostOperations extends ProtectedExportHostPort {

    @Override
    default String modelStemFromMocFile(final File mocFile) {
        return ProtectedExportHostExportSurfaceOps.modelStemFromMocFile(mocFile);
    }

    @Override
    default ProtectedExportSurfacePort.StagedMocBundle stageInMemoryExport(
            final CubismMocExport extracted, final File stagedMocFile) throws IOException {
        return ProtectedExportHostExportSurfaceOps.stageInMemoryExport(extracted, stagedMocFile);
    }
}
