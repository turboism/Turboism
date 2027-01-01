package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VerifiedClassCheckTest {

    @Test
    void checksIsInstanceAndIsExactInstance() {
        final VerifiedMemberResolver resolver = resolver(false);
        final BaseHost base = new BaseHost();
        final SubHost sub = new SubHost();

        try (VerifiedClassCheck baseCheck = resolver.bindClass("fixture.class.base")) {
            assertFalse(baseCheck.isClosed());
            assertTrue(baseCheck.isInstance(base));
            assertTrue(baseCheck.isInstance(sub));
            assertFalse(baseCheck.isInstance("other"));
            assertFalse(baseCheck.isInstance(null));

            assertTrue(baseCheck.isExactInstance(base));
            assertFalse(baseCheck.isExactInstance(sub));
            assertFalse(baseCheck.isExactInstance("other"));
            assertFalse(baseCheck.isExactInstance(null));
        }
    }

    @Test
    void rejectsClosedAccessAndNonClassSelector() {
        final VerifiedMemberResolver resolver = resolver(false);

        final VerifiedAccessException wrongKind =
                assertThrows(VerifiedAccessException.class, () -> resolver.bindClass("fixture.method.noop"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, wrongKind.failureKind());

        final VerifiedClassCheck baseCheck = resolver.bindClass("fixture.class.base");
        baseCheck.close();
        assertTrue(baseCheck.isClosed());

        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> baseCheck.isInstance(new BaseHost()))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> baseCheck.isInstance(null))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> baseCheck.isExactInstance(new BaseHost()))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> baseCheck.isExactInstance(null))
                        .failureKind());
    }

    @Test
    void supportsCompatibleBindingMode() {
        final VerifiedMemberResolver compatibleResolver = resolver(true);
        assertTrue(compatibleResolver.isCompatibilityBinding());

        try (VerifiedClassCheck baseCheck = compatibleResolver.bindClass("fixture.class.base")) {
            assertTrue(baseCheck.isInstance(new SubHost()));
            assertFalse(baseCheck.isExactInstance(new SubHost()));
            assertTrue(baseCheck.isExactInstance(new BaseHost()));
        }
    }

    private static VerifiedMemberResolver resolver(final boolean compatible) {
        final String owner = BaseHost.class.getName().replace('.', '/');
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector("fixture.class.base", owner),
                new StaticSelector(
                        "fixture.method.noop",
                        "fixture.method.noop",
                        StaticSelector.Kind.METHOD,
                        owner,
                        "noop",
                        "()V",
                        StaticSelector.ACCESS_PUBLIC,
                        StaticSelector.ACCESS_STATIC));
        if (compatible) {
            return TestVerifiedResolvers.createCompatible(
                    "5.3.02",
                    "5.3.99",
                    "adapter.fixture.class",
                    Set.of("fixture.class"),
                    selectors,
                    VerifiedClassCheckTest.class.getClassLoader());
        }
        return TestVerifiedResolvers.create(
                "adapter.fixture.class",
                Set.of("fixture.class"),
                selectors,
                VerifiedClassCheckTest.class.getClassLoader());
    }

    public static class BaseHost {
        public void noop() {}
    }

    public static final class SubHost extends BaseHost {}
}
