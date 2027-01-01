package dev.turboism.script.gateway;

import dev.turboism.core.event.EventSubscriptionPermissionCatalog;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.permissions.BoundaryNarrowingPolicy;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.SdkBoundaryNarrowable;
import dev.turboism.permissions.SdkPermissionPolicyContract;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Explicit, fail-closed permission enforcement and context-narrowing policy facade for
 * {@link PythonSdkGatewaySession}.
 *
 * <p>Service-gated SDK interfaces are checked directly against {@link ServiceGateInstaller#rows()},
 * non-gate interface policies and narrowed-session discovery rules are loaded from
 * {@link SdkPermissionPolicyContract}, package-prefix domains delegate to
 * {@link GatewayCubismDomainPolicy} / {@link GatewayHostUiDomainPolicy}, and narrowed script
 * sessions fail closed for any unknown service or method.</p>
 */
final class GatewayPermissionPolicy {

    private static final Set<Class<?>> TOP_LEVEL_CORE_SERVICES = Set.of(
            PluginContext.class,
            PluginServiceDirectory.class,
            CubismFacade.class,
            EventBus.class,
            ActionRegistry.class,
            MenuRegistry.class,
            AuthoringTransactionService.class);

    private static final ReflectCaches.PerClassCache<ClassPermissionMetadata> CLASS_METADATA =
            ReflectCaches.perClass(GatewayPermissionPolicy::computeClassMetadata);

    private GatewayPermissionPolicy() {}

    private static ClassPermissionMetadata computeClassMetadata(final Class<?> concreteClass) {
        final List<Class<?>> publicSdkTypes = GatewayPermissionPrimitives.computePublicSdkTypes(concreteClass);
        final String primarySdkTypeName = publicSdkTypes.isEmpty()
                ? Object.class.getName()
                : publicSdkTypes.get(0).getName();

        final List<GatewayPermissionPrimitives.ServiceGateBinding> serviceGates = new ArrayList<>();
        boolean topLevelService = false;
        boolean cubismSdkType = CubismFacade.class.isAssignableFrom(concreteClass);
        boolean cubismEditType = false;
        boolean appearanceModelType = false;
        boolean unprivilegedInfrastructure = PluginContext.class.isAssignableFrom(concreteClass)
                || PluginServiceDirectory.class.isAssignableFrom(concreteClass)
                || Registration.class.isAssignableFrom(concreteClass)
                || DisposableScope.class.isAssignableFrom(concreteClass);
        boolean declaredUnprivilegedValueType = false;
        final Set<String> publicSdkZeroArgTerminals = new LinkedHashSet<>();

        for (final Class<?> sdkType : publicSdkTypes) {
            final GatewayPermissionPrimitives.ServiceGateBinding binding =
                    GatewayPermissionPrimitives.SERVICE_GATE_BINDINGS_BY_API.get(sdkType);
            if (binding != null) {
                serviceGates.add(binding);
            }
            if (!topLevelService && isTopLevelServiceType(sdkType)) {
                topLevelService = true;
            }
            final String name = sdkType.getName();
            if (!cubismSdkType && name.startsWith(GatewayPermissionPrimitives.CUBISM_SDK_PACKAGE_PREFIX)) {
                cubismSdkType = true;
            }
            if (!cubismEditType && name.startsWith(GatewayPermissionPrimitives.CUBISM_EDIT_PACKAGE_PREFIX)) {
                cubismEditType = true;
            }
            if (!appearanceModelType && name.startsWith(GatewayPermissionPrimitives.APPEARANCE_MODEL_PACKAGE_PREFIX)) {
                appearanceModelType = true;
            }
            if (!unprivilegedInfrastructure
                    && GatewayPermissionPrimitives.POLICY_CONTRACT.isUnprivilegedInfrastructureType(sdkType)) {
                unprivilegedInfrastructure = true;
            }
            if (!declaredUnprivilegedValueType
                    && GatewayPermissionPrimitives.POLICY_CONTRACT.isUnprivilegedValueType(sdkType)) {
                declaredUnprivilegedValueType = true;
            }
            publicSdkZeroArgTerminals.addAll(GatewayPermissionPrimitives.collectZeroArgTerminals(sdkType));
        }

        final boolean isRecord = Record.class.isAssignableFrom(concreteClass);
        final boolean isThrowable = Throwable.class.isAssignableFrom(concreteClass);
        final SdkPermissionPolicyContract.ServicePolicy preFacadeGateway =
                GatewayPermissionPrimitives.resolvePreFacadeGatewayPolicy(concreteClass);
        final GatewayPermissionPrimitives.ExplicitDomain preFacadeDomain =
                preFacadeGateway == null && appearanceModelType
                        ? GatewayPermissionPrimitives.ExplicitDomain.APPEARANCE_MODEL
                        : GatewayPermissionPrimitives.ExplicitDomain.NONE;

        final boolean cubismFacadeBeforeExplicitDomain;
        final SdkPermissionPolicyContract.ServicePolicy gatewayPolicy;
        final GatewayPermissionPrimitives.ExplicitDomain explicitDomain;
        if (preFacadeGateway != null || preFacadeDomain != GatewayPermissionPrimitives.ExplicitDomain.NONE) {
            cubismFacadeBeforeExplicitDomain = false;
            gatewayPolicy = preFacadeGateway;
            explicitDomain = preFacadeDomain;
        } else {
            cubismFacadeBeforeExplicitDomain = CubismFacade.class.isAssignableFrom(concreteClass);
            if (!isRecord && !isThrowable && !declaredUnprivilegedValueType && cubismEditType) {
                gatewayPolicy = null;
                explicitDomain = GatewayPermissionPrimitives.ExplicitDomain.CUBISM_EDIT;
            } else {
                gatewayPolicy = GatewayPermissionPrimitives.resolvePostFacadeGatewayPolicy(concreteClass);
                explicitDomain = GatewayPermissionPrimitives.ExplicitDomain.NONE;
            }
        }

        final boolean eventPayload = EventBus.TurboismEvent.class.isAssignableFrom(concreteClass);
        final boolean cubismEventPayload = eventPayload
                && concreteClass.getName().startsWith(GatewayPermissionPrimitives.CUBISM_SDK_PACKAGE_PREFIX);
        final Set<String> eventRequiredPermissions = eventPayload
                ? EventSubscriptionPermissionCatalog.requiredPermissions(
                        concreteClass.asSubclass(EventBus.TurboismEvent.class))
                : Set.of();

        final boolean unprivilegedSdkValueType;
        if (declaredUnprivilegedValueType) {
            unprivilegedSdkValueType = !topLevelService;
        } else if (isRecord || isThrowable) {
            unprivilegedSdkValueType = !publicSdkTypes.isEmpty() && !topLevelService;
        } else if (Enum.class.isAssignableFrom(concreteClass)) {
            final Class<?> enumClass = concreteClass.isEnum() ? concreteClass : concreteClass.getSuperclass();
            unprivilegedSdkValueType = enumClass != null
                    && enumClass.isEnum()
                    && Modifier.isPublic(enumClass.getModifiers())
                    && enumClass.getName().startsWith("dev.turboism.sdk.")
                    && !enumClass.getName().startsWith("dev.turboism.sdk.ui.window.")
                    && !topLevelService;
        } else {
            unprivilegedSdkValueType = false;
        }

        final String implName = concreteClass.getName();
        final boolean cubismImplFallback = implName.contains(".cubism.model") || implName.contains(".adapter.cubism");
        final boolean contextOrDirectory = PluginContext.class.isAssignableFrom(concreteClass)
                || PluginServiceDirectory.class.isAssignableFrom(concreteClass);
        final boolean autoCloseable = AutoCloseable.class.isAssignableFrom(concreteClass);
        final boolean canReceivePropagatedScope = !publicSdkTypes.isEmpty() && !topLevelService;

        return new ClassPermissionMetadata(
                concreteClass,
                publicSdkTypes,
                primarySdkTypeName,
                List.copyOf(serviceGates),
                cubismFacadeBeforeExplicitDomain,
                gatewayPolicy,
                explicitDomain,
                topLevelService,
                canReceivePropagatedScope,
                cubismSdkType,
                cubismEditType,
                appearanceModelType,
                cubismImplFallback,
                unprivilegedInfrastructure,
                contextOrDirectory,
                unprivilegedSdkValueType,
                autoCloseable,
                eventPayload,
                cubismEventPayload,
                eventRequiredPermissions,
                Set.copyOf(publicSdkZeroArgTerminals));
    }

    static HandleCapabilityScope eventSubscriberCapabilityScope() {
        return GatewayHostUiDomainPolicy.SCOPE_EVENT_SUBSCRIBE;
    }

    static ClassPermissionMetadata metadataFor(final Class<?> concreteClass) {
        return CLASS_METADATA.get(concreteClass);
    }

    static String primarySdkTypeName(final Class<?> concreteClass) {
        return concreteClass == null
                ? Object.class.getName()
                : CLASS_METADATA.get(concreteClass).primarySdkTypeName();
    }

    record StaticHandleArgument(Object target, HandleCapabilityScope scope) {}

    static HandleCapabilityScope checkStaticCallPermissions(
            final String ownerBinaryName,
            final String memberName,
            final int argCount,
            final boolean staticCall,
            final List<StaticHandleArgument> handleArgs,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        final String owner = ownerBinaryName == null ? "" : ownerBinaryName;
        final String member = memberName == null ? "" : memberName;
        final GatewayPermissionPrimitives.StaticPermissionEntry entry =
                GatewayPermissionPrimitives.STATIC_PERMISSION_MANIFEST.lookup(owner, member, argCount);
        HandleCapabilityScope resultScope = null;
        if (entry != null) {
            if (entry.denyInNarrowed() && narrowed) {
                final String callKind = staticCall ? "static method" : "constructor";
                throw new CubismPermissionException(
                        "Narrowed script session denied " + callKind + " " + owner + "#" + member);
            }
            for (final String permissionId : entry.requiredAllPermissions()) {
                requirePermission(grantedPermissionIds, permissionId);
            }
            if (!entry.requiredAnyPermissions().isEmpty()) {
                boolean matchedAny = false;
                for (final String permissionId : entry.requiredAnyPermissions()) {
                    if (grantedPermissionIds.contains(permissionId)) {
                        matchedAny = true;
                        break;
                    }
                }
                if (!matchedAny) {
                    throw new CubismPermissionException("Script or plugin did not declare required permission: "
                            + entry.requiredAnyPermissions().iterator().next());
                }
            }
            resultScope = entry.toScope();
        }
        if (handleArgs != null && !handleArgs.isEmpty()) {
            for (final StaticHandleArgument arg : handleArgs) {
                if (arg == null || arg.target() == null) {
                    continue;
                }
                final Object target = arg.target();
                final HandleCapabilityScope argScope = arg.scope();
                final ClassPermissionMetadata metadata = CLASS_METADATA.get(target.getClass());
                if (argScope != null && !argScope.isSatisfiedBy(grantedPermissionIds)) {
                    throw new CubismPermissionException(
                            "Narrowed script session lacks capability scope for argument handle "
                                    + metadata.primarySdkTypeName()
                                    + " passed to "
                                    + owner
                                    + "#"
                                    + member);
                }
                if (!metadata.unprivilegedSdkValueType()
                        && argScope != null
                        && argScope.readOnly()
                        && entry != null
                        && !entry.readOnly()) {
                    final String callKind = staticCall ? "static method" : "constructor";
                    throw new CubismPermissionException(
                            "Read-only capability scope denied non-read-only " + callKind + " " + owner + "#" + member);
                }
                final boolean privileged = isPrivilegedStaticArgument(metadata, argScope);
                if (privileged) {
                    if (entry == null && narrowed) {
                        final String callKind = staticCall ? "static method" : "constructor";
                        throw new CubismPermissionException("Narrowed script session denied unregistered "
                                + callKind
                                + " "
                                + owner
                                + "#"
                                + member
                                + " with privileged handle argument "
                                + metadata.primarySdkTypeName());
                    }
                    if ((metadata.cubismSdkType() || metadata.cubismImplFallback())
                            && !GatewayPermissionPrimitives.hasAnyCubismReadPermission(grantedPermissionIds)) {
                        throw new CubismPermissionException(
                                "Missing required permission: " + PermissionIds.TURBOISM_CUBISM_MODEL_READ);
                    }
                    resultScope = HandleCapabilityScope.merge(resultScope, argScope);
                }
            }
        }
        return resultScope;
    }

    private static boolean isPrivilegedStaticArgument(
            final ClassPermissionMetadata metadata, final HandleCapabilityScope argScope) {
        if (metadata.unprivilegedSdkValueType()) {
            return false;
        }
        if (metadata.contextOrDirectory()
                || !metadata.serviceGates().isEmpty()
                || metadata.gatewayPolicy() != null
                || metadata.explicitDomain() != GatewayPermissionPrimitives.ExplicitDomain.NONE
                || metadata.cubismSdkType()
                || metadata.cubismImplFallback()
                || metadata.topLevelService()) {
            return true;
        }
        if (argScope != null
                && (!argScope.requiredAllPermissions().isEmpty()
                        || !argScope.requiredAnyPermissions().isEmpty())) {
            return true;
        }
        return !metadata.unprivilegedInfrastructure() && !metadata.eventPayload();
    }

    static HandleCapabilityScope checkReceiverPermissions(
            final Object receiver,
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        return checkReceiverPermissions(receiver, null, memberName, argCount, readOnly, grantedPermissionIds, narrowed);
    }

    static HandleCapabilityScope checkReceiverPermissions(
            final Object receiver,
            final HandleCapabilityScope capabilityScope,
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        if (receiver == null) {
            return null;
        }
        if (GatewayPermissionPrimitives.AVAILABLE_PROBE_METHOD.equals(memberName) && argCount == 0) {
            return null;
        }
        final ClassPermissionMetadata metadata = CLASS_METADATA.get(receiver.getClass());

        // 1. ServiceGateInstaller-managed interfaces: enforce canonical row metadata.
        final List<GatewayPermissionPrimitives.ServiceGateBinding> serviceGates = metadata.serviceGates();
        if (!serviceGates.isEmpty()) {
            if (serviceGates.size() == 1) {
                return enforceServiceGateBinding(
                        serviceGates.get(0), memberName, argCount, grantedPermissionIds, narrowed);
            }
            HandleCapabilityScope serviceGateScope = null;
            for (int i = 0, n = serviceGates.size(); i < n; i++) {
                serviceGateScope = HandleCapabilityScope.merge(
                        serviceGateScope,
                        enforceServiceGateBinding(
                                serviceGates.get(i), memberName, argCount, grantedPermissionIds, narrowed));
            }
            return serviceGateScope;
        }

        // 2. CubismFacade special zero-arg accessors + declarative JSON gateway policies + package-prefix domains.
        if (metadata.cubismFacadeBeforeExplicitDomain() && argCount == 0) {
            if ("edit".equals(memberName)) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
                return GatewayCubismDomainPolicy.SCOPE_CUBISM_EDIT;
            }
            if ("externalAppLink".equals(memberName)) {
                requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_NETWORK);
                return GatewayCubismDomainPolicy.SCOPE_NETWORK_READ;
            }
            if ("deformBrush".equals(memberName)) {
                GatewayPermissionPrimitives.requireAnyPermission(
                        grantedPermissionIds,
                        PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                        PermissionIds.TURBOISM_CUBISM_EDIT);
                return GatewayCubismDomainPolicy.SCOPE_DEFORM_BRUSH_ACCESS;
            }
            if ("tempSnapshots".equals(memberName)) {
                GatewayPermissionPrimitives.requireAnyPermission(
                        grantedPermissionIds,
                        PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                        PermissionIds.TURBOISM_CUBISM_EDIT);
                return GatewayCubismDomainPolicy.SCOPE_TEMP_SNAPSHOT_ACCESS;
            }
        }
        if (metadata.gatewayPolicy() != null) {
            return GatewayPermissionPrimitives.enforceGatewayServicePolicy(
                    metadata.gatewayPolicy(),
                    metadata,
                    capabilityScope,
                    memberName,
                    argCount,
                    grantedPermissionIds,
                    narrowed);
        }
        if (metadata.explicitDomain() != GatewayPermissionPrimitives.ExplicitDomain.NONE) {
            if (GatewayCubismDomainPolicy.isCubismExplicitDomain(metadata.explicitDomain())) {
                return GatewayCubismDomainPolicy.enforceCubismExplicitDomain(
                        metadata, memberName, argCount, grantedPermissionIds);
            }
            return GatewayHostUiDomainPolicy.enforceHostUiExplicitDomain(metadata, memberName, grantedPermissionIds);
        }

        // 2b. Event payloads already authorized and delivered via EventBus/hook delivery.
        if (metadata.eventPayload()) {
            return GatewayHostUiDomainPolicy.enforceEventPayload(metadata, memberName, grantedPermissionIds);
        }

        // 2c. Pure SDK value types (records and non-service enums).
        if (metadata.unprivilegedSdkValueType()) {
            return HandleCapabilityScope.unprivilegedReadOnly();
        }

        // 3. Remaining Cubism SDK objects (CubismFacade, CubismModel, CubismParameter, etc.).
        final boolean scopedNonCubismHandle =
                !metadata.cubismSdkType() && capabilityScope != null && metadata.canReceivePropagatedScope();
        if (metadata.cubismSdkType() || (!scopedNonCubismHandle && metadata.cubismImplFallback())) {
            if (argCount == 0
                    && GatewayPermissionPrimitives.isZeroArgTerminal(
                            metadata.publicSdkZeroArgTerminals(), memberName)) {
                return null;
            }
            return GatewayCubismDomainPolicy.enforceCubismDomain(memberName, argCount, readOnly, grantedPermissionIds);
        }

        // 4. Unprivileged core context infrastructure, pure value objects, callback tokens & zero-arg terminal verbs.
        if (metadata.unprivilegedInfrastructure()) {
            return metadata.contextOrDirectory() ? null : HandleCapabilityScope.unprivileged();
        }
        if (argCount == 0
                && GatewayPermissionPrimitives.isTerminalVerb(memberName)
                && (metadata.autoCloseable()
                        || metadata.publicSdkZeroArgTerminals().contains(memberName))) {
            return null;
        }

        // 4b. Propagated capability scope for non-top-level SDK handles returned by authorized parent calls.
        if (capabilityScope != null && metadata.canReceivePropagatedScope()) {
            enforcePropagatedScope(metadata, memberName, argCount, readOnly, capabilityScope, grantedPermissionIds);
            return capabilityScope;
        }

        // 5. Fail closed on narrowed sessions for any unknown service or receiver.
        if (narrowed) {
            throw new CubismPermissionException("Narrowed script session denied access to unmapped SDK service "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
        return null;
    }

    private static HandleCapabilityScope enforceServiceGateBinding(
            final GatewayPermissionPrimitives.ServiceGateBinding binding,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds,
            final boolean narrowed) {
        final GatewayPermissionPrimitives.PermissionDecision decision =
                memberName == null ? null : binding.decisions().get(memberName);
        if (decision != null) {
            return decision.enforce(grantedPermissionIds, narrowed);
        }
        if (argCount == 0 && GatewayPermissionPrimitives.isZeroArgTerminal(binding.zeroArgTerminals(), memberName)) {
            return null;
        }
        throw new CubismPermissionException("Service method "
                + binding.api().getName()
                + "#"
                + memberName
                + " is not permitted by ServiceGateInstaller");
    }

    private static void enforcePropagatedScope(
            final ClassPermissionMetadata metadata,
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final HandleCapabilityScope capabilityScope,
            final Set<String> grantedPermissionIds) {
        if (!capabilityScope.isSatisfiedBy(grantedPermissionIds)) {
            throw new CubismPermissionException("Narrowed script session lacks propagated capability scope for "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
        if (capabilityScope.readOnly()
                && !GatewayPermissionPrimitives.isReadQueryMethod(memberName)
                && !readOnly
                && !GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)
                && !(argCount == 0
                        && GatewayPermissionPrimitives.isTerminalVerb(memberName)
                        && (metadata.autoCloseable()
                                || metadata.publicSdkZeroArgTerminals().contains(memberName)))) {
            throw new CubismPermissionException("Read-only capability scope denied write method "
                    + metadata.primarySdkTypeName()
                    + "#"
                    + memberName);
        }
    }

    static boolean isTopLevelService(final Object receiver, final List<Class<?>> publicSdkTypes) {
        if (receiver == null) {
            return false;
        }
        final ClassPermissionMetadata metadata = CLASS_METADATA.get(receiver.getClass());
        if (publicSdkTypes == metadata.publicSdkTypes()) {
            return metadata.topLevelService();
        }
        for (final Class<?> sdkType : publicSdkTypes) {
            if (isTopLevelServiceType(sdkType)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTopLevelServiceType(final Class<?> sdkType) {
        final SdkPermissionPolicyContract.ServicePolicy policy =
                GatewayPermissionPrimitives.POLICY_CONTRACT.servicePolicy(sdkType);
        if (policy != null) {
            return policy.topLevelService();
        }
        return PluginService.forType(sdkType).isPresent() || TOP_LEVEL_CORE_SERVICES.contains(sdkType);
    }

    static void requirePermission(final Set<String> grantedPermissionIds, final String permissionId) {
        GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, permissionId);
    }

    static void checkOwProjectSaveAsUserFileHandle(final Set<String> grantedPermissionIds) {
        requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_FILE_WRITE);
    }

    static PluginContext narrowContext(final PluginContext delegate, final Set<String> scriptPermissions) {
        Objects.requireNonNull(delegate, "delegate");
        Objects.requireNonNull(scriptPermissions, "scriptPermissions");
        final List<PluginPermission> filteredPermissions = delegate.permissions().stream()
                .filter(p -> scriptPermissions.contains(p.id()))
                .toList();
        final Set<String> effectivePermissionIds =
                filteredPermissions.stream().map(PluginPermission::id).collect(Collectors.toUnmodifiableSet());
        final PermissionChecker narrowedChecker = checkerForPermissionIds(effectivePermissionIds);
        final AtomicReference<GatewayNarrowedEventBus> narrowedEventBusRef = new AtomicReference<>();
        final AtomicReference<GatewayCubismDomainPolicy.NarrowedCubismFacadeEntry> narrowedCubismRef =
                new AtomicReference<>();
        final BoundaryNarrowingPolicy narrowingPolicy = new BoundaryNarrowingPolicy(
                filteredPermissions,
                serviceType -> isServicePermittedInNarrowedSession(serviceType, scriptPermissions),
                narrowedChecker,
                GatewayHostUiDomainPolicy.NARROWED_SERVICE_GATE_TABLES,
                methodName -> unavailableContextAccessor(methodName, scriptPermissions),
                delegateEventBus -> {
                    final GatewayNarrowedEventBus cached = narrowedEventBusRef.get();
                    if (cached != null && cached.delegate == delegateEventBus) {
                        return cached;
                    }
                    final GatewayNarrowedEventBus wrapped =
                            new GatewayNarrowedEventBus(delegateEventBus, narrowedChecker);
                    if (narrowedEventBusRef.compareAndSet(cached, wrapped)) {
                        return wrapped;
                    }
                    final GatewayNarrowedEventBus winner = narrowedEventBusRef.get();
                    return winner != null && winner.delegate == delegateEventBus ? winner : wrapped;
                },
                delegateCubism -> GatewayCubismDomainPolicy.narrowCubismFacadeCached(
                        delegateCubism, filteredPermissions, effectivePermissionIds, narrowedCubismRef));
        if (delegate instanceof SdkBoundaryNarrowable narrowable) {
            return narrowable.narrow(narrowingPolicy);
        }
        if (Proxy.isProxyClass(delegate.getClass())
                && Proxy.getInvocationHandler(delegate) instanceof SdkBoundaryNarrowable narrowable) {
            return narrowable.narrow(narrowingPolicy);
        }
        return GatewayHostUiDomainPolicy.narrowStandaloneContext(delegate, narrowingPolicy);
    }

    private static Object unavailableContextAccessor(final String methodName, final Set<String> scriptPermissions) {
        final Object cubism = GatewayCubismDomainPolicy.unavailableCubismContextAccessor(methodName, scriptPermissions);
        return cubism != null
                ? cubism
                : GatewayHostUiDomainPolicy.unavailableHostUiContextAccessor(methodName, scriptPermissions);
    }

    static boolean isServicePermittedInNarrowedSession(final Class<?> serviceType, final Set<String> granted) {
        final Boolean permitted =
                GatewayPermissionPrimitives.POLICY_CONTRACT.isServicePermittedInNarrowedSession(serviceType, granted);
        return Boolean.TRUE.equals(permitted);
    }

    static PermissionChecker checkerForPermissionIds(final Set<String> grantedPermissionIds) {
        final Set<String> granted = Set.copyOf(Objects.requireNonNull(grantedPermissionIds, "grantedPermissionIds"));
        return (permissionId, operation) -> {
            if (granted.contains(permissionId)) {
                return;
            }
            throw new CubismPermissionException("Missing required permission " + permissionId + " for " + operation);
        };
    }

    static void checkEventSubscriptionPermissions(
            final Class<? extends EventBus.TurboismEvent> eventType, final PermissionChecker permissionChecker) {
        Objects.requireNonNull(permissionChecker, "permissionChecker");
        permissionChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
        EventSubscriptionPermissionCatalog.check(eventType, permissionChecker);
    }

    static EventBus ensureNarrowedEventBus(final EventBus delegate, final PermissionChecker narrowedChecker) {
        Objects.requireNonNull(delegate, "delegate");
        Objects.requireNonNull(narrowedChecker, "narrowedChecker");
        if (delegate instanceof GatewayNarrowedEventBus) {
            return delegate;
        }
        return narrowEventBus(delegate, narrowedChecker);
    }

    static EventBus narrowEventBus(final EventBus delegate, final PermissionChecker narrowedChecker) {
        return new GatewayNarrowedEventBus(delegate, narrowedChecker);
    }

    static EventBus unwrapNarrowedEventBus(final EventBus bus) {
        return bus instanceof GatewayNarrowedEventBus narrowedBus ? narrowedBus.delegate : bus;
    }

    static PermissionChecker narrowedEventBusChecker(final EventBus bus) {
        return bus instanceof GatewayNarrowedEventBus narrowedBus ? narrowedBus.narrowedChecker : null;
    }

    static <T extends EventBus.TurboismEvent> Consumer<T> filterListener(
            final Consumer<T> listener, final PermissionChecker checker) {
        final Consumer<T> callback = Objects.requireNonNull(listener, "listener");
        final PermissionChecker effectiveChecker = Objects.requireNonNull(checker, "checker");
        return event -> {
            if (event != null
                    && EventSubscriptionPermissionCatalog.isPermitted(
                            event.getClass().asSubclass(EventBus.TurboismEvent.class), effectiveChecker)) {
                callback.accept(event);
            }
        };
    }

    static EventBus mapNarrowedEventBusDelegate(
            final EventBus bus, final java.util.function.UnaryOperator<EventBus> transform) {
        Objects.requireNonNull(transform, "transform");
        if (bus instanceof GatewayNarrowedEventBus narrowedBus) {
            final EventBus updated = Objects.requireNonNull(transform.apply(narrowedBus.delegate), "transform result");
            return updated == narrowedBus.delegate
                    ? narrowedBus
                    : new GatewayNarrowedEventBus(updated, narrowedBus.narrowedChecker);
        }
        return null;
    }

    static List<Class<?>> collectPublicSdkTypes(final Class<?> concreteClass) {
        return concreteClass == null
                ? List.of()
                : CLASS_METADATA.get(concreteClass).publicSdkTypes();
    }

    record ClassPermissionMetadata(
            Class<?> concreteClass,
            List<Class<?>> publicSdkTypes,
            String primarySdkTypeName,
            List<GatewayPermissionPrimitives.ServiceGateBinding> serviceGates,
            boolean cubismFacadeBeforeExplicitDomain,
            SdkPermissionPolicyContract.ServicePolicy gatewayPolicy,
            GatewayPermissionPrimitives.ExplicitDomain explicitDomain,
            boolean topLevelService,
            boolean canReceivePropagatedScope,
            boolean cubismSdkType,
            boolean cubismEditType,
            boolean appearanceModelType,
            boolean cubismImplFallback,
            boolean unprivilegedInfrastructure,
            boolean contextOrDirectory,
            boolean unprivilegedSdkValueType,
            boolean autoCloseable,
            boolean eventPayload,
            boolean cubismEventPayload,
            Set<String> eventRequiredPermissions,
            Set<String> publicSdkZeroArgTerminals) {}
}
