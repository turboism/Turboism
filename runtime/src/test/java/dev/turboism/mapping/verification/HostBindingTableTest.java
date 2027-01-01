package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostBindingTable;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link HostBindingTable} JSON schema parsing, overrides, and validation. */
final class HostBindingTableTest {

    private static final String SAMPLE_TABLE = """
            {
              "format": "turboism.host-bindings/v1",
              "schemaVersion": 1,
              "classes": {
                "owner": "com/example/Owner",
                "optClass": {
                  "default": "com/example/ModernFeature",
                  "optional": true,
                  "supportedSince": "5.3.00"
                },
                "extClass": {
                  "default": "java/lang/String",
                  "external": true
                },
                "renamed": {
                  "default": "com/example/NewName",
                  "overrides": {
                    "5.0.00..5.1.01": "com/example/OldName"
                  }
                }
              },
              "descriptors": {
                "uniformSig": "()V",
                "sig": {
                  "default": "()Ljava/lang/Object;",
                  "overrides": {
                    "5.0.00": "()Ljava/lang/String;"
                  }
                }
              },
              "bindings": {
                "virt": {
                  "owner": "@class:owner",
                  "kind": "virtual",
                  "member": "doWork",
                  "descriptor": "()V"
                },
                "stat": {
                  "owner": "@class:owner",
                  "kind": "staticCall",
                  "member": "create",
                  "descriptor": "()Lcom/example/Owner;"
                },
                "ctor": {
                  "owner": "@class:owner",
                  "kind": "construct",
                  "descriptor": "(I)V"
                },
                "get": {
                  "owner": "@class:owner",
                  "kind": "getter",
                  "member": "value",
                  "descriptor": "I"
                },
                "set": {
                  "owner": "@class:owner",
                  "kind": "setter",
                  "member": "value",
                  "descriptor": "I"
                },
                "fld": {
                  "owner": "@class:owner",
                  "kind": "field",
                  "member": "raw"
                },
                "versioned": {
                  "owner": "@class:owner",
                  "kind": "virtual",
                  "member": "modern",
                  "descriptor": "(I)Z",
                  "optional": true,
                  "supportedSince": "5.2.00",
                  "overrides": {
                    "5.2.00..5.2.03": {
                      "member": "legacy",
                      "descriptor": "()Z"
                    }
                  }
                },
                "legacyOnly": {
                  "owner": "@class:owner",
                  "kind": "virtual",
                  "member": "oldBind",
                  "descriptor": "()V",
                  "optional": true,
                  "supportedUntil": "5.0.00"
                }
              }
            }
            """;

