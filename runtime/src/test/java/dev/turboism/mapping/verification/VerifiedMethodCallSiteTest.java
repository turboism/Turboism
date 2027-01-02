package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.fixture.PackagePrivateMethodHost;
import dev.turboism.mapping.verification.fixture.PackagePrivateMethodOnlyHost;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VerifiedMethodCallSiteTest {
    private static final int ALLOCATION_WARMUP_ITERATIONS = 10_000;
    private static final int ALLOCATION_MEASURE_ITERATIONS = 1_000;
    private static final int ALLOCATION_MEASUREMENT_ROUNDS = 10;

    @Test
    void bindsStaticAndInstanceMethodsOnceAndReleasesThemOnClose() {
        final VerifiedMemberResolver resolver = resolver();
        final VerifiedMethodCallSite staticSite = resolver.bindStatic("fixture.host.create");
        final VerifiedMethodCallSite valueSite = resolver.bind("fixture.host.value");

        final FixtureHost host = (FixtureHost) staticSite.invokeStatic("ready");
        assertEquals("ready", valueSite.invoke(host));

        staticSite.close();
        valueSite.close();
        assertTrue(staticSite.isClosed());
        assertTrue(valueSite.isClosed());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> valueSite.invoke(host))
                        .failureKind());
    }

    @Test
    void descriptorDriftFailsDuringBinding() {
        final VerifiedAccessException failure =
                assertThrows(VerifiedAccessException.class, () -> resolver().bind("fixture.host.bad-descriptor"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, failure.failureKind());
    }

    @Test
    void wrongTargetAndTargetFailureRemainSanitized() {
        final VerifiedMemberResolver resolver = resolver();
        final VerifiedMethodCallSite valueSite = resolver.bind("fixture.host.value");
        final VerifiedMethodCallSite failureSite = resolver.bind("fixture.host.fail");

        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> valueSite.invoke("wrong"))
                        .failureKind());
        final var failure =
                assertThrows(VerifiedAccessException.class, () -> failureSite.invoke(new FixtureHost("ready")));
        assertEquals(VerifiedAccessException.FailureKind.INVOCATION, failure.failureKind());
        assertEquals(VerifiedAccessException.HostFailureCategory.ILLEGAL_STATE, failure.hostFailureCategory());
        assertEquals(null, failure.getCause());
    }

    @Test
    void argumentMismatchesStayResolutionFailuresAndDoNotPoisonTheSite() {
        final VerifiedMemberResolver resolver = resolver();
        final VerifiedMethodCallSite factory = resolver.bindStatic("fixture.host.create");
        final VerifiedMethodCallSite echo = resolver.bindStatic("fixture.host.echo");
        final VerifiedMethodCallSite value = resolver.bind("fixture.host.value");
        final FixtureHost host = new FixtureHost("ready");

        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, factory::invokeStatic)
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> factory.invokeStatic("ready", "extra"))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> factory.invokeStatic(42))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> echo.invokeStatic((Object) null))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> echo.invokeStatic("not-an-int"))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> value.invoke(host, "extra"))
                        .failureKind());

        assertEquals("int:7", echo.invokeStatic(7));
        assertEquals("int:7", echo.invokeStatic((byte) 7));
        assertEquals("ready", value.invoke(host));
    }

    @Test
    void hostNullPointerFailureRemainsAnInvocationFailure() {
        final VerifiedMethodCallSite site = resolver().bind("fixture.host.fail-null");

        final var failure = assertThrows(VerifiedAccessException.class, () -> site.invoke(new FixtureHost("ready")));

        assertEquals(VerifiedAccessException.FailureKind.INVOCATION, failure.failureKind());
        assertEquals(VerifiedAccessException.HostFailureCategory.NULL_POINTER, failure.hostFailureCategory());
        assertNull(failure.getCause());
    }

    @Test
    void hostFatalErrorPropagatesTheSameInstance() {
        final VerifiedMethodCallSite site = resolver().bind("fixture.host.fail-oom");

        assertSame(
                FixtureHost.FATAL, assertThrows(OutOfMemoryError.class, () -> site.invoke(new FixtureHost("ready"))));
    }

    @Test
    void opensOnlyPublicMethodsDeclaredOnNonPublicOwners() {
        final VerifiedMemberResolver resolver = resolver();
        final VerifiedMethodCallSite publicOnPackagePrivateOwner = resolver.bind("fixture.host.package-private-owner");
        final VerifiedMethodCallSite packagePrivateMethod = resolver.bind("fixture.host.package-private-method");

        assertEquals("package-private-owner", publicOnPackagePrivateOwner.invoke(PackagePrivateMethodHost.create()));

        final var failure = assertThrows(
                VerifiedAccessException.class,
                () -> packagePrivateMethod.invoke(PackagePrivateMethodOnlyHost.create()));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, failure.failureKind());
        assertNull(failure.getCause());
    }

    @Test
    void opensPrivateMethodOnlyWhenExplicitlyPinnedWithAccessPrivate() {
        final VerifiedMemberResolver resolver = resolver();
        final VerifiedMethodCallSite pinnedPrivate = resolver.bind("fixture.host.private-method-pinned");
        final VerifiedMethodCallSite unpinnedPrivate = resolver.bind("fixture.host.private-method-unpinned");

        assertEquals("private:session-1", pinnedPrivate.invoke(PackagePrivateMethodOnlyHost.create(), "session-1"));

        final var failure = assertThrows(
                VerifiedAccessException.class,
                () -> unpinnedPrivate.invoke(PackagePrivateMethodOnlyHost.create(), "session-1"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, failure.failureKind());
        assertNull(failure.getCause());
    }

    @Test
    void opensProtectedMethodOnlyWhenExplicitlyPinnedWithAccessProtected() {
        final VerifiedMemberResolver resolver = resolver();
        final VerifiedMethodCallSite pinnedProtected = resolver.bind("fixture.host.protected-method-pinned");
        final VerifiedMethodCallSite unpinnedProtected = resolver.bind("fixture.host.protected-method-unpinned");

        assertEquals("protected:session-1", pinnedProtected.invoke(PackagePrivateMethodOnlyHost.create(), "session-1"));

        final var failure = assertThrows(
                VerifiedAccessException.class,
                () -> unpinnedProtected.invoke(PackagePrivateMethodOnlyHost.create(), "session-1"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, failure.failureKind());
        assertNull(failure.getCause());
    }

    private static volatile Object allocationSink;

    @Test
    void specializedMaxArityIsFourAndSupportsZeroThroughFiveArgsAndExplicitArrays() {
        assertEquals(4, VerifiedMethodCallSite.SPECIALIZED_MAX_ARITY);
        final VerifiedMemberResolver resolver = resolver();
        final FixtureHost host = new FixtureHost("base");

        final VerifiedMethodCallSite s0 = resolver.bindStatic("fixture.host.s0");
        final VerifiedMethodCallSite s1 = resolver.bindStatic("fixture.host.s1");
        final VerifiedMethodCallSite s2 = resolver.bindStatic("fixture.host.s2");
        final VerifiedMethodCallSite s3 = resolver.bindStatic("fixture.host.s3");
        final VerifiedMethodCallSite s4 = resolver.bindStatic("fixture.host.s4");
        final VerifiedMethodCallSite s5 = resolver.bindStatic("fixture.host.s5");
        final VerifiedMethodCallSite sArr = resolver.bindStatic("fixture.host.sArr");

        assertEquals("s0", s0.invokeStatic());
        assertEquals("s1:a", s1.invokeStatic("a"));
        assertEquals("s2:a,b", s2.invokeStatic("a", "b"));
        assertEquals("s3:a,b,c", s3.invokeStatic("a", "b", "c"));
        assertEquals("s4:a,b,c,d", s4.invokeStatic("a", "b", "c", "d"));
        assertEquals("s5:a,b,c,d,e", s5.invokeStatic("a", "b", "c", "d", "e"));
        assertEquals("s4:a,b,c,d", s4.invokeStatic(new Object[] {"a", "b", "c", "d"}));
        assertEquals("sArr:2", sArr.invokeStatic((Object) new Object[] {"x", "y"}));
        assertEquals("sArr:2", sArr.invokeStatic(new Object[] {new Object[] {"x", "y"}}));

        final VerifiedMethodCallSite i0 = resolver.bind("fixture.host.i0");
        final VerifiedMethodCallSite i1 = resolver.bind("fixture.host.i1");
        final VerifiedMethodCallSite i2 = resolver.bind("fixture.host.i2");
        final VerifiedMethodCallSite i3 = resolver.bind("fixture.host.i3");
        final VerifiedMethodCallSite i4 = resolver.bind("fixture.host.i4");
        final VerifiedMethodCallSite i5 = resolver.bind("fixture.host.i5");

        assertEquals("i0", i0.invoke(host));
        assertEquals("i1:a", i1.invoke(host, "a"));
        assertEquals("i2:a,b", i2.invoke(host, "a", "b"));
        assertEquals("i3:a,b,c", i3.invoke(host, "a", "b", "c"));
        assertEquals("i4:a,b,c,d", i4.invoke(host, "a", "b", "c", "d"));
        assertEquals("i5:a,b,c,d,e", i5.invoke(host, "a", "b", "c", "d", "e"));
        assertEquals("i4:a,b,c,d", i4.invoke(host, new Object[] {"a", "b", "c", "d"}));

        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> i4.invoke(host, "a", "b", "c"))
                        .failureKind());
        i4.close();
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> i4.invoke(host, "a", "b", "c", "d"))
                        .failureKind());
    }

    @Test
    void singleArgArrayPassingTypedArraysAndNullVarargsPreserveExactOverloadSemantics() {
        final VerifiedMemberResolver resolver = resolver();
        final FixtureHost host = new FixtureHost("base");

        final VerifiedMethodCallSite s0 = resolver.bindStatic("fixture.host.s0");
        final VerifiedMethodCallSite s1 = resolver.bindStatic("fixture.host.s1");
        final VerifiedMethodCallSite s2 = resolver.bindStatic("fixture.host.s2");
        final VerifiedMethodCallSite sObj = resolver.bindStatic("fixture.host.sObj");
        final VerifiedMethodCallSite sSer = resolver.bindStatic("fixture.host.sSer");
        final VerifiedMethodCallSite sClone = resolver.bindStatic("fixture.host.sClone");
        final VerifiedMethodCallSite sArrIdentity = resolver.bindStatic("fixture.host.sArrIdentity");

        final VerifiedMethodCallSite i0 = resolver.bind("fixture.host.i0");
        final VerifiedMethodCallSite i1 = resolver.bind("fixture.host.i1");
        final VerifiedMethodCallSite i2 = resolver.bind("fixture.host.i2");
        final VerifiedMethodCallSite iObj = resolver.bind("fixture.host.iObj");
        final VerifiedMethodCallSite iArrIdentity = resolver.bind("fixture.host.iArrIdentity");

        final Object[] arrayArg = new Object[] {"x", "y"};
        final Object boxedArrayArg = arrayArg;
        final Object[] nestedArrayArg = new Object[] {new Object[] {"nested"}};
        final String[] typedArgs = new String[] {"a", "b"};

        // Passing an Object[] via Object static type must never unpack as a varargs argument list.
        assertSame(arrayArg, sObj.invokeStatic((Object) arrayArg));
        assertSame(arrayArg, sObj.invokeStatic(boxedArrayArg));
        assertSame(arrayArg, sSer.invokeStatic((Object) arrayArg));
        assertSame(arrayArg, sClone.invokeStatic((Object) arrayArg));
        assertSame(arrayArg, sArrIdentity.invokeStatic((Object) arrayArg));
        assertSame(nestedArrayArg, sArrIdentity.invokeStatic((Object) nestedArrayArg));
        assertSame(arrayArg, sArrIdentity.invokeStatic(new Object[] {arrayArg}));

        assertSame(arrayArg, iObj.invoke(host, (Object) arrayArg));
        assertSame(arrayArg, iObj.invoke(host, boxedArrayArg));
        assertSame(arrayArg, iArrIdentity.invoke(host, (Object) arrayArg));
        assertSame(nestedArrayArg, iArrIdentity.invoke(host, (Object) nestedArrayArg));
        assertSame(arrayArg, iArrIdentity.invoke(host, new Object[] {arrayArg}));

        // Typed arrays (String[]) unpack via the varargs overload, while (Object) String[] stays 1-arg.
        assertEquals("s2:a,b", s2.invokeStatic((Object[]) typedArgs));
        assertEquals("i2:a,b", i2.invoke(host, (Object[]) typedArgs));
        assertSame(typedArgs, sObj.invokeStatic((Object) typedArgs));
        assertSame(typedArgs, iObj.invoke(host, (Object) typedArgs));

        // (Object[]) null binds to varargs (null -> NO_ARGUMENTS), whereas (Object) null binds to 1-arg.
        assertEquals("s0", s0.invokeStatic((Object[]) null));
        assertEquals("i0", i0.invoke(host, (Object[]) null));
        assertNull(sObj.invokeStatic((Object) null));
        assertNull(iObj.invoke(host, (Object) null));
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> s1.invokeStatic((Object[]) null))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> i1.invoke(host, (Object[]) null))
                        .failureKind());
    }

    @Test
    void fixedArityZeroThroughFourInvocationsAllocateZeroBytesAfterWarmup() {
        final var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        final var allocations = (com.sun.management.ThreadMXBean) bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(allocations.isThreadAllocatedMemorySupported());
        allocations.setThreadAllocatedMemoryEnabled(true);

        final VerifiedMemberResolver resolver = resolver();
        final FixtureHost host = new FixtureHost("base");
        final VerifiedMethodCallSite i0 = resolver.bind("fixture.host.const0");
        final VerifiedMethodCallSite i1 = resolver.bind("fixture.host.const1");
        final VerifiedMethodCallSite i2 = resolver.bind("fixture.host.const2");
        final VerifiedMethodCallSite i3 = resolver.bind("fixture.host.const3");
        final VerifiedMethodCallSite i4 = resolver.bind("fixture.host.const4");
        final VerifiedMethodCallSite s4 = resolver.bindStatic("fixture.host.sconst4");

        for (int i = 0; i < ALLOCATION_WARMUP_ITERATIONS; i++) {
            allocationSink = i0.invoke(host);
            allocationSink = i1.invoke(host, "a");
            allocationSink = i2.invoke(host, "a", "b");
            allocationSink = i3.invoke(host, "a", "b", "c");
            allocationSink = i4.invoke(host, "a", "b", "c", "d");
            allocationSink = s4.invokeStatic("a", "b", "c", "d");
        }

        final long threadId = Thread.currentThread().getId();
        allocations.getThreadAllocatedBytes(threadId);
        long minBytes = Long.MAX_VALUE;
        for (int round = 0; round < ALLOCATION_MEASUREMENT_ROUNDS; round++) {
            final long before = allocations.getThreadAllocatedBytes(threadId);
            for (int i = 0; i < ALLOCATION_MEASURE_ITERATIONS; i++) {
                allocationSink = i0.invoke(host);
                allocationSink = i1.invoke(host, "a");
                allocationSink = i2.invoke(host, "a", "b");
                allocationSink = i3.invoke(host, "a", "b", "c");
                allocationSink = i4.invoke(host, "a", "b", "c", "d");
                allocationSink = s4.invokeStatic("a", "b", "c", "d");
            }
            minBytes = Math.min(minBytes, allocations.getThreadAllocatedBytes(threadId) - before);
            if (minBytes == 0L) {
                break;
            }
        }
        final long bytes = minBytes;
        assertEquals("ok", allocationSink);
        assertEquals(0L, bytes, "0..4-arg VerifiedMethodCallSite invocations must allocate zero bytes after warmup");
    }

    @Test
    void unboxedIntDoubleVoidAndDoubleToDoubleInvocationsValidateAndSanitize() {
        final VerifiedMemberResolver resolver = resolver();
        final PrimitiveHost host = new PrimitiveHost();
        final VerifiedMethodCallSite setPair = resolver.bind("fixture.primitive.set-pair");
        final VerifiedMethodCallSite scale = resolver.bind("fixture.primitive.scale");
        final VerifiedMethodCallSite failVoid = resolver.bind("fixture.primitive.fail-void");
        final VerifiedMethodCallSite failDouble = resolver.bind("fixture.primitive.fail-double");
        final VerifiedMethodCallSite wrongSig = resolver.bind("fixture.host.value");

        setPair.invokeVoid(host, 42, 0.75);
        assertEquals(42, host.lastFrame);
        assertEquals(0.75, host.lastValue);
        assertEquals(1.5, scale.invokeDouble(host, 0.75));

        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> wrongSig.invokeVoid(new FixtureHost("x"), 1, 2.0))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> wrongSig.invokeDouble(new FixtureHost("x"), 2.0))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> setPair.invokeVoid("wrong-target", 1, 2.0))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> scale.invokeDouble("wrong-target", 2.0))
                        .failureKind());

        final var voidFailure = assertThrows(VerifiedAccessException.class, () -> failVoid.invokeVoid(host, 1, 2.0));
        assertEquals(VerifiedAccessException.FailureKind.INVOCATION, voidFailure.failureKind());
        assertEquals(VerifiedAccessException.HostFailureCategory.ILLEGAL_STATE, voidFailure.hostFailureCategory());
        assertNull(voidFailure.getCause());

        final var doubleFailure = assertThrows(VerifiedAccessException.class, () -> failDouble.invokeDouble(host, 2.0));
        assertEquals(VerifiedAccessException.FailureKind.INVOCATION, doubleFailure.failureKind());
        assertEquals(VerifiedAccessException.HostFailureCategory.ILLEGAL_STATE, doubleFailure.hostFailureCategory());
        assertNull(doubleFailure.getCause());

        setPair.close();
        scale.close();
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> setPair.invokeVoid(host, 1, 2.0))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> scale.invokeDouble(host, 2.0))
                        .failureKind());
    }

    @Test
    void unboxedPrimitiveInvocationsAllocateZeroBytesAfterWarmup() {
        final var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        final var allocations = (com.sun.management.ThreadMXBean) bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(allocations.isThreadAllocatedMemorySupported());
        allocations.setThreadAllocatedMemoryEnabled(true);

        final VerifiedMemberResolver resolver = resolver();
        final PrimitiveHost host = new PrimitiveHost();
        final VerifiedMethodCallSite setPair = resolver.bind("fixture.primitive.set-pair");
        final VerifiedMethodCallSite scale = resolver.bind("fixture.primitive.scale");

        double acc = 0.0;
        for (int i = 0; i < ALLOCATION_WARMUP_ITERATIONS; i++) {
            final double level = scale.invokeDouble(host, i * 0.01);
            setPair.invokeVoid(host, i, level);
            acc += level;
        }
        assertTrue(acc > 0.0);

        final long threadId = Thread.currentThread().getId();
        allocations.getThreadAllocatedBytes(threadId);
        long minBytes = Long.MAX_VALUE;
        for (int round = 0; round < ALLOCATION_MEASUREMENT_ROUNDS; round++) {
            final long before = allocations.getThreadAllocatedBytes(threadId);
            for (int i = 0; i < ALLOCATION_MEASURE_ITERATIONS; i++) {
                final double level = scale.invokeDouble(host, i * 0.01);
                setPair.invokeVoid(host, i, level);
            }
            minBytes = Math.min(minBytes, allocations.getThreadAllocatedBytes(threadId) - before);
            if (minBytes == 0L) {
                break;
            }
        }
        assertEquals(0L, minBytes, "Unboxed primitive VerifiedMethodCallSite invocations must allocate zero bytes");
    }

    private static VerifiedMemberResolver resolver() {
        final String owner = FixtureHost.class.getName().replace('.', '/');
        final String primitiveOwner = PrimitiveHost.class.getName().replace('.', '/');
        final String packagePrivateOwner =
                PackagePrivateMethodHost.type().getName().replace('.', '/');
        final String packagePrivateMethodOwner =
                PackagePrivateMethodOnlyHost.class.getName().replace('.', '/');
        return TestVerifiedResolvers.create(
                "fixture.callsites",
                Set.of("fixture.read"),
                List.of(
                        StaticSelector.staticMethod(
                                "fixture.host.create",
                                owner,
                                "create",
                                "(Ljava/lang/String;)L" + owner + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.value",
                                owner,
                                "value",
                                "()Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method("fixture.host.fail", owner, "fail", "()V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.echo",
                                owner,
                                "echo",
                                "(I)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.fail-null", owner, "failNull", "()V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.fail-oom", owner, "failOom", "()V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.package-private-owner",
                                packagePrivateOwner,
                                "value",
                                "()Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.package-private-method",
                                packagePrivateMethodOwner,
                                "hidden",
                                "()Ljava/lang/String;",
                                0),
                        StaticSelector.method(
                                "fixture.host.private-method-pinned",
                                packagePrivateMethodOwner,
                                "privateLookup",
                                "(Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PRIVATE),
                        StaticSelector.method(
                                "fixture.host.private-method-unpinned",
                                packagePrivateMethodOwner,
                                "privateLookup",
                                "(Ljava/lang/String;)Ljava/lang/String;",
                                0),
                        StaticSelector.method(
                                "fixture.host.protected-method-pinned",
                                packagePrivateMethodOwner,
                                "protectedLookup",
                                "(Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PROTECTED),
                        StaticSelector.method(
                                "fixture.host.protected-method-unpinned",
                                packagePrivateMethodOwner,
                                "protectedLookup",
                                "(Ljava/lang/String;)Ljava/lang/String;",
                                0),
                        StaticSelector.method(
                                "fixture.host.bad-descriptor", owner, "value", "()I", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.s0", owner, "s0", "()Ljava/lang/String;", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.s1",
                                owner,
                                "s1",
                                "(Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.s2",
                                owner,
                                "s2",
                                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.s3",
                                owner,
                                "s3",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.s4",
                                owner,
                                "s4",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.s5",
                                owner,
                                "s5",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.sArr",
                                owner,
                                "sArr",
                                "([Ljava/lang/Object;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.sObj",
                                owner,
                                "sObj",
                                "(Ljava/lang/Object;)Ljava/lang/Object;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.sSer",
                                owner,
                                "sSer",
                                "(Ljava/io/Serializable;)Ljava/lang/Object;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.sClone",
                                owner,
                                "sClone",
                                "(Ljava/lang/Cloneable;)Ljava/lang/Object;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.sArrIdentity",
                                owner,
                                "sArrIdentity",
                                "([Ljava/lang/Object;)[Ljava/lang/Object;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.iObj",
                                owner,
                                "iObj",
                                "(Ljava/lang/Object;)Ljava/lang/Object;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.iArrIdentity",
                                owner,
                                "iArrIdentity",
                                "([Ljava/lang/Object;)[Ljava/lang/Object;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.i0", owner, "i0", "()Ljava/lang/String;", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.i1",
                                owner,
                                "i1",
                                "(Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.i2",
                                owner,
                                "i2",
                                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.i3",
                                owner,
                                "i3",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.i4",
                                owner,
                                "i4",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.i5",
                                owner,
                                "i5",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.const0",
                                owner,
                                "const0",
                                "()Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.const1",
                                owner,
                                "const1",
                                "(Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.const2",
                                owner,
                                "const2",
                                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.const3",
                                owner,
                                "const3",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.const4",
                                owner,
                                "const4",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.host.sconst4",
                                owner,
                                "sconst4",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.primitive.set-pair",
                                primitiveOwner,
                                "setPair",
                                "(ID)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.primitive.scale",
                                primitiveOwner,
                                "scale",
                                "(D)D",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.primitive.fail-void",
                                primitiveOwner,
                                "failVoid",
                                "(ID)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.primitive.fail-double",
                                primitiveOwner,
                                "failDouble",
                                "(D)D",
                                StaticSelector.ACCESS_PUBLIC)),
                FixtureHost.class.getClassLoader());
    }

    public record FixtureHost(String value) {

        static final OutOfMemoryError FATAL = new OutOfMemoryError("fixture fatal");

        public static FixtureHost create(final String value) {
            return new FixtureHost(value);
        }

        public static String echo(final int value) {
            return "int:" + value;
        }

        public static String s0() {
            return "s0";
        }

        public static String s1(final String a) {
            return "s1:" + a;
        }

        public static String s2(final String a, final String b) {
            return "s2:" + a + "," + b;
        }

        public static String s3(final String a, final String b, final String c) {
            return "s3:" + a + "," + b + "," + c;
        }

        public static String s4(final String a, final String b, final String c, final String d) {
            return "s4:" + a + "," + b + "," + c + "," + d;
        }

        public static String s5(final String a, final String b, final String c, final String d, final String e) {
            return "s5:" + a + "," + b + "," + c + "," + d + "," + e;
        }

        public static String sArr(final Object[] items) {
            return "sArr:" + items.length;
        }

        public static Object sObj(final Object value) {
            return value;
        }

        public static Object sSer(final java.io.Serializable value) {
            return value;
        }

        public static Object sClone(final Cloneable value) {
            return value;
        }

        public static Object[] sArrIdentity(final Object[] items) {
            return items;
        }

        public Object iObj(final Object value) {
            return value;
        }

        public Object[] iArrIdentity(final Object[] items) {
            return items;
        }

        public static String sconst4(final String a, final String b, final String c, final String d) {
            return "ok";
        }

        public String i0() {
            return "i0";
        }

        public String i1(final String a) {
            return "i1:" + a;
        }

        public String i2(final String a, final String b) {
            return "i2:" + a + "," + b;
        }

        public String i3(final String a, final String b, final String c) {
            return "i3:" + a + "," + b + "," + c;
        }

        public String i4(final String a, final String b, final String c, final String d) {
            return "i4:" + a + "," + b + "," + c + "," + d;
        }

        public String i5(final String a, final String b, final String c, final String d, final String e) {
            return "i5:" + a + "," + b + "," + c + "," + d + "," + e;
        }

        public String const0() {
            return "ok";
        }

        public String const1(final String a) {
            return "ok";
        }

        public String const2(final String a, final String b) {
            return "ok";
        }

        public String const3(final String a, final String b, final String c) {
            return "ok";
        }

        public String const4(final String a, final String b, final String c, final String d) {
            return "ok";
        }

        public void fail() {
            throw new IllegalStateException("fixture failure");
        }

        public void failNull() {
            throw new NullPointerException("fixture null failure");
        }

        public void failOom() {
            throw FATAL;
        }
    }

    public static final class PrimitiveHost {
        int lastFrame;
        double lastValue;

        public void setPair(final int frame, final double value) {
            this.lastFrame = frame;
            this.lastValue = value;
        }

        public double scale(final double value) {
            return value * 2.0;
        }

        public void failVoid(final int frame, final double value) {
            throw new IllegalStateException("primitive void failure");
        }

        public double failDouble(final double value) {
            throw new IllegalStateException("primitive double failure");
        }
    }
}
