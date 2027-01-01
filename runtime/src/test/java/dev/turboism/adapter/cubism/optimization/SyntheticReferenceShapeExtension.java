package dev.turboism.adapter.cubism.optimization;

import dev.turboism.adapter.cubism.weaving.SyntheticReferenceShapeTestSupport;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Enables synthetic reference shapes for unit tests that construct minimal ASM fixtures without host JARs.
 */
public final class SyntheticReferenceShapeExtension
        implements BeforeAllCallback, AfterAllCallback, BeforeEachCallback, AfterEachCallback {

    private static final ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(SyntheticReferenceShapeExtension.class);
    private static final String CLASS_SCOPE_KEY = "classScope";
    private static final String METHOD_SCOPE_KEY = "methodScope";

    @Override
    public void beforeAll(final ExtensionContext context) {
        context.getStore(NAMESPACE)
                .put(CLASS_SCOPE_KEY, SyntheticReferenceShapeTestSupport.allowSyntheticReferenceForTests());
    }

    @Override
    public void afterAll(final ExtensionContext context) throws Exception {
        closeScope(context, CLASS_SCOPE_KEY);
    }

    @Override
    public void beforeEach(final ExtensionContext context) {
        context.getStore(NAMESPACE)
                .put(METHOD_SCOPE_KEY, SyntheticReferenceShapeTestSupport.allowSyntheticReferenceForTests());
    }

    @Override
    public void afterEach(final ExtensionContext context) throws Exception {
        closeScope(context, METHOD_SCOPE_KEY);
    }

    private static void closeScope(final ExtensionContext context, final String key) throws Exception {
        final AutoCloseable scope = context.getStore(NAMESPACE).remove(key, AutoCloseable.class);
        if (scope != null) {
            scope.close();
        }
    }
}