    @Test
    void parsesClassesDescriptorsBindingsAndVersionOverrides() {
        final HostBindingTable.Table table = HostBindingTable.parseForTest("sample", SAMPLE_TABLE);

        assertEquals("sample", table.name());
        assertFalse(table.supportedVersions().isEmpty());

        assertEquals("com/example/Owner", table.requireClass("5.3.05", "owner").internalName());
        assertFalse(table.requireClass("5.3.05", "owner").optional());
        assertFalse(table.requireClass("5.3.05", "owner").external());

        assertTrue(table.optionalClass("5.2.03", "optClass").isEmpty());
        assertEquals(
                "com/example/ModernFeature",
                table.requireClass("5.3.00", "optClass").internalName());
        assertTrue(table.isClassOptional("optClass"));

        assertTrue(table.requireClass("5.3.05", "extClass").external());

        assertEquals(
                "com/example/OldName", table.requireClass("5.0.00", "renamed").internalName());
        assertEquals(
                "com/example/OldName", table.requireClass("5.1.01", "renamed").internalName());
        assertEquals(
                "com/example/NewName", table.requireClass("5.2.00", "renamed").internalName());
        final List<HostBindingTable.ClassSpec> candidates = table.classCandidates("renamed");
        assertEquals(2, candidates.size());
        assertEquals("com/example/NewName", candidates.get(0).internalName());
        assertEquals("com/example/OldName", candidates.get(1).internalName());

        assertEquals("()Ljava/lang/String;", table.descriptor("5.0.00", "sig"));
        assertEquals("()Ljava/lang/Object;", table.descriptor("5.3.05", "sig"));
        assertEquals("()V", table.baselineDescriptor("uniformSig"));
        assertThrows(IllegalStateException.class, () -> table.baselineDescriptor("sig"));

        assertEquals(
                HostBindingTable.MemberKind.VIRTUAL,
                table.requireBinding("5.3.05", "virt").kind());
        assertEquals(
                HostBindingTable.MemberKind.STATIC_CALL,
                table.requireBinding("5.3.05", "stat").kind());
        final HostBindingTable.BindingSpec ctor = table.requireBinding("5.3.05", "ctor");
        assertEquals(HostBindingTable.MemberKind.CONSTRUCT, ctor.kind());
        assertEquals("<init>", ctor.member());
        assertEquals("(I)V", ctor.descriptor());
        assertEquals(
                HostBindingTable.MemberKind.GETTER,
                table.requireBinding("5.3.05", "get").kind());
        assertEquals(
                HostBindingTable.MemberKind.SETTER,
                table.requireBinding("5.3.05", "set").kind());
        assertEquals(
                HostBindingTable.MemberKind.FIELD,
                table.requireBinding("5.3.05", "fld").kind());

        assertTrue(table.optionalBinding("5.1.01", "versioned").isEmpty());
        assertEquals("legacy", table.requireBinding("5.2.00", "versioned").member());
        assertEquals("()Z", table.requireBinding("5.2.03", "versioned").descriptor());
        assertEquals("modern", table.requireBinding("5.3.00", "versioned").member());
        assertEquals("(I)Z", table.requireBinding("5.3.05", "versioned").descriptor());
        assertTrue(table.isBindingOptional("versioned"));

        final List<HostBindingTable.BindingSpec> versionedCandidates = table.bindingCandidates("versioned");
        assertEquals(2, versionedCandidates.size());
        assertEquals("modern", versionedCandidates.get(0).member());
        assertEquals("legacy", versionedCandidates.get(1).member());

        assertTrue(table.optionalBinding("5.0.00", "legacyOnly").isPresent());
        assertTrue(table.optionalBinding("5.0.01", "legacyOnly").isEmpty());
    }

    @Test
    void rejectsMalformedFormatSchemaVersionUnknownKeysAndInvalidKind() {
        assertThrows(
                IllegalStateException.class,
                () -> HostBindingTable.parseForTest("bad-format", "{\"format\":\"wrong/v1\",\"schemaVersion\":1}"));
        assertThrows(
                IllegalStateException.class,
                () -> HostBindingTable.parseForTest(
                        "bad-version", "{\"format\":\"turboism.host-bindings/v1\",\"schemaVersion\":2}"));
        assertThrows(
                IllegalStateException.class,
                () -> HostBindingTable.parseForTest(
                        "unknown-key", "{\"format\":\"turboism.host-bindings/v1\",\"schemaVersion\":1,\"extra\":{}}"));
        assertThrows(IllegalStateException.class, () -> HostBindingTable.parseForTest("bad-kind", """
                        {
                          "format": "turboism.host-bindings/v1",
                          "schemaVersion": 1,
                          "classes": { "a": "com/example/A" },
                          "bindings": {
                            "b": { "owner": "@class:a", "kind": "unknownKind", "member": "m", "descriptor": "()V" }
                          }
                        }
                        """));
        assertThrows(IllegalStateException.class, () -> HostBindingTable.parseForTest("missing-class-ref", """
                        {
                          "format": "turboism.host-bindings/v1",
                          "schemaVersion": 1,
                          "bindings": {
                            "b": { "owner": "@class:doesNotExist", "kind": "virtual", "member": "m", "descriptor": "()V" }
                          }
                        }
                        """));
    }

