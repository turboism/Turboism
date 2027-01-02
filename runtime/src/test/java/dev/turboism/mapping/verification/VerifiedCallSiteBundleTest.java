package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VerifiedCallSiteBundleTest {

    private static final int ACC_FINAL = 0x0010;

    @Test
    void bindsAllHandleTypesAndClosesInReverseOrder() {
        final VerifiedMemberResolver resolver = resolver(false);
        final List<String> closedOrder = new ArrayList<>();
        final BundleHost host = new BundleHost("v1");

        final VerifiedMethodCallSite method;
        final VerifiedFieldHandle field;
        final VerifiedClassCheck classCheck;
        final VerifiedConstructorCallSite constructor;
        try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(resolver)) {
            bundle.register(() -> closedOrder.add("first"));
            method = bundle.bind("fixture.bundle.value");
            field = bundle.bindWritableField("fixture.bundle.field");
            classCheck = bundle.bindClass("fixture.bundle.class");
            constructor = bundle.bindConstructor("fixture.bundle.ctor");
            assertNull(bundle.bindOptional("fixture.bundle.absent"));
            assertNull(bundle.bindConstructorOptional("fixture.bundle.ctor.absent"));
            bundle.register(() -> closedOrder.add("last"));

            assertEquals(6, bundle.size());
            assertTrue(classCheck.isExactInstance(host));
            assertEquals("v1", method.invoke(host));
            field.write(host, "v2");
            assertEquals("v2", field.read(host));
            final BundleHost created = (BundleHost) constructor.construct("v3");
            assertEquals("v3", created.value());
        }

        assertEquals(List.of("last", "first"), closedOrder);
        assertTrue(method.isClosed());
        assertTrue(field.isClosed());
        assertTrue(classCheck.isClosed());
        assertTrue(constructor.isClosed());
    }

    @Test
    void buildRollsBackOpenedHandlesInReverseOrderWhenBindingFailsMidway() {
        final VerifiedMemberResolver resolver = resolver(false);
        final List<String> closedOrder = new ArrayList<>();
        final List<VerifiedMethodCallSite> openedMethods = new ArrayList<>();

        final VerifiedAccessException failure = assertThrows(
                VerifiedAccessException.class,
                () -> VerifiedCallSiteBundle.build(resolver, bundle -> {
                    bundle.register(() -> closedOrder.add("step-1"));
                    openedMethods.add(bundle.bind("fixture.bundle.value"));
                    bundle.register(() -> closedOrder.add("step-2"));
                    // Missing alias triggers rollback
                    bundle.bind("fixture.bundle.missing");
                    return "unreachable";
                }));

        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, failure.failureKind());
        assertEquals(List.of("step-2", "step-1"), closedOrder);
        assertEquals(1, openedMethods.size());
        assertTrue(openedMethods.get(0).isClosed());
    }

    @Test
    void closeOnFailureAttachesSuppressedCloseExceptions() {
        final VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle();
        final RuntimeException primary = new IllegalStateException("primary");
        final RuntimeException secondary = new IllegalArgumentException("close-failure");
        final List<String> closedOrder = new ArrayList<>();

        bundle.register(() -> closedOrder.add("first"));
        bundle.register(() -> {
            closedOrder.add("failing");
            throw secondary;
        });

        bundle.closeOnFailure(primary);

        assertTrue(bundle.isClosed());
        assertEquals(0, bundle.size());
        assertEquals(List.of("failing", "first"), closedOrder);
        assertEquals(1, primary.getSuppressed().length);
        assertSame(secondary, primary.getSuppressed()[0]);
    }

    @Test
    void rejectsRegistrationsAfterCloseAndIsIdempotent() {
        final VerifiedMemberResolver resolver = resolver(true);
        assertTrue(resolver.isCompatibilityBinding());
        final VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(resolver);
        final VerifiedClassCheck check = bundle.bindClass("fixture.bundle.class");

        assertFalse(bundle.isClosed());
        bundle.close();
        bundle.close(); // idempotent
        assertTrue(bundle.isClosed());
        assertTrue(check.isClosed());

        assertThrows(IllegalStateException.class, () -> bundle.register(() -> {}));
        assertThrows(IllegalStateException.class, () -> bundle.bind("fixture.bundle.value"));
        assertThrows(IllegalStateException.class, () -> bundle.bindConstructor("fixture.bundle.ctor"));
    }

    private static VerifiedMemberResolver resolver(final boolean compatible) {
        final String owner = BundleHost.class.getName().replace('.', '/');
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector("fixture.bundle.class", owner),
                StaticSelector.constructor("fixture.bundle.ctor", owner, "(Ljava/lang/String;)V", 0),
                new StaticSelector(
                        "fixture.bundle.value",
                        "fixture.bundle.value",
                        StaticSelector.Kind.METHOD,
                        owner,
                        "value",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC),
                new StaticSelector(
                        "fixture.bundle.field",
                        "fixture.bundle.field",
                        StaticSelector.Kind.FIELD,
                        owner,
                        "value",
                        "Ljava/lang/String;",
                        0,
                        StaticSelector.ACCESS_STATIC | ACC_FINAL));
        if (compatible) {
            return TestVerifiedResolvers.createCompatible(
                    "5.3.02",
                    "5.3.99",
                    "adapter.fixture.bundle",
                    Set.of("fixture.bundle"),
                    selectors,
                    VerifiedCallSiteBundleTest.class.getClassLoader());
        }
        return TestVerifiedResolvers.create(
                "adapter.fixture.bundle",
                Set.of("fixture.bundle"),
                selectors,
                VerifiedCallSiteBundleTest.class.getClassLoader());
    }

    public static final class BundleHost {
        private String value;

        BundleHost(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
