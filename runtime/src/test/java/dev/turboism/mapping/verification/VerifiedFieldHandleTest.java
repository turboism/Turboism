package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VerifiedFieldHandleTest {

    private static final int ACC_FINAL = 0x0010;

    @Test
    void readsAndWritesInstanceFieldsAndReadsStaticFields() {
        final VerifiedMemberResolver resolver = resolver(false);
        final FieldHost host = new FieldHost("initial", 10, "immutable");

        try (VerifiedFieldHandle labelRead = resolver.bindField("fixture.field.label");
                VerifiedFieldHandle labelWrite = resolver.bindWritableField("fixture.field.label");
                VerifiedFieldHandle countWrite = resolver.bindWritableField("fixture.field.count");
                VerifiedFieldHandle staticTag = resolver.bindStaticField("fixture.field.static-tag")) {
            assertFalse(labelRead.isStatic());
            assertFalse(labelRead.isWritable());
            assertTrue(labelWrite.isWritable());
            assertTrue(staticTag.isStatic());
            assertFalse(staticTag.isWritable());
            assertTrue(labelRead.acceptsReceiver(host));
            assertFalse(labelRead.acceptsReceiver("wrong"));
            assertFalse(labelRead.acceptsReceiver(null));
            assertFalse(staticTag.acceptsReceiver(host));

            assertEquals("initial", labelRead.read(host));
            assertEquals("STATIC_TAG", staticTag.readStatic());

            labelWrite.write(host, "updated");
            assertEquals("updated", labelRead.read(host));
            assertEquals("updated", labelWrite.read(host));

            countWrite.write(host, 42);
            assertEquals(42, countWrite.read(host));
            // Primitive widening fallback (byte -> int)
            countWrite.write(host, (byte) 7);
            assertEquals(7, countWrite.read(host));
        }
    }

    @Test
    void rejectsNullOrWrongTypeTargetsAndPrimitiveNullWrites() {
        final VerifiedMemberResolver resolver = resolver(false);
        final FieldHost host = new FieldHost("initial", 10, "immutable");

        try (VerifiedFieldHandle labelRead = resolver.bindField("fixture.field.label");
                VerifiedFieldHandle countWrite = resolver.bindWritableField("fixture.field.count");
                VerifiedFieldHandle staticTag = resolver.bindStaticField("fixture.field.static-tag")) {
            assertEquals(
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    assertThrows(VerifiedAccessException.class, () -> labelRead.read(null))
                            .failureKind());
            assertEquals(
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    assertThrows(VerifiedAccessException.class, () -> labelRead.read("wrong"))
                            .failureKind());
            assertEquals(
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    assertThrows(VerifiedAccessException.class, () -> countWrite.write(null, 1))
                            .failureKind());
            assertEquals(
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    assertThrows(VerifiedAccessException.class, () -> countWrite.write("wrong", 1))
                            .failureKind());
            assertEquals(
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    assertThrows(VerifiedAccessException.class, () -> countWrite.write(host, null))
                            .failureKind());
            assertEquals(
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    assertThrows(VerifiedAccessException.class, () -> countWrite.write(host, "not-an-int"))
                            .failureKind());
            assertEquals(
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    assertThrows(VerifiedAccessException.class, labelRead::readStatic)
                            .failureKind());
            assertEquals(
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    assertThrows(VerifiedAccessException.class, () -> staticTag.read(host))
                            .failureKind());
            assertEquals(
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    assertThrows(VerifiedAccessException.class, () -> staticTag.write(host, "x"))
                            .failureKind());
        }
    }

    @Test
    void rejectsWriteOnReadOnlyHandleUnpinnedWritableAndFinalFields() {
        final VerifiedMemberResolver resolver = resolver(false);
        final FieldHost host = new FieldHost("initial", 10, "immutable");

        try (VerifiedFieldHandle readOnly = resolver.bindField("fixture.field.label")) {
            final VerifiedAccessException writeOnReadOnly =
                    assertThrows(VerifiedAccessException.class, () -> readOnly.write(host, "denied"));
            assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, writeOnReadOnly.failureKind());
            assertNull(writeOnReadOnly.getCause());
        }

        final VerifiedAccessException unpinnedWritable = assertThrows(
                VerifiedAccessException.class, () -> resolver.bindWritableField("fixture.field.read-only-pinned"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, unpinnedWritable.failureKind());

        final VerifiedAccessException finalField = assertThrows(
                VerifiedAccessException.class, () -> resolver.bindWritableField("fixture.field.final-value"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, finalField.failureKind());

        final VerifiedAccessException staticAsInstance =
                assertThrows(VerifiedAccessException.class, () -> resolver.bindField("fixture.field.static-tag"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, staticAsInstance.failureKind());

        final VerifiedAccessException instanceAsStatic =
                assertThrows(VerifiedAccessException.class, () -> resolver.bindStaticField("fixture.field.label"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, instanceAsStatic.failureKind());
    }

    @Test
    void closedHandleRejectsAllSubsequentAccess() {
        final VerifiedMemberResolver resolver = resolver(false);
        final FieldHost host = new FieldHost("initial", 10, "immutable");

        final VerifiedFieldHandle labelWrite = resolver.bindWritableField("fixture.field.label");
        final VerifiedFieldHandle staticTag = resolver.bindStaticField("fixture.field.static-tag");
        labelWrite.close();
        staticTag.close();

        assertTrue(labelWrite.isClosed());
        assertTrue(staticTag.isClosed());
        assertFalse(labelWrite.acceptsReceiver(host));

        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> labelWrite.read(host))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> labelWrite.write(host, "x"))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, staticTag::readStatic)
                        .failureKind());
    }

    @Test
    void supportsCompatibleBindingMode() {
        final VerifiedMemberResolver compatibleResolver = resolver(true);
        assertTrue(compatibleResolver.isCompatibilityBinding());
        final FieldHost host = new FieldHost("compat", 3, "fixed");

        try (VerifiedFieldHandle labelWrite = compatibleResolver.bindWritableField("fixture.field.label");
                VerifiedFieldHandle staticTag = compatibleResolver.bindStaticField("fixture.field.static-tag")) {
            assertEquals("compat", labelWrite.read(host));
            labelWrite.write(host, "compat-updated");
            assertEquals("compat-updated", labelWrite.read(host));
            assertEquals("STATIC_TAG", staticTag.readStatic());
        }
    }

    private static VerifiedMemberResolver resolver(final boolean compatible) {
        final String owner = FieldHost.class.getName().replace('.', '/');
        final List<StaticSelector> selectors = List.of(
                new StaticSelector(
                        "fixture.field.label",
                        "fixture.field.label",
                        StaticSelector.Kind.FIELD,
                        owner,
                        "label",
                        "Ljava/lang/String;",
                        0,
                        StaticSelector.ACCESS_STATIC | ACC_FINAL),
                new StaticSelector(
                        "fixture.field.count",
                        "fixture.field.count",
                        StaticSelector.Kind.FIELD,
                        owner,
                        "count",
                        "I",
                        0,
                        StaticSelector.ACCESS_STATIC | ACC_FINAL),
                new StaticSelector(
                        "fixture.field.read-only-pinned",
                        "fixture.field.read-only-pinned",
                        StaticSelector.Kind.FIELD,
                        owner,
                        "label",
                        "Ljava/lang/String;",
                        0,
                        StaticSelector.ACCESS_STATIC),
                new StaticSelector(
                        "fixture.field.final-value",
                        "fixture.field.final-value",
                        StaticSelector.Kind.FIELD,
                        owner,
                        "finalValue",
                        "Ljava/lang/String;",
                        0,
                        StaticSelector.ACCESS_STATIC | ACC_FINAL),
                new StaticSelector(
                        "fixture.field.static-tag",
                        "fixture.field.static-tag",
                        StaticSelector.Kind.FIELD,
                        owner,
                        "STATIC_TAG",
                        "Ljava/lang/String;",
                        StaticSelector.ACCESS_STATIC,
                        0));
        if (compatible) {
            return TestVerifiedResolvers.createCompatible(
                    "5.3.02",
                    "5.3.99",
                    "adapter.fixture.field",
                    Set.of("fixture.field"),
                    selectors,
                    VerifiedFieldHandleTest.class.getClassLoader());
        }
        return TestVerifiedResolvers.create(
                "adapter.fixture.field",
                Set.of("fixture.field"),
                selectors,
                VerifiedFieldHandleTest.class.getClassLoader());
    }

    static class FieldHost {
        private static final String STATIC_TAG = "STATIC_TAG";
        private String label;
        private int count;
        private final String finalValue;

        FieldHost(final String label, final int count, final String finalValue) {
            this.label = label;
            this.count = count;
            this.finalValue = finalValue;
        }
    }
}
