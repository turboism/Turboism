package dev.turboism.sdk.plugin;

import java.util.List;
import java.util.Optional;

/**
 * Public contract of a plugin descriptor read from
 * {@code META-INF/turboism/plugin.json}.
 */
public interface PluginDescriptor {

    /**
     * Returns the plugin's stable identifier.
     *
     * @return the ID
     */
    String id();

    /**
     * Returns the plugin's display name.
     *
     * @return the name
     */
    String name();

    /**
     * Returns the plugin's declared version string.
     *
     * @return the version
     */
    String version();

    /**
     * Returns the plugin's declared description.
     *
     * @return the description
     */
    String description();

    /**
     * Ordered plugin entrypoint classes.
     *
     * @return the entrypoints
     */
    List<String> entrypoints();

    /**
     * Returns the Turboism API version range the plugin was built against.
     *
     * @return the turboism API
     */
    String turboismApi();

    /**
     * Returns the declared authors in declaration order.
     *
     * @return the authors
     */
    List<Author> authors();

    /**
     * Returns the declared license identifier or text.
     *
     * @return the license
     */
    String license();

    /**
     * Returns the declared project website, when present.
     *
     * @return an optional website
     */
    Optional<String> website();

    /**
     * Plugin-owned resource roots, relative to the JAR root.
     *
     * @return the resources
     */
    List<String> resources();

    /**
     * Returns the plugin's declared localization catalog layout.
     *
     * @return the i 18 n
     */
    I18n i18n();

    /**
     * Returns the plugin's declared dependencies in declaration order.
     *
     * @return the dependencies
     */
    List<DependencyRef> dependencies();

    /**
     * Returns the permissions the plugin declares it needs.
     *
     * @return the permissions
     */
    List<PermissionRef> permissions();

    /**
     * Returns the runtime capabilities the plugin declares it uses.
     *
     * @return the capabilities
     */
    List<String> capabilities();

    /**
     * Returns the host environment the plugin declares it requires.
     *
     * @return the environment
     */
    Environment environment();

    /**
     * Declared primary classification category, or empty for descriptors
     * without one (schema v2 and legacy descriptors).
     *
     * <p>Descriptive metadata only: it grants no permission, capability, or
     * execution-policy effect. Values are canonical lowercase kebab-case IDs;
     * display localization is owned by consumers.</p>
     *
     * @return the declared category token when the descriptor provides one
     */
    default Optional<String> category() {
        return Optional.empty();
    }

    /**
     * Declared canonical classification tags in declaration order.
     *
     * <p>Descriptive metadata only: it grants no permission, capability, or
     * execution-policy effect. The returned list is immutable; descriptors
     * without tags (schema v2 and legacy descriptors) expose an empty list.</p>
     *
     * @return immutable declared tags, never {@code null}
     */
    default List<String> tags() {
        return List.of();
    }

    /**
     * Public event contracts this plugin provides to declared dependents.
     *
     * <p>The provider plugin id is implicit in this descriptor. Event ids are
     * stable within that provider and contract versions govern payload ABI.</p>
     *
     * @return immutable exports in declaration order
     */
    default List<EventExport> eventExports() {
        return List.of();
    }

    /**
     * Public event contracts this plugin consumes from declared dependencies.
     *
     * @return immutable imports in declaration order
     */
    default List<EventImport> eventImports() {
        return List.of();
    }

    /**
     * Independently published public event contract artifacts embedded in this plugin
     * archive. Each entry names a class-only JAR stored under
     * {@code META-INF/turboism/contracts/} together with its identity, version and the
     * SHA-256 of the artifact bytes. Provider and consumer plugins embed the exact same
     * published artifact bytes so the runtime can bind one shared class identity for the
     * contract across all of them.
     *
     * @return immutable contract artifact declarations in declaration order
     */
    default List<EventContract> eventContracts() {
        return List.of();
    }

    /**
     * Whether the plugin declares safe runtime hot reload, install and update capability.
     *
     * <p>The declaration is a claim, not a verification: consumers must still check the
     * archive structure (for example that it contributes no {@code META-INF/turboism/hooks}
     * entries) before replacing a loaded plugin. Descriptors without the field (schema v2
     * and legacy descriptors) are not hot-reload safe.</p>
     *
     * @return {@code true} when the descriptor declares hot reload capability
     */
    default boolean hotReload() {
        return false;
    }