    @Test
    void rejectsZeroVersionNonOptionalEntries() {
        final IllegalStateException emptyClass =
                assertThrows(IllegalStateException.class, () -> HostBindingTable.parseForTest("empty-class", """
                        {
                          "format": "turboism.host-bindings/v1",
                          "schemaVersion": 1,
                          "supportedSince": "5.3.00",
                          "classes": {
                            "a": {
                              "default": "com/example/SampleClass",
                              "supportedUntil": "5.2.03"
                            }
                          }
                        }
                        """));
        assertTrue(emptyClass.getMessage().contains("resolved to zero versions"), emptyClass.getMessage());

        final IllegalStateException emptyDescriptor =
                assertThrows(IllegalStateException.class, () -> HostBindingTable.parseForTest("empty-descriptor", """
                        {
                          "format": "turboism.host-bindings/v1",
                          "schemaVersion": 1,
                          "supportedSince": "5.3.00",
                          "descriptors": {
                            "d": {
                              "default": "()V",
                              "supportedUntil": "5.2.03"
                            }
                          }
                        }
                        """));
        assertTrue(emptyDescriptor.getMessage().contains("resolved to zero versions"), emptyDescriptor.getMessage());

        final IllegalStateException emptyBinding =
                assertThrows(IllegalStateException.class, () -> HostBindingTable.parseForTest("empty-binding", """
                        {
                          "format": "turboism.host-bindings/v1",
                          "schemaVersion": 1,
                          "supportedSince": "5.3.00",
                          "classes": { "a": "com/example/SampleClass" },
                          "bindings": {
                            "b": {
                              "owner": "@class:a",
                              "kind": "virtual",
                              "member": "m",
                              "descriptor": "()V",
                              "supportedUntil": "5.2.03"
                            }
                          }
                        }
                        """));
        assertTrue(emptyBinding.getMessage().contains("resolved to zero versions"), emptyBinding.getMessage());
    }

    @Test
    void loadsRealProductionTablesFromClasspath() {
        final HostBindingTable.Table editSubtree = HostBindingTable.load("edit-subtree");
        assertEquals("edit-subtree", editSubtree.name());
        assertFalse(editSubtree.supportedVersions().isEmpty());
        assertEquals(
                "com/live2d/cubism/doc/model/CModel",
                editSubtree.requireClass("5.3.05", "model").internalName());

        final HostBindingTable.Table missing = null;
        assertThrows(IllegalStateException.class, () -> HostBindingTable.load("nonexistent-table-xyz"));
        assertEquals(null, missing);
    }

    @Test
    void rejectsRawLive2dAndObfuscatedClassesAndUnknownCatalogSymbols() {
        final IllegalStateException rawLive2d =
                assertThrows(IllegalStateException.class, () -> HostBindingTable.parseForTest("raw-live2d", """
                        {
                          "format": "turboism.host-bindings/v1",
                          "schemaVersion": 1,
                          "classes": {
                            "model": "com/live2d/cubism/doc/model/CModel"
                          }
                        }
                        """));
        assertTrue(rawLive2d.getMessage().contains("@symbolId"), rawLive2d.getMessage());

        final IllegalStateException rawObf =
                assertThrows(IllegalStateException.class, () -> HostBindingTable.parseForTest("raw-obf", """
                        {
                          "format": "turboism.host-bindings/v1",
                          "schemaVersion": 1,
                          "classes": {
                            "obf": "jp/noids/util/ap"
                          }
                        }
                        """));
        assertTrue(rawObf.getMessage().contains("@symbolId"), rawObf.getMessage());

        final IllegalStateException unknownSym =
                assertThrows(IllegalStateException.class, () -> HostBindingTable.parseForTest("unknown-sym", """
                        {
                          "format": "turboism.host-bindings/v1",
                          "schemaVersion": 1,
                          "classes": {
                            "missing": "@nonexistent.catalog.symbol"
                          }
                        }
                        """));
        assertTrue(unknownSym.getMessage().contains("unknown host class catalog symbol"), unknownSym.getMessage());
    }
}
