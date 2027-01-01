package dev.turboism.adapter.cubism.profile;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact reviewed object context-menu bindings for one supported Cubism artifact.
 *
 * <p>The profile is data only: it names the host methods and the cardinalities the transform must
 * prove, and the installer adapts each binding to its transformer. Keeping the host names here
 * rather than in {@code :bootstrap} is what lets the composition layer stay free of host-package
 * literals.</p>
 *
 * <p>The {@code object-context-menu} target-class table owns the per-generation owners, append
 * methods, and cardinalities, so a newly reviewed generation changes data only. The profile
 * refuses a table whose scoping list disagrees with the bound owners.</p>
 *
 * @param bindings the four reviewed bindings, in deformer, parameter, parts, workspace order
 */
public record ObjectContextMenuHostProfile(List<ContextMenuBindingSpec> bindings) {

    private static final String TABLE = "object-context-menu";

    // ---- Table value ids; the reviewed owners and cardinalities live in the table, not here ----
    private static final String WORKSPACE_OWNER = "workspaceOwner";
    private static final String DEFORMER_APPEND_METHOD = "deformerAppendMethod";
    private static final String PARAMETER_APPEND_METHOD = "parameterAppendMethod";
    private static final String DEFORMER_APPENDS = "deformerAppends";
    private static final String PARAMETER_OWNER = "parameterOwner";
    private static final String PARAMETER_METHOD = "parameterMethod";
    private static final String PARAMETER_APPENDS = "parameterAppends";
    private static final String PARTS_OWNER = "partsOwner";
    private static final String PARTS_APPENDS = "partsAppends";
    private static final String WORKSPACE_APPENDS = "workspaceAppends";
    private static final String DEFORMER_INJECTION_POINT = "deformerInjectionPoint";
    private static final String PARAMETER_INJECTION_POINT = "parameterInjectionPoint";
    private static final String PARTS_INJECTION_POINT = "partsInjectionPoint";
    private static final String WORKSPACE_INJECTION_POINT = "workspaceInjectionPoint";
    private static final String DEFORMER_SOURCE_LOCALS = "deformerSourceLocals";
    private static final String PARAMETER_SOURCE_LOCALS = "parameterSourceLocals";
    private static final String PARTS_SOURCE_LOCALS = "partsSourceLocals";
    private static final String WORKSPACE_SOURCE_LOCALS = "workspaceSourceLocals";

    /** Menu class every append binding writes into. */
    private static final String MENU = hostSymbol("objectContextMenuHostProfile.menu");

    /** Descriptor of the menu item an append binding adds. */
    private static final String ITEM = "Lcom/live2d/ui/menu/CMenuItem;";

    /** Deformer palette owner that opens the deformer-tab menu on every reviewed generation. */
    private static final String DEFORMER_OWNER = hostSymbol("deformerOwner");

    /** Mouse-event descriptor every reviewed menu-opening method declares. */
    private static final String MOUSE_DESCRIPTOR = "(Ljava/awt/event/MouseEvent;)V";

    /** Descriptor of the plain menu-item append method. */
    private static final String APPEND_DESCRIPTOR = "(" + ITEM + ")V";

    /** Descriptor of the workspace menu-item append method, which also places the item. */
    private static final String WORKSPACE_APPEND_DESCRIPTOR = "(" + ITEM + "Ljava/awt/GridBagConstraints;)V";

    /** Workspace menu-opening method descriptor, shared by every reviewed generation. */
    private static final String WORKSPACE_OPERATION_DESCRIPTOR = hostSymbol("workspaceOperationDescriptor");

    /** Deformer-tab menu-opening method name, identical on every reviewed generation. */
    private static final String DEFORMER_METHOD = hostSymbol("deformerMethod");

    /** Parts-tab menu-opening method name, identical on every reviewed generation. */
    private static final String PARTS_METHOD = hostSymbol("partsMethod");

    /** Workspace menu-opening method name, identical on every reviewed generation. */
    private static final String WORKSPACE_METHOD = hostSymbol("workspaceMethod");

    /** Workspace append method name, identical on every reviewed generation. */
    private static final String WORKSPACE_APPEND_METHOD = hostSymbol("workspaceAppendMethod");

    /** The four bindings a profile declares, one per menu location. */
    private static final int BINDING_COUNT = 4;

    /**
     * Creates a new {@code ObjectContextMenuHostProfile} instance.
     *
     * @param bindings the bindings
     */
    public ObjectContextMenuHostProfile {
        bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        if (bindings.size() != BINDING_COUNT) {
            throw new IllegalArgumentException("object context-menu profile requires four bindings");
        }
    }

