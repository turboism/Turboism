package dev.turboism.script.gateway;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Immutable capability provenance metadata propagated from an authorized parent SDK call or
 * callback to returned non-record SDK child handles.
 *
 * @param requiredAllPermissions permission IDs that the session must hold in full
 * @param requiredAnyPermissions optional non-empty set of permission IDs where the session must
 *     hold at least one
 * @param readOnly {@code true} when the parent call only authorized read-only access, preventing
 *     mutating method calls on child handles
 */
record HandleCapabilityScope(Set<String> requiredAllPermissions, Set<String> requiredAnyPermissions, boolean readOnly) {

    private static final HandleCapabilityScope UNPRIVILEGED = new HandleCapabilityScope(Set.of(), Set.of(), false);
    private static final HandleCapabilityScope UNPRIVILEGED_READ_ONLY =
            new HandleCapabilityScope(Set.of(), Set.of(), true);

    HandleCapabilityScope {
        requiredAllPermissions = requiredAllPermissions == null ? Set.of() : Set.copyOf(requiredAllPermissions);
        requiredAnyPermissions = requiredAnyPermissions == null ? Set.of() : Set.copyOf(requiredAnyPermissions);
    }

    static HandleCapabilityScope unprivileged() {
        return UNPRIVILEGED;
    }

    static HandleCapabilityScope unprivilegedReadOnly() {
        return UNPRIVILEGED_READ_ONLY;
    }

    static HandleCapabilityScope full(final String requiredPermission) {
        return new HandleCapabilityScope(Set.of(requiredPermission), Set.of(), false);
    }

    static HandleCapabilityScope full(
            final Set<String> requiredAllPermissions, final Set<String> requiredAnyPermissions) {
        return new HandleCapabilityScope(requiredAllPermissions, requiredAnyPermissions, false);
    }

    static HandleCapabilityScope readOnly(final String requiredPermission) {
        return new HandleCapabilityScope(Set.of(requiredPermission), Set.of(), true);
    }

    static HandleCapabilityScope readOnlyAny(final Set<String> requiredAnyPermissions) {
        return new HandleCapabilityScope(Set.of(), requiredAnyPermissions, true);
    }

    static HandleCapabilityScope readOnly(
            final Set<String> requiredAllPermissions, final Set<String> requiredAnyPermissions) {
        return new HandleCapabilityScope(requiredAllPermissions, requiredAnyPermissions, true);
    }

    boolean isSatisfiedBy(final Set<String> grantedPermissionIds) {
        for (final String permission : requiredAllPermissions) {
            if (!grantedPermissionIds.contains(permission)) {
                return false;
            }
        }
        if (!requiredAnyPermissions.isEmpty()) {
            for (final String permission : requiredAnyPermissions) {
                if (grantedPermissionIds.contains(permission)) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    static HandleCapabilityScope merge(final HandleCapabilityScope first, final HandleCapabilityScope second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        final Set<String> mergedAll = new LinkedHashSet<>(first.requiredAllPermissions);
        mergedAll.addAll(second.requiredAllPermissions);
        final Set<String> mergedAny;
        if (first.requiredAnyPermissions.isEmpty()) {
            mergedAny = second.requiredAnyPermissions;
        } else if (second.requiredAnyPermissions.isEmpty()) {
            mergedAny = first.requiredAnyPermissions;
        } else {
            mergedAny = new LinkedHashSet<>(first.requiredAnyPermissions);
            mergedAny.retainAll(second.requiredAnyPermissions);
        }
        return new HandleCapabilityScope(mergedAll, mergedAny, first.readOnly || second.readOnly);
    }
}
