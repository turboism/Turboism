package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.mapping.verification.contract.HostBindingTable;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link HostTableHandleBinder} handle resolution, optionality, and refusal semantics. */
final class HostTableHandleBinderTest {

    /** In-memory synthetic host class exercised by {@link HostTableHandleBinder}. */
    public static final class SampleHost {
        private int count;
        public String label;

        public SampleHost(final int initialCount) {
            this.count = initialCount;
            this.label = "init";
        }

        public int add(final int delta) {
            this.count += delta;
            return this.count;
        }

        public static String tag(final int value) {
            return "v:" + value;
        }

        public String legacyFallback() {
            return "legacy-ok";
        }
    }

    private static final String OWNER_INTERNAL = SampleHost.class.getName().replace('.', '/');

    private static final String TABLE_JSON = """
            {
              "format": "turboism.host-bindings/v1",
              "schemaVersion": 1,
              "classes": {
                "host": "%s",
                "missingClass": {
                  "default": "com/example/DoesNotExistAtAll",
                  "optional": true
                }
              },
              "descriptors": {
                "addSig": "(I)I"
              },
              "bindings": {
                "ctor": {
                  "owner": "@class:host",
                  "kind": "construct",
                  "descriptor": "(I)V"
                },
                "add": {
                  "owner": "@class:host",
                  "kind": "virtual",
                  "member": "add",
                  "descriptor": "(I)I"
                },
                "tag": {
                  "owner": "@class:host",
                  "kind": "staticCall",
                  "member": "tag",
                  "descriptor": "(I)Ljava/lang/String;"
                },
                "getCount": {
                  "owner": "@class:host",
                  "kind": "getter",
                  "member": "count",
                  "descriptor": "I"
                },
                "setCount": {
                  "owner": "@class:host",
                  "kind": "setter",
                  "member": "count",
                  "descriptor": "I"
                },
                "labelField": {
                  "owner": "@class:host",
                  "kind": "field",
                  "member": "label",
                  "descriptor": "Ljava/lang/String;"
                },
                "mismatchedLabelField": {
                  "owner": "@class:host",
                  "kind": "field",
                  "member": "label",
                  "descriptor": "I"
                },
                "absentMethod": {
                  "owner": "@class:host",
                  "kind": "virtual",
                  "member": "noSuchMethod",
                  "descriptor": "()V",
                  "optional": true
                },
                "absentField": {
                  "owner": "@class:host",
                  "kind": "field",
                  "member": "noSuchField",
                  "optional": true
                },
                "versionedFallback": {
                  "owner": "@class:host",
                  "kind": "virtual",
                  "member": "nonExistentInLatest",
                  "descriptor": "()Ljava/lang/String;",
                  "overrides": {
                    "5.0.00": {
                      "member": "legacyFallback",
                      "descriptor": "()Ljava/lang/String;"
                    }
                  }
                },
                "since5300": {
                  "owner": "@class:host",
                  "kind": "virtual",
                  "member": "legacyFallback",
                  "descriptor": "()Ljava/lang/String;",
                  "optional": true,
                  "supportedSince": "5.3.00"
                }
              }
            }
            """.formatted(OWNER_INTERNAL);

    @Test
    void resolvesAllBindingKindsForVersionPinnedBinder() throws Throwable {
        final HostBindingTable.Table table = HostBindingTable.parseForTest("binder-test", TABLE_JSON);
        final HostTableHandleBinder binder =
                HostTableHandleBinder.forTable(table, "5.3.05", SampleHost.class.getClassLoader());

        assertEquals("(I)I", binder.descriptor("addSig"));
        assertSame(SampleHost.class, binder.loadClass("host"));
        assertNull(binder.optionalClass("missingClass"));

        final MethodHandle ctor = binder.construct("ctor", MethodType.methodType(Object.class, int.class));
        final Object instance = ctor.invokeExact(10);
        assertSame(SampleHost.class, instance.getClass());

        final MethodHandle add = binder.virtual("add", MethodType.methodType(int.class, Object.class, int.class));
        assertEquals(15, (int) add.invokeExact(instance, 5));

        final MethodHandle tag = binder.staticCall("tag", MethodType.methodType(String.class, int.class));
        assertEquals("v:42", (String) tag.invokeExact(42));

        final MethodHandle getCount = binder.getter("getCount", MethodType.methodType(int.class, Object.class));
        final MethodHandle setCount =
                binder.setter("setCount", MethodType.methodType(void.class, Object.class, int.class));
        assertEquals(15, (int) getCount.invokeExact(instance));
        setCount.invokeExact(instance, 99);
        assertEquals(99, (int) getCount.invokeExact(instance));

        final HostHandles.HostField labelField = binder.field("labelField");
        assertEquals("init", labelField.get(instance));
        labelField.set(instance, "updated");
        assertEquals("updated", labelField.get(instance));

        assertNull(binder.optionalVirtual("absentMethod", MethodType.methodType(void.class, Object.class)));
        assertNull(binder.optionalField("absentField"));
        assertNotNull(binder.optionalVirtual("since5300", MethodType.methodType(String.class, Object.class)));
    }

    @Test
    void enforcesVersionGateAndRefusalSemantics() throws Throwable {
        final HostBindingTable.Table table = HostBindingTable.parseForTest("binder-refusal", TABLE_JSON);
        final HostTableHandleBinder binder5203 =
                HostTableHandleBinder.forTable(table, "5.2.03", SampleHost.class.getClassLoader());

        assertNull(binder5203.optionalVirtual("since5300", MethodType.methodType(String.class, Object.class)));

        final HostHandles.HostMemberRefused absentMember = assertThrows(
                HostHandles.HostMemberRefused.class,
                () -> binder5203.virtual("absentMethod", MethodType.methodType(void.class, Object.class)));
        assertEquals(HostHandles.Refusal.MEMBER_ABSENT, absentMember.reason());

        final HostHandles.HostMemberRefused unloadableOwner =
                assertThrows(HostHandles.HostMemberRefused.class, () -> binder5203.loadClass("missingClass"));
        assertEquals(HostHandles.Refusal.OWNER_UNLOADABLE, unloadableOwner.reason());

        final HostHandles.HostMemberRefused shapeMismatch = assertThrows(
                HostHandles.HostMemberRefused.class,
                () -> binder5203.virtual("add", MethodType.methodType(String.class, Object.class)));
        assertEquals(HostHandles.Refusal.SHAPE_MISMATCH, shapeMismatch.reason());

        final HostHandles.HostMemberRefused fieldShapeMismatch =
                assertThrows(HostHandles.HostMemberRefused.class, () -> binder5203.field("mismatchedLabelField"));
        assertEquals(HostHandles.Refusal.SHAPE_MISMATCH, fieldShapeMismatch.reason());

        assertThrows(
                IllegalStateException.class,
                () -> binder5203.staticCall("add", MethodType.methodType(int.class, Object.class, int.class)));
    }

    @Test
    void loaderOnlyBinderFallsBackAcrossVersionCandidates() throws Throwable {
        final HostBindingTable.Table table = HostBindingTable.parseForTest("binder-loader", TABLE_JSON);
        final HostTableHandleBinder loaderBinder =
                HostTableHandleBinder.forTable(table, null, SampleHost.class.getClassLoader());

        final MethodHandle fallback =
                loaderBinder.virtual("versionedFallback", MethodType.methodType(String.class, Object.class));
        final SampleHost host = new SampleHost(1);
        assertEquals("legacy-ok", (String) fallback.invokeExact((Object) host));
    }
}