    /** One public event contract this plugin provides. */
    interface EventExport {
        /**
         * Returns the event's stable identifier within the providing plugin.
         *
         * @return the ID
         */
        String id();

        /**
         * Returns the declared contract version governing the payload ABI.
         *
         * @return the contract version
         */
        String contractVersion();

        /**
         * Returns the event payload's fully qualified type name.
         *
         * @return the event type
         */
        String eventType();
    }

    /** One public event contract this plugin consumes. */
    interface EventImport {
        /**
         * Returns the providing plugin's identifier.
         *
         * @return the provider ID
         */
        String providerId();

        /**
         * Returns the event identifier declared by the provider.
         *
         * @return the event ID
         */
        String eventId();

        /**
         * Returns the contract version this plugin was built against.
         *
         * @return the contract version
         */
        String contractVersion();

        /**
         * Returns the expected event payload type name.
         *
         * @return the event type
         */
        String eventType();

        /**
         * Returns whether an unsatisfied import fails route admission instead of being skipped.
         *
         * @return {@code true} if the operation succeeded, otherwise {@code false}
         */
        boolean required();
    }

    /**
     * A published public event contract artifact embedded in the plugin JAR. The artifact
     * is a class-only JAR under {@code META-INF/turboism/contracts/} carrying the event
     * records and their closed payload API types; the declared {@code sha256} pins the exact
     * published bytes.
     */
    interface EventContract {
        /**
         * Returns the public event contract identifier used by event imports and exports.
         *
         * @return the ID
         */
        String id();

        /**
         * Returns the published contract version checked against consumer version ranges.
         *
         * @return the version
         */
        String version();

        /**
         * JAR entry path of the artifact, under {@code META-INF/turboism/contracts/}.
         *
         * @return the artifact
         */
        String artifact();

        /**
         * SHA-256 of the embedded artifact bytes, lowercase hexadecimal.
         *
         * @return the sha 256
         */
        String sha256();
    }

    /** One declared plugin author. */
    interface Author {
        /**
         * Returns the author's display name.
         *
         * @return the name
         */
        String name();

        /**
         * Returns the author's contact email, when declared.
         *
         * @return an optional email
         */
        Optional<String> email();
    }

    /** Declared localization catalog layout. */
    interface I18n {
        /**
         * Resource base without locale suffix or extension.
         *
         * @return the base name
         */
        String baseName();

        /**
         * Declared catalogs such as base, en, ja, or zh_Hans.
         *
         * @return the locales
         */
        List<String> locales();
    }

    /** One declared plugin dependency. */
    interface DependencyRef {
        /**
         * Returns the dependency's plugin identifier.
         *
         * @return the ID
         */
        String id();

        /**
         * {@code required} gates this plugin on the target being present, version-compatible, and
         * successfully loaded; {@code optional} never disables this plugin and only applies when
         * the target is present, resolvable, and version-compatible.
         *
         * @return the type
         */
        String type();

        /**
         * Version range the target must satisfy. Enforced for {@code required} dependencies; for
         * {@code optional} ones it decides whether the reference applies at all.
         *
         * @return the version
         */
        String version();

        /**
         * This plugin's load position relative to the dependency target: {@code before} loads this
         * plugin first, {@code after} loads the target first, {@code none} declares no constraint.
         * Only explicit values create ordering edges — a required {@code none} dependency may load
         * after its dependents, so plugins needing a target's services at init must declare
         * {@code after}.
         *
         * @return the ordering
         */
        String ordering();

        /**
         * Returns the declared justification for the dependency, when present.
         *
         * @return an optional reason
         */
        Optional<String> reason();
    }

    /** One permission the plugin declares it needs. */
    interface PermissionRef {
        /**
         * Returns the permission identifier.
         *
         * @return the ID
         */
        String id();

        /**
         * Returns the scope the permission is requested for.
         *
         * @return the scope
         */
        String scope();

        /**
         * Returns the declared justification for the permission, when present.
         *
         * @return an optional reason
         */
        Optional<String> reason();
    }

    /** Declared host environment requirements. */
    interface Environment {
        /**
         * Returns whether the plugin requires a Cubism host to run.
         *
         * @return {@code true} if the operation succeeded, otherwise {@code false}
         */
        boolean requiresCubism();

        /**
         * Returns the declared UI mode the plugin uses.
         *
         * @return the UI
         */
        String ui();
    }
}
