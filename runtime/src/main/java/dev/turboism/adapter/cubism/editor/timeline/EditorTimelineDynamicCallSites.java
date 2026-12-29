package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.ref.WeakReference;

/**
 * Resolver-scoped lazy prebound host call sites, field handles, class checks, and constructor
 * call sites backing {@link EditorTimelineCallSites} for the {@code editor.timeline} package.
 *
 * <p>Uses a {@link WeakReference} to {@link VerifiedMemberResolver} so closing the enclosing
 * {@link EditorTimelineCallSites} releases all bound handles without pinning the host classloader.</p>
 */
final class EditorTimelineDynamicCallSites implements AutoCloseable {

    private final EditorDynamicCallSiteTable table;

    private EditorTimelineDynamicCallSites(final VerifiedMemberResolver resolver) {
        this.table = new EditorDynamicCallSiteTable(resolver, "EditorTimelineDynamicCallSites");
    }

    static EditorTimelineDynamicCallSites bind(final VerifiedMemberResolver resolver) {
        return new EditorTimelineDynamicCallSites(resolver);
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
