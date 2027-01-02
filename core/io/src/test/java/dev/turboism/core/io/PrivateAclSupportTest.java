package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.attribute.UserPrincipalNotFoundException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

final class PrivateAclSupportTest {

    private static final UserPrincipal BUILTIN_ADMINS = principal("BUILTIN\\Administrators");
    private static final UserPrincipal NT_SYSTEM = principal("NT AUTHORITY\\SYSTEM");
    private static final UserPrincipal ACTIVE_USER = principal("WORKSTATION\\Artist");
    private static final UserPrincipal OTHER_USER = principal("WORKSTATION\\OtherUser");
    private static final UserPrincipal EVERYONE = principal("Everyone");

    @Test
    void adminOwnedPathRetainsActiveUserWithoutDuplicatingWellKnownAccounts() {
        final UserPrincipalLookupService lookup = fakeLookup(Map.of(
                "WORKSTATION\\Artist", ACTIVE_USER,
                "SYSTEM", NT_SYSTEM,
                "Administrators", BUILTIN_ADMINS));

        final List<UserPrincipal> ownerOnly =
                PrivateAclSupport.ownerOnlyPrincipals(lookup, BUILTIN_ADMINS, "WORKSTATION", "Artist");
        assertEquals(List.of(BUILTIN_ADMINS, ACTIVE_USER), ownerOnly);

        final List<UserPrincipal> privateState =
                PrivateAclSupport.privateStatePrincipals(lookup, BUILTIN_ADMINS, "WORKSTATION", "Artist");
        assertEquals(List.of(BUILTIN_ADMINS, ACTIVE_USER, NT_SYSTEM), privateState);

        final Optional<UserPrincipal> resolved =
                PrivateAclSupport.currentUserIfOwnerIsAdministrators(lookup, BUILTIN_ADMINS, "WORKSTATION", "Artist");
        assertTrue(PrivateAclSupport.isTrustedPrivatePrincipal(ACTIVE_USER, BUILTIN_ADMINS, resolved));
        assertTrue(PrivateAclSupport.isTrustedPrivatePrincipal(NT_SYSTEM, BUILTIN_ADMINS, resolved));
        assertTrue(PrivateAclSupport.isTrustedPrivatePrincipal(BUILTIN_ADMINS, BUILTIN_ADMINS, resolved));
        assertFalse(PrivateAclSupport.isTrustedPrivatePrincipal(OTHER_USER, BUILTIN_ADMINS, resolved));
        assertFalse(PrivateAclSupport.isTrustedPrivatePrincipal(EVERYONE, BUILTIN_ADMINS, resolved));
    }

    @Test
    void userOwnedPathNeverAddsAnotherInteractiveUser() {
        final UserPrincipalLookupService lookup = fakeLookup(Map.of(
                "WORKSTATION\\OtherUser", OTHER_USER,
                "SYSTEM", NT_SYSTEM,
                "Administrators", BUILTIN_ADMINS));

        assertEquals(
                List.of(ACTIVE_USER),
                PrivateAclSupport.ownerOnlyPrincipals(lookup, ACTIVE_USER, "WORKSTATION", "OtherUser"));
        assertEquals(
                List.of(ACTIVE_USER, NT_SYSTEM, BUILTIN_ADMINS),
                PrivateAclSupport.privateStatePrincipals(lookup, ACTIVE_USER, "WORKSTATION", "OtherUser"));
        assertFalse(PrivateAclSupport.isTrustedPrivatePrincipal(OTHER_USER, ACTIVE_USER, Optional.of(OTHER_USER)));
    }

    @Test
    void compatibleChildOwnerAllowsWindowsUacSplitTokenPairsOnly() {
        final Optional<UserPrincipal> active = Optional.of(ACTIVE_USER);
        assertTrue(PrivateAclSupport.isCompatibleChildOwner(false, ACTIVE_USER, BUILTIN_ADMINS, active));
        assertTrue(PrivateAclSupport.isCompatibleChildOwner(false, BUILTIN_ADMINS, ACTIVE_USER, Optional.empty()));
        assertFalse(PrivateAclSupport.isCompatibleChildOwner(false, OTHER_USER, BUILTIN_ADMINS, active));
        assertFalse(PrivateAclSupport.isCompatibleChildOwner(false, OTHER_USER, ACTIVE_USER, Optional.empty()));
        assertFalse(PrivateAclSupport.isCompatibleChildOwner(true, ACTIVE_USER, BUILTIN_ADMINS, active));
        assertTrue(PrivateAclSupport.isCompatibleChildOwner(true, ACTIVE_USER, ACTIVE_USER, Optional.empty()));
    }

    @Test
    void ownerOnlyEntryIncludesAclAndDeletePermissionsForSplitTokenAccess() {
        final AclEntry fileEntry = PrivateAclSupport.ownerOnlyEntry(ACTIVE_USER, false);
        assertTrue(fileEntry.permissions().contains(AclEntryPermission.READ_ACL));
        assertTrue(fileEntry.permissions().contains(AclEntryPermission.WRITE_ACL));
        assertTrue(fileEntry.permissions().contains(AclEntryPermission.DELETE));
        assertTrue(fileEntry.permissions().contains(AclEntryPermission.SYNCHRONIZE));
        assertFalse(fileEntry.permissions().contains(AclEntryPermission.EXECUTE));
        assertFalse(fileEntry.permissions().contains(AclEntryPermission.DELETE_CHILD));

        final AclEntry dirEntry = PrivateAclSupport.ownerOnlyEntry(ACTIVE_USER, true);
        assertTrue(dirEntry.permissions().contains(AclEntryPermission.READ_ACL));
        assertTrue(dirEntry.permissions().contains(AclEntryPermission.WRITE_ACL));
        assertTrue(dirEntry.permissions().contains(AclEntryPermission.DELETE));
        assertTrue(dirEntry.permissions().contains(AclEntryPermission.EXECUTE));
        assertTrue(dirEntry.permissions().contains(AclEntryPermission.DELETE_CHILD));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void resolvesCurrentWindowsUserWhenOwnerIsAdministrators(@TempDir final Path tempDir) {
        final Optional<UserPrincipal> resolved =
                PrivateAclSupport.currentUserIfOwnerIsAdministrators(tempDir, BUILTIN_ADMINS);
        assertTrue(resolved.isPresent());
        assertFalse(PrivateAclSupport.isSystemOrAdministrators(resolved.get()));
    }

    private static UserPrincipal principal(final String name) {
        return new NamedPrincipal(name);
    }

    private static UserPrincipalLookupService fakeLookup(final Map<String, UserPrincipal> entries) {
        return new UserPrincipalLookupService() {
            @Override
            public UserPrincipal lookupPrincipalByName(final String name) throws IOException {
                final UserPrincipal found = entries.get(name);
                if (found == null) {
                    throw new UserPrincipalNotFoundException(name);
                }
                return found;
            }

            @Override
            public GroupPrincipal lookupPrincipalByGroupName(final String group) throws IOException {
                throw new UserPrincipalNotFoundException(group);
            }
        };
    }

    private record NamedPrincipal(String name) implements UserPrincipal {
        @Override
        public String getName() {
            return name;
        }
    }
}
