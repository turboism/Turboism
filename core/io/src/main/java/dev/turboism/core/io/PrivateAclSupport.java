package dev.turboism.core.io;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves Windows ACL principals for private Turboism files and directories.
 *
 * <p>Elevated Windows processes create directories owned by {@code BUILTIN\Administrators}. Under UAC
 * split tokens, restricting an ACL solely to {@code Administrators} locks out the same user's
 * standard processes. When the owner is {@code Administrators}, this helper retains the active
 * interactive user principal alongside the owner so non-elevated runs keep access without exposing
 * private state to other accounts.
 */
public final class PrivateAclSupport {

    private static final String ADMINISTRATORS_NAME = "ADMINISTRATORS";
    private static final String ADMINISTRATORS_SUFFIX = "\\ADMINISTRATORS";
    private static final String SYSTEM_NAME = "SYSTEM";
    private static final String SYSTEM_SUFFIX = "\\SYSTEM";
    private static final String DOMAIN_SEPARATOR = "\\";
    private static final String USER_DOMAIN_ENV = "USERDOMAIN";
    private static final String USER_NAME_PROPERTY = "user.name";
    private static final List<String> WELL_KNOWN_TRUSTED_ACCOUNTS = List.of("SYSTEM", "Administrators");

    private PrivateAclSupport() {}

    /**
     * Returns true when {@code principal} represents the Windows {@code Administrators} group.
     *
     * @param principal the principal
     * @return {@code true} if is administrators principal
     */
    public static boolean isAdministratorsPrincipal(final UserPrincipal principal) {
        if (principal == null || principal.getName() == null) {
            return false;
        }
        final String name = principal.getName().toUpperCase(Locale.ROOT);
        return name.endsWith(ADMINISTRATORS_SUFFIX) || name.equals(ADMINISTRATORS_NAME);
    }

    /**
     * Returns true when {@code principal} represents Windows {@code SYSTEM} or {@code Administrators}.
     *
     * @param principal the principal
     * @return {@code true} if is system or administrators
     */
    public static boolean isSystemOrAdministrators(final UserPrincipal principal) {
        if (principal == null || principal.getName() == null) {
            return false;
        }
        final String name = principal.getName().toUpperCase(Locale.ROOT);
        return name.endsWith(SYSTEM_SUFFIX)
                || name.equals(SYSTEM_NAME)
                || name.endsWith(ADMINISTRATORS_SUFFIX)
                || name.equals(ADMINISTRATORS_NAME);
    }

    /**
     * Resolves the current interactive user principal only when {@code owner} is {@code Administrators}.
     *
     * @param path the path
     * @param owner the owner
     * @return the current user if owner is administrators
     */
    public static Optional<UserPrincipal> currentUserIfOwnerIsAdministrators(
            final Path path, final UserPrincipal owner) {
        Objects.requireNonNull(path, "path");
        return currentUserIfOwnerIsAdministrators(
                path.getFileSystem().getUserPrincipalLookupService(),
                owner,
                System.getenv(USER_DOMAIN_ENV),
                System.getProperty(USER_NAME_PROPERTY));
    }

    static Optional<UserPrincipal> currentUserIfOwnerIsAdministrators(
            final UserPrincipalLookupService lookup,
            final UserPrincipal owner,
            final String userDomain,
            final String userName) {
        if (!isAdministratorsPrincipal(owner) || lookup == null || userName == null || userName.isBlank()) {
            return Optional.empty();
        }
        final List<String> candidates = new ArrayList<>(2);
        final String trimmedUser = userName.trim();
        if (userDomain != null && !userDomain.isBlank() && !trimmedUser.contains(DOMAIN_SEPARATOR)) {
            candidates.add(userDomain.trim() + DOMAIN_SEPARATOR + trimmedUser);
        }
        candidates.add(trimmedUser);
        for (final String candidate : candidates) {
            try {
                final UserPrincipal resolved = lookup.lookupPrincipalByName(candidate);
                if (resolved != null && !resolved.equals(owner) && !isSystemOrAdministrators(resolved)) {
                    return Optional.of(resolved);
                }
            } catch (IOException | UnsupportedOperationException ignored) {
                // Continue to the next name format; owner-only remains the safe fallback.
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the principals allowed on an owner-only ACL entry list.
     *
     * @param path the path
     * @param owner the owner
     * @return the owner only principals
     */
    public static List<UserPrincipal> ownerOnlyPrincipals(final Path path, final UserPrincipal owner) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(owner, "owner");
        return ownerOnlyPrincipals(
                path.getFileSystem().getUserPrincipalLookupService(),
                owner,
                System.getenv(USER_DOMAIN_ENV),
                System.getProperty(USER_NAME_PROPERTY));
    }

    static List<UserPrincipal> ownerOnlyPrincipals(
            final UserPrincipalLookupService lookup,
            final UserPrincipal owner,
            final String userDomain,
            final String userName) {
        Objects.requireNonNull(owner, "owner");
        final Optional<UserPrincipal> currentUser =
                currentUserIfOwnerIsAdministrators(lookup, owner, userDomain, userName);
        if (currentUser.isEmpty()) {
            return List.of(owner);
        }
        return List.of(owner, currentUser.get());
    }

    /**
     * Builds an owner-only Windows ACE that keeps non-elevated split-token access intact.
     *
     * <p>Includes {@code READ_ACL}, {@code WRITE_ACL}, and {@code DELETE} so a standard process can
     * inspect, tighten, and atomically replace files owned by {@code BUILTIN\Administrators}.</p>
     *
     * @param principal the principal
     * @param directory whether directory is enabled
     * @return the owner only entry
     */
    public static AclEntry ownerOnlyEntry(final UserPrincipal principal, final boolean directory) {
        Objects.requireNonNull(principal, "principal");
        final Set<AclEntryPermission> permissions = EnumSet.noneOf(AclEntryPermission.class);
        permissions.add(AclEntryPermission.READ_DATA);
        permissions.add(AclEntryPermission.WRITE_DATA);
        permissions.add(AclEntryPermission.APPEND_DATA);
        permissions.add(AclEntryPermission.READ_ATTRIBUTES);
        permissions.add(AclEntryPermission.WRITE_ATTRIBUTES);
        permissions.add(AclEntryPermission.READ_NAMED_ATTRS);
        permissions.add(AclEntryPermission.WRITE_NAMED_ATTRS);
        permissions.add(AclEntryPermission.READ_ACL);
        permissions.add(AclEntryPermission.WRITE_ACL);
        permissions.add(AclEntryPermission.DELETE);
        permissions.add(AclEntryPermission.SYNCHRONIZE);
        if (directory) {
            permissions.add(AclEntryPermission.EXECUTE);
            permissions.add(AclEntryPermission.DELETE_CHILD);
        }
        return AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW)
                .setPrincipal(principal)
                .setPermissions(permissions)
                .build();
    }

    /**
     * Returns deduplicated principals allowed on private update state (owner, active user if admin-owned, SYSTEM, Administrators).
     *
     * @param path the path
     * @param owner the owner
     * @return the private state principals
     */
    public static List<UserPrincipal> privateStatePrincipals(final Path path, final UserPrincipal owner) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(owner, "owner");
        return privateStatePrincipals(
                path.getFileSystem().getUserPrincipalLookupService(),
                owner,
                System.getenv(USER_DOMAIN_ENV),
                System.getProperty(USER_NAME_PROPERTY));
    }

