package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VerifiedConstructorCallSiteTest {

    @Test
    void constructsZeroToFourAndVarargsArities() {
        final String owner = internalName(ArityHost.class);
        final VerifiedMemberResolver resolver = resolver(
                StaticSelector.constructor("fixture.c0", owner, "()V", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.constructor("fixture.c1", owner, "(Ljava/lang/String;)V", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.constructor("fixture.c2", owner, "(Ljava/lang/String;I)V", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.constructor(
                        "fixture.c3", owner, "(Ljava/lang/String;IZ)V", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.constructor(
                        "fixture.c4", owner, "(Ljava/lang/String;IZD)V", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.constructor(
                        "fixture.c5",
                        owner,
                        "(Ljava/lang/String;IZDLjava/lang/String;)V",
                        StaticSelector.ACCESS_PUBLIC));

        try (VerifiedConstructorCallSite c0 = resolver.bindConstructor("fixture.c0");
                VerifiedConstructorCallSite c1 = resolver.bindConstructor("fixture.c1");
                VerifiedConstructorCallSite c2 = resolver.bindConstructor("fixture.c2");
                VerifiedConstructorCallSite c3 = resolver.bindConstructor("fixture.c3");
                VerifiedConstructorCallSite c4 = resolver.bindConstructor("fixture.c4");
                VerifiedConstructorCallSite c5 = resolver.bindConstructor("fixture.c5")) {
            assertEquals("c0", assertInstanceOf(ArityHost.class, c0.construct()).summary);
            assertEquals("c0", assertInstanceOf(ArityHost.class, c0.construct((Object[]) null)).summary);
            assertEquals("c1:a", assertInstanceOf(ArityHost.class, c1.construct("a")).summary);
            assertEquals("c2:a:2", assertInstanceOf(ArityHost.class, c2.construct("a", 2)).summary);
            assertEquals("c3:a:2:true", assertInstanceOf(ArityHost.class, c3.construct("a", 2, true)).summary);
            assertEquals(
                    "c4:a:2:true:1.5", assertInstanceOf(ArityHost.class, c4.construct("a", 2, true, 1.5D)).summary);
            assertEquals(
                    "c5:a:2:true:1.5:z",
                    assertInstanceOf(ArityHost.class, c5.construct("a", 2, true, 1.5D, "z")).summary);
        }
    }

    @Test
    void supportsPackagePrivateAndRejectsPrivateOrAbstractOrNonConstructor() {
        final VerifiedMemberResolver resolver = resolver(
                StaticSelector.constructor(
                        "fixture.pkg", internalName(PackagePrivateHost.class), "(Ljava/lang/String;)V", 0),
                StaticSelector.constructor("fixture.priv", internalName(PrivateHost.class), "()V", 0),
                StaticSelector.constructor(
                        "fixture.abs", internalName(AbstractHost.class), "()V", StaticSelector.ACCESS_PUBLIC),
                StaticSelector.classSelector("fixture.cls", internalName(ArityHost.class)));

        try (VerifiedConstructorCallSite pkg = resolver.bindConstructor("fixture.pkg")) {
            final PackagePrivateHost instance = assertInstanceOf(PackagePrivateHost.class, pkg.construct("ok"));
            assertEquals("ok", instance.value);
        }

        final VerifiedAccessException priv =
                assertThrows(VerifiedAccessException.class, () -> resolver.bindConstructor("fixture.priv"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, priv.failureKind());

        final VerifiedAccessException abs =
                assertThrows(VerifiedAccessException.class, () -> resolver.bindConstructor("fixture.abs"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, abs.failureKind());

        final VerifiedAccessException cls =
                assertThrows(VerifiedAccessException.class, () -> resolver.bindConstructor("fixture.cls"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, cls.failureKind());

        final VerifiedAccessException unknown =
                assertThrows(VerifiedAccessException.class, () -> resolver.bindConstructor("fixture.missing"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, unknown.failureKind());
    }

    @Test
    void rejectsInaccessibleProtectedAndModuleEncapsulatedPackagePrivateConstructorsAtBindTime() throws Exception {
        final String crossPkg =
                internalName(dev.turboism.mapping.verification.fixture.CrossPackageConstructorHost.class);
        final VerifiedMemberResolver resolver = resolver(
                StaticSelector.constructor("fixture.cross.protected", crossPkg, "()V", 0),
                StaticSelector.constructor("fixture.cross.pkg", crossPkg, "(Ljava/lang/String;)V", 0),
                StaticSelector.constructor("fixture.cross.private", crossPkg, "(I)V", 0));

        // Cross-package protected and private constructors must fail closed eagerly at bind time.
        final VerifiedAccessException protectedFailure =
                assertThrows(VerifiedAccessException.class, () -> resolver.bindConstructor("fixture.cross.protected"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, protectedFailure.failureKind());
        assertEquals("Verified host constructor is not accessible.", protectedFailure.getMessage());

        final VerifiedAccessException privateFailure =
                assertThrows(VerifiedAccessException.class, () -> resolver.bindConstructor("fixture.cross.private"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, privateFailure.failureKind());

        // Cross-package package-private constructor succeeds when trySetAccessible() is permitted.
        try (VerifiedConstructorCallSite pkg = resolver.bindConstructor("fixture.cross.pkg")) {
            final dev.turboism.mapping.verification.fixture.CrossPackageConstructorHost instance = assertInstanceOf(
                    dev.turboism.mapping.verification.fixture.CrossPackageConstructorHost.class, pkg.construct("ok"));
            assertEquals("ok", instance.value);
        }

        // bindConstructorOptional must return null for inaccessible constructors rather than a broken site.
        try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(resolver)) {
            assertEquals(null, bundle.bindConstructorOptional("fixture.cross.protected"));
            assertEquals(null, bundle.bindConstructorOptional("fixture.cross.private"));
            assertEquals(0, bundle.size());
        }

        // Module-encapsulated JDK package-private constructor must fail closed with VerifiedAccessException
        // (never leaking raw InaccessibleObjectException or SecurityException).
        final java.lang.reflect.Constructor<String> jdkPkgCtor =
                String.class.getDeclaredConstructor(byte[].class, byte.class);
        final VerifiedAccessException encapsulatedFailure = assertThrows(
                VerifiedAccessException.class,
                () -> VerifiedConstructorCallSite.prepareAccessibleConstructor(
                        "fixture.jdk.pkg",
                        jdkPkgCtor,
                        "Verified host constructor is not accessible.",
                        "Verified host constructor resolution failed safely."));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, encapsulatedFailure.failureKind());
        assertEquals("Verified host constructor is not accessible.", encapsulatedFailure.getMessage());
    }

    @Test
    void failsClosedAfterCloseAndOnArityOrTypeMismatch() {
        final String owner = internalName(ArityHost.class);
        final VerifiedMemberResolver resolver = resolver(StaticSelector.constructor(
                "fixture.c2", owner, "(Ljava/lang/String;I)V", StaticSelector.ACCESS_PUBLIC));

        final VerifiedConstructorCallSite site = resolver.bindConstructor("fixture.c2");
        assertFalse(site.isClosed());

        final VerifiedAccessException wrongArity =
                assertThrows(VerifiedAccessException.class, () -> site.construct("only-one"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, wrongArity.failureKind());

        final VerifiedAccessException wrongType =
                assertThrows(VerifiedAccessException.class, () -> site.construct("a", "not-an-int"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, wrongType.failureKind());

        site.close();
        site.close(); // idempotent
        assertTrue(site.isClosed());

        final VerifiedAccessException closed0 = assertThrows(VerifiedAccessException.class, site::construct);
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, closed0.failureKind());
        final VerifiedAccessException closed2 =
                assertThrows(VerifiedAccessException.class, () -> site.construct("a", 1));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, closed2.failureKind());
        final VerifiedAccessException closedVarargs =
                assertThrows(VerifiedAccessException.class, () -> site.construct(new Object[] {"a", 1}));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, closedVarargs.failureKind());
    }

    @Test
    void wrapsHostExceptionsAndRethrowsFatalErrors() {
        final String owner = internalName(ThrowingHost.class);
        final VerifiedMemberResolver resolver = resolver(StaticSelector.constructor(
                "fixture.throw", owner, "(Ljava/lang/String;)V", StaticSelector.ACCESS_PUBLIC));

        try (VerifiedConstructorCallSite site = resolver.bindConstructor("fixture.throw")) {
            final OutOfMemoryError oom = assertThrows(OutOfMemoryError.class, () -> site.construct("oom"));
            assertSame(ThrowingHost.OOM, oom);

            final VerifiedAccessException io = assertThrows(VerifiedAccessException.class, () -> site.construct("io"));
            assertEquals(VerifiedAccessException.FailureKind.INVOCATION, io.failureKind());
            assertEquals(VerifiedAccessException.HostFailureCategory.IO, io.hostFailureCategory());
            assertEquals("Verified host constructor execution failed safely.", io.getMessage());
            assertFalse(io.getMessage().contains("secret-io"));
        }
    }

    private static VerifiedMemberResolver resolver(final StaticSelector... selectors) {
        return TestVerifiedResolvers.create(
                "adapter.fixture.ctor",
                Set.of("fixture.ctor"),
                List.of(selectors),
                VerifiedConstructorCallSiteTest.class.getClassLoader());
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public static final class ArityHost {
        final String summary;

        public ArityHost() {
            this.summary = "c0";
        }

        public ArityHost(final String a) {
            this.summary = "c1:" + a;
        }

        public ArityHost(final String a, final int b) {
            this.summary = "c2:" + a + ":" + b;
        }

        public ArityHost(final String a, final int b, final boolean c) {
            this.summary = "c3:" + a + ":" + b + ":" + c;
        }

        public ArityHost(final String a, final int b, final boolean c, final double d) {
            this.summary = "c4:" + a + ":" + b + ":" + c + ":" + d;
        }

        public ArityHost(final String a, final int b, final boolean c, final double d, final String e) {
            this.summary = "c5:" + a + ":" + b + ":" + c + ":" + d + ":" + e;
        }
    }

    public static final class PackagePrivateHost {
        final String value;

        PackagePrivateHost(final String value) {
            this.value = value;
        }
    }

    public static final class PrivateHost {
        private PrivateHost() {}
    }

    public abstract static class AbstractHost {
        public AbstractHost() {}
    }

    public static final class ThrowingHost {
        static final OutOfMemoryError OOM = new OutOfMemoryError("synthetic OOM");

        public ThrowingHost(final String mode) throws IOException {
            if ("oom".equals(mode)) {
                throw OOM;
            }
            throw new IOException("secret-io");
        }
    }
}
