package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.function.Function;

/**
 * Package-level prebound handle table for {@code dev.turboism.adapter.cubism.editor.texture}.
 *
 * <p>Lazily binds verified method, constructor, field, and class-check handles inside a
 * {@link VerifiedCallSiteBundle} without holding a strong reference to the
 * {@link VerifiedMemberResolver}, releasing all bound handles when {@link #close()} is called.</p>
 */
public final class EditorTextureCallSites implements AutoCloseable {

    private static final EditorCallSiteScope<EditorTextureCallSites> SCOPE = new EditorCallSiteScope<>(
            EditorTextureCallSites::open, EditorTextureCallSites::isClosed, EditorTextureCallSites::close);

    private final EditorDynamicCallSiteTable table;

    private EditorTextureCallSites(final VerifiedMemberResolver resolver) {
        this.table = new EditorDynamicCallSiteTable(resolver, "EditorTextureCallSites");
    }

    /**
     * Opens a new texture call-site bundle for the supplied resolver.
     *
     * @param resolver verified member resolver
     * @return new call-site bundle
     */
    public static EditorTextureCallSites open(final VerifiedMemberResolver resolver) {
        return new EditorTextureCallSites(resolver);
    }

    static <T> T runWithScope(
            final VerifiedMemberResolver resolver,
            final EditorTextureCallSites handles,
            final Function<EditorTextureCallSites, T> action) {
        return SCOPE.runWithScope(resolver, handles, action);
    }

    static <T> T withHandles(final VerifiedMemberResolver resolver, final Function<EditorTextureCallSites, T> action) {
        return SCOPE.withHandles(resolver, action);
    }

    boolean isClosed() {
        return table.isClosed();
    }

    @Override
    public void close() {
        table.close();
    }

    Object invoke(final String alias, final Object target) {
        return table.invoke(alias, target);
    }

    Object invoke(final String alias, final Object target, final Object arg0) {
        return table.invoke(alias, target, arg0);
    }

    Object invoke(final String alias, final Object target, final Object arg0, final Object arg1) {
        return table.invoke(alias, target, arg0, arg1);
    }

    Object invoke(final String alias, final Object target, final Object arg0, final Object arg1, final Object arg2) {
        return table.invoke(alias, target, arg0, arg1, arg2);
    }

    Object invoke(
            final String alias,
            final Object target,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3) {
        return table.invoke(alias, target, arg0, arg1, arg2, arg3);
    }

    Object invoke(final String alias, final Object target, final Object... arguments) {
        return table.invoke(alias, target, arguments);
    }

    Object invokeStatic(final String alias) {
        return table.invokeStatic(alias);
    }

    Object invokeStatic(final String alias, final Object arg0) {
        return table.invokeStatic(alias, arg0);
    }

    Object invokeStatic(final String alias, final Object arg0, final Object arg1) {
        return table.invokeStatic(alias, arg0, arg1);
    }

    Object invokeStatic(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return table.invokeStatic(alias, arg0, arg1, arg2);
    }

    Object invokeStatic(
            final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return table.invokeStatic(alias, arg0, arg1, arg2, arg3);
    }

    Object invokeStatic(final String alias, final Object... arguments) {
        return table.invokeStatic(alias, arguments);
    }

    Object construct(final String alias) {
        return table.construct(alias);
    }

    Object construct(final String alias, final Object arg0) {
        return table.construct(alias, arg0);
    }

    Object construct(final String alias, final Object arg0, final Object arg1) {
        return table.construct(alias, arg0, arg1);
    }

    Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return table.construct(alias, arg0, arg1, arg2);
    }

    Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return table.construct(alias, arg0, arg1, arg2, arg3);
    }

    Object construct(final String alias, final Object... arguments) {
        return table.construct(alias, arguments);
    }

    Object readField(final String alias, final Object target) {
        return table.readField(alias, target);
    }

    void writeField(final String alias, final Object target, final Object value) {
        table.writeField(alias, target, value);
    }

    Object readStaticField(final String alias) {
        return table.readStaticField(alias);
    }

    boolean isInstance(final String alias, final Object value) {
        return table.isInstance(alias, value);
    }

    boolean isExactInstance(final String alias, final Object value) {
        return table.isExactInstance(alias, value);
    }
}
