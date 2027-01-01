package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Pure permission-check contract for Cubism domain handle wrappers.
 *
 * <p>Separates authorization checks and read-only capability probing from semantic lifecycle and
 * veto orchestration ({@link CubismSemanticLifecycleSupport}). Not part of the public SDK
 * contract.</p>
 */
public interface CubismDomainPermissionSupport {

    /**
     * Verifies that the owning plugin scope is active and holds model-read permission.
     *
     * @param operation diagnostic operation name for denial messages
     */
    void requireModelRead(String operation);

    /**
     * Verifies that the owning plugin scope is active and holds model-write permission.
     *
     * @param operation diagnostic operation name for denial messages
     */
    void requireModelWrite(String operation);

    /**
     * Verifies that the owning plugin scope is active and holds file-read permission.
     *
     * @param operation diagnostic operation name for denial messages
     */
    void requireFileRead(String operation);

    /**
     * Verifies that the owning plugin scope is active and holds file-write permission.
     *
     * @param operation diagnostic operation name for denial messages
     */
    void requireFileWrite(String operation);

    /**
     * Probes ordinary-keyform write support for a Cubism handle under model-read permission,
     * reflecting whether model-write permission is also granted without failing read-only callers.
     *
     * @param operation diagnostic operation name for permission checks
     * @param delegateProbe supplier querying the underlying handle's write support
     * @return write support annotated with the caller's write-permission check result
     */
    default OrdinaryKeyformWriteSupport probeOrdinaryKeyformWriteSupport(
            final String operation, final Supplier<OrdinaryKeyformWriteSupport> delegateProbe) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(delegateProbe, "delegateProbe");
        requireModelRead(operation);
        final OrdinaryKeyformWriteSupport support = delegateProbe.get();
        OrdinaryKeyformWriteSupport.Check permission = OrdinaryKeyformWriteSupport.Check.PRESENT;
        try {
            requireModelWrite(operation);
        } catch (CubismPermissionException denied) {
            permission = OrdinaryKeyformWriteSupport.Check.ABSENT;
        }
        return support.withWritePermission(permission);
    }
}
