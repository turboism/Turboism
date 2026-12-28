package dev.turboism.recentfile;

import dev.turboism.adapter.cubism.workspace.RecentFileAdapter;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import java.util.List;
import java.util.Objects;

/** Runtime {@link RecentFileService}: permission-gated host Recent menu projection. */
public final class RuntimeRecentFileService implements RecentFileService {
    /** Permission. */
    public static final String PERMISSION = dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ;

    private final RecentFileAdapter adapter;
    private final PermissionChecker permissionChecker;

    /**
     * Creates a new {@code RuntimeRecentFileService} instance.
     *
     * @param adapter the adapter
     * @param permissionChecker the permission checker
     */
    public RuntimeRecentFileService(final RecentFileAdapter adapter, final PermissionChecker permissionChecker) {
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
    }

    @Override
    public List<RecentFileSummary> list() {
        permissionChecker.check(PERMISSION, "cubism.recent-file.list");
        return adapter.list();
    }

    @Override
    public boolean open(final RecentFileId id) {
        Objects.requireNonNull(id, "id");
        permissionChecker.check(PERMISSION, "cubism.recent-file.open");
        return adapter.open(id);
    }

    @Override
    public boolean isAvailable() {
        // A probe failure (for example host-session teardown running on this
        // thread) means the host is unavailable; the contract never throws.
        try {
            return adapter.available();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }
}
