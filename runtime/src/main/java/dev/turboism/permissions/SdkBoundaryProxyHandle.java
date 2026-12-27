package dev.turboism.permissions;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Capability implemented by unified SDK boundary proxy invocation handlers so lower-layer runtime
 * services (such as the script gateway) can inspect or re-wrap a proxy's underlying delegate
 * without depending on {@code dev.turboism.kernel.context}.
 */
public interface SdkBoundaryProxyHandle {

    /**
     * Returns the underlying delegate wrapped by this boundary proxy handler.
     *
     * @return non-null underlying delegate
     */
    Object boundaryDelegate();

    /**
     * Re-wraps {@code replacement} using the same boundary policy as this proxy handler.
     *
     * @param <T> declared SDK interface type
     * @param replacement replacement delegate instance
     * @param sdkInterface declared SDK interface class
     * @return boundary-wrapped replacement
     */
    <T> T rewrapBoundary(T replacement, Class<T> sdkInterface);

    /**
     * Returns the underlying delegate behind a boundary proxy or installed service gate, or
     * {@code value} unchanged.
     *
     * @param value candidate service or handle
     * @return underlying delegate or {@code value} unchanged
     */
    static Object unwrap(final Object value) {
        if (value == null || !Proxy.isProxyClass(value.getClass())) {
            return value;
        }
        final InvocationHandler handler = Proxy.getInvocationHandler(value);
        if (handler instanceof SdkBoundaryProxyHandle boundaryHandle) {
            return boundaryHandle.boundaryDelegate();
        }
        final ServiceGateInstaller.InstalledGate installed = ServiceGateInstaller.unwrapInstalled(value);
        return installed != null ? installed.delegate() : value;
    }

    /**
     * Applies {@code transform} to the underlying delegate of a boundary proxy and re-wraps the
     * transformed delegate with the same boundary policy when the delegate changes.
     *
     * @param <T> declared SDK interface type
     * @param proxy candidate boundary proxy or plain delegate
     * @param sdkInterface declared SDK interface class
     * @param transform delegate transformation returning a non-null replacement
     * @return re-wrapped proxy when {@code proxy} is a boundary proxy and the delegate changed,
     *     otherwise {@code proxy} unchanged
     */
    static <T> T transformDelegate(final T proxy, final Class<T> sdkInterface, final UnaryOperator<T> transform) {
        Objects.requireNonNull(sdkInterface, "sdkInterface");
        Objects.requireNonNull(transform, "transform");
        if (proxy == null || !Proxy.isProxyClass(proxy.getClass())) {
            return proxy;
        }
        final InvocationHandler handler = Proxy.getInvocationHandler(proxy);
        if (handler instanceof SdkBoundaryProxyHandle boundaryHandle
                && sdkInterface.isInstance(boundaryHandle.boundaryDelegate())) {
            final T current = sdkInterface.cast(boundaryHandle.boundaryDelegate());
            final T updated = Objects.requireNonNull(transform.apply(current), "transform result");
            return updated == current ? proxy : boundaryHandle.rewrapBoundary(updated, sdkInterface);
        }
        return proxy;
    }
}
