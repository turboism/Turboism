package dev.turboism.adapter.cubism.editor.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class EditorCallSiteScopeTest {

    private static final class FakeHandles implements AutoCloseable {
        private final VerifiedMemberResolver resolver;
        private boolean closed;

        private FakeHandles(final VerifiedMemberResolver resolver) {
            this.resolver = resolver;
        }

        boolean isClosed() {
            return closed;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    @Test
    void withHandlesOpensClosesAndCleansUpTransientScope() {
        final AtomicInteger openCount = new AtomicInteger();
        final EditorCallSiteScope<FakeHandles> scope = new EditorCallSiteScope<>(
                resolver -> {
                    openCount.incrementAndGet();
                    return new FakeHandles(resolver);
                },
                FakeHandles::isClosed,
                FakeHandles::close);
        final VerifiedMemberResolver resolver = createResolver("transient");

        final FakeHandles first = scope.withHandles(resolver, handles -> {
            assertFalse(handles.isClosed());
            assertSame(resolver, handles.resolver);
            final FakeHandles nested = scope.withHandles(resolver, inner -> inner);
            assertSame(handles, nested);
            assertFalse(handles.isClosed());
            return handles;
        });
        assertTrue(first.isClosed());
        assertEquals(1, openCount.get());

        final FakeHandles second = scope.withHandles(resolver, handles -> handles);
        assertNotSame(first, second);
        assertTrue(second.isClosed());
        assertEquals(2, openCount.get());
    }

    @Test
    void runWithScopeReusesActiveHandlesAndRestoresNestedScopesIncludingOnException() {
        final AtomicInteger openCount = new AtomicInteger();
        final EditorCallSiteScope<FakeHandles> scope = new EditorCallSiteScope<>(
                resolver -> {
                    openCount.incrementAndGet();
                    return new FakeHandles(resolver);
                },
                FakeHandles::isClosed,
                FakeHandles::close);
        final VerifiedMemberResolver resolverA = createResolver("resolverA");
        final VerifiedMemberResolver resolverB = createResolver("resolverB");

        final FakeHandles outer = new FakeHandles(resolverA);
        final FakeHandles inner = new FakeHandles(resolverA);

        scope.runWithScope(resolverA, outer, activeOuter -> {
            assertSame(outer, activeOuter);
            assertSame(outer, scope.withHandles(resolverA, h -> h));
            assertEquals(0, openCount.get());

            scope.runWithScope(resolverA, inner, activeInner -> {
                assertSame(inner, activeInner);
                assertSame(inner, scope.withHandles(resolverA, h -> h));
                return null;
            });
            assertSame(outer, scope.withHandles(resolverA, h -> h));

            assertThrows(
                    IllegalStateException.class,
                    () -> scope.runWithScope(resolverA, inner, activeInner -> {
                        assertSame(inner, scope.withHandles(resolverA, h -> h));
                        throw new IllegalStateException("boom");
                    }));
            assertSame(outer, scope.withHandles(resolverA, h -> h));

            final FakeHandles otherResolverTransient = scope.withHandles(resolverB, h -> {
                assertNotSame(outer, h);
                assertSame(resolverB, h.resolver);
                assertFalse(h.isClosed());
                return h;
            });
            assertTrue(otherResolverTransient.isClosed());
            assertEquals(1, openCount.get());
            assertSame(outer, scope.withHandles(resolverA, h -> h));
            return null;
        });

        assertFalse(outer.isClosed());
        assertFalse(inner.isClosed());

        final FakeHandles afterOuter = scope.withHandles(resolverA, h -> h);
        assertNotSame(outer, afterOuter);
        assertTrue(afterOuter.isClosed());
        assertEquals(2, openCount.get());
    }

    @Test
    void withHandlesOpensFreshTransientHandlesWhenActiveScopeIsClosedAndOnActionFailure() {
        final EditorCallSiteScope<FakeHandles> scope =
                new EditorCallSiteScope<>(FakeHandles::new, FakeHandles::isClosed, FakeHandles::close);
        final VerifiedMemberResolver resolver = createResolver("closed-active");
        final FakeHandles closedOuter = new FakeHandles(resolver);
        closedOuter.close();

        scope.runWithScope(resolver, closedOuter, active -> {
            final FakeHandles replacement = scope.withHandles(resolver, h -> {
                assertNotSame(closedOuter, h);
                assertFalse(h.isClosed());
                return h;
            });
            assertTrue(replacement.isClosed());
            return null;
        });

        final AtomicReference<FakeHandles> failedTransient = new AtomicReference<>();
        assertThrows(
                IllegalArgumentException.class,
                () -> scope.withHandles(resolver, h -> {
                    failedTransient.set(h);
                    throw new IllegalArgumentException("failed");
                }));
        assertTrue(failedTransient.get().isClosed());
    }

    private static VerifiedMemberResolver createResolver(final String sliceId) {
        return TestVerifiedResolvers.create(
                "adapter.editor.host.scope." + sliceId,
                Set.of("editor.host"),
                List.of(StaticSelector.classSelector(
                        "class.self", EditorCallSiteScopeTest.class.getName().replace('.', '/'))),
                EditorCallSiteScopeTest.class.getClassLoader());
    }
}
