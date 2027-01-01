package dev.turboism.core.event;

import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.SdkPermissionPolicyContract;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Domain permissions required by event subscription types. */
public final class EventSubscriptionPermissionCatalog {

    private static final String SUBSCRIBE_OP_PREFIX = "event.subscribe.";
    private static final String DELIVER_OP_PREFIX = "event.deliver.";

    /**
     * Caches per-event-class required permissions and prebuilt operation names using
     * {@link ClassValue} so hot-reloaded plugin event classes remain collectible.
     */
    private static final ReflectCaches.PerClassCache<CachedEventPermissions> CACHE = ReflectCaches.perClass(type -> {
        // Cache is only queried with Class<? extends TurboismEvent> keys.
        @SuppressWarnings("unchecked")
        final Set<String> permissions = computeRequiredPermissions((Class<? extends EventBus.TurboismEvent>) type);
        final String[] array = permissions.toArray(String[]::new);
        return new CachedEventPermissions(
                permissions, array, SUBSCRIBE_OP_PREFIX + type.getName(), DELIVER_OP_PREFIX + type.getName());
    });

    private EventSubscriptionPermissionCatalog() {}

    /**
     * Checks every permission required to subscribe to the requested event type.
     *
     * @param subscriptionType the subscription type
     * @param permissionChecker the permission checker
     */
    public static void check(
            final Class<? extends EventBus.TurboismEvent> subscriptionType, final PermissionChecker permissionChecker) {
        final Class<? extends EventBus.TurboismEvent> type =
                Objects.requireNonNull(subscriptionType, "subscriptionType");
        final PermissionChecker checker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        final CachedEventPermissions cached = CACHE.get(type);
        for (final String permission : cached.permissionArray) {
            checker.check(permission, cached.subscribeOperation);
        }
    }

    /**
     * Non-throwing per-delivery permission probe: evaluates the permissions the
     * <em>concrete</em> event type requires against the owner's checker. A broad
     * (root/supertype) subscription is therefore authorized per delivered event,
     * not per subscription type — it receives exactly the subset its owner is
     * allowed to observe.
     *
     * @return true when every required domain permission is granted
     * @param concreteType the concrete type
     * @param permissionChecker the permission checker
     */
    public static boolean isPermitted(
            final Class<? extends EventBus.TurboismEvent> concreteType, final PermissionChecker permissionChecker) {
        final PermissionChecker checker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        final CachedEventPermissions cached = CACHE.get(Objects.requireNonNull(concreteType, "concreteType"));
        final String[] permissions = cached.permissionArray;
        if (permissions.length == 0) {
            return true;
        }
        final String operation = cached.deliverOperation;
        for (final String permission : permissions) {
            try {
                checker.check(permission, operation);
            } catch (dev.turboism.sdk.permission.CubismPermissionException denied) {
                return false;
            }
        }
        return true;
    }

    /**
     * Validates that a descriptor declares permissions required by its subscribers.
     *
     * @param descriptor the descriptor
     * @param subscribers the subscribers
     */
    public static void requireDeclared(
            final PluginDescriptor descriptor, final List<EventSubscriberDescriptor> subscribers) {
        final PluginDescriptor plugin = Objects.requireNonNull(descriptor, "descriptor");
        final Set<String> declared = plugin.permissions().stream()
                .map(PluginDescriptor.PermissionRef::id)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        for (EventSubscriberDescriptor subscriber : Objects.requireNonNull(subscribers, "subscribers")) {
            for (String permission : CACHE.get(subscriber.eventType()).permissionArray) {
                if (!declared.contains(permission)) {
                    throw new IllegalArgumentException("@SubscribeEvent for "
                            + subscriber.eventType().getName() + " requires " + permission + ": " + plugin.id());
                }
            }
        }
    }

    /**
     * Returns the immutable set of domain or intercept permission IDs required for the given
     * event type. Root supertypes return an empty set because authorization is evaluated per
     * concrete event type at delivery time.
     *
     * @param subscriptionType event class or supertype
     * @return immutable set of required permission IDs
     */
    public static Set<String> requiredPermissions(final Class<? extends EventBus.TurboismEvent> subscriptionType) {
        return CACHE.get(Objects.requireNonNull(subscriptionType, "subscriptionType")).permissions;
    }

    private record CachedEventPermissions(
            Set<String> permissions, String[] permissionArray, String subscribeOperation, String deliverOperation) {}

    private static Set<String> computeRequiredPermissions(
            final Class<? extends EventBus.TurboismEvent> subscriptionType) {
        final SdkPermissionPolicyContract.EventPolicy policy =
                SdkPermissionPolicyContract.loadDefault().eventPolicy();
        if (policy.rootSupertypes().contains(subscriptionType)) {
            return Set.of();
        }
        final Set<String> exact = policy.exactRules().get(subscriptionType);
        if (exact != null) {
            return exact;
        }
        final Set<String> permissions = new LinkedHashSet<>();
        for (final SdkPermissionPolicyContract.EventRule rule : policy.assignableRules()) {
            if (subscriptionType.isAssignableFrom(rule.eventType())) {
                permissions.addAll(rule.permissions());
            }
        }
        for (final SdkPermissionPolicyContract.EventRule rule : policy.coversRules()) {
            if (covers(subscriptionType, rule.eventType())) {
                permissions.addAll(rule.permissions());
            }
        }
        return Set.copyOf(permissions);
    }

    /**
     * Reports whether a subscription on {@code subscriptionType} observes {@code familyOrState}.
     *
     * <p>Two inheritance cases count: the subscription type is a supertype of {@code familyOrState}
     * (covering root/family subscriptions and exact matches), or {@code familyOrState} is a
     * supertype of {@code subscriptionType} (covering member-state subscriptions against a sealed
     * family root).</p>
     */
    private static boolean covers(
            final Class<? extends EventBus.TurboismEvent> subscriptionType,
            final Class<? extends EventBus.TurboismEvent> familyOrState) {
        return subscriptionType.isAssignableFrom(familyOrState) || familyOrState.isAssignableFrom(subscriptionType);
    }
}
