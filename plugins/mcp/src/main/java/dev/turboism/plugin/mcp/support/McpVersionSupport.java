package dev.turboism.plugin.mcp.support;

import dev.turboism.sdk.cubism.command.EditorFileCommand;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Exact reviewed Editor-version and per-operation availability metadata for one MCP tool. */
public record McpVersionSupport(
        String providerCapabilityId, List<String> supportedVersions, List<OperationSupport> operations) {

    private static final Pattern EXACT_VERSION = Pattern.compile("^[0-9]+\\.[0-9]+\\.[0-9]+$");
    private static final McpVersionSupport UNSCOPED = new McpVersionSupport("", List.of(), List.of());

    /**
     * Creates a new {@code McpVersionSupport} instance.
     *
     * @param providerCapabilityId the provider capability id
     * @param supportedVersions the supported versions
     * @param operations the operations
     */
    public McpVersionSupport {
        providerCapabilityId = Objects.requireNonNull(providerCapabilityId, "providerCapabilityId")
                .strip();
        supportedVersions = exactVersions(supportedVersions, "supportedVersions");
        operations = List.copyOf(Objects.requireNonNull(operations, "operations"));
        if (providerCapabilityId.isEmpty()) {
            if (!supportedVersions.isEmpty() || !operations.isEmpty()) {
                throw new IllegalArgumentException(
                        "unscoped MCP version support cannot declare versions or operations");
            }
        } else if (supportedVersions.isEmpty()) {
            throw new IllegalArgumentException("scoped MCP version support requires exact versions");
        }
        final HashSet<String> operationNames = new HashSet<>();
        for (OperationSupport operation : operations) {
            final OperationSupport checked = Objects.requireNonNull(operation, "operation");
            if (!operationNames.add(checked.operation())) {
                throw new IllegalArgumentException("duplicate MCP operation availability: " + checked.operation());
            }
            if (!supportedVersions.containsAll(checked.supportedVersions())) {
                throw new IllegalArgumentException(
                        "operation versions must be a subset of the tool provider versions: " + checked.operation());
            }
        }
    }

    /**
     * Handles unscoped.
     *
     * @return the result
     */
    public static McpVersionSupport unscoped() {
        return UNSCOPED;
    }

    /**
     * Handles exact.
     *
     * @param providerCapabilityId the provider capability id
     * @param supportedVersions the supported versions
     * @return the result
     */
    public static McpVersionSupport exact(final String providerCapabilityId, final List<String> supportedVersions) {
        return exact(providerCapabilityId, supportedVersions, List.of());
    }

    /**
     * Handles exact.
     *
     * @param providerCapabilityId the provider capability id
     * @param supportedVersions the supported versions
     * @param operations the operations
     * @return the result
     */
    public static McpVersionSupport exact(
            final String providerCapabilityId,
            final List<String> supportedVersions,
            final List<OperationSupport> operations) {
        return new McpVersionSupport(providerCapabilityId, supportedVersions, operations);
    }

    /**
     * Advertises one SDK file command's declared releases and its single native operation.
     *
     * <p>The plugin never restates which releases resolve the command: the SDK derives that set
     * from the reviewed verification records, so an advertisement cannot outlive the record.</p>
     *
     * @param providerCapabilityId the capability the host resolves the command through
     * @param command the SDK file command whose declared releases are advertised
     * @param operation the native operation the tool performs
     * @param effect the operation effect reported to clients
     * @param reason why the operation is narrower than full persistence proof
     * @return the version support carrying exactly the command's declared releases
     */
    public static McpVersionSupport forFileCommand(
            final String providerCapabilityId,
            final EditorFileCommand command,
            final String operation,
            final McpOperationEffect effect,
            final String reason) {
        final List<String> versions = Objects.requireNonNull(command, "command").supportedVersions().stream()
                .sorted()
                .toList();
        return exact(
                providerCapabilityId,
                versions,
                List.of(OperationSupport.available(
                        operation, effect, false, UndoVerification.NOT_APPLICABLE, versions, reason)));
    }

    /**
     * Handles scoped.
     *
     * @return the result
     */
    public boolean scoped() {
        return !providerCapabilityId.isEmpty();
    }

    /** Cross-package type {@code Availability}. */
    public enum Availability {
        /** Enum constant representing available. */
        AVAILABLE,
        /** Enum constant representing runtime unavailable. */
        RUNTIME_UNAVAILABLE,
        /** Enum constant representing excluded. */
        EXCLUDED
    }

    /** Cross-package type {@code UndoVerification}. */
    public enum UndoVerification {
        /** Enum constant representing not applicable. */
        NOT_APPLICABLE,
        /** Enum constant representing runtime verified. */
        RUNTIME_VERIFIED,
        /** Enum constant representing exact host verified. */
        EXACT_HOST_VERIFIED,
        /** Enum constant representing unverified. */
        UNVERIFIED
    }

    /** Cross-package type {@code OperationSupport}. */
    public record OperationSupport(
            String operation,
            Availability availability,
            McpOperationEffect effect,
            boolean transactionEligible,
            UndoVerification undoVerification,
            List<String> supportedVersions,
            String reason) {
        /**
         * Creates a new {@code OperationSupport} instance.
         *
         * @param operation the operation
         * @param availability the availability
         * @param effect the effect
         * @param transactionEligible the transaction eligible
         * @param undoVerification the undo verification
         * @param supportedVersions the supported versions
         * @param reason the reason
         */
        public OperationSupport {
            operation = requireText(operation, "operation");
            availability = Objects.requireNonNull(availability, "availability");
            effect = Objects.requireNonNull(effect, "effect");
            undoVerification = Objects.requireNonNull(undoVerification, "undoVerification");
            supportedVersions = exactVersions(supportedVersions, "supportedVersions");
            reason = requireText(reason, "reason");
            if (availability == Availability.AVAILABLE && supportedVersions.isEmpty()) {
                throw new IllegalArgumentException(
                        "available MCP operation requires exact supported versions: " + operation);
            }
            if (availability != Availability.AVAILABLE && !supportedVersions.isEmpty()) {
                throw new IllegalArgumentException(
                        "unavailable or excluded MCP operation cannot advertise supported versions: " + operation);
            }
            if (transactionEligible
                    && (availability != Availability.AVAILABLE
                            || (effect != McpOperationEffect.READ && effect != McpOperationEffect.UNDOABLE_WRITE))) {
                throw new IllegalArgumentException(
                        "transaction-eligible operation must be an available read or undoable write: " + operation);
            }
            if (availability == Availability.AVAILABLE
                    && effect == McpOperationEffect.UNDOABLE_WRITE
                    && undoVerification != UndoVerification.RUNTIME_VERIFIED
                    && undoVerification != UndoVerification.EXACT_HOST_VERIFIED) {
                throw new IllegalArgumentException(
                        "available undoable write requires runtime or exact-host verification: " + operation);
            }
        }

        /**
         * Handles available.
         *
         * @param operation the operation
         * @param effect the effect
         * @param transactionEligible the transaction eligible
         * @param undoVerification the undo verification
         * @param supportedVersions the supported versions
         * @param reason the reason
         * @return the result
         */
        public static OperationSupport available(
                final String operation,
                final McpOperationEffect effect,
                final boolean transactionEligible,
                final UndoVerification undoVerification,
                final List<String> supportedVersions,
                final String reason) {
            return new OperationSupport(
                    operation,
                    Availability.AVAILABLE,
                    effect,
                    transactionEligible,
                    undoVerification,
                    supportedVersions,
                    reason);
        }

        static OperationSupport unavailable(
                final String operation, final McpOperationEffect effect, final String reason) {
            return new OperationSupport(
                    operation,
                    Availability.RUNTIME_UNAVAILABLE,
                    effect,
                    false,
                    UndoVerification.UNVERIFIED,
                    List.of(),
                    reason);
        }
    }

    private static List<String> exactVersions(final List<String> values, final String field) {
        final List<String> versions = List.copyOf(Objects.requireNonNull(values, field));
        final Set<String> seen = new HashSet<>();
        for (String version : versions) {
            final String checked = Objects.requireNonNull(version, "supportedVersion");
            if (!EXACT_VERSION.matcher(checked).matches()) {
                throw new IllegalArgumentException("MCP provider version must be exact: " + checked);
            }
            if (!seen.add(checked)) {
                throw new IllegalArgumentException("duplicate MCP provider version: " + checked);
            }
        }
        return versions;
    }

    private static String requireText(final String value, final String field) {
        final String checked = Objects.requireNonNull(value, field).strip();
        if (checked.isEmpty()) throw new IllegalArgumentException(field + " must not be blank");
        if (checked.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " must not contain control characters");
        }
        return checked;
    }
}
