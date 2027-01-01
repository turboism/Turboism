package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.CubismFacadeNarrowable;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.ui.UserFileHandle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Cubism model fallback enforcement, {@code dev.turboism.sdk.cubism.edit.*} package-prefix
 * domain enforcement, and {@link CubismFacade} narrowing for {@link GatewayPermissionPolicy}.
 */
final class GatewayCubismDomainPolicy {

    static final HandleCapabilityScope SCOPE_CUBISM_MODEL_WRITE =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
    static final HandleCapabilityScope SCOPE_CUBISM_ANY_READ =
            HandleCapabilityScope.readOnlyAny(GatewayPermissionPrimitives.CUBISM_ANY_READ_PERMISSIONS);
    static final HandleCapabilityScope SCOPE_CUBISM_EDIT =
            HandleCapabilityScope.full(PermissionIds.TURBOISM_CUBISM_EDIT);
    static final HandleCapabilityScope SCOPE_DEFORM_BRUSH_ACCESS = HandleCapabilityScope.full(
            Set.of(), Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_EDIT));
    static final HandleCapabilityScope SCOPE_TEMP_SNAPSHOT_ACCESS = HandleCapabilityScope.full(
            Set.of(), Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_EDIT));
    static final HandleCapabilityScope SCOPE_NETWORK_READ =
            HandleCapabilityScope.readOnly(PermissionIds.TURBOISM_NETWORK);

    private GatewayCubismDomainPolicy() {}

    static HandleCapabilityScope enforceCubismExplicitDomain(
            final GatewayPermissionPolicy.ClassPermissionMetadata metadata,
            final String memberName,
            final int argCount,
            final Set<String> grantedPermissionIds) {
        if (metadata.explicitDomain() == GatewayPermissionPrimitives.ExplicitDomain.CUBISM_EDIT) {
            if (argCount == 0
                    && GatewayPermissionPrimitives.isZeroArgTerminal(
                            metadata.publicSdkZeroArgTerminals(), memberName)) {
                return null;
            }
            GatewayPermissionPrimitives.requirePermission(grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_EDIT);
            return SCOPE_CUBISM_EDIT;
        }
        throw new IllegalStateException("Unexpected Cubism domain: " + metadata.explicitDomain());
    }

    static boolean isCubismExplicitDomain(final GatewayPermissionPrimitives.ExplicitDomain domain) {
        return domain == GatewayPermissionPrimitives.ExplicitDomain.CUBISM_EDIT;
    }

    static HandleCapabilityScope enforceCubismDomain(
            final String memberName,
            final int argCount,
            final boolean readOnly,
            final Set<String> grantedPermissionIds) {
        if (!GatewayPermissionPrimitives.hasAnyCubismReadPermission(grantedPermissionIds)) {
            throw new CubismPermissionException(
                    "Missing required permission: " + PermissionIds.TURBOISM_CUBISM_MODEL_READ);
        }
        if (!readOnly && !GatewayPermissionPrimitives.isObjectReadMethod(memberName, argCount)) {
            GatewayPermissionPrimitives.requirePermission(
                    grantedPermissionIds, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE);
            return SCOPE_CUBISM_MODEL_WRITE;
        }
        return SCOPE_CUBISM_ANY_READ;
    }

    static Object unavailableCubismContextAccessor(final String methodName, final Set<String> scriptPermissions) {
        return switch (methodName) {
            case "selectionQuery" ->
                GatewayPermissionPolicy.isServicePermittedInNarrowedSession(
                                SelectionQueryService.class, scriptPermissions)
                        ? null
                        : SelectionQueryService.unavailable();
            case "modelHierarchyQuery" ->
                GatewayPermissionPolicy.isServicePermittedInNarrowedSession(
                                ModelHierarchyQueryService.class, scriptPermissions)
                        ? null
                        : ModelHierarchyQueryService.unavailable();
            case "cubismRead" ->
                GatewayPermissionPolicy.isServicePermittedInNarrowedSession(
                                CubismReadCapabilityService.class, scriptPermissions)
                        ? null
                        : CubismReadCapabilityService.unavailable();
            case "modelObjects" ->
                GatewayPermissionPolicy.isServicePermittedInNarrowedSession(ModelObjectService.class, scriptPermissions)
                        ? null
                        : ModelObjectService.unavailable();
            default -> null;
        };
    }

    static CubismFacade narrowCubismFacadeCached(
            final CubismFacade delegateCubism,
            final List<PluginPermission> filteredPermissions,
            final Set<String> effectivePermissionIds,
            final AtomicReference<NarrowedCubismFacadeEntry> cache) {
        if (delegateCubism == null) {
            throw new CubismPermissionException(
                    "Narrowed script session denied CubismFacade access because delegate CubismFacade is null");
        }
        final NarrowedCubismFacadeEntry cached = cache.get();
        if (cached != null && cached.delegate == delegateCubism) {
            return cached.narrowed;
        }
        final CubismFacade narrowedFacade = delegateCubism instanceof CubismFacadeNarrowable narrowable
                ? Objects.requireNonNull(narrowable.narrowPermissions(filteredPermissions), "narrowedCubismFacade")
                : wrapFallbackCubismFacade(delegateCubism, effectivePermissionIds);
        final NarrowedCubismFacadeEntry entry = new NarrowedCubismFacadeEntry(delegateCubism, narrowedFacade);
        if (cache.compareAndSet(cached, entry)) {
            return narrowedFacade;
        }
        final NarrowedCubismFacadeEntry winner = cache.get();
        return winner != null && winner.delegate == delegateCubism ? winner.narrowed : narrowedFacade;
    }

    private static CubismFacade wrapFallbackCubismFacade(
            final CubismFacade delegateCubism, final Set<String> effectivePermissionIds) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                new FallbackCubismInvocationHandler(delegateCubism, CubismFacade.class, effectivePermissionIds, null));
    }

    private static Object wrapFallbackResult(
            final Object result,
            final Class<?> declaredReturnType,
            final Set<String> effectivePermissionIds,
            final HandleCapabilityScope propagatedScope) {
        if (result == null) {
            return null;
        }
        if (result instanceof Optional<?> opt) {
            if (opt.isEmpty()) {
                return opt;
            }
            final Object inner = opt.get();
            final Object wrapped = wrapFallbackSdkObject(inner, null, effectivePermissionIds, propagatedScope);
            return wrapped == inner ? opt : Optional.of(wrapped);
        }
        if (result instanceof List<?> list) {
            if (list.isEmpty()) {
                return list;
            }
            boolean changed = false;
            final List<Object> wrappedItems = new ArrayList<>(list.size());
            for (final Object item : list) {
                final Object wrapped = wrapFallbackSdkObject(item, null, effectivePermissionIds, propagatedScope);
                if (wrapped != item) {
                    changed = true;
                }
                wrappedItems.add(wrapped);
            }
            return changed ? Collections.unmodifiableList(wrappedItems) : list;
        }
        return wrapFallbackSdkObject(result, declaredReturnType, effectivePermissionIds, propagatedScope);
    }

    private static Object wrapFallbackSdkObject(
            final Object value,
            final Class<?> declaredReturnType,
            final Set<String> effectivePermissionIds,
            final HandleCapabilityScope propagatedScope) {
        if (value == null || value instanceof Enum<?>) {
            return value;
        }
        if (Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof FallbackCubismInvocationHandler) {
            return value;
        }
        if (declaredReturnType != null && declaredReturnType != Object.class && !declaredReturnType.isInterface()) {
            return value;
        }
        final GatewayPermissionPolicy.ClassPermissionMetadata metadata =
                GatewayPermissionPolicy.metadataFor(value.getClass());
        if (metadata.unprivilegedSdkValueType() || metadata.unprivilegedInfrastructure()) {
            return value;
        }
        final LinkedHashSet<Class<?>> proxyInterfaces = new LinkedHashSet<>();
        for (final Class<?> sdkType : metadata.publicSdkTypes()) {
            if (sdkType.isInterface() && Modifier.isPublic(sdkType.getModifiers())) {
                proxyInterfaces.add(sdkType);
            }
        }
        if (declaredReturnType != null && declaredReturnType != Object.class && declaredReturnType.isInterface()) {
            if (!declaredReturnType.isInstance(value)) {
                return value;
            }
            proxyInterfaces.add(declaredReturnType);
        }
        if (proxyInterfaces.isEmpty()) {
            return value;
        }
        final Class<?> primaryInterface =
                declaredReturnType != null && declaredReturnType != Object.class && declaredReturnType.isInterface()
                        ? declaredReturnType
                        : proxyInterfaces.iterator().next();
        return Proxy.newProxyInstance(
                primaryInterface.getClassLoader(),
                proxyInterfaces.toArray(new Class<?>[0]),
                new FallbackCubismInvocationHandler(value, primaryInterface, effectivePermissionIds, propagatedScope));
    }

    private static boolean isGeneratedReadOnly(final Class<?> primaryInterface, final Method method) {
        int methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                primaryInterface.getName(), method.getName(), method.getParameterTypes());
        if (methodId < 0 && method.getDeclaringClass() != primaryInterface) {
            methodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    method.getDeclaringClass().getName(), method.getName(), method.getParameterTypes());
        }
        return methodId >= 0 && GeneratedSdkDispatcher.INSTANCE.isReadOnly(methodId);
    }

    record NarrowedCubismFacadeEntry(CubismFacade delegate, CubismFacade narrowed) {}

    private static final class FallbackCubismInvocationHandler implements InvocationHandler {

        private final Object delegate;
        private final Class<?> primaryInterface;
        private final Set<String> effectivePermissionIds;
        private final HandleCapabilityScope capabilityScope;

        private FallbackCubismInvocationHandler(
                final Object delegate,
                final Class<?> primaryInterface,
                final Set<String> effectivePermissionIds,
                final HandleCapabilityScope capabilityScope) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.primaryInterface = Objects.requireNonNull(primaryInterface, "primaryInterface");
            this.effectivePermissionIds = Objects.requireNonNull(effectivePermissionIds, "effectivePermissionIds");
            this.capabilityScope = capabilityScope;
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "NarrowedCubismFallbackProxy[" + primaryInterface.getName() + "]";
                    default -> throw new IllegalStateException("Unexpected Object method: " + method);
                };
            }
            final int argCount = args == null ? 0 : args.length;
            final boolean readOnly = isGeneratedReadOnly(primaryInterface, method);
            final HandleCapabilityScope nextScope = GatewayPermissionPolicy.checkReceiverPermissions(
                    delegate, capabilityScope, method.getName(), argCount, readOnly, effectivePermissionIds, true);
            if (delegate instanceof OwProjectService
                    && "saveProjectAs".equals(method.getName())
                    && argCount == 1
                    && (args[0] instanceof UserFileHandle
                            || (method.getParameterCount() == 1
                                    && UserFileHandle.class.isAssignableFrom(method.getParameterTypes()[0])))) {
                GatewayPermissionPolicy.checkOwProjectSaveAsUserFileHandle(effectivePermissionIds);
            }
            try {
                final Object result = GatewayPermissionPrimitives.invokeDelegateMethod(delegate, method, args);
                return wrapFallbackResult(result, method.getReturnType(), effectivePermissionIds, nextScope);
            } catch (InvocationTargetException targetFailure) {
                final Throwable cause = targetFailure.getCause();
                FatalErrors.rethrowIfFatal(cause);
                throw cause;
            }
        }
    }
}
