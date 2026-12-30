package dev.turboism.adapter.cubism.editor.history.decoder;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import kotlin.reflect.KMutableProperty1;
import kotlin.reflect.KParameter;
import kotlin.reflect.KType;
import kotlin.reflect.KTypeParameter;
import kotlin.reflect.KVisibility;

/**
 * Minimal {@link KMutableProperty1} test double modelling Cubism's Kotlin property references
 * ({@code PropertyUndo.getProperty()}) without dynamic proxies.
 *
 * @param <T> receiver type
 * @param <V> property value type
 */
public final class TestKotlinMutableProperty<T, V> implements KMutableProperty1<T, V> {

    private final String name;
    private final Function<T, V> getter;

    /**
     * Creates a Kotlin mutable property reference double with the given Kotlin property name and
     * live target reader.
     *
     * @param name Kotlin property name returned by {@link #getName()}
     * @param getter live property reader invoked by {@link #get(Object)}
     */
    public TestKotlinMutableProperty(final String name, final Function<T, V> getter) {
        this.name = Objects.requireNonNull(name, "name");
        this.getter = Objects.requireNonNull(getter, "getter");
    }

    /**
     * Creates a Kotlin mutable property reference double whose live reader throws when invoked.
     *
     * @param name Kotlin property name returned by {@link #getName()}
     * @return a property reference double whose {@link #get(Object)} fails
     */
    public static TestKotlinMutableProperty<Object, Object> nameOnly(final String name) {
        return new TestKotlinMutableProperty<>(name, receiver -> {
            throw new IllegalStateException("Live target read was not expected for property " + name);
        });
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public V get(final T receiver) {
        return getter.apply(receiver);
    }

    @Override
    public V invoke(final T receiver) {
        return get(receiver);
    }

    @Override
    public Object getDelegate(final T receiver) {
        return null;
    }

    @Override
    public void set(final T receiver, final V value) {
        throw new UnsupportedOperationException("set is unused in read-only history decoder tests");
    }

    @Override
    public kotlin.reflect.KProperty1.Getter<T, V> getGetter() {
        throw new UnsupportedOperationException("getGetter is unused in tests");
    }

    @Override
    public kotlin.reflect.KMutableProperty1.Setter<T, V> getSetter() {
        throw new UnsupportedOperationException("getSetter is unused in tests");
    }

    @Override
    public boolean isLateinit() {
        return false;
    }

    @Override
    public boolean isConst() {
        return false;
    }

    @Override
    public List<KParameter> getParameters() {
        return List.of();
    }

    @Override
    public KType getReturnType() {
        throw new UnsupportedOperationException("getReturnType is unused in tests");
    }

    @Override
    public List<KTypeParameter> getTypeParameters() {
        return List.of();
    }

    @Override
    public V call(final Object... args) {
        throw new UnsupportedOperationException("call is unused in tests");
    }

    @Override
    public V callBy(final Map<KParameter, ?> args) {
        throw new UnsupportedOperationException("callBy is unused in tests");
    }

    @Override
    public KVisibility getVisibility() {
        return KVisibility.PUBLIC;
    }

    @Override
    public boolean isFinal() {
        return true;
    }

    @Override
    public boolean isOpen() {
        return false;
    }

    @Override
    public boolean isAbstract() {
        return false;
    }

    @Override
    public boolean isSuspend() {
        return false;
    }

    @Override
    public List<Annotation> getAnnotations() {
        return List.of();
    }
}