    static List<UserPrincipal> privateStatePrincipals(
            final UserPrincipalLookupService lookup,
            final UserPrincipal owner,
            final String userDomain,
            final String userName) {
        Objects.requireNonNull(owner, "owner");
        final List<UserPrincipal> principals = new ArrayList<>(4);
        principals.add(owner);
        currentUserIfOwnerIsAdministrators(lookup, owner, userDomain, userName).ifPresent(principals::add);
        if (lookup != null) {
            for (final String account : WELL_KNOWN_TRUSTED_ACCOUNTS) {
                try {
                    final UserPrincipal resolved = lookup.lookupPrincipalByName(account);
                    if (resolved != null && !principals.contains(resolved)) {
                        principals.add(resolved);
                    }
                } catch (IOException | UnsupportedOperationException unavailable) {
                    // Owner-only is stricter; absence of a well-known account is not an error.
                }
            }
        }
        return List.copyOf(principals);
    }

    /**
     * Returns true when {@code principal} is permitted on private state owned by {@code owner}.
     *
     * @param path the path
     * @param principal the principal
     * @param owner the owner
     * @return {@code true} if is trusted private principal
     */
    public static boolean isTrustedPrivatePrincipal(
            final Path path, final UserPrincipal principal, final UserPrincipal owner) {
        return isTrustedPrivatePrincipal(principal, owner, currentUserIfOwnerIsAdministrators(path, owner));
    }

    /**
     * Returns true when {@code principal} is permitted using a pre-resolved active user principal.
     *
     * @param principal the principal
     * @param owner the owner
     * @param adminOwnerActiveUser the admin owner active user
     * @return {@code true} if is trusted private principal
     */
    public static boolean isTrustedPrivatePrincipal(
            final UserPrincipal principal,
            final UserPrincipal owner,
            final Optional<UserPrincipal> adminOwnerActiveUser) {
        if (principal == null) {
            return false;
        }
        if (principal.equals(owner) || isSystemOrAdministrators(principal)) {
            return true;
        }
        return isAdministratorsPrincipal(owner)
                && adminOwnerActiveUser.isPresent()
                && adminOwnerActiveUser.get().equals(principal);
    }

    /**
     * Returns true when {@code childOwner} is compatible with a root owned by {@code rootOwner}.
     *
     * <p>POSIX requires exact owner equality. Windows allows UAC split-token pairs where an elevated
     * process owns the root as {@code Administrators} and a standard process owns children as the
     * active interactive user, or vice versa.
     *
     * @param posix whether posix is enabled
     * @param childOwner the child owner
     * @param rootOwner the root owner
     * @param adminOwnerActiveUser the admin owner active user
     * @return {@code true} if is compatible child owner
     */
    public static boolean isCompatibleChildOwner(
            final boolean posix,
            final UserPrincipal childOwner,
            final UserPrincipal rootOwner,
            final Optional<UserPrincipal> adminOwnerActiveUser) {
        if (childOwner == null || rootOwner == null) {
            return false;
        }
        if (posix) {
            return rootOwner.equals(childOwner);
        }
        return isTrustedPrivatePrincipal(childOwner, rootOwner, adminOwnerActiveUser);
    }
}
