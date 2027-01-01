package dev.turboism.adapter.cubism.profile;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact Q-menu owner, context class, and method bindings for one reviewed Cubism generation.
 *
 * <p>The parameter-point menu is opened by two methods of one palette class; both take the class's
 * own inner context type. The reviewed {@code parameter-point-context-menu} target-class table owns
 * the class letter, the scoped owner, and the method/menu-getter bindings, so a newly reviewed
 * generation changes data only.</p>
 *
 * @param owner internal name of the palette class that opens the Q-menu
 * @param contextDescriptor JVM descriptor of the inner context type both methods receive
 * @param bindings the two reviewed Q-menu method bindings in primary, secondary order
 */
public record ParameterPointContextMenuHostProfile(String owner, String contextDescriptor, List<Binding> bindings) {

    private static final String TABLE = "parameter-point-context-menu";

    /** Table value id naming the palette class that opens the Q-menu. */
    private static final String OWNER = "owner";

    /** Table value id naming the inner context type both menu-opening methods receive. */
    private static final String CONTEXT_SUFFIX = "contextSuffix";

    /** Table value id naming the primary Q-menu show method. */
    private static final String PRIMARY_METHOD = "primaryMethod";

    /** Table value id naming the static menu-getter invoked by the primary Q-menu show method. */
    private static final String PRIMARY_MENU_GETTER = "primaryMenuGetter";

    /** Table value id naming the secondary Q-menu show method. */
    private static final String SECONDARY_METHOD = "secondaryMethod";

    /** Table value id naming the static menu-getter invoked by the secondary Q-menu show method. */
    private static final String SECONDARY_MENU_GETTER = "secondaryMenuGetter";

    /** Table value id naming the trailing descriptor suffix shared by both Q-menu show methods. */
    private static final String METHOD_DESCRIPTOR_SUFFIX = "methodDescriptorSuffix";

    /** Number of Q-menu show bindings a reviewed profile declares. */
    private static final int BINDING_COUNT = 2;

    /**
     * Exact host method and static menu-getter binding for one Q-menu show site.
     *
     * @param owner internal name of the palette class declaring the method
     * @param method exact instance method name that displays the Q-menu
     * @param descriptor exact JVM descriptor of the display method
     * @param menuGetter exact static menu-getter method name on {@code owner}
     */
    public record Binding(String owner, String method, String descriptor, String menuGetter) {

        /**
         * Validates that all binding components are non-blank.
         *
         * @param owner internal name of the palette class declaring the method
         * @param method exact instance method name that displays the Q-menu
         * @param descriptor exact JVM descriptor of the display method
         * @param menuGetter exact static menu-getter method name on {@code owner}
         */
        public Binding {
            owner = Requirements.text(owner, "owner");
            method = Requirements.text(method, "method");
            descriptor = Requirements.text(descriptor, "descriptor");
            menuGetter = Requirements.text(menuGetter, "menuGetter");
        }
    }

    /**
     * Creates a new {@code ParameterPointContextMenuHostProfile} instance.
     *
     * @param owner the owner
     * @param contextDescriptor the context descriptor
     * @param bindings the bindings
     */
    public ParameterPointContextMenuHostProfile {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(contextDescriptor, "contextDescriptor");
        bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings"));
        if (bindings.size() != BINDING_COUNT) {
            throw new IllegalArgumentException("parameter-point context-menu profile requires two bindings");
        }
    }

    /**
     * Resolves the reviewed profile for a host artifact.
     *
     * @param artifact the located host artifact digest
     * @return the matching profile, or empty for an unreviewed artifact
     */
    public static Optional<ParameterPointContextMenuHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact)
                .flatMap(ParameterPointContextMenuHostProfile::forReviewedVersion);
    }

    /**
     * Resolves the reviewed profile by declared reviewed generation, for a compatibility host that
     * bound its declared version.
     *
     * @param cubismVersion the host-declared reviewed version
     * @return the matching profile, or empty for any unreviewed version
     * @throws IllegalStateException when the table scopes a class other than the owner it names
     */
    public static Optional<ParameterPointContextMenuHostProfile> forReviewedVersion(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        if (!ReviewedHostArtifacts.reviewedCubismVersions().contains(cubismVersion)) {
            return Optional.empty();
        }
        final String owner = TargetClassTable.value(TABLE, cubismVersion, OWNER);
        final List<String> declared = TargetClassTable.classes(TABLE, cubismVersion);
        if (!declared.equals(List.of(owner))) {
            throw new IllegalStateException("parameter-point-context-menu table scopes " + declared + " for version "
                    + cubismVersion + " but names " + owner);
        }
        final String contextDescriptor =
                "L" + owner + TargetClassTable.value(TABLE, cubismVersion, CONTEXT_SUFFIX) + ";";
        final String methodDescriptor =
                "(" + contextDescriptor + TargetClassTable.value(TABLE, cubismVersion, METHOD_DESCRIPTOR_SUFFIX);
        final List<Binding> bindings = List.of(
                new Binding(
                        owner,
                        TargetClassTable.value(TABLE, cubismVersion, PRIMARY_METHOD),
                        methodDescriptor,
                        TargetClassTable.value(TABLE, cubismVersion, PRIMARY_MENU_GETTER)),
                new Binding(
                        owner,
                        TargetClassTable.value(TABLE, cubismVersion, SECONDARY_METHOD),
                        methodDescriptor,
                        TargetClassTable.value(TABLE, cubismVersion, SECONDARY_MENU_GETTER)));
        return Optional.of(new ParameterPointContextMenuHostProfile(owner, contextDescriptor, bindings));
    }
}