    /**
     * Resolves the reviewed bindings for a host artifact.
     *
     * @param artifact the located host artifact digest
     * @return the matching profile, or empty for an unreviewed artifact
     */
    public static Optional<ObjectContextMenuHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact)
                .flatMap(ObjectContextMenuHostProfile::forReviewedVersion);
    }

    /**
     * Resolves the reviewed bindings by declared reviewed generation, for a compatibility host that
     * bound its declared version.
     *
     * @param cubismVersion the host-declared reviewed version
     * @return the matching profile, or empty for any unreviewed version
     */
    public static Optional<ObjectContextMenuHostProfile> forReviewedVersion(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        if (!ReviewedHostArtifacts.reviewedCubismVersions().contains(cubismVersion)) {
            return Optional.empty();
        }
        return Optional.of(profileFor(cubismVersion));
    }

    private static ObjectContextMenuHostProfile profileFor(final String version) {
        final String deformerAndPartsAppendMethod = TargetClassTable.value(TABLE, version, DEFORMER_APPEND_METHOD);
        final ObjectContextMenuHostProfile profile = new ObjectContextMenuHostProfile(List.of(
                append(
                        DEFORMER_OWNER,
                        DEFORMER_METHOD,
                        deformerAndPartsAppendMethod,
                        ContextMenuBindingSpec.Location.DEFORMER_TAB,
                        count(version, DEFORMER_APPENDS),
                        count(version, DEFORMER_INJECTION_POINT),
                        locals(version, DEFORMER_SOURCE_LOCALS)),
                append(
                        TargetClassTable.value(TABLE, version, PARAMETER_OWNER),
                        TargetClassTable.value(TABLE, version, PARAMETER_METHOD),
                        TargetClassTable.value(TABLE, version, PARAMETER_APPEND_METHOD),
                        ContextMenuBindingSpec.Location.PARAMETER_TAB,
                        count(version, PARAMETER_APPENDS),
                        count(version, PARAMETER_INJECTION_POINT),
                        locals(version, PARAMETER_SOURCE_LOCALS)),
                append(
                        TargetClassTable.value(TABLE, version, PARTS_OWNER),
                        PARTS_METHOD,
                        deformerAndPartsAppendMethod,
                        ContextMenuBindingSpec.Location.PART_TAB,
                        count(version, PARTS_APPENDS),
                        count(version, PARTS_INJECTION_POINT),
                        locals(version, PARTS_SOURCE_LOCALS)),
                new ContextMenuBindingSpec(
                        TargetClassTable.value(TABLE, version, WORKSPACE_OWNER),
                        WORKSPACE_METHOD,
                        WORKSPACE_OPERATION_DESCRIPTOR,
                        MENU,
                        WORKSPACE_APPEND_METHOD,
                        WORKSPACE_APPEND_DESCRIPTOR,
                        ContextMenuBindingSpec.Location.WORKSPACE_OBJECT,
                        ContextMenuBindingSpec.Shape.APPEND_POINT,
                        count(version, WORKSPACE_APPENDS),
                        count(version, WORKSPACE_INJECTION_POINT),
                        locals(version, WORKSPACE_SOURCE_LOCALS))));
        final List<String> declared = TargetClassTable.classes(TABLE, version);
        final List<String> bound = profile.bindings().stream()
                .map(ContextMenuBindingSpec::operationOwner)
                .toList();
        if (!declared.equals(bound)) {
            throw new IllegalStateException("object-context-menu table scopes " + declared + " for version " + version
                    + " but the bindings open " + bound);
        }
        return profile;
    }

    /**
     * Reads one reviewed append cardinality.
     *
     * <p>A table entry that is not a decimal count refuses the profile instead of defaulting, so a
     * malformed row can never admit a transform with the wrong proven cardinality.</p>
     */
    private static int count(final String version, final String id) {
        final String raw = TargetClassTable.value(TABLE, version, id);
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException failure) {
            throw new IllegalStateException(
                    "object-context-menu table declares '" + id + "' as '" + raw + "' for version " + version, failure);
        }
    }

    /**
     * Reads one reviewed comma-separated local-variable slot list, failing closed on malformed entries.
     */
    private static int[] locals(final String version, final String id) {
        final String raw = TargetClassTable.value(TABLE, version, id);
        final String[] parts = raw.split(",", -1);
        final int[] slots = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            final String token = parts[i].trim();
            if (token.isEmpty()) {
                throw new IllegalStateException(
                        "object-context-menu table declares '" + id + "' as '" + raw + "' for version " + version);
            }
            try {
                slots[i] = Integer.parseInt(token);
            } catch (NumberFormatException failure) {
                throw new IllegalStateException(
                        "object-context-menu table declares '" + id + "' as '" + raw + "' for version " + version,
                        failure);
            }
        }
        return slots;
    }

    private static ContextMenuBindingSpec append(
            final String operationOwner,
            final String operationMethod,
            final String appendMethod,
            final ContextMenuBindingSpec.Location location,
            final int expectedAppends,
            final int injectionPoint,
            final int... sourceLocals) {
        return ContextMenuBindingSpec.appendPoint(
                operationOwner,
                operationMethod,
                MOUSE_DESCRIPTOR,
                MENU,
                appendMethod,
                APPEND_DESCRIPTOR,
                location,
                expectedAppends,
                injectionPoint,
                sourceLocals);
    }
}
