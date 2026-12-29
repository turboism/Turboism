package dev.turboism.adapter.cubism.optimization.modelupdate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.runtime.json.RuntimeJson;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for {@link ModelUpdateBridgeSupport}. */
class ModelUpdateBridgeSupportTest {

    private record TestDep(String owner, String name, String descriptor) {}

    public static final class SampleHost {
        public int count(final String ignored) {
            return 7;
        }

        public String label(final int value) {
            return "v=" + value;
        }
    }

    @Test
    void invokedTypeErasesParametersAndReferenceReturnsWhilePreservingPrimitives() {
        final ClassLoader loader = ModelUpdateBridgeSupportTest.class.getClassLoader();

        assertEquals(
                MethodType.methodType(boolean.class, Object.class),
                ModelUpdateBridgeSupport.invokedType("()Z", loader));
        assertEquals(
                MethodType.methodType(float.class, Object.class, Object.class),
                ModelUpdateBridgeSupport.invokedType("(Ljava/lang/String;)F", loader));
        assertEquals(
                MethodType.methodType(void.class, Object.class, Object.class),
                ModelUpdateBridgeSupport.invokedType("(Z)V", loader));
        assertEquals(
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class),
                ModelUpdateBridgeSupport.invokedType("(Ljava/lang/String;I)Ljava/util/List;", loader));
    }

    @Test
    void findDepSupportsAmbiguityCheckAndExactDescriptorLookup() {
        final TestDep getter = new TestDep("com.example.Up", "flag", "()Z");
        final TestDep setter = new TestDep("com.example.Up", "flag", "(Z)V");
        final TestDep unique = new TestDep("com.example.Model", "getId", "()Ljava/lang/String;");
        final List<TestDep> deps = List.of(getter, setter, unique);

        assertSame(
                unique,
                ModelUpdateBridgeSupport.findDep(
                        deps, TestDep::owner, TestDep::name, "com.example.Model", "getId", true));

        assertSame(
                getter,
                ModelUpdateBridgeSupport.findDep(deps, TestDep::owner, TestDep::name, "com.example.Up", "flag", false));

        final IllegalArgumentException ambiguous = assertThrows(
                IllegalArgumentException.class,
                () -> ModelUpdateBridgeSupport.findDep(
                        deps, TestDep::owner, TestDep::name, "com.example.Up", "flag", true));
        assertEquals("ambiguous dependency com.example.Up.flag", ambiguous.getMessage());

        assertSame(
                setter,
                ModelUpdateBridgeSupport.findDep(
                        deps, TestDep::owner, TestDep::name, TestDep::descriptor, "com.example.Up", "flag", "(Z)V"));

        final IllegalArgumentException undeclaredTwoArg = assertThrows(
                IllegalArgumentException.class,
                () -> ModelUpdateBridgeSupport.findDep(
                        deps, TestDep::owner, TestDep::name, "com.example.Model", "missing", false));
        assertEquals("undeclared dependency com.example.Model.missing", undeclaredTwoArg.getMessage());

        final IllegalArgumentException undeclaredThreeArg = assertThrows(
                IllegalArgumentException.class,
                () -> ModelUpdateBridgeSupport.findDep(
                        deps, TestDep::owner, TestDep::name, TestDep::descriptor, "com.example.Up", "flag", "(I)V"));
        assertEquals("undeclared dependency com.example.Up.flag(I)V", undeclaredThreeArg.getMessage());
    }

    @Test
    void resolveVirtualHandlesBindsErasedHandlesAgainstHostClass() throws Throwable {
        final TestDep countDep = new TestDep(SampleHost.class.getName(), "count", "(Ljava/lang/String;)I");
        final TestDep labelDep = new TestDep(SampleHost.class.getName(), "label", "(I)Ljava/lang/String;");
        final Map<TestDep, MethodHandle> resolved = ModelUpdateBridgeSupport.resolveVirtualHandles(
                List.of(countDep, labelDep),
                TestDep::owner,
                TestDep::name,
                TestDep::descriptor,
                SampleHost.class.getClassLoader());

        final SampleHost host = new SampleHost();
        assertEquals(7, (int) resolved.get(countDep).invokeExact((Object) host, (Object) "x"));
        final Object label = resolved.get(labelDep).invokeExact((Object) host, (Object) 42);
        assertEquals("v=42", label);

        final TestDep missingDep = new TestDep(SampleHost.class.getName(), "missing", "()V");
        assertThrows(
                NoSuchMethodException.class,
                () -> ModelUpdateBridgeSupport.resolveVirtualHandles(
                        List.of(missingDep),
                        TestDep::owner,
                        TestDep::name,
                        TestDep::descriptor,
                        SampleHost.class.getClassLoader()));
    }

    @Test
    void createFormDigestLooksUpTenGettersInCanonicalOrder() {
        final List<String> requested = new ArrayList<>();
        final MethodHandle stub = MethodHandles.constant(Object.class, null);
        final DrawableFormDigest digest =
                ModelUpdateBridgeSupport.createFormDigest(Object.class, String.class, (owner, name) -> {
                    requested.add(owner + "." + name);
                    return stub;
                });

        assertNotNull(digest);
        assertEquals(
                List.of(
                        "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm.getPositions",
                        "com.live2d.cubism.doc.model.drawable.artPath.CArtPathForm.getPositions",
                        "com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint.getCurvePointPosition",
                        "com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint.getWidth",
                        "com.live2d.cubism.doc.model.drawable.artPath.CArtPathPoint.getOpacity",
                        "com.live2d.graphics.splineCurve.CSplineCurvePoint.getPoint",
                        "com.live2d.graphics.splineCurve.CSplineCurvePoint.getStartVelocity",
                        "com.live2d.graphics.splineCurve.CSplineCurvePoint.getEndVelocity",
                        "com.live2d.graphics3d.type.GVector2.getX",
                        "com.live2d.graphics3d.type.GVector2.getY"),
                requested);
    }

    @Test
    void escapeJsonAndDescribeFailureFormatUpToFourStackFrames() throws Exception {
        assertEquals("a\\\\b\\\"c\\nd", ModelUpdateBridgeSupport.escapeJson("a\\b\"c\nd"));
        assertEquals(
                "\\b\\f\\n\\r\\t\\u0000\\u001F\\\"\\\\",
                ModelUpdateBridgeSupport.escapeJson("\b\f\n\r\t\u0000\u001f\"\\"));
        assertEquals("", ModelUpdateBridgeSupport.escapeJson(null));

        final RuntimeException failure = new RuntimeException("bad \"input\"\nline\\2\t\u0000");
        failure.setStackTrace(new StackTraceElement[] {
            new StackTraceElement("C0", "m0", "F.java", 10),
            new StackTraceElement("C1", "m1", "F.java", 20),
            new StackTraceElement("C2", "m2", "F.java", 30),
            new StackTraceElement("C3", "m3", "F.java", 40),
            new StackTraceElement("C4", "m4", "F.java", 50),
        });

        final String described = ModelUpdateBridgeSupport.describeFailure(failure);
        assertTrue(described.startsWith("java.lang.RuntimeException: bad \"input\"\nline\\2\t\u0000"));
        assertTrue(described.contains(" @ C0.m0(F.java:10)"));
        assertTrue(described.contains(" @ C3.m3(F.java:40)"));
        assertFalse(described.contains("C4.m4"));

        final StringBuilder json = new StringBuilder("{\"ok\":false");
        ModelUpdateBridgeSupport.appendPostAndError(json, new byte[] {0x0a, (byte) 0xff}, failure);
        json.append('}');
        final String rendered = json.toString();
        assertTrue(rendered.contains(",\"postDigest\":\"0aff\""));
        assertTrue(rendered.contains(
                ",\"error\":\"java.lang.RuntimeException: bad \\\"input\\\"\\nline\\\\2\\t\\u0000 @ C0.m0"));

        final var parsed = RuntimeJson.strict().readTree(rendered);
        assertEquals("0aff", parsed.get("postDigest").asText());
        assertEquals(described, parsed.get("error").asText());
    }

    @Test
    void appendProbeLineSkipsBlankPropertyAppendsLinesAndCountsNonFatalFailures(@TempDir final Path tempDir)
            throws Exception {
        final String property = "turboism.test.probe.support." + System.nanoTime();
        final AtomicInteger failures = new AtomicInteger();
        final AtomicInteger supplierCalls = new AtomicInteger();
        try {
            // Unset property: silent no-op without invoking supplier.
            ModelUpdateBridgeSupport.appendProbeLine(
                    property,
                    () -> {
                        supplierCalls.incrementAndGet();
                        return "{\"a\":1}\n";
                    },
                    failures::incrementAndGet);
            assertEquals(0, failures.get());
            assertEquals(0, supplierCalls.get());

            // Blank property: silent no-op without invoking supplier.
            System.setProperty(property, "   ");
            ModelUpdateBridgeSupport.appendProbeLine(
                    property,
                    () -> {
                        supplierCalls.incrementAndGet();
                        return "{\"a\":2}\n";
                    },
                    failures::incrementAndGet);
            assertEquals(0, failures.get());
            assertEquals(0, supplierCalls.get());

            // Valid file path: creates and appends UTF-8 lines.
            final Path out = tempDir.resolve("probe.jsonl");
            System.setProperty(property, out.toString());
            ModelUpdateBridgeSupport.appendProbeLine(property, () -> "{\"n\":1}\n", failures::incrementAndGet);
            ModelUpdateBridgeSupport.appendProbeLine(property, () -> "{\"n\":2}\n", failures::incrementAndGet);
            assertEquals(0, failures.get());
            assertEquals("{\"n\":1}\n{\"n\":2}\n", Files.readString(out));

            // Non-fatal I/O failure (writing to a directory path): invokes onFailure without throwing.
            System.setProperty(property, tempDir.toString());
            ModelUpdateBridgeSupport.appendProbeLine(property, () -> "{\"n\":3}\n", failures::incrementAndGet);
            assertEquals(1, failures.get());

            // Fatal Error must be rethrown immediately without invoking onFailure.
            System.setProperty(property, out.toString());
            assertThrows(
                    OutOfMemoryError.class,
                    () -> ModelUpdateBridgeSupport.appendProbeLine(
                            property,
                            () -> {
                                throw new OutOfMemoryError("synthetic fatal error");
                            },
                            failures::incrementAndGet));
            assertEquals(1, failures.get());
        } finally {
            System.clearProperty(property);
        }
    }
}
