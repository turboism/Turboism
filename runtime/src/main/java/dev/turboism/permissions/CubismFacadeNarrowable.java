package dev.turboism.permissions;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.permission.PluginPermission;
import java.util.List;

/**
 * Capability implemented by runtime {@link CubismFacade} instances that can derive a
 * permission-narrowed facade view without mutating the parent plugin's permission gate.
 */
public interface CubismFacadeNarrowable {

    /**
     * Derives a lightweight {@link CubismFacade} view sharing the receiver's host snapshot source,
     * lifecycle scope, and audit channel while enforcing permissions narrowed to
     * {@code allowedPermissions}.
     *
     * @param allowedPermissions narrowed permission grants for the derived view; must not be null
     * @return a new {@link CubismFacade} view bound to the narrowed permission gate
     */
    CubismFacade narrowPermissions(List<PluginPermission> allowedPermissions);
}
