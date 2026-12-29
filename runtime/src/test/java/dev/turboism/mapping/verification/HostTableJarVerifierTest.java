package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/** Offline unit tests for {@link HostTableJarVerifier}. */
final class HostTableJarVerifierTest {

    @TempDir
    Path tempDir;

    @Test
    void passesWhenAllCatalogClassesValuesAndSyntheticOwnersAreValid() throws Exception {
        final Map<String, Set<String>> jars = new LinkedHashMap<>();
        jars.put("5.0.00", Set.of("com/live2d/cubism/A", "com/live2d/cubism/OldOnly"));
        jars.put("5.3.05", Set.of("com/live2d/cubism/A", "com/live2d/cubism/NewOnly"));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.a": { "default": "com/live2d/cubism/A" },
                    "cubism.newOnly": {
                      "default": "com/live2d/cubism/NewOnly",
                      "overrides": { "5.0.00": null }
                    }
                  }
                }
                """);
        final Path hostSymbols = writeFile("host-symbols.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "supportedSince": "5.0.00",
                  "default": ["com/live2d/cubism/A"],
                  "values": {
                    "default": {
                      "newClass": "com.live2d.cubism.NewOnly",
                      "descriptor": "(Lcom/live2d/cubism/A;)V",
                      "generatedOwner": "dev/turboism/synthetic/GeneratedCore",
                      "generatedOwner.synthetic": "true"
                    },
                    "overrides": {
                      "5.0.00": { "newClass": null }
                    }
                  }
                }
                """);
        final Path table = writeFile("sample-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "supportedSince": "5.0.00",
                  "default": ["@cubism.a", "@cubism.newOnly"],
                  "overrides": {
                    "5.0.00": ["@cubism.a", "com/live2d/cubism/OldOnly"]
                  },
                  "values": {
                    "default": {
                      "classResource": "com/live2d/cubism/A.class",
                      "packagePrefix": "com.live2d.cubism."
                    }
                  }
                }
                """);

        final var result = HostTableJarVerifier.verify(jars, catalog, hostSymbols, List.of(table));
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        assertEquals(2, result.versionsChecked());
        assertEquals(2, result.tablesChecked());
        assertEquals(2, result.catalogSymbolsChecked());
    }

    @Test
    void reportsTableNameSymbolKeyClassNameAndMissingVersionsOnDrift() throws Exception {
        final Map<String, Set<String>> jars = new LinkedHashMap<>();
        jars.put("5.0.00", Set.of("com/live2d/cubism/A"));
        jars.put("5.3.05", Set.of("com/live2d/cubism/A"));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.missingCatalog": { "default": "com/live2d/cubism/NoSuchCatalogClass" },
                    "cubism.nullOn5000": {
                      "default": "com/live2d/cubism/A",
                      "overrides": { "5.0.00": null }
                    }
                  }
                }
                """);
        final Path hostSymbols = writeFile("host-symbols.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "supportedSince": "5.0.00",
                  "default": ["com/live2d/cubism/A"],
                  "values": {
                    "default": {
                      "driftedValue": "com.live2d.cubism.NoSuchValueClass",
                      "driftedDescriptor": "(Lcom/live2d/cubism/NoSuchDescClass;)V",
                      "unmarkedGenerated": "dev/turboism/synthetic/MissingSynthetic"
                    }
                  }
                }
                """);
        final Path table = writeFile("drifted-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "supportedSince": "5.0.00",
                  "default": ["com/live2d/cubism/NoSuchTargetClass", "@cubism.nullOn5000"],
                  "values": {
                    "default": {
                      "driftedTargetValue": "com/live2d/cubism/NoSuchTargetValueClass"
                    }
                  }
                }
                """);

        final var result = HostTableJarVerifier.verify(jars, catalog, hostSymbols, List.of(table));
        assertFalse(result.isSuccess());
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("host-class-catalog.json [cubism.missingCatalog]"), summary);
        assertTrue(summary.contains("com/live2d/cubism/NoSuchCatalogClass"), summary);
        assertTrue(summary.contains("host-symbols.json [values.driftedValue]"), summary);
        assertTrue(summary.contains("com/live2d/cubism/NoSuchValueClass"), summary);
        assertTrue(summary.contains("host-symbols.json [values.driftedDescriptor]"), summary);
        assertTrue(summary.contains("com/live2d/cubism/NoSuchDescClass"), summary);
        assertTrue(summary.contains("host-symbols.json [values.unmarkedGenerated]"), summary);
        assertTrue(summary.contains("drifted-table.json [classes] -> com/live2d/cubism/NoSuchTargetClass"), summary);
        assertTrue(
                summary.contains(
                        "drifted-table.json [values.driftedTargetValue] -> com/live2d/cubism/NoSuchTargetValueClass"),
                summary);
        assertTrue(
                summary.contains(
                        "drifted-table.json [@cubism.nullOn5000] -> <null catalog reference> missing in [5.0.00]"),
                summary);
        assertTrue(summary.contains("[5.0.00, 5.3.05]"), summary);
    }

    @Test
    void honorsSchemaV2SupportedSinceAndSpecialPrefixAndClassResourceFormats() throws Exception {
        final Map<String, Set<String>> jars = new LinkedHashMap<>();
        jars.put("5.0.00", Set.of("com/live2d/cubism/A"));
        jars.put(
                "5.3.00",
                Set.of("com/live2d/cubism/A", "com/live2d/cubism/Only53", "com/live2d/cubism/pkg/Nested/Inner"));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path table = writeFile("since-53.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "supportedSince": "5.3.00",
                  "default": ["com/live2d/cubism/Only53"],
                  "values": {
                    "default": {
                      "resourceClass": "com/live2d/cubism/Only53.class",
                      "nestedTablePrefix": "com.live2d.cubism.pkg.Nested",
                      "trailingDotPrefix": "com.live2d.cubism.pkg."
                    }
                  }
                }
                """);

        final var result = HostTableJarVerifier.verify(jars, catalog, null, List.of(table));
        assertTrue(result.isSuccess(), result.formatFailureSummary());
    }

    @Test
    void verifiesCompoundOwnerFieldTypeAndExplicitOwnerMembersWithAsmBytecode() throws Exception {
        final byte[] holderBytes = generateClassBytes(
                "com/live2d/cubism/Holder", Map.of("d", "Lcom/live2d/cubism/Model;"), Map.of("closePanel", "(I)V"));
        final HostTableJarVerifier.ClassMembers holderMembers = HostTableJarVerifier.parseClassMembers(holderBytes);

        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of("com/live2d/cubism/Holder", "com/live2d/cubism/Model"),
                        Map.of("com/live2d/cubism/Holder", holderMembers)));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path validTable = writeFile("members-valid.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Holder"],
                  "values": {
                    "default": {
                      "staticHolder.valid": "com/live2d/cubism/Holder#d#com/live2d/cubism/Model",
                      "panelClose": "closePanel",
                      "panelClose.owner": "com/live2d/cubism/Holder",
                      "panelClose.descriptor": "(I)V",
                      "holderField": "d",
                      "holderField.owner": "com/live2d/cubism/Holder",
                      "holderField.memberKind": "field",
                      "holderField.descriptor": "Lcom/live2d/cubism/Model;"
                    }
                  }
                }
                """);

        final var validResult = HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(validTable));
        assertTrue(validResult.isSuccess(), validResult.formatFailureSummary());

        final Path brokenTable = writeFile("members-broken.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Holder"],
                  "values": {
                    "default": {
                      "staticHolder.wrongField": "com/live2d/cubism/Holder#missingField#com/live2d/cubism/Model",
                      "staticHolder.wrongType": "com/live2d/cubism/Holder#d#com/live2d/cubism/Holder",
                      "panelCloseWrongDesc": "closePanel",
                      "panelCloseWrongDesc.owner": "com/live2d/cubism/Holder",
                      "panelCloseWrongDesc.descriptor": "()V",
                      "missingMethod": "noSuchMethod",
                      "missingMethod.owner": "com/live2d/cubism/Holder",
                      "missingMethod.memberKind": "method",
                      "missingMethod.descriptor": "()V"
                    }
                  }
                }
                """);

        final var brokenResult = HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(brokenTable));
        assertFalse(brokenResult.isSuccess());
        final String summary = brokenResult.formatFailureSummary();
        assertTrue(
                summary.contains(
                        "members-broken.json [values.staticHolder.wrongField] -> com/live2d/cubism/Holder#missingField:Lcom/live2d/cubism/Model;"),
                summary);
        assertTrue(
                summary.contains(
                        "members-broken.json [values.staticHolder.wrongType] -> com/live2d/cubism/Holder#d:Lcom/live2d/cubism/Holder;"),
                summary);
        assertTrue(
                summary.contains(
                        "members-broken.json [values.panelCloseWrongDesc] -> com/live2d/cubism/Holder.closePanel()V"),
                summary);
        assertTrue(
                summary.contains(
                        "members-broken.json [values.missingMethod] -> com/live2d/cubism/Holder.noSuchMethod()V"),
                summary);
    }

    @Test
    void verifiesNoidsAndJpLive2dClassReferencesAndMixedDescriptors() throws Exception {
        final Map<String, Set<String>> jars = new LinkedHashMap<>();
        jars.put(
                "5.0.00",
                Set.of(
                        "com/live2d/cubism/A",
                        "jp/noids/framework/ID$Param",
                        "jp/noids/design/Layer",
                        "jp/live2d/type_editor/Image"));
        jars.put("5.3.05", Set.of("com/live2d/cubism/A"));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path table = writeFile("noids-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/A"],
                  "values": {
                    "default": {
                      "noidsStandalone": "jp/noids/design/Layer",
                      "jpLive2dBinary": "jp.live2d.type_editor.Image",
                      "paramTrackByIdDescriptor": "(Ljp/noids/framework/ID$Param;)Lcom/live2d/cubism/A;"
                    }
                  }
                }
                """);

        final var okResult =
                HostTableJarVerifier.verify(Map.of("5.0.00", jars.get("5.0.00")), catalog, null, List.of(table));
        assertTrue(okResult.isSuccess(), okResult.formatFailureSummary());

        final var driftResult = HostTableJarVerifier.verify(jars, catalog, null, List.of(table));
        assertFalse(driftResult.isSuccess());
        final String summary = driftResult.formatFailureSummary();
        assertTrue(
                summary.contains(
                        "noids-table.json [values.noidsStandalone] -> jp/noids/design/Layer missing in [5.3.05]"),
                summary);
        assertTrue(
                summary.contains(
                        "noids-table.json [values.jpLive2dBinary] -> jp/live2d/type_editor/Image missing in [5.3.05]"),
                summary);
        assertTrue(
                summary.contains(
                        "noids-table.json [values.paramTrackByIdDescriptor] -> jp/noids/framework/ID$Param missing in [5.3.05]"),
                summary);
    }

    @Test
    void verifiesSidecarMemberBindingsAcrossCatalogValueRefsAndVersionOverrides() throws Exception {
        final byte[] holderV1Bytes =
                generateClassBytes("com/live2d/cubism/HolderOld", Map.of("f", "I"), Map.of("a", "(I)V"));
        final byte[] holderV2Bytes =
                generateClassBytes("com/live2d/cubism/HolderNew", Map.of("f", "I"), Map.of("b", "(I)V"));
        final byte[] helperBytes = generateClassBytes("com/live2d/cubism/Helper", Map.of(), Map.of("run", "()V"));
        final byte[] shortClassBytes = generateClassBytes("b/a", Map.of("x", "I"), Map.of());

        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.0.00",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of(
                                "com/live2d/cubism/HolderOld",
                                "com/live2d/cubism/Helper",
                                "com/live2d/cubism/Helper$a",
                                "b/a"),
                        Map.of(
                                "com/live2d/cubism/HolderOld", holderV1Bytes,
                                "com/live2d/cubism/Helper", helperBytes,
                                "b/a", shortClassBytes)));
        jars.put(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of(
                                "com/live2d/cubism/HolderNew",
                                "com/live2d/cubism/Helper",
                                "com/live2d/cubism/Helper$a",
                                "b/a"),
                        Map.of(
                                "com/live2d/cubism/HolderNew", holderV2Bytes,
                                "com/live2d/cubism/Helper", helperBytes,
                                "b/a", shortClassBytes)));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.holder": {
                      "default": "com/live2d/cubism/HolderNew",
                      "overrides": { "5.0.00": "com/live2d/cubism/HolderOld" }
                    }
                  }
                }
                """);
        final Path table = writeFile("sidecar-sample.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@cubism.holder"],
                  "values": {
                    "default": {
                      "helperOwner": "com/live2d/cubism/Helper",
                      "holderField": "f",
                      "holderMethod": "b",
                      "helperMethod": "run",
                      "shortClass": "b/a",
                      "flagLiteral": "false",
                      "plainDesc": "()V",
                      "innerSuffix": "$a",
                      "pkgPrefix": "com/live2d/cubism/"
                    },
                    "overrides": {
                      "5.0.00": { "holderMethod": "a" }
                    }
                  }
                }
                """);
        final Path validSidecar = writeFile("sidecar-valid.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cubism.holder": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "field", "name": "f", "descriptor": "I" }
                      ]
                    }
                  },
                  "tables": {
                    "sidecar-sample.json": {
                      "holderField": { "owner": "@cubism.holder", "memberKind": "field", "descriptor": "I" },
                      "holderMethod": { "owner": "@cubism.holder", "memberKind": "method", "descriptor": "(I)V" },
                      "helperMethod": { "owner": "@value:helperOwner", "memberKind": "method", "descriptor": "()V" },
                      "shortClass": {
                        "kind": "class",
                        "requiredMembers": [
                          { "memberKind": "field", "name": "x", "descriptor": "I" }
                        ]
                      },
                      "flagLiteral": { "kind": "literal" },
                      "plainDesc": { "kind": "non_host_descriptor" },
                      "innerSuffix": { "kind": "class_suffix", "base": "@value:helperOwner" },
                      "pkgPrefix": { "kind": "prefix" }
                    }
                  }
                }
                """);

        final var validResult =
                HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), validSidecar);
        assertTrue(validResult.isSuccess(), validResult.formatFailureSummary());

        final Path driftedSidecar = writeFile("sidecar-drifted.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "sidecar-sample.json": {
                      "holderField": { "owner": "@cubism.holder", "memberKind": "field", "descriptor": "Z" },
                      "holderMethod": { "owner": "@cubism.holder", "memberKind": "method", "descriptor": "()V" },
                      "helperMethod": { "owner": "@value:helperOwner", "memberKind": "method", "descriptor": "()V" },
                      "shortClass": { "kind": "class" },
                      "flagLiteral": { "kind": "literal" },
                      "plainDesc": { "kind": "non_host_descriptor" },
                      "innerSuffix": { "kind": "class_suffix", "base": "@value:helperOwner" },
                      "pkgPrefix": { "kind": "prefix" }
                    }
                  }
                }
                """);

        final var driftedResult =
                HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), driftedSidecar);
        assertFalse(driftedResult.isSuccess());
        final String summary = driftedResult.formatFailureSummary();
        assertTrue(
                summary.contains("sidecar-sample.json [values.holderField] -> com/live2d/cubism/HolderOld#f:Z"),
                summary);
        assertTrue(
                summary.contains("sidecar-sample.json [values.holderMethod] -> com/live2d/cubism/HolderNew.b()V"),
                summary);
    }

    @Test
    void rejectsOrphanMetadataKeysAndUnboundObfuscatedMemberNames() throws Exception {
        final byte[] holderBytes = generateClassBytes("com/live2d/cubism/Holder", Map.of(), Map.of("a", "()V"));
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of("com/live2d/cubism/Holder"),
                        Map.of("com/live2d/cubism/Holder", HostTableJarVerifier.parseClassMembers(holderBytes))));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path table = writeFile("gate-check.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Holder"],
                  "values": {
                    "default": {
                      "orphanMeta.owner": "com/live2d/cubism/Holder",
                      "unboundObfuscated": "a"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("sidecar-empty.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "gate-check.json": {
                      "staleKey": { "kind": "literal" }
                    }
                  }
                }
                """);

        final var result = HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess());
        final String summary = result.formatFailureSummary();
        assertTrue(
                summary.contains(
                        "gate-check.json [values.orphanMeta.owner] -> <orphan metadata key: missing sibling 'orphanMeta'>"),
                summary);
        assertTrue(
                summary.contains("gate-check.json [values.unboundObfuscated] -> <unbound non-class value 'a'"),
                summary);
        assertTrue(summary.contains("gate-check.json [sidecar.staleKey] -> <stale sidecar binding"), summary);
    }

    @Test
    void offlineSidecarVerificationRejectsUnboundValuesInvalidKindsAndUnresolvedOwners() throws Exception {
        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.holder": {
                      "default": "com/live2d/cubism/Holder",
                      "overrides": { "5.0.00": null }
                    }
                  }
                }
                """);
        final Path hostSymbols = writeFile("host-symbols.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Holder"],
                  "values": {
                    "default": {
                      "knownSymbol": "com/live2d/cubism/Holder"
                    }
                  }
                }
                """);
        final Path validTable = writeFile("offline-valid.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Holder"],
                  "values": {
                    "default": {
                      "ownerClass": "com/live2d/cubism/Holder",
                      "memberViaValue": "a",
                      "memberViaHostSymbol": "b",
                      "flag": "true"
                    }
                  }
                }
                """);
        final Path validSidecar = writeFile("offline-valid-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cubism.holder": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "field", "name": "f", "descriptor": "I" }
                      ]
                    }
                  },
                  "tables": {
                    "host-symbols.json": {
                      "knownSymbol": {
                        "kind": "class",
                        "requiredMembers": [
                          { "memberKind": "field", "name": "f", "descriptor": "I" }
                        ]
                      }
                    },
                    "offline-valid.json": {
                      "memberViaValue": { "owner": "@value:ownerClass", "memberKind": "method", "descriptor": "()V" },
                      "memberViaHostSymbol": { "owner": "@hostSymbol:knownSymbol", "memberKind": "field", "descriptor": "I" },
                      "flag": { "kind": "literal" }
                    }
                  }
                }
                """);

        final var ok = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.0.00", "5.3.05"), catalog, hostSymbols, List.of(validTable), validSidecar);
        assertTrue(ok.isSuccess(), ok.formatFailureSummary());

        final Path brokenTable = writeFile("offline-broken.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Holder"],
                  "values": {
                    "default": {
                      "unboundKey": "x",
                      "badKindKey": "y",
                      "badValueOwnerKey": "z",
                      "badHostSymbolOwnerKey": "w",
                      "badCatalogOwnerKey": "q"
                    }
                  }
                }
                """);
        final Path brokenSidecar = writeFile("offline-broken-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "offline-broken.json": {
                      "badKindKey": { "kind": "unknown_kind" },
                      "badValueOwnerKey": { "owner": "@value:missingOwner", "memberKind": "method" },
                      "badHostSymbolOwnerKey": { "owner": "@hostSymbol:missingSym", "memberKind": "method" },
                      "badCatalogOwnerKey": { "owner": "@cubism.holder", "memberKind": "method" },
                      "staleKey": { "kind": "literal" }
                    },
                    "ghost-table.json": {
                      "x": { "kind": "literal" }
                    }
                  }
                }
                """);

        final var failed = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.0.00", "5.3.05"), catalog, hostSymbols, List.of(brokenTable), brokenSidecar);
        assertFalse(failed.isSuccess());
        final String summary = failed.formatFailureSummary();
        assertTrue(
                summary.contains("offline-broken.json [values.unboundKey] -> <unbound non-class value 'x'"), summary);
        assertTrue(
                summary.contains("offline-broken.json [values.badKindKey] -> <invalid sidecar kind 'unknown_kind'>"),
                summary);
        assertTrue(
                summary.contains(
                        "offline-broken.json [values.badValueOwnerKey] -> <unresolved sidecar owner '@value:missingOwner'>"),
                summary);
        assertTrue(
                summary.contains(
                        "offline-broken.json [values.badHostSymbolOwnerKey] -> <unresolved sidecar owner '@hostSymbol:missingSym'>"),
                summary);
        assertTrue(
                summary.contains(
                        "offline-broken.json [values.badCatalogOwnerKey] -> <unresolved sidecar owner '@cubism.holder'> missing in [5.0.00]"),
                summary);
        assertTrue(summary.contains("offline-broken.json [sidecar.staleKey] -> <stale sidecar binding"), summary);
        assertTrue(summary.contains("ghost-table.json [sidecar] -> <stale sidecar table"), summary);
    }

    @Test
    void rejectsUnlinkedSameTableDescriptorKeysInOfflineAndJarVerification() throws Exception {
        final byte[] holderBytes = generateClassBytes("com/live2d/cubism/Holder", Map.of(), Map.of("a", "(I)V"));
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of("com/live2d/cubism/Holder"),
                        Map.of("com/live2d/cubism/Holder", HostTableJarVerifier.parseClassMembers(holderBytes))));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path table = writeFile("sibling-desc.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Holder"],
                  "values": {
                    "default": {
                      "holderOwner": "com/live2d/cubism/Holder",
                      "zoomMethod": "a",
                      "zoomDescriptor": "(I)V",
                      "helperName": "a",
                      "helperDesc": "(I)V"
                    }
                  }
                }
                """);
        final Path unlinkedSidecar = writeFile("sibling-unlinked-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "sibling-desc.json": {
                      "zoomMethod": { "owner": "@value:holderOwner", "memberKind": "method" },
                      "zoomDescriptor": { "kind": "non_host_descriptor" },
                      "helperName": { "owner": "@value:holderOwner", "memberKind": "method" },
                      "helperDesc": { "kind": "non_host_descriptor" }
                    }
                  }
                }
                """);

        final var offlineFailed = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), unlinkedSidecar);
        assertFalse(offlineFailed.isSuccess());
        final String offlineSummary = offlineFailed.formatFailureSummary();
        assertTrue(offlineSummary.contains("sibling-desc.json [values.zoomMethod]"), offlineSummary);
        assertTrue(offlineSummary.contains("zoomDescriptor"), offlineSummary);
        assertTrue(offlineSummary.contains("sibling-desc.json [values.helperName]"), offlineSummary);
        assertTrue(offlineSummary.contains("helperDesc"), offlineSummary);

        final var jarFailed =
                HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), unlinkedSidecar);
        assertFalse(jarFailed.isSuccess());
        final String jarSummary = jarFailed.formatFailureSummary();
        assertTrue(jarSummary.contains("sibling-desc.json [values.zoomMethod]"), jarSummary);
        assertTrue(jarSummary.contains("sibling-desc.json [values.helperName]"), jarSummary);

        final Path linkedSidecar = writeFile("sibling-linked-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "sibling-desc.json": {
                      "zoomMethod": { "owner": "@value:holderOwner", "memberKind": "method", "descriptor": "@value:zoomDescriptor" },
                      "zoomDescriptor": { "kind": "non_host_descriptor" },
                      "helperName": { "owner": "@value:holderOwner", "memberKind": "method", "descriptor": "@value:helperDesc" },
                      "helperDesc": { "kind": "non_host_descriptor" }
                    }
                  }
                }
                """);

        final var offlineOk = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), linkedSidecar);
        assertTrue(offlineOk.isSuccess(), offlineOk.formatFailureSummary());
        assertTrue(offlineOk.missingDescriptorMembers().isEmpty());

        final var jarOk = HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), linkedSidecar);
        assertTrue(jarOk.isSuccess(), jarOk.formatFailureSummary());
        assertTrue(jarOk.missingDescriptorMembers().isEmpty());
    }

    @Test
    void enforcesBidirectionalDescriptorBaselineRatchetAndAnnotatesHighRiskOverloads() throws Exception {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/cubism/Overloaded", null, "java/lang/Object", null);
        for (final String desc : List.of("()V", "(I)V", "(II)V")) {
            final var mv = writer.visitMethod(Opcodes.ACC_PUBLIC, "a", desc, null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 3);
            mv.visitEnd();
        }
        final var single = writer.visitMethod(Opcodes.ACC_PUBLIC, "uniqueMethod", "()V", null, null);
        single.visitCode();
        single.visitInsn(Opcodes.RETURN);
        single.visitMaxs(0, 1);
        single.visitEnd();
        writer.visitEnd();

        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of("com/live2d/cubism/Overloaded"),
                        Map.of(
                                "com/live2d/cubism/Overloaded",
                                HostTableJarVerifier.parseClassMembers(writer.toByteArray()))));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path table = writeFile("ratchet-sample.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Overloaded"],
                  "values": {
                    "default": {
                      "ownerClass": "com/live2d/cubism/Overloaded",
                      "overloadedShortMethod": "a",
                      "uniqueUnboundMethod": "uniqueMethod"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("ratchet-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "ratchet-sample.json": {
                      "overloadedShortMethod": { "owner": "@value:ownerClass", "memberKind": "method" },
                      "uniqueUnboundMethod": { "owner": "@value:ownerClass", "memberKind": "method", "descriptor": "()V" }
                    }
                  }
                }
                """);

        final var result = HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected member binding omitting descriptor to fail verification");
        assertTrue(
                result.formatFailureSummary().contains("missing required JVM descriptor"),
                result.formatFailureSummary());
        assertEquals(Set.of("ratchet-sample.json#overloadedShortMethod"), result.missingDescriptorMembers());
        assertEquals(1, result.highRiskOverloads().size());
        final var risk = result.highRiskOverloads().get(0);
        assertEquals("ratchet-sample.json#overloadedShortMethod", risk.entryId());
        assertEquals(3, risk.maxOverloadCount());
        assertTrue(risk.shortObfuscatedName());
        assertTrue(result.formatOverloadRiskSummary(5).contains("overloads=3"), result.formatOverloadRiskSummary(5));

        final Path matchingBaseline = writeFile("baseline-match.json", """
                {
                  "format": "turboism.host-table-descriptor-coverage-baseline/v1",
                  "schemaVersion": 1,
                  "missingDescriptorMembers": ["ratchet-sample.json#overloadedShortMethod"]
                }
                """);
        final var matchCheck = HostTableJarVerifier.verifyDescriptorBaseline(result, matchingBaseline);
        assertTrue(matchCheck.isSuccess(), matchCheck.formatFailureSummary());

        final Path emptyBaseline = writeFile("baseline-empty.json", """
                {
                  "format": "turboism.host-table-descriptor-coverage-baseline/v1",
                  "schemaVersion": 1,
                  "missingDescriptorMembers": []
                }
                """);
        final var newEntryCheck = HostTableJarVerifier.verifyDescriptorBaseline(result, emptyBaseline);
        assertFalse(newEntryCheck.isSuccess());
        assertEquals(
                Set.of("ratchet-sample.json#overloadedShortMethod"),
                newEntryCheck.unexpectedMissingDescriptorMembers());
        assertTrue(
                newEntryCheck.formatFailureSummary().contains("[overloads=3, short-obfuscated]"),
                newEntryCheck.formatFailureSummary());

        final Path staleBaseline = writeFile("baseline-stale.json", """
                {
                  "format": "turboism.host-table-descriptor-coverage-baseline/v1",
                  "schemaVersion": 1,
                  "missingDescriptorMembers": [
                    "ratchet-sample.json#overloadedShortMethod",
                    "ratchet-sample.json#uniqueUnboundMethod"
                  ]
                }
                """);
        final var staleCheck = HostTableJarVerifier.verifyDescriptorBaseline(result, staleBaseline);
        assertFalse(staleCheck.isSuccess());
        assertEquals(Set.of("ratchet-sample.json#uniqueUnboundMethod"), staleCheck.staleBaselineEntries());
        assertTrue(
                staleCheck.formatFailureSummary().contains("Stale missingDescriptorMembers baseline entries"),
                staleCheck.formatFailureSummary());
    }

    @Test
    void multiJarInventoryMergesPrimaryAndCompanionJarsWithPrimaryPrecedenceAndMultiOwnerChecks() throws Exception {
        final Path primaryJar = writeJar(
                "Live2D_Cubism.jar",
                Map.of(
                        "com/live2d/type/CRect",
                        generateClassBytes(
                                "com/live2d/type/CRect", Map.of(), Map.of("getCenter", "()Lcom/live2d/type/CPoint;")),
                        "com/live2d/shared/Collision",
                        generateClassBytes("com/live2d/shared/Collision", Map.of(), Map.of("fromPrimary", "()V"))));
        final Path companionJar = writeJar(
                "Live2DCubismCore.jar",
                Map.of(
                        "com/live2d/sdk/cubism/core/CubismModel",
                        generateClassBytes(
                                "com/live2d/sdk/cubism/core/CubismModel",
                                Map.of(),
                                Map.of("getDrawableViews", "()[Lcom/live2d/sdk/cubism/core/CubismDrawableView;")),
                        "com/live2d/sdk/cubism/core/CubismDrawableView",
                        generateClassBytes(
                                "com/live2d/sdk/cubism/core/CubismDrawableView",
                                Map.of(),
                                Map.of("getId", "()Ljava/lang/String;")),
                        "com/live2d/sdk/cubism/core/CubismPartView",
                        generateClassBytes(
                                "com/live2d/sdk/cubism/core/CubismPartView",
                                Map.of(),
                                Map.of("getId", "()Ljava/lang/String;")),
                        "com/live2d/shared/Collision",
                        generateClassBytes("com/live2d/shared/Collision", Map.of(), Map.of("fromCompanion", "()V"))));

        final Path catalog = writeFile("multi-jar-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path table = writeFile("multi-jar-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/type/CRect"],
                  "values": {
                    "default": {
                      "rectGetCenterMethod": "getCenter",
                      "coreModelDrawableViewsGetter": "getDrawableViews",
                      "coreItemGetIdMethod": "getId",
                      "collisionPrimaryMethod": "fromPrimary"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("multi-jar-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "multi-jar-table.json": {
                      "rectGetCenterMethod": {
                        "kind": "member",
                        "owner": "com/live2d/type/CRect",
                        "memberKind": "method",
                        "descriptor": "()Lcom/live2d/type/CPoint;"
                      },
                      "coreModelDrawableViewsGetter": {
                        "kind": "member",
                        "owner": "com/live2d/sdk/cubism/core/CubismModel",
                        "memberKind": "method",
                        "descriptor": "()[Lcom/live2d/sdk/cubism/core/CubismDrawableView;"
                      },
                      "coreItemGetIdMethod": {
                        "kind": "member",
                        "owners": [
                          "com/live2d/sdk/cubism/core/CubismDrawableView",
                          "com/live2d/sdk/cubism/core/CubismPartView"
                        ],
                        "memberKind": "method",
                        "descriptor": "()Ljava/lang/String;"
                      },
                      "collisionPrimaryMethod": {
                        "kind": "member",
                        "owner": "com/live2d/shared/Collision",
                        "memberKind": "method",
                        "descriptor": "()V"
                      }
                    }
                  }
                }
                """);

        try (HostTableJarVerifier.JarInventory combined =
                HostTableJarVerifier.JarInventory.fromJars(List.of(primaryJar, companionJar))) {
            final var passed = HostTableJarVerifier.verifyInventories(
                    Map.of("5.3.05", combined), catalog, null, List.of(table), sidecar);
            assertTrue(passed.isSuccess(), passed.formatFailureSummary());
        }

        // Without companion JAR, companion classes fail cleanly
        try (HostTableJarVerifier.JarInventory primaryOnly = HostTableJarVerifier.JarInventory.fromJar(primaryJar)) {
            final var missingCompanion = HostTableJarVerifier.verifyInventories(
                    Map.of("5.3.05", primaryOnly), catalog, null, List.of(table), sidecar);
            assertFalse(missingCompanion.isSuccess());
            final String summary = missingCompanion.formatFailureSummary();
            assertTrue(summary.contains("com/live2d/sdk/cubism/core/CubismModel"), summary);
            assertTrue(summary.contains("com/live2d/sdk/cubism/core/CubismDrawableView"), summary);
            assertTrue(summary.contains("com/live2d/sdk/cubism/core/CubismPartView"), summary);
        }

        // Signature drift on one owner in multi-owner binding fails accurately
        final Path driftedCompanionJar = writeJar(
                "Live2DCubismCore-drifted.jar",
                Map.of(
                        "com/live2d/sdk/cubism/core/CubismModel",
                        generateClassBytes(
                                "com/live2d/sdk/cubism/core/CubismModel",
                                Map.of(),
                                Map.of("getDrawableViews", "()[Lcom/live2d/sdk/cubism/core/CubismDrawableView;")),
                        "com/live2d/sdk/cubism/core/CubismDrawableView",
                        generateClassBytes(
                                "com/live2d/sdk/cubism/core/CubismDrawableView",
                                Map.of(),
                                Map.of("getId", "()Ljava/lang/String;")),
                        "com/live2d/sdk/cubism/core/CubismPartView",
                        generateClassBytes(
                                "com/live2d/sdk/cubism/core/CubismPartView", Map.of(), Map.of("getId", "()I"))));
        try (HostTableJarVerifier.JarInventory drifted =
                HostTableJarVerifier.JarInventory.fromJars(List.of(primaryJar, driftedCompanionJar))) {
            final var failed = HostTableJarVerifier.verifyInventories(
                    Map.of("5.3.05", drifted), catalog, null, List.of(table), sidecar);
            assertFalse(failed.isSuccess());
            final String summary = failed.formatFailureSummary();
            assertTrue(
                    summary.contains("com/live2d/sdk/cubism/core/CubismPartView.getId()Ljava/lang/String;"), summary);
        }
    }

    @Test
    void offlineGateForbidsNonBooleanLiteralOnMemberLikeKeysAndRequiresReasonForExternalMember() throws Exception {
        final Path catalog = writeFile("anti-escape-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path table = writeFile("anti-escape-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "hasFeatureMethod": "true",
                      "escapedMethod": "getSecret",
                      "escapedGetter": "getThing",
                      "escapedSetter": "setThing",
                      "escapedField": "secretField",
                      "validExternalField": "INSTANCE",
                      "reasonlessExternalField": "INSTANCE"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("anti-escape-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "anti-escape-table.json": {
                      "hasFeatureMethod": { "kind": "literal" },
                      "escapedMethod": { "kind": "literal" },
                      "escapedGetter": { "kind": "literal" },
                      "escapedSetter": { "kind": "literal" },
                      "escapedField": { "kind": "literal" },
                      "validExternalField": {
                        "kind": "external_member",
                        "reason": "External stdlib singleton"
                      },
                      "reasonlessExternalField": {
                        "kind": "external_member"
                      }
                    }
                  }
                }
                """);

        final var result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess());
        final String summary = result.formatFailureSummary();
        assertFalse(summary.contains("hasFeatureMethod"), summary);
        assertFalse(summary.contains("validExternalField"), summary);
        assertTrue(summary.contains("values.escapedMethod") && summary.contains("forbidden literal binding"), summary);
        assertTrue(summary.contains("values.escapedGetter") && summary.contains("forbidden literal binding"), summary);
        assertTrue(summary.contains("values.escapedSetter") && summary.contains("forbidden literal binding"), summary);
        assertTrue(summary.contains("values.escapedField") && summary.contains("forbidden literal binding"), summary);
        assertTrue(
                summary.contains("values.reasonlessExternalField")
                        && summary.contains("external_member binding requires non-blank 'reason'"),
                summary);
    }

    @Test
    void verifiesClassSuffixAcrossBaseReferencesAndDetectsCrossVersionDrift() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.0.00",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of(
                                "com/live2d/cubism/ui/Q",
                                "com/live2d/cubism/ui/Q$b",
                                "com/live2d/cubism/param/k",
                                "com/live2d/cubism/param/k$b",
                                "com/live2d/cubism/atlas/b/a/a",
                                "com/live2d/cubism/sym/Host",
                                "com/live2d/cubism/sym/Host$a"),
                        Map.of(
                                "com/live2d/cubism/param/k",
                                generateClassBytes("com/live2d/cubism/param/k", Map.of("id", "I"), Map.of()),
                                "com/live2d/cubism/ui/Q",
                                generateClassBytes("com/live2d/cubism/ui/Q", Map.of("id", "I"), Map.of()))));
        jars.put(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of(
                                "com/live2d/cubism/ui/ac",
                                "com/live2d/cubism/ui/ac$b",
                                "com/live2d/cubism/param/s",
                                "com/live2d/cubism/param/s$b",
                                "com/live2d/cubism/atlas/b/a/a",
                                "com/live2d/cubism/sym/Host",
                                "com/live2d/cubism/sym/Host$a"),
                        Map.of(
                                "com/live2d/cubism/param/s",
                                generateClassBytes("com/live2d/cubism/param/s", Map.of("id", "I"), Map.of()),
                                "com/live2d/cubism/ui/ac",
                                generateClassBytes("com/live2d/cubism/ui/ac", Map.of("id", "I"), Map.of()))));

        final Path catalog = writeFile("class-suffix-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.param.owner": {
                      "default": "com/live2d/cubism/param/s",
                      "overrides": { "5.0.00": "com/live2d/cubism/param/k" }
                    },
                    "cubism.ui.owner": {
                      "default": "com/live2d/cubism/ui/ac",
                      "overrides": { "5.0.00": "com/live2d/cubism/ui/Q" }
                    }
                  }
                }
                """);
        final Path hostSymbols = writeFile("host-symbols.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/sym/Host"],
                  "values": {
                    "default": {
                      "baseHost": "com.live2d.cubism.sym.Host"
                    }
                  }
                }
                """);
        final Path table = writeFile("class-suffix-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@cubism.ui.owner"],
                  "values": {
                    "default": {
                      "owner": "com/live2d/cubism/ui/ac",
                      "contextSuffix": "$b",
                      "highlightSuffix": "$b",
                      "relPath": "b/a/a",
                      "hostSymSuffix": "$a"
                    },
                    "overrides": {
                      "5.0.00": { "owner": "com/live2d/cubism/ui/Q" }
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("class-suffix-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cubism.param.owner": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "field", "name": "id", "descriptor": "I" }
                      ]
                    },
                    "cubism.ui.owner": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "field", "name": "id", "descriptor": "I" }
                      ]
                    }
                  },
                  "tables": {
                    "host-symbols.json": {},
                    "class-suffix-table.json": {
                      "contextSuffix": { "kind": "class_suffix", "base": "@cubism.ui.owner" },
                      "highlightSuffix": { "kind": "class_suffix", "base": "@cubism.param.owner" },
                      "relPath": { "kind": "class_suffix", "base": "com/live2d/cubism/atlas/" },
                      "hostSymSuffix": { "kind": "class_suffix", "base": "@hostSymbol:baseHost" }
                    }
                  }
                }
                """);

        final var offlineOk = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.0.00", "5.3.05"), catalog, hostSymbols, List.of(table), sidecar);
        assertTrue(offlineOk.isSuccess(), offlineOk.formatFailureSummary());

        final var jarOk = HostTableJarVerifier.verifyInventories(jars, catalog, hostSymbols, List.of(table), sidecar);
        assertTrue(jarOk.isSuccess(), jarOk.formatFailureSummary());

        // Tamper suffix ($b -> $z) and relative path (b/a/a -> b/a/z) -> both fail in JAR verification
        final Path tamperedTable = writeFile("class-suffix-tampered.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@cubism.ui.owner"],
                  "values": {
                    "default": {
                      "owner": "com/live2d/cubism/ui/ac",
                      "contextSuffix": "$z",
                      "relPath": "b/a/z"
                    },
                    "overrides": {
                      "5.0.00": { "owner": "com/live2d/cubism/ui/Q" }
                    }
                  }
                }
                """);
        final Path tamperedSidecar = writeFile("class-suffix-tampered-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cubism.param.owner": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "field", "name": "id", "descriptor": "I" }
                      ]
                    },
                    "cubism.ui.owner": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "field", "name": "id", "descriptor": "I" }
                      ]
                    }
                  },
                  "tables": {
                    "class-suffix-tampered.json": {
                      "contextSuffix": { "kind": "class_suffix", "base": "@cubism.ui.owner" },
                      "relPath": { "kind": "class_suffix", "base": "com/live2d/cubism/atlas/" }
                    }
                  }
                }
                """);
        final var driftResult = HostTableJarVerifier.verifyInventories(
                jars, catalog, hostSymbols, List.of(tamperedTable), tamperedSidecar);
        assertFalse(driftResult.isSuccess());
        final String summary = driftResult.formatFailureSummary();
        assertTrue(summary.contains("com/live2d/cubism/ui/Q$z"), summary);
        assertTrue(summary.contains("com/live2d/cubism/ui/ac$z"), summary);
        assertTrue(summary.contains("com/live2d/cubism/atlas/b/a/z"), summary);

        // Missing or unresolved base fails offline verification
        final Path brokenOfflineSidecar = writeFile("class-suffix-broken-offline.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "class-suffix-tampered.json": {
                      "contextSuffix": { "kind": "class_suffix" },
                      "relPath": { "kind": "class_suffix", "base": "@value:noSuchKey" }
                    }
                  }
                }
                """);
        final var offlineFailed = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, hostSymbols, List.of(tamperedTable), brokenOfflineSidecar);
        assertFalse(offlineFailed.isSuccess());
        assertTrue(offlineFailed.formatFailureSummary().contains("<unresolved sidecar base 'null'>"));
        assertTrue(offlineFailed.formatFailureSummary().contains("<unresolved sidecar base '@value:noSuchKey'>"));
    }

    @Test
    void verifiesDescriptorFragmentWithAsmAndDetectsMismatch() throws Exception {
        final byte[] graphBytes = generateClassBytes(
                "com/live2d/cubism/GraphEditor", Map.of("Companion", "Lcom/live2d/cubism/GraphEditor$g;"), Map.of());
        final byte[] collectionBytes = generateClassBytes(
                "com/live2d/graphics3d/tri/k",
                Map.of(),
                Map.of(
                        "a", "(Lcom/live2d/graphics3d/tri/j;)Z",
                        "<init>", "(Lcom/live2d/graphics3d/tri/TriPoint;)V"));
        final byte[] menuBytes = generateClassBytes(
                "com/live2d/cubism/ui/ac", Map.of(), Map.of("a", "(Lcom/live2d/cubism/ui/ac$b;II)V"));

        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of(
                                "com/live2d/cubism/GraphEditor",
                                "com/live2d/graphics3d/tri/k",
                                "com/live2d/cubism/ui/ac"),
                        Map.of(
                                "com/live2d/cubism/GraphEditor",
                                graphBytes,
                                "com/live2d/graphics3d/tri/k",
                                collectionBytes,
                                "com/live2d/cubism/ui/ac",
                                menuBytes)));

        final Path catalog = writeFile("frag-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "graphics3d.tri.k": { "default": "com/live2d/graphics3d/tri/k" },
                    "cubism.ui.ac": { "default": "com/live2d/cubism/ui/ac" }
                  }
                }
                """);
        final Path table = writeFile("frag-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/GraphEditor"],
                  "values": {
                    "default": {
                      "collection": "com/live2d/graphics3d/tri/k",
                      "menuOwner": "com/live2d/cubism/ui/ac",
                      "companionDescSuffix": "$g;",
                      "appendCall": ".a(L",
                      "initCall": "k.<init>(L",
                      "methodDescSuffix": "II)V"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("frag-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "graphics3d.tri.k": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "a" }
                      ]
                    },
                    "cubism.ui.ac": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "a" }
                      ]
                    }
                  },
                  "tables": {
                    "frag-table.json": {
                      "companionDescSuffix": {
                        "kind": "descriptor_fragment",
                        "owner": "com/live2d/cubism/GraphEditor",
                        "memberKind": "field"
                      },
                      "appendCall": {
                        "kind": "descriptor_fragment",
                        "owner": "@graphics3d.tri.k",
                        "memberKind": "method"
                      },
                      "initCall": {
                        "kind": "descriptor_fragment",
                        "owner": "@graphics3d.tri.k",
                        "memberKind": "method"
                      },
                      "methodDescSuffix": {
                        "kind": "descriptor_fragment",
                        "owner": "@cubism.ui.ac",
                        "memberKind": "method"
                      }
                    }
                  }
                }
                """);

        final var offlineOk = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertTrue(offlineOk.isSuccess(), offlineOk.formatFailureSummary());

        final var jarOk = HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), sidecar);
        assertTrue(jarOk.isSuccess(), jarOk.formatFailureSummary());

        // Tamper fragments -> ASM verification fails accurately
        final Path tamperedTable = writeFile("frag-tampered.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/GraphEditor"],
                  "values": {
                    "default": {
                      "collection": "com/live2d/graphics3d/tri/k",
                      "companionDescSuffix": "$z;",
                      "appendCall": ".z(L"
                    }
                  }
                }
                """);
        final Path tamperedSidecar = writeFile("frag-tampered-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "graphics3d.tri.k": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "a" }
                      ]
                    },
                    "cubism.ui.ac": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "a" }
                      ]
                    }
                  },
                  "tables": {
                    "frag-tampered.json": {
                      "companionDescSuffix": {
                        "kind": "descriptor_fragment",
                        "owner": "com/live2d/cubism/GraphEditor",
                        "memberKind": "field"
                      },
                      "appendCall": {
                        "kind": "descriptor_fragment",
                        "owner": "@graphics3d.tri.k",
                        "memberKind": "method"
                      }
                    }
                  }
                }
                """);
        final var failed =
                HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(tamperedTable), tamperedSidecar);
        assertFalse(failed.isSuccess());
        final String summary = failed.formatFailureSummary();
        assertTrue(summary.contains("com/live2d/cubism/GraphEditor<descriptor_fragment:$z;>"), summary);
        assertTrue(summary.contains("com/live2d/graphics3d/tri/k<descriptor_fragment:.z(L>"), summary);
    }

    @Test
    void strictPrefixRejectsObfuscatedFragmentsAndVerifiesMatchingJarClasses() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClasses(Set.of(
                        "com/live2d/cubism/view/context/Sample",
                        "com/live2d/cubism/view/palette/parts/CPartsTreeTable/a")));

        final Path catalog = writeFile("prefix-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path validTable = writeFile("prefix-valid.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "appearanceSettingsPackage": "com/live2d/cubism/view/context/",
                      "buildTreeDescPrefix": "()Lcom/live2d/cubism/view/palette/parts/CPartsTreeTable/"
                    }
                  }
                }
                """);
        final Path validSidecar = writeFile("prefix-valid-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "prefix-valid.json": {
                      "appearanceSettingsPackage": { "kind": "prefix" },
                      "buildTreeDescPrefix": { "kind": "prefix" }
                    }
                  }
                }
                """);
        assertTrue(HostTableJarVerifier.verifySidecarBindingsOffline(
                        List.of("5.3.05"), catalog, null, List.of(validTable), validSidecar)
                .isSuccess());
        assertTrue(HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(validTable), validSidecar)
                .isSuccess());

        // Missing classes under valid package prefix fails JAR check
        final Map<String, HostTableJarVerifier.JarInventory> emptyJar =
                Map.of("5.3.05", HostTableJarVerifier.JarInventory.fromClasses(Set.of("com/live2d/cubism/Other")));
        final var missingPrefixHit =
                HostTableJarVerifier.verifyInventories(emptyJar, catalog, null, List.of(validTable), validSidecar);
        assertFalse(missingPrefixHit.isSuccess());
        assertTrue(missingPrefixHit.formatFailureSummary().contains("com/live2d/cubism/view/context/*"));
        assertTrue(missingPrefixHit
                .formatFailureSummary()
                .contains("com/live2d/cubism/view/palette/parts/CPartsTreeTable/*"));

        // Obfuscated fragments with '$' or single-letter segments fail both offline and JAR checks
        final Path illegalTable = writeFile("prefix-illegal.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "innerSuffix": "$a",
                      "singleChar": "h",
                      "shortRel": "b/a/a",
                      "obfPackage": "com/live2d/cubism/a/",
                      "methodFrag": ".a(L"
                    }
                  }
                }
                """);
        final Path illegalSidecar = writeFile("prefix-illegal-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "prefix-illegal.json": {
                      "innerSuffix": { "kind": "prefix" },
                      "singleChar": { "kind": "prefix" },
                      "shortRel": { "kind": "prefix" },
                      "obfPackage": { "kind": "prefix" },
                      "methodFrag": { "kind": "prefix" }
                    }
                  }
                }
                """);
        final var offlineRejected = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(illegalTable), illegalSidecar);
        assertFalse(offlineRejected.isSuccess());
        final String offlineSummary = offlineRejected.formatFailureSummary();
        assertTrue(offlineSummary.contains("values.innerSuffix") && offlineSummary.contains("invalid prefix binding"));
        assertTrue(offlineSummary.contains("values.singleChar") && offlineSummary.contains("invalid prefix binding"));
        assertTrue(offlineSummary.contains("values.shortRel") && offlineSummary.contains("invalid prefix binding"));
        assertTrue(offlineSummary.contains("values.obfPackage") && offlineSummary.contains("invalid prefix binding"));
        assertTrue(offlineSummary.contains("values.methodFrag") && offlineSummary.contains("invalid prefix binding"));
    }

    @Test
    void verifiesExternalizedSharedDrawablePanelClassAndWrapperField() throws Exception {
        final byte[] panelBytes = generateClassBytes(
                "com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper$b",
                Map.of("b", "Lcom/live2d/graphics3d/view/glWrapper/GLJPanelWrapper;"),
                Map.of());
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper$b"),
                        Map.of("com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper$b", panelBytes)));

        final Path catalog = writeFile("glj-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "graphics3d.view.glWrapper.GLJPanelWrapper.b": {
                      "default": "com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper$b"
                    }
                  }
                }
                """);
        final Path hostSymbols = writeFile("host-symbols-glj.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "sharedDrawable.panelClass": "com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper$b",
                      "sharedDrawable.wrapper": "b"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("glj-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "graphics3d.view.glWrapper.GLJPanelWrapper.b": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        {
                          "memberKind": "field",
                          "name": "b",
                          "descriptor": "Lcom/live2d/graphics3d/view/glWrapper/GLJPanelWrapper;"
                        }
                      ]
                    }
                  },
                  "tables": {
                    "host-symbols-glj.json": {
                      "sharedDrawable.wrapper": {
                        "owner": "@graphics3d.view.glWrapper.GLJPanelWrapper.b",
                        "memberKind": "field",
                        "descriptor": "Lcom/live2d/graphics3d/view/glWrapper/GLJPanelWrapper;"
                      }
                    }
                  }
                }
                """);

        assertTrue(HostTableJarVerifier.verifyInventories(jars, catalog, hostSymbols, List.of(), sidecar)
                .isSuccess());

        // Tamper GLJPanelWrapper$b -> GLJPanelWrapper$z fails both class and field binding
        final Path tamperedHostSymbols = writeFile("host-symbols-glj-tampered.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "sharedDrawable.panelClass": "com.live2d.graphics3d.view.glWrapper.GLJPanelWrapper$z",
                      "sharedDrawable.wrapper": "b"
                    }
                  }
                }
                """);
        final Path tamperedSidecar = writeFile("glj-tampered-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "host-symbols-glj-tampered.json": {
                      "sharedDrawable.wrapper": {
                        "owner": "@value:sharedDrawable.panelClass",
                        "memberKind": "field",
                        "descriptor": "Lcom/live2d/graphics3d/view/glWrapper/GLJPanelWrapper;"
                      }
                    }
                  }
                }
                """);
        final var failed =
                HostTableJarVerifier.verifyInventories(jars, catalog, tamperedHostSymbols, List.of(), tamperedSidecar);
        assertFalse(failed.isSuccess());
        final String summary = failed.formatFailureSummary();
        assertTrue(
                summary.contains(
                        "values.sharedDrawable.panelClass] -> com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper$z"),
                summary);
        assertTrue(
                summary.contains(
                        "values.sharedDrawable.wrapper] -> com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper$z"),
                summary);
    }

    @Test
    void classSemanticIdentityContractsRejectCrossVersionCollisions() throws Exception {
        final Path catalog = writeFile("catalog-semantic.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "ui.window.y": {
                      "default": "com/live2d/ui/window/y"
                    },
                    "cubism.appCtrlImpl.ar": {
                      "default": "com/live2d/cubism/appCtrlImpl/ar"
                    }
                  }
                }
                """);
        final Path table = writeFile("semantic-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@ui.window.y"],
                  "values": {
                    "default": {
                      "dialogClass": "com/live2d/cubism/doc/modeling/ui/viewer/physics/cU",
                      "appControllerClass": "com/live2d/cubism/appCtrlImpl/ar",
                      "appControllerSingletonField": "a",
                      "bezierKeyClass": "com/live2d/cubism/doc/model/extension/warpBezier/d",
                      "tableModelClass": "com/live2d/cubism/view/palette/parts/CPartsTreeTable/a",
                      "interfaceBearingClass": "com/live2d/util/B"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("semantic-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "ui.window.y": {
                      "expectedSuperName": "com/live2d/ui/window/V",
                      "requiredMembers": [
                        {
                          "memberKind": "method",
                          "name": "e",
                          "descriptor": "()Ljavax/swing/JDialog;"
                        }
                      ]
                    },
                    "cubism.appCtrlImpl.ar": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredConstructors": ["()V"],
                      "requiredMembers": [
                        {
                          "memberKind": "method",
                          "name": "aA",
                          "descriptor": "(Lcom/live2d/cubism/CEAppCtrl;)V"
                        }
                      ]
                    }
                  },
                  "tables": {
                    "semantic-table.json": {
                      "dialogClass": {
                        "kind": "class",
                        "allowedSuperNames": ["com/live2d/cubism/doc/modeling/ui/viewer/physics/bG"],
                        "requiredMembers": [
                          {
                            "memberKind": "method",
                            "name": "l",
                            "descriptor": "()Lcom/live2d/ui/control/CCheckBox;"
                          }
                        ]
                      },
                      "appControllerClass": {
                        "kind": "class",
                        "expectedSuperName": "java/lang/Object",
                        "requiredConstructors": ["()V"],
                        "requiredMembers": [
                          {
                            "memberKind": "method",
                            "name": "aA",
                            "descriptor": "(Lcom/live2d/cubism/CEAppCtrl;)V"
                          }
                        ]
                      },
                      "appControllerSingletonField": {
                        "owner": "@cubism.appCtrlImpl.ar",
                        "memberKind": "field",
                        "descriptor": "Lcom/live2d/cubism/appCtrlImpl/ar;"
                      },
                      "bezierKeyClass": {
                        "kind": "class",
                        "expectedSuperName": "java/lang/Object",
                        "requiredConstructors": ["(IIIIII)V"]
                      },
                      "tableModelClass": {
                        "kind": "class",
                        "expectedSuperName": "com/live2d/ui/treeTable/b"
                      },
                      "interfaceBearingClass": {
                        "kind": "class",
                        "expectedSuperName": "java/lang/Object",
                        "requiredInterfaces": ["java/io/Serializable"]
                      }
                    }
                  }
                }
                """);

        // 1. Colliding synthetic bytecode: every class name exists, but every class is a wrong role.
        final Map<String, byte[]> collidingBytecode = Map.of(
                "com/live2d/ui/window/y",
                generateClassBytesWithStructure("com/live2d/ui/window/y", "java/lang/Enum", null, Map.of(), Map.of()),
                "com/live2d/cubism/doc/modeling/ui/viewer/physics/cU",
                generateClassBytesWithStructure(
                        "com/live2d/cubism/doc/modeling/ui/viewer/physics/cU",
                        "javax/swing/table/DefaultTableCellRenderer",
                        null,
                        Map.of(),
                        Map.of()),
                "com/live2d/cubism/appCtrlImpl/ar",
                generateClassBytesWithStructure(
                        "com/live2d/cubism/appCtrlImpl/ar",
                        "kotlin/jvm/internal/Lambda",
                        null,
                        Map.of("a", "Ljava/lang/Object;"),
                        Map.of("<init>", "(Ljava/lang/Object;)V")),
                "com/live2d/cubism/doc/model/extension/warpBezier/d",
                generateClassBytesWithStructure(
                        "com/live2d/cubism/doc/model/extension/warpBezier/d",
                        "java/lang/Object",
                        null,
                        Map.of(),
                        Map.of("<init>", "()V")),
                "com/live2d/cubism/view/palette/parts/CPartsTreeTable/a",
                generateClassBytesWithStructure(
                        "com/live2d/cubism/view/palette/parts/CPartsTreeTable/a",
                        "com/live2d/ui/treeTable/c",
                        null,
                        Map.of(),
                        Map.of()),
                "com/live2d/util/B",
                generateClassBytesWithStructure("com/live2d/util/B", "java/lang/Object", null, Map.of(), Map.of()));

        final var failed = HostTableJarVerifier.verifyInventories(
                Map.of(
                        "5.0.00",
                        HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                                collidingBytecode.keySet(), collidingBytecode)),
                catalog,
                null,
                List.of(table),
                sidecar);
        assertFalse(failed.isSuccess(), "Expected all 6 colliding classes to fail semantic identity contracts");
        final String summary = failed.formatFailureSummary();
        assertTrue(summary.contains("forbidden superName 'java/lang/Enum'"), summary);
        assertTrue(summary.contains("forbidden superName 'kotlin/jvm/internal/Lambda'"), summary);
        assertTrue(summary.contains("not in allowedSuperNames"), summary);
        assertTrue(summary.contains("missing required constructor <init>(IIIIII)V"), summary);
        assertTrue(summary.contains("expected superName 'com/live2d/ui/treeTable/b'"), summary);
        assertTrue(summary.contains("missing required interface 'java/io/Serializable'"), summary);
        assertTrue(summary.contains("missing required method e()Ljavax/swing/JDialog;"), summary);
        assertTrue(summary.contains("com/live2d/cubism/appCtrlImpl/ar#a:Lcom/live2d/cubism/appCtrlImpl/ar;"), summary);

        // 2. Valid synthetic bytecode: every class satisfies its semantic identity contract.
        final Map<String, byte[]> validBytecode = Map.of(
                "com/live2d/ui/window/y",
                generateClassBytesWithStructure(
                        "com/live2d/ui/window/y",
                        "com/live2d/ui/window/V",
                        null,
                        Map.of(),
                        Map.of("e", "()Ljavax/swing/JDialog;")),
                "com/live2d/cubism/doc/modeling/ui/viewer/physics/cU",
                generateClassBytesWithStructure(
                        "com/live2d/cubism/doc/modeling/ui/viewer/physics/cU",
                        "com/live2d/cubism/doc/modeling/ui/viewer/physics/bG",
                        null,
                        Map.of(),
                        Map.of("l", "()Lcom/live2d/ui/control/CCheckBox;")),
                "com/live2d/cubism/appCtrlImpl/ar",
                generateClassBytesWithStructure(
                        "com/live2d/cubism/appCtrlImpl/ar",
                        "java/lang/Object",
                        null,
                        Map.of("a", "Lcom/live2d/cubism/appCtrlImpl/ar;"),
                        Map.of("<init>", "()V", "aA", "(Lcom/live2d/cubism/CEAppCtrl;)V")),
                "com/live2d/cubism/doc/model/extension/warpBezier/d",
                generateClassBytesWithStructure(
                        "com/live2d/cubism/doc/model/extension/warpBezier/d",
                        "java/lang/Object",
                        null,
                        Map.of(),
                        Map.of("<init>", "(IIIIII)V")),
                "com/live2d/cubism/view/palette/parts/CPartsTreeTable/a",
                generateClassBytesWithStructure(
                        "com/live2d/cubism/view/palette/parts/CPartsTreeTable/a",
                        "com/live2d/ui/treeTable/b",
                        null,
                        Map.of(),
                        Map.of()),
                "com/live2d/util/B",
                generateClassBytesWithStructure(
                        "com/live2d/util/B",
                        "java/lang/Object",
                        new String[] {"java/io/Serializable"},
                        Map.of(),
                        Map.of()));

        final var passed = HostTableJarVerifier.verifyInventories(
                Map.of(
                        "5.3.05",
                        HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                                validBytecode.keySet(), validBytecode)),
                catalog,
                null,
                List.of(table),
                sidecar);
        assertTrue(passed.isSuccess(), passed.formatFailureSummary());
    }

    @Test
    void classIdentityContractFailsClosedWhenInspectionOrBytecodeIsUnavailable() throws Exception {
        final Path catalog = writeFile("fail-closed-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "ui.window.y": { "default": "com/live2d/ui/window/y" }
                  }
                }
                """);
        final Path table = writeFile("fail-closed-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "supportedSince": "5.0.00",
                  "default": ["@ui.window.y"],
                  "values": {
                    "default": {
                      "appControllerClass": "com/live2d/cubism/appCtrlImpl/ar"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("fail-closed-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "ui.window.y": {
                      "expectedSuperName": "com/live2d/ui/window/V"
                    }
                  },
                  "tables": {
                    "fail-closed-table.json": {
                      "appControllerClass": {
                        "kind": "class",
                        "expectedSuperName": "java/lang/Object"
                      }
                    }
                  }
                }
                """);

        final Set<String> classNames = Set.of("com/live2d/ui/window/y", "com/live2d/cubism/appCtrlImpl/ar");

        final var withoutInspection = HostTableJarVerifier.verifyInventories(
                Map.of("5.3.05", HostTableJarVerifier.JarInventory.fromClasses(classNames)),
                catalog,
                null,
                List.of(table),
                sidecar);
        assertFalse(
                withoutInspection.isSuccess(),
                "Expected semantic contract verification to fail closed when member inspection is unavailable");
        final String noInspectionSummary = withoutInspection.formatFailureSummary();
        assertTrue(noInspectionSummary.contains("class structure inspection unavailable"), noInspectionSummary);

        final var withoutBytecode = HostTableJarVerifier.verifyInventories(
                Map.of("5.3.05", HostTableJarVerifier.JarInventory.fromClassesAndBytecode(classNames, Map.of())),
                catalog,
                null,
                List.of(table),
                sidecar);
        assertFalse(
                withoutBytecode.isSuccess(),
                "Expected semantic contract verification to fail closed when class bytecode is unavailable");
        final String noBytecodeSummary = withoutBytecode.formatFailureSummary();
        assertTrue(noBytecodeSummary.contains("class bytecode unavailable"), noBytecodeSummary);
    }

    @Test
    void rejectsMissingOrEmptyCatalogIdentityContractAndUnregisteredSidecarTable() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/Alpha", "com/live2d/cubism/Beta"),
                        Map.of(
                                "com/live2d/cubism/Alpha",
                                generateClassBytes("com/live2d/cubism/Alpha", Map.of(), Map.of("run", "()V")),
                                "com/live2d/cubism/Beta",
                                generateClassBytes("com/live2d/cubism/Beta", Map.of(), Map.of("run", "()V")))));
        final Path catalog = writeFile("enforce-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.alpha": "com/live2d/cubism/Alpha",
                    "cubism.beta": "com/live2d/cubism/Beta"
                  }
                }
                """);
        final Path table = writeFile("unregistered-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Alpha"]
                }
                """);
        final Path incompleteSidecar = writeFile("incomplete-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cubism.alpha": {}
                  },
                  "tables": {}
                }
                """);

        final var jarResult =
                HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), incompleteSidecar);
        assertFalse(jarResult.isSuccess());
        final String jarSummary = jarResult.formatFailureSummary();
        assertTrue(
                jarSummary.contains("sidecar.catalog.cubism.alpha")
                        && jarSummary.contains("missing or empty sidecar catalog ClassIdentityContract"),
                jarSummary);
        assertTrue(
                jarSummary.contains("sidecar.catalog.cubism.beta")
                        && jarSummary.contains("missing or empty sidecar catalog ClassIdentityContract"),
                jarSummary);
        assertTrue(
                jarSummary.contains("unregistered-table.json")
                        && jarSummary.contains("missing sidecar table registration in sidecar.tables"),
                jarSummary);

        final var offlineResult = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), incompleteSidecar);
        assertFalse(offlineResult.isSuccess());
        final String offlineSummary = offlineResult.formatFailureSummary();
        assertTrue(
                offlineSummary.contains("sidecar.catalog.cubism.alpha")
                        && offlineSummary.contains("missing or empty sidecar catalog ClassIdentityContract"),
                offlineSummary);
        assertTrue(
                offlineSummary.contains("sidecar.catalog.cubism.beta")
                        && offlineSummary.contains("missing or empty sidecar catalog ClassIdentityContract"),
                offlineSummary);
        assertTrue(
                offlineSummary.contains("unregistered-table.json")
                        && offlineSummary.contains("missing sidecar table registration in sidecar.tables"),
                offlineSummary);
    }

    @Test
    void rejectsBareKindClassInSidecarTablesAndWeakBoilerplateIdentityContracts() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/Alpha", "com/live2d/cubism/Beta", "com/live2d/cubism/ModeEnum"),
                        Map.of(
                                "com/live2d/cubism/Alpha",
                                generateClassBytes(
                                        "com/live2d/cubism/Alpha",
                                        Map.of(),
                                        Map.of("toString", "()Ljava/lang/String;")),
                                "com/live2d/cubism/Beta",
                                generateClassBytes("com/live2d/cubism/Beta", Map.of(), Map.of()),
                                "com/live2d/cubism/ModeEnum",
                                generateClassBytesWithStructure(
                                        "com/live2d/cubism/ModeEnum",
                                        "java/lang/Enum",
                                        null,
                                        Map.of(),
                                        Map.of("valueOf", "(Ljava/lang/String;)Lcom/live2d/cubism/ModeEnum;")))));
        final Path catalog = writeFile("weak-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.alpha": "com/live2d/cubism/Alpha"
                  }
                }
                """);
        final Path table = writeFile("weak-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/Alpha"],
                  "values": {
                    "default": {
                      "bareClass": "com/live2d/cubism/Beta",
                      "weakEnum": "com/live2d/cubism/ModeEnum"
                    }
                  }
                }
                """);
        final Path weakSidecar = writeFile("weak-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cubism.alpha": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "toString", "descriptor": "()Ljava/lang/String;" }
                      ]
                    }
                  },
                  "tables": {
                    "weak-table.json": {
                      "bareClass": { "kind": "class" },
                      "weakEnum": {
                        "kind": "class",
                        "expectedSuperName": "java/lang/Enum",
                        "requiredMembers": [
                          { "memberKind": "method", "name": "valueOf" }
                        ]
                      }
                    }
                  }
                }
                """);

        final var jarResult = HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), weakSidecar);
        assertFalse(jarResult.isSuccess());
        final String jarSummary = jarResult.formatFailureSummary();
        assertTrue(
                jarSummary.contains("sidecar.catalog.cubism.alpha")
                        && jarSummary.contains("weak sidecar catalog ClassIdentityContract"),
                jarSummary);
        assertTrue(
                jarSummary.contains("sidecar.tables.bareClass")
                        && jarSummary.contains("missing or empty sidecar table ClassIdentityContract for kind='class'"),
                jarSummary);
        assertTrue(
                jarSummary.contains("sidecar.tables.weakEnum")
                        && jarSummary.contains("weak sidecar table ClassIdentityContract for kind='class'"),
                jarSummary);

        final var offlineResult = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), weakSidecar);
        assertFalse(offlineResult.isSuccess());
        final String offlineSummary = offlineResult.formatFailureSummary();
        assertTrue(
                offlineSummary.contains("sidecar.catalog.cubism.alpha")
                        && offlineSummary.contains("weak sidecar catalog ClassIdentityContract"),
                offlineSummary);
        assertTrue(
                offlineSummary.contains("sidecar.tables.bareClass")
                        && offlineSummary.contains(
                                "missing or empty sidecar table ClassIdentityContract for kind='class'"),
                offlineSummary);
        assertTrue(
                offlineSummary.contains("sidecar.tables.weakEnum")
                        && offlineSummary.contains("weak sidecar table ClassIdentityContract for kind='class'"),
                offlineSummary);
    }

    @Test
    void rejectsWeakPerVersionOverrideOnClassIdentityContract() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.0.00",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/CatalogHost", "com/live2d/cubism/DialogHost"),
                        Map.of(
                                "com/live2d/cubism/CatalogHost",
                                generateClassBytes("com/live2d/cubism/CatalogHost", Map.of("id", "I"), Map.of()),
                                "com/live2d/cubism/DialogHost",
                                generateClassBytes(
                                        "com/live2d/cubism/DialogHost", Map.of(), Map.of("openDialog", "()V")))));
        jars.put(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/CatalogHost", "com/live2d/cubism/DialogHost"),
                        Map.of(
                                "com/live2d/cubism/CatalogHost",
                                generateClassBytesWithStructure(
                                        "com/live2d/cubism/CatalogHost",
                                        "com/live2d/cubism/BaseHost",
                                        null,
                                        Map.of("id", "I"),
                                        Map.of()),
                                "com/live2d/cubism/DialogHost",
                                generateClassBytesWithStructure(
                                        "com/live2d/cubism/DialogHost",
                                        "com/live2d/cubism/BaseDialog",
                                        null,
                                        Map.of(),
                                        Map.of("openDialog", "()V")))));

        final Path catalog = writeFile("override-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.catalogHost": {
                      "default": "com/live2d/cubism/CatalogHost"
                    }
                  }
                }
                """);
        final Path table = writeFile("override-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@cubism.catalogHost"],
                  "values": {
                    "default": {
                      "dialogClass": "com/live2d/cubism/DialogHost"
                    }
                  }
                }
                """);
        final Path weakOverrideSidecar = writeFile("weak-override-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cubism.catalogHost": {
                      "expectedSuperName": "com/live2d/cubism/BaseHost",
                      "overrides": {
                        "5.0.00": {
                          "expectedSuperName": "java/lang/Object"
                        }
                      }
                    }
                  },
                  "tables": {
                    "override-table.json": {
                      "dialogClass": {
                        "kind": "class",
                        "expectedSuperName": "com/live2d/cubism/BaseDialog",
                        "overrides": {
                          "5.0.00": {
                            "expectedSuperName": "java/lang/Object"
                          }
                        }
                      }
                    }
                  }
                }
                """);

        final var jarWeak =
                HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), weakOverrideSidecar);
        assertFalse(jarWeak.isSuccess(), "Expected weak per-version overrides to fail JAR verification");
        final String jarWeakSummary = jarWeak.formatFailureSummary();
        assertTrue(
                jarWeakSummary.contains("sidecar.catalog.cubism.catalogHost")
                        && jarWeakSummary.contains("weak sidecar catalog ClassIdentityContract")
                        && jarWeakSummary.contains("5.0.00"),
                jarWeakSummary);
        assertTrue(
                jarWeakSummary.contains("sidecar.tables.dialogClass")
                        && jarWeakSummary.contains("weak sidecar table ClassIdentityContract for kind='class'")
                        && jarWeakSummary.contains("5.0.00"),
                jarWeakSummary);

        final var offlineWeak = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.0.00", "5.3.05"), catalog, null, List.of(table), weakOverrideSidecar);
        assertFalse(offlineWeak.isSuccess(), "Expected weak per-version overrides to fail offline verification");
        final String offlineWeakSummary = offlineWeak.formatFailureSummary();
        assertTrue(
                offlineWeakSummary.contains("sidecar.catalog.cubism.catalogHost")
                        && offlineWeakSummary.contains("weak sidecar catalog ClassIdentityContract")
                        && offlineWeakSummary.contains("5.0.00"),
                offlineWeakSummary);
        assertTrue(
                offlineWeakSummary.contains("sidecar.tables.dialogClass")
                        && offlineWeakSummary.contains("weak sidecar table ClassIdentityContract for kind='class'")
                        && offlineWeakSummary.contains("5.0.00"),
                offlineWeakSummary);

        // Strengthening the 5.0.00 overrides with non-boilerplate requiredMembers passes both JAR and offline gates.
        final Path strongOverrideSidecar = writeFile("strong-override-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cubism.catalogHost": {
                      "expectedSuperName": "com/live2d/cubism/BaseHost",
                      "overrides": {
                        "5.0.00": {
                          "expectedSuperName": "java/lang/Object",
                          "requiredMembers": [
                            { "memberKind": "field", "name": "id", "descriptor": "I" }
                          ]
                        }
                      }
                    }
                  },
                  "tables": {
                    "override-table.json": {
                      "dialogClass": {
                        "kind": "class",
                        "expectedSuperName": "com/live2d/cubism/BaseDialog",
                        "overrides": {
                          "5.0.00": {
                            "expectedSuperName": "java/lang/Object",
                            "requiredMembers": [
                              { "memberKind": "method", "name": "openDialog", "descriptor": "()V" }
                            ]
                          }
                        }
                      }
                    }
                  }
                }
                """);

        final var jarStrong =
                HostTableJarVerifier.verifyInventories(jars, catalog, null, List.of(table), strongOverrideSidecar);
        assertTrue(jarStrong.isSuccess(), jarStrong.formatFailureSummary());

        final var offlineStrong = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.0.00", "5.3.05"), catalog, null, List.of(table), strongOverrideSidecar);
        assertTrue(offlineStrong.isSuccess(), offlineStrong.formatFailureSummary());
    }

    @Test
    void hostBindingCrossCheckFailsClosedOnUnmatchedSidecarMemberAndDescriptorDrift() throws Exception {
        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.doc.model.CModel": {
                      "default": "com/live2d/cubism/doc/model/CModel"
                    }
                  }
                }
                """);
        final Path targetDir = tempDir.resolve("target-classes");
        final Path bindingsDir = tempDir.resolve("host-bindings");
        Files.createDirectories(targetDir);
        Files.createDirectories(bindingsDir);

        final Path targetTable = targetDir.resolve("shared-drift.json");
        Files.writeString(targetTable, """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "supportedSince": "5.3.05",
                  "default": ["@cubism.doc.model.CModel"],
                  "values": {
                    "default": {
                      "sampleOwner": "@cubism.doc.model.CModel",
                      "alphaMethod": "run",
                      "unmatchedMethod": "extra",
                      "noDescMethod": "ping"
                    }
                  }
                }
                """);
        final Path bindingTable = bindingsDir.resolve("shared-drift.json");
        Files.writeString(bindingTable, """
                {
                  "format": "turboism.host-bindings/v1",
                  "schemaVersion": 1,
                  "supportedSince": "5.3.05",
                  "classes": {
                    "sample": "@cubism.doc.model.CModel"
                  },
                  "bindings": {
                    "alpha": {
                      "owner": "@class:sample",
                      "kind": "virtual",
                      "member": "run",
                      "descriptor": "()I"
                    },
                    "noDesc": {
                      "owner": "@class:sample",
                      "kind": "virtual",
                      "member": "ping",
                      "descriptor": "()V"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("host-table-member-bindings.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "shared-drift.json": {
                      "alphaMethod": {
                        "owner": "@value:sampleOwner",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "unmatchedMethod": {
                        "owner": "@value:sampleOwner",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "noDescMethod": {
                        "owner": "@value:sampleOwner",
                        "memberKind": "method"
                      }
                    }
                  }
                }
                """);

        final var result = HostTableJarVerifier.verifyHostBindingTablesOffline(
                List.of("5.3.05"), List.of(bindingTable), catalog, null, List.of(targetTable), sidecar);
        assertFalse(result.isSuccess(), "Expected shared-table sidecar drift and unmatched member to fail");
        final String summary = result.formatFailureSummary();
        assertTrue(
                summary.contains("sidecar.unmatchedMethod") && summary.contains("unmatched shared sidecar member"),
                summary);
        assertTrue(
                summary.contains("bindings.alpha") && summary.contains("drift vs target-classes/shared-drift.json"),
                summary);
        assertTrue(
                summary.contains("bindings.noDesc")
                        && summary.contains("drift vs target-classes/shared-drift.json")
                        && summary.contains("<null>"),
                summary);
    }

    @Test
    void hostBindingCrossCheckFailsClosedOnModelUpdateTargetDependencyDrift() throws Exception {
        final Path bindingsDir = tempDir.resolve("model-update-drift");
        Files.createDirectories(bindingsDir);

        final Path mutatedSkip = bindingsDir.resolve("model-update-skip.json");
        Files.writeString(mutatedSkip, """
                {
                  "format": "turboism.host-bindings/v1",
                  "schemaVersion": 1,
                  "supportedSince": "5.3.05",
                  "classes": {
                    "cModel": "@cubism.doc.model.CModel"
                  },
                  "bindings": {
                    "getSource": {
                      "owner": "@class:cModel",
                      "kind": "virtual",
                      "member": "getSource",
                      "descriptor": "()Lcom/live2d/cubism/doc/model/CModelSource;"
                    }
                  }
                }
                """);
        final Path mutatedInc = bindingsDir.resolve("incremental-update.json");
        Files.writeString(mutatedInc, """
                {
                  "format": "turboism.host-bindings/v1",
                  "schemaVersion": 1,
                  "supportedSince": "5.3.05",
                  "classes": {
                    "cModel": "@cubism.doc.model.CModel"
                  },
                  "bindings": {
                    "getSource": {
                      "owner": "@class:cModel",
                      "kind": "virtual",
                      "member": "getSource",
                      "descriptor": "()Lcom/live2d/cubism/doc/model/CModelSource;"
                    }
                  }
                }
                """);

        final var result = HostTableJarVerifier.verifyHostBindingTablesOffline(
                List.of("5.3.05"), List.of(mutatedSkip, mutatedInc));
        assertFalse(result.isSuccess(), "Expected missing ModelUpdate*Target dependencies to fail closed");
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("missing ModelUpdateSkipTarget dependency"), summary);
        assertTrue(summary.contains("missing IncrementalUpdateTarget dependency"), summary);
    }

    @Test
    void failsClosedOnMissingCatalogIdentityContractAndRawObfuscatedTargetClassWhenSidecarPresent() throws Exception {
        final byte[] bizClass = generateClassBytesWithStructure(
                "com/live2d/cubism/h", "java/lang/Object", null, Map.of(), Map.of("a", "()Ljava/lang/String;"));
        final byte[] rawClass = generateClassBytesWithStructure(
                "com/live2d/cubism/g", "java/lang/Object", null, Map.of(), Map.of("a", "()V"));
        final Path jar5305 = writeJar(
                "cubism-5.3.05.jar",
                Map.of(
                        "com/live2d/cubism/h", bizClass,
                        "com/live2d/cubism/g", rawClass));

        final Path catalog = writeFile("host-class-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cubism.missingContract": { "default": "com/live2d/cubism/h" }
                  }
                }
                """);
        final Path table = writeFile("sample.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "supportedSince": "5.3.05",
                  "default": ["@cubism.missingContract", "com/live2d/cubism/g"]
                }
                """);
        final Path sidecar = writeFile("host-table-member-bindings.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {},
                  "tables": {
                    "sample.json": {}
                  }
                }
                """);

        try (HostTableJarVerifier.JarInventory inv = HostTableJarVerifier.JarInventory.fromJar(jar5305)) {
            final var result = HostTableJarVerifier.verifyInventories(
                    Map.of("5.3.05", inv), catalog, null, List.of(table), sidecar);
            assertFalse(
                    result.isSuccess(), "Expected missing catalog contract and raw obfuscated class to fail closed");
            final String summary = result.formatFailureSummary();
            assertTrue(summary.contains("missing or empty sidecar catalog ClassIdentityContract"), summary);
            assertTrue(summary.contains("raw obfuscated class must reference a @catalog symbol"), summary);
        }

        final Path nullOverrideSidecar = writeFile("host-table-member-bindings-null-override.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cubism.missingContract": {
                      "expectedSuperName": "java/lang/Object",
                      "overrides": {
                        "5.3.05": null
                      }
                    }
                  },
                  "tables": {}
                }
                """);
        try (HostTableJarVerifier.JarInventory inv = HostTableJarVerifier.JarInventory.fromJar(jar5305)) {
            final var result = HostTableJarVerifier.verifyInventories(
                    Map.of("5.3.05", inv), catalog, null, List.of(), nullOverrideSidecar);
            assertFalse(result.isSuccess(), "Expected null-resolved catalog contract for 5.3.05 to fail closed");
            assertTrue(
                    result.missingEntries().stream()
                            .anyMatch(entry -> "host-class-catalog.json".equals(entry.tableName())
                                    && "cubism.missingContract".equals(entry.entryKey())
                                    && "com/live2d/cubism/h<semantic_contract: missing ClassIdentityContract>"
                                            .equals(entry.className())
                                    && List.of("5.3.05").equals(entry.missingVersions())),
                    result.formatFailureSummary());
        }
    }

    @Test
    void hasFieldInHierarchySupportsOptionalNullDescriptorOnOwnerAndSuperclass() throws Exception {
        final Map<String, byte[]> bytecode = Map.of(
                "com/live2d/sample/BaseHost",
                generateClassBytesWithStructure(
                        "com/live2d/sample/BaseHost",
                        "java/lang/Object",
                        null,
                        Map.of("inheritedField", "I"),
                        Map.of()),
                "com/live2d/sample/SubHost",
                generateClassBytesWithStructure(
                        "com/live2d/sample/SubHost",
                        "com/live2d/sample/BaseHost",
                        null,
                        Map.of("ownField", "Ljava/lang/String;"),
                        Map.of()));
        final var inventory = HostTableJarVerifier.JarInventory.fromClassesAndBytecode(bytecode.keySet(), bytecode);
        assertTrue(inventory.hasFieldInHierarchy("com/live2d/sample/SubHost", "ownField", null));
        assertTrue(inventory.hasFieldInHierarchy("com/live2d/sample/SubHost", "inheritedField", null));
        assertTrue(inventory.hasFieldInHierarchy("com/live2d/sample/SubHost", "inheritedField", "I"));
        assertFalse(inventory.hasFieldInHierarchy("com/live2d/sample/SubHost", "inheritedField", "J"));
        assertFalse(inventory.hasFieldInHierarchy("com/live2d/sample/SubHost", "missingField", null));
    }

    @Test
    void jarVerificationRecordsMissingDescriptorDiagnosticOnlyOncePerVersion() throws Exception {
        final Path catalog = writeFile("catalog-dedup.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        final Path table = writeFile("dedup-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "ownerClass": "com/live2d/sample/Foo",
                      "targetMethod": "a"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("dedup-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "dedup-table.json": {
                      "targetMethod": {
                        "owner": "@value:ownerClass",
                        "memberKind": "method"
                      }
                    }
                  }
                }
                """);
        final Map<String, byte[]> bytecode = Map.of(
                "com/live2d/sample/Foo", generateClassBytes("com/live2d/sample/Foo", Map.of(), Map.of("a", "()V")));
        final var result = HostTableJarVerifier.verifyInventories(
                Map.of("5.3.05", HostTableJarVerifier.JarInventory.fromClassesAndBytecode(bytecode.keySet(), bytecode)),
                catalog,
                null,
                List.of(table),
                sidecar);
        assertFalse(result.isSuccess());
        final List<HostTableJarVerifier.MissingEntry> missingDescEntries = result.missingEntries().stream()
                .filter(e -> "<missing required JVM descriptor for member binding>".equals(e.className()))
                .toList();
        assertEquals(1, missingDescEntries.size());
        assertEquals(List.of("5.3.05"), missingDescEntries.get(0).missingVersions());
    }

    @Test
    void verifySidecarBindingRejectsRawObfuscatedOwnerAndBaseAndRequiresCatalogContract() throws Exception {
        final Path catalog = writeFile("sidecar-gate-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "util.f.g": { "default": "com/live2d/util/f/g" },
                    "util.uncontracted": { "default": "com/live2d/util/h" }
                  }
                }
                """);
        final Path table = writeFile("sidecar-gate-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/ui/CanonicalPanel"],
                  "values": {
                    "default": {
                      "canonicalMethod": "render",
                      "catalogMethod": "a",
                      "rawObfMember": "a",
                      "rawObfDescriptor": "Lcom/live2d/util/f/g;",
                      "rawObfSuffix": "$a",
                      "uncontractedCatalogMember": "b"
                    }
                  }
                }
                """);
        final Path rejectedSidecar = writeFile("sidecar-gate-rejected.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "util.f.g": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "a", "descriptor": "()V" }
                      ]
                    }
                  },
                  "tables": {
                    "sidecar-gate-table.json": {
                      "canonicalMethod": {
                        "owner": "com/live2d/cubism/ui/CanonicalPanel",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "catalogMethod": {
                        "owner": "@util.f.g",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "rawObfMember": {
                        "owner": "com/live2d/util/f/g",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "rawObfDescriptor": {
                        "kind": "descriptor_fragment",
                        "owner": "com/live2d/util/f/g",
                        "memberKind": "field"
                      },
                      "rawObfSuffix": {
                        "kind": "class_suffix",
                        "base": "com/live2d/util/f/g"
                      },
                      "uncontractedCatalogMember": {
                        "owner": "@util.uncontracted",
                        "memberKind": "method",
                        "descriptor": "()V"
                      }
                    }
                  }
                }
                """);
        final Map<String, byte[]> bytecode = Map.of(
                "com/live2d/cubism/ui/CanonicalPanel",
                generateClassBytes("com/live2d/cubism/ui/CanonicalPanel", Map.of(), Map.of("render", "()V")),
                "com/live2d/util/f/g",
                generateClassBytes("com/live2d/util/f/g", Map.of("self", "Lcom/live2d/util/f/g;"), Map.of("a", "()V")),
                "com/live2d/util/f/g$a",
                generateClassBytes("com/live2d/util/f/g$a", Map.of(), Map.of()),
                "com/live2d/util/h",
                generateClassBytes("com/live2d/util/h", Map.of(), Map.of("b", "()V")));
        final var inventories =
                Map.of("5.3.05", HostTableJarVerifier.JarInventory.fromClassesAndBytecode(bytecode.keySet(), bytecode));

        final var failed =
                HostTableJarVerifier.verifyInventories(inventories, catalog, null, List.of(table), rejectedSidecar);
        assertFalse(failed.isSuccess(), "Expected raw obfuscated sidecar owners/bases to be rejected");
        final String summary = failed.formatFailureSummary();
        assertTrue(
                summary.contains("values.rawObfMember")
                        && summary.contains("raw obfuscated sidecar owner must reference a @catalog symbol"),
                summary);
        assertTrue(summary.contains("values.rawObfDescriptor"), summary);
        assertTrue(
                summary.contains("values.rawObfSuffix")
                        && summary.contains("raw obfuscated sidecar base must reference a @catalog symbol"),
                summary);
        assertTrue(
                summary.contains("values.uncontractedCatalogMember")
                        && summary.contains("missing ClassIdentityContract for catalog symbol '@util.uncontracted'"),
                summary);
        assertFalse(summary.contains("values.canonicalMethod"), summary);
        assertFalse(summary.contains("values.catalogMethod"), summary);

        // Now verify that converting all entries to @symbolId with strong contracts passes cleanly.
        final Path validSidecar = writeFile("sidecar-gate-valid.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "util.f.g": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "a", "descriptor": "()V" }
                      ]
                    },
                    "util.uncontracted": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "b", "descriptor": "()V" }
                      ]
                    }
                  },
                  "tables": {
                    "sidecar-gate-table.json": {
                      "canonicalMethod": {
                        "owner": "com/live2d/cubism/ui/CanonicalPanel",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "catalogMethod": {
                        "owner": "@util.f.g",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "rawObfMember": {
                        "owner": "@util.f.g",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "rawObfDescriptor": {
                        "kind": "descriptor_fragment",
                        "owner": "@util.f.g",
                        "memberKind": "field"
                      },
                      "rawObfSuffix": {
                        "kind": "class_suffix",
                        "base": "@util.f.g"
                      },
                      "uncontractedCatalogMember": {
                        "owner": "@util.uncontracted",
                        "memberKind": "method",
                        "descriptor": "()V"
                      }
                    }
                  }
                }
                """);
        final var passed =
                HostTableJarVerifier.verifyInventories(inventories, catalog, null, List.of(table), validSidecar);
        assertTrue(passed.isSuccess(), passed.formatFailureSummary());
    }

    @Test
    void verifySidecarBindingRejectsObfuscatedIndirectionCyclicCatalogTargetAndWeakContract() throws Exception {
        final Path catalog = writeFile("sidecar-indirection-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cycle.a": { "default": "@cycle.b" },
                    "cycle.b": { "default": "@cycle.a" },
                    "weak.sym": { "default": "com/live2d/util/f/w" }
                  }
                }
                """);
        final Path hostSymbols = writeFile("sidecar-indirection-host-symbols.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "obfHostOwner": "com/live2d/cubism/appCtrlImpl/a"
                    }
                  }
                }
                """);
        final Path table = writeFile("sidecar-indirection-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "obfValueOwner": "com/live2d/cubism/appCtrlImpl/a",
                      "viaValueMethod": "a",
                      "viaHostSymbolMethod": "a",
                      "viaUnknownSymbolMethod": "a",
                      "viaCyclicSymbolMethod": "a",
                      "viaWeakContractMethod": "w"
                    }
                  }
                }
                """);
        final Path sidecar = writeFile("sidecar-indirection-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cycle.a": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "a", "descriptor": "()V" }
                      ]
                    },
                    "cycle.b": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "a", "descriptor": "()V" }
                      ]
                    },
                    "weak.sym": {
                      "expectedSuperName": "java/lang/Object"
                    }
                  },
                  "tables": {
                    "sidecar-indirection-host-symbols.json": {},
                    "sidecar-indirection-table.json": {
                      "viaValueMethod": {
                        "owner": "@value:obfValueOwner",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "viaHostSymbolMethod": {
                        "owner": "@hostSymbol:obfHostOwner",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "viaUnknownSymbolMethod": {
                        "owner": "@missing.sym",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "viaCyclicSymbolMethod": {
                        "owner": "@cycle.a",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "viaWeakContractMethod": {
                        "owner": "@weak.sym",
                        "memberKind": "method",
                        "descriptor": "()V"
                      }
                    }
                  }
                }
                """);
        final Map<String, byte[]> bytecode = Map.of(
                "com/live2d/cubism/appCtrlImpl/a",
                generateClassBytes("com/live2d/cubism/appCtrlImpl/a", Map.of(), Map.of("a", "()V")),
                "com/live2d/util/f/w",
                generateClassBytes("com/live2d/util/f/w", Map.of(), Map.of("w", "()V")));
        final var inventories =
                Map.of("5.3.05", HostTableJarVerifier.JarInventory.fromClassesAndBytecode(bytecode.keySet(), bytecode));

        final var failed =
                HostTableJarVerifier.verifyInventories(inventories, catalog, hostSymbols, List.of(table), sidecar);
        assertFalse(
                failed.isSuccess(),
                "Expected obfuscated indirection, cyclic target, unknown symbol, and weak contract to fail");
        final String summary = failed.formatFailureSummary();
        assertTrue(
                summary.contains("values.viaValueMethod")
                        && summary.contains("raw obfuscated sidecar owner must reference a @catalog symbol"),
                summary);
        assertTrue(
                summary.contains("values.viaHostSymbolMethod")
                        && summary.contains("raw obfuscated sidecar owner must reference a @catalog symbol"),
                summary);
        assertTrue(
                summary.contains("values.viaUnknownSymbolMethod")
                        && summary.contains("<unresolved sidecar owner '@missing.sym'>"),
                summary);
        assertTrue(
                summary.contains("values.viaCyclicSymbolMethod")
                        && summary.contains("<invalid catalog symbol target '@cycle/b' for '@cycle.a'>"),
                summary);
        assertTrue(
                summary.contains("values.viaWeakContractMethod")
                        && summary.contains("weak ClassIdentityContract for catalog symbol '@weak.sym'"),
                summary);
    }

    @Test
    void verifiesDefaultPackageHostClassesInDescriptorsCompoundSpecsAndClassValuesWithoutFalsePositivesOnMethodNames()
            throws Exception {
        final byte[] tBytes = generateClassBytes("T", Map.of("f", "LR;", "count", "I"), Map.of("a", "()V"));
        final byte[] rBytes = generateClassBytes("R", Map.of(), Map.of("b", "()V"));
        final byte[] dBytes = generateClassBytes("d", Map.of(), Map.of());
        final byte[] eBytes = generateClassBytes("e", Map.of(), Map.of());
        final byte[] holderBytes =
                generateClassBytes("com/live2d/cubism/Holder", Map.of(), Map.of("d", "()V", "e", "()V"));
        final byte[] jpLive2dBytes = generateClassBytes("jp/live2d/util/Legacy", Map.of(), Map.of());

        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("T", "R", "d", "e", "com/live2d/cubism/Holder", "jp/live2d/util/Legacy"),
                        Map.of(
                                "T", tBytes,
                                "R", rBytes,
                                "d", dBytes,
                                "e", eBytes,
                                "com/live2d/cubism/Holder", holderBytes,
                                "jp/live2d/util/Legacy", jpLive2dBytes)));

        final Path catalog = writeFile("dp-catalog.json", """
                {
                  "format": "turboism.host-class-catalog/v2",
                  "schemaVersion": 2,
                  "symbols": {}
                }
                """);
        final Path hostSymbols = writeFile("dp-symbols.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": { "default": {} }
                }
                """);
        final Path sidecar = writeFile("dp-sidecar.json", """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {},
                  "tables": {
                    "dp-symbols.json": {},
                    "dp-table.json": {
                      "toolDetailInternalName": {
                        "kind": "class",
                        "expectedSuperName": "java/lang/Object",
                        "requiredMembers": [
                          { "memberKind": "method", "name": "a", "descriptor": "()V" }
                        ]
                      },
                      "lockMethodName": {
                        "owner": "com/live2d/cubism/Holder",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "unlockMethodName": {
                        "owner": "com/live2d/cubism/Holder",
                        "memberKind": "method",
                        "descriptor": "()V"
                      }
                    }
                  }
                }
                """);

        // Valid case: default-package descriptor (LT;Ljava/lang/String;)LR;, compound T#f#LR; and T#count#I,
        // jp/live2d/ reference, kind:class T, and single-letter method names d/e (no false positive!).
        final Path validTable = writeFile("dp-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [ "com/live2d/cubism/Holder" ],
                  "values": {
                    "default": {
                      "toolDetailInternalName": "T",
                      "defaultPkgDescriptor": "(LT;Ljava/lang/String;Ljp/live2d/util/Legacy;)LR;",
                      "compoundObjSpec": "T#f#LR;",
                      "compoundPrimSpec": "T#count#I",
                      "lockMethodName": "d",
                      "unlockMethodName": "e"
                    }
                  }
                }
                """);
        final var validResult =
                HostTableJarVerifier.verifyInventories(jars, catalog, hostSymbols, List.of(validTable), sidecar);
        assertTrue(validResult.isSuccess(), validResult.formatFailureSummary());

        // Negative case: missing default-package class ZZ in descriptor, compound spec, and kind:class value
        final Path invalidTable = writeFile("dp-table.json", """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [ "com/live2d/cubism/Holder" ],
                  "values": {
                    "default": {
                      "toolDetailInternalName": "ZZ",
                      "defaultPkgDescriptor": "(LZZ;)LR;",
                      "compoundObjSpec": "ZZ#f#LYY;",
                      "lockMethodName": "d",
                      "unlockMethodName": "e"
                    }
                  }
                }
                """);
        final var invalidResult =
                HostTableJarVerifier.verifyInventories(jars, catalog, hostSymbols, List.of(invalidTable), sidecar);
        assertFalse(invalidResult.isSuccess(), "Expected missing default-package classes to fail");
        final String summary = invalidResult.formatFailureSummary();
        assertTrue(summary.contains("[values.toolDetailInternalName] -> ZZ"), summary);
        assertTrue(summary.contains("[values.defaultPkgDescriptor] -> ZZ"), summary);
        assertTrue(summary.contains("[values.compoundObjSpec] -> ZZ"), summary);
        assertTrue(summary.contains("[values.compoundObjSpec] -> YY"), summary);
        assertFalse(summary.contains("values.lockMethodName"), summary);
        assertFalse(summary.contains("values.unlockMethodName"), summary);
    }

    private Path writeJar(final String fileName, final Map<String, byte[]> classes) throws Exception {
        final Path jarPath = tempDir.resolve(fileName);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            for (final Map.Entry<String, byte[]> entry : classes.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey() + ".class"));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return jarPath;
    }

    private static byte[] generateClassBytes(
            final String internalName, final Map<String, String> fields, final Map<String, String> methods) {
        return generateClassBytesWithStructure(internalName, "java/lang/Object", null, fields, methods);
    }

    private static byte[] generateClassBytesWithStructure(
            final String internalName,
            final String superName,
            final String[] interfaces,
            final Map<String, String> fields,
            final Map<String, String> methods) {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superName, interfaces);
        for (Map.Entry<String, String> field : fields.entrySet()) {
            writer.visitField(Opcodes.ACC_PUBLIC, field.getKey(), field.getValue(), null, null)
                    .visitEnd();
        }
        for (Map.Entry<String, String> method : methods.entrySet()) {
            final var mv = writer.visitMethod(Opcodes.ACC_PUBLIC, method.getKey(), method.getValue(), null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 8);
            mv.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private Path writeFile(final String name, final String content) throws Exception {
        final Path path = tempDir.resolve(name);
        Files.writeString(path, content);
        return path;
    }
}
